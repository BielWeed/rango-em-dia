package com.barberflow.app.update

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.barberflow.app.AppStartup
import com.barberflow.app.BuildConfig
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import com.barberflow.app.messaging.KeepAlive
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.RoboLigadoService
import com.barberflow.app.messaging.RobotAlerts
import com.barberflow.app.messaging.RobotWatchdog
import com.barberflow.app.messaging.RobotWatchdogReceiver
import com.barberflow.app.messaging.robotLicenseProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URL
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.cert.Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection

/**
 * O caso de Android 9 (sdk 28) da checagem em segundo plano, separado de [UpdateBackgroundCheckTest]
 * para que cada classe use um SDK só: uma classe que mistura SDKs pede um sandbox novo no meio
 * do caminho e, com o cache do Robolectric cheio, isso descartava o sandbox da própria classe
 * (CI: "classMethod FAILED" com RejectedExecutionException, todos os testes passando).
 *
 * Checagem em segundo plano (carona no vigia do robô) e notificação de nova versão:
 * uma notificação por versionCode, falhas silenciosas sem quebrar o vigia, janela de 1 h
 * própria respeitando checagem na abertura, toque levando à tela de atualização, limpeza
 * após atualizar e respeito total à permissão POST_NOTIFICATIONS.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class UpdateBackgroundCheckLegacySdkTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val alarmManager: AlarmManager get() = context.getSystemService(AlarmManager::class.java)
    private val notifications: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val store: SharedPrefsUpdateCheckStore get() = SharedPrefsUpdateCheckStore(context)

    private val originalRebinder = AppStartup.listenerRebinder
    private val originalLicense = robotLicenseProvider
    private val originalKeepAliveEnabled = KeepAlive.enabled
    private val originalKeepAliveStarter = KeepAlive.starter
    private val originalWatchdogBackground = RobotWatchdog.background

    private lateinit var keys: KeyPair
    private lateinit var testConfig: UpdateConfiguration
    private var clock = 1_800_000_000_000L
    private var installedVersion = BuildConfig.VERSION_CODE
    private var rebinds = 0
    private val listener =
        "${RuntimeEnvironment.getApplication().packageName}/com.barberflow.app.messaging.WhatsAppNotificationService"

    private fun updateNotification(): Notification? =
        shadowOf(notifications).getNotification(UpdateNotification.NOTIFICATION_ID)

    private fun alarms() = shadowOf(alarmManager).scheduledAlarms

    private fun grantListener(granted: Boolean) =
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", if (granted) listener else "")

    private fun signedManifest(
        versionCode: Int,
        versionName: String = "0.6.$versionCode",
        issuedAt: Long = clock - 60_000L,
        expiresAt: Long = clock + 30L * 86_400_000L,
        tamperSignature: Boolean = false,
    ): String {
        val payload = JSONObject()
            .put("packageName", BuildConfig.APPLICATION_ID)
            .put("versionCode", versionCode)
            .put("versionName", versionName)
            .put("issuedAt", issuedAt)
            .put("expiresAt", expiresAt)
            .put("downloadUrl", "https://updates.example.test/releases/v$versionCode.apk")
            .put("sha256", "a".repeat(64))
            .toString()
            .toByteArray(Charsets.UTF_8)
        val signatureBytes = if (tamperSignature) {
            ByteArray(70)
        } else {
            Signature.getInstance("SHA256withECDSA").apply {
                initSign(keys.private)
                update(payload)
            }.sign()
        }
        return JSONObject()
            .put("payload", Base64.getEncoder().encodeToString(payload))
            .put("signature", Base64.getEncoder().encodeToString(signatureBytes))
            .toString()
    }

    @Before
    fun setUp() {
        UpdateRuntime.resetForTest()
        UpdateBackgroundCheck.resetForTest()
        UpdateCleanup.updatesDir(context).deleteRecursively()
        context.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE)
            .edit().clear().commit()
        notifications.cancelAll()
        shadowOf(alarmManager).scheduledAlarms.clear()

        keys = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()
        testConfig = UpdateConfiguration(
            manifestUrl = "https://updates.example.test/manifest.json",
            publicKey = Base64.getEncoder().encodeToString(keys.public.encoded),
        )

        clock = 1_800_000_000_000L
        installedVersion = BuildConfig.VERSION_CODE
        rebinds = 0

        UpdateRuntime.configProvider = { testConfig }
        UpdateRuntime.clockMillis = { clock }
        UpdateRuntime.installedVersionCodeProvider = { installedVersion }

        KeepAlive.resetPendingForTest()
        KeepAlive.enabled = { true }
        KeepAlive.starter = { _, _ -> }
        robotLicenseProvider = { true }
        RobotWatchdog.background = { it.run() }
        AppStartup.listenerRebinder = { rebinds++ }
        MessagingSettings(context).apply {
            setListenerConnected(false)
            operationalEnabled = true
            paused = false
        }
        grantListener(true)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(true)
    }

    @After
    fun tearDown() {
        UpdateRuntime.resetForTest()
        UpdateBackgroundCheck.resetForTest()
        UpdateCleanup.updatesDir(context).deleteRecursively()
        context.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        AppStartup.listenerRebinder = originalRebinder
        robotLicenseProvider = originalLicense
        KeepAlive.enabled = originalKeepAliveEnabled
        KeepAlive.starter = originalKeepAliveStarter
        RobotWatchdog.background = originalWatchdogBackground
        MessagingSettings(context).setListenerConnected(false)
        grantListener(false)
    }

    @Test(timeout = 30_000)
    fun `before Android 13 update notification posts without runtime POST_NOTIFICATIONS permission`() {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val body = signedManifest(versionCode = installedVersion + 1)
        UpdateBackgroundCheck.connectionOpener = { FakeConnection(200, body, body.length.toLong()) }

        assertTrue(UpdateNotification.canPost(context))
        RobotWatchdog.run(context)
        assertNotNull(updateNotification())
    }

    private class FakeConnection(
        private val code: Int,
        private val body: String,
        private val length: Long,
    ) : HttpsURLConnection(URL("https://updates.example.test/manifest.json")) {
        var disconnected = false
        override fun getResponseCode() = code
        override fun getContentLengthLong() = length
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun connect() = Unit
        override fun getCipherSuite() = "TEST_ONLY"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }
}
