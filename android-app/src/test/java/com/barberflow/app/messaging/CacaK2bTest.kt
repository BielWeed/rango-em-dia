package com.barberflow.app.messaging

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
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
 * Caça K2b (21/12/2026), vinda do Barber Flow: a liberação da pausa por limite é atômica no que importa para a janela de cegueira.
 *
 * Antes: `paused = false` era gravado (commit) e DEPOIS dois `apply()` separados em `robot_watch` gravavam a barreira e o sinal de
 * vida. Um processo que morria no meio deixava `paused = false` no disco sem o sinal de vida puxado: o processo novo não liberava de
 * novo (já estava liberado) e a janela abria a partir do sinal de vida antigo, DENTRO da pausa.
 *
 * Agora: a barreira e o sinal de vida vão num ÚNICO `commit()` em `robot_watch` ANTES do commit de `paused = false`. Morrer no meio
 * deixa o robô pausado e a liberação roda de novo (sem mudar nada que já gravou).
 *
 * Relógio `t`. A pausa vai das 21:06 às 21:40; o processo morre às 21:10; o cliente escreve às 21:20; o ouvinte volta às 21:42.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CacaK2bTest : OwnerNoticeHarness() {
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

    private val safetyPrefs get() = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)

    // ---------- costura de falha: preferências que podem recusar a gravação ----------

    private class FlakyEditor(private val real: SharedPreferences.Editor, private val failing: () -> Boolean) : SharedPreferences.Editor {
        override fun putString(key: String, value: String?) = apply { real.putString(key, value) }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { real.putStringSet(key, values) }
        override fun putInt(key: String, value: Int) = apply { real.putInt(key, value) }
        override fun putLong(key: String, value: Long) = apply { real.putLong(key, value) }
        override fun putFloat(key: String, value: Float) = apply { real.putFloat(key, value) }
        override fun putBoolean(key: String, value: Boolean) = apply { real.putBoolean(key, value) }
        override fun remove(key: String) = apply { real.remove(key) }
        override fun clear() = apply { real.clear() }
        /** Disco recusando a gravação: nada chega ao arquivo. */
        override fun commit(): Boolean = if (failing()) false else real.commit()
        override fun apply() {
            if (failing()) throw IllegalStateException("disco recusou a gravação")
            real.apply()
        }
    }

    private class FlakyPrefs(private val real: SharedPreferences, private val failing: () -> Boolean) : SharedPreferences by real {
        override fun edit(): SharedPreferences.Editor = FlakyEditor(real.edit(), failing)
    }

    /** Um `Context` cujas preferências de `robot_watch` e/ou `messaging_safety` recusam gravar enquanto o teste mandar. */
    private class FlakyContext(base: Context) : ContextWrapper(base) {
        @Volatile var watchFails = false
        @Volatile var safetyFails = false
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val real = baseContext.getSharedPreferences(name, mode)
            return when (name) {
                "robot_watch" -> FlakyPrefs(real) { watchFails }
                "messaging_safety" -> FlakyPrefs(real) { safetyFails }
                else -> real
            }
        }
    }

    /** O cenário até o processo morrer no meio da pausa; devolve o "oi" que chegou nela. */
    private fun pauseAndProcessDies(): OperationalEvent {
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
        t = t0 + 10 * minute
        watch().recordAlive(t, force = true)
        return event("k2b-m1", "oi", time = t0 + 20 * minute)
    }

    private fun reconnectAt2142AndProcess(m1: OperationalEvent) = runBlocking {
        val t0 = clock
        t = t0 + 42 * minute
        val openWindow = settings.operationalEnabled && !settings.paused
        assertTrue("passou a hora do limite: o robô voltou sozinho", openWindow)
        assertTrue(watch().onListenerConnectedHeartbeat(at = t, openWindow = openWindow))
        procBlind().process(batch(chat, m1), receivedAt = mapOf(m1.eventKey to t))
        assertEquals("a janela nasce do fim da pausa", t0 + 40 * minute, watch().blindFrom)
        assertTrue("o robô respondeu o que chegou durante a pausa por limite: ${sent()}", sent().isEmpty())
    }

    @Test fun `caca K2b - the watch file refuses the write - the robot stays paused and the release runs again once it can`() {
        val m1 = pauseAndProcessDies()
        val t0 = clock
        // Disco de VERDADE recusando (SharedPreferencesImpl real, caça K3d): o commit aplica na memória antes de gravar e não desfaz.
        val watchDisk = BrokenDisk(context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE))

        // 21:42: a liberação não consegue gravar a barreira e o sinal de vida: não pode soltar o robô sem eles.
        t = t0 + 42 * minute
        watchDisk.breakIt()
        assertTrue("sem gravar a barreira o robô segue pausado", settings.paused)
        assertTrue("o disco ainda diz pausado", diskBoolean(sharedPrefsDiskText(safetyPrefs), "paused") == true)
        assertTrue("e continua sendo a pausa do limite por hora", settings.pausedOnlyForHourlyLimit())
        assertEquals("o sinal de vida no DISCO não andou", t0 + 10 * minute, diskLong(watchDisk.diskText(), "listener_last_alive_at"))
        assertEquals("a barreira não chegou ao disco", null, diskLong(watchDisk.diskText(), "blind_window_merge_barrier_at"))

        // O disco volta: a liberação roda de novo e tudo fica como se nada tivesse falhado.
        watchDisk.heal()
        reconnectAt2142AndProcess(m1)
    }

    @Test fun `caca K2b - the process dies between the watch write and the paused write - still paused, and the release runs again unchanged`() {
        val m1 = pauseAndProcessDies()
        val t0 = clock
        val flaky = FlakyContext(context)
        settings = MessagingSettings(flaky, now = { t })

        // 21:42: a barreira e o sinal de vida (21:40) JÁ foram gravados; o `paused = false` não chegou ao disco (o processo morreu ali).
        t = t0 + 42 * minute
        flaky.safetyFails = true
        val died = runCatching { settings.paused }
        assertTrue("a gravação de `paused` falhou: ${died.getOrNull()}", died.isFailure)
        assertTrue("o disco ainda diz pausado: o processo novo libera de novo", safetyPrefs.getBoolean("paused", false))
        assertEquals("o sinal de vida já foi puxado para o fim da pausa", t0 + 40 * minute, watch().lastAliveAt)

        // O processo novo lê `paused`: a liberação roda de novo, e rodar duas vezes não muda nada.
        flaky.safetyFails = false
        assertFalse("a liberação rodou de novo e soltou o robô", settings.paused)
        assertEquals("rodar a liberação de novo não mexe no sinal de vida", t0 + 40 * minute, watch().lastAliveAt)
        assertFalse(settings.paused)
        assertEquals("ler `paused` de novo (já liberado) não muda nada", t0 + 40 * minute, watch().lastAliveAt)
        reconnectAt2142AndProcess(m1)
    }

    // ---------- a dona religando: a mesma ordem ----------

    /** Uma queda às 21:00..21:05, a dona pausa às 21:06, e às 21:40 religa por um celular que falha como o teste mandar. */
    private fun ownerPausesThenDiskFails(): FlakyContext {
        val t0 = clock
        t = t0
        watch().recordAlive(t0, force = true)
        t = t0 + 5 * minute
        assertTrue(watch().onListenerConnectedHeartbeat(at = t))
        t = t0 + 6 * minute
        settings.setPausedFromOwner(true)
        t = t0 + 40 * minute
        return FlakyContext(context).also { settings = MessagingSettings(it, now = { t }) }
    }

    @Test fun `the process dies while the owner turns the robot on - the window is already gone from the disk and it is still paused`() {
        val flaky = ownerPausesThenDiskFails()
        flaky.safetyFails = true
        assertTrue("a gravação de `paused` falhou", runCatching { settings.setPausedFromOwner(false) }.isFailure)
        assertEquals("o disco ainda diz pausado", true, diskBoolean(sharedPrefsDiskText(safetyPrefs), "paused"))
        val disk = sharedPrefsDiskText(context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE))
        assertEquals("o sinal de vida já está no disco", t, diskLong(disk, "listener_last_alive_at"))
        assertEquals("a janela da queda já saiu do disco", 0L, diskLong(disk, "blind_window_from"))

        flaky.safetyFails = false
        settings.setPausedFromOwner(false)
        assertFalse(settings.paused)
        t += 10 * minute
        assertTrue(watch().onListenerConnectedHeartbeat(at = t))
        assertEquals("a janela nova nasce de quando ela religou", clock + 40 * minute, watch().blindFrom)
    }

    @Test fun `the watch file refuses the write - the owner cannot turn the robot on without it, and can once it writes`() {
        val flaky = ownerPausesThenDiskFails()
        flaky.watchFails = true
        assertTrue("não liga calado", runCatching { settings.setPausedFromOwner(false) }.isFailure)
        assertEquals("segue pausado no disco", true, diskBoolean(sharedPrefsDiskText(safetyPrefs), "paused"))
        assertTrue(settings.paused)

        flaky.watchFails = false
        settings.setPausedFromOwner(false)
        assertFalse(settings.paused)
        assertEquals(t, watch().lastAliveAt)
    }

    // ---------- o método novo: nunca recua, nunca inventa ----------

    @Test fun `caca K2b - releasing twice or with an older clock never lowers the barrier or the signal of life`() {
        val t0 = clock
        t = t0
        watch().recordAlive(t0, force = true)
        t = t0 + 5 * minute
        assertTrue(watch().onListenerConnectedHeartbeat(at = t)) // janela da queda: t0..t0+5
        assertTrue(watch().markPauseReleasedAndAlive(t0 + 40 * minute))
        assertEquals(t0 + 40 * minute, watch().lastAliveAt)
        // De novo, igual: nada muda.
        assertTrue(watch().markPauseReleasedAndAlive(t0 + 40 * minute))
        assertEquals(t0 + 40 * minute, watch().lastAliveAt)
        // Relógio que recuou (3 min depois da 1ª queda): não baixa nem o sinal de vida nem a barreira.
        assertTrue(watch().markPauseReleasedAndAlive(t0 + 3 * minute, clockNow = t0 + 40 * minute))
        assertEquals(t0 + 40 * minute, watch().lastAliveAt)
        // A barreira (21:40) segue valendo: a queda nova (reconexão às 21:50) não junta com a janela que acabou às 21:05.
        t = t0 + 50 * minute
        assertTrue(watch().onListenerConnectedHeartbeat(at = t))
        assertEquals("a queda nova nasce do fim da pausa, sem juntar com a de antes", t0 + 40 * minute, watch().blindFrom)
    }

    @Test fun `caca K2b - releasing with no signal of life recorded yet does not invent one`() {
        assertEquals(0L, watch().lastAliveAt)
        assertTrue(watch().markPauseReleasedAndAlive(clock))
        assertEquals("sem sinal de vida anterior a liberação não cria um", 0L, watch().lastAliveAt)
    }
}
