package com.barberflow.app.messaging

import androidx.sqlite.db.SimpleSQLiteQuery
import com.barberflow.app.conversation.HumanWaiting
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/**
 * Caça E (20/12/2026), vinda do Barber Flow: achados da revisão da Adega 0.3.3 sobre a pausa da conversa e o pedido de
 * uma pessoa da loja. Cada teste falha no código anterior à correção que ele cobre. Relógio `t` da base; nenhum teste
 * depende de outro. Banco, motor da adega e processador são os de verdade; só nomes inventados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CacaETest : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private var t: Long = clock
    private var expected: ConversationBinding? = null

    /** O mesmo caminho do aparelho: o envio só sai se `deliverIfCurrent` deixar (vínculo, pausa, sessão). */
    private val gated = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String): SendResult = deliverOperationalReply(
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
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { true },
    ) = OperationalMessageProcessor(
        db = db,
        adapter = gated,
        enabled = { !settings.paused },
        now = { t },
        onDispatch = { expected = it },
        settings = settings,
        replyPacing = pacing,
        snapshotCurrent = snapshotCurrent,
        conversationEngine = orderEngine(),
        onOwnerNotice = { notice -> OwnerNoticeDelivery.deliver(context, db, notice) },
    )

    private val hour = 60 * 60_000L

    private fun sent(): List<String> = fake.sent.map { it.second }

    private fun eventSeen(key: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(key)),
        ).use { it.moveToFirst() }

    @Before fun setupCacaE() {
        settings = MessagingSettings(context).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        t = clock
        expected = null
    }

    @After fun teardownCacaE() {
        settings.setListenerConnected(false)
    }

    /** Roteiro até o resumo do pedido: o próximo "1" grava o pedido e deixa a confirmação na fila. */
    private suspend fun goToReview() {
        for (text in untilReview) {
            t += 1_000L
            val at = t
            assertEquals(SendResult.Sent, proc().process(batch(chat, event("pre-${++eventSeq}", text, time = at))))
        }
        assertEquals("REVIEW", db.dao().conversation(chat)?.step)
        fake.sent.clear()
    }

    // ---------- Achado 2: confirmação E aviso da loja saem juntos quando o último balão foi apagado ----------

    @Test fun `caca E2 - last balloon deleted still sends the order confirmation and the store notice`() = runBlocking {
        goToReview()
        t += 1_000L
        val ts1 = t
        val m1 = event("e2-m1", "1", time = ts1)
        var valid = true
        assertNull(proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, m1)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:e2-m1")?.state)

        t = ts1 + 2_000L
        val ts2 = t
        val m2 = event("e2-m2", "atendente", time = ts2)
        valid = true
        assertNull(proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, m1, m2)))
        assertEquals("HANDOFF", db.dao().conversation(chat)?.step)

        t = ts2 + 2_000L
        val ts3 = t
        val m3 = event("e2-m3", "alô?", time = ts3)
        valid = true
        assertNull(proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, m1, m2, m3)))
        assertEquals(ts3, db.dao().messagingBinding(chat)?.lastProcessedAt)
        val pendingBefore = db.dao().pendingOutboxForConversation(chat)
        assertTrue("aviso pendente: $pendingBefore", pendingBefore.any { HumanWaiting.isNotice(it.deduplicationKey) })
        assertTrue("confirmação pendente: $pendingBefore", pendingBefore.any { it.id == "reply:e2-m1" })
        assertTrue(sent().isEmpty())

        // O cliente apaga o balão 3 durante a espera: m1 e m2 seguem intactos.
        t = ts3 + 1_000L
        val deleted = event("e2-m3-gone", "🚫 Mensagem apagada", time = ts3, mediaKind = MediaKind.DELETED)
        proc().process(batch(chat, m1, m2, deleted))
        val all = sent().joinToString(" || ")
        assertTrue("a confirmação do pedido tem que sair: $all", all.contains("Pedido"))
        assertTrue("o aviso da loja tem que sair: $all", all.contains("Já avisei a *Adega do Zé*"))
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
        assertEquals(1, allOrders().size)
    }

    @Test fun `the robot coming back one hour after the loop breaker warns the store about a confirmation that never left`() = runBlocking {
        goToReview()
        t += 1_000L
        val ts1 = t
        var valid = true
        assertNull(proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("lw-m1", "1", time = ts1))))
        assertEquals("PENDING", db.dao().outboxMessage("reply:lw-m1")?.state)
        db.dao().saveConversation(db.dao().conversation(chat)!!.copy(step = "HANDOFF"))
        db.dao().saveMessagingBinding(db.dao().messagingBinding(chat)!!.copy(attentionReason = "LOOP", attentionAt = ts1))

        t = ts1 + hour + 1_000L
        proc().process(batch(chat, event("lw-m2", "oi", time = t)))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:lw-m1")?.state)
        assertTrue("a loja precisa saber que a confirmação não saiu", settings.isConfirmationWarningRecorded("reply:lw-m1"))
        assertEquals("o robô voltou", 1, sent().size)
        assertEquals(1, allOrders().size)
    }

    // ---------- Achado 3: segunda fala da dona (notificação dispensada) renova a hora da pausa ----------

    @Test fun `caca E3 - second owner speech in a dismissed notification renews the one hour pause`() = runBlocking {
        t = clock
        val first = event("e3-own1", "Pode deixar que eu atendo", own = true, time = t - 1_000L)
        assertNull(proc(snapshotCurrent = { false }).process(batch(chat, first)))
        assertTrue(db.dao().messagingBinding(chat)!!.pausedAt >= first.timestamp)

        t = clock + 50 * 60_000L
        val second = event("e3-own2", "Já estou vendo seu pedido", own = true, time = t - 1_000L)
        assertNull(proc(snapshotCurrent = { false }).process(batch(chat, first, second)))
        assertTrue("a pausa conta da última fala", db.dao().messagingBinding(chat)!!.pausedAt >= second.timestamp)

        // 61 min depois da 1ª fala, 11 min depois da 2ª: o robô continua calado.
        t = clock + 61 * 60_000L
        assertNull(proc().process(batch(chat, first, second, event("e3-m1", "oi", time = t - 500L))))
        assertTrue(fake.sent.isEmpty())
        assertTrue(db.dao().messagingBinding(chat)!!.paused)
    }

    @Test fun `caca E3 - expired pause - owner speech in a dismissed notification opens a new pause counted from it`() = runBlocking {
        t = clock
        assertTrue(bindings.pause(chat, now = clock - 2 * hour))
        val speech = event("e3e-own", "Pode deixar que eu atendo", own = true, time = t - 1_000L)
        assertNull(proc(snapshotCurrent = { false }).process(batch(chat, speech)))
        assertTrue("a pausa nova conta da fala", db.dao().messagingBinding(chat)!!.pausedAt >= speech.timestamp)

        // 30 min depois a mensagem do cliente continua sem resposta: a hora da dona ainda não acabou.
        t = clock + 30 * 60_000L
        assertNull(proc().process(batch(chat, event("e3e-m1", "oi", time = t - 500L))))
        assertTrue(fake.sent.isEmpty())
        assertTrue(db.dao().messagingBinding(chat)!!.paused)
    }

    // Caça G4 (20/12/2026) INVERTEU este teste: ele travava "pausa sem prazo não ganha prazo pela notificação dispensada",
    // mas o caminho normal dá a hora a ela (pausa sem prazo + fala da dona = 1 hora contada da fala) e deixar a conversa presa
    // sem prazo só porque a notificação sumiu era a diferença. O cliente ligado a outra conversa continua sem prazo (teste abaixo).
    @Test fun `caca E3 - pause without deadline gets the one hour from the owner speech in a dismissed notification (caca G4)`() = runBlocking {
        t = clock
        db.dao().saveMessagingBinding(db.dao().messagingBinding(chat)!!.copy(paused = true, pausedAt = 0L))
        val own = event("e3c-own", "Já falo com você", own = true, time = t - 1_000L)
        proc(snapshotCurrent = { false }).process(batch(chat, own))
        assertEquals(own.timestamp, db.dao().messagingBinding(chat)?.pausedAt)
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `caca E3 - control - client linked to another chat keeps the pause without deadline`() = runBlocking {
        t = clock
        db.dao().saveMessagingBinding(db.dao().messagingBinding(otherChat)!!.copy(clientId = "client", paused = true, pausedAt = 0L))
        db.dao().saveMessagingBinding(db.dao().messagingBinding(chat)!!.copy(paused = true, pausedAt = 5_000L))
        proc(snapshotCurrent = { false }).process(batch(chat, event("e3d-own", "Já falo com você", own = true, time = t - 1_000L)))
        assertEquals(5_000L, db.dao().messagingBinding(chat)?.pausedAt)
    }

    // ---------- Achado 4: pausa global do robô não impede gravar a pausa da conversa ----------

    @Test fun `caca E4 - owner speech in a dismissed notification pauses the chat even while the robot is paused`() = runBlocking {
        settings.paused = true
        val own = event("e4-own", "Pode deixar que eu atendo", own = true, time = t - 1_000L)
        assertNull(proc(snapshotCurrent = { false }).process(batch(chat, own)))
        assertTrue("a fala da dona tem que pausar a conversa no banco", db.dao().messagingBinding(chat)!!.paused)
    }

    @Test fun `caca E4 - service path records the owner speech while the robot is paused`() = runBlocking {
        settings.paused = true
        val own = event("e4b-own", "Pode deixar que eu atendo", own = true, time = t - 1_000L)
        proc().recordOwnerSpeechOfStaleBatch(batch(chat, own))
        assertTrue(db.dao().messagingBinding(chat)!!.paused)
    }

    @Test fun `caca E4 - control - normal path already pauses the chat while the robot is paused`() = runBlocking {
        settings.paused = true
        val own = event("e4c-own", "Pode deixar que eu atendo", own = true, time = t - 1_000L)
        assertNull(proc().process(batch(chat, own)))
        assertTrue(db.dao().messagingBinding(chat)!!.paused)
    }

    // Caça G3 (20/12/2026) INVERTEU este teste: ele travava "ouvinte caído adia a fala da dona para a releitura da bandeja",
    // mas de uma notificação DISPENSADA a fala não volta na releitura e se perdia (o robô respondia por cima da dona na
    // próxima mensagem). Agora grava e pausa com prazo; a releitura (notificação só ilegível) traz a mesma fala já gravada
    // e não pausa de novo (provado em CacaGTest, caça G3).
    @Test fun `caca E4 - listener dropped - records the owner speech of a dismissed notification (caca G3)`() = runBlocking {
        settings.setListenerConnected(false)
        val own = event("e4d-own", "Pode deixar que eu atendo", own = true, time = t - 1_000L)
        // No serviço, authorized() é falso com o ouvinte caído.
        OperationalMessageProcessor(db, gated, { false }, now = { t }, settings = settings).recordOwnerSpeechOfStaleBatch(batch(chat, own))
        assertTrue(db.dao().messagingBinding(chat)!!.paused)
        assertTrue(eventSeen("e4d-own"))
        assertTrue(fake.sent.isEmpty())
    }

    // ---------- Achado 5: pausa vencida + queda do ouvinte no meio não queima a mensagem do cliente ----------

    @Test fun `caca E5 - expired pause and listener drop in the middle do not burn the client message`() = runBlocking {
        t = clock
        assertTrue(bindings.pause(chat, now = t - 2 * hour))
        settings.setListenerConnected(false)
        val calls = AtomicInteger(0)
        val dropping = OperationalMessageProcessor(
            db, gated, { calls.getAndIncrement() == 0 }, now = { t }, onDispatch = { expected = it }, settings = settings,
            conversationEngine = orderEngine(),
        )
        val m = event("e5-m1", "oi", time = t - 1_000L)
        assertNull(dropping.process(batch(chat, m)))
        assertFalse("a mensagem do cliente não pode ser marcada como vista", eventSeen("e5-m1"))
        assertTrue(db.dao().messagingBinding(chat)!!.paused)

        // O ouvinte volta e a releitura da bandeja traz a mensagem: a pausa venceu e o robô responde.
        settings.setListenerConnected(true)
        t += 2_000L
        assertEquals(SendResult.Sent, proc().process(batch(chat, m)))
        assertEquals(1, fake.sent.size)
    }

    @Test fun `caca E5 - control - expired pause with the robot really off still records and stays silent`() = runBlocking {
        t = clock
        assertTrue(bindings.pause(chat, now = t - 2 * hour))
        val calls = AtomicInteger(0)
        val off = OperationalMessageProcessor(
            db, gated, { calls.getAndIncrement() == 0 }, now = { t }, onDispatch = { expected = it }, settings = settings,
            conversationEngine = orderEngine(),
        )
        assertNull(off.process(batch(chat, event("e5c-m1", "oi", time = t - 1_000L))))
        assertTrue(eventSeen("e5c-m1"))
        assertTrue(fake.sent.isEmpty())
    }

    // ---------- Achado 7: a hora da pausa conta da fala da dona, não de quando o robô a viu ----------

    @Test fun `caca E7 - pause counts one hour from the owner speech even when the robot sees it late`() = runBlocking {
        t = clock
        val speech = event("e7-own", "Pode deixar que eu atendo", own = true, time = clock - 40 * 60_000L)
        assertNull(proc().process(batch(chat, speech, event("e7-m1", "oi", time = clock - 500L))))
        assertEquals("a pausa conta da fala, não do momento em que o robô a viu", speech.timestamp, db.dao().messagingBinding(chat)?.pausedAt)
        assertTrue(db.dao().messagingBinding(chat)!!.paused)

        // 61 min depois da fala (21 depois de o robô vê-la): a hora acabou e o robô volta.
        t = speech.timestamp + 61 * 60_000L
        assertEquals(SendResult.Sent, proc().process(batch(chat, event("e7-m2", "oi", time = t - 500L))))
        assertEquals(1, fake.sent.size)
    }

    @Test fun `caca E7 - same rule for a dismissed notification handled by the service path`() = runBlocking {
        t = clock
        val speech = event("e7b-own", "Pode deixar que eu atendo", own = true, time = clock - 40 * 60_000L)
        proc().recordOwnerSpeechOfStaleBatch(batch(chat, speech))
        assertEquals(speech.timestamp, db.dao().messagingBinding(chat)?.pausedAt)
    }

    @Test fun `caca E7 - a late older speech never moves a later pause backwards`() = runBlocking {
        t = clock
        assertTrue(bindings.pause(chat, now = clock - 5 * 60_000L))
        val older = event("e7c-own", "Já falo com você", own = true, time = clock - 30 * 60_000L)
        assertNull(proc().process(batch(chat, older, event("e7c-m1", "oi", time = clock - 500L))))
        assertEquals(clock - 5 * 60_000L, db.dao().messagingBinding(chat)?.pausedAt)
    }

    @Test fun `caca E7 - fresh owner speech pauses from its own time`() = runBlocking {
        t = clock
        val speech = event("e7d-own", "Pode deixar que eu atendo", own = true, time = clock - 2_000L)
        assertNull(proc().process(batch(chat, speech)))
        assertEquals(speech.timestamp, db.dao().messagingBinding(chat)?.pausedAt)
    }
}
