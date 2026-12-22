package com.barberflow.app.messaging

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Caça H, pausa da dona (20/12/2026), vinda do Barber Flow: a janela de cegueira de uma queda NÃO pode alcançar o tempo em que
 * a dona tinha o robô pausado (ou desligado). O que chegou nesse período é dela e nunca é respondido depois, nem quando uma 2ª
 * reconexão dentro de 60 min junta as janelas (`minOf(blindFrom, lastAliveAt)` puxava o início de volta por cima da pausa).
 *
 * Linha do tempo (t0 = 21:00): 1ª queda 21:00..21:05; a dona pausa às 21:10 e o ouvinte morre; o cliente escreve às 21:25;
 * a dona despausa às 21:40; o ouvinte volta às 21:50. Tudo pelo caminho real: MessagingSettings + RobotWatchState +
 * OperationalMessageProcessor, com o mesmo relógio `t`.
 *
 * O desfazer da pausa de MANUTENÇÃO (restaurar/apagar que falhou antes de gravar) é outro caso e NÃO zera a janela: ver os
 * dois testes "maintenance undone" e `DataMaintenanceLock.markDatabaseUntouched`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PauseBlindWindowTest : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private var t: Long = clock
    private var expected: ConversationBinding? = null
    private val minute = 60_000L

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

    @Before fun preparePauseBlind() {
        context.getSharedPreferences("robot_watch", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        t = clock
        expected = null
        // O sinal de vida gravado ao despausar usa o relógio do teste, não o do sistema.
        settings = MessagingSettings(context, now = { t }).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
    }

    @After fun clearWatchAfter() {
        settings.setListenerConnected(false)
        context.getSharedPreferences("robot_watch", android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun watch() = RobotWatchState(context, now = { t })

    private fun sent(): List<String> = fake.sent.map { it.second }

    /** O processador do serviço com a janela de cegueira lida do mesmo estado de vigia que o serviço usa. */
    private fun procBlind() = OperationalMessageProcessor(
        db = db,
        adapter = gated,
        enabled = { !settings.paused },
        now = { t },
        onDispatch = { expected = it },
        settings = settings,
        conversationEngine = orderEngine(),
        onOwnerNotice = { notice -> OwnerNoticeDelivery.deliver(context, db, notice) },
        blindWindow = { at -> watch().activeBlindWindow(at) },
        blindResumeAt = { at -> watch().activeBlindResumeAt(at) },
    )

    /** 1ª queda 21:00..21:05, com o robô ligado e sem pausa: grava a janela cega. */
    private fun firstOutage(t0: Long) {
        t = t0
        watch().recordAlive(t0, force = true)
        t = t0 + 5 * minute
        assertTrue("a 1ª queda abre a janela", watch().onListenerConnectedHeartbeat(at = t))
        assertEquals(t0 to t, watch().activeBlindWindow(t))
    }

    /** Despausa como a dona (21:40), reconecta o ouvinte (21:50) e entrega [m] ao processador, visto a 1ª vez agora. */
    private suspend fun backOnAndReconnect(t0: Long, m: OperationalEvent, unpause: () -> Unit) {
        t = t0 + 40 * minute
        unpause()
        t = t0 + 50 * minute
        assertTrue("o ouvinte reabre a janela ao voltar", watch().onListenerConnectedHeartbeat(at = t))
        procBlind().process(batch(chat, m), receivedAt = mapOf(m.eventKey to t))
    }

    /** Depois do conserto o robô segue normal: uma mensagem nova é respondida UMA vez. */
    private suspend fun nextTurnIsAnswered(vararg earlier: OperationalEvent, earlierSeenAt: Long) {
        t += 2_000L
        val fresh = event("next-turn", "oi de novo", time = t - 500L)
        val seen = earlier.associate { it.eventKey to earlierSeenAt } + (fresh.eventKey to t)
        procBlind().process(batch(chat, *earlier, fresh), receivedAt = seen)
        assertEquals("a mensagem nova recebe uma resposta só: ${sent()}", 1, sent().size)
    }

    // ---------- (a) pausa da dona ----------

    @Test fun `pause - a message that arrived while the owner had the robot paused is not answered after the windows merge`() = runBlocking {
        val t0 = clock
        firstOutage(t0)
        t = t0 + 10 * minute
        settings.setPausedByOwner(context, true)
        val m1 = event("pa-m1", "oi", time = t0 + 25 * minute)

        backOnAndReconnect(t0, m1) { settings.setPausedByOwner(context, false) }

        assertTrue("o robô respondeu o que chegou com a dona pausando: ${sent()}", sent().isEmpty())
        assertEquals("a janela nova nasce do despausar, não da 1ª queda", t0 + 40 * minute, watch().blindFrom)
        nextTurnIsAnswered(m1, earlierSeenAt = t0 + 50 * minute)
    }

    // ---------- (b) desligar e ligar ----------

    @Test fun `switching the robot off and on - a message that arrived while it was off is not answered after the windows merge`() = runBlocking {
        val t0 = clock
        firstOutage(t0)
        t = t0 + 10 * minute
        settings.operationalEnabled = false
        val m1 = event("pb-m1", "oi", time = t0 + 25 * minute)

        backOnAndReconnect(t0, m1) {
            settings.operationalEnabled = true
            settings.setPausedByOwner(context, false)
        }

        assertTrue("o robô respondeu o que chegou com ele desligado: ${sent()}", sent().isEmpty())
        assertEquals(t0 + 40 * minute, watch().blindFrom)
        nextTurnIsAnswered(m1, earlierSeenAt = t0 + 50 * minute)
    }

    // ---------- (b1) pausa pelo limite de respostas por hora que vence sozinha ----------

    @Test fun `hourly limit pause that expires by itself - a message that arrived during it is not answered after the windows merge`() = runBlocking {
        val t0 = clock
        firstOutage(t0)
        // A hora de respostas começou 10 min antes do 1º corte: o limite pausa às 21:10 e a pausa volta sozinha às 21:50.
        context.getSharedPreferences("messaging_safety", android.content.Context.MODE_PRIVATE)
            .edit().putLong("op_hour_window", t0 - 10 * minute).commit()
        t = t0 + 10 * minute
        settings.pauseForGlobalHourlyLimit()
        assertTrue(settings.paused)
        // O ouvinte cai às 21:15 (sem sinal de vida daí em diante) e o cliente escreve às 21:25, dentro da pausa por limite.
        val m1 = event("hl-m1", "oi", time = t0 + 25 * minute)

        // 21:50: a pausa vence (lida pelo getter, como o app faz) e a janela da 1ª queda não pode seguir viva por cima dela.
        t = t0 + 50 * minute
        assertFalse("a pausa por limite venceu", settings.paused)
        t = t0 + 55 * minute
        assertTrue("o ouvinte reabre a janela ao voltar", watch().onListenerConnectedHeartbeat(at = t))
        procBlind().process(batch(chat, m1), receivedAt = mapOf(m1.eventKey to t))

        assertTrue("o robô respondeu o que chegou durante a pausa por limite: ${sent()}", sent().isEmpty())
        assertEquals("a janela nova nasce do fim da pausa, não da 1ª queda", t0 + 50 * minute, watch().blindFrom)
        nextTurnIsAnswered(m1, earlierSeenAt = t0 + 55 * minute)
    }

    @Test fun `hourly limit pause with the listener connected - a message the robot never recorded is not answered after a later outage merges`() = runBlocking {
        val t0 = clock
        firstOutage(t0)
        // Pausa por limite das 21:10 até 21:40, com o ouvinte CONECTADO.
        context.getSharedPreferences("messaging_safety", android.content.Context.MODE_PRIVATE)
            .edit().putLong("op_hour_window", t0 - 20 * minute).commit()
        t = t0 + 10 * minute
        settings.pauseForGlobalHourlyLimit()
        assertTrue(settings.paused)
        // 21:25: um "oi" que nunca entrou em inbound_events (chegou velho demais, ou a notificação foi trocada antes do worker).
        val m1 = event("hq2-m1", "oi", time = t0 + 25 * minute)
        // 21:45: um sinal de vida (notificação de outro app) grava lastAliveAt ANTES de alguém ler `paused`.
        t = t0 + 45 * minute
        watch().recordAlive(t, force = true)
        // 21:50: a reconexão lê `paused` (a pausa vence aqui, a barreira é 21:40) e o heartbeat vê sinal de vida 21:45 > 21:40.
        t = t0 + 50 * minute
        assertFalse("a pausa por limite venceu", settings.paused)
        assertTrue(watch().onListenerConnectedHeartbeat(at = t))
        procBlind().process(batch(chat, m1), receivedAt = mapOf(m1.eventKey to t))

        assertTrue("o robô respondeu o que chegou durante a pausa por limite: ${sent()}", sent().isEmpty())
        assertEquals("a janela da 1ª queda não se junta por cima da pausa", t0 + 45 * minute, watch().blindFrom)
        nextTurnIsAnswered(m1, earlierSeenAt = t0 + 50 * minute)
    }

    @Test fun `hourly limit pause released exactly at the reconnection - a later outage does not merge over the pause`() = runBlocking {
        val t0 = clock
        firstOutage(t0)
        context.getSharedPreferences("messaging_safety", android.content.Context.MODE_PRIVATE)
            .edit().putLong("op_hour_window", t0 - 20 * minute).commit()
        t = t0 + 10 * minute
        settings.pauseForGlobalHourlyLimit()
        val m1 = event("hq3-m1", "oi", time = t0 + 25 * minute)
        // 21:40: a reconexão cai exatamente no fim da pausa; não há queda nova a abrir (o sinal de vida ficou em 21:40).
        t = t0 + 40 * minute
        assertFalse(settings.paused)
        assertFalse(watch().onListenerConnectedHeartbeat(at = t))
        // 21:41: uma notificação grava sinal de vida; o processo morre; reconecta às 21:43.
        t = t0 + 41 * minute
        watch().recordAlive(t, force = true)
        t = t0 + 43 * minute
        assertTrue(watch().onListenerConnectedHeartbeat(at = t))
        procBlind().process(batch(chat, m1), receivedAt = mapOf(m1.eventKey to t))

        assertTrue("o robô respondeu o que chegou durante a pausa por limite: ${sent()}", sent().isEmpty())
        assertEquals(t0 + 41 * minute, watch().blindFrom)
    }

    @Test fun `clearing the blind window also clears the merge barrier`() = runBlocking {
        val t0 = clock
        // Uma barreira presa no futuro (relógio adiantado) sobreviveria ao despausar/restaurar e impediria juntar quedas de verdade.
        watch().markPauseReleased(t0 + 1_000 * minute)
        watch().clearBlindWindow()
        firstOutage(t0)
        t = t0 + 10 * minute
        watch().recordAlive(t, force = true)
        t = t0 + 20 * minute
        assertTrue(watch().onListenerConnectedHeartbeat(at = t))
        assertEquals("sem barreira, as duas quedas se juntam", t0 to t, watch().activeBlindWindow(t))
    }

    @Test fun `hourly limit pause that expires while the outage is still being answered - the messages of the outage are still answered`() = runBlocking {
        val t0 = clock
        t = t0
        watch().recordAlive(t0, force = true)
        // Queda de 29 min (21:00..21:29): ao voltar abre a janela e os chats dela ainda estão sendo respondidos.
        val u1 = t0 + 29 * minute
        t = u1
        assertTrue(watch().onListenerConnectedHeartbeat(at = u1))
        assertEquals(t0 to u1, watch().activeBlindWindow(u1))
        // O limite de respostas por hora pausa o robô por 1 min 50 s (a hora de respostas começou 29 min antes do corte), com o
        // ouvinte CONECTADO: o sinal de vida segue chegando.
        context.getSharedPreferences("messaging_safety", android.content.Context.MODE_PRIVATE)
            .edit().putLong("op_hour_window", t0 - 29 * minute - 10_000L).commit()
        t = u1 + 10_000L
        settings.pauseForGlobalHourlyLimit()
        assertTrue(settings.paused)
        t = u1 + minute
        watch().recordAlive(t)
        t = u1 + 2 * minute
        assertFalse("a pausa por limite venceu", settings.paused)

        // A mensagem da queda que ainda estava na fila (nunca gravada) é respondida: a janela da queda tem de estar de pé.
        t = u1 + 3 * minute
        val m1 = event("hq-m1", "oi", time = t0 + 15 * minute)
        assertEquals("a janela da queda segue valendo depois da pausa por limite", t0 to u1, watch().activeBlindWindow(t))
        procBlind().process(batch(chat, m1), receivedAt = mapOf(m1.eventKey to t))
        assertEquals("o chat da queda ainda é respondido: ${sent()}", 1, sent().size)
    }

    // ---------- (b2) manutenção desfeita: NÃO é a pausa da dona, a janela da queda segue valendo ----------

    @Test fun `maintenance undone in seconds - the window of the outage stays and the message of the outage is still answered`() = runBlocking {
        val t0 = clock
        t = t0
        watch().recordAlive(t0, force = true)
        val u1 = t0 + 20 * minute
        t = u1
        assertTrue(watch().onListenerConnectedHeartbeat(at = u1))
        val m0 = event("pm-m0", "oi", time = t0 + 5 * minute)
        t = u1 + 10_000L
        val undo = settings.pauseForMaintenance()
        assertTrue(settings.paused)
        t = u1 + 15_000L
        undo()
        assertEquals("a manutenção desfeita mantém a memória do robô, janela cega inclusive", t0 to u1, watch().activeBlindWindow(t))
        t = u1 + 20_000L
        procBlind().process(batch(chat, m0), receivedAt = mapOf(m0.eventKey to u1))
        assertEquals("a mensagem da queda (15 min) ainda é respondida: ${sent()}", 1, sent().size)
    }

    @Test fun `maintenance undone in seconds - a second outage right after still joins the windows and answers the first message`() = runBlocking {
        val t0 = clock
        t = t0
        watch().recordAlive(t0, force = true)
        val u1 = t0 + 20 * minute
        t = u1
        assertTrue(watch().onListenerConnectedHeartbeat(at = u1))
        val m0 = event("pm2-m0", "oi", time = t0 + 5 * minute)
        t = u1 + 10_000L
        val undo = settings.pauseForMaintenance()
        t = u1 + 15_000L
        undo()
        t = u1 + 30_000L
        watch().recordAlive(t, force = true)
        val u2 = u1 + 60_000L
        t = u2
        assertTrue(watch().onListenerConnectedHeartbeat(at = u2))
        assertEquals("as janelas se juntam", t0 to u2, watch().activeBlindWindow(t))
        procBlind().process(batch(chat, m0), receivedAt = mapOf(m0.eventKey to u1))
        assertEquals("a mensagem da 1ª queda ainda é respondida: ${sent()}", 1, sent().size)
    }

    // ---------- (c) controles: o que NÃO pode mudar ----------

    @Test fun `control - two outages in a row without any pause still join the windows and answer the message of the first one`() = runBlocking {
        val t0 = clock
        // A dona pausou e religou ANTES da 1ª queda: isso não pode estragar a junção que vem depois.
        t = t0 - 30 * minute
        settings.setPausedByOwner(context, true)
        t = t0 - 20 * minute
        settings.setPausedByOwner(context, false)
        firstOutage(t0)
        val mB = event("pc-b", "oi", time = t0 + 3 * minute)
        val u1 = t0 + 5 * minute

        t = u1 + 2_000L
        watch().recordAlive(t, force = true)
        val u2 = u1 + 4_000L
        t = u2
        assertTrue(watch().onListenerConnectedHeartbeat(at = u2))
        assertEquals("as janelas se juntam", t0 to u2, watch().activeBlindWindow(t))

        procBlind().process(batch(chat, mB), receivedAt = mapOf(mB.eventKey to u1))
        assertEquals("a mensagem da 1ª queda (fila em RAM) ainda é respondida: ${sent()}", 1, sent().size)
    }

    @Test fun `control - setting paused to false while the robot is already running keeps the blind window`() = runBlocking {
        val t0 = clock
        firstOutage(t0)
        val u1 = t0 + 5 * minute

        t = u1 + 3 * minute
        settings.paused = false
        settings.setPausedByOwner(context, false)

        assertEquals("sem transição pausado->ligado a janela fica", t0 to u1, watch().activeBlindWindow(t))
    }

    // ---------- (d) limite aceito ----------

    @Test fun `accepted limit - a message of the first outage still unanswered when the owner paused is not revived after the pause`() = runBlocking {
        val t0 = clock
        firstOutage(t0)
        val m0 = event("pd-m0", "oi", time = t0 + 3 * minute) // chegou na 1ª queda, o robô a viu às 21:05 mas ela só estava na fila em RAM
        t = t0 + 10 * minute
        settings.setPausedByOwner(context, true)

        backOnAndReconnect(t0, m0) { settings.setPausedByOwner(context, false) }

        // A janela é UM intervalo: não há como guardar 21:00..21:05 e excluir 21:10..21:40 sem também soltar o que a dona
        // pausou. A regra "o que chegou com o robô pausado é dela" vence. Sem a janela a mensagem das 21:03 cai na regra
        // normal e é recusada: 37 min de idade passam dos 30 min de quem chegou fresco (e, se a hora de chegada se perdeu,
        // dos 5 min de quem chegou velho).
        assertTrue("limite aceito: ${sent()}", sent().isEmpty())
    }
}
