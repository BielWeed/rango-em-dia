package com.barberflow.app.messaging

import android.app.Notification
import androidx.core.app.NotificationCompat
import androidx.room.withTransaction
import kotlinx.coroutines.currentCoroutineContext
import com.barberflow.app.adega.conversation.DefaultStoreStatusProvider
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.roomOrderTurnRunner
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.conversation.OutboxDispatcher
import com.barberflow.app.conversation.OutboxSend
import com.barberflow.app.data.OUTBOX_ACKNOWLEDGED_UNCERTAIN
import com.barberflow.app.data.OutboxEntity
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Cliente pediu uma pessoa da loja (decisão do dono, 18/12/2026, a mesma do Barber Flow adaptada à adega): o robô AVISA o
 * cliente uma vez, lembra no máximo a cada 10 min (3 por espera) enquanto a loja não responde, devolve ao menu com "0",
 * e fica MUDO de vez quando a loja responde no WhatsApp.
 *
 * O envio passa pela MESMA porta de produção (`ConversationBindings.deliverIfCurrent` via `deliverOperationalReply`),
 * não por um adaptador solto. Banco, motor da adega e processador são os de verdade. Só nomes inventados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoreWaitingRepliesTest : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private var t: Long = clock
    private var expected: ConversationBinding? = null

    // Texto do pedido de uma pessoa da loja (estilo padrão, com emoji): nome da loja e o "0" para voltar.
    private val confirmation =
        "Certo! Já avisei a *Adega do Zé*. Alguém vai te responder por aqui em breve. " +
            "Se quiser voltar ao atendimento automático, é só mandar o número 0. 👋"
    private val reminder = "A casa já foi avisada e vai te responder em breve. Para voltar ao atendimento automático, mande 0."

    /** O mesmo caminho do aparelho: o envio só sai se `deliverIfCurrent` deixar (vínculo, pausa, sessão). */
    private var failNextSends = 0
    private val gated = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String): SendResult = if (failNextSends > 0) {
            failNextSends -= 1
            SendResult.Unavailable("Notificação indisponível")
        } else deliverOperationalReply(
            bindings = bindings,
            settings = settings,
            expected = expected,
            conversationId = conversationId,
            now = { t },
            extraPermitted = { true },
            effect = {
                fake.sent += conversationId to body
                SendResult.Sent
            },
        )
    }

    private fun proc(
        adapter: MessagingAdapter = gated,
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { true },
        sink: suspend (OwnerNotice) -> Unit = { notice -> OwnerNoticeDelivery.deliver(context, db, notice) },
    ) = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = { !settings.paused },
        now = { t },
        onDispatch = { expected = it },
        settings = settings,
        replyPacing = pacing,
        snapshotCurrent = snapshotCurrent,
        conversationEngine = orderEngine(),
        onOwnerNotice = sink,
    )

    private fun sent(): List<String> = fake.sent.map { it.second }
    private fun posted(chatId: String = chat) = storeRequestPosted(chatId)
    private suspend fun step(chatId: String = chat): String? = db.dao().conversation(chatId)?.step

    /** Avança o relógio e entrega UMA mensagem do cliente. */
    private suspend fun clientSays(id: String, body: String, atMinutes: Long, chatId: String = chat) {
        t = clock + atMinutes * 60_000L
        proc().process(batch(chatId, event(id, body, t)))
    }

    @Before fun setupWaiting() {
        settings = MessagingSettings(context).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        t = clock
        expected = null
    }

    @After fun teardownWaiting() {
        settings.setListenerConnected(false)
    }

    // ---------- (a) o pedido ----------

    @Test fun `a request sends exactly the approved confirmation once, waits for the store and raises the owner notice once`() = runBlocking {
        clientSays("ask", "atendente", 0)
        assertEquals("HANDOFF", step())
        assertEquals(listOf(confirmation), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:ask")?.state)
        assertEquals("handoff:$chat:$clock:ask", db.dao().outboxMessage("reply:ask")?.deduplicationKey)
        assertNotNull("o aviso do dono continua saindo uma vez", posted())
        assertEquals(1, shadowManager().allNotifications.size)
    }

    @Test fun `the menu option 4 and the word loja get the same confirmation`() = runBlocking {
        clientSays("hi", "oi", 0)
        clientSays("four", "4", 1)
        assertEquals("HANDOFF", step())
        assertEquals(confirmation, sent().last())
        clientSays("ask2", "loja", 0, otherChat)
        assertEquals(confirmation, sent().last())
        assertEquals("HANDOFF", step(otherChat))
    }

    @Test fun `messages that follow the request inside the same batch do not cancel the confirmation nor add a reminder`() = runBlocking {
        t = clock
        proc().process(batch(chat, event("ask", "atendente", clock - 3), event("more", "oi", clock - 2), event("more2", "alguém aí?", clock)))
        assertEquals(listOf(confirmation), sent())
        assertEquals("HANDOFF", step())
        assertNull(db.dao().outboxMessage("reply:more"))
        assertNull(db.dao().outboxMessage("reply:more2"))
    }

    @Test fun `asking and sending zero in the same batch goes back to the robot with no owner notice and the menu goes out`() = runBlocking {
        t = clock
        proc().process(batch(chat, event("ask", "atendente", clock - 1), event("zero", "0", clock)))
        assertEquals("o robô voltou ao menu", "MAIN_MENU", step())
        assertEquals("só o menu sai, o aviso do pedido foi cancelado", 1, sent().size)
        assertTrue(sent().single() != confirmation)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:ask")?.state)
        assertNull("nenhum aviso ao dono", posted())
        assertEquals(0, shadowManager().allNotifications.size)
        assertNull("sem espera, sem marca de atenção", bindings.get(chat)?.attentionReason)
    }

    @Test fun `a request whose confirmation was deferred keeps it for the next batch instead of cancelling or counting it as sent`() = runBlocking {
        t = clock
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("ask", "atendente", clock)))
        assertTrue(sent().isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:ask")?.state)
        // O cliente manda outro balão dentro dos 10 min: o aviso adiado sai (uma vez) e não vira lembrete.
        clientSays("bubble", "alô?", 1)
        assertEquals(listOf(confirmation), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:ask")?.state)
        assertNull(db.dao().outboxMessage("reply:bubble"))
    }

    @Test fun `a request followed by another bubble in the same batch keeps the confirmation and adds no reminder row`() = runBlocking {
        t = clock
        proc().process(batch(chat, event("ask", "atendente", clock - 1), event("bubble", "alô?", clock)))
        assertEquals(listOf(confirmation), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:ask")?.state)
        assertNull(db.dao().outboxMessage("reply:bubble"))
        assertEquals(1, shadowManager().allNotifications.size)
    }

    // ---------- (a2) pedido confirmado e pedido de pessoa no MESMO lote ----------

    private suspend fun askDeferred() {
        t = clock
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("e1", "atendente", t)))
        assertTrue(sent().isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:e1")?.state)
    }

    @Test fun `a carried notice refused once is scheduled for retry and goes out when the same notification is processed again`() = runBlocking {
        askDeferred()
        t = clock + 60_000L
        val second = batch(chat, event("e2", "alô?", t))
        failNextSends = 1
        proc().process(second)
        val tried = requireNotNull(db.dao().outboxMessage("reply:e1"))
        assertEquals("PENDING", tried.state)
        assertEquals(1, tried.attempts)
        assertTrue(sent().isEmpty())
        assertEquals("o reenvio é agendado para a hora do backoff", tried.nextAttemptAt, findOperationalPendingRetryAt(db, second, orderEngine()))
        t = tried.nextAttemptAt + 1
        proc().process(second)
        assertEquals(listOf(confirmation), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:e1")?.state)
        proc().process(second)
        assertEquals("não sai duas vezes", listOf(confirmation), sent())
    }

    @Test fun `a notice with zero attempts is not resurrected by an older notification and goes out when the current notification is reprocessed`() = runBlocking {
        askDeferred()
        t = clock + 60_000L
        var valid = true
        val second = batch(chat, event("e2", "alô?", t))
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(second)
        assertEquals(0, db.dao().outboxMessage("reply:e1")?.attempts)
        assertNull(findOperationalPendingRetryAt(db, second, orderEngine()))
        t += 1_000L
        // Notificação anterior ao watermark atual não ressuscita o aviso.
        proc().process(batch(chat, event("e1", "atendente", clock)))
        assertTrue("notificação antiga não ressuscita aviso pendente", sent().isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:e1")?.state)
        // Reprocessar a notificação atual (ex.: reconexão durante a espera) entrega o aviso uma única vez.
        assertEquals(SendResult.Sent, proc().process(second))
        assertEquals(listOf(confirmation), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:e1")?.state)
        assertNull(proc().process(second))
        clientSays("e3", "alô", 2)
        assertEquals(listOf(confirmation), sent())
    }

    @Test fun `edited attendant request during pacing delivers pending notice with zero attempts once`() = runBlocking {
        askDeferred()
        assertEquals(0, db.dao().outboxMessage("reply:e1")?.attempts)
        t = clock + 1_000L
        // Edição no WhatsApp: mesmo timestamp da mensagem original com nova chave.
        val edited = batch(chat, event("e1-edit", "atendente por favor", clock))
        assertEquals(SendResult.Sent, proc().process(edited))
        assertEquals(listOf(confirmation), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:e1")?.state)
        assertNull(db.dao().outboxMessage("reply:e1-edit"))
        // Reprocessar a notificação editada não duplica o aviso.
        assertNull(proc().process(edited))
        assertEquals(listOf(confirmation), sent())
    }

    @Test fun `a carried notice is not retried once the conversation went back to the robot`() = runBlocking {
        askDeferred()
        t = clock + 60_000L
        val second = batch(chat, event("e2", "alô?", t))
        failNextSends = 1
        proc().process(second)
        assertNotNull(findOperationalPendingRetryAt(db, second, orderEngine()))
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat, requireWaitingForStore = true, now = t))
        assertNull("o dono devolveu: o aviso velho foi cancelado, nada a reenviar", findOperationalPendingRetryAt(db, second, orderEngine()))
        t += 5_000L
        proc().process(second)
        assertTrue(sent().isEmpty())
    }

    @Test fun `while waiting a leftover confirm and an ordinary pending row are cancelled and only the notice and the reminder go out`() = runBlocking {
        clientSays("ask", "atendente", 0)
        // Uma confirmação SEM pedido gravado (recusa) e uma resposta comum, ambas esquecidas pendentes na espera.
        db.dao().enqueue(OutboxEntity("reply:refused", chat, "recusa", "confirm:refused"))
        db.dao().enqueue(OutboxEntity("reply:ordinary", chat, "comum", "reply:ordinary"))
        clientSays("m11", "oi", 11)
        assertEquals(listOf(confirmation, reminder), sent())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:refused")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:ordinary")?.state)
    }

    // ---------- (b) o lembrete a cada 10 minutos ----------

    @Test fun `a message 2 minutes later is silent and one 11 minutes later gets exactly one reminder`() = runBlocking {
        clientSays("ask", "atendente", 0)
        clientSays("m2", "oi", 2)
        assertEquals(listOf(confirmation), sent())
        clientSays("m11", "tem alguém aí?", 11)
        assertEquals(listOf(confirmation, reminder), sent())
        assertEquals("SENT", db.dao().outboxMessage("reply:m11")?.state)
    }

    @Test fun `the reminder waits a full 10 minutes counted from the robot's last message, boundary included`() = runBlocking {
        clientSays("ask", "atendente", 0)
        t = clock + 10 * 60_000L - 1
        proc().process(batch(chat, event("almost", "oi", t)))
        assertEquals("1 ms antes dos 10 min continua em silêncio", listOf(confirmation), sent())
        t = clock + 10 * 60_000L
        proc().process(batch(chat, event("exact", "oi?", t)))
        assertEquals(listOf(confirmation, reminder), sent())
        // O lembrete conta como mensagem do robô: o próximo só 10 min depois DELE.
        clientSays("after-reminder", "ei", 15)
        assertEquals(2, sent().size)
        clientSays("next", "ei de novo", 20)
        assertEquals(listOf(confirmation, reminder, reminder), sent())
    }

    @Test fun `a burst of messages inside the window stays in silence and a burst after it gets a single reminder`() = runBlocking {
        clientSays("ask", "atendente", 0)
        t = clock + 3 * 60_000L
        proc().process(batch(chat, event("b1", "oi", t - 2), event("b2", "oi", t - 1), event("b3", "oi", t)))
        assertEquals(1, sent().size)
        t = clock + 30 * 60_000L
        proc().process(batch(chat, event("c1", "oi", t - 2), event("c2", "oi", t - 1), event("c3", "oi", t)))
        assertEquals(listOf(confirmation, reminder), sent())
    }

    @Test fun `replaying the batch that produced a reminder never sends it twice`() = runBlocking {
        clientSays("ask", "atendente", 0)
        t = clock + 11 * 60_000L
        val same = batch(chat, event("m11", "oi", t))
        proc().process(same)
        proc().process(same)
        assertEquals(listOf(confirmation, reminder), sent())
    }

    @Test fun `a conversation that was already waiting before this change gets the reminder on its first message`() = runBlocking {
        clientSays("ask", "atendente", 0)
        // Estado de antes da mudança: esperando a loja, mas sem nenhuma linha handoff:/wait: na fila.
        db.openHelper.writableDatabase.execSQL("DELETE FROM outbox")
        assertTrue(db.dao().outboxMessages().isEmpty())
        val askedAt = bindings.get(chat)!!.attentionAt
        clientSays("legacy", "oi", 1)
        assertEquals(listOf(confirmation, reminder), sent())
        assertEquals("a hora do pedido não anda", askedAt, bindings.get(chat)!!.attentionAt)
    }

    @Test fun `at most 3 reminders per wait, then silence until a new request`() = runBlocking {
        clientSays("ask", "atendente", 0)
        for (i in 1..6) clientSays("w$i", "oi", 11L * i)
        assertEquals(listOf(confirmation, reminder, reminder, reminder), sent())
        // "0" ainda devolve ao robô, e um pedido novo abre uma espera nova com os 3 lembretes de volta.
        clientSays("zero", "0", 80)
        clientSays("ask2", "atendente", 81)
        assertEquals(confirmation, sent().last())
        clientSays("n1", "oi", 93)
        assertEquals(reminder, sent().last())
    }

    // ---------- (c) o "0" ----------

    @Test fun `zero while waiting returns the conversation to the robot with the normal menu, clears the notice and moves nothing else`() = runBlocking {
        say(chat, "Oi")
        val normalMenu = sent().single()
        clientSays("ask", "atendente", 1)
        assertNotNull(posted())
        val before = bindings.get(chat)!!
        db.dao().saveMessagingBinding(before.copy(invalidStreak = 2))
        clientSays("zero", "0", 3)
        assertEquals("MAIN_MENU", step())
        assertEquals("o menu normal, o mesmo do começo", normalMenu, sent().last())
        assertEquals(3, sent().size)
        assertNull("o aviso sai da bandeja", posted())
        val after = bindings.get(chat)!!
        assertEquals("o \"0\" do cliente não anda a geração", before.automationSince, after.automationSince)
        assertEquals("não zera o contador anti-laço, mas deixa um erro antes de calar", 1, after.invalidStreak)
        assertFalse(after.blocked)
        assertFalse(after.paused)
        assertNull(after.attentionReason)
        assertNull(after.attentionAt)
        assertFalse("a pausa geral nunca é mexida", settings.paused)
        // E o robô de fato voltou: a próxima escolha anda no menu.
        clientSays("one", "1", 4)
        assertEquals(OrderStep.CATEGORY.name, step())
    }

    @Test fun `zero clears the cart that was left before the request`() = runBlocking {
        say(chat, "Oi", "1", "1", "1", "1", "1")
        val runner = roomOrderTurnRunner(db = db, storeStatus = DefaultStoreStatusProvider, newOrderKey = { "probe" })
        assertTrue("o roteiro montou um carrinho", runner.loadSession(chat)!!.state.cart.isNotEmpty())
        clientSays("ask", "atendente", 10)
        assertEquals("HANDOFF", step())
        clientSays("zero", "0", 11)
        assertEquals("MAIN_MENU", step())
        assertTrue("o carrinho antigo não volta", runner.loadSession(chat)!!.state.cart.isEmpty())
    }

    @Test fun `only a lone zero returns the robot, spaces around it are trimmed`() = runBlocking {
        clientSays("ask", "atendente", 0)
        clientSays("zz", "10", 11)
        assertEquals("HANDOFF", step())
        clientSays("sentence", "0 por favor", 22)
        assertEquals("HANDOFF", step())
        clientSays("zero", "  0  ", 23)
        assertEquals("MAIN_MENU", step())
    }

    @Test fun `decorated zero returns from human waiting while phrases with zero stay waiting`() = runBlocking {
        clientSays("ask-keep", "atendente", 0)
        clientSays("bloco", "bloco 0", 11)
        assertEquals("HANDOFF", step())
        clientSays("space-nums", "0 12", 22)
        assertEquals("HANDOFF", step())

        for ((idx, zero) in listOf("0..", "0.", "0)", "0-", "*0*", "opção 0", "0️⃣", "0\u20E3").withIndex()) {
            val min = 30L + idx * 2L
            if (step() != "HANDOFF") clientSays("ask-$idx", "atendente", min)
            assertEquals("HANDOFF", step())
            clientSays("zero-$idx", zero, min + 1)
            assertEquals("'$zero' devolve ao robô", "MAIN_MENU", step())
            assertNull("'$zero' limpa o aviso", posted())
        }
    }

    @Test fun `zero is accepted even when the 10 minute window is still open, and it is not a reminder`() = runBlocking {
        clientSays("ask", "atendente", 0)
        clientSays("zero", "0", 1)
        assertEquals(2, sent().size)
        assertTrue("o menu, não o lembrete", sent().last() != reminder)
        assertNull(posted())
    }

    @Test fun `a zero that is rolled back leaves the conversation waiting and the notice posted`() = runBlocking {
        clientSays("ask", "atendente", 0)
        t = clock + 60_000L
        proc(snapshotCurrent = { step() == "HANDOFF" }).process(batch(chat, event("zero", "0", t)))
        assertEquals("HANDOFF", step())
        assertNotNull("lote desfeito não tira o aviso", posted())
        assertEquals(listOf(confirmation), sent())
        assertEquals("HUMAN", bindings.get(chat)!!.attentionReason)
    }

    @Test fun `no operational quota means zero stays waiting, keeps the notice and sends nothing`() = runBlocking {
        clientSays("ask", "atendente", 0)
        val generation = bindings.get(chat)!!.automationSince
        repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) { settings.claimOperationalReply(chat, clock + 60_000L, generation) }
        val before = sent().size
        clientSays("zero", "0", 1)
        assertEquals(before, sent().size)
        assertEquals("HANDOFF", step())
        assertNotNull("o aviso continua", posted())
    }

    @Test fun `ping-pong between atendente and zero cannot beat the per-conversation quota`() = runBlocking {
        t = clock
        var i = 0
        repeat(15) {
            t += 10
            proc().process(batch(chat, event("p${i++}", "atendente", t)))
            t += 10
            proc().process(batch(chat, event("p${i++}", "0", t)))
        }
        assertTrue("a cota por conversa segue valendo: ${sent().size}", sent().size <= MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES)
    }

    // ---------- (d) a loja respondeu: silêncio de vez ----------

    @Test fun `once the store answers on WhatsApp the robot stays silent and zero does not bring it back`() = runBlocking {
        clientSays("ask", "atendente", 0)
        t = clock + 60_000L
        proc().process(batch(chat, event("store", "Oi, já vou te atender", t, own = true)))
        assertTrue("a loja respondeu: a conversa fica pausada", bindings.get(chat)!!.paused)
        assertEquals("HANDOFF", step())
        clientSays("late", "oi", 15)
        clientSays("zero", "0", 16)
        clientSays("late2", "alô", 40)
        assertEquals(listOf(confirmation), sent())
        assertEquals("HANDOFF", step())
        assertTrue(bindings.get(chat)!!.paused)
        assertNotNull("o aviso fica até o dono devolver", posted())
    }

    @Test fun `the owner's return button is what brings the robot back after the store answered`() = runBlocking {
        clientSays("ask", "atendente", 0)
        t = clock + 60_000L
        proc().process(batch(chat, event("store", "Oi, já vou te atender", t, own = true)))
        t = clock + 5 * 60_000L
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat, requireWaitingForStore = true, now = t))
        clientSays("back", "oi", 6)
        assertEquals(2, sent().size)
        assertEquals("MAIN_MENU", step())
    }

    @Test fun `the store speaking in the same batch as a client message wins over the reminder`() = runBlocking {
        clientSays("ask", "atendente", 0)
        t = clock + 12 * 60_000L
        proc().process(batch(chat, event("store", "já respondo", t - 1, own = true), event("client", "oi", t)))
        assertEquals(listOf(confirmation), sent())
        assertTrue(bindings.get(chat)!!.paused)
    }

    // ---------- (e) a armadilha: a fala do próprio robô NÃO é a loja ----------

    @Test fun `the echo of the robot's own confirmation does not pause the conversation`() = runBlocking {
        clientSays("ask", "atendente", 0)
        assertEquals("o robô realmente enviou antes do eco", listOf(confirmation), sent())
        t = clock + 2_000L
        // A notificação do WhatsApp mostra a fala do robô como "Você: ..." e junto vem a próxima mensagem do cliente.
        proc().process(batch(chat, event("echo-1", confirmation, t - 1, own = true), event("m2", "oi", t)))
        assertFalse("eco do robô não é a loja", bindings.get(chat)!!.paused)
        assertEquals("HANDOFF", step())
        assertEquals("a mensagem dentro dos 10 min segue em silêncio", 1, sent().size)
        // Eco sozinho, num lote só dele.
        t = clock + 3_000L
        proc().process(batch(chat, event("echo-2", confirmation, t, own = true)))
        assertFalse(bindings.get(chat)!!.paused)
    }

    @Test fun `the echo of a reminder does not pause either, and a real store message right after still does`() = runBlocking {
        clientSays("ask", "atendente", 0)
        clientSays("m11", "oi", 11)
        assertEquals(listOf(confirmation, reminder), sent())
        t = clock + 11 * 60_000L + 1_000L
        proc().process(batch(chat, event("echo-r", reminder, t, own = true)))
        assertFalse(bindings.get(chat)!!.paused)
        t += 1_000L
        proc().process(batch(chat, event("store", "Já te respondo", t, own = true)))
        assertTrue(bindings.get(chat)!!.paused)
    }

    @Test fun `the echo is recognised even when it comes back with the same text but different spacing`() = runBlocking {
        clientSays("ask", "atendente", 0)
        t = clock + 2_000L
        proc().process(batch(chat, event("echo", "  " + confirmation.replace(". Alguém", ".  Alguém") + "\n", t, own = true)))
        assertFalse(bindings.get(chat)!!.paused)
    }

    @Test fun `the echo of a notice whose send was cancelled while in flight is still the robot's own voice`() = runBlocking {
        clientSays("ask", "atendente", 0)
        // A fila marca CANCELLED com tentativa quando o envio estava em voo: a mensagem saiu, só o registro ficou assim.
        db.openHelper.writableDatabase.execSQL("UPDATE outbox SET state='CANCELLED', attempts=1 WHERE id='reply:ask'")
        t = clock + 2_000L
        proc().process(batch(chat, event("echo", confirmation, t, own = true)))
        assertFalse("eco de aviso cancelado em voo não pausa", bindings.get(chat)!!.paused)
        // Uma linha CANCELLED que nunca saiu (sem tentativa) NÃO é a voz do robô: a mesma fala vinda de fora pausa.
        db.openHelper.writableDatabase.execSQL("UPDATE outbox SET attempts=0 WHERE id='reply:ask'")
        t += 1_000L
        proc().process(batch(chat, event("echo2", confirmation, t, own = true)))
        assertTrue(bindings.get(chat)!!.paused)
    }

    // ---------- (f) tudo que já silencia o robô continua silenciando ----------

    @Test fun `with the global pause on, nothing is sent for a request, a reminder or a zero`() = runBlocking {
        settings.paused = true
        clientSays("ask", "atendente", 0)
        assertTrue(sent().isEmpty())
        assertNull("sem robô ligado nem a conversa vai a espera", db.dao().conversation(chat))
        assertTrue(db.dao().outboxMessages().isEmpty())

        settings.paused = false
        clientSays("ask2", "atendente", 1)
        assertEquals(listOf(confirmation), sent())
        settings.paused = true
        clientSays("m11", "oi", 12)
        clientSays("zero", "0", 13)
        assertEquals(listOf(confirmation), sent())
        assertEquals("HANDOFF", step())
        assertTrue("a pausa geral não foi mexida", settings.paused)
    }

    @Test fun `a global pause that lands while the confirmation waits for pacing cancels it`() = runBlocking {
        t = clock
        proc(pacing = ReplyPacing { settings.paused = true }).process(batch(chat, event("ask", "atendente", clock)))
        assertTrue(sent().isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:ask")?.state)
        assertEquals("HANDOFF", step())
    }

    @Test fun `a request answered by the owner before the confirmation is sent never sends the stale confirmation`() = runBlocking {
        t = clock
        proc(pacing = ReplyPacing {
            assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat, requireWaitingForStore = true, now = t))
        }).process(batch(chat, event("ask", "atendente", clock)))
        assertTrue(sent().isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:ask")?.state)
        assertNull(db.dao().conversation(chat))
    }

    @Test fun `a confirmation is not sent when the conversation was paused by the owner meanwhile`() = runBlocking {
        t = clock
        proc(pacing = ReplyPacing { bindings.pause(chat) }).process(batch(chat, event("ask", "atendente", clock)))
        assertTrue(sent().isEmpty())
        assertEquals("HANDOFF", step())
    }

    @Test fun `a reminder is held back by the per-conversation quota like any other reply`() = runBlocking {
        clientSays("ask", "atendente", 0)
        repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) {
            settings.claimOperationalReply(chat, clock + 11 * 60_000L, bindings.get(chat)!!.automationSince)
        }
        val before = sent().size
        clientSays("m11", "oi", 11)
        assertEquals(before, sent().size)
        assertEquals("HANDOFF", step())
        assertNull(db.dao().outboxMessage("reply:m11")?.takeIf { it.state == "SENT" })
    }

    // ---------- (g) evento repetido nunca gera resposta ----------

    @Test fun `a replayed request batch sends nothing more and the notice is not repeated`() = runBlocking {
        t = clock
        val same = batch(chat, event("ask", "atendente", clock))
        proc().process(same)
        proc().process(same)
        assertEquals(listOf(confirmation), sent())
        assertEquals(1, db.dao().outboxMessages().size)
        assertEquals(1, shadowManager().allNotifications.size)
    }

    @Test fun `two instances racing on the same request send the confirmation once`() = runBlocking {
        t = clock
        val same = batch(chat, event("race", "atendente", clock))
        coroutineScope {
            val one = async { proc().process(same) }
            val two = async { proc().process(same) }
            one.await(); two.await()
        }
        assertEquals(listOf(confirmation), sent())
    }

    // ---------- (h) "Pediu há X" não anda ----------

    @Test fun `neither the reminders nor the client's messages move the time of the request`() = runBlocking {
        clientSays("ask", "atendente", 0)
        val asked = bindings.get(chat)!!.attentionAt
        val sessionAt = requireNotNull(db.dao().conversation(chat)).updatedAt
        clientSays("m2", "oi", 2)
        clientSays("m11", "oi", 11)
        clientSays("m25", "oi", 25)
        assertEquals(listOf(confirmation, reminder, reminder), sent())
        assertEquals(asked, bindings.get(chat)!!.attentionAt)
        assertEquals(sessionAt, requireNotNull(db.dao().conversation(chat)).updatedAt)
    }

    // ---------- (i) bloqueada ----------

    @Test fun `a blocked conversation gets nothing, not even for a zero, and stays blocked`() = runBlocking {
        clientSays("ask", "atendente", 0)
        assertTrue(bindings.block(chat))
        val before = sent().size
        clientSays("b1", "oi", 20)
        clientSays("b2", "0", 21)
        assertEquals(before, sent().size)
        assertTrue(bindings.get(chat)!!.blocked)
        assertNull(posted())
    }

    // ---------- as camadas de envio: só o aviso e o lembrete passam enquanto a loja não responde ----------

    @Test fun `a stale ordinary reply left pending while the conversation waits is cancelled and never sent`() = runBlocking {
        clientSays("ask", "atendente", 0)
        db.dao().enqueue(OutboxEntity("reply:stale", chat, "menu velho", "reply:stale"))
        clientSays("m11", "oi", 11)
        assertEquals(listOf(confirmation, reminder), sent())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:stale")?.state)
    }

    @Test fun `the dispatcher lets only a handoff or wait row out of a waiting conversation`() = runBlocking {
        clientSays("ask", "atendente", 0)
        val dispatcher = OutboxDispatcher(db, fake, pauseGate = { false })
        db.dao().enqueue(OutboxEntity("reply:ordinary", chat, "resposta comum", "reply:ordinary"))
        assertNull("resposta comum não sai enquanto espera a loja", dispatcher.dispatch("reply:ordinary"))
        assertEquals("PENDING", db.dao().outboxMessage("reply:ordinary")?.state)
        db.dao().enqueue(OutboxEntity("reply:w", chat, reminder, HumanWaiting.waitKey(chat, t, "w")))
        assertEquals(SendResult.Sent, dispatcher.dispatch("reply:w"))
        assertTrue(sent().contains(reminder))
        // Devolvida ao robô (nada mais espera): o aviso ficou velho e não sai.
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat, requireWaitingForStore = true, now = clock + 1))
        db.dao().enqueue(OutboxEntity("reply:old", chat, reminder, HumanWaiting.waitKey(chat, t, "old")))
        val before = sent().size
        assertNull(dispatcher.dispatch("reply:old"))
        assertEquals(before, sent().size)
    }

    @Test fun `deliverIfCurrent lets only the row being sent through a waiting conversation, and only when it is a claimed handoff or wait row`() = runBlocking {
        clientSays("ask", "atendente", 0)
        val binding = requireNotNull(bindings.get(chat))
        var effects = 0
        suspend fun attempt(sending: String?) =
            if (sending == null) bindings.deliverIfCurrent(binding, { true }) { effects++; SendResult.Sent }
            else withContext(OutboxSend(sending)) { bindings.deliverIfCurrent(binding, { true }) { effects++; SendResult.Sent } }

        assertTrue("sem linha em voo, a espera continua calando", attempt(null) is SendResult.Unavailable)
        // Linha velha esquecida em UNCERTAIN por uma queda: existe, mas NÃO é a que está saindo.
        db.dao().enqueue(OutboxEntity("reply:stale", chat, reminder, "handoff:$chat:$clock:stale", state = "UNCERTAIN", attempts = 1))
        db.dao().enqueue(OutboxEntity("reply:normal", chat, "menu", "reply:normal", state = "UNCERTAIN", attempts = 1))
        assertTrue("uma resposta comum não abre a porta, mesmo com aviso velho em UNCERTAIN", attempt("reply:normal") is SendResult.Unavailable)
        assertTrue("sem dizer qual linha sai, a linha velha não abre a porta", attempt(null) is SendResult.Unavailable)
        db.dao().enqueue(OutboxEntity("reply:y", chat, reminder, "handoff:$chat:$clock:y", state = "UNCERTAIN", attempts = 1))
        assertEquals(SendResult.Sent, attempt("reply:y"))
        assertEquals(1, effects)
        db.dao().enqueue(OutboxEntity("reply:pending", chat, reminder, "handoff:$chat:$clock:p", state = "PENDING"))
        assertTrue("linha que não foi reivindicada não abre a porta", attempt("reply:pending") is SendResult.Unavailable)
        db.dao().enqueue(OutboxEntity("reply:other", otherChat, reminder, "handoff:$otherChat:$clock:o", state = "UNCERTAIN", attempts = 1))
        assertTrue("linha de outra conversa não abre a porta", attempt("reply:other") is SendResult.Unavailable)

        db.dao().saveMessagingBinding(binding.copy(paused = true))
        assertTrue("a loja respondeu: nem o aviso passa", attempt("reply:y") is SendResult.Unavailable)
        db.dao().saveMessagingBinding(binding.copy(paused = false))
        assertEquals(1, effects)
    }

    @Test fun `the coroutine context element that names the row being sent survives a database transaction`() = runBlocking {
        val seen = withContext(OutboxSend("reply:probe")) {
            db.withTransaction { currentCoroutineContext()[OutboxSend]?.outboxId }
        }
        assertEquals("reply:probe", seen)
    }

    @Test fun `a loop handoff is not a wait, its farewell still goes out and nothing waits`() = runBlocking {
        // Três respostas que o robô não entende seguidas: o robô avisa e passa a conversa para a loja SEM ser um pedido.
        say(chat, "Oi")
        val before = sent().size
        clientSays("l1", "xyz", 1)
        clientSays("l2", "xyz", 2)
        clientSays("l3", "xyz", 3)
        assertTrue("o robô respondeu ao cliente antes de parar", sent().size > before)
        assertNull("não é pedido de pessoa: nenhum aviso de espera", posted())
        assertTrue(bindings.get(chat)!!.attentionReason != "HUMAN")
    }

    // ---------- o aviso ao dono: toca uma vez por 30 min, sempre aparece ----------

    /**
     * Toca (som/vibração) ou não: pergunta ao PRÓPRIO Android. `Notification.suppressAlertingDueToGrouping()` é a regra que o
     * NotificationManagerService aplica (resumo/filho do grupo x `groupAlertBehavior`), e o Robolectric roda o código real do
     * framework. Olhar só `groupAlertBehavior` aprovava aviso com comportamento "só o resumo toca" mas SEM grupo, que o
     * sistema ainda deixaria tocar. O método é oculto (@hide): se sumir numa versão nova, o teste falha alto em vez de passar.
     */
    private fun rings(n: Notification?): Boolean {
        if (n == null) return false
        val suppressed = Notification::class.java.getMethod("suppressAlertingDueToGrouping").invoke(n) as Boolean
        return !suppressed
    }

    /** Aviso silencioso de verdade: fica na bandeja, não toca, e é pelo grupo "silent" que o sistema o cala. */
    private fun assertQuietButShown(message: String, n: Notification?) {
        assertNotNull("$message: o aviso tem de estar na bandeja", n)
        assertFalse("$message: não pode tocar", rings(n))
        assertEquals("$message: calado pelo grupo silencioso", NotificationCompat.GROUP_KEY_SILENT, n!!.group)
    }

    @Test fun `asking and zero over and over within minutes always shows who waits but rings the phone once and never resets the quota`() = runBlocking {
        val generation = bindings.get(chat)!!.automationSince
        clientSays("a1", "atendente", 0)
        assertTrue("o primeiro pedido toca", rings(posted()))
        clientSays("z1", "0", 1)
        assertNull("o cliente voltou ao robô: nada espera", posted())
        clientSays("a2", "atendente", 2)
        assertQuietButShown("dentro dos 30 min", posted())
        clientSays("z2", "0", 3)
        clientSays("a3", "atendente", 4)
        assertQuietButShown("terceiro pedido", posted())
        assertEquals("o \"0\" do cliente não anda a geração", generation, bindings.get(chat)!!.automationSince)
        // Passados 30 min do último toque, volta a tocar.
        clientSays("z3", "0", 5)
        clientSays("a4", "atendente", 40)
        assertTrue(rings(posted()))
    }

    @Test fun `when the owner gives the conversation back, the same client asking again within 30 minutes rings again`() = runBlocking {
        clientSays("a1", "atendente", 0)
        assertTrue(rings(posted()))
        t = clock + 5 * 60_000L
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat, requireWaitingForStore = true, now = t))
        assertNull(posted())
        clientSays("a2", "atendente", 20)
        assertEquals("HANDOFF", step())
        assertTrue("o dono devolveu: o novo pedido volta a tocar", rings(posted()))
    }

    @Test fun `the owner returning one conversation does not reset the ring limit of another`() = runBlocking {
        clientSays("a1", "atendente", 0)
        clientSays("o1", "atendente", 1, otherChat)
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(otherChat, requireWaitingForStore = true, now = clock + 120_000L))
        clientSays("z1", "0", 3)
        clientSays("a2", "atendente", 4)
        assertQuietButShown("a outra conversa não reiniciou o limite desta", posted())
    }

    // ---------- a regra pura que lê a fila ----------

    @Test fun `plan reads the last robot message from the key, ignores rows that never left and counts reminders since the last request`() {
        fun row(key: String, state: String, attempts: Int = 0) = OutboxEntity("id-$key", chat, "x", key, state = state, attempts = attempts)
        val now = 100 * 60_000L
        val newestFirst = listOf(
            row(HumanWaiting.waitKey(chat, 50 * 60_000L, "c"), "SENT"),
            row(HumanWaiting.waitKey(chat, 30 * 60_000L, "b"), "FAILED"),
            row(HumanWaiting.waitKey(chat, 20 * 60_000L, "a"), "CANCELLED", attempts = 0),
            row(HumanWaiting.handoffKey(chat, 0L, "ask"), "SENT"),
            row(HumanWaiting.waitKey(chat, -1L, "older-wait"), "SENT"),
        )
        val plan = HumanWaiting.plan(newestFirst, chat, now)
        assertNull(plan.carry)
        assertTrue("passaram 50 min do último lembrete", plan.reminderDue)

        val recent = listOf(row(HumanWaiting.waitKey(chat, now - 60_000L, "r"), "SENT"))
        assertFalse(HumanWaiting.plan(recent, chat, now).reminderDue)
        val acknowledged = recent.map { it.copy(state = "FAILED", nextAttemptAt = OUTBOX_ACKNOWLEDGED_UNCERTAIN) }
        assertFalse("incerta que a dona já conferiu pode ter saído: conta", HumanWaiting.plan(acknowledged, chat, now).reminderDue)
        val failed = recent.map { it.copy(state = "FAILED") }
        assertTrue("falha de verdade não conta", HumanWaiting.plan(failed, chat, now).reminderDue)
        val future = listOf(row(HumanWaiting.waitKey(chat, now + 60_000L, "f"), "SENT"))
        assertFalse("relógio recuado: na dúvida, calado", HumanWaiting.plan(future, chat, now).reminderDue)
        val carried = listOf(row(HumanWaiting.waitKey(chat, 0L, "p"), "PENDING"))
        assertEquals("id-wait:$chat:0:p", HumanWaiting.plan(carried, chat, now).carry?.id)
        assertFalse("o pendente sai no lugar de um lembrete novo", HumanWaiting.plan(carried, chat, now).reminderDue)
        val otherConversation = listOf(row(HumanWaiting.waitKey(otherChat, now - 1L, "z"), "SENT"))
        assertTrue("hora de outra conversa não conta", HumanWaiting.plan(otherConversation, chat, now).reminderDue)
    }

    private fun shadowManager() = org.robolectric.Shadows.shadowOf(manager)

    // ---------- janela dos 10 minutos conta de quando a mensagem SAIU; esperas antigas; lembrete recusado; nome ----------

    /** Adia a confirmação do pedido: a notificação foi trocada enquanto o robô esperava o ritmo de resposta. */
    private suspend fun askAndDefer(id: String, atMinutes: Long) {
        t = clock + atMinutes * 60_000L
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event(id, "atendente", t)))
    }

    @Test fun `a request that was deferred and only goes out 10 minutes later starts the reminder window when it really left`() = runBlocking {
        askAndDefer("ask", 0)
        assertTrue(sent().isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:ask")?.state)
        clientSays("bubble", "alô?", 10)
        assertEquals("o aviso adiado sai no balão seguinte", listOf(confirmation), sent())
        t += 1_000L
        proc().process(batch(chat, event("again", "aguardo", t)))
        assertEquals("um segundo depois do aviso NÃO vem lembrete", listOf(confirmation), sent())
        clientSays("m19", "oi", 19)
        assertEquals("9 min depois do aviso ainda é silêncio", listOf(confirmation), sent())
        clientSays("m21", "oi", 21)
        assertEquals("10 min depois de quando o aviso saiu, sai o lembrete", listOf(confirmation, reminder), sent())
    }

    @Test fun `a reminder that was deferred and only goes out later also restarts the window`() = runBlocking {
        clientSays("ask", "atendente", 0)
        t = clock + 11 * 60_000L
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("m11", "oi", t)))
        assertEquals(listOf(confirmation), sent())
        assertEquals("PENDING", db.dao().outboxMessage("reply:m11")?.state)
        clientSays("m25", "oi?", 25)
        assertEquals("o lembrete adiado sai", listOf(confirmation, reminder), sent())
        t += 1_000L
        proc().process(batch(chat, event("m25b", "oi??", t)))
        assertEquals("um segundo depois do lembrete não vem outro", listOf(confirmation, reminder), sent())
        clientSays("m36", "oi", 36)
        assertEquals("10 min depois de quando ele saiu, sim", listOf(confirmation, reminder, reminder), sent())
    }

    @Test fun `a previous wait recorded while the clock was ahead does not silence the reminders of the new wait`() = runBlocking {
        t = clock + 2 * 3_600_000L
        proc().process(batch(chat, event("ask1", "atendente", t)))
        assertEquals(listOf(confirmation), sent())
        t = clock
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat, requireWaitingForStore = true, now = t))
        clientSays("ask2", "atendente", 1)
        assertEquals(listOf(confirmation, confirmation), sent())
        clientSays("m5", "oi", 5)
        assertEquals("dentro dos 10 min da NOVA espera segue calado", 2, sent().size)
        clientSays("m15", "tem alguém aí?", 15)
        assertEquals("14 min depois do aviso da nova espera: lembrete", listOf(confirmation, confirmation, reminder), sent())
    }

    /** Recusa só o PRÓXIMO envio como a cota de envio faria (`Unavailable` = nenhum efeito externo). */
    private inner class QuotaOnce : MessagingAdapter {
        var refuse = false
        override suspend fun send(conversationId: String, body: String): SendResult =
            if (refuse) {
                refuse = false
                SendResult.Unavailable(MessagingSettings.RATE_LIMIT_UNAVAILABLE_REASON)
            } else gated.send(conversationId, body)
    }

    @Test fun `a reminder refused before leaving does not burn the quota nor start the 10 minute silence`() = runBlocking {
        val adapter = QuotaOnce()
        clientSays("ask", "atendente", 0)
        t = clock + 11 * 60_000L
        adapter.refuse = true
        proc(adapter = adapter).process(batch(chat, event("m11", "oi", t)))
        val refused = requireNotNull(db.dao().outboxMessage("reply:m11"))
        assertEquals("CANCELLED", refused.state)
        assertEquals("a tentativa foi gravada, mas nada saiu", 1, refused.attempts)
        assertEquals(listOf(confirmation), sent())
        clientSays("m12", "oi?", 12)
        assertEquals(listOf(confirmation, reminder), sent())
        clientSays("m23", "oi", 23)
        clientSays("m34", "oi", 34)
        clientSays("m45", "oi", 45)
        assertEquals("os 3 lembretes continuam todos disponíveis", listOf(confirmation, reminder, reminder, reminder), sent())
    }

    @Test fun `a reminder whose send blew up in flight stays uncertain and still counts as sent`() = runBlocking {
        clientSays("ask", "atendente", 0)
        t = clock + 11 * 60_000L
        val boom = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult = throw IllegalStateException("morreu no meio do envio")
        }
        proc(adapter = boom).process(batch(chat, event("m11", "oi", t)))
        val row = requireNotNull(db.dao().outboxMessage("reply:m11"))
        assertEquals("UNCERTAIN", row.state)
        assertEquals(1, row.attempts)
        clientSays("m12", "oi?", 12)
        assertEquals("na dúvida se saiu, o robô não repete em 1 minuto", listOf(confirmation), sent())
    }

    // Cliente novo (nome ainda não confirmado) que pediu a loja na primeira mensagem NUNCA viu "qual é o seu nome?".
    private val fresh = "wa:" + "d".repeat(64)
    private suspend fun clientOf(chatId: String) = requireNotNull(db.dao().client(requireNotNull(bindings.get(chatId)?.clientId)))

    private suspend fun newContactAsksForTheStore() {
        bindings.observe(fresh, "Visitante", clock)
        clientSays("n1", "atendente", 0, fresh)
        assertEquals("HANDOFF", step(fresh))
        assertEquals(listOf(confirmation), sent())
    }

    @Test fun `zero plus a word in the same batch asks the name instead of saving the word as the name`() = runBlocking {
        newContactAsksForTheStore()
        t = clock + 2 * 60_000L
        proc().process(batch(fresh, event("z", "0", t - 1), event("w", "Corte", t)))
        val client = clientOf(fresh)
        assertFalse("a palavra não pode virar o nome", client.nameConfirmed)
        assertTrue(client.name != "Corte")
        assertEquals("ASK_NAME", step(fresh))
        assertTrue("a pergunta do nome sai: ${sent()}", sent().last().contains("qual é o seu *nome*"))
        assertFalse(sent().any { it.contains("Prazer") })
    }

    @Test fun `the same holds after a reminder was sent during the wait`() = runBlocking {
        newContactAsksForTheStore()
        clientSays("n2", "oi", 11, fresh)
        assertEquals(listOf(confirmation, reminder), sent())
        t = clock + 12 * 60_000L
        proc().process(batch(fresh, event("z", "0", t - 1), event("w", "Barba", t)))
        assertFalse(clientOf(fresh).nameConfirmed)
        assertEquals("ASK_NAME", step(fresh))
        assertTrue(sent().last().contains("qual é o seu *nome*"))
    }

    @Test fun `once the name question really reached the client, the next word is his name`() = runBlocking {
        newContactAsksForTheStore()
        clientSays("z", "0", 2, fresh)
        assertTrue("a pergunta chegou ao cliente", sent().last().contains("qual é o seu *nome*"))
        clientSays("w", "Maria", 3, fresh)
        val client = clientOf(fresh)
        assertTrue(client.nameConfirmed)
        assertEquals("Maria", client.name)
    }

    // ---------- a pausa da loja volta sozinha 1 hora depois da última fala dela ----------

    @Test fun `a request nobody answered stays with the store for three hours, then a new message is served again`() = runBlocking {
        clientSays("ask", "atendente", 0)
        assertEquals("HANDOFF", step())
        assertFalse(bindings.get(chat)!!.paused)
        assertEquals(0L, bindings.get(chat)!!.pausedAt)

        clientSays("late-1", "tem alguém aí?", 61)
        clientSays("late-2", "oi", 200)
        assertEquals("sem resposta da loja o pedido continua parado na loja", "HANDOFF", step())
        assertEquals("HUMAN", bindings.get(chat)!!.attentionReason)
        assertFalse(bindings.get(chat)!!.paused)
        assertEquals(0L, bindings.get(chat)!!.pausedAt)
        assertNotNull("o aviso do dono continua na bandeja", posted())
        // Só o aviso e os lembretes (no máximo 3) saíram: nenhum menu do robô por cima do pedido.
        assertTrue(sent().all { it == confirmation || it == reminder })

        clientSays("late-3", "por favor", 500)
        assertTrue("cinco horas depois ninguém fica falando sozinho", step() != "HANDOFF")
        assertNull(bindings.get(chat)!!.attentionReason)
    }

    @Test fun `once the store answered, the first client message after 1 hour brings the robot back with a clean slate and takes the notice away`() = runBlocking {
        clientSays("ask", "atendente", 0)
        t = clock + 60_000L
        proc().process(batch(chat, event("store", "Oi, já vou te atender", t, own = true)))
        val answeredAt = t
        assertTrue(bindings.get(chat)!!.paused)
        assertEquals(answeredAt, bindings.get(chat)!!.pausedAt)
        assertEquals("HANDOFF", step())

        // 59 min depois da fala da loja: segue calado e a conversa ainda espera a loja.
        clientSays("c-59", "oi", 60)
        assertEquals(listOf(confirmation), sent())
        assertEquals("HANDOFF", step())
        assertNotNull(posted())

        // 61 min depois da fala da loja: o robô volta sozinho, responde com o menu e o aviso sai da bandeja.
        clientSays("c-62", "oi", 62)
        val resumed = requireNotNull(bindings.get(chat))
        assertFalse(resumed.paused)
        assertEquals(0L, resumed.pausedAt)
        assertNull("o motivo de atenção sai junto", resumed.attentionReason)
        assertEquals("MAIN_MENU", step())
        assertEquals(2, sent().size)
        assertNull("o aviso de pedido sai da bandeja depois da volta", posted())
    }

    @Test fun `a limit pause over a request still waiting for the store never expires and the store's own message starts the hour`() = runBlocking {
        clientSays("ask", "atendente", 0)
        repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) {
            settings.claimOperationalReply(chat, clock + 11 * 60_000L, bindings.get(chat)!!.automationSince)
        }
        // O lembrete devido bate na cota por conversa e pausa a conversa.
        clientSays("m11", "oi", 11)
        val limited = requireNotNull(bindings.get(chat))
        assertTrue("o limite pausou a conversa", limited.paused)
        assertEquals("HANDOFF", step())
        assertEquals("pedido sem resposta da loja: a pausa do limite não tem hora", 0L, limited.pausedAt)
        assertTrue("é a pausa por limite (precisa de você)", limited.invalidStreak >= OperationalMessageProcessor.LOOP_BREAKER_LIMIT)

        // Horas depois o cliente escreve de novo e o robô NÃO volta por cima do pedido.
        val repliesBefore = sent().size
        clientSays("m300", "alô", 300)
        assertEquals(repliesBefore, sent().size)
        assertEquals("HANDOFF", step())
        assertTrue(bindings.get(chat)!!.paused)

        // A loja responde: a fala dela grava a hora, e uma hora depois o robô volta.
        t = clock + 301 * 60_000L
        proc().process(batch(chat, event("store", "Oi, já te atendo", t, own = true)))
        val storeAnswered = requireNotNull(bindings.get(chat))
        assertEquals("a fala da loja, DEPOIS do limite, grava a hora (não fica sem resposta para sempre)", t, storeAnswered.pausedAt)
        assertTrue(storeAnswered.paused)
        clientSays("m360", "oi", 360)
        assertEquals("a loja falou há 59 min: ainda é a hora dela", "HANDOFF", step())
        clientSays("m362", "oi", 362)
        val resumed = requireNotNull(bindings.get(chat))
        assertFalse(resumed.paused)
        assertEquals(0L, resumed.pausedAt)
        assertEquals("a volta zera o contador do limite", 0, resumed.invalidStreak)
        assertNull(resumed.attentionReason)
        assertEquals("MAIN_MENU", step())
    }

    @Test fun `LeftWaiting from the automatic return clears the ring limit like the owner's button, the client's own zero keeps it`() = runBlocking {
        val throttle = StoreRequestThrottle(context)
        throttle.record(chat, clock)
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.LeftWaiting(chat))
        assertFalse("o zero do cliente só tira o aviso", throttle.allows(chat, clock + 60_000L))
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.LeftWaiting(chat, resetThrottle = true))
        assertTrue("a volta automática age como o Devolver", throttle.allows(chat, clock + 60_000L))
    }
}
