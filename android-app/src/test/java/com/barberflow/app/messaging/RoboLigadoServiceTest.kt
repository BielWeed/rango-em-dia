package com.barberflow.app.messaging

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.MissingForegroundServiceTypeException
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.ActivationStorageException
import com.barberflow.app.activation.ActivationStore
import com.barberflow.app.licensing.LicenseVerifier
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * O modo "robô ligado" (spec B). O risco: um serviço em primeiro plano que não chama startForeground a tempo MATA O
 * PROCESSO INTEIRO, e com ele o robô. Por isso o teste que importa é o da ordem.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoboLigadoServiceTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val originalEnabled = KeepAlive.enabled
    private val originalStarter = KeepAlive.starter
    private val originalLicense = robotLicenseProvider
    private val originalForeground = RoboLigadoService.foregroundStarter
    private val originalNotificationBuilder = RoboLigadoService.notificationBuilder
    private val originalBackground = RoboLigadoService.background
    private val originalStopper = RoboLigadoService.stopper
    private val originalClock = KeepAlive.clock

    @Before fun configured() {
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        KeepAlive.resetPendingForTest()
        MessagingSettings(context).apply { operationalEnabled = true; paused = false }
        KeepAlive.enabled = { true }
        robotLicenseProvider = { true }
        RoboLigadoService.background = { it.run() }
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After fun restore() {
        KeepAlive.enabled = originalEnabled
        KeepAlive.starter = originalStarter
        robotLicenseProvider = originalLicense
        RoboLigadoService.foregroundStarter = originalForeground
        RoboLigadoService.notificationBuilder = originalNotificationBuilder
        RoboLigadoService.background = originalBackground
        RoboLigadoService.stopper = originalStopper
        KeepAlive.clock = originalClock
        ActivationRuntime.resetForTest()
        AppDatabase.resetForTest()
    }

    private fun service(): Service = Robolectric.buildService(RoboLigadoService::class.java).create().get()

    // ---------- o serviço ----------

    @Test fun `startForeground is called with the specialUse type and the service is sticky`() {
        val service = service()
        val result = service.onStartCommand(Intent(), 0, 1)
        assertEquals(Service.START_STICKY, result)
        assertEquals(RoboLigadoService.NOTIFICATION_ID, shadowOf(service).lastForegroundNotificationId)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, service.foregroundServiceType)
        assertFalse("segue de pé: está configurado e com licença", shadowOf(service).isStoppedBySelf)
    }

    @Test fun `notification is silent, minimal importance, fixed text, and its id is not the alert id`() {
        val service = service()
        service.onStartCommand(Intent(), 0, 1)
        val notification: Notification = requireNotNull(shadowOf(service).lastForegroundNotification)
        assertEquals("robo_ligado", notification.channelId)
        assertEquals("Mantém o robô do WhatsApp pronto para responder.", RoboLigadoService.TEXT)
        assertEquals(RoboLigadoService.TEXT, notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        val channel = requireNotNull(manager.getNotificationChannel("robo_ligado"))
        assertEquals(NotificationManager.IMPORTANCE_MIN, channel.importance)
        assertNotEquals("o aviso do dono é outra notificação", RobotAlerts.NOTIFICATION_ID, RoboLigadoService.NOTIFICATION_ID)
    }

    @Test fun `startForeground is the FIRST thing, before any check of settings or license`() {
        val order = mutableListOf<String>()
        RoboLigadoService.foregroundStarter = { svc, id, notification, type ->
            order += "startForeground"
            androidx.core.app.ServiceCompat.startForeground(svc, id, notification, type)
        }
        robotLicenseProvider = { order += "licença"; true }
        service().onStartCommand(Intent(), 0, 1)
        assertEquals("startForeground", order.first())
        assertEquals(1, order.count { it == "startForeground" })
    }

    @Test fun `even when it is going to quit, startForeground is still called first`() {
        // O pior caso do prazo de 5 s: o app foi desconfigurado entre pedir o serviço e o serviço subir.
        MessagingSettings(context).clearLocalData()
        val order = mutableListOf<String>()
        RoboLigadoService.foregroundStarter = { svc, id, notification, type ->
            order += "startForeground"
            androidx.core.app.ServiceCompat.startForeground(svc, id, notification, type)
        }
        val service = service()
        service.onStartCommand(Intent(), 0, 1)
        assertEquals(listOf("startForeground"), order)
        assertTrue("depois de cumprir o prazo, para sozinho", shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
    }

    @Test fun `works without the POST_NOTIFICATIONS permission`() {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val service = service()
        val result = service.onStartCommand(Intent(), 0, 1)
        assertEquals(Service.START_STICKY, result)
        assertNotNull(shadowOf(service).lastForegroundNotification)
        assertFalse(shadowOf(service).isStoppedBySelf)
    }

    @Test fun `a background start exception is swallowed, recorded for the next app open, and the service gives up`() {
        val failures = listOf(
            ForegroundServiceStartNotAllowedException("app em segundo plano"),
            SecurityException("sem permissão do tipo"),
            IllegalStateException("não pode agora"),
        )
        for (failure in failures) {
            RoboLigadoService.foregroundStarter = { _, _, _, _ -> throw failure }
            val service = service()
            val result = service.onStartCommand(Intent(), 0, 1)
            assertEquals("${failure.javaClass.simpleName}: não tenta de novo sozinho", Service.START_NOT_STICKY, result)
            assertTrue(shadowOf(service).isStoppedBySelf)
            assertNotNull(RobotWatchState(context).keepAliveFailure)
            RobotWatchState(context).clearKeepAliveFailure()
        }
    }

    @Test fun `stops itself right after startForeground when the license is gone`() {
        robotLicenseProvider = { false }
        var entered = 0
        RoboLigadoService.foregroundStarter = { svc, id, notification, type ->
            entered++
            androidx.core.app.ServiceCompat.startForeground(svc, id, notification, type)
        }
        val service = service()
        service.onStartCommand(Intent(), 0, 1)
        assertEquals("entrou em primeiro plano antes de sair", 1, entered)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
    }

    // ---------- parar sem derrubar um início mais novo (Opus 3 / Gemini 5) ----------

    @Test fun `the self-stop after the license check uses the startId of the start that asked for the check`() {
        robotLicenseProvider = { false }
        val seen = mutableListOf<Int>()
        RoboLigadoService.stopper = { _, startId -> seen += startId; true }
        val service = service()
        service.onStartCommand(Intent(), 0, 7)
        assertEquals("stopSelfResult(startId), nunca stopSelf() cego", listOf(7), seen)
        assertTrue("parou mesmo: tira o primeiro plano", shadowOf(service).isForegroundStopped)
    }

    @Test fun `when a newer start already arrived the old check neither stops the service nor drops its foreground`() {
        robotLicenseProvider = { false }
        RoboLigadoService.stopper = { _, _ -> false } // o Android diz: há um início mais novo na fila
        val service = service()
        service.onStartCommand(Intent(), 0, 1)
        assertFalse("o início novo não pode ser derrubado", shadowOf(service).isStoppedBySelf)
        assertFalse("nem perder o primeiro plano que ele acabou de pedir", shadowOf(service).isForegroundStopped)
    }

    @Test fun `a refused startForeground also gives up through the startId`() {
        RoboLigadoService.foregroundStarter = { _, _, _, _ -> throw IllegalStateException("não pode agora") }
        val seen = mutableListOf<Int>()
        RoboLigadoService.stopper = { _, startId -> seen += startId; true }
        val result = service().onStartCommand(Intent(), 0, 3)
        assertEquals(Service.START_NOT_STICKY, result)
        assertEquals(listOf(3), seen)
    }

    @Test fun `with the default stopper the service really stops itself when the license is gone`() {
        robotLicenseProvider = { false }
        val service = service()
        service.onStartCommand(Intent(), 0, 5)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    // ---------- parar enquanto um início está pendente (Gemini 5-A) ----------

    @Test fun `stop does not call stopService while a start is still waiting for startForeground, and the service stops itself later`() {
        recordStarts()
        KeepAlive.start(context)
        assertTrue(KeepAlive.isStartPending())

        robotLicenseProvider = { false } // a licença acabou entre pedir e o serviço subir
        KeepAlive.stop(context)
        assertNull("stopService antes do startForeground derruba o processo no Android 10 e 11", shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)

        val service = service()
        service.onStartCommand(Intent(), 0, 1)
        assertFalse("o serviço entrou em primeiro plano: não há mais início pendente", KeepAlive.isStartPending())
        assertTrue("e ele mesmo se desliga porque a licença acabou", shadowOf(service).isStoppedBySelf)
    }

    @Test fun `stop works again once the service entered foreground`() {
        recordStarts()
        KeepAlive.start(context)
        service().onStartCommand(Intent(), 0, 1)
        KeepAlive.stop(context)
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
    }

    @Test fun `a start that was refused leaves nothing pending, and a pending mark does not live forever`() {
        KeepAlive.starter = { _, _ -> throw IllegalStateException("recusado") }
        KeepAlive.start(context)
        assertFalse(KeepAlive.isStartPending())
        KeepAlive.stop(context)
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
        shadowOf(RuntimeEnvironment.getApplication()).clearStartedServices()

        var now = 1_000_000L
        KeepAlive.clock = { now }
        recordStarts()
        KeepAlive.start(context)
        assertTrue(KeepAlive.isStartPending())
        now += 60_000L // o serviço nunca subiu (processo morto no meio): a marca vence
        assertFalse(KeepAlive.isStartPending())
        KeepAlive.stop(context)
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
    }

    // ---------- licença ilegível não é licença acabada (Gemini 4) ----------

    private class UnreadableStore : ActivationStore {
        override fun read(): String? = throw ActivationStorageException()
        override fun write(value: String) = throw ActivationStorageException()
        override fun clear() = throw ActivationStorageException()
    }

    private class EmptyStore : ActivationStore {
        override fun read(): String? = null
        override fun write(value: String) = Unit
        override fun clear() = Unit
    }

    @Test fun `a storage read failure counts as unreadable, so the watchdog is not shut down`() {
        ActivationRuntime.setForTest(ActivationController(UnreadableStore(), LicenseVerifier(emptyMap())) { UUID.randomUUID() })
        assertTrue("falha de leitura transitória não pode desligar o vigia", readLicenseFromActivation(context))
    }

    @Test fun `a device without an identifier counts as unreadable too`() {
        ActivationRuntime.setForTest(ActivationController(EmptyStore(), LicenseVerifier(emptyMap())) { null })
        assertTrue(readLicenseFromActivation(context))
    }

    @Test fun `a license that was read and is not there or not valid still shuts things down`() {
        ActivationRuntime.setForTest(ActivationController(EmptyStore(), LicenseVerifier(emptyMap())) { UUID.randomUUID() })
        assertFalse("nunca ativado: sem licença", readLicenseFromActivation(context))
    }

    @Test fun `the watchdog survives a storage read failure instead of cancelling itself`() {
        ActivationRuntime.setForTest(ActivationController(UnreadableStore(), LicenseVerifier(emptyMap())) { UUID.randomUUID() })
        robotLicenseProvider = ::readLicenseFromActivation
        val alarmsBefore = shadowOf(context.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.size
        RobotWatchdog.run(context)
        assertEquals("rearmou: o vigia continua vivo", alarmsBefore + 1, shadowOf(context.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.size)
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
    }

    @Test fun `keeps running while the robot is paused`() {
        MessagingSettings(context).paused = true
        val service = service()
        service.onStartCommand(Intent(), 0, 1)
        assertFalse("o modo roda mesmo pausado", shadowOf(service).isStoppedBySelf)
    }

    // ---------- KeepAlive: o único ponto de chamada ----------

    private fun recordStarts(): MutableList<Intent> {
        val starts = mutableListOf<Intent>()
        KeepAlive.starter = { _, intent -> starts += intent }
        return starts
    }

    @Test fun `start does nothing when the flag is off - the Play version`() {
        KeepAlive.enabled = { false }
        val starts = recordStarts()
        KeepAlive.start(context)
        assertTrue(starts.isEmpty())
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedService)
    }

    @Test fun `start does nothing when the robot was never configured`() {
        MessagingSettings(context).clearLocalData()
        val starts = recordStarts()
        KeepAlive.start(context)
        assertTrue(starts.isEmpty())
    }

    @Test fun `start requests RoboLigadoService when configured`() {
        val starts = recordStarts()
        KeepAlive.start(context)
        assertEquals(1, starts.size)
        assertEquals(RoboLigadoService::class.java.name, starts.single().component!!.className)
    }

    @Test fun `the real starter starts the service as a foreground service`() {
        KeepAlive.start(context)
        val started = shadowOf(RuntimeEnvironment.getApplication()).nextStartedService
        assertEquals(RoboLigadoService::class.java.name, started.component!!.className)
    }

    @Test fun `start swallows a background start exception and records a diagnostic for the next app open`() {
        for (failure in listOf<RuntimeException>(
            ForegroundServiceStartNotAllowedException("background"),
            IllegalStateException("not allowed"),
            SecurityException("denied"),
        )) {
            KeepAlive.starter = { _, _ -> throw failure }
            KeepAlive.start(context) // não pode lançar
            val state = RobotWatchState(context)
            assertNotNull(state.keepAliveFailure)
            assertTrue(state.keepAliveFailure!!.contains(failure.javaClass.simpleName))
            assertTrue(state.keepAliveFailureAt > 0L)
        }
        // A próxima abertura tenta de novo e, dando certo, apaga o diagnóstico.
        KeepAlive.starter = { _, _ -> }
        KeepAlive.start(context)
        assertNull(RobotWatchState(context).keepAliveFailure)
    }

    @Test fun `stop stops the service and respects the flag`() {
        KeepAlive.stop(context)
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
        shadowOf(RuntimeEnvironment.getApplication()).clearStartedServices()

        KeepAlive.enabled = { false }
        KeepAlive.stop(context)
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
    }

    @Test fun `reconcile starts when configured and licensed and stops when the license ends`() {
        val starts = recordStarts()
        KeepAlive.reconcile(context)
        assertEquals(1, starts.size)
        KeepAlive.startHandled() // o serviço subiu e entrou em primeiro plano (com início pendente, parar fica por conta dele)

        robotLicenseProvider = { false }
        KeepAlive.reconcile(context)
        assertEquals("sem licença não inicia de novo", 1, starts.size)
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
    }

    @Test fun `robotShouldRun needs consent and an active license`() {
        assertTrue(robotShouldRun(context))
        robotLicenseProvider = { false }
        assertFalse(robotShouldRun(context))
        robotLicenseProvider = { true }
        MessagingSettings(context).clearLocalData()
        assertFalse(robotShouldRun(context))
    }

    @Test fun `self-stop records keepAliveStoppedForLicense only when configured and stopped for license`() {
        robotLicenseProvider = { false }
        val service = service()
        service.onStartCommand(Intent(), 0, 1)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(
            "parou por falta de licença com robô configurado: lembra para religar depois",
            RobotWatchState(context).keepAliveStoppedForLicense,
        )

        RobotWatchState(context).keepAliveStoppedForLicense = false
        MessagingSettings(context).clearLocalData()
        val unconfigured = service()
        unconfigured.onStartCommand(Intent(), 0, 2)
        assertTrue(shadowOf(unconfigured).isStoppedBySelf)
        assertFalse("robô desligado não marca parada por licença", RobotWatchState(context).keepAliveStoppedForLicense)
    }

    @Test fun `start returns true only when accepted and false when disabled, turned off or refused`() {
        KeepAlive.enabled = { false }
        assertFalse("desativado devolve false", KeepAlive.start(context))

        KeepAlive.enabled = { true }
        MessagingSettings(context).operationalEnabled = false
        assertFalse("robô desligado devolve false", KeepAlive.start(context))

        MessagingSettings(context).operationalEnabled = true
        KeepAlive.starter = { _, _ -> throw ForegroundServiceStartNotAllowedException("background") }
        assertFalse("recusado pelo Android devolve false", KeepAlive.start(context))

        KeepAlive.starter = { _, _ -> }
        assertTrue("aceito devolve true", KeepAlive.start(context))
    }

    @Test fun `recordKeepAliveFailure skips rewriting when the same reason repeats and rewrites on a new reason`() {
        var clockMs = 1_000L
        val state = RobotWatchState(context, now = { clockMs })
        val prefs = context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE)
        val sameReason = "ForegroundServiceStartNotAllowedException: background"

        state.recordKeepAliveFailure(sameReason)
        assertEquals(sameReason, state.keepAliveFailure)
        assertEquals(1_000L, state.keepAliveFailureAt)
        val genAfterFirst = sharedPrefsMemoryGeneration(prefs)

        clockMs = 601_000L
        state.recordKeepAliveFailure(sameReason)
        assertEquals("mesmo motivo mantém o carimbo anterior", 1_000L, state.keepAliveFailureAt)
        assertEquals("mesmo motivo não regrava o registro", genAfterFirst, sharedPrefsMemoryGeneration(prefs))

        clockMs = 1_201_000L
        state.recordKeepAliveFailure("SecurityException: denied")
        assertEquals("SecurityException: denied", state.keepAliveFailure)
        assertEquals("motivo diferente atualiza o carimbo", 1_201_000L, state.keepAliveFailureAt)
        assertTrue("motivo diferente grava o registro", sharedPrefsMemoryGeneration(prefs) > genAfterFirst)

        state.clearKeepAliveFailure()
        val genAfterClear = sharedPrefsMemoryGeneration(prefs)
        state.clearKeepAliveFailure()
        assertEquals("limpeza já vazia não toca no disco", genAfterClear, sharedPrefsMemoryGeneration(prefs))

        clockMs = 1_801_000L
        assertTrue(state.recordKeepAliveFailure(sameReason))
        assertEquals("depois de limpar, o mesmo motivo volta a gravar", 1_801_000L, state.keepAliveFailureAt)
        assertFalse("mesmo motivo devolve false sem regravar", state.recordKeepAliveFailure(sameReason))
    }

    @Test fun `repeated start refusal logs once and reconcile records keepAliveStartRefused until accepted`() {
        ShadowLog.clear()
        try {
            val state = RobotWatchState(context)
            val prefs = context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE)
            KeepAlive.starter = { _, _ -> throw ForegroundServiceStartNotAllowedException("segundo plano") }

            assertFalse(KeepAlive.start(context))
            val genAfterFirst = sharedPrefsMemoryGeneration(prefs)
            assertEquals(1, ShadowLog.getLogsForTag("KeepAlive").size)

            assertFalse(KeepAlive.start(context))
            assertEquals("mesma recusa não toca no disco", genAfterFirst, sharedPrefsMemoryGeneration(prefs))
            assertEquals("mesma recusa não repete Log.w", 1, ShadowLog.getLogsForTag("KeepAlive").size)

            KeepAlive.starter = { _, _ -> throw SecurityException("negado") }
            assertFalse(KeepAlive.start(context))
            assertTrue(state.keepAliveFailure!!.contains("SecurityException"))
            assertEquals(2, ShadowLog.getLogsForTag("KeepAlive").size)

            // Reconcile com licença válida e início recusado limpa keepAliveStoppedForLicense e liga keepAliveStartRefused.
            state.keepAliveStoppedForLicense = true
            KeepAlive.reconcile(context)
            assertFalse("reconcile com licença válida limpa keepAliveStoppedForLicense", state.keepAliveStoppedForLicense)
            assertTrue("reconcile com início recusado liga keepAliveStartRefused", state.keepAliveStartRefused)

            KeepAlive.starter = { _, _ -> }
            assertTrue(KeepAlive.start(context))
            assertNull(state.keepAliveFailure)
            assertEquals(0L, state.keepAliveFailureAt)
            assertFalse("início aceito apaga keepAliveStartRefused", state.keepAliveStartRefused)
            val genAfterClear = sharedPrefsMemoryGeneration(prefs)
            assertTrue(KeepAlive.start(context))
            assertEquals("limpeza já vazia não toca no disco", genAfterClear, sharedPrefsMemoryGeneration(prefs))
            KeepAlive.resetPendingForTest()

            state.keepAliveStoppedForLicense = true
            KeepAlive.reconcile(context)
            assertFalse("reconcile com início aceito apaga keepAliveStoppedForLicense", state.keepAliveStoppedForLicense)
        } finally {
            ShadowLog.clear()
        }
    }

    @Test fun `start refused when the listener comes back in background is retried by the next watchdog round`() {
        MessagingSettings(context).setListenerConnected(true)
        var attempts = 0
        var refuse = true
        KeepAlive.starter = { _, _ ->
            attempts++
            if (refuse) throw ForegroundServiceStartNotAllowedException("segundo plano")
        }

        // Mesmo caminho do ouvinte que volta e da dona que liga o robô: chamam start() e ignoram o retorno.
        assertFalse(KeepAlive.start(context))
        refuse = false
        RobotWatchdog.run(context)

        assertEquals("a rodada seguinte tenta de novo", 2, attempts)
        assertFalse(RobotWatchState(context).keepAliveStartRefused)
        KeepAlive.startHandled()
        RobotWatchdog.run(context)
        assertEquals("depois de aceito não repete", 2, attempts)
    }

    @Test fun `accepted start clears keepAliveStartRefused and keeps keepAliveStoppedForLicense set by the service on expired license`() {
        val state = RobotWatchState(context)
        try {
            MessagingSettings(context).setListenerConnected(true)

            // 1) Início aceito diretamente por KeepAlive.start (ex.: abrir o app ou ligar o robô) apaga a recusa.
            state.keepAliveStartRefused = true
            KeepAlive.starter = { _, _ -> }
            assertTrue(KeepAlive.start(context))
            assertFalse("início aceito por qualquer caminho apaga keepAliveStartRefused", state.keepAliveStartRefused)
            KeepAlive.startHandled()

            // Modo desativado ou robô desligado em KeepAlive.start também apagam a recusa.
            state.keepAliveStartRefused = true
            KeepAlive.enabled = { false }
            assertFalse(KeepAlive.start(context))
            assertFalse("modo desativado apaga keepAliveStartRefused", state.keepAliveStartRefused)

            KeepAlive.enabled = { true }
            state.keepAliveStartRefused = true
            MessagingSettings(context).operationalEnabled = false
            assertFalse(KeepAlive.start(context))
            assertFalse("robô desligado apaga keepAliveStartRefused", state.keepAliveStartRefused)
            MessagingSettings(context).apply { operationalEnabled = true; paused = false }

            // 2) Corrida em KeepAlive.start: o serviço nasce, vê licença vencida e liga a marca de licença.
            state.keepAliveStartRefused = true
            state.keepAliveStoppedForLicense = false
            robotLicenseProvider = { false }
            var startedService: Service? = null
            KeepAlive.starter = { _, intent ->
                startedService = service().also { it.onStartCommand(intent, 0, 1) }
            }
            assertTrue("o Android aceitou o início do serviço", KeepAlive.start(context))
            assertTrue("o serviço se desligou ao ver a licença vencida", shadowOf(requireNotNull(startedService)).isStoppedBySelf)
            assertFalse("início aceito apaga keepAliveStartRefused", state.keepAliveStartRefused)
            assertTrue(
                "aceite de KeepAlive.start não pode apagar keepAliveStoppedForLicense ligada por RoboLigadoService",
                state.keepAliveStoppedForLicense,
            )

            // 3) Mesma corrida durante KeepAlive.reconcile: a marca não pode ser apagada, senão o vigia nunca religa.
            state.keepAliveStoppedForLicense = true
            state.keepAliveStartRefused = true
            var licenseReads = 0
            robotLicenseProvider = { ++licenseReads == 1 }
            KeepAlive.starter = { _, intent ->
                startedService = service().also { it.onStartCommand(intent, 0, 1) }
            }
            KeepAlive.reconcile(context)
            assertTrue("o serviço se desligou na corrida do reconcile", shadowOf(requireNotNull(startedService)).isStoppedBySelf)
            val keptAfterReconcile = state.keepAliveStoppedForLicense
            val clearedRefusedAfterReconcile = !state.keepAliveStartRefused

            robotLicenseProvider = { true }
            var retriedAfterReconcile = 0
            KeepAlive.starter = { _, _ -> retriedAfterReconcile++ }
            RobotWatchdog.run(context)
            assertEquals("com a marca preservada na corrida do reconcile, a rodada seguinte religa", 1, retriedAfterReconcile)
            assertTrue("início aceito em reconcile apaga keepAliveStartRefused", clearedRefusedAfterReconcile)
            assertTrue("reconcile não pode apagar keepAliveStoppedForLicense ligada pelo serviço na corrida", keptAfterReconcile)
            KeepAlive.startHandled()

            // 4) Mesma corrida durante RobotWatchdog.onBootOrUpdate.
            state.keepAliveStoppedForLicense = true
            state.keepAliveStartRefused = true
            licenseReads = 0
            robotLicenseProvider = { ++licenseReads == 1 }
            KeepAlive.starter = { _, intent ->
                startedService = service().also { it.onStartCommand(intent, 0, 1) }
            }
            RobotWatchdog.onBootOrUpdate(context)
            assertTrue("o serviço se desligou na corrida do boot", shadowOf(requireNotNull(startedService)).isStoppedBySelf)
            val keptAfterBoot = state.keepAliveStoppedForLicense
            val clearedRefusedAfterBoot = !state.keepAliveStartRefused

            robotLicenseProvider = { true }
            var retriedAfterBoot = 0
            KeepAlive.starter = { _, _ -> retriedAfterBoot++ }
            RobotWatchdog.run(context)
            assertEquals("com a marca preservada na corrida do boot, a rodada seguinte religa", 1, retriedAfterBoot)
            assertTrue("início aceito no boot apaga keepAliveStartRefused", clearedRefusedAfterBoot)
            assertTrue("onBootOrUpdate não pode apagar keepAliveStoppedForLicense ligada pelo serviço na corrida", keptAfterBoot)
            KeepAlive.startHandled()
        } finally {
            MessagingSettings(context).setListenerConnected(false)
            RobotWatchdog.cancel(context)
        }
    }

    @Test fun `refused startForeground inside the service marks retry for watchdog even when paused and survives concurrent KeepAlive start`() {
        val state = RobotWatchState(context)
        val settings = MessagingSettings(context)
        settings.setListenerConnected(true)
        try {
            // 1) startForegroundService aceito, mas startForeground recusado depois no serviço: vigia tenta de novo.
            var watchAttempts = 0
            KeepAlive.starter = { _, _ -> }
            assertTrue(KeepAlive.start(context))
            assertFalse(state.keepAliveStartRefused)

            RoboLigadoService.foregroundStarter = { _, _, _, _ ->
                throw ForegroundServiceStartNotAllowedException("segundo plano")
            }
            assertEquals(Service.START_NOT_STICKY, service().onStartCommand(Intent(), 0, 1))
            assertTrue("recusa dentro do serviço marca keepAliveStartRefused", state.keepAliveStartRefused)

            KeepAlive.starter = { _, _ -> watchAttempts++ }
            RobotWatchdog.run(context)
            assertEquals("rodada seguinte do vigia tenta religar após recusa em startForeground", 1, watchAttempts)
            assertFalse("sucesso na tentativa limpa keepAliveStartRefused", state.keepAliveStartRefused)
            assertNull("sucesso na tentativa limpa diagnóstico", state.keepAliveFailure)
            KeepAlive.startHandled()

            // 2) Corrida síncrona: startForeground falha já dentro de KeepAlive.starter; KeepAlive.start não pode apagar a marca nem o diagnóstico.
            KeepAlive.starter = { _, intent -> service().onStartCommand(intent, 0, 2) }
            assertTrue(KeepAlive.start(context))
            assertTrue("retorno de KeepAlive.start não pode apagar keepAliveStartRefused recém-gravada", state.keepAliveStartRefused)
            assertTrue(
                "retorno de KeepAlive.start não pode apagar keepAliveFailure recém-gravada",
                state.keepAliveFailure.orEmpty().contains("ForegroundServiceStartNotAllowedException"),
            )
            KeepAlive.starter = { _, _ -> watchAttempts++ }
            RobotWatchdog.run(context)
            assertEquals("vigia tenta de novo após a corrida síncrona", 2, watchAttempts)
            KeepAlive.startHandled()

            // 3) Regra da Adega: com o robô pausado pela dona, recusa em startForeground AINDA marca para tentar de novo.
            settings.paused = true
            state.keepAliveStartRefused = false
            assertEquals(Service.START_NOT_STICKY, service().onStartCommand(Intent(), 0, 3))
            assertTrue("na Adega o modo segue ligado na pausa da dona", state.keepAliveStartRefused)
            RobotWatchdog.run(context)
            assertEquals("vigia tenta religar mesmo com o robô em pausa", 3, watchAttempts)
            assertFalse(state.keepAliveStartRefused)
            KeepAlive.startHandled()
        } finally {
            settings.setListenerConnected(false)
            RobotWatchdog.cancel(context)
        }
    }

    @Test fun `notification build failure and IllegalArgumentException on fallback record diagnostic without retrying`() {
        val state = RobotWatchState(context)
        val settings = MessagingSettings(context)
        settings.setListenerConnected(true)
        try {
            var watchAttempts = 0

            // 1) Falha ao montar a notificação (inclusive em corrida com KeepAlive.start): grava motivo e NÃO tenta de novo.
            RoboLigadoService.notificationBuilder = { throw RuntimeException("canal indisponível") }
            KeepAlive.starter = { _, intent -> service().onStartCommand(intent, 0, 1) }
            assertTrue(KeepAlive.start(context))
            KeepAlive.starter = { _, _ -> watchAttempts++ }
            RobotWatchdog.run(context)
            assertEquals("falha ao montar notificação nunca pode entrar em laço de tentativa", 0, watchAttempts)
            assertFalse(state.keepAliveStartRefused)
            assertTrue(
                "diagnóstico da falha ao montar notificação precisa sobreviver ao retorno de KeepAlive.start",
                state.keepAliveFailure.orEmpty().contains("RuntimeException"),
            )

            // 2) IllegalArgumentException na 2ª tentativa (MANIFEST): grava motivo e NÃO tenta de novo.
            RoboLigadoService.notificationBuilder = originalNotificationBuilder
            state.clearKeepAliveFailure()
            // Permissão negada e tipo ausente também não mudam sozinhos: repetir derrubaria o app a cada rodada do vigia.
            val permanent = listOf(
                IllegalArgumentException("tipo inválido"),
                SecurityException("permissão negada"),
                MissingForegroundServiceTypeException("tipo ausente"),
            )
            for (error in permanent) {
                val name = error.javaClass.simpleName
                state.clearKeepAliveFailure()
                RoboLigadoService.foregroundStarter = { _, _, _, _ -> throw error }
                assertEquals(Service.START_NOT_STICKY, service().onStartCommand(Intent(), 0, 2))
                RobotWatchdog.run(context)
                assertEquals("$name no fallback nunca pode tentar de novo", 0, watchAttempts)
                assertFalse("$name não pode deixar a marca de tentar de novo", state.keepAliveStartRefused)
                assertTrue(state.keepAliveFailure.orEmpty().contains(name))
            }

            // 3) Controle: IllegalArgumentException só no SPECIAL_USE (Android 10-13) + recusa de segundo plano no MANIFEST PODE tentar de novo.
            RoboLigadoService.foregroundStarter = { _, _, _, type ->
                if (type == ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) {
                    throw IllegalArgumentException("specialUse desconhecido")
                } else {
                    throw ForegroundServiceStartNotAllowedException("segundo plano")
                }
            }
            assertEquals(Service.START_NOT_STICKY, service().onStartCommand(Intent(), 0, 3))
            assertTrue("recusa passageira no MANIFEST permite tentar de novo", state.keepAliveStartRefused)
            RobotWatchdog.run(context)
            assertEquals("vigia tenta de novo quando o erro no MANIFEST não é IllegalArgumentException", 1, watchAttempts)
            KeepAlive.startHandled()
        } finally {
            settings.setListenerConnected(false)
            RobotWatchdog.cancel(context)
        }
    }

    @Test fun `obsolete startId refusal does not set or overwrite keepAliveStartRefused of a newer start`() {
        val state = RobotWatchState(context)
        val settings = MessagingSettings(context)
        settings.setListenerConnected(true)
        try {
            var watchAttempts = 0
            KeepAlive.starter = { _, _ -> watchAttempts++ }
            RoboLigadoService.stopper = { _, _ -> false } // há um início mais novo na fila (!wasLatest)
            RoboLigadoService.foregroundStarter = { _, _, _, _ ->
                throw ForegroundServiceStartNotAllowedException("segundo plano")
            }

            // Início antigo recusado quando já existe um mais novo não liga keepAliveStartRefused.
            state.keepAliveStartRefused = false
            assertEquals(Service.START_NOT_STICKY, service().onStartCommand(Intent(), 0, 1))
            RobotWatchdog.run(context)
            assertEquals("início obsoleto não deve disparar nova tentativa no vigia", 0, watchAttempts)
            assertFalse(state.keepAliveStartRefused)

            // Início antigo com erro não-retentável não apaga keepAliveStartRefused já ligada por um início mais novo.
            state.keepAliveStartRefused = true
            RoboLigadoService.foregroundStarter = { _, _, _, _ -> throw IllegalArgumentException("tipo inválido") }
            assertEquals(Service.START_NOT_STICKY, service().onStartCommand(Intent(), 0, 2))
            assertTrue("início obsoleto não pode sobrescrever a marca de um início mais novo", state.keepAliveStartRefused)
            RobotWatchdog.run(context)
            assertEquals("vigia ainda tenta religar pela marca do início mais novo", 1, watchAttempts)
            KeepAlive.startHandled()
        } finally {
            settings.setListenerConnected(false)
            RobotWatchdog.cancel(context)
        }
    }
}
