package com.barberflow.app.messaging

import android.Manifest
import androidx.sqlite.db.SimpleSQLiteQuery
import com.barberflow.app.RestoreCompletion
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.eraseAllLocalData
import com.barberflow.app.restoreThenClearPreferences
import com.barberflow.app.update.SharedPrefsUpdateCheckStore
import com.barberflow.app.update.UpdateConfiguration
import com.barberflow.app.update.UpdateNotification
import com.barberflow.app.update.UpdateRuntime
import com.barberflow.app.update.VerifiedUpdate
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Caça H (20/12/2026), vinda do Barber Flow: achados da terceira leitura do Gemini no robô, conferidos no BF e portados para a
 * Adega. Cada teste de defeito falha no código anterior à correção; os "control" travam o que já valia. Relógio `t` da base
 * (quinta 17/12/2026 21:00, loja aberta). Banco, motor da adega e processador são os de verdade; só nomes inventados.
 *
 * A pausa de manutenção desfeita e a janela de cegueira da dona que despausa ficam em [PauseBlindWindowTest]; a gravação da fala
 * da dona com o ouvinte caído, em [OwnerSpeechRecordFailureTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CacaHTest : OwnerNoticeHarness() {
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

    private fun proc(
        adapter: MessagingAdapter = gated,
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { true },
        notificationDismissed: suspend () -> Boolean = { false },
    ) = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = { !settings.paused },
        now = { t },
        onDispatch = { expected = it },
        settings = settings,
        replyPacing = pacing,
        snapshotCurrent = snapshotCurrent,
        notificationDismissed = notificationDismissed,
        conversationEngine = orderEngine(),
        onOwnerNotice = { notice -> OwnerNoticeDelivery.deliver(context, db, notice) },
    )

    /** O processador do serviço com a janela de cegueira lida do mesmo estado de vigia que o serviço usa. */
    private fun procBlind(
        adapter: MessagingAdapter = gated,
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { true },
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
        onOwnerNotice = { notice -> OwnerNoticeDelivery.deliver(context, db, notice) },
        blindWindow = { at -> watch().activeBlindWindow(at) },
        blindResumeAt = { at -> watch().activeBlindResumeAt(at) },
    )

    private fun watch() = RobotWatchState(context, now = { t })

    private fun sent(): List<String> = fake.sent.map { it.second }

    private suspend fun binding() = requireNotNull(db.dao().messagingBinding(chat))

    private fun eventSeen(key: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(key)),
        ).use { it.moveToFirst() }

    /** Leva a conversa até o resumo do pedido (REVIEW): o próximo "1" grava o pedido e enfileira a confirmação. */
    private suspend fun goToReview() {
        say(chat, *untilReview)
        assertEquals("REVIEW", db.dao().conversation(chat)?.step)
        fake.sent.clear()
        t = clock + 60_000L
    }

    @Before fun setupCacaH() {
        settings = MessagingSettings(context, now = { t }).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        context.getSharedPreferences("robot_watch", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        t = clock
        expected = null
    }

    @After fun teardownCacaH() {
        settings.setListenerConnected(false)
        context.getSharedPreferences("robot_watch", android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }

    // ---------- H3: a notificação some DENTRO da transação e a fala da dona se perde ----------

    @Test fun `caca H3 - notification dismissed inside the transaction - the owner speech still pauses the chat`() = runBlocking {
        t = clock
        val client = event("h3-m1", "Oi", clock - 2_000L)
        val own = event("h3-own", "Pode deixar que eu atendo", clock - 1_000L, own = true)
        var calls = 0
        // 1ª consulta (antes da transação): a notificação está lá. Da 2ª em diante: a dona abriu o WhatsApp e ela sumiu.
        assertNull(proc(snapshotCurrent = { ++calls <= 1 }).process(batch(chat, client, own)))
        val afterTurn1 = "pausada=${binding().paused} falaGravada=${eventSeen("h3-own")}"

        // O serviço reinicia (memória da fila perdida): a próxima mensagem do cliente chega sozinha.
        t += 15 * minute
        proc().process(batch(chat, event("h3-m2", "Fechado, obrigado", t - 500L)))
        assertTrue("o robô respondeu por cima da dona ($afterTurn1): ${sent()}", sent().isEmpty())

        // Terceiro turno: a pausa de 1 hora conta da fala da dona. Passada ela o robô volta e responde UMA vez só.
        t += 50 * minute
        proc().process(batch(chat, event("h3-m3", "Oi", t - 500L)))
        assertEquals("depois da pausa o robô volta e responde uma vez: ${sent()}", 1, sent().size)
    }

    // ---------- H4: fala da dona feita ANTES da janela de cegueira cobre a mensagem respondida depois ----------

    @Test fun `caca H4 - blind window - an owner speech before the window still covers the client message answered after it`() = runBlocking {
        val t0 = clock
        watch().apply { blindFrom = t0; blindUntil = t0 + 65 * minute; lastAliveAt = t0 + 65 * minute }
        t = t0 + 65 * minute
        val own = event("h4a-own", "Já vou aí", time = t0 - 10 * minute, own = true)
        val client = event("h4a-m1", "Fechado, obrigado!", time = t0 + 20 * minute)
        assertNull(procBlind().process(batch(chat, own, client), receivedAt = mapOf(own.eventKey to t, client.eventKey to t)))
        assertTrue("a dona falou 30 min antes da mensagem: o robô não responde por cima: ${sent()}", sent().isEmpty())
        assertTrue(binding().paused)

        // Próximo turno: a pausa de 1 hora da fala da dona já passou, o cliente fala de novo e o robô responde UMA vez só.
        t += minute
        procBlind().process(
            batch(chat, own, client, event("h4a-m2", "Oi", t - 500L)),
            receivedAt = mapOf(own.eventKey to t, client.eventKey to t),
        )
        assertEquals("a conversa voltou depois da pausa: ${sent()}", 1, sent().size)
    }

    @Test fun `caca H4 - blind window - the same owner speech carried from a replaced notification also covers the client message`() = runBlocking {
        val t0 = clock
        watch().apply { blindFrom = t0; blindUntil = t0 + 65 * minute; lastAliveAt = t0 + 65 * minute }
        t = t0 + 65 * minute
        val own = event("h4b-own", "Já vou aí", time = t0 - 10 * minute, own = true)
        val client = event("h4b-m1", "Fechado, obrigado!", time = t0 + 20 * minute)
        assertNull(
            procBlind().process(
                batch(chat, client),
                receivedAt = mapOf(own.eventKey to t, client.eventKey to t),
                carriedOwnEvents = listOf(own),
            ),
        )
        assertTrue("a fala carregada da dona cobre a mensagem: ${sent()}", sent().isEmpty())
        assertTrue(binding().paused)

        t += minute
        procBlind().process(
            batch(chat, client, event("h4b-m2", "Oi", t - 500L)),
            receivedAt = mapOf(own.eventKey to t, client.eventKey to t),
            carriedOwnEvents = listOf(own),
        )
        assertEquals("a conversa voltou depois da pausa: ${sent()}", 1, sent().size)
    }

    @Test fun `caca H4 - blind window - an audio message is also covered by the owner speech carried from a replaced notification`() = runBlocking {
        val t0 = clock
        // Queda de 20 min; a dona falou no escuro (t0 + 1 min). O áudio chega ao vivo 50 min depois e espera 11 min na fila (agora = t0 + 62): a fala
        // tem 61 min de idade na hora de responder (já não é observável sozinha) e só o cobre pela regra da janela. Mídia não ganha a prorrogação da
        // janela, então o áudio precisa estar dentro do prazo normal (chegou em 1 min e tem 12 min de idade).
        watch().apply { blindFrom = t0; blindUntil = t0 + 20 * minute; lastAliveAt = t0 + 62 * minute }
        t = t0 + 62 * minute
        val own = event("h4c-own", "Já vou aí", time = t0 + minute, own = true)
        // Áudio, foto, documento e localização também são respondidos pelo robô (mídia não suportada): contam como mensagem do cliente.
        val audio = event("h4c-m1", "🎤 Mensagem de voz", time = t0 + 50 * minute, mediaKind = MediaKind.AUDIO)
        assertNull(
            procBlind().process(
                batch(chat, audio),
                receivedAt = mapOf(own.eventKey to t0 + 2 * minute, audio.eventKey to t0 + 51 * minute),
                carriedOwnEvents = listOf(own),
            ),
        )
        assertTrue("a fala carregada da dona cobre o áudio: ${sent()}", sent().isEmpty())
        assertTrue(binding().paused)
    }

    @Test fun `caca H4 control - blind window - an audio message with no owner speech is answered`() = runBlocking {
        val t0 = clock
        watch().apply { blindFrom = t0; blindUntil = t0 + 20 * minute; lastAliveAt = t0 + 62 * minute }
        t = t0 + 62 * minute
        val audio = event("h4k-m1", "🎤 Mensagem de voz", time = t0 + 50 * minute, mediaKind = MediaKind.AUDIO)
        procBlind().process(batch(chat, audio), receivedAt = mapOf(audio.eventKey to t0 + 51 * minute))
        assertEquals("o robô responde o áudio: ${sent()}", 1, sent().size)
    }

    // ---------- H6: nova tentativa na janela de cegueira descarta a 2ª mensagem e a confirmação fica PENDING ----------

    @Test fun `caca H6 - blind window retry - the confirmation of a saved order is still sent when a second message of the batch left no outbox row`() = runBlocking {
        goToReview()
        val t0 = t + minute
        watch().apply { blindFrom = t0; blindUntil = t0 + 20 * minute; lastAliveAt = t0 + 20 * minute }
        t = t0 + 20 * minute
        // O 2º "1" no resumo é repetição (o motor a descarta): nunca ganha linha própria na fila.
        val e1 = event("h6-e1", "1", time = t0 + 5 * minute)
        val e2 = event("h6-e2", "1", time = t0 + 6 * minute)
        val receivedAt = mapOf(e1.eventKey to t, e2.eventKey to t)
        var failNext = true
        val flaky = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult =
                if (failNext) {
                    failNext = false
                    SendResult.Unavailable("queda transitória")
                } else {
                    gated.send(conversationId, body)
                }
        }

        procBlind(adapter = flaky).process(batch(chat, e1, e2), receivedAt)
        assertEquals("o pedido já está gravado", 1, allOrders().size)
        assertEquals("PENDING", db.dao().outboxMessage("reply:h6-e1")?.state)
        assertTrue(fake.sent.isEmpty())
        assertEquals(e2.timestamp, binding().lastProcessedAt)

        // O mesmo lote volta na nova tentativa, com a mesma hora de chegada.
        t += 10_000L
        val retry = procBlind(adapter = flaky).process(batch(chat, e1, e2), receivedAt)
        assertEquals("a confirmação pendente tem que sair na nova tentativa (linha: ${db.dao().outboxMessage("reply:h6-e1")?.state})", SendResult.Sent, retry)
        assertEquals("SENT", db.dao().outboxMessage("reply:h6-e1")?.state)
        assertEquals("a confirmação sai UMA vez só: ${sent()}", 1, sent().size)
        val confirmationText = sent().single()

        // O mesmo lote volta de novo (a bandeja repete o histórico): nada sai de novo e há um pedido só.
        t += 10_000L
        procBlind(adapter = flaky).process(batch(chat, e1, e2), receivedAt)
        assertEquals(listOf(confirmationText), sent())
        assertEquals(1, allOrders().size)

        // Próximo turno do cliente: o robô segue o fluxo e não repete a confirmação.
        t += 5_000L
        val e3 = event("h6-e3", "obrigado", t - 500L)
        procBlind(adapter = flaky).process(batch(chat, e1, e2, e3), receivedAt + (e3.eventKey to t))
        assertEquals("a confirmação não se repete no turno seguinte: ${sent()}", 1, sent().count { it == confirmationText })
        assertEquals(1, allOrders().size)
    }

    // ---------- H5: 2ª reconexão junta as janelas e a mensagem da 1ª queda, ainda na fila em RAM, é descartada ----------

    @Test fun `caca H5 - merged blind windows - a message of the first outage still waiting in the queue is answered`() = runBlocking {
        val t0 = clock
        val state = watch()
        state.recordAlive(t0, force = true)
        val u1 = t0 + 20 * minute
        t = u1
        state.onListenerConnectedHeartbeat(at = u1)
        val mB = event("h5-b", "oi", time = t0 + 6 * minute)

        // O ouvinte oscila na MESMA instância do serviço (a fila em RAM, com a hora de chegada de mB = u1, não é limpa).
        t = u1 + 2_000L
        state.recordAlive(t, force = true)
        val u2 = u1 + 4_000L
        t = u2
        state.onListenerConnectedHeartbeat(at = u2)
        assertEquals("as janelas se juntam", t0 to u2, watch().activeBlindWindow(t))

        val result = procBlind().process(batch(chat, mB), receivedAt = mapOf(mB.eventKey to u1))
        assertEquals("a mensagem da 1ª queda (14 min) ainda é respondível pela janela de cegueira", SendResult.Sent, result)
        assertEquals(1, sent().size)

        // A mesma mensagem volta (a bandeja repete o histórico): a resposta não se repete.
        t += 2_000L
        procBlind().process(batch(chat, mB), receivedAt = mapOf(mB.eventKey to u1))
        assertEquals(1, sent().size)

        // Próximo turno do cliente: o robô responde UMA vez à mensagem nova.
        t += 2_000L
        val mC = event("h5-c", "1", time = t - 500L)
        procBlind().process(batch(chat, mB, mC), receivedAt = mapOf(mB.eventKey to u1, mC.eventKey to t))
        assertEquals("a mensagem nova recebe uma resposta só: ${sent()}", 2, sent().size)
    }

    @Test fun `caca H5 control - a message first seen mid-window of a single outage is still not born in the dark`() = runBlocking {
        val t0 = clock
        val state = watch()
        state.recordAlive(t0, force = true)
        val u1 = t0 + 45 * minute
        t = u1
        state.onListenerConnectedHeartbeat(at = u1)
        val m = event("h5c-m", "oi", time = t0 + 5 * minute)
        // Janela de uma queda só (sem juntar): "vista" no meio do escuro é impossível, e o prazo de 30 min vale como sempre.
        procBlind().process(batch(chat, m), receivedAt = mapOf(m.eventKey to t0 + 6 * minute))
        assertTrue(sent().isEmpty())
        assertEquals(u1, watch().activeBlindResumeAt(t))
    }

    @Test fun `caca H5 - merged blind windows - a message refused live between the two outages is not answered again`() = runBlocking {
        val t0 = clock
        val state = watch()
        state.recordAlive(t0, force = true)
        val u1 = t0 + 5 * minute
        t = u1
        state.onListenerConnectedHeartbeat(at = u1)

        // Robô VIVO entre as quedas: chega atrasada (6 min) uma mensagem nascida DEPOIS da 1ª reconexão. Recusada, nada gravado.
        val m1 = event("h5b-m1", "oi", time = t0 + 10 * minute)
        t = t0 + 16 * minute
        assertNull(procBlind().process(batch(chat, m1), receivedAt = mapOf(m1.eventKey to t)))
        assertTrue(sent().isEmpty())

        // 2ª queda curta na MESMA instância (a hora de chegada em RAM de m1 continua t0+16): as janelas se juntam.
        t = t0 + 20 * minute
        state.recordAlive(t, force = true)
        val u2 = t0 + 21 * minute
        t = u2
        state.onListenerConnectedHeartbeat(at = u2)
        assertEquals("as janelas se juntam", t0 to u2, watch().activeBlindWindow(t))

        // Nasceu com o robô vivo: não nasceu no escuro, e a recusa de antes continua valendo.
        val again = procBlind().process(batch(chat, m1), receivedAt = mapOf(m1.eventKey to t0 + 16 * minute))
        assertNull("a mensagem recusada ao vivo voltou a ser respondida: ${sent()}", again)
        assertTrue("a mensagem recusada ao vivo voltou a ser respondida: ${sent()}", sent().isEmpty())
    }

    // ---------- H7: apagar o 2º balão durante a espera trava a resposta do 1º ----------

    @Test fun `caca H7 - store request - deleting the second bubble while waiting still delivers the notice of the first`() = runBlocking {
        t = clock
        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("h7a-e1", "atendente", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1))
        assertEquals("HANDOFF", db.dao().conversation(chat)?.step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7a-e1")?.state)

        t += 2_000L
        valid = true
        val e2 = event("h7a-e2", "alô?", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7a-e1")?.state)
        assertEquals(e2.timestamp, binding().lastProcessedAt)

        // A cliente apaga o 2º balão: a notificação troca o texto por um marcador de mídia, no mesmo segundo.
        t += 1_000L
        val e2Deleted = OperationalEvent("h7a-e2-del", "🚫 Mensagem apagada", e2.timestamp, own = false, media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true)
        val result = proc().process(batch(chat, e1, e2Deleted))
        assertEquals("o aviso do pedido da loja tem que sair: ${db.dao().outboxMessage("reply:h7a-e1")?.state}", SendResult.Sent, result)
        assertEquals(1, sent().size)

        // O mesmo lote volta e o cliente escreve de novo: o aviso não se repete e a conversa segue calada até a loja devolver.
        val notice = sent().single()
        t += 1_000L
        proc().process(batch(chat, e1, e2Deleted))
        assertEquals(listOf(notice), sent())
        t += 1_000L
        proc().process(batch(chat, e1, e2Deleted, event("h7a-e3", "ok", t)))
        assertEquals(listOf(notice), sent())
        assertEquals("HANDOFF", db.dao().conversation(chat)?.step)
    }

    @Test fun `caca H7 control - double tap on the review - deleting the repeated bubble while waiting still delivers the confirmation of the first`() = runBlocking {
        goToReview()
        var valid = true
        val defer = ReplyPacing { valid = false }
        t += 2_000L
        val e1 = event("h7b-e1", "1", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7b-e1")?.state)

        t += 2_000L
        valid = true
        val e2 = event("h7b-e2", "1", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7b-e1")?.state)
        assertEquals("o pedido é um só", 1, allOrders().size)

        t += 1_000L
        val e2Deleted = OperationalEvent("h7b-e2-del", "🚫 Mensagem apagada", e2.timestamp, own = false, media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true)
        val result = proc().process(batch(chat, e1, e2Deleted))
        assertEquals("a confirmação do 1º balão tem que sair: ${db.dao().outboxMessage("reply:h7b-e1")?.state}", SendResult.Sent, result)
        assertEquals(1, sent().size)

        t += 1_000L
        proc().process(batch(chat, e1, e2Deleted))
        assertEquals("a confirmação não se repete", 1, sent().size)
        assertEquals(1, allOrders().size)
    }

    @Test fun `caca H7 - three bubble burst - deleting the third bubble while waiting still delivers the reply of the first`() = runBlocking {
        t = clock
        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("h7c-e1", "Oi", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7c-e1")?.state)

        t += 2_000L
        valid = true
        val e2 = event("h7c-e2", "Tudo bem?", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7c-e1")?.state)
        assertNull(db.dao().outboxMessage("reply:h7c-e2"))

        t += 2_000L
        valid = true
        val e3 = event("h7c-e3", "Quero uma gelada", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2, e3))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7c-e1")?.state)
        assertNull(db.dao().outboxMessage("reply:h7c-e2"))
        assertNull(db.dao().outboxMessage("reply:h7c-e3"))
        assertEquals(e3.timestamp, binding().lastProcessedAt)
        assertTrue(sent().isEmpty())

        t += 1_000L
        val e3Deleted = OperationalEvent("h7c-e3-del", "🚫 Mensagem apagada", e3.timestamp, own = false, media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true)
        val result = proc().process(batch(chat, e1, e2, e3Deleted))
        assertEquals("a resposta do 1º balão tem que sair: ${db.dao().outboxMessage("reply:h7c-e1")?.state}", SendResult.Sent, result)
        assertEquals("SENT", db.dao().outboxMessage("reply:h7c-e1")?.state)
        assertEquals(1, sent().size)

        // O mesmo lote volta: a resposta não se repete.
        t += 1_000L
        assertNull(proc().process(batch(chat, e1, e2, e3Deleted)))
        assertEquals(1, sent().size)
    }

    @Test fun `caca H7 - triple tap - deleting the third repeated option while waiting still delivers the reply of the first`() = runBlocking {
        t = clock
        assertEquals(SendResult.Sent, proc().process(batch(chat, event("h7d-open", "oi", t))))
        fake.sent.clear()

        var valid = true
        val defer = ReplyPacing { valid = false }
        t += 2_000L
        val e1 = event("h7d-e1", "1", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7d-e1")?.state)

        t += 2_000L
        valid = true
        val e2 = event("h7d-e2", "1", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7d-e1")?.state)
        assertNull(db.dao().outboxMessage("reply:h7d-e2"))

        t += 2_000L
        valid = true
        val e3 = event("h7d-e3", "1", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2, e3))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7d-e1")?.state)
        assertNull(db.dao().outboxMessage("reply:h7d-e2"))
        assertNull(db.dao().outboxMessage("reply:h7d-e3"))
        assertEquals(e3.timestamp, binding().lastProcessedAt)
        assertTrue(sent().isEmpty())

        t += 1_000L
        val e3Deleted = OperationalEvent("h7d-e3-del", "🚫 Mensagem apagada", e3.timestamp, own = false, media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true)
        val result = proc().process(batch(chat, e1, e2, e3Deleted))
        assertEquals("a resposta do 1º balão tem que sair: ${db.dao().outboxMessage("reply:h7d-e1")?.state}", SendResult.Sent, result)
        assertEquals("SENT", db.dao().outboxMessage("reply:h7d-e1")?.state)
        assertEquals(1, sent().size)

        // O mesmo lote volta: a resposta não se repete.
        t += 1_000L
        assertNull(proc().process(batch(chat, e1, e2, e3Deleted)))
        assertEquals(1, sent().size)
    }

    @Test fun `caca H7 control - three bubble burst - deleting the third bubble after the first reply was sent sends nothing`() = runBlocking {
        t = clock
        val e1 = event("h7e-e1", "Oi", t)
        val e2 = event("h7e-e2", "Tudo bem?", t + 1_000L)
        val e3 = event("h7e-e3", "Quero uma gelada", t + 2_000L)
        t += 2_000L
        assertEquals(SendResult.Sent, proc().process(batch(chat, e1, e2, e3)))
        assertEquals("SENT", db.dao().outboxMessage("reply:h7e-e1")?.state)
        assertNull(db.dao().outboxMessage("reply:h7e-e2"))
        assertNull(db.dao().outboxMessage("reply:h7e-e3"))
        assertEquals(e3.timestamp, binding().lastProcessedAt)
        assertEquals(1, sent().size)

        t += 1_000L
        val e3Deleted = OperationalEvent("h7e-e3-del", "🚫 Mensagem apagada", e3.timestamp, own = false, media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true)
        assertNull(proc().process(batch(chat, e1, e2, e3Deleted)))
        assertEquals(1, sent().size)
    }

    @Test fun `caca H7 control - three bubble burst - deleting all bubbles while waiting sends nothing`() = runBlocking {
        t = clock
        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("h7f-e1", "Oi", t)
        val e2 = event("h7f-e2", "Tudo bem?", t + 1_000L)
        val e3 = event("h7f-e3", "Quero uma gelada", t + 2_000L)
        t += 2_000L
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2, e3))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7f-e1")?.state)
        assertEquals(e3.timestamp, binding().lastProcessedAt)
        assertTrue(sent().isEmpty())

        t += 1_000L
        val e1Deleted = OperationalEvent("h7f-e1-del", "🚫 Mensagem apagada", e1.timestamp, own = false, media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true)
        val e2Deleted = OperationalEvent("h7f-e2-del", "🚫 Mensagem apagada", e2.timestamp, own = false, media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true)
        val e3Deleted = OperationalEvent("h7f-e3-del", "🚫 Mensagem apagada", e3.timestamp, own = false, media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true)
        assertNull(proc().process(batch(chat, e1Deleted, e2Deleted, e3Deleted)))
        assertTrue(sent().isEmpty())
    }

    @Test fun `caca H7 - client in the cart sends three bubbles and deletes the third - the reply goes out once and cart items do not double`() = runBlocking {
        say(chat, *untilReview.take(6).toTypedArray())
        assertEquals("CART", db.dao().conversation(chat)?.step)
        val cartBefore = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.cart
        assertEquals(1, cartBefore.size)
        assertEquals(1, cartBefore.single().quantity)
        fake.sent.clear()
        t = clock + 60_000L

        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("h7g-e1", "1", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7g-e1")?.state)

        t += 2_000L
        valid = true
        val e2 = event("h7g-e2", "1", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7g-e1")?.state)
        assertNull(db.dao().outboxMessage("reply:h7g-e2"))

        t += 2_000L
        valid = true
        val e3 = event("h7g-e3", "1", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2, e3))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7g-e1")?.state)
        assertNull(db.dao().outboxMessage("reply:h7g-e2"))
        assertNull(db.dao().outboxMessage("reply:h7g-e3"))
        assertEquals(e3.timestamp, binding().lastProcessedAt)
        assertTrue(sent().isEmpty())

        t += 1_000L
        val e3Deleted = OperationalEvent("h7g-e3-del", "🚫 Mensagem apagada", e3.timestamp, own = false, media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true)
        val result = proc().process(batch(chat, e1, e2, e3Deleted))
        assertEquals("a resposta do 1º balão tem que sair: ${db.dao().outboxMessage("reply:h7g-e1")?.state}", SendResult.Sent, result)
        assertEquals("SENT", db.dao().outboxMessage("reply:h7g-e1")?.state)
        assertEquals(1, sent().size)
        val cartAfter = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.cart
        assertEquals("os itens do carrinho não dobram", cartBefore, cartAfter)
        assertEquals(1, cartAfter.size)
        assertEquals(1, cartAfter.single().quantity)

        // O mesmo lote volta: a resposta não se repete e o carrinho segue igual.
        t += 1_000L
        assertNull(proc().process(batch(chat, e1, e2, e3Deleted)))
        assertEquals(1, sent().size)
        assertEquals(cartBefore, requireNotNull(RoomOrderSessionStore(db).load(chat)).state.cart)
    }

    @Test fun `caca H7 - pix review confirmation pending - deleting the third bubble delivers the pix key at most once and creates a single order`() = runBlocking {
        say(chat, *(untilReview.take(9) + "1").toTypedArray())
        assertEquals("REVIEW", db.dao().conversation(chat)?.step)
        assertEquals(PaymentMethod.PIX, RoomOrderSessionStore(db).load(chat)?.state?.paymentMethod)
        fake.sent.clear()
        t = clock + 60_000L

        val pixKey = SampleCatalog.adegaDoZe().settings.pixKey
        var valid = true
        val defer = ReplyPacing { valid = false }
        val e1 = event("h7h-e1", "1", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1))
        val outbox1 = db.dao().outboxMessage("reply:h7h-e1")
        assertEquals("PENDING", outbox1?.state)
        assertTrue("a confirmação pendente traz a chave Pix: ${outbox1?.body}", outbox1?.body?.contains(pixKey) == true)
        assertEquals("o pedido é um só", 1, allOrders().size)

        t += 2_000L
        valid = true
        val e2 = event("h7h-e2", "1", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7h-e1")?.state)
        assertNull(db.dao().outboxMessage("reply:h7h-e2"))
        assertEquals(1, allOrders().size)

        t += 2_000L
        valid = true
        val e3 = event("h7h-e3", "1", t)
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2, e3))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h7h-e1")?.state)
        assertNull(db.dao().outboxMessage("reply:h7h-e2"))
        assertNull(db.dao().outboxMessage("reply:h7h-e3"))
        assertEquals(e3.timestamp, binding().lastProcessedAt)
        assertEquals(1, allOrders().size)
        assertTrue(sent().isEmpty())

        t += 1_000L
        val e3Deleted = OperationalEvent("h7h-e3-del", "🚫 Mensagem apagada", e3.timestamp, own = false, media = true, mediaKind = MediaKind.DELETED, mediaFromBodyOnly = true)
        val result = proc().process(batch(chat, e1, e2, e3Deleted))
        assertEquals("a confirmação com a chave Pix tem que sair: ${db.dao().outboxMessage("reply:h7h-e1")?.state}", SendResult.Sent, result)
        assertEquals("SENT", db.dao().outboxMessage("reply:h7h-e1")?.state)
        assertEquals(1, sent().size)
        assertEquals("sai no máximo uma mensagem com a chave Pix: ${sent()}", 1, sent().count { pixKey in it })
        assertEquals("o pedido continua um só", 1, allOrders().size)

        // O mesmo lote volta: a mensagem com a chave não se repete e não nasce outro pedido.
        t += 1_000L
        assertNull(proc().process(batch(chat, e1, e2, e3Deleted)))
        assertEquals(1, sent().size)
        assertEquals(1, sent().count { pixKey in it })
        assertEquals(1, allOrders().size)
    }

    // ---------- H8 (38db740 do BF): confirmação de pedido já gravado cancelada sem avisar a loja ----------

    @Test fun `caca H8 - global hourly limit during the wait - the saved order confirmation that is cancelled warns the owner`() = runBlocking {
        goToReview()
        t += 2_000L
        assertNull(proc(pacing = ReplyPacing { settings.pauseForGlobalHourlyLimit() }).process(batch(chat, event("h8a-c1", "1", t))))
        assertEquals("o pedido está gravado", 1, allOrders().size)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:h8a-c1")?.state)
        assertFalse("a loja precisa saber que a confirmação não saiu", settings.dismissedConfirmationWarnings.isEmpty())
        assertTrue(settings.isConfirmationWarningRecorded("reply:h8a-c1"))
    }

    @Test fun `caca H8 control - a confirmation that went out does not warn the owner`() = runBlocking {
        goToReview()
        t += 2_000L
        assertEquals(SendResult.Sent, proc().process(batch(chat, event("h8k-c1", "1", t))))
        assertEquals(1, sent().size)
        assertEquals("SENT", db.dao().outboxMessage("reply:h8k-c1")?.state)
        assertTrue("confirmação enviada não avisa nada", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `caca H8 - owner pauses the chat during the wait - the saved order confirmation that is cancelled warns the owner`() = runBlocking {
        goToReview()
        t += 2_000L
        assertNull(proc(pacing = ReplyPacing { bindings.pause(chat, now = t) }).process(batch(chat, event("h8b-c1", "1", t))))
        assertEquals(1, allOrders().size)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:h8b-c1")?.state)
        assertFalse("a loja precisa saber que a confirmação não saiu", settings.dismissedConfirmationWarnings.isEmpty())
        assertTrue(settings.isConfirmationWarningRecorded("reply:h8b-c1"))
    }

    @Test fun `caca H8 - the owner answers while the confirmation waits - the cancelled confirmation warns the owner`() = runBlocking {
        goToReview()
        t += 2_000L
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("h8o-c1", "1", t)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h8o-c1")?.state)
        t += 1_000L
        assertNull(proc().process(batch(chat, event("h8o-c1", "1", t - 1_000L), event("h8o-own", "Já vi seu pedido", t, own = true))))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:h8o-c1")?.state)
        assertTrue("a casa precisa saber que a confirmação não saiu", settings.isConfirmationWarningRecorded("reply:h8o-c1"))
    }

    @Test fun `caca H8 - conversation quota hit by the next batch - the saved order confirmation that is cancelled warns the owner`() = runBlocking {
        goToReview()
        t += 2_000L
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("h8c-c1", "1", t)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h8c-c1")?.state)
        assertEquals(1, allOrders().size)

        // A conversa já gastou a cota do minuto: o lote seguinte estoura o limite e cancela a fila.
        val generation = binding().automationSince
        repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) { settings.claimOperationalReply(chat, t, generation) }
        t += 1_000L
        assertNull(proc().process(batch(chat, event("h8c-c1", "1", t - 1_000L), event("h8c-c2", "valeu", t))))
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:h8c-c1")?.state)
        assertFalse("a loja precisa saber que a confirmação não saiu", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `conversation stopped by the message limit warns the house`() = runBlocking {
        goToReview(); t += 2_000L
        val generation = binding().automationSince; val chegou = mutableListOf<OwnerNotice>()
        repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) { settings.claimOperationalReply(chat, t, generation) }
        OperationalMessageProcessor(db, gated, { true }, now = { t }, settings = settings, conversationEngine = orderEngine(), onOwnerNotice = { chegou += it }).process(batch(chat, event("cota-1", "1", t)))
        assertTrue(binding().paused)
        assertEquals(listOf(com.barberflow.app.adega.domain.AttentionReason.QUOTA), chegou.filterIsInstance<OwnerNotice.PrecisaOlhar>().map { it.motivo })
    }

    @Test fun `owner speech of a dismissed notification still warns about the confirmation that dies with the pause`() = runBlocking {
        goToReview(); t += 2_000L
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("fala-c1", "1", t)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:fala-c1")?.state)
        t += 1_000L
        proc().recordOwnerSpeechOfStaleBatch(batch(chat, event("fala-own", "Oi, já vi seu pedido", own = true, time = t)))
        assertTrue(binding().paused); assertEquals("CANCELLED", db.dao().outboxMessage("reply:fala-c1")?.state)
        assertTrue(settings.isConfirmationWarningRecorded("reply:fala-c1"))
    }

    @Test fun `owner speech does not warn about the confirmation of an order the house already cancelled`() = runBlocking {
        goToReview(); t += 2_000L
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("fala-c2", "1", t)))
        db.openHelper.writableDatabase.execSQL("UPDATE orders SET status = 'CANCELLED'")
        t += 1_000L
        proc().recordOwnerSpeechOfStaleBatch(batch(chat, event("fala-own2", "Cancelei, tá?", own = true, time = t)))
        assertTrue(binding().paused); assertEquals("CANCELLED", db.dao().outboxMessage("reply:fala-c2")?.state)
        assertFalse(settings.isConfirmationWarningRecorded("reply:fala-c2"))
    }

    @Test fun `caca H8 - quota hit at the moment of sending - the saved order confirmation that is cancelled warns the owner`() = runBlocking {
        goToReview()
        t += 2_000L
        val generation = binding().automationSince
        // O limite do minuto da conversa estoura DEPOIS do portão e antes do envio: o despachante grava CANCELLED e devolve Unavailable.
        val exhaustQuota = ReplyPacing { repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) { settings.claimOperationalReply(chat, t, generation) } }
        proc(pacing = exhaustQuota).process(batch(chat, event("h8e-c1", "1", t)))
        assertEquals("o pedido está gravado", 1, allOrders().size)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:h8e-c1")?.state)
        assertFalse("a loja precisa saber que a confirmação não saiu", settings.dismissedConfirmationWarnings.isEmpty())
        assertTrue(settings.isConfirmationWarningRecorded("reply:h8e-c1"))
    }

    @Test fun `caca H8 - quota hit at the moment of sending the first of two confirmations - the second one that dies with the pause also warns the owner`() = runBlocking {
        goToReview()
        t += 2_000L
        // Dois "1" no resumo: o 2º é repetição e nunca ganha linha própria; a linha da 2ª confirmação (de outro pedido gravado
        // na mesma conversa) é posta à mão, no mesmo formato que o motor grava (confirm:<evento>|o:<pedido>).
        val e1 = event("h8g-c1", "1", t)
        val e2 = event("h8g-c2", "1", t + 1_000L)
        var valid = true
        val defer = ReplyPacing { valid = false }
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h8g-c1")?.state)
        valid = true
        t += 1_000L
        proc(pacing = defer, snapshotCurrent = { valid }).process(batch(chat, e1, e2))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h8g-c1")?.state)
        assertEquals(1, allOrders().size)
        val orderId = allOrders().single().order.id
        db.dao().enqueue(
            com.barberflow.app.data.OutboxEntity(
                id = "reply:h8g-c2",
                conversationId = chat,
                body = "Pedido confirmado (teste)",
                deduplicationKey = "confirm:h8g-c2|o:$orderId",
                state = "PENDING",
                attempts = 0,
                nextAttemptAt = 0L,
            ),
        )
        assertEquals("PENDING", db.dao().outboxMessage("reply:h8g-c2")?.state)

        // A cota do minuto da conversa estoura no envio da 1ª: o gancho de pausa da conversa cancela TODAS as linhas PENDING.
        t += 1_000L
        val generation = binding().automationSince
        val exhaustQuota = ReplyPacing { repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) { settings.claimOperationalReply(chat, t, generation) } }
        proc(pacing = exhaustQuota).process(batch(chat, e1, e2))
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:h8g-c1")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:h8g-c2")?.state)
        assertTrue("a loja precisa saber da 1ª confirmação", settings.isConfirmationWarningRecorded("reply:h8g-c1"))
        assertTrue("e da 2ª, que morreu junto com a pausa da conversa", settings.isConfirmationWarningRecorded("reply:h8g-c2"))
    }

    @Test fun `caca H8 - the hourly cap kills a confirmation that was still waiting and the house is told`() = runBlocking {
        goToReview()
        t += 2_000L
        val e1 = event("h8n-c1", "1", t)
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, e1))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h8n-c1")?.state)
        t += 1_000L
        val generation = binding().automationSince
        var i = 0
        while (settings.checkOperationalQuota(chat, t, generation) == OperationalQuotaResult.ALLOWED) {
            assertTrue(settings.claimOperationalReply("wa:" + (0x100 + i++ / 10).toString(16).padStart(64, '0'), t))
        }
        assertFalse(settings.paused)
        proc().process(batch(chat, e1))
        assertTrue(settings.paused); assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:h8n-c1")?.state)
        assertTrue("o pedido entrou e o cliente não soube", settings.isConfirmationWarningRecorded("reply:h8n-c1"))
    }

    @Test fun `caca H8 - owner cancels the order and the notification goes away while the notice with the confirmation waits - no warning`() = runBlocking {
        goToReview()
        t += 2_000L
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, event("h8f-c1", "1", t)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:h8f-c1")?.state)
        assertEquals(1, allOrders().size)

        // O cliente pede a loja: o aviso leva a confirmação (um item só). Na espera a dona cancela o pedido (a confirmação é
        // cancelada junto) e a notificação some: não há o que avisar, o pedido foi decisão dela.
        valid = true
        t += 2_000L
        val cancelsAndDismisses = ReplyPacing {
            val saved = allOrders().single()
            assertTrue(OrderStore(db).moveStatus(saved.order.id, OrderStatus.CANCELLED, t, null) is StatusChangeResult.Moved)
            valid = false
        }
        proc(pacing = cancelsAndDismisses, snapshotCurrent = { valid }, notificationDismissed = { true })
            .process(batch(chat, event("h8f-c1", "1", t - 2_000L), event("h8f-c2", "atendente", t)))
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:h8f-c1")?.state)
        assertTrue("pedido cancelado pela dona não avisa que a confirmação não saiu", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `caca H8 control - the owner cancels the order during the wait - the cancelled confirmation does not warn`() = runBlocking {
        goToReview()
        t += 2_000L
        val cancelsTheOrder = ReplyPacing {
            // A dona cancela o pedido pelo painel durante a espera: o pedido e a confirmação dele são cancelados juntos.
            val saved = allOrders().single()
            assertTrue(OrderStore(db).moveStatus(saved.order.id, OrderStatus.CANCELLED, t, null) is StatusChangeResult.Moved)
        }
        assertNull(proc(pacing = cancelsTheOrder).process(batch(chat, event("h8d-c1", "1", t))))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:h8d-c1")?.state)
        assertTrue(fake.sent.isEmpty())
        assertTrue("pedido cancelado pela dona não avisa que a confirmação não saiu", settings.dismissedConfirmationWarnings.isEmpty())
    }

    // ---------- Extras do Salão: restauração/apagar dados e aviso de versão retirada ----------

    @Test fun `caca H extra1 - restore - an Error that is not out of memory while clearing preferences after the commit reports cleanup pending`() = runBlocking {
        val result = runCatching {
            restoreThenClearPreferences(restore = {}, clearPreferences = { throw NoClassDefFoundError("falha ao limpar as preferências") })
        }
        assertEquals("o banco já gravou: nunca pode escapar como falha", RestoreCompletion.PREFERENCES_CLEANUP_PENDING, result.getOrNull())
    }

    @Test fun `caca H extra1 - erase all - an Error that is not out of memory while clearing preferences after the commit reports cleanup pending`() = runBlocking {
        val result = runCatching {
            eraseAllLocalData(
                pauseBeforeWrite = {},
                erase = { RestoreCompletion.COMPLETE },
                clearPreferences = { throw NoClassDefFoundError("falha ao limpar as preferências") },
            )
        }
        assertEquals("o banco já apagou: nunca pode escapar como falha", RestoreCompletion.PREFERENCES_CLEANUP_PENDING, result.getOrNull())
    }

    @Test fun `caca H extra3 - opening the app with the update withdrawn takes the notice off the tray`() = runBlocking {
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val prefs = context.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        UpdateRuntime.resetForTest()
        var now = 1_800_000_000_000L
        val installed = 34
        try {
            UpdateRuntime.selfUpdateEnabled = { true }
            UpdateRuntime.configProvider = {
                UpdateConfiguration(
                    manifestUrl = "https://updates.example.test/manifest.json",
                    publicKey = java.util.Base64.getEncoder().encodeToString(
                        java.security.KeyPairGenerator.getInstance("EC")
                            .apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }
                            .generateKeyPair().public.encoded,
                    ),
                )
            }
            UpdateRuntime.clockMillis = { now }
            UpdateRuntime.installedVersionCodeProvider = { installed }
            val v35 = VerifiedUpdate(
                versionCode = installed + 1,
                versionName = "0.6.35",
                downloadUrl = "https://updates.example.test/releases/v35.apk",
                sha256 = "a".repeat(64),
                expiresAt = now + 30L * 86_400_000L,
            )
            val store = SharedPrefsUpdateCheckStore(context)
            val noticeIssuedAt = 1_799_000_000_000L
            assertTrue(UpdateNotification(context, notifier = { _, _ -> }).notifyIfNew(v35, installed, noticeIssuedAt))
            assertFalse("o aviso da versão 35 está na bandeja", store.isNotificationCleared())

            // A versão 35 sai do canal; uma hora depois a dona abre o app e a consulta de abertura da rede dá a resposta "sem versão".
            now += 65 * 60_000L
            // Retirada: o canal serve um manifesto da versao instalada, assinado DEPOIS do que gerou o aviso.
            UpdateRuntime.manifestReader = { com.barberflow.app.update.ManifestReading(null, noticeIssuedAt + 60_000L) }
            UpdateRuntime.runStartupTasks(context)
            assertTrue("a consulta de abertura confirmou que a versão saiu: o aviso dela tem que sair da bandeja", store.isNotificationCleared())
        } finally {
            UpdateRuntime.resetForTest()
            prefs.edit().clear().commit()
        }
    }
}
