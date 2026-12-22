package com.barberflow.app.messaging

import android.content.Context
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
import java.util.concurrent.atomic.AtomicLong

/**
 * Caça K3a (21/12/2026), vinda do Barber Flow: na reconexão do ouvinte, o relógio do sinal de vida e a decisão "abre janela ou não"
 * não podem ser lidos ANTES de uma pausa terminar ou começar no meio da gravação.
 *
 * Antes: `paused` era lido, depois o relógio, e só então o sinal de vida era gravado, tudo solto. Duas ordens ruins:
 *  1. `paused` lido como pausado; a pausa por limite é liberada no meio; o horário velho (dentro da pausa) era gravado por cima do
 *     sinal de vida que a liberação puxou para o fim dela: a reconexão seguinte abria a janela de cegueira DENTRO da pausa.
 *  2. `paused` lido como livre; a dona (ou o limite) pausa no meio; a janela abria com o fim DEPOIS do início da pausa.
 *
 * Agora a decisão e a gravação rodam sob a trava operacional (a mesma da pausa) e o relógio é lido dentro da trava do sinal de vida.
 *
 * Como a corrida é reproduzida sem esperar sorte: o relógio do estado de `robot_watch` é um gancho que, NA LEITURA, solta uma "outra
 * thread" (a pausa/liberação) e espera até 500 ms por ela. Sem trava ela termina dentro da leitura (a ordem ruim); com a trava ela
 * fica bloqueada até a gravação acabar (a ordem boa), e o teste a espera depois.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CacaK3aTest : OwnerNoticeHarness() {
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

    @Before fun clearWatchState() {
        t = clock
        expected = null
        settings = MessagingSettings(context, now = { t }).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        // `paused = false` limpa a janela e grava a barreira 0 em robot_watch: zera depois, para o arquivo partir vazio (como o Barber Flow).
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After fun clearWatchStateAfter() {
        settings.setListenerConnected(false)
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun watch() = RobotWatchState(context, now = { t })

    private fun sent(): List<String> = fake.sent.map { it.second }

    /** `robot_watch` cujo relógio lê `t` e, UMA vez, roda [hook] logo depois de ler (o valor devolvido é o lido ANTES do gancho). */
    private fun watchWithClockHook(hook: () -> Unit): RobotWatchState {
        var pending: (() -> Unit)? = hook
        return RobotWatchState(context, now = {
            val read = t
            pending?.let { pending = null; it() }
            read
        })
    }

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

    /** O cenário do K1/J3 até 21:30, dentro da pausa por limite (21:06..21:40). Devolve o "oi" que chega às 21:20. */
    private fun pauseFrom2106To2140(): OperationalEvent {
        settings = MessagingSettings(context, now = { t })
        val t0 = clock
        t = t0 - 20 * minute
        assertTrue("a hora de respostas começa às 20:40", settings.claimOperationalReply(chat, t))
        t = t0
        watch().recordAlive(t0, force = true)
        t = t0 + 5 * minute
        assertTrue("a 1ª queda abre a janela", watch().onListenerConnectedHeartbeat(at = t))
        t = t0 + 6 * minute
        settings.pauseForGlobalHourlyLimit()
        assertTrue("o limite da hora pausou o robô (21:06..21:40)", settings.paused)
        return event("k3a-m1", "oi", time = t0 + 20 * minute)
    }

    @Test fun `caca K3a - the heartbeat reads its own clock inside its lock - a release in the middle is never written over`() {
        pauseFrom2106To2140()
        val t0 = clock
        // 21:30, já sabendo que está pausado (openWindow = false): o relógio é lido no meio e a pausa é liberada pela outra thread.
        t = t0 + 30 * minute
        var other: Thread? = null
        val state = watchWithClockHook {
            other = Thread {
                t = t0 + 41 * minute
                check(!settings.paused) { "a pausa venceu: a leitura de `paused` a libera" }
            }.also { it.start(); it.join(500) }
        }
        state.onListenerConnectedHeartbeat(openWindow = false)
        other!!.join(5_000)

        assertFalse("a pausa foi liberada pela outra thread", settings.paused)
        assertTrue(
            "o sinal de vida não pode ter voltado para dentro da pausa: ${watch().lastAliveAt - t0}",
            watch().lastAliveAt >= t0 + 40 * minute,
        )
    }

    @Test fun `caca K3a - the pause is released while the listener reconnects - the clock read inside the pause never lowers the signal of life`() = runBlocking {
        val m1 = pauseFrom2106To2140()
        val t0 = clock

        // 21:30: o ouvinte reconecta e lê `paused` (pausado). No meio da gravação, "outra thread" anda o relógio para 21:41 e a leitura
        // de `paused` libera a pausa vencida (sinal de vida e barreira vão para 21:40).
        t = t0 + 30 * minute
        var other: Thread? = null
        val state = watchWithClockHook {
            other = Thread {
                t = t0 + 41 * minute
                check(!settings.paused) { "a pausa venceu: a leitura de `paused` a libera" }
            }.also { it.start(); it.join(500) }
        }
        recordListenerConnected(settings, state)
        other!!.join(5_000)

        assertFalse("a pausa foi liberada pela outra thread", settings.paused)
        assertTrue(
            "o sinal de vida não pode ter voltado para dentro da pausa: ${watch().lastAliveAt - t0}",
            watch().lastAliveAt >= t0 + 40 * minute,
        )

        // 21:42: a janela da próxima queda nasce do fim da pausa e o "oi" das 21:20 (do tempo pausado) não é respondido.
        t = t0 + 42 * minute
        assertTrue(recordListenerConnected(settings, watch()).opened)
        procBlind().process(batch(chat, m1), receivedAt = mapOf(m1.eventKey to t))
        assertTrue("a janela não nasce dentro da pausa: ${watch().blindFrom - t0}", watch().blindFrom >= t0 + 40 * minute)
        assertTrue("o robô respondeu o que chegou durante a pausa por limite: ${sent()}", sent().isEmpty())
    }

    @Test fun `caca K3a - a pause starts while the listener reconnects - the blind window ends before the pause and never reaches into it`() {
        val t0 = clock
        t = t0
        watch().recordAlive(t0, force = true)
        assertFalse("o robô está solto", settings.paused)

        // 21:05: o ouvinte reconecta e lê `paused` (solto). No meio da gravação a dona toca em "Pausar" (21:03 para a outra thread; o
        // relógio volta a 21:05 em seguida, que é o que a reconexão já leu).
        t = t0 + 5 * minute
        val pausedAt = AtomicLong(-1L)
        var other: Thread? = null
        val state = watchWithClockHook {
            t = t0 + 3 * minute
            other = Thread {
                settings.paused = true
                pausedAt.set(t)
            }.also { it.start(); it.join(500) }
            t = t0 + 5 * minute
        }
        val beat = recordListenerConnected(settings, state)
        other!!.join(5_000)

        assertTrue("a pausa da dona valeu", settings.paused)
        assertTrue("a pausa foi gravada", pausedAt.get() > 0L)
        assertTrue("a reconexão abriu a janela da queda (21:00..21:05)", beat.opened)
        assertTrue(
            "a janela de cegueira não pode terminar depois do início da pausa: janela até ${watch().blindUntil - t0}, pausa em ${pausedAt.get() - t0}",
            watch().blindUntil <= pausedAt.get(),
        )
    }

    @Test fun `caca K3a control - an ordinary reconnection records the clock it read and opens the window of the fall`() {
        val t0 = clock
        t = t0
        watch().recordAlive(t0, force = true)
        t = t0 + 7 * minute
        val beat = recordListenerConnected(settings, watch())
        assertTrue(beat.opened)
        assertEquals(t0 + 7 * minute, beat.at)
        assertEquals(t0 + 7 * minute, watch().lastAliveAt)
        assertEquals(t0, watch().blindFrom)
        assertEquals(t0 + 7 * minute, watch().blindUntil)
    }

    @Test fun `caca K3a control - a reconnection with the robot paused records the signal of life and opens no window`() {
        val t0 = clock
        t = t0
        watch().recordAlive(t0, force = true)
        settings.paused = true
        t = t0 + 7 * minute
        val beat = recordListenerConnected(settings, watch())
        assertFalse(beat.opened)
        assertEquals(t0 + 7 * minute, beat.at)
        assertEquals(t0 + 7 * minute, watch().lastAliveAt)
        assertEquals(0L, watch().blindUntil)
    }
}
