package com.barberflow.app.messaging

import androidx.sqlite.db.SimpleSQLiteQuery
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.OutboxEntity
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

/**
 * Caça G (20/12/2026), vinda do Barber Flow: achados da segunda leitura do Gemini na revisão do Salão 0.5.29, conferidos
 * no BF e portados para a Adega. G2 (o teto de 25 falas pegava as MAIS ANTIGAS), G3 (o ouvinte caído não gravava a fala da
 * dona de uma notificação dispensada) e G4 (a fala da dona numa notificação dispensada não dava prazo a uma pausa sem prazo).
 * Cada teste de defeito falha no código anterior à correção; os "control" travam o que já valia. Relógio `t`; só nomes
 * inventados. Banco, motor da adega e processador são os de verdade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CacaGTest : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private var t: Long = clock
    private var expected: ConversationBinding? = null
    private val minute = 60_000L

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

    private fun proc(snapshotCurrent: suspend () -> Boolean = { true }) = OperationalMessageProcessor(
        db = db,
        adapter = gated,
        enabled = { !settings.paused },
        now = { t },
        onDispatch = { expected = it },
        settings = settings,
        snapshotCurrent = snapshotCurrent,
        conversationEngine = orderEngine(),
        onOwnerNotice = { notice -> OwnerNoticeDelivery.deliver(context, db, notice) },
    )

    /** O processador do serviço com o ouvinte caído: `authorized()` é falso (ver WhatsAppNotificationService). */
    private fun processorWithListenerDown(snapshotCurrent: suspend () -> Boolean = { true }) = OperationalMessageProcessor(
        db = db,
        adapter = gated,
        enabled = { false },
        now = { t },
        settings = settings,
        snapshotCurrent = snapshotCurrent,
        conversationEngine = orderEngine(),
    )

    private fun eventSeen(key: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(key)),
        ).use { it.moveToFirst() }

    private suspend fun binding(id: String = chat) = requireNotNull(db.dao().messagingBinding(id))

    /** `n` respostas do robô já enviadas (linhas SENT na fila) e o eco de cada uma como fala "própria" da notificação. */
    private suspend fun robotEchoes(n: Int, firstAt: Long, stepMs: Long, chatId: String = chat): List<OperationalEvent> =
        (0 until n).map { i ->
            val body = "Seu pedido está confirmado, número $i"
            db.dao().enqueue(OutboxEntity("echo-$chatId-$i", chatId, body, "echo-$chatId-$i", state = "SENT", attempts = 1))
            OperationalEvent("g-echo-$i", body, firstAt + i * stepMs, own = true)
        }

    @Before fun setupCacaG() {
        settings = MessagingSettings(context).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        t = clock
        expected = null
    }

    @After fun teardownCacaG() {
        settings.setListenerConnected(false)
    }

    // ---------- G2: o teto de 25 falas guarda as MAIS RECENTES ----------

    @Test fun `caca G2 - process - more than 25 carried events - the latest owner speech still keeps the robot silent`() = runBlocking {
        t = clock
        val echoes = robotEchoes(30, firstAt = clock - 50 * minute, stepMs = 10_000L)
        val speech = event("g2a-own", "Pode deixar que eu atendo", own = true, time = clock - 20 * minute)
        assertNull(proc().process(batch(chat, event("g2a-m1", "oi", clock - 1_000L)), emptyMap(), echoes + speech))
        assertTrue("o robô não pode responder por cima da dona: ${fake.sent}", fake.sent.isEmpty())
        assertTrue(binding().paused)
        assertEquals("a pausa conta da última fala da dona", speech.timestamp, binding().pausedAt)
    }

    @Test fun `caca G2 - process - more than 25 carried owner speeches - the pause counts from the newest`() = runBlocking {
        t = clock
        val speeches = (0 until 30).map { i ->
            event("g2b-own$i", "Falei de novo $i", own = true, time = clock - 50 * minute + i * minute)
        }
        assertNull(proc().process(batch(chat, event("g2b-m1", "oi", clock - 1_000L)), emptyMap(), speeches))
        assertTrue(fake.sent.isEmpty())
        assertEquals(speeches.last().timestamp, binding().pausedAt)
    }

    @Test fun `caca G2 - dismissed notification - more than 25 carried events - the latest owner speech still pauses the chat`() = runBlocking {
        t = clock
        val echoes = robotEchoes(30, firstAt = clock - 50 * minute, stepMs = 10_000L)
        val speech = event("g2c-own", "Pode deixar que eu atendo", own = true, time = clock - 20 * minute)
        proc().recordOwnerSpeechOfStaleBatch(batch(chat, speech), echoes)
        assertTrue("a fala mais recente da dona tem que pausar a conversa", binding().paused)
        assertEquals(speech.timestamp, binding().pausedAt)
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `a new customer answered by hand before the robot knew them starts paused`() = runBlocking {
        t = clock
        val novo = "wa:" + "d".repeat(64)
        val speech = event("novo-own", "Pode deixar que eu atendo", own = true, time = clock - 2 * minute)
        proc().recordOwnerSpeechOfStaleBatch(batch(novo, speech))
        assertTrue(binding(novo).paused); assertEquals(speech.timestamp, binding(novo).pausedAt)
        t = clock + minute
        assertNull(proc().process(batch(novo, event("novo-m1", "oi", t - 500L))))
        assertTrue("o robô não fala por cima da casa", fake.sent.isEmpty())
    }

    @Test fun `caca G2 - control - up to 25 carried events behave as before`() = runBlocking {
        t = clock
        val echoes = robotEchoes(24, firstAt = clock - 50 * minute, stepMs = 10_000L)
        val speech = event("g2d-own", "Pode deixar que eu atendo", own = true, time = clock - 20 * minute)
        assertNull(proc().process(batch(chat, event("g2d-m1", "oi", clock - 1_000L)), emptyMap(), echoes + speech))
        assertTrue(fake.sent.isEmpty())
        assertEquals(speech.timestamp, binding().pausedAt)
    }

    // ---------- G3: ouvinte caído não pode fazer a fala da dona (notificação dispensada) se perder ----------

    @Test fun `caca G3 - service path - listener down - records the owner speech of a dismissed notification and pauses with a deadline`() = runBlocking {
        t = clock
        settings.setListenerConnected(false)
        val own = event("g3a-own", "Pode deixar que eu atendo", own = true, time = clock - 1_000L)
        processorWithListenerDown().recordOwnerSpeechOfStaleBatch(batch(chat, own))
        assertTrue(binding().paused)
        assertEquals("a pausa conta da fala da dona, com prazo", own.timestamp, binding().pausedAt)
        assertTrue(eventSeen("g3a-own"))
        assertTrue("só grava, nunca responde", fake.sent.isEmpty())
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
    }

    @Test fun `caca G3 - process path - listener down - dismissed notification records the owner speech and never answers`() = runBlocking {
        t = clock
        settings.setListenerConnected(false)
        val own = event("g3b-own", "Pode deixar que eu atendo", own = true, time = clock - 1_000L)
        val client = event("g3b-m1", "oi", clock - 500L)
        assertNull(processorWithListenerDown(snapshotCurrent = { false }).process(batch(chat, own, client)))
        assertTrue(binding().paused)
        assertEquals(own.timestamp, binding().pausedAt)
        assertTrue(eventSeen("g3b-own"))
        assertFalse("a mensagem do cliente não é gravada nem respondida: volta na releitura", eventSeen("g3b-m1"))
        assertTrue(fake.sent.isEmpty())
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
    }

    @Test fun `caca G3 - listener back - the tray re-read neither answers the client nor pauses twice`() = runBlocking {
        t = clock
        settings.setListenerConnected(false)
        val own = event("g3c-own", "Pode deixar que eu atendo", own = true, time = clock - 2_000L)
        processorWithListenerDown().recordOwnerSpeechOfStaleBatch(batch(chat, own))
        val pausedAt = binding().pausedAt
        assertEquals(own.timestamp, pausedAt)

        // O ouvinte volta e a bandeja traz a mesma fala da dona e uma mensagem nova do cliente.
        settings.setListenerConnected(true)
        t += 3_000L
        assertNull(proc().process(batch(chat, own, event("g3c-m1", "oi", t - 500L))))
        assertTrue("o robô não responde por cima da dona", fake.sent.isEmpty())
        assertTrue(binding().paused)
        assertEquals("a releitura não pausa de novo nem mexe na hora", pausedAt, binding().pausedAt)
    }

    @Test fun `caca G3 - listener down - the robot echo is not taken for the owner and the chat is not stuck`() = runBlocking {
        t = clock
        settings.setListenerConnected(false)
        val echo = robotEchoes(1, firstAt = clock - 2_000L, stepMs = 0L).single()
        processorWithListenerDown().recordOwnerSpeechOfStaleBatch(batch(chat, echo))
        assertFalse("eco do robô não é fala da dona", binding().paused)

        settings.setListenerConnected(true)
        t += 3_000L
        assertEquals(SendResult.Sent, proc().process(batch(chat, echo, event("g3d-m1", "Oi", t - 500L))))
        assertEquals(1, fake.sent.size)
    }

    @Test fun `caca G3 - listener down - repeating the recording is harmless`() = runBlocking {
        t = clock
        settings.setListenerConnected(false)
        val own = event("g3e-own", "Pode deixar que eu atendo", own = true, time = clock - 2_000L)
        val down = processorWithListenerDown()
        down.recordOwnerSpeechOfStaleBatch(batch(chat, own))
        val first = binding()
        t += 10 * minute
        down.recordOwnerSpeechOfStaleBatch(batch(chat, own))
        assertEquals("o evento já gravado não pausa duas vezes", first.pausedAt, binding().pausedAt)
        assertEquals(first.invalidStreak, binding().invalidStreak)
    }

    @Test fun `caca G3 - listener down - chat without a binding is born paused and the re-read does not pause again`() = runBlocking {
        t = clock
        settings.setListenerConnected(false)
        val stranger = "wa:" + "c".repeat(64)
        val own = event("g3f-own", "Pode deixar que eu atendo", own = true, time = clock - 1_000L)
        processorWithListenerDown().recordOwnerSpeechOfStaleBatch(batch(stranger, own))
        val nascida = requireNotNull(db.dao().messagingBinding(stranger))
        assertTrue("a casa já atendeu: o robô não responde por cima", nascida.paused)
        assertTrue(eventSeen("g3f-own"))

        t += 10 * minute
        processorWithListenerDown().recordOwnerSpeechOfStaleBatch(batch(stranger, own))
        assertEquals("a mesma fala não renova a hora", nascida.pausedAt, db.dao().messagingBinding(stranger)?.pausedAt)
    }

    // ---------- G4: pausa sem prazo ganha a hora da dona também pela notificação dispensada ----------

    @Test fun `caca G4 - dismissed notification - pause without deadline becomes a one hour pause from the owner speech`() = runBlocking {
        t = clock
        db.dao().saveMessagingBinding(binding().copy(paused = true, pausedAt = 0L))
        val own = event("g4a-own", "Já falo com você", own = true, time = clock - 1_000L)
        assertNull(proc(snapshotCurrent = { false }).process(batch(chat, own)))
        assertEquals(own.timestamp, binding().pausedAt)
        assertTrue(binding().paused)
        assertTrue(fake.sent.isEmpty())
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())

        // Com 1 hora cheia depois da fala a pausa acaba e o robô volta; um milissegundo antes ele segue calado.
        assertFalse(pauseExpired(binding(), own.timestamp + PAUSE_AUTO_RESUME_MS - 1L))
        assertTrue(pauseExpired(binding(), own.timestamp + PAUSE_AUTO_RESUME_MS))
    }

    @Test fun `caca G4 - service path - pause without deadline becomes a one hour pause from the owner speech`() = runBlocking {
        t = clock
        db.dao().saveMessagingBinding(binding().copy(paused = true, pausedAt = 0L))
        val own = event("g4b-own", "Já falo com você", own = true, time = clock - 40 * minute)
        proc().recordOwnerSpeechOfStaleBatch(batch(chat, own))
        assertEquals("a hora conta da fala, não de quando o robô a viu", own.timestamp, binding().pausedAt)
    }

    /** Cliente que pediu a loja e a conversa parou no limite, sem resposta: pausada, sem prazo, aguardando a loja. */
    private suspend fun waitingForStoreWithoutAnswer(chatId: String) {
        db.dao().saveConversation(ConversationSessionEntity(chatId, if (chatId == chat) "client" else "client2", "HANDOFF", clock - 10 * minute, "ord-g4-$chatId".take(40)))
        assertTrue(bindings.pause(chatId, needsAttention = true, now = clock - 10 * minute))
        val waiting = binding(chatId)
        assertTrue(waiting.paused)
        assertEquals("pedido da loja sem resposta não tem prazo", 0L, waiting.pausedAt)
        assertTrue(waiting.invalidStreak >= OperationalMessageProcessor.LOOP_BREAKER_LIMIT)
    }

    @Test fun `caca G4 - store request paused by the limit with no answer gets a one hour pause when the owner answers in a dismissed notification`() = runBlocking {
        t = clock
        waitingForStoreWithoutAnswer(chat)
        val own = event("g4c-own", "Oi, aqui é da loja", own = true, time = clock - 1_000L)
        assertNull(proc(snapshotCurrent = { false }).process(batch(chat, own)))
        val after = binding()
        assertTrue(after.paused)
        assertEquals("a dona respondeu: a hora conta da fala dela", own.timestamp, after.pausedAt)
        assertTrue(pauseExpired(after, own.timestamp + PAUSE_AUTO_RESUME_MS))
        assertTrue(fake.sent.isEmpty())
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
    }

    @Test fun `caca G4 - control - normal path leaves the same state as the dismissed notification for the same case`() = runBlocking {
        t = clock
        waitingForStoreWithoutAnswer(chat)
        waitingForStoreWithoutAnswer(otherChat)
        val dismissed = event("g4d-own", "Oi, aqui é da loja", own = true, time = clock - 1_000L)
        val normal = event("g4d-own2", "Oi, aqui é da loja", own = true, time = clock - 1_000L)
        assertNull(proc(snapshotCurrent = { false }).process(batch(chat, dismissed)))
        assertNull(proc().process(batch(otherChat, normal)))
        val viaDismissed = binding(chat)
        val viaNormal = binding(otherChat)
        assertEquals(viaNormal.pausedAt, viaDismissed.pausedAt)
        assertEquals(viaNormal.paused, viaDismissed.paused)
        assertEquals("o caminho da notificação dispensada não mexe na sequência de limite além do caminho normal", viaNormal.invalidStreak, viaDismissed.invalidStreak)
    }

    @Test fun `caca G4 - dismissed notification - a robot echo does not give a deadline to a pause without one`() = runBlocking {
        t = clock
        db.dao().saveMessagingBinding(binding().copy(paused = true, pausedAt = 0L))
        val echo = robotEchoes(1, firstAt = clock - 1_000L, stepMs = 0L).single()
        assertNull(proc(snapshotCurrent = { false }).process(batch(chat, echo)))
        assertEquals(0L, binding().pausedAt)
    }

    @Test fun `caca G4 - dismissed notification - blocked chat stays blocked without deadline`() = runBlocking {
        t = clock
        db.dao().saveMessagingBinding(binding().copy(paused = true, blocked = true, pausedAt = 0L))
        val own = event("g4f-own", "Já falo com você", own = true, time = clock - 1_000L)
        assertNull(proc(snapshotCurrent = { false }).process(batch(chat, own)))
        assertEquals(0L, binding().pausedAt)
        assertTrue(binding().blocked)
        assertFalse(eventSeen("g4f-own"))
    }

    @Test fun `caca G4 - dismissed notification - an older speech never moves a later pause backwards`() = runBlocking {
        t = clock
        assertTrue(bindings.pause(chat, now = clock - 5 * minute))
        val older = event("g4g-own", "Falei antes", own = true, time = clock - 30 * minute)
        assertNull(proc(snapshotCurrent = { false }).process(batch(chat, older)))
        assertEquals(clock - 5 * minute, binding().pausedAt)
    }
}
