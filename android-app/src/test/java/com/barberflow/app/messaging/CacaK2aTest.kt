package com.barberflow.app.messaging

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Caça K2a (21/12/2026), vinda do Barber Flow: o sinal de vida do vigia não pode regredir para dentro de uma pausa que acabou de
 * ser liberada.
 *
 * Corrida: a pausa por limite vai das 21:06 às 21:40. O vigia lê o relógio às 21:30 e perde a vez; às 21:41 o ouvinte reconecta e a
 * leitura de `paused` libera a pausa (o último sinal de vida vai para 21:40, a barreira também). O vigia volta e grava o `21:30` que
 * já tinha lido: o sinal de vida regride para DENTRO da pausa e a reconexão seguinte abre a janela de cegueira a partir dali, e o
 * robô responde o que chegou com ele parado pelo limite.
 *
 * Como a corrida é reproduzida sem thread: o vigia grava `nextTickAt = 0` ENTRE a leitura do relógio e a gravação do sinal de vida.
 * Um ouvinte de `robot_watch` nessa chave faz o papel "da outra thread" nesse instante (move o relógio e lê `paused`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CacaK2aTest : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private var t: Long = clock
    private var expected: ConversationBinding? = null
    private val minute = 60_000L

    private val originalLicense = robotLicenseProvider
    private val originalWatchdogClock = RobotWatchdog.clock
    private val originalRebinder = com.barberflow.app.AppStartup.listenerRebinder
    private val originalKeepAlive = KeepAlive.enabled
    private var holdListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private val watchPrefs: SharedPreferences get() = context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE)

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

    @Before fun configure() {
        watchPrefs.edit().clear().commit()
        t = clock
        expected = null
        settings = MessagingSettings(context, now = { t }).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        robotLicenseProvider = { true }
        KeepAlive.enabled = { false }
        com.barberflow.app.AppStartup.listenerRebinder = { }
        RobotWatchdog.clock = { t }
    }

    @After fun restore() {
        holdListener?.let { watchPrefs.unregisterOnSharedPreferenceChangeListener(it) }
        holdListener = null
        robotLicenseProvider = originalLicense
        RobotWatchdog.clock = originalWatchdogClock
        com.barberflow.app.AppStartup.listenerRebinder = originalRebinder
        KeepAlive.enabled = originalKeepAlive
        WhatsAppNotificationService.activeInstance = null
        settings.setListenerConnected(false)
        watchPrefs.edit().clear().commit()
    }

    private fun watch() = RobotWatchState(context, now = { t })

    private fun sent(): List<String> = fake.sent.map { it.second }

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

    /** Um ouvinte vivo NESTE processo: é o que faz o vigia gravar o sinal de vida. */
    private fun liveListener() {
        val service = Robolectric.buildService(WhatsAppNotificationService::class.java).create().get()
        WhatsAppNotificationService.activeInstance = service
        assertTrue(WhatsAppNotificationService.isLiveListenerConnected())
    }

    /**
     * Quando o vigia zera o carimbo do alarme (entre a leitura do relógio e a gravação do sinal de vida), "a outra thread" anda o
     * relógio para [releaseAt] e lê `paused`, que libera a pausa vencida.
     */
    private fun otherThreadReleasesThePauseWhenTheWatchdogClearsItsAlarm(releaseAt: Long, released: BooleanArray) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "watchdog_next_tick_at" && !released[0]) {
                released[0] = true
                t = releaseAt
                assertTrue("a pausa venceu: a leitura de `paused` a libera", !settings.paused)
            }
        }
        holdListener = listener
        watchPrefs.registerOnSharedPreferenceChangeListener(listener)
    }

    @Test fun `caca K2a - the watchdog that read the clock inside the pause does not write it over the release of the pause`() = runBlocking {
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
        val m1 = event("k2a-m1", "oi", time = t0 + 20 * minute)

        liveListener()
        watch().nextTickAt = t0 + 30 * minute // o carimbo do alarme que esta rodada vai consumir
        val released = BooleanArray(1)
        otherThreadReleasesThePauseWhenTheWatchdogClearsItsAlarm(releaseAt = t0 + 41 * minute, released = released)

        // 21:30: o vigia lê o relógio, dentro da pausa. Antes de gravar o sinal de vida, a pausa é liberada (21:41).
        t = t0 + 30 * minute
        RobotWatchdog.run(context)

        assertTrue("a corrida foi reproduzida: a pausa foi liberada no meio da rodada do vigia", released[0])
        assertTrue(
            "o sinal de vida não pode voltar para dentro da pausa (21:30): ${watch().lastAliveAt - t0}",
            watch().lastAliveAt >= t0 + 40 * minute,
        )

        // 21:42: o ouvinte reconecta; a janela nasce do fim da pausa e o "oi" das 21:20 (do tempo pausado) não é respondido.
        t = t0 + 42 * minute
        val openWindow = settings.operationalEnabled && !settings.paused
        assertTrue(openWindow)
        assertTrue(watch().onListenerConnectedHeartbeat(at = t, openWindow = openWindow))
        procBlind().process(batch(chat, m1), receivedAt = mapOf(m1.eventKey to t))

        assertTrue("a janela não nasce dentro da pausa: ${watch().blindFrom - t0}", watch().blindFrom >= t0 + 40 * minute)
        assertTrue("o robô respondeu o que chegou durante a pausa por limite: ${sent()}", sent().isEmpty())
    }

    /** Controle: sem a corrida (o vigia lê o relógio depois da liberação) o sinal de vida é o do vigia e nada muda. */
    @Test fun `caca K2a control - a watchdog round with no release in between records the clock of the round`() = runBlocking {
        val t0 = clock
        t = t0
        watch().recordAlive(t0, force = true)
        liveListener()
        t = t0 + 30 * minute
        RobotWatchdog.run(context)
        assertEquals("o vigia grava o relógio da própria rodada", t0 + 30 * minute, watch().lastAliveAt)
    }
}
