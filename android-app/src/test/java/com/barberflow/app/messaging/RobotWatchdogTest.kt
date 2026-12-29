package com.barberflow.app.messaging

import android.Manifest
import android.app.AlarmManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import com.barberflow.app.AppStartup
import com.barberflow.app.MainActivity
import com.barberflow.app.cardapio.hora
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.ZoneId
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import org.robolectric.util.ReflectionHelpers

/** O vigia (spec C): funciona com ou sem o modo "robô ligado", só religa o que está desconectado e avisa na segunda vez. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RobotWatchdogTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val alarmManager: AlarmManager get() = context.getSystemService(AlarmManager::class.java)
    private val notifications: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val originalRebinder = AppStartup.listenerRebinder
    private val originalLicense = robotLicenseProvider
    private val originalEnabled = KeepAlive.enabled
    private val originalStarter = KeepAlive.starter
    private val originalBackground = RobotWatchdog.background
    private val originalClock = RobotWatchdog.clock
    private var rebinds = 0
    private val starts = mutableListOf<Intent>()
    private val listener = "${RuntimeEnvironment.getApplication().packageName}/com.barberflow.app.messaging.WhatsAppNotificationService"

    private fun alert(): Notification? = shadowOf(notifications).getNotification(RobotAlerts.NOTIFICATION_ID)
    private fun grantListener(granted: Boolean) =
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", if (granted) listener else "")
    private fun alarms() = shadowOf(alarmManager).scheduledAlarms

    @Before fun configuredAndDisconnected() {
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_diary", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(BatteryReminder.PREFS_FILE, Context.MODE_PRIVATE).edit().clear().commit()
        KeepAlive.resetPendingForTest()
        MessagingSettings(context).apply { setListenerConnected(false); operationalEnabled = true; paused = false }
        robotLicenseProvider = { true }
        RobotWatchdog.background = { it.run() }
        KeepAlive.enabled = { true }
        KeepAlive.starter = { _, intent -> starts += intent }
        rebinds = 0
        AppStartup.listenerRebinder = { rebinds++ }
        grantListener(true)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After fun restore() {
        // Uma rodada abre o banco do aplicativo, que é um só por processo: aberto, ele quebraria o teste seguinte.
        AppDatabase.closeForTest()
        AppStartup.listenerRebinder = originalRebinder
        robotLicenseProvider = originalLicense
        KeepAlive.enabled = originalEnabled
        KeepAlive.starter = originalStarter
        RobotWatchdog.background = originalBackground
        RobotWatchdog.clock = originalClock
        MessagingSettings(context).setListenerConnected(false)
        grantListener(false)
        AppDatabase.resetForTest()
    }

    // ---------- o alarme ----------

    @Test fun `arm schedules one inexact allow-while-idle alarm about ten minutes out to an explicit immutable receiver`() {
        RobotWatchdog.arm(context)
        val all = alarms()
        assertEquals(1, all.size)
        val alarm = all.single()
        assertTrue("setAndAllowWhileIdle", alarm.allowWhileIdle)
        assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.type)
        val delay = alarm.triggerAtTime - SystemClock.elapsedRealtime()
        assertTrue("cerca de 10 min, não $delay", delay in 9 * 60_000L..11 * 60_000L)

        val shadow = shadowOf(alarm.operation)
        assertTrue(shadow.isBroadcastIntent)
        assertEquals(RobotWatchdogReceiver::class.java.name, shadow.savedIntent.component!!.className)
        assertEquals(RobotWatchdog.ACTION_TICK, shadow.savedIntent.action)
        assertTrue("FLAG_IMMUTABLE", shadow.flags and PendingIntent.FLAG_IMMUTABLE != 0)
    }

    @Test fun `arming twice never leaves two alarms`() {
        RobotWatchdog.arm(context)
        RobotWatchdog.arm(context)
        assertEquals(1, alarms().size)
    }

    @Test fun `ensureArmed arms when nothing is scheduled and leaves a healthy alarm alone`() {
        RobotWatchdog.ensureArmed(context)
        assertEquals(1, alarms().size)
        val first = alarms().single().triggerAtTime
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(1))
        RobotWatchdog.ensureArmed(context)
        assertEquals("abrir o app não empurra o vigia para depois", first, alarms().single().triggerAtTime)
    }

    @Test fun `ensureArmed re-arms when the recorded tick time has long passed`() {
        RobotWatchdog.arm(context)
        RobotWatchState(context).nextTickAt = System.currentTimeMillis() - 60 * 60_000L
        shadowOf(alarmManager).scheduledAlarms.clear()
        RobotWatchdog.ensureArmed(context)
        assertEquals(1, alarms().size)
    }

    @Test fun `ensureArmed does nothing for a robot that is not configured`() {
        MessagingSettings(context).clearLocalData()
        RobotWatchdog.ensureArmed(context)
        assertTrue(alarms().isEmpty())
    }

    @Test fun `cancel removes the alarm`() {
        RobotWatchdog.arm(context)
        RobotWatchdog.cancel(context)
        assertTrue(alarms().isEmpty())
    }

    /** Até o Android 14, "forçar parada" apaga o alarme e deixa o PendingIntent; o processo seguinte nasce sem nada na memória. */
    private fun newProcess() = ReflectionHelpers.setStaticField(RobotWatchdog::class.java, "armedFor", 0L)
    private fun forceStop() {
        val pending = requireNotNull(alarms().single().operation)
        alarmManager.cancel(pending)
        newProcess()
        assertTrue(alarms().isEmpty())
        assertFalse("o PendingIntent ficou", shadowOf(pending).isCanceled)
    }
    private fun dueIn() = alarms().single().triggerAtTime - SystemClock.elapsedRealtime()

    @Test fun `after a force stop the watchdog is armed again for the time it already had`() {
        RobotWatchdog.arm(context)
        RobotWatchState(context).nextTickAt = System.currentTimeMillis() + 4 * 60_000L
        forceStop()
        RobotWatchdog.ensureArmed(context)
        assertEquals("o vigia voltou a ter alarme", 1, alarms().size)
        assertTrue("na hora que já tinha, não daqui a 10 min: ${dueIn()}", dueIn() in 3 * 60_000L..4 * 60_000L)

        val first = alarms().single().triggerAtTime
        alarmManager.cancel(alarms().single().operation!!)
        RobotWatchdog.ensureArmed(context)
        assertEquals("apagado logo depois de voltar: repõe na mesma hora", first, alarms().single().triggerAtTime)
    }

    @Test fun `a round that came due while force stopped runs within a minute, however many times the process is born`() {
        for (late in listOf(2 * 60_000L, 3 * 3_600_000L)) {
            RobotWatchdog.arm(context)
            RobotWatchState(context).nextTickAt = System.currentTimeMillis() - late
            forceStop()
            RobotWatchdog.ensureArmed(context)
            assertEquals("venceu há ${late / 60_000L} min", 60_000L, dueIn())
        }

        repeat(3) {
            RobotWatchState(context).nextTickAt -= 15_000L // passaram 15 segundos
            newProcess()
            RobotWatchdog.ensureArmed(context)
            assertEquals("um alarme só", 1, alarms().size)
        }
        assertTrue("processo novo não empurra a rodada: ${dueIn()}", dueIn() in 1L..15_000L)
    }

    /** Passa o tempo nos dois relógios, mesmo que nos testes só o do alarme ande. */
    private fun passes(ms: Long) {
        val before = System.currentTimeMillis()
        SystemClock.sleep(ms)
        RobotWatchState(context).nextTickAt -= ms - (System.currentTimeMillis() - before)
    }

    @Test fun `a cancelled alarm is not waited for even if its time was kept`() {
        RobotWatchdog.arm(context)
        RobotWatchdog.cancel(context)
        SystemClock.sleep(12 * 60_000L)
        RobotWatchState(context).nextTickAt = System.currentTimeMillis() - 2 * 60_000L
        RobotWatchdog.ensureArmed(context)
        assertEquals("sem alarme de pé, marca outro", 60_000L, dueIn())
    }

    @Test fun `on a phone that kills the app all the time the watchdog still fires at its original time`() {
        for (erased in listOf(false, true)) {
            RobotWatchdog.arm(context)
            val original = alarms().single().triggerAtTime
            repeat(9) {
                passes(60_000L)
                if (erased) forceStop() else newProcess()
                RobotWatchdog.ensureArmed(context)
                val shift = alarms().single().triggerAtTime - original
                assertTrue("processo novo empurrou o vigia em $shift ms", shift in -5_000L..5_000L)
            }
            passes(66_000L)
            assertTrue("chegou a hora", alarms().single().triggerAtTime <= SystemClock.elapsedRealtime())
        }
    }

    @Test fun `a kept time that makes no sense never leaves the watchdog further than ten minutes`() {
        for (ahead in listOf(19 * 60_000L, 3 * 3_600_000L)) {
            RobotWatchdog.arm(context)
            RobotWatchState(context).nextTickAt = System.currentTimeMillis() + ahead
            forceStop()
            RobotWatchdog.ensureArmed(context)
            assertEquals("relógio mexido: guardava ${ahead / 60_000L} min", RobotWatchdog.INTERVAL_MS, dueIn())
        }
    }

    // ---------- a rodada ----------

    @Test fun `a run re-arms the next one while the robot is configured and licensed`() {
        RobotWatchdog.run(context)
        assertEquals(1, alarms().size)
    }

    @Test fun `run arms the next alarm before reading the license and keeps it if the license check throws`() {
        val nowMs = 1_700_000_000_000L
        RobotWatchdog.clock = { nowMs }
        RobotWatchdog.arm(context)
        shadowOf(alarmManager).scheduledAlarms.clear()
        var alarmsDuringLicenseCheck = -1
        robotLicenseProvider = {
            alarmsDuringLicenseCheck = alarms().size
            throw IllegalStateException("leitura de licença falhou")
        }

        RobotWatchdog.run(context)

        assertEquals("o próximo alarme já deve estar armado antes de ler a licença", 1, alarmsDuringLicenseCheck)
        assertEquals("mesmo se a leitura de licença falhar, o vigia continua armado", 1, alarms().size)
        assertTrue("nextTickAt foi renovado para o próximo alarme", RobotWatchState(context).nextTickAt > nowMs)
    }

    @Test fun `a fired tick clears nextTickAt right away so ensureArmed re-arms even with the old PendingIntent still alive`() {
        val nowMs = 1_700_000_000_000L
        RobotWatchdog.clock = { nowMs }
        // No Android o PendingIntent continua existindo depois que o alarme dispara (FLAG_NO_CREATE não prova alarme
        // armado). Aqui o PendingIntent fica vivo de propósito (alarme ainda listado), como no aparelho.
        RobotWatchdog.arm(context)
        val first = alarms().single().triggerAtTime
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(1))

        // Simula o executor de fundo travado: o tick chega, mas a rodada não roda.
        RobotWatchdog.background = { }
        RobotWatchdogReceiver().onReceive(context, Intent(RobotWatchdog.ACTION_TICK))
        assertEquals("início do tick zera nextTickAt", 0L, RobotWatchState(context).nextTickAt)

        RobotWatchdog.ensureArmed(context)

        assertTrue("ensureArmed percebe nextTickAt zerado e rearma", alarms().single().triggerAtTime > first)
        assertTrue(RobotWatchState(context).nextTickAt > nowMs)
    }

    @Test fun `connected listener is never touched by a run, however many`() {
        MessagingSettings(context).setListenerConnected(true)
        repeat(5) { RobotWatchdog.run(context) }
        assertEquals("recover NUNCA com o ouvinte conectado", 0, rebinds)
        assertNull(alert())
    }

    @Test fun `a connected robot with battery optimization on gets the battery reminder, never while paused`() {
        val powerManager = context.getSystemService(PowerManager::class.java)
        shadowOf(powerManager).setIgnoringBatteryOptimizations(context.packageName, false)
        MessagingSettings(context).apply { setListenerConnected(true); paused = true }

        RobotWatchdog.run(context)
        assertNull("pausado: não manda lembrete de bateria", shadowOf(notifications).getNotification(BatteryReminder.NOTIFICATION_ID))

        MessagingSettings(context).paused = false
        RobotWatchdog.run(context)
        assertNotNull("ligado e com otimização: manda lembrete de bateria", shadowOf(notifications).getNotification(BatteryReminder.NOTIFICATION_ID))

        shadowOf(powerManager).setIgnoringBatteryOptimizations(context.packageName, true)
        RobotWatchdog.run(context)
        assertNull("bateria liberada: cancela o lembrete", shadowOf(notifications).getNotification(BatteryReminder.NOTIFICATION_ID))
    }

    @Test fun `disconnected with permission - first run recovers and stays quiet, second run still down raises DESCONECTADO`() {
        RobotWatchdog.run(context)
        assertEquals(1, rebinds)
        assertNull("uma queda de poucos minutos não avisa", alert())

        RobotWatchdog.run(context)
        assertEquals("tenta religar de novo", 2, rebinds)
        val raised = requireNotNull(alert())
        assertEquals(RobotAlerts.TEXT_DESCONECTADO, raised.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals(RobotAlerts.CHANNEL_PARADO, raised.channelId)
    }

    @Test fun `watchdog tries to recover before raising DESCONECTADO and stays quiet if recovery reconnects`() {
        RobotWatchState(context).disconnectedStrikes = 1
        var hadAlertDuringRecover = false
        AppStartup.listenerRebinder = {
            rebinds++
            hadAlertDuringRecover = alert() != null
            MessagingSettings(context).setListenerConnected(true)
        }

        RobotWatchdog.run(context)

        assertEquals("tentou religar", 1, rebinds)
        assertFalse("não pode levantar aviso antes de tentar religar", hadAlertDuringRecover)
        assertNull("se o recover reconectou o ouvinte, não levanta aviso DESCONECTADO", alert())
        assertEquals(0, RobotWatchState(context).disconnectedStrikes)
    }

    @Test fun `watchdog calls recover before raising DESCONECTADO even when recovery does not reconnect`() {
        RobotWatchState(context).disconnectedStrikes = 1
        var hadAlertDuringRecover = false
        AppStartup.listenerRebinder = {
            rebinds++
            hadAlertDuringRecover = alert() != null
        }

        RobotWatchdog.run(context)

        assertEquals(1, rebinds)
        assertFalse("recover tem de rodar antes de postar o aviso DESCONECTADO", hadAlertDuringRecover)
        assertEquals(
            RobotAlerts.TEXT_DESCONECTADO,
            requireNotNull(alert()).extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString(),
        )
    }

    @Test fun `third and fourth runs still down do not ring again`() {
        repeat(2) { RobotWatchdog.run(context) }
        val shadow = shadowOf(notifications)
        assertEquals(1, shadow.size())
        repeat(3) { RobotWatchdog.run(context) }
        assertEquals("um toque por parada", 1, shadow.size())
    }

    @Test fun `a disconnect that came back within the interval never alerts`() {
        RobotWatchdog.run(context) // caiu, tentou religar
        MessagingSettings(context).setListenerConnected(true) // voltou
        RobotWatchdog.run(context)
        MessagingSettings(context).setListenerConnected(false) // caiu de novo, outra queda
        RobotWatchdog.run(context)
        assertNull("a queda nova começa a contar do zero", alert())
        assertEquals(1, RobotWatchState(context).disconnectedStrikes)
    }

    @Test fun `without the notification permission it never tries to recover, and raises the permission alert once`() {
        grantListener(false)
        RobotWatchdog.run(context)
        assertEquals(0, rebinds)
        val raised = requireNotNull(alert())
        assertEquals(RobotAlerts.TEXT_PERMISSAO, raised.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals(RobotAlerts.CHANNEL_PARADO, raised.channelId)

        repeat(3) { RobotWatchdog.run(context) }
        assertEquals("um toque por parada", 1, shadowOf(notifications).size())
        assertEquals(0, rebinds)
    }

    @Test fun `the permission alert from the watchdog never fires for a paused robot or one that is not configured`() {
        grantListener(false)
        MessagingSettings(context).paused = true // configurando ou pausado pela dona: o robô liga com a permissão em mãos
        repeat(3) { RobotWatchdog.run(context) }
        assertNull(alert())

        MessagingSettings(context).clearLocalData()
        repeat(3) { RobotWatchdog.run(context) }
        assertNull(alert())
    }

    @Test fun `the permission alert from the watchdog is dropped when the owner pauses right before it posts`() {
        grantListener(false)
        val settings = MessagingSettings(context)
        // Mesma regra de entrega que o vigia usa: a condição é conferida de novo na hora de postar.
        settings.paused = true
        assertFalse(RobotAlerts(context).raise(RobotAlertKind.PERMISSAO) { settings.alertStillApplies(RobotAlertKind.PERMISSAO) })
        assertNull(alert())
    }

    @Test fun `a robot paused by the owner is still recovered but never alerts`() {
        MessagingSettings(context).paused = true
        repeat(3) { RobotWatchdog.run(context) }
        assertEquals(3, rebinds)
        assertNull(alert())
    }

    @Test fun `a robot never configured does nothing, is not re-armed and the keep-alive is stopped`() {
        MessagingSettings(context).clearLocalData()
        RobotWatchdog.arm(context) // alarme antigo
        repeat(3) { RobotWatchdog.run(context) }
        assertEquals(0, rebinds)
        assertNull(alert())
        assertTrue("sem robô configurado o vigia se desliga", alarms().isEmpty())
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
    }

    @Test fun `when the license ends the watchdog stops itself and the keep-alive`() {
        robotLicenseProvider = { false }
        RobotWatchdog.run(context)
        assertEquals(0, rebinds)
        assertTrue(alarms().isEmpty())
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
    }

    @Test fun `when license is lost with robot enabled watchdog posts one activation alert opening Activation before cancelling`() {
        robotLicenseProvider = { false }
        RobotWatchdog.arm(context)

        RobotWatchdog.run(context)

        assertEquals(0, rebinds)
        assertTrue(alarms().isEmpty())
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
        val raised = requireNotNull(alert())
        assertEquals(RobotAlerts.TITLE_STOPPED, raised.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(RobotAlerts.TEXT_ATIVACAO, raised.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals(RobotAlerts.CHANNEL_PARADO, raised.channelId)
        val pending = requireNotNull(raised.contentIntent)
        val shadowPending = shadowOf(pending)
        assertTrue(shadowPending.isActivityIntent)
        assertEquals(MainActivity::class.java.name, shadowPending.savedIntent.component!!.className)
        assertTrue("toque no aviso de ativação deve abrir a tela Ativação", MainActivity.wantsOpenActivation(shadowPending.savedIntent))

        // Rodar de novo sem licença não repete o toque.
        RobotWatchdog.run(context)
        assertEquals(1, shadowOf(notifications).size())

        // clearIfRunning sem licença não pode apagar o aviso ATIVACAO; clearActivationAlert apaga.
        val settings = MessagingSettings(context).apply { setListenerConnected(true) }
        RobotAlerts(context).clearIfRunning(settings, licensed = false)
        assertNotNull("sem licença o aviso de ativação permanece", alert())
        RobotAlerts(context).clearActivationAlert()
        assertNull("após ativar o aviso de ativação sai da bandeja", alert())
    }

    @Test fun `no license with paused robot turns watchdog off without alarm`() {
        MessagingSettings(context).paused = true
        robotLicenseProvider = { false }
        RobotWatchdog.arm(context)

        RobotWatchdog.run(context)

        assertEquals(0, rebinds)
        assertTrue(alarms().isEmpty())
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
        assertNull("com robô já pausado, perder licença não levanta alarme de ativação", alert())
    }

    @Test fun `no license during the hourly-limit pause still alarms, since that pause ends by itself`() {
        val settings = MessagingSettings(context)
        settings.pauseForGlobalHourlyLimit()
        assertTrue(settings.paused)
        assertTrue(settings.pausedOnlyForHourlyLimit())
        RobotWatchdog.arm(context)
        robotLicenseProvider = { false }

        RobotWatchdog.run(context)

        assertNotNull("pausa da hora volta sozinha: sem licença o robô ficaria calado sem aviso", alert())
        assertTrue("o vigia continua se desligando sem licença", alarms().isEmpty())
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
    }

    @Test fun `activation completing during licenseRound does not cancel watchdog or post alert`() {
        postBatteryReminder()
        var checks = 0
        robotLicenseProvider = { ++checks > 1 }

        RobotWatchdog.run(context)

        assertNull("ativação durante licenseRound não levanta aviso de falta de licença", alert())
        assertEquals("o vigia segue armado", 1, alarms().size)
        assertNull("o modo robô ligado não é parado", shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
        assertEquals("com a licença válida, segue para runRobotChecks", 1, rebinds)
        assertNotNull("lembrete de bateria não foi cancelado como se faltasse licença", batteryReminder())
    }

    @Test fun `activation completing right before alert post drops alert and keeps watchdog armed`() {
        var checks = 0
        robotLicenseProvider = { ++checks > 2 }

        RobotWatchdog.run(context)

        assertNull("ativação na hora de postar derruba o aviso", alert())
        assertEquals("o vigia segue armado", 1, alarms().size)
        assertNull("o modo robô ligado não é parado", shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
        assertEquals("com a licença válida, segue para runRobotChecks", 1, rebinds)
    }

    @Test fun `activation completing during licenseRound with paused robot keeps watchdog armed and runs checks`() {
        MessagingSettings(context).paused = true
        var checks = 0
        robotLicenseProvider = { ++checks > 1 }

        RobotWatchdog.run(context)

        assertNull(alert())
        assertEquals("o vigia segue armado mesmo com o robô pausado", 1, alarms().size)
        assertNull("o modo robô ligado não é parado", shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
        assertEquals("pausado e licenciado: runRobotChecks religa o ouvinte em silêncio", 1, rebinds)
    }

    @Test fun `activation completing right before cancel keeps watchdog armed and clears alert when listener is connected`() {
        MessagingSettings(context).setListenerConnected(true)
        var checks = 0
        robotLicenseProvider = { ++checks > 3 }

        RobotWatchdog.run(context)

        assertEquals("chegou à conferência antes de cancelar", 4, checks)
        assertNull("com o ouvinte conectado e licenciado, runRobotChecks limpa o aviso recém-postado", alert())
        assertEquals("o vigia segue armado", 1, alarms().size)
        assertNull("o modo robô ligado não é parado", shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
    }

    @Test fun `owner pause is not the hourly-limit pause`() {
        // Controle: a pausa da dona (e a de segurança) não é a da hora; segue calando o alarme.
        val settings = MessagingSettings(context)
        settings.paused = true
        assertFalse(settings.pausedOnlyForHourlyLimit())
        assertFalse(MessagingSettings(context).also { it.paused = false }.pausedOnlyForHourlyLimit())
    }

    @Test fun `a run delivers a pending alert signal that nobody drained`() {
        val settings = MessagingSettings(context)
        MessagingSettings(context).setListenerConnected(true)
        repeat(3) { settings.recordOperationalResult(SendResult.Failed("x")) }
        RobotWatchdog.run(context)
        assertNotNull(alert())
    }

    // ---------- pausa da hora: ela volta sozinha, então queda e permissão perdida precisam avisar ----------

    @Test fun `during the hourly-limit pause a listener that stays down raises DESCONECTADO on the second run`() {
        MessagingSettings(context).pauseForGlobalHourlyLimit()
        assertTrue(MessagingSettings(context).paused)

        RobotWatchdog.run(context)
        assertEquals("a 1ª rodada só religa", 1, rebinds)
        assertEquals("PAUSA_HORA", RobotWatchState(context).activeAlertKind)
        assertEquals("pausa da hora sai pelo canal principal", RobotAlerts.CHANNEL_PARADO, requireNotNull(alert()).channelId)

        // Simula 31 min entre as rodadas para a 2ª rodada ficar fora da guarda de som de 30 min.
        RobotWatchState(context).lastSoundAt = System.currentTimeMillis() - RobotAlerts.SOUND_GUARD_MS - 60_000L
        RobotWatchdog.run(context)
        assertEquals(2, rebinds)
        assertEquals("DESCONECTADO", RobotWatchState(context).activeAlertKind)
        val raised = requireNotNull(alert())
        assertEquals(RobotAlerts.TEXT_DESCONECTADO, raised.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals(RobotAlerts.CHANNEL_PARADO, raised.channelId)
    }

    @Test fun `hourly pause alert drained by watchdog uses house timezone and omits numero`() {
        try {
            val db = AppDatabase.open(context)
            runBlocking<Unit> {
                db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Manaus"))
            }
            val settings = MessagingSettings(context)
            settings.setListenerConnected(true)
            settings.pauseForGlobalHourlyLimit()
            val resumeAt = requireNotNull(settings.hourlyLimitResumeAt())

            RobotWatchdog.run(context)

            val raised = requireNotNull(alert())
            val expectedHora = hora(Instant.ofEpochMilli(resumeAt), ZoneId.of("America/Manaus"))
            assertEquals(RobotAlerts.CHANNEL_PARADO, raised.channelId)
            assertEquals("Robô em pausa até $expectedHora", raised.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            val bigText = raised.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
            assertEquals(
                "Chegaram muitas mensagens de uma vez. Ele volta sozinho às $expectedHora. Até lá, responda no WhatsApp.",
                bigText,
            )
            assertFalse(bigText.contains("número", ignoreCase = true))
        } finally {
            AppDatabase.closeForTest()
        }
    }

    @Test fun `during the hourly-limit pause a revoked notification permission raises PERMISSAO and never tries to recover`() {
        grantListener(false)
        MessagingSettings(context).pauseForGlobalHourlyLimit()

        RobotWatchdog.run(context)

        assertEquals(0, rebinds)
        assertEquals("PERMISSAO", RobotWatchState(context).activeAlertKind)
        assertEquals(
            RobotAlerts.TEXT_PERMISSAO,
            requireNotNull(alert()).extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString(),
        )
    }

    // Mudou de propósito (P30): antes este teste esperava NENHUM aviso. A parada por erro passou a ser marcada como falha, e
    // o vigia repõe o aviso dela quando o celular reinicia (a bandeja esvazia). Queda e permissão continuam caladas.
    @Test fun `a safety pause is warned again once after a reboot and keeps DESCONECTADO and PERMISSAO quiet`() {
        MessagingSettings(context).pauseForSafety()
        repeat(3) { RobotWatchdog.run(context) }
        assertEquals("só religa", 3, rebinds)
        assertEquals("FALHAS", RobotWatchState(context).activeAlertKind)

        // Já avisado: dispensado pela dona, a volta seguinte não toca de novo.
        notifications.cancel(RobotAlerts.NOTIFICATION_ID)
        RobotWatchdog.run(context)
        assertNull(alert())

        // Reiniciou: o aviso volta, uma vez.
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        RobotWatchdog.run(context)
        assertEquals(RobotAlerts.TEXT_FALHAS, requireNotNull(alert()).extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        notifications.cancel(RobotAlerts.NOTIFICATION_ID)
        RobotWatchdog.run(context)
        assertNull(alert())

        grantListener(false)
        repeat(2) { RobotWatchdog.run(context) }
        assertNull(alert())
    }

    // ---------- o receptor ----------

    @Test fun `boot with the listener still down asks Android to rebind right away, not only on the next tick`() {
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals("achado 3 da caça C: o boot já chama recover", 1, rebinds)
        assertEquals(1, RobotWatchState(context).disconnectedStrikes)
    }

    @Test fun `the alarm broadcast runs the tick even without goAsync support`() {
        RobotWatchdogReceiver().onReceive(context, Intent(RobotWatchdog.ACTION_TICK))
        assertEquals("sem ouvinte conectado e com permissão: tentou religar", 1, rebinds)
        assertEquals(1, alarms().size)
    }

    @Test fun `a late alarm is measured in the robot diary even though the receiver clears the tick time first`() {
        val now = 1_700_000_000_000L
        RobotWatchdog.clock = { now }
        RobotWatchState(context).nextTickAt = now - 8 * 60_000L

        RobotWatchdogReceiver().onReceive(context, Intent(RobotWatchdog.ACTION_TICK))

        val late = RobotDiary(context).events().firstOrNull { it.type == RobotDiary.VIGIA_ATRASOU }
        assertNotNull("atraso do alarme deve entrar no diário mesmo com o receptor zerando nextTickAt antes", late)
        assertEquals(8 * 60_000L, late!!.value)
        assertTrue(RobotDiary(context).report(null).any { it.contains("maior atraso 8 min") })
    }

    @Test fun `boot and package replaced arm the watchdog and start the keep-alive when the robot is configured`() {
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            shadowOf(alarmManager).scheduledAlarms.clear()
            starts.clear()
            RobotWatchdogReceiver().onReceive(context, Intent(action))
            assertEquals("$action arma o vigia", 1, alarms().size)
            assertEquals("$action liga o modo", 1, starts.size)
        }
    }

    @Test fun `when a wrong date is fixed the watchdog and the keep-alive come back without opening the app`() {
        // Data errada: o plano aparece vencido, a rodada avisa e desliga o vigia e o modo ligado.
        robotLicenseProvider = { false }
        RobotWatchdog.arm(context)
        RobotWatchdog.run(context)
        assertTrue(alarms().isEmpty())
        starts.clear()

        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertTrue("ainda sem licença: nada volta", alarms().isEmpty())
        assertTrue(starts.isEmpty())

        robotLicenseProvider = { true }
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals("data corrigida arma o vigia", 1, alarms().size)
        assertEquals("e liga o modo", 1, starts.size)
    }

    @Test fun `a clock change never turns on a robot the owner left off`() {
        MessagingSettings(context).operationalEnabled = false
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertTrue(alarms().isEmpty())
        assertTrue(starts.isEmpty())
    }

    @Test fun `after a boot the first tick already alerts when the listener never came back and permission exists`() {
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNull("o boot em si não avisa", alert())
        assertEquals("o boot já tenta religar o ouvinte desconectado", 1, rebinds)
        RobotWatchdog.run(context) // ~10 min depois, ainda desconectado
        assertNotNull(alert())
        assertEquals("tenta religar de novo na primeira rodada antes de avisar", 2, rebinds)
    }

    @Test fun `boot and package replaced recover a disconnected listener with permission right away`() {
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            rebinds = 0
            MessagingSettings(context).setListenerConnected(false)
            grantListener(true)
            RobotWatchdogReceiver().onReceive(context, Intent(action))
            assertEquals("$action deve tentar religar ouvinte desconectado com permissão", 1, rebinds)
        }

        // Ouvinte já conectado: nunca toca nele no boot ou atualização.
        rebinds = 0
        MessagingSettings(context).setListenerConnected(true)
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertEquals("ouvinte conectado não sofre rebind no boot/atualização", 0, rebinds)

        // Sem permissão: nunca tenta religar no boot ou atualização.
        MessagingSettings(context).setListenerConnected(false)
        grantListener(false)
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertEquals("sem permissão não tenta religar no boot/atualização", 0, rebinds)
    }

    @Test fun `after a boot with the listener back the first tick stays quiet`() {
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertEquals("a atualização já tenta religar enquanto está desconectado", 1, rebinds)
        MessagingSettings(context).setListenerConnected(true)
        RobotWatchdog.run(context)
        assertNull(alert())
        assertEquals("com o ouvinte de volta, a primeira rodada não toca nele", 1, rebinds)
        assertEquals(0, RobotWatchState(context).disconnectedStrikes)
    }

    @Test fun `after a boot without the notification permission nothing is counted`() {
        grantListener(false)
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(0, RobotWatchState(context).disconnectedStrikes)
        RobotWatchdog.run(context)
        assertEquals("robô ligado e sem permissão: é o aviso de permissão, não o de desconexão", RobotAlerts.TEXT_PERMISSAO,
            requireNotNull(alert()).extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals(0, RobotWatchState(context).disconnectedStrikes)
    }

    @Test fun `after a boot with the listener already connected nothing is counted against it`() {
        MessagingSettings(context).setListenerConnected(true)
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals("o Android já religou o ouvinte antes do aviso de boot chegar", 0, RobotWatchState(context).disconnectedStrikes)
        assertEquals(1, alarms().size)
        MessagingSettings(context).setListenerConnected(false) // uma queda curta junto da primeira rodada
        RobotWatchdog.run(context)
        assertNull("sem a tolerância de duas rodadas seria um falso alarme", alert())
    }

    @Test fun `boot and package replaced do nothing for a robot that is not configured`() {
        MessagingSettings(context).clearLocalData()
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            RobotWatchdogReceiver().onReceive(context, Intent(action))
        }
        assertTrue(alarms().isEmpty())
        assertTrue(starts.isEmpty())
    }

    @Test fun `boot without the keep-alive flag still arms the watchdog`() {
        KeepAlive.enabled = { false }
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(1, alarms().size)
        assertTrue(starts.isEmpty())
    }

    @Test fun `unknown broadcast actions are ignored`() {
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_USER_PRESENT))
        RobotWatchdogReceiver().onReceive(context, Intent())
        assertTrue(alarms().isEmpty())
        assertEquals(0, rebinds)
    }

    @Test fun `the receiver is declared in the manifest for boot and for package replaced`() {
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            val found = context.packageManager.queryBroadcastReceivers(Intent(action).setPackage(context.packageName), 0)
            assertTrue("$action sem receptor no manifest", found.any { it.activityInfo.name == RobotWatchdogReceiver::class.java.name })
        }
    }

    // ---------- lembrete de bateria não fica preso na bandeja quando o robô para de valer ----------

    private fun batteryReminder(): Notification? = shadowOf(notifications).getNotification(BatteryReminder.NOTIFICATION_ID)

    private fun postBatteryReminder() {
        BatteryReminder(context).check(false)
        assertNotNull("o lembrete subiu", batteryReminder())
    }

    @Test fun `turning the robot off removes the battery reminder from the tray`() {
        postBatteryReminder()
        MessagingSettings(context).operationalEnabled = false

        RobotWatchdog.run(context)

        assertNull("robô desligado: o lembrete de bateria perdeu o sentido", batteryReminder())
    }

    @Test fun `losing the license removes the battery reminder from the tray`() {
        postBatteryReminder()
        robotLicenseProvider = { false }

        RobotWatchdog.run(context)

        assertNull("sem licença o robô não roda: o lembrete de bateria perdeu o sentido", batteryReminder())
    }

    @Test fun `erasing the data removes the battery reminder from the tray`() {
        postBatteryReminder()

        stopRobotExtras(context)

        assertNull("dados apagados: o lembrete de bateria perdeu o sentido", batteryReminder())
    }

    // ---------- recusa do Android ao ligar o modo "robô ligado" ----------

    @Test fun `boot refused without prior license stop retries on later watchdog rounds until accepted without rewriting failure`() {
        ShadowLog.clear()
        try {
            MessagingSettings(context).setListenerConnected(true)
            val state = RobotWatchState(context)
            assertFalse("pré-condição: sem falta de licença antes do boot", state.keepAliveStoppedForLicense)

            var attempts = 0
            var refuse = true
            KeepAlive.starter = { _, _ ->
                attempts++
                if (refuse) throw ForegroundServiceStartNotAllowedException("segundo plano")
            }

            RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
            assertEquals("boot tenta ligar o modo robô ligado", 1, attempts)
            val firstFailureAt = state.keepAliveFailureAt
            assertTrue(firstFailureAt > 0L)
            assertEquals(1, ShadowLog.getLogsForTag("KeepAlive").size)

            // Rodada seguinte com Android ainda recusando: tenta de novo sem regravar o diagnóstico nem repetir o log.
            RobotWatchdog.run(context)
            assertEquals("boot recusado sem falta de licença antes precisa tentar de novo na rodada seguinte", 2, attempts)
            assertEquals("mesma recusa não regrava o carimbo de falha", firstFailureAt, state.keepAliveFailureAt)
            assertEquals("mesma recusa não repete Log.w", 1, ShadowLog.getLogsForTag("KeepAlive").size)

            // Recusado de novo: continua tentando nas rodadas seguintes.
            RobotWatchdog.run(context)
            assertEquals("recusado de novo continua tentando", 3, attempts)
            assertEquals(firstFailureAt, state.keepAliveFailureAt)
            assertEquals(1, ShadowLog.getLogsForTag("KeepAlive").size)
            assertTrue("marca própria de recusa fica ligada enquanto recusado", state.keepAliveStartRefused)
            assertFalse("recusa com licença válida não liga keepAliveStoppedForLicense", state.keepAliveStoppedForLicense)

            // Android aceita: liga o modo, limpa falha e marca.
            refuse = false
            RobotWatchdog.run(context)
            assertEquals("quando o Android aceita, a rodada liga o modo", 4, attempts)
            assertNull("diagnóstico de falha limpo ao aceitar", state.keepAliveFailure)
            assertFalse("pedido aceito apaga keepAliveStartRefused", state.keepAliveStartRefused)
            assertFalse(state.keepAliveStoppedForLicense)
            KeepAlive.startHandled()

            // Depois de aceito: rodada seguinte não chama KeepAlive.start de novo.
            RobotWatchdog.run(context)
            assertEquals("depois de aceito não chama KeepAlive.start de novo", 4, attempts)
        } finally {
            ShadowLog.clear()
        }
    }

    @Test fun `boot and update refusal retries while paused and stops retrying when keep-alive is disabled or robot is off`() {
        val state = RobotWatchState(context)
        val settings = MessagingSettings(context)
        settings.setListenerConnected(true)

        // 1) Boot e atualização recusados (com ou sem marca de licença anterior) gravam keepAliveStartRefused.
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            for (marcaAntes in listOf(true, false)) {
                state.keepAliveStoppedForLicense = marcaAntes
                state.keepAliveStartRefused = false
                KeepAlive.starter = { _, _ -> throw ForegroundServiceStartNotAllowedException("segundo plano") }

                RobotWatchdogReceiver().onReceive(context, Intent(action))

                assertTrue(
                    "$action recusado pelo Android tem de ligar keepAliveStartRefused (marca antes: $marcaAntes)",
                    state.keepAliveStartRefused,
                )
                assertFalse(
                    "$action recusado com licença válida não pode usar keepAliveStoppedForLicense (marca antes: $marcaAntes)",
                    state.keepAliveStoppedForLicense,
                )
            }
        }

        // Aceite no boot apaga keepAliveStartRefused.
        starts.clear()
        KeepAlive.starter = { _, intent -> starts += intent }
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(1, starts.size)
        assertFalse("aceite no boot apaga keepAliveStartRefused", state.keepAliveStartRefused)
        assertFalse("aceite no boot mantém keepAliveStoppedForLicense apagada", state.keepAliveStoppedForLicense)
        KeepAlive.startHandled()

        // Versão Play (modo desativado): não chama starter e limpa ambas as marcas no boot.
        starts.clear()
        KeepAlive.enabled = { false }
        state.keepAliveStoppedForLicense = true
        state.keepAliveStartRefused = true
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertTrue("versão Play não chama starter", starts.isEmpty())
        assertFalse("versão Play limpa keepAliveStoppedForLicense no boot", state.keepAliveStoppedForLicense)
        assertFalse("versão Play limpa keepAliveStartRefused no boot", state.keepAliveStartRefused)

        // 2) Diferença obrigatória da Adega: robô em pausa continua tentando ligar na rodada e na mudança de hora.
        KeepAlive.enabled = { true }
        var attempts = 0
        var refuse = true
        KeepAlive.starter = { _, _ ->
            attempts++
            if (refuse) throw ForegroundServiceStartNotAllowedException("segundo plano")
        }

        settings.paused = true
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals("boot em pausa tenta ligar o modo", 1, attempts)
        refuse = false
        RobotWatchdog.run(context)
        assertEquals("rodada seguinte com robô em pausa tenta ligar e aceita", 2, attempts)
        assertFalse(state.keepAliveStartRefused)
        KeepAlive.startHandled()

        // Boot recusado ativo e pausado antes da rodada seguinte: ainda tenta ligar.
        settings.paused = false
        refuse = true
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertEquals(3, attempts)
        settings.paused = true
        refuse = false
        RobotWatchdog.run(context)
        assertEquals("pausar o robô após recusa ainda religa o modo na rodada seguinte", 4, attempts)
        assertFalse(state.keepAliveStartRefused)
        KeepAlive.startHandled()

        // Mudança de hora em pausa com recusa pendente: também tenta ligar.
        refuse = true
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(5, attempts)
        refuse = false
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals("mudança de hora em pausa com recusa pendente tenta ligar", 6, attempts)
        assertFalse(state.keepAliveStartRefused)
        KeepAlive.startHandled()

        // 3) Modo desativado depois de uma recusa: não tenta ligar e apaga a marca (rodada e mudança de hora).
        settings.paused = false
        refuse = true
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(7, attempts)
        KeepAlive.enabled = { false }
        refuse = false
        RobotWatchdog.run(context)
        assertEquals("modo desativado não tenta ligar na rodada", 7, attempts)
        assertFalse("rodada com modo desativado apaga keepAliveStartRefused", state.keepAliveStartRefused)

        state.keepAliveStartRefused = true
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals("modo desativado não tenta ligar na mudança de hora", 7, attempts)
        assertFalse("mudança de hora com modo desativado apaga keepAliveStartRefused", state.keepAliveStartRefused)

        // 4) Robô desligado depois de uma recusa: não tenta ligar e apaga a marca (rodada, mudança de hora e boot).
        KeepAlive.enabled = { true }
        refuse = true
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(8, attempts)
        settings.operationalEnabled = false
        refuse = false
        RobotWatchdog.run(context)
        assertEquals("robô desligado não tenta ligar na rodada", 8, attempts)
        assertFalse("rodada com robô desligado apaga keepAliveStartRefused", state.keepAliveStartRefused)

        state.keepAliveStartRefused = true
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals("robô desligado não tenta ligar na mudança de hora", 8, attempts)

        state.keepAliveStartRefused = true
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals("robô desligado não tenta ligar no boot", 8, attempts)
        assertFalse("boot com robô desligado apaga keepAliveStartRefused", state.keepAliveStartRefused)
    }

    @Test fun `boot with refused keep-alive and clock change a minute later retries keep-alive without raising disconnectedStrikes or alerting, then the ten-minute tick alerts`() {
        var nowMs = 1_700_000_000_000L
        RobotWatchdog.clock = { nowMs }
        val state = RobotWatchState(context)
        var refusedAttempts = 0
        KeepAlive.starter = { _, _ ->
            refusedAttempts++
            throw ForegroundServiceStartNotAllowedException("segundo plano")
        }

        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals("boot já tenta religar o ouvinte desconectado", 1, rebinds)
        assertEquals(1, state.disconnectedStrikes)
        assertEquals(1, refusedAttempts)
        assertNull(alert())
        assertTrue(state.keepAliveStartRefused)
        assertFalse(state.keepAliveStoppedForLicense)

        // 1 minuto depois: hora muda enquanto o Android ainda recusa — tenta KeepAlive, mantém a marca e não avisa queda.
        nowMs += 60_000L
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals("mudança de hora tenta religar o modo robô ligado", 2, refusedAttempts)
        assertNull("mudança de hora após recusa não pode avisar desconexão", alert())
        assertEquals("mudança de hora não aumenta disconnectedStrikes", 1, state.disconnectedStrikes)
        assertEquals("mudança de hora não roda recover", 1, rebinds)
        assertTrue("recusa repetida mantém keepAliveStartRefused", state.keepAliveStartRefused)
        assertFalse(state.keepAliveStoppedForLicense)

        // Outro acerto de hora 1 minuto depois: agora o Android aceita — apaga a recusa e segue sem contar rodada.
        nowMs += 60_000L
        starts.clear()
        KeepAlive.starter = { _, intent -> starts += intent }
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals("mudança de hora religa o modo robô ligado", 1, starts.size)
        assertNull("ainda sem aviso de desconexão antes da rodada real", alert())
        assertEquals("mudança de hora não aumenta disconnectedStrikes ao aceitar", 1, state.disconnectedStrikes)
        assertEquals("mudança de hora não roda recover", 1, rebinds)
        assertFalse("início aceito apaga keepAliveStartRefused", state.keepAliveStartRefused)
        KeepAlive.startHandled()

        // 10 minutos depois: a rodada real do vigia conta e avisa desconexão como hoje.
        nowMs += RobotWatchdog.INTERVAL_MS
        RobotWatchdog.run(context)
        assertEquals("rodada real tenta religar o ouvinte antes de avisar", 2, rebinds)
        assertEquals("com a recusa já apagada, não chama KeepAlive.start de novo", 1, starts.size)
        val raised = requireNotNull(alert())
        assertEquals(RobotAlerts.TEXT_DESCONECTADO, raised.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())

        // Controles de mudança de hora: sem licença com recusa pendente (não tenta, não soma strike) e sem nenhuma marca (não conta rodada).
        RobotAlerts(context).clear()
        starts.clear()
        state.disconnectedStrikes = 1
        state.keepAliveStartRefused = true
        robotLicenseProvider = { false }
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertTrue("sem licença não tenta ligar na mudança de hora", starts.isEmpty())
        assertEquals("sem licença não aumenta disconnectedStrikes", 1, state.disconnectedStrikes)
        assertNull(alert())

        robotLicenseProvider = { true }
        state.keepAliveStartRefused = false
        state.keepAliveStoppedForLicense = false
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals("mudança de hora comum não aumenta disconnectedStrikes", 1, state.disconnectedStrikes)
        assertNull(alert())
    }

    @Test fun `clock change clearing an activation alert does not count as a disconnection round or raise DESCONECTADO`() {
        var nowMs = 1_700_000_000_000L
        RobotWatchdog.clock = { nowMs }
        val state = RobotWatchState(context)

        for (kind in listOf(RobotAlertKind.ATIVACAO, RobotAlertKind.TESTE_VENCIDO, RobotAlertKind.PLANO_VENCIDO)) {
            RobotAlerts(context).clear()
            RobotWatchdog.cancel(context)
            KeepAlive.resetPendingForTest()
            starts.clear()
            rebinds = 0
            MessagingSettings(context).setListenerConnected(false)

            assertTrue(RobotAlerts(context).raise(kind))
            state.disconnectedStrikes = 1

            nowMs += 60_000L
            RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))

            // Efeito observável primeiro: tira o aviso de ativação, tenta religar e NÃO levanta DESCONECTADO.
            assertNull("${kind.name}: mudança de hora não pode levantar aviso de desconexão", alert())
            assertEquals("${kind.name}: ainda tenta religar o ouvinte", 1, rebinds)
            assertEquals("${kind.name}: religa o modo robô ligado", 1, starts.size)
            assertEquals("${kind.name}: arma o próximo alarme do vigia", 1, alarms().size)
            // Marca interna depois: aviso limpo e strikes preservados em 1.
            assertNull(state.activeAlertKind)
            assertEquals("${kind.name}: mudança de hora não soma strike de desconexão", 1, state.disconnectedStrikes)
        }

        // Controle: na rodada normal de 10 minutos seguinte, o strike 1 ainda permite levantar DESCONECTADO.
        nowMs += RobotWatchdog.INTERVAL_MS
        RobotWatchdog.run(context)
        val raised = requireNotNull(alert())
        assertEquals(RobotAlerts.TEXT_DESCONECTADO, raised.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals(2, state.disconnectedStrikes)

        // Se o AppStartup.recover reconectar o ouvinte durante a mudança de hora, zera strikes normalmente.
        RobotAlerts(context).clear()
        assertTrue(RobotAlerts(context).raise(RobotAlertKind.PLANO_VENCIDO))
        state.disconnectedStrikes = 1
        AppStartup.listenerRebinder = { MessagingSettings(context).setListenerConnected(true) }
        nowMs += 60_000L
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertNull(alert())
        assertEquals(0, state.disconnectedStrikes)
    }
}
