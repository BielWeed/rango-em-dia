package com.barberflow.app.messaging

import android.Manifest
import android.app.AlarmManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.AppStartup
import com.barberflow.app.MainActivity
import com.barberflow.app.activation.ActivationClockStore
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.ActivationStorageException
import com.barberflow.app.activation.ActivationStore
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.data.AppDatabase
import com.barberflow.licensing.DeviceCode
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * O plano pago visto de fora do controller: a porta do robô, o vigia, o lembrete de 5 dias, o aviso `PLANO_VENCIDO`
 * e o `RobotStatus` que a tela lê. Controller real, código do gerador real (`issuePaid`), relógio e disco falsos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PaidRobotTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val notifications: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val alarmManager: AlarmManager get() = context.getSystemService(AlarmManager::class.java)
    private val originalRebinder = AppStartup.listenerRebinder
    private val originalLicense = robotLicenseProvider
    private val originalEnabled = KeepAlive.enabled
    private val originalStarter = KeepAlive.starter
    private val originalBackground = RobotWatchdog.background

    private lateinit var keys: TestKeys
    private lateinit var device: UUID
    private val clockStore = MemoryClockStore()
    private val store = MemoryActivationStore()
    private val t0 = Instant.parse("2026-03-18T15:00:00Z") // quarta, 18/03/2026 12:00 SP
    private var now = t0
    private lateinit var controller: ActivationController

    private val PLANO_PELA_DATA = "Pela data do celular, seu plano acabou e o robô parou. Confira a data. Se ela estiver certa, fale com a gente."

    private fun alert(): Notification? = shadowOf(notifications).getNotification(RobotAlerts.NOTIFICATION_ID)
    private fun paidReminder(): Notification? = shadowOf(notifications).getNotification(PaidReminder.NOTIFICATION_ID)
    private fun trialReminder(): Notification? = shadowOf(notifications).getNotification(TrialReminder.NOTIFICATION_ID)
    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()

    @Before fun setUp() {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        device = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        keys = TestKeys(temporary.newFolder("vault"))
        now = t0
        controller = ActivationController(store, keys.verifier, { device }, clockStore) { now }
        runBlocking { controller.initialize() }
        ActivationRuntime.setForTest(controller)

        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(TrialReminder.PREFS_FILE, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(PaidReminder.PREFS_FILE, Context.MODE_PRIVATE).edit().clear().commit()
        KeepAlive.resetPendingForTest()
        MessagingSettings(context).apply { setListenerConnected(true); operationalEnabled = true; paused = false }
        robotLicenseProvider = ::readLicenseFromActivation
        RobotWatchdog.background = { it.run() }
        KeepAlive.enabled = { true }
        KeepAlive.starter = { _, _ -> }
        AppStartup.listenerRebinder = { }
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifications.cancelAll()
    }

    @After fun restore() {
        ActivationRuntime.resetForTest()
        AppStartup.listenerRebinder = originalRebinder
        robotLicenseProvider = originalLicense
        KeepAlive.enabled = originalEnabled
        KeepAlive.starter = originalStarter
        RobotWatchdog.background = originalBackground
        MessagingSettings(context).setListenerConnected(false)
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
        AppDatabase.resetForTest()
    }

    private fun activatePaid(months: Int = 1): Instant {
        val issued = keys.issuer(issuedAt = now).issuePaid(device, months, null)
        assertEquals(ActivationResult.ACTIVATED, runBlocking { controller.activate(issued.token) })
        return issued.expiresAt
    }

    private fun alarms() = shadowOf(alarmManager).scheduledAlarms

    // ---- enum ----

    @Test fun `PLANO_VENCIDO was added at the end of RobotAlertKind`() {
        assertEquals(
            listOf("FALHAS", "DESCONECTADO", "PERMISSAO", "PAUSA_HORA", "ATIVACAO", "TESTE_VENCIDO", "PLANO_VENCIDO"),
            RobotAlertKind.values().map { it.name },
        )
        assertEquals(
            "Seu plano acabou; o atendimento automático parou. Toque aqui para continuar.",
            RobotAlerts.TEXT_PLANO_VENCIDO,
        )
    }

    // ---- a porta do robô ----

    @Test fun `the robot door follows the paid plan with the process alive`() {
        val expires = activatePaid(1)
        now = expires.minusSeconds(1)
        assertTrue(controller.view().automationAllowed)
        assertTrue(readLicenseFromActivation(context))

        now = expires
        assertFalse(controller.view().automationAllowed)
        assertFalse("o vigia e o serviço do robô enxergam o vencimento sem reiniciar", readLicenseFromActivation(context))
    }

    // ---- o vigia ----

    @Test fun `watchdog round with five days left posts the paid reminder once, with its own id`() {
        activatePaid(1) // vence sábado, 18/04/2026 às 23:59:59 SP
        now = Instant.parse("2026-04-14T15:00:00Z") // 12:00 de terça 14/04 SP (~4d 12h antes)
        RobotWatchdog.run(context)
        assertEquals(
            "Seu plano termina sábado, 18/04",
            requireNotNull(paidReminder()).extras.getCharSequence(Notification.EXTRA_TITLE).toString(),
        )
        assertNull("o espaço do 7101 não é usado", alert())
        assertNull("o espaço do 7109 (teste) não é usado", trialReminder())
        assertEquals(1, alarms().size)

        notifications.cancelAll()
        RobotWatchdog.run(context)
        assertNull("já avisei: não repete", paidReminder())
    }

    @Test fun `watchdog round with six days left stays quiet`() {
        activatePaid(1)
        now = Instant.parse("2026-04-12T15:00:00Z") // 12:00 de 12/04 SP (> 5 dias)
        RobotWatchdog.run(context)
        assertNull(paidReminder())
        assertNull(trialReminder())
        assertNull(alert())
    }

    @Test fun `expired paid plan - the watchdog raises PLANO_VENCIDO, not ATIVACAO or TESTE_VENCIDO`() {
        val expires = activatePaid(1)
        RobotWatchdog.arm(context)
        now = expires.plusSeconds(1)

        RobotWatchdog.run(context)

        val raised = requireNotNull(alert())
        assertEquals(RobotAlerts.TITLE_STOPPED, raised.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(RobotAlerts.TEXT_PLANO_VENCIDO, raised.text())
        assertTrue(raised.text().contains("Seu plano acabou"))
        assertFalse(raised.text().contains("teste grátis"))
        assertFalse(raised.text().contains("não está ativado"))
        assertTrue(
            "toque abre a tela Ativação",
            MainActivity.wantsOpenActivation(shadowOf(requireNotNull(raised.contentIntent)).savedIntent),
        )
        assertTrue("o vigia se desliga", alarms().isEmpty())

        RobotWatchdog.run(context)
        assertEquals("sem repetir o toque", 1, shadowOf(notifications).size())
    }

    @Test fun `wrong phone date past the expiry keeps the watchdog, which recovers by itself or confirms the expiry`() {
        var uptimeMs = 0L
        controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { uptimeMs }) { now }
        runBlocking { controller.initialize() }
        ActivationRuntime.setForTest(controller)
        val expires = activatePaid(1)

        now = expires.plus(Duration.ofDays(3))
        RobotWatchdog.run(context)
        assertEquals(PLANO_PELA_DATA, requireNotNull(alert()).text())
        assertEquals("a data pode estar errada: o vigia continua", 1, alarms().size)

        now = t0.plus(Duration.ofHours(1))
        RobotWatchdog.run(context)
        assertNull("data corrigida: o aviso sai sem ninguém abrir o app", alert())
        assertTrue(readLicenseFromActivation(context))
        assertEquals(1, alarms().size)

        // Celular guardado por dias: o plano venceu de verdade, e o vigia só se desliga depois de confirmar.
        now = expires.plus(Duration.ofDays(3))
        RobotWatchdog.run(context)
        repeat(24) {
            assertEquals(1, alarms().size)
            now = now.plus(Duration.ofMinutes(15))
            uptimeMs += Duration.ofMinutes(15).toMillis()
            RobotWatchdog.run(context)
        }
        assertTrue("vencimento confirmado: o vigia se desliga", alarms().isEmpty())
        assertEquals("o mesmo aviso troca de texto sozinho", RobotAlerts.TEXT_PLANO_VENCIDO, requireNotNull(alert()).text())
        now = t0.plus(Duration.ofHours(2))
        assertFalse("atrasar o relógio não devolve dias", readLicenseFromActivation(context))
    }

    @Test fun `the paid-ended alert survives clearIfRunning without license and clears on activation`() {
        val expires = activatePaid(1)
        now = expires.plusSeconds(1)
        RobotWatchdog.run(context)
        assertNotNull(alert())

        val settings = MessagingSettings(context).apply { setListenerConnected(true) }
        RobotAlerts(context).clearIfRunning(settings, licensed = false)
        assertNotNull("sem licença o aviso de plano vencido permanece", alert())

        RobotAlerts(context).clearActivationAlert()
        assertNull("depois de ativar o aviso sai da bandeja", alert())
    }

    @Test fun `the watchdog saves the clock file for paid plan and survives clock disk failure`() {
        val expires = activatePaid(1)
        now = expires.minus(Duration.ofDays(10))
        clockStore.value = null
        RobotWatchdog.run(context)
        assertEquals("a rodada do vigia grava o maior instante visto", now, clockStore.value)

        val broken = object : ActivationClockStore {
            override fun read(): Instant? = throw ActivationStorageException()
            override fun write(value: Instant) = throw ActivationStorageException()
        }
        val other = ActivationController(store, keys.verifier, { device }, broken) { now }
        runBlocking { other.initialize() }
        ActivationRuntime.setForTest(other)
        RobotWatchdog.run(context)
        assertEquals(1, alarms().size)
    }

    // ---- RobotStatus ----

    @Test fun `robot status carries paid fields and toggles paidEndingSoon only at five days or less`(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val expires = activatePaid(1)
            // Faltando 6 dias: ativo, sem paidEndingSoon e sem campos de teste.
            now = expires.minus(Duration.ofDays(6))
            readRobotStatus(context, db).also {
                assertTrue(it.licensed)
                assertEquals(expires, it.paidEndsAt)
                assertFalse("faltam 6 dias", it.paidEndingSoon)
                assertFalse(it.paidExpired)
                assertNull(it.trialEndsAt)
                assertFalse(it.trialExpired)
            }
            // Faltando 5 dias e 1 segundo: ainda fora da janela.
            now = expires.minus(Duration.ofDays(5)).minusSeconds(1)
            readRobotStatus(context, db).also {
                assertFalse("5d + 1s ainda não entra", it.paidEndingSoon)
            }
            // Faltando exatamente 5 dias: entra na janela.
            now = expires.minus(Duration.ofDays(5))
            readRobotStatus(context, db).also {
                assertTrue(it.licensed)
                assertTrue("faltando 5 dias entra na faixa", it.paidEndingSoon)
                assertFalse(it.paidExpired)
            }
            // Vencido: derruba licensed, marca paidExpired e mantém paidEndsAt (para "terminou em 18/04") e deviceCode.
            now = expires.plusSeconds(1)
            readRobotStatus(context, db).also {
                assertFalse(it.licensed)
                assertTrue(it.paidExpired)
                assertFalse(it.paidEndingSoon)
                assertEquals(expires, it.paidEndsAt)
                assertFalse(it.trialExpired)
                assertFalse(it.isActive)
                assertEquals(DeviceCode.format(device), it.deviceCode)
            }
        } finally {
            db.close()
        }
    }

    // ---- recuperação após data errada ----

    @Test fun `wrong phone date stops keep-alive and alerts, and fixing the date with onClockChanged clears the alert and restarts keep-alive`() {
        controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { 0L }) { now }
        runBlocking { controller.initialize() }
        ActivationRuntime.setForTest(controller)
        val expires = activatePaid(1)
        val starts = mutableListOf<Intent>()
        KeepAlive.starter = { _, intent -> starts += intent }

        // Data errada no futuro: avisa plano vencido e para o modo "robô ligado".
        now = expires.plus(Duration.ofDays(3))
        RobotWatchdog.run(context)
        assertEquals(PLANO_PELA_DATA, requireNotNull(alert()).text())
        assertNotNull("com a data errada o modo robô ligado é parado", shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
        assertTrue(starts.isEmpty())

        // Data corrigida + aviso de hora mudada: o aviso falso sai na hora e o modo volta.
        now = t0.plus(Duration.ofHours(1))
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertNull("onClockChanged tira o aviso falso na hora", alert())
        assertNull(RobotWatchState(context).activeAlertKind)
        assertEquals("o modo robô ligado volta", 1, starts.size)
        assertEquals(1, alarms().size)
    }

    @Test fun `fixing the wrong date and running only the watchdog round clears the alert and restarts keep-alive only when enabled`() {
        controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { 0L }) { now }
        runBlocking { controller.initialize() }
        ActivationRuntime.setForTest(controller)
        val expires = activatePaid(1)
        val starts = mutableListOf<Intent>()
        KeepAlive.starter = { _, intent -> starts += intent }

        // Data errada -> aviso e modo parado.
        now = expires.plus(Duration.ofDays(3))
        RobotWatchdog.run(context)
        assertEquals(PLANO_PELA_DATA, requireNotNull(alert()).text())
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService)
        assertTrue(starts.isEmpty())

        // Data certa + só a rodada do vigia -> aviso some e modo volta.
        now = t0.plus(Duration.ofHours(1))
        RobotWatchdog.run(context)
        assertNull("a rodada do vigia tira o aviso falso", alert())
        assertNull(RobotWatchState(context).activeAlertKind)
        assertEquals("a rodada do vigia religa o modo robô ligado", 1, starts.size)
        assertEquals(1, alarms().size)

        // Com o modo "robô ligado" desligado, a recuperação tira o aviso mas nunca inicia o serviço.
        KeepAlive.resetPendingForTest()
        starts.clear()
        KeepAlive.enabled = { false }
        now = expires.plus(Duration.ofDays(3))
        RobotWatchdog.run(context)
        assertEquals(PLANO_PELA_DATA, requireNotNull(alert()).text())

        now = t0.plus(Duration.ofHours(2))
        RobotWatchdog.run(context)
        assertNull(alert())
        assertTrue("com o modo desligado não chama KeepAlive.start", starts.isEmpty())
    }

    @Test fun `watchdog run with a non-activation alert like disconnected never calls KeepAlive start`() {
        activatePaid(1)
        val starts = mutableListOf<Intent>()
        KeepAlive.starter = { _, intent -> starts += intent }
        MessagingSettings(context).setListenerConnected(false)
        assertTrue(RobotAlerts(context).raise(RobotAlertKind.DESCONECTADO))

        RobotWatchdog.run(context)
        assertTrue("aviso de ouvinte caído não chama KeepAlive.start", starts.isEmpty())

        MessagingSettings(context).setListenerConnected(true)
        RobotWatchdog.run(context)
        assertNull(alert())
        assertTrue("limpar aviso de ouvinte caído também não chama KeepAlive.start", starts.isEmpty())
    }

    @Test fun `transient activation read error with a really expired plan keeps PLANO_VENCIDO and never restarts keep-alive`() {
        var starts = 0
        KeepAlive.starter = { _, _ -> starts++ }
        val expires = activatePaid(1)

        now = expires.plusSeconds(1)
        RobotWatchdog.run(context)
        assertEquals(RobotAlerts.TEXT_PLANO_VENCIDO, requireNotNull(alert()).text())
        assertTrue(RobotWatchState(context).keepAliveStoppedForLicense)
        assertTrue(alarms().isEmpty())
        assertEquals(0, starts)

        val unreadable = object : ActivationStore {
            override fun read(): String? = throw ActivationStorageException()
            override fun write(value: String) = throw ActivationStorageException()
            override fun clear() = throw ActivationStorageException()
        }
        val storageErrorController = ActivationController(unreadable, keys.verifier, { device }, clockStore) { now }
        runBlocking { storageErrorController.initialize() }
        ActivationRuntime.setForTest(storageErrorController)

        assertTrue("erro passageiro de disco mantém a porta do vigia", readLicenseFromActivation(context))
        assertFalse("mas não confirma licença ativa", licenseConfirmed(context))
        RobotWatchdog.run(context)
        assertEquals(
            "erro passageiro de disco nunca apaga PLANO_VENCIDO",
            RobotAlerts.TEXT_PLANO_VENCIDO,
            requireNotNull(alert()).text(),
        )
        assertEquals("erro passageiro de disco nunca religa o modo robô ligado no vigia", 0, starts)
        assertTrue(RobotWatchState(context).keepAliveStoppedForLicense)

        KeepAlive.reconcile(context)
        assertEquals("erro passageiro de disco também não religa o modo no reconcile", 0, starts)
        assertTrue(RobotWatchState(context).keepAliveStoppedForLicense)

        val noDeviceController = ActivationController(store, keys.verifier, { null }, clockStore) { now }
        runBlocking { noDeviceController.initialize() }
        ActivationRuntime.setForTest(noDeviceController)
        assertTrue(readLicenseFromActivation(context))
        assertFalse(licenseConfirmed(context))
        RobotWatchdog.run(context)
        assertEquals(
            "falta passageira de identificador nunca apaga PLANO_VENCIDO",
            RobotAlerts.TEXT_PLANO_VENCIDO,
            requireNotNull(alert()).text(),
        )
        assertEquals("falta passageira de identificador nunca religa o modo", 0, starts)
        assertTrue(RobotWatchState(context).keepAliveStoppedForLicense)

        // Com a leitura boa de volta, o vencimento de verdade mantém o aviso e o modo parado.
        ActivationRuntime.setForTest(controller)
        RobotWatchdog.run(context)
        assertEquals(
            "plano vencido de verdade com leitura boa mantém o aviso na bandeja",
            RobotAlerts.TEXT_PLANO_VENCIDO,
            requireNotNull(alert()).text(),
        )
        assertEquals("e continua sem religar o modo robô ligado", 0, starts)
        assertTrue("o vigia volta a se desligar com o vencimento confirmado", alarms().isEmpty())

        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            ActivationRuntime.setForTest(storageErrorController)
            val statusOnError = runBlocking { readRobotStatus(context, db) }
            assertFalse(statusOnError.licensed)
            assertEquals(
                "readRobotStatus com erro de disco mantém PLANO_VENCIDO",
                RobotAlerts.TEXT_PLANO_VENCIDO,
                requireNotNull(alert()).text(),
            )

            ActivationRuntime.setForTest(controller)
            val statusExpired = runBlocking { readRobotStatus(context, db) }
            assertFalse(statusExpired.licensed)
            assertTrue(statusExpired.paidExpired)
            assertEquals(
                "readRobotStatus com plano vencido de verdade mantém PLANO_VENCIDO",
                RobotAlerts.TEXT_PLANO_VENCIDO,
                requireNotNull(alert()).text(),
            )
        } finally {
            db.close()
        }
    }

    @Test fun `fixing a wrong phone date clears PLANO_VENCIDO even when paused or disconnected, while keeping paused state`() {
        var starts = 0
        KeepAlive.starter = { _, _ -> starts++ }
        controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { 0L }) { now }
        runBlocking { controller.initialize() }
        ActivationRuntime.setForTest(controller)
        val expires = activatePaid(1)
        val listener = "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService"
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", listener)

        // 1) Robô pausado após levantar PLANO_VENCIDO: aviso sai, pausa continua e modo volta uma única vez.
        now = expires.plus(Duration.ofDays(3))
        RobotWatchdog.run(context)
        assertEquals(PLANO_PELA_DATA, requireNotNull(alert()).text())
        MessagingSettings(context).paused = true

        now = t0.plus(Duration.ofHours(1))
        RobotWatchdog.run(context)
        assertNull("aviso PLANO_VENCIDO sai mesmo com o robô pausado", alert())
        assertNull(RobotWatchState(context).activeAlertKind)
        assertTrue("o robô continua pausado", MessagingSettings(context).paused)
        assertEquals("na Adega o modo robô ligado volta uma vez mesmo em pausa", 1, starts)
        KeepAlive.startHandled()

        repeat(2) {
            now = now.plus(Duration.ofMinutes(10))
            RobotWatchdog.run(context)
        }
        assertTrue(MessagingSettings(context).paused)
        assertEquals("rodadas seguintes não repetem KeepAlive.start", 1, starts)

        // 2) Ouvinte desconectado: aviso PLANO_VENCIDO sai assim que a licença volta a valer.
        val settings = MessagingSettings(context)
        settings.paused = false
        settings.setListenerConnected(false)
        now = expires.plus(Duration.ofDays(3))
        RobotWatchdog.run(context)
        assertEquals(PLANO_PELA_DATA, requireNotNull(alert()).text())

        now = t0.plus(Duration.ofHours(2))
        RobotWatchdog.run(context)
        assertNull("aviso PLANO_VENCIDO sai mesmo com o ouvinte desconectado", alert())
        assertEquals("religa o modo robô ligado uma vez", 2, starts)
        KeepAlive.startHandled()

        // 3) Pausa pelo limite da hora: aviso PLANO_VENCIDO sai e KeepAlive religa uma única vez.
        settings.setListenerConnected(true)
        settings.pauseForGlobalHourlyLimit()
        RobotAlerts(context).drain(settings)
        assertTrue(settings.pausedOnlyForHourlyLimit())

        now = expires.plus(Duration.ofDays(3))
        RobotWatchdog.run(context)
        assertEquals(PLANO_PELA_DATA, requireNotNull(alert()).text())

        now = t0.plus(Duration.ofHours(3))
        RobotWatchdog.run(context)
        assertNull("aviso PLANO_VENCIDO sai mesmo na pausa por limite da hora", alert())
        assertEquals("religa o modo robô ligado uma vez", 3, starts)
        KeepAlive.startHandled()

        now = now.plus(Duration.ofMinutes(10))
        RobotWatchdog.run(context)
        assertEquals("rodada seguinte na pausa da hora não repete KeepAlive.start", 3, starts)
    }

    @Test fun `readRobotStatus clears PLANO_VENCIDO once the license is valid again even while paused or disconnected`(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { 0L }) { now }
            controller.initialize()
            ActivationRuntime.setForTest(controller)
            val expires = activatePaid(1)
            val settings = MessagingSettings(context)
            settings.setListenerConnected(false)

            now = expires.plus(Duration.ofDays(3))
            RobotWatchdog.run(context)
            assertEquals(PLANO_PELA_DATA, requireNotNull(alert()).text())

            settings.paused = true
            now = t0.plus(Duration.ofHours(1))
            val status = readRobotStatus(context, db)
            assertTrue(status.licensed)
            assertNull("abrir o app com a licença válida tira PLANO_VENCIDO mesmo pausado e desconectado", alert())
            assertNull(RobotWatchState(context).activeAlertKind)
        } finally {
            db.close()
        }
    }

    @Test fun `confirmed license never clears non-activation alerts while the robot is still stopped`(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            activatePaid(1)
            val listener = "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService"
            Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", listener)
            val settings = MessagingSettings(context)

            // 1) Aviso DESCONECTADO com ouvinte desconectado permanece no vigia e no readRobotStatus.
            settings.setListenerConnected(false)
            assertTrue(RobotAlerts(context).raise(RobotAlertKind.DESCONECTADO))
            RobotWatchdog.run(context)
            assertEquals(RobotAlerts.TEXT_DESCONECTADO, requireNotNull(alert()).text())
            assertTrue(readRobotStatus(context, db).licensed)
            assertEquals(RobotAlerts.TEXT_DESCONECTADO, requireNotNull(alert()).text())

            // 2) Aviso FALHAS com robô pausado pelas 3 falhas permanece mesmo com ouvinte conectado e licença válida.
            RobotAlerts(context).clear()
            settings.setListenerConnected(true)
            repeat(3) { settings.recordOperationalResult(SendResult.Failed("x")) }
            RobotAlerts(context).drain(settings)
            assertEquals(RobotAlerts.TEXT_FALHAS, requireNotNull(alert()).text())
            RobotWatchdog.run(context)
            assertEquals(RobotAlerts.TEXT_FALHAS, requireNotNull(alert()).text())
            assertTrue(readRobotStatus(context, db).licensed)
            assertEquals(RobotAlerts.TEXT_FALHAS, requireNotNull(alert()).text())

            // 3) Aviso PAUSA_HORA permanece enquanto a pausa do limite da hora está ativa.
            settings.setPausedByOwner(context, false)
            settings.pauseForGlobalHourlyLimit()
            RobotAlerts(context).drain(settings)
            assertEquals(RobotAlertKind.PAUSA_HORA.name, RobotWatchState(context).activeAlertKind)
            RobotWatchdog.run(context)
            assertEquals(RobotAlertKind.PAUSA_HORA.name, RobotWatchState(context).activeAlertKind)
            assertNotNull(alert())
            assertTrue(readRobotStatus(context, db).licensed)
            assertEquals(RobotAlertKind.PAUSA_HORA.name, RobotWatchState(context).activeAlertKind)
            assertNotNull(alert())
        } finally {
            db.close()
        }
    }

    @Test fun `watchdog round restarts keep-alive after license returns even without an active alert or ACTION_TIME_CHANGED`() {
        var starts = 0
        KeepAlive.starter = { _, _ -> starts++ }
        controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { 0L }) { now }
        runBlocking { controller.initialize() }
        ActivationRuntime.setForTest(controller)
        val expires = activatePaid(1)

        // 1) Permissão de notificação negada: nenhum aviso fica ativo, mas a rodada do vigia religa o modo.
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        now = expires.plus(Duration.ofDays(3))
        RobotWatchdog.run(context)
        assertNull("sem permissão não há aviso na bandeja", alert())
        assertNull(RobotWatchState(context).activeAlertKind)
        assertTrue("lembra que a parada foi por licença", RobotWatchState(context).keepAliveStoppedForLicense)
        assertEquals("o vigia continua armado enquanto a data está em dúvida", 1, alarms().size)
        assertEquals(0, starts)

        now = t0.plus(Duration.ofHours(1))
        RobotWatchdog.run(context)
        assertEquals("rodada do vigia religa o modo robô ligado sem aviso ativo e sem ACTION_TIME_CHANGED", 1, starts)
        assertFalse(RobotWatchState(context).keepAliveStoppedForLicense)
        KeepAlive.startHandled()

        now = now.plus(Duration.ofMinutes(10))
        RobotWatchdog.run(context)
        assertEquals("rodada comum seguinte não repete KeepAlive.start", 1, starts)

        // 2) Celular reiniciado com a data errada: sem aviso ativo, a rodada do vigia religa o modo quando a data volta.
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        now = expires.plus(Duration.ofDays(3))
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals("no boot com data errada não sobe o modo robô ligado", 1, starts)
        assertNull(RobotWatchState(context).activeAlertKind)
        assertTrue("no boot com data errada marca parada por licença", RobotWatchState(context).keepAliveStoppedForLicense)
        assertEquals(1, alarms().size)

        now = t0.plus(Duration.ofHours(2))
        RobotWatchdog.run(context)
        assertEquals("rodada do vigia após reinício religa o modo robô ligado sem ACTION_TIME_CHANGED", 2, starts)
        assertFalse(RobotWatchState(context).keepAliveStoppedForLicense)
        KeepAlive.startHandled()

        now = now.plus(Duration.ofMinutes(10))
        RobotWatchdog.run(context)
        assertEquals("rodada seguinte após reinício não repete KeepAlive.start", 2, starts)

        // 3) Erro passageiro de leitura depois de parada sem aviso também não religa nem limpa a marca.
        now = expires.plus(Duration.ofDays(3))
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(RobotWatchState(context).keepAliveStoppedForLicense)

        val unreadable = object : ActivationStore {
            override fun read(): String? = throw ActivationStorageException()
            override fun write(value: String) = throw ActivationStorageException()
            override fun clear() = throw ActivationStorageException()
        }
        val storageErrorController = ActivationController(unreadable, keys.verifier, { device }, clockStore) { now }
        runBlocking { storageErrorController.initialize() }
        ActivationRuntime.setForTest(storageErrorController)
        RobotWatchdog.run(context)
        KeepAlive.reconcile(context)
        assertEquals("erro passageiro sem aviso ativo também não religa o modo", 2, starts)
        assertTrue("e mantém a marca para religar quando a licença voltar confirmada", RobotWatchState(context).keepAliveStoppedForLicense)

        ActivationRuntime.setForTest(controller)
        now = t0.plus(Duration.ofHours(3))
        RobotWatchdog.run(context)
        assertEquals("quando a licença volta confirmada, religa uma vez", 3, starts)
        assertFalse(RobotWatchState(context).keepAliveStoppedForLicense)
    }

    @Test fun `recovery never restarts keep-alive when keep-alive is disabled or the owner turned the robot off`() {
        var starts = 0
        KeepAlive.starter = { _, _ -> starts++ }
        controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { 0L }) { now }
        runBlocking { controller.initialize() }
        ActivationRuntime.setForTest(controller)
        val expires = activatePaid(1)

        // 1) Modo "robô ligado" desligado: nunca inicia o serviço ao corrigir a data (com ou sem aviso / boot).
        KeepAlive.enabled = { false }
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        now = expires.plus(Duration.ofDays(3))
        RobotWatchdog.run(context)
        now = t0.plus(Duration.ofHours(1))
        RobotWatchdog.run(context)
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals("com o modo robô ligado desligado nunca inicia o serviço", 0, starts)

        now = expires.plus(Duration.ofDays(3))
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        now = t0.plus(Duration.ofHours(2))
        RobotWatchdog.run(context)
        assertEquals("também não inicia após reinício com o modo desligado", 0, starts)

        // 2) Dona desligou o robô: nem rodada do vigia nem mudança de hora ligam o modo.
        KeepAlive.enabled = { true }
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        now = expires.plus(Duration.ofDays(3))
        RobotWatchdog.run(context)
        assertTrue(RobotWatchState(context).keepAliveStoppedForLicense)
        MessagingSettings(context).operationalEnabled = false

        now = t0.plus(Duration.ofHours(3))
        RobotWatchdog.run(context)
        assertEquals("com o robô desligado pela dona o vigia nunca religa o modo", 0, starts)
        assertFalse("e limpa a marca de parada por licença", RobotWatchState(context).keepAliveStoppedForLicense)
        assertTrue("o vigia cancela o alarme", alarms().isEmpty())

        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals("nem mudança de hora liga um robô desligado pela dona", 0, starts)
        assertTrue(alarms().isEmpty())
    }

    @Test fun `watchdog records keepAliveStartRefused when Android refuses start and retries on the next round`() {
        ShadowLog.clear()
        try {
            var attempts = 0
            var refuse = true
            KeepAlive.starter = { _, _ ->
                attempts++
                if (refuse) throw ForegroundServiceStartNotAllowedException("background")
            }
            controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { 0L }) { now }
            runBlocking { controller.initialize() }
            ActivationRuntime.setForTest(controller)
            val expires = activatePaid(1)

            // 1) Licença volta, Android recusa o início em segundo plano: marca própria fica e rodadas seguintes tentam de novo.
            now = expires.plus(Duration.ofDays(3))
            RobotWatchdog.run(context)
            assertTrue(RobotWatchState(context).keepAliveStoppedForLicense)
            assertFalse(RobotWatchState(context).keepAliveStartRefused)
            assertEquals(RobotAlertKind.PLANO_VENCIDO.name, RobotWatchState(context).activeAlertKind)

            now = t0.plus(Duration.ofHours(1))
            RobotWatchdog.run(context)
            assertEquals(1, attempts)
            assertNull("aviso de licença vencida saiu", alert())
            assertNull(RobotWatchState(context).activeAlertKind)
            assertFalse("licença já voltou: marca de licença é limpa", RobotWatchState(context).keepAliveStoppedForLicense)
            assertTrue("recusa em segundo plano fica na marca própria", RobotWatchState(context).keepAliveStartRefused)
            assertEquals("mantém apenas o alarme normal do vigia", 1, alarms().size)
            assertNotNull(RobotWatchState(context).keepAliveFailure)
            assertEquals(1, ShadowLog.getLogsForTag("KeepAlive").size)
            val firstFailureAt = RobotWatchState(context).keepAliveFailureAt

            repeat(2) {
                now = now.plus(Duration.ofMinutes(10))
                RobotWatchdog.run(context)
            }
            assertEquals("continua tentando nas rodadas normais enquanto recusado", 3, attempts)
            assertNull("recusa repetida não gera aviso ao dono", alert())
            assertEquals("não cria alarme extra", 1, alarms().size)
            assertFalse("marca de licença continua desligada após recusas repetidas", RobotWatchState(context).keepAliveStoppedForLicense)
            assertTrue("marca de recusa segue preservada após recusas repetidas", RobotWatchState(context).keepAliveStartRefused)
            assertEquals("falha igual não regrava o carimbo a cada rodada", firstFailureAt, RobotWatchState(context).keepAliveFailureAt)
            assertEquals("recusa igual não repete Log.w a cada rodada", 1, ShadowLog.getLogsForTag("KeepAlive").size)

            refuse = false
            now = now.plus(Duration.ofMinutes(10))
            RobotWatchdog.run(context)
            assertEquals("rodada seguinte tenta de novo e religa", 4, attempts)
            assertFalse("aceito apaga keepAliveStartRefused", RobotWatchState(context).keepAliveStartRefused)
            assertFalse(RobotWatchState(context).keepAliveStoppedForLicense)
            assertNull(RobotWatchState(context).keepAliveFailure)
            KeepAlive.startHandled()

            now = now.plus(Duration.ofMinutes(10))
            RobotWatchdog.run(context)
            assertEquals("depois de aceito não chama KeepAlive.start de novo", 4, attempts)

            // 2) Quando a informação vinha só do aviso recém-limpo, a recusa grava a marca própria para a próxima rodada.
            assertTrue(RobotAlerts(context).raise(RobotAlertKind.PLANO_VENCIDO))
            RobotWatchState(context).keepAliveStoppedForLicense = false
            RobotWatchState(context).keepAliveStartRefused = false
            refuse = true
            now = now.plus(Duration.ofMinutes(10))
            RobotWatchdog.run(context)
            assertEquals(5, attempts)
            assertNull(RobotWatchState(context).activeAlertKind)
            assertFalse("marca de licença não fica ligada após licença confirmada", RobotWatchState(context).keepAliveStoppedForLicense)
            assertTrue("recusa grava keepAliveStartRefused depois de limpar o aviso", RobotWatchState(context).keepAliveStartRefused)

            // Na Adega, o modo "robô ligado" continua valendo com o robô em pausa.
            MessagingSettings(context).paused = true
            refuse = false
            now = now.plus(Duration.ofMinutes(10))
            RobotWatchdog.run(context)
            assertEquals("mesmo com o robô em pausa, religa na rodada seguinte", 6, attempts)
            assertFalse("aceito em pausa apaga keepAliveStartRefused", RobotWatchState(context).keepAliveStartRefused)
            assertFalse(RobotWatchState(context).keepAliveStoppedForLicense)
            KeepAlive.startHandled()

            // 3) Se a loja desligar o robô depois de uma recusa, o vigia não religa e limpa ambas as marcas.
            MessagingSettings(context).paused = false
            RobotWatchState(context).keepAliveStoppedForLicense = true
            RobotWatchState(context).keepAliveStartRefused = true
            MessagingSettings(context).operationalEnabled = false
            now = now.plus(Duration.ofMinutes(10))
            RobotWatchdog.run(context)
            assertEquals("robô desligado pela loja não religa", 6, attempts)
            assertFalse("robô desligado apaga keepAliveStoppedForLicense", RobotWatchState(context).keepAliveStoppedForLicense)
            assertFalse("robô desligado apaga keepAliveStartRefused", RobotWatchState(context).keepAliveStartRefused)
        } finally {
            ShadowLog.clear()
        }
    }

    @Test fun `boot records keepAliveStartRefused when Android refuses start and the next round retries`() {
        var attempts = 0
        var refuse = true
        KeepAlive.starter = { _, _ ->
            attempts++
            if (refuse) throw ForegroundServiceStartNotAllowedException("background")
        }
        controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { 0L }) { now }
        runBlocking { controller.initialize() }
        ActivationRuntime.setForTest(controller)
        activatePaid(1)
        now = t0.plus(Duration.ofHours(1))
        RobotWatchState(context).keepAliveStoppedForLicense = true
        RobotWatchState(context).keepAliveStartRefused = false

        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals("licença válida: o reinício tenta ligar", 1, attempts)
        assertFalse("licença válida no reinício limpa a marca de licença", RobotWatchState(context).keepAliveStoppedForLicense)
        assertTrue("recusado no reinício grava keepAliveStartRefused", RobotWatchState(context).keepAliveStartRefused)

        refuse = false
        now = now.plus(Duration.ofMinutes(10))
        RobotWatchdog.run(context)
        assertEquals("a rodada seguinte religa", 2, attempts)
        assertFalse("aceito apaga keepAliveStartRefused", RobotWatchState(context).keepAliveStartRefused)
        assertFalse(RobotWatchState(context).keepAliveStoppedForLicense)
        KeepAlive.startHandled()
    }

    @Test fun `reconcile records keepAliveStartRefused on refusal and clears it only when accepted or off`() {
        var attempts = 0
        var refuse = true
        KeepAlive.starter = { _, _ ->
            attempts++
            if (refuse) throw ForegroundServiceStartNotAllowedException("background")
        }
        controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { 0L }) { now }
        runBlocking { controller.initialize() }
        ActivationRuntime.setForTest(controller)
        val expires = activatePaid(1)

        now = expires.plus(Duration.ofDays(3))
        KeepAlive.reconcile(context)
        assertTrue(RobotWatchState(context).keepAliveStoppedForLicense)
        assertFalse(RobotWatchState(context).keepAliveStartRefused)
        assertEquals(0, attempts)

        // Regra da Adega: erro passageiro de leitura não religa nem limpa keepAliveStoppedForLicense.
        val unreadable = object : ActivationStore {
            override fun read(): String? = throw ActivationStorageException()
            override fun write(value: String) = throw ActivationStorageException()
            override fun clear() = throw ActivationStorageException()
        }
        val storageErrorController = ActivationController(unreadable, keys.verifier, { device }, clockStore) { now }
        runBlocking { storageErrorController.initialize() }
        ActivationRuntime.setForTest(storageErrorController)
        KeepAlive.reconcile(context)
        assertEquals("licença não confirmada não tenta religar", 0, attempts)
        assertTrue(RobotWatchState(context).keepAliveStoppedForLicense)
        assertFalse(RobotWatchState(context).keepAliveStartRefused)

        // Licença volta confirmada, mas o Android recusa: limpa marca de licença e liga keepAliveStartRefused.
        ActivationRuntime.setForTest(controller)
        now = t0.plus(Duration.ofHours(1))
        KeepAlive.reconcile(context)
        assertEquals(1, attempts)
        assertFalse("reconcile com licença confirmada limpa keepAliveStoppedForLicense", RobotWatchState(context).keepAliveStoppedForLicense)
        assertTrue("reconcile grava keepAliveStartRefused se start recusar", RobotWatchState(context).keepAliveStartRefused)

        // Na Adega o modo continua ligado em pausa: recusa em pausa mantém keepAliveStartRefused.
        MessagingSettings(context).paused = true
        KeepAlive.reconcile(context)
        assertEquals(2, attempts)
        assertTrue("recusa em pausa mantém keepAliveStartRefused na Adega", RobotWatchState(context).keepAliveStartRefused)

        // Licença confirmada e pedido aceito: apaga keepAliveStartRefused.
        MessagingSettings(context).paused = false
        refuse = false
        KeepAlive.reconcile(context)
        assertEquals(3, attempts)
        assertFalse("aceito apaga keepAliveStartRefused", RobotWatchState(context).keepAliveStartRefused)
        assertFalse(RobotWatchState(context).keepAliveStoppedForLicense)
        KeepAlive.startHandled()

        // Robô desligado pela loja: não religa e apaga ambas as marcas.
        RobotWatchState(context).keepAliveStoppedForLicense = true
        RobotWatchState(context).keepAliveStartRefused = true
        MessagingSettings(context).operationalEnabled = false
        KeepAlive.reconcile(context)
        assertEquals("robô desligado pela loja não religa no reconcile", 3, attempts)
        assertFalse(RobotWatchState(context).keepAliveStoppedForLicense)
        assertFalse(RobotWatchState(context).keepAliveStartRefused)

        // Modo desativado: não religa e apaga keepAliveStartRefused.
        MessagingSettings(context).operationalEnabled = true
        RobotWatchState(context).keepAliveStartRefused = true
        KeepAlive.enabled = { false }
        KeepAlive.reconcile(context)
        assertEquals("modo desativado não religa no reconcile", 3, attempts)
        assertFalse(RobotWatchState(context).keepAliveStartRefused)
    }

    @Test fun `watchdog clears keepAliveStoppedForLicense and keepAliveStartRefused when keep-alive is disabled`() {
        var attempts = 0
        KeepAlive.starter = { _, _ -> attempts++ }
        KeepAlive.enabled = { false }
        controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { 0L }) { now }
        runBlocking { controller.initialize() }
        ActivationRuntime.setForTest(controller)
        activatePaid(1)

        RobotWatchState(context).keepAliveStoppedForLicense = true
        RobotWatchState(context).keepAliveStartRefused = true
        RobotWatchdog.run(context)

        assertEquals("modo desativado não tenta ligar", 0, attempts)
        assertFalse("se não era para ligar, apaga keepAliveStoppedForLicense", RobotWatchState(context).keepAliveStoppedForLicense)
        assertFalse("se não era para ligar, apaga keepAliveStartRefused", RobotWatchState(context).keepAliveStartRefused)
        assertNull(RobotWatchState(context).keepAliveFailure)
    }

    @Test fun `legacy keepAliveStoppedForLicense migrates on the first round or update and race during watchdog run preserves service license stop`() {
        controller = ActivationController(store, keys.verifier, { device }, clockStore, uptime = { 0L }) { now }
        runBlocking { controller.initialize() }
        ActivationRuntime.setForTest(controller)
        val expires = activatePaid(1)
        val state = RobotWatchState(context)
        val listener = "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService"
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", listener)

        // 1) Instalação da 0.4.12 deixou keepAliveStoppedForLicense = true por recusa (licença válida, sem aviso).
        // Na 1ª rodada normal com Android ainda recusando: migra para keepAliveStartRefused, sem aviso falso.
        state.keepAliveStoppedForLicense = true
        state.keepAliveStartRefused = false
        var attempts = 0
        KeepAlive.starter = { _, _ ->
            attempts++
            throw ForegroundServiceStartNotAllowedException("app em segundo plano")
        }
        RobotWatchdog.run(context)
        assertEquals(1, attempts)
        assertNull("migração da marca antiga não gera aviso falso", alert())
        assertFalse("marca antiga de licença é limpa na primeira rodada", state.keepAliveStoppedForLicense)
        assertTrue("recusa passa para a marca própria", state.keepAliveStartRefused)

        // Com a marca já migrada, uma mudança de hora com o ouvinte desconectado religa sem contar rodada nem avisar queda.
        MessagingSettings(context).setListenerConnected(false)
        state.disconnectedStrikes = 1
        var accepted = 0
        KeepAlive.starter = { _, _ -> accepted++ }
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertEquals("mudança de hora religa pela marca migrada", 1, accepted)
        assertNull("não avisa desconexão na mudança de hora", alert())
        assertEquals("não mexe em disconnectedStrikes", 1, state.disconnectedStrikes)
        assertFalse("início aceito apaga keepAliveStartRefused", state.keepAliveStartRefused)
        KeepAlive.startHandled()

        // 2) Marca antiga quando a 1ª rodada já consegue aceitar: religa uma vez e não repete.
        MessagingSettings(context).setListenerConnected(true)
        state.keepAliveStoppedForLicense = true
        state.keepAliveStartRefused = false
        accepted = 0
        RobotWatchdog.run(context)
        assertEquals(1, accepted)
        assertFalse(state.keepAliveStoppedForLicense)
        assertFalse(state.keepAliveStartRefused)
        assertNull(alert())
        KeepAlive.startHandled()
        RobotWatchdog.run(context)
        assertEquals("rodada seguinte não repete KeepAlive.start", 1, accepted)

        // 3) Atualização (MY_PACKAGE_REPLACED) com marca antiga e recusa no boot já separa as marcas.
        MessagingSettings(context).setListenerConnected(false)
        state.keepAliveStoppedForLicense = true
        state.keepAliveStartRefused = false
        attempts = 0
        KeepAlive.starter = { _, _ ->
            attempts++
            throw ForegroundServiceStartNotAllowedException("segundo plano")
        }
        RobotWatchdogReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertEquals(1, attempts)
        assertFalse("atualização limpa marca antiga de licença", state.keepAliveStoppedForLicense)
        assertTrue("atualização recusada grava keepAliveStartRefused", state.keepAliveStartRefused)
        assertEquals(1, state.disconnectedStrikes)

        // 4) Corrida em RobotWatchdog.run: data corrigida aceita KeepAlive.start, mas o serviço já vê a licença vencida.
        val originalServiceBackground = RoboLigadoService.background
        try {
            RoboLigadoService.background = { it.run() }
            MessagingSettings(context).setListenerConnected(true)
            now = t0.plus(Duration.ofHours(1))
            state.keepAliveStoppedForLicense = true
            state.keepAliveStartRefused = true
            KeepAlive.starter = { _, intent ->
                now = expires.plus(Duration.ofDays(3))
                Robolectric.buildService(RoboLigadoService::class.java).create().get().onStartCommand(intent, 0, 1)
            }
            RobotWatchdog.run(context)
            val keptLicenseMark = state.keepAliveStoppedForLicense
            val clearedRefusalMark = !state.keepAliveStartRefused

            // Efeito na rodada seguinte: quando a data volta ao certo, o modo religa porque a marca não se perdeu.
            now = t0.plus(Duration.ofHours(2))
            var retriedStarts = 0
            KeepAlive.starter = { _, _ -> retriedStarts++ }
            RobotWatchdog.run(context)
            assertEquals("marca de licença preservada faz a rodada seguinte religar", 1, retriedStarts)
            assertTrue("início aceito apaga keepAliveStartRefused", clearedRefusalMark)
            assertTrue(
                "marca de licença ligada por RoboLigadoService durante a rodada não pode ser apagada",
                keptLicenseMark,
            )
            assertFalse(state.keepAliveStoppedForLicense)
            KeepAlive.startHandled()
        } finally {
            RoboLigadoService.background = originalServiceBackground
        }
    }
}
