package com.barberflow.app.messaging

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Intent
import android.os.Process
import android.service.notification.StatusBarNotification
import com.barberflow.app.conversation.HumanWaiting
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * O pedido de uma pessoa da loja pelo caminho de envio INTEIRO, sem montar contexto à mão (decisão do dono, 18/12/2026):
 * "atendente" do cliente -> `OperationalMessageProcessor` -> `OutboxDispatcher` (que põe `OutboxSend` no contexto da
 * corrotina) -> `OperationalAndroidAdapter` -> `deliverOperationalReply` -> `ConversationBindings.deliverIfCurrent` (que lê
 * `OutboxSend` DENTRO de `db.withTransaction`) -> ação de resposta REAL da notificação do WhatsApp (PendingIntent + RemoteInput).
 *
 * `StoreWaitingRepliesTest` passa por uma porta `gated` que já chama `deliverOperationalReply`; ela não prova que a
 * mensagem sai pela notificação. Este teste prova, com o adaptador de produção e o motor da adega de verdade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [OperationalPendingIntentShadow::class])
class StoreRequestFullSendPathTest : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private val you: Person = Person.Builder().setName("Você").build()
    private val client: Person = Person.Builder().setName("Cliente").setKey("peer").build()
    private var expected: ConversationBinding? = null

    /** Notificação viva do WhatsApp Business: mensagens + ação de resposta (PendingIntent criado pelo próprio pacote). */
    private fun liveNotification(vararg messages: Notification.MessagingStyle.Message): StatusBarNotification {
        val pending = PendingIntent.getBroadcast(context, 0, Intent("local.test.reply"), PendingIntent.FLAG_UPDATE_CURRENT)
        shadowOf(pending).setCreatorPackage("com.whatsapp.w4b")
        val action = Notification.Action.Builder(null, "Responder", pending)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).addRemoteInput(RemoteInput.Builder("reply").build()).build()
        val style = Notification.MessagingStyle(you).setGroupConversation(false)
        messages.forEach { style.addMessage(it) }
        val notification = Notification.Builder(context, "test").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setShortcutId("chat-pedido").setStyle(style).addAction(action).build()
        return StatusBarNotification(
            "com.whatsapp.w4b", "com.whatsapp.w4b", 1, null, 0, 0, 0, notification, Process.myUserHandle(), messages.last().timestamp,
        )
    }

    private fun repliesSent(): List<String> = shadowOf(app).broadcastIntents
        .mapNotNull { RemoteInput.getResultsFromIntent(it)?.getCharSequence("reply")?.toString() }

    /** O adaptador de produção, montado como `WhatsAppNotificationService.processOperationalAttempt` o monta. */
    private fun adapterFor(live: StatusBarNotification, batch: OperationalBatch) = OperationalAndroidAdapter(
        context = context,
        expected = batch,
        notificationKey = live.key,
        currentNotification = { live },
        profileSerial = { 7 },
        authorized = { true },
        deliver = { effect ->
            deliverOperationalReply(
                bindings = bindings,
                settings = settings,
                expected = expected,
                conversationId = batch.identityHash,
                now = { clock },
                extraPermitted = { true },
                effect = effect,
            )
        },
        now = { clock },
    )

    private fun processorFor(adapter: MessagingAdapter) = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = { !settings.paused },
        now = { clock },
        onDispatch = { expected = it },
        settings = settings,
        conversationEngine = orderEngine(),
        onOwnerNotice = { notice -> OwnerNoticeDelivery.deliver(context, db, notice) },
    )

    @Before fun setupFullPath() {
        settings = MessagingSettings(context).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        expected = null
    }

    @After fun teardownFullPath() {
        settings.setListenerConnected(false)
    }

    @Test fun `atendente goes through the real dispatcher and adapter and the confirmation really leaves through the notification reply`() = runBlocking {
        val live = liveNotification(Notification.MessagingStyle.Message("atendente", clock - 1_000L, client))
        val batch = requireNotNull(OperationalNotificationParser.parse(live.packageName, 7, live.notification))
        registerLinkedClient(batch.identityHash, "client-path", "Joana Teste")

        val result = processorFor(adapterFor(live, batch)).process(batch)

        assertEquals("o aviso ao cliente saiu pela cadeia inteira", SendResult.Sent, result)
        assertEquals("HANDOFF", db.dao().conversation(batch.identityHash)?.step)
        val outbox = db.dao().outboxMessages().single { it.conversationId == batch.identityHash }
        assertTrue("linha do aviso do pedido (handoff:)", HumanWaiting.isNotice(outbox.deduplicationKey))
        assertEquals("SENT", outbox.state)
        val approved = "Certo! Já avisei a *Adega do Zé*. Alguém vai te responder por aqui em breve. " +
            "Se quiser voltar ao atendimento automático, é só mandar o número 0. 👋"
        assertEquals("a resposta que o WhatsApp recebeu pelo RemoteInput é exatamente o aviso aprovado", listOf(approved), repliesSent())
        assertEquals(approved, outbox.body)
    }

    @Test fun `the same chain stays closed while the conversation waits when no outbox row is in flight, so only the context element opens it`() = runBlocking {
        val live = liveNotification(Notification.MessagingStyle.Message("atendente", clock - 1_000L, client))
        val batch = requireNotNull(OperationalNotificationParser.parse(live.packageName, 7, live.notification))
        registerLinkedClient(batch.identityHash, "client-path", "Joana Teste")
        val adapter = adapterFor(live, batch)
        processorFor(adapter).process(batch)
        assertEquals("HANDOFF", db.dao().conversation(batch.identityHash)?.step)
        val before = repliesSent()
        assertEquals(1, before.size)

        // Controle: mesmo adaptador, mesma notificação, conversa esperando a loja, mas SEM linha da fila em voo (sem OutboxSend).
        val stray = adapter.send(batch.identityHash, "texto qualquer fora do despachante")

        assertTrue("sem OutboxSend a porta fica fechada: $stray", stray is SendResult.Unavailable)
        assertEquals("nada novo saiu pela notificação", before, repliesSent())
    }
}
