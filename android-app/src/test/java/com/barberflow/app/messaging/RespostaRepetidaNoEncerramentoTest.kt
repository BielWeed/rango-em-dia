package com.barberflow.app.messaging

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import com.barberflow.app.conversation.OutboxDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowPendingIntent

/** A resposta da notificação: entrega de verdade, e pode falhar DEPOIS de entregar ou ser recusada ANTES. */
@Implements(PendingIntent::class)
class RespostaQueFalhaShadow : ShadowPendingIntent() {
    @Implementation fun getCreatorUserHandle(): UserHandle = Process.myUserHandle()

    @Implementation
    public override fun send(context: Context?, code: Int, intent: Intent?) {
        if (recusa) throw PendingIntent.CanceledException("notificação trocada")
        super.send(context, code, intent)
        if (falhaDepois) throw IllegalStateException("falha depois de entregar")
    }

    companion object {
        @Volatile var recusa = false
        @Volatile var falhaDepois = false
    }
}

/**
 * 01/01/2027: o serviço encerrado com a transação da ENTREGA aberta, antes do envio. O Room devolve o cancelamento na hora e a
 * transação segue sozinha: envia. Se a marca SENT não fica gravada, a linha não pode voltar para a fila, ou o cliente lê duas vezes.
 * Despachante, adaptador, porta de entrega e ação da notificação são os de produção.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [RespostaQueFalhaShadow::class])
class RespostaRepetidaNoEncerramentoTest : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private lateinit var live: StatusBarNotification
    private lateinit var lote: OperationalBatch
    private var linha = ""
    private val servico = CoroutineScope(Job() + Dispatchers.IO)

    private fun recebidas(): List<String> = shadowOf(app).broadcastIntents
        .mapNotNull { RemoteInput.getResultsFromIntent(it)?.getCharSequence("reply")?.toString() }

    private suspend fun estado(): String? = db.dao().outboxMessage(linha)?.state

    /** O envio como o serviço o monta. [antesDeEnviar] roda dentro da transação da entrega, na última conferência. */
    private suspend fun despacha(antesDeEnviar: () -> Unit = {}): SendResult? {
        val vinculo = bindings.get(lote.identityHash)
        val adaptador = OperationalAndroidAdapter(
            context = context,
            expected = lote,
            notificationKey = live.key,
            currentNotification = { live },
            profileSerial = { 7 },
            authorized = { true },
            deliver = { effect ->
                deliverOperationalReply(
                    bindings = bindings,
                    settings = settings,
                    expected = vinculo,
                    conversationId = lote.identityHash,
                    now = { clock },
                    extraPermitted = {
                        antesDeEnviar()
                        true
                    },
                    effect = effect,
                )
            },
            now = { clock },
        )
        return OutboxDispatcher(db, adaptador, pauseGate = { false }, now = { clock }).dispatch(linha)
    }

    private suspend fun despachaComServicoEncerrado() {
        var dentro = false
        servico.launch {
            despacha {
                dentro = db.inTransaction()
                servico.cancel()
                // Segura a transação: o cancelamento chega ao despachante antes do envio.
                Thread.sleep(300)
            }
        }.join()
        assertTrue("o encerramento precisa cair dentro da entrega", dentro)
        // Espera o que ficou solto: esta entra na fila do banco atrás.
        db.runCommittedTransaction<Unit>({ false }, {}) { }
    }

    private suspend fun oRoboVolta() {
        RespostaQueFalhaShadow.recusa = false
        RespostaQueFalhaShadow.falhaDepois = false
        despacha()
    }

    /** O banco não consegue gravar SENT (disco cheio): a transação da entrega volta atrás com a mensagem já entregue. */
    private fun semEspacoParaMarcar(liga: Boolean) = db.openHelper.writableDatabase.execSQL(
        if (liga) {
            "CREATE TRIGGER sem_espaco BEFORE UPDATE OF state ON outbox WHEN NEW.state='SENT' BEGIN SELECT RAISE(ABORT, 'sem espaco'); END"
        } else {
            "DROP TRIGGER sem_espaco"
        },
    )

    @Before fun respostaNaFila() = runBlocking<Unit> {
        RespostaQueFalhaShadow.recusa = false
        RespostaQueFalhaShadow.falhaDepois = false
        settings = MessagingSettings(context).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        val pending = PendingIntent.getBroadcast(context, 0, Intent("local.test.reply"), PendingIntent.FLAG_UPDATE_CURRENT)
        shadowOf(pending).setCreatorPackage("com.whatsapp.w4b")
        val action = Notification.Action.Builder(null, "Responder", pending)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).addRemoteInput(RemoteInput.Builder("reply").build()).build()
        val cliente = Person.Builder().setName("Cliente").setKey("peer").build()
        val style = Notification.MessagingStyle(Person.Builder().setName("Você").build()).setGroupConversation(false)
            .addMessage(Notification.MessagingStyle.Message("atendente", clock - 1_000L, cliente))
        val notification = Notification.Builder(context, "test").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setShortcutId("chat-repetida").setStyle(style).addAction(action).build()
        live = StatusBarNotification("com.whatsapp.w4b", "com.whatsapp.w4b", 1, null, 0, 0, 0, notification, Process.myUserHandle(), clock - 1_000L)
        lote = requireNotNull(OperationalNotificationParser.parse(live.packageName, 7, live.notification))
        registerLinkedClient(lote.identityHash, "client-repetida", "Joana Teste")
        // A notificação mudou durante a espera do envio: a resposta fica gravada na fila.
        var valid = true
        processor(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(lote)
        linha = db.dao().outboxMessages().single { it.conversationId == lote.identityHash }.id
        assertEquals("PENDING", estado())
        assertTrue(recebidas().isEmpty())
    }

    @After fun desliga() {
        RespostaQueFalhaShadow.recusa = false
        RespostaQueFalhaShadow.falhaDepois = false
        settings.setListenerConnected(false)
    }

    @Test(timeout = 30_000)
    fun `servico encerrado e envio que falha depois de entregar nao repete a mensagem`() = runBlocking<Unit> {
        RespostaQueFalhaShadow.falhaDepois = true
        despachaComServicoEncerrado()
        assertEquals(1, recebidas().size)
        oRoboVolta()
        assertEquals("o cliente recebe uma vez só", 1, recebidas().size)
        assertEquals("UNCERTAIN", estado())
    }

    @Test(timeout = 30_000)
    fun `servico encerrado e banco que nao marca o envio nao repete a mensagem`() = runBlocking<Unit> {
        semEspacoParaMarcar(true)
        despachaComServicoEncerrado()
        assertEquals(1, recebidas().size)
        semEspacoParaMarcar(false)
        oRoboVolta()
        assertEquals("o cliente recebe uma vez só", 1, recebidas().size)
        assertEquals("UNCERTAIN", estado())
    }

    // Os três abaixo já valiam antes do conserto e não podem mudar.

    @Test(timeout = 30_000)
    fun `servico encerrado e envio que da certo fica enviado uma vez`() = runBlocking<Unit> {
        despachaComServicoEncerrado()
        assertEquals("SENT", estado())
        oRoboVolta()
        assertEquals(1, recebidas().size)
    }

    @Test(timeout = 30_000)
    fun `servico encerrado e envio recusado antes de entregar volta para a fila e sai depois`() = runBlocking<Unit> {
        RespostaQueFalhaShadow.recusa = true
        despachaComServicoEncerrado()
        assertTrue(recebidas().isEmpty())
        assertEquals("PENDING", estado())
        oRoboVolta()
        assertEquals(1, recebidas().size)
        assertEquals("SENT", estado())
    }

    @Test(timeout = 30_000)
    fun `sem encerrar o servico o banco que nao marca o envio nao repete a mensagem`() = runBlocking<Unit> {
        semEspacoParaMarcar(true)
        assertTrue(despacha() is SendResult.Failed)
        semEspacoParaMarcar(false)
        oRoboVolta()
        assertEquals(1, recebidas().size)
    }
}
