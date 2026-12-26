package com.barberflow.app.instalacao

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.PowerManager
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.readRobotStatus
import com.barberflow.app.messaging.setPausedByOwner
import com.barberflow.licensing.DeviceCode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class InstalacaoComponentsTest {
    @get:Rule val temporary = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        db.openHelper.writableDatabase
        ActivationRuntime.resetForTest()
        context.getSharedPreferences(PREFS_BATERIA, Context.MODE_PRIVATE).edit().clear().commit()
        MessagingSettings(context).apply {
            clearLocalData()
            setListenerConnected(false)
        }
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
        shadowOf(context.getSystemService(PowerManager::class.java))
            .setIgnoringBatteryOptimizations(context.packageName, false)
    }

    @After
    fun tearDown() {
        ActivationRuntime.resetForTest()
        context.getSharedPreferences(PREFS_BATERIA, Context.MODE_PRIVATE).edit().clear().commit()
        MessagingSettings(context).apply {
            clearLocalData()
            setListenerConnected(false)
        }
        db.close()
    }

    private fun activateDevice() {
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val keys = TestKeys(temporary.newFolder("vault-${System.nanoTime()}"))
        val token = keys.issuer().issue(deviceId)
        ActivationRuntime.setForTest(
            ActivationController(MemoryActivationStore(token), keys.verifier, { deviceId }, MemoryClockStore()),
        )
    }

    private fun markBatteryExtraSteps(passo2: Boolean, passo3: Boolean) {
        context.getSharedPreferences(PREFS_BATERIA, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PASSO2_FEITO, passo2)
            .putBoolean(KEY_PASSO3_FEITO, passo3)
            .commit()
    }

    private fun prepareRobotPermissionsAndBattery() {
        activateDevice()
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
        )
        shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
                applicationInfo = ApplicationInfo().apply { packageName = WHATSAPP_BUSINESS_PACKAGE }
            },
        )
        shadowOf(context.getSystemService(PowerManager::class.java))
            .setIgnoringBatteryOptimizations(context.packageName, true)
        markBatteryExtraSteps(passo2 = true, passo3 = true)
    }

    @Test
    fun `readEtapasPendentes omits ROBO on sdk 27 while keeping ATIVACAO and BATERIA`() = runBlocking {
        assertEquals(
            listOf(EtapaInstalacao.ATIVACAO, EtapaInstalacao.BATERIA),
            readEtapasPendentes(context, db),
        )

        activateDevice()
        assertEquals(
            listOf(EtapaInstalacao.BATERIA),
            readEtapasPendentes(context, db),
        )

        shadowOf(context.getSystemService(PowerManager::class.java))
            .setIgnoringBatteryOptimizations(context.packageName, true)
        markBatteryExtraSteps(passo2 = true, passo3 = true)
        assertEquals(
            emptyList<EtapaInstalacao>(),
            readEtapasPendentes(context, db),
        )
    }

    @Test
    @Config(sdk = [28])
    fun `readEtapasPendentes keeps ROBO pending on sdk 28 when robot is not ready`() = runBlocking {
        activateDevice()
        shadowOf(context.getSystemService(PowerManager::class.java))
            .setIgnoringBatteryOptimizations(context.packageName, true)
        markBatteryExtraSteps(passo2 = true, passo3 = true)

        assertEquals(
            listOf(EtapaInstalacao.ROBO),
            readEtapasPendentes(context, db),
        )
    }

    @Test
    @Config(sdk = [28])
    fun `battery extra steps keep BATERIA pending and feed readInstallationHealth from the same reader`() = runBlocking {
        activateDevice()
        shadowOf(context.getSystemService(PowerManager::class.java))
            .setIgnoringBatteryOptimizations(context.packageName, true)

        assertEquals(PassosExtrasBateria(false, false), lerPassosExtrasBateria(context))
        assertEquals(2, readInstallationHealth(context, db).batteryExtraStepsPending)
        assertEquals(listOf(EtapaInstalacao.ROBO, EtapaInstalacao.BATERIA), readEtapasPendentes(context, db))

        markBatteryExtraSteps(passo2 = true, passo3 = false)
        assertEquals(PassosExtrasBateria(true, false), lerPassosExtrasBateria(context))
        assertEquals(1, readInstallationHealth(context, db).batteryExtraStepsPending)
        assertEquals(listOf(EtapaInstalacao.ROBO, EtapaInstalacao.BATERIA), readEtapasPendentes(context, db))

        markBatteryExtraSteps(passo2 = true, passo3 = true)
        assertEquals(0, readInstallationHealth(context, db).batteryExtraStepsPending)
        assertEquals(listOf(EtapaInstalacao.ROBO), readEtapasPendentes(context, db))
    }

    @Test
    @Config(sdk = [28])
    fun `readEtapasPendentes keeps ROBO pending without store name or when robot was never turned on`() = runBlocking {
        prepareRobotPermissionsAndBattery()
        val settings = MessagingSettings(context)
        settings.operationalEnabled = true
        settings.setListenerConnected(true)

        // Sem nome da casa e nunca ligado -> ROBO pendente.
        assertEquals(listOf(EtapaInstalacao.ROBO), readEtapasPendentes(context, db))

        // Mesmo ligado, sem nome da casa continua pendente.
        settings.setPausedByOwner(context, false)
        assertEquals(listOf(EtapaInstalacao.ROBO), readEtapasPendentes(context, db))

        // Limpa, cadastra o nome da casa, mas nunca ligou o robô -> ROBO continua pendente.
        settings.clearLocalData()
        settings.operationalEnabled = true
        settings.setListenerConnected(true)
        db.store().upsertSettings(StoreSettingsEntity(storeName = "Cantina da Vila"))
        assertFalse(settings.wasEverTurnedOn)
        assertEquals(listOf(EtapaInstalacao.ROBO), readEtapasPendentes(context, db))
        assertFalse(readRobotStatus(context, db).everTurnedOn)
    }

    @Test
    @Config(sdk = [28])
    fun `ROBO does not return after owner turns off, after safety or hourly pause, or on upgrade while running`() = runBlocking {
        prepareRobotPermissionsAndBattery()
        db.store().upsertSettings(StoreSettingsEntity(storeName = "Cantina da Vila"))
        val settings = MessagingSettings(context)
        settings.operationalEnabled = true
        settings.setListenerConnected(true)

        // 1) Dona liga pela primeira vez -> etapa ROBO concluída.
        settings.setPausedByOwner(context, false)
        assertTrue(settings.wasEverTurnedOn)
        assertEquals(emptyList<EtapaInstalacao>(), readEtapasPendentes(context, db))

        // 2) Dona desliga de propósito -> etapa ROBO NÃO volta.
        settings.setPausedByOwner(context, true)
        assertTrue(settings.paused)
        assertTrue(settings.wasEverTurnedOn)
        assertEquals(emptyList<EtapaInstalacao>(), readEtapasPendentes(context, db))

        // 3) Pausa por limite da hora -> etapa ROBO NÃO volta.
        settings.setPausedByOwner(context, false)
        settings.pauseForGlobalHourlyLimit()
        assertTrue(settings.paused)
        assertTrue(settings.wasEverTurnedOn)
        assertEquals(emptyList<EtapaInstalacao>(), readEtapasPendentes(context, db))

        // 4) Pausa por segurança (falhas) -> etapa ROBO NÃO volta.
        settings.setPausedByOwner(context, false)
        settings.pauseForSafety("falha de teste")
        assertTrue(settings.paused)
        assertTrue(settings.wasEverTurnedOn)
        assertEquals(emptyList<EtapaInstalacao>(), readEtapasPendentes(context, db))

        // 5) Quem atualiza o app com o robô em uso (paused = false gravado sem op_failures) -> etapa ROBO NÃO volta.
        val prefs = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
        prefs.edit().clear().putBoolean("operational", true).putBoolean("paused", false).commit()
        assertTrue(settings.wasEverTurnedOn)
        assertTrue(readRobotStatus(context, db).everTurnedOn)
        assertEquals(emptyList<EtapaInstalacao>(), readEtapasPendentes(context, db))
    }

    @Test
    @Config(sdk = [28])
    fun `checking wasEverTurnedOn writes nothing to SharedPreferences`() = runBlocking {
        val prefs = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val settings = MessagingSettings(context)
        settings.operationalEnabled = true
        val before = prefs.all.toMap()

        assertFalse(settings.wasEverTurnedOn)
        assertEquals("ler wasEverTurnedOn não pode criar nenhuma chave nova", before, prefs.all)
    }
}
