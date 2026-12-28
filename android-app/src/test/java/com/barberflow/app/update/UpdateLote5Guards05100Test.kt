package com.barberflow.app.update

import android.Manifest
import android.app.Application
import android.app.BackgroundServiceStartNotAllowedException
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.messaging.KeepAlive
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.RoboLigadoService
import com.barberflow.app.messaging.RobotWatchState
import com.barberflow.app.messaging.robotLicenseProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.cert.Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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

/**
 * Cobertura dos hardening do Lote 5 em Updater e FGS:
 * - RoboLigadoService pula fallback MANIFEST para FGS/BG start not allowed e SecurityException;
 * - UpdateInstallReceiver isola try/catch em startActivity, abandona sessao em ActivityNotFoundException
 *   e confirmIntent nulo, e preenche attemptedReceiverLaunch;
 * - UpdateDownloader envia Accept-Encoding: identity e trata corrida/arquivo regular em updatesDir;
 * - UpdateRuntime.hydrateCachedUpdate retira ou expira onScreen != cached quando cache retirado difere.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateLote5Guards05100Test {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private val originalKeepAliveEnabled = KeepAlive.enabled
    private val originalKeepAliveStarter = KeepAlive.starter
    private val originalLicense = robotLicenseProvider
    private val originalForeground = RoboLigadoService.foregroundStarter
    private val originalNotificationBuilder = RoboLigadoService.notificationBuilder
    private val originalBackground = RoboLigadoService.background
    private val originalStopper = RoboLigadoService.stopper

    private val nowMs = 1_800_000_000_000L
    private val config: UpdateConfiguration by lazy {
        val pub = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair().public.encoded
        UpdateConfiguration(
            manifestUrl = "https://updates.example.test/manifest.json",
            publicKey = Base64.getEncoder().encodeToString(pub),
        )
    }

    @Before
    fun setUp() {
        resetAll()
    }

    @After
    fun tearDown() {
        KeepAlive.enabled = originalKeepAliveEnabled
        KeepAlive.starter = originalKeepAliveStarter
        robotLicenseProvider = originalLicense
        RoboLigadoService.foregroundStarter = originalForeground
        RoboLigadoService.notificationBuilder = originalNotificationBuilder
        RoboLigadoService.background = originalBackground
        RoboLigadoService.stopper = originalStopper
        UpdateInstaller.setEventListener(null)
        UpdateRuntime.resetForTest()
        app.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        UpdateCleanup.updatesDir(app).deleteRecursively()
    }

    private fun resetAll() {
        UpdateInstaller.setEventListener(null)
        UpdateRuntime.resetForTest()
        app.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        UpdateCleanup.updatesDir(app).deleteRecursively()
        KeepAlive.resetPendingForTest()
        MessagingSettings(app).apply {
            operationalEnabled = true
            paused = false
        }
        KeepAlive.enabled = { true }
        robotLicenseProvider = { true }
        RoboLigadoService.background = { it.run() }
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        UpdateRuntime.selfUpdateEnabled = { true }
        UpdateRuntime.configProvider = { config }
        UpdateRuntime.clockMillis = { nowMs }
        UpdateRuntime.installedVersionCodeProvider = { 5 }
    }

    private fun service(): Service = Robolectric.buildService(RoboLigadoService::class.java).create().get()

    private fun writeCachedApk(versionCode: Int): Pair<File, VerifiedUpdate> {
        val dir = UpdateCleanup.updatesDir(app).apply { mkdirs() }
        val bytes = "apk-v$versionCode".toByteArray()
        val file = File(dir, "$versionCode.apk").apply { writeBytes(bytes) }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).toLowerHex()
        val update = VerifiedUpdate(
            versionCode = versionCode,
            versionName = "0.5.$versionCode",
            downloadUrl = "https://updates.example.test/releases/v$versionCode.apk",
            sha256 = hash,
            expiresAt = nowMs + 7L * 86_400_000L,
        )
        return file to update
    }

    @Test(timeout = 30_000)
    fun `RoboLigadoService skips manifest fallback on ForegroundServiceStartNotAllowedException and retries later`() {
        val attemptedTypes = mutableListOf<Int>()
        RoboLigadoService.foregroundStarter = { _, _, _, type ->
            attemptedTypes += type
            throw ForegroundServiceStartNotAllowedException("bg blocked")
        }

        val result = service().onStartCommand(Intent(), 0, 1)

        assertEquals(Service.START_NOT_STICKY, result)
        assertEquals(listOf(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE), attemptedTypes)
        assertTrue("falha transitoria deve marcar keepAliveStartRefused", RobotWatchState(app).keepAliveStartRefused)
    }

    @Test(timeout = 30_000)
    fun `RoboLigadoService skips manifest fallback on BackgroundServiceStartNotAllowedException`() {
        val attemptedTypes = mutableListOf<Int>()
        RoboLigadoService.foregroundStarter = { _, _, _, type ->
            attemptedTypes += type
            throw BackgroundServiceStartNotAllowedException("bg blocked")
        }

        val result = service().onStartCommand(Intent(), 0, 1)

        assertEquals(Service.START_NOT_STICKY, result)
        assertEquals(listOf(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE), attemptedTypes)
        assertTrue(RobotWatchState(app).keepAliveStartRefused)
    }

    @Test(timeout = 30_000)
    fun `RoboLigadoService skips manifest fallback on SecurityException without scheduling retry`() {
        val attemptedTypes = mutableListOf<Int>()
        RoboLigadoService.foregroundStarter = { _, _, _, type ->
            attemptedTypes += type
            throw SecurityException("denied")
        }

        val result = service().onStartCommand(Intent(), 0, 1)

        assertEquals(Service.START_NOT_STICKY, result)
        assertEquals(listOf(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE), attemptedTypes)
        assertFalse("SecurityException e permanente e nao deve marcar retry", RobotWatchState(app).keepAliveStartRefused)
        assertTrue(RobotWatchState(app).keepAliveFailure.orEmpty().contains("SecurityException"))
    }

    @Test(timeout = 30_000)
    fun `RoboLigadoService still attempts manifest fallback on IllegalArgumentException`() {
        val attemptedTypes = mutableListOf<Int>()
        RoboLigadoService.foregroundStarter = { svc, id, notification, type ->
            attemptedTypes += type
            if (type == ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) {
                throw IllegalArgumentException("unknown type")
            }
            androidx.core.app.ServiceCompat.startForeground(svc, id, notification, type)
        }

        val result = service().onStartCommand(Intent(), 0, 1)

        assertEquals(Service.START_STICKY, result)
        assertEquals(
            listOf(
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST,
            ),
            attemptedTypes,
        )
    }

    @Test(timeout = 30_000)
    fun `UpdateInstallReceiver abandons session on ActivityNotFoundException and sets attemptedReceiverLaunch`() {
        val events = mutableListOf<InstallCallbackEvent>()
        UpdateInstaller.setEventListener { events += it }

        val sessionId = app.packageManager.packageInstaller.createSession(
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL),
        )
        assertNotNull(app.packageManager.packageInstaller.getSessionInfo(sessionId))

        val throwingContext = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("no installer")
            }
        }
        val broadcast = Intent(UpdateInstaller.ACTION_INSTALL_RESULT).apply {
            putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
            putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
            putExtra(Intent.EXTRA_INTENT, Intent("android.content.pm.action.CONFIRM_INSTALL"))
        }

        UpdateInstallReceiver().onReceive(throwingContext, broadcast)

        assertNull("sessao deve ser abandonada em ActivityNotFoundException", app.packageManager.packageInstaller.getSessionInfo(sessionId))
        assertEquals(listOf(InstallCallbackEvent.Failed(sessionId, UpdateFailureReason.INSTALL_FAILED)), events)

        // RuntimeException apos tentar startActivity preserva PendingUserAction com attemptedReceiverLaunch = true
        events.clear()
        val binderErrorContext = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent?) {
                throw IllegalStateException("binder busy")
            }
        }
        UpdateInstallReceiver().onReceive(binderErrorContext, broadcast)
        val pending = events.single() as InstallCallbackEvent.PendingUserAction
        assertFalse(pending.launchedFromReceiver)
        assertTrue(pending.attemptedReceiverLaunch)

        // Sucesso seta launchedFromReceiver = true e attemptedReceiverLaunch = true
        events.clear()
        UpdateInstallReceiver().onReceive(app, broadcast)
        val launched = events.single() as InstallCallbackEvent.PendingUserAction
        assertTrue(launched.launchedFromReceiver)
        assertTrue(launched.attemptedReceiverLaunch)
    }

    @Test(timeout = 30_000)
    fun `UpdateInstallReceiver does not swallow RuntimeException from dispatchInstallEvent`() {
        val attempts = AtomicInteger(0)
        UpdateInstaller.setEventListener {
            attempts.incrementAndGet()
            throw IllegalStateException("listener boom")
        }
        val broadcast = Intent(UpdateInstaller.ACTION_INSTALL_RESULT).apply {
            putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
            putExtra(PackageInstaller.EXTRA_SESSION_ID, 55)
            putExtra(Intent.EXTRA_INTENT, Intent("android.content.pm.action.CONFIRM_INSTALL"))
        }

        try {
            UpdateInstallReceiver().onReceive(app, broadcast)
            fail("RuntimeException de dispatchInstallEvent nao pode ser engolida pelo try de startActivity")
        } catch (ex: IllegalStateException) {
            assertEquals("listener boom", ex.message)
        }
        assertEquals(1, attempts.get())
    }

    @Test(timeout = 30_000)
    fun `UpdateDownloader sends Accept-Encoding identity and fails with STORAGE_ERROR when updatesDir is a file`() {
        val regularFile = tempFolder.newFile("not-a-dir")
        val payload = "apk-body".toByteArray()
        val update = VerifiedUpdate(
            versionCode = 6,
            versionName = "0.5.6",
            downloadUrl = "https://updates.example.test/v6.apk",
            sha256 = MessageDigest.getInstance("SHA-256").digest(payload).toLowerHex(),
            expiresAt = Long.MAX_VALUE,
        )
        var opened = false
        val failingDownloader = UpdateDownloader(
            updatesDir = regularFile,
            open = { url ->
                opened = true
                StubHttpsConnection(url, payload)
            },
        )
        try {
            failingDownloader.download(update)
            fail("Expected STORAGE_ERROR when updatesDir is a regular file")
        } catch (ex: UpdateDownloadException) {
            assertEquals(UpdateDownloadFailure.STORAGE_ERROR, ex.failure)
        }
        assertFalse("nao deve abrir rede se updatesDir for arquivo regular", opened)

        val updatesDir = tempFolder.newFolder("updates-ok")
        lateinit var conn: StubHttpsConnection
        val okDownloader = UpdateDownloader(
            updatesDir = updatesDir,
            open = { url -> StubHttpsConnection(url, payload).also { conn = it } },
        )
        val out = okDownloader.download(update)
        assertArrayEquals(payload, out.readBytes())
        assertEquals("identity", conn.headers["Accept-Encoding"])
    }

    @Test(timeout = 30_000)
    fun `hydrateCachedUpdate with withdrawn cached v7 withdraws different onScreen v6 across states`() {
        val scenarios = listOf(
            "AwaitingConfirmation" to { u: VerifiedUpdate ->
                UpdateRuntime.setAwaitingInstallForTest(u, sessionId = 86)
            },
            "NeedsPermission" to { u: VerifiedUpdate ->
                UpdateRuntime.canInstallChecker = { false }
                UpdateRuntime.startUpdate(app, u)
            },
            "InstallFailedRetryable" to { u: VerifiedUpdate ->
                UpdateRuntime.setInstallFailedForTest(UpdateFailureReason.DOWNLOAD_NETWORK, u)
            },
            "InstallFailedRefetch" to { u: VerifiedUpdate ->
                UpdateRuntime.setInstallFailedForTest(UpdateFailureReason.INSTALL_FAILED, u)
            },
            "AwaitingConfirmationExpired" to { u: VerifiedUpdate ->
                UpdateRuntime.setAwaitingInstallForTest(u, sessionId = 87)
                UpdateRuntime.clockMillis = { u.expiresAt }
            },
        )
        for ((label, enterState) in scenarios) {
            resetAll()
            val (apk6, v6) = writeCachedApk(6)
            val v7ExpiresAt = if (label == "AwaitingConfirmationExpired") v6.expiresAt + 1_000L else nowMs + 86_400_000L
            val (apk7, baseV7) = writeCachedApk(7)
            val v7 = baseV7.copy(expiresAt = v7ExpiresAt)
            val store = SharedPrefsUpdateCheckStore(app)
            val abandoned = Collections.synchronizedList(mutableListOf<Int>())
            UpdateRuntime.sessionAbandoner = { _, id -> abandoned += id }

            assertTrue(UpdateRuntime.publishBackgroundUpdate(app, v6, manifestIssuedAt = 1_000L))
            enterState(v6)
            store.writeCachedUpdate(v7, manifestIssuedAt = 2_000L)
            store.writeLastNotifiedVersionCode(7, manifestIssuedAt = 2_000L)
            assertTrue(store.admitManifestIssuedAt(3_000L))

            UpdateRuntime.ensureStartupCleanup(app)

            assertNull("$label deve limpar cache retirado de v7", store.readCachedUpdate())
            assertNull("$label deve limpar banner", UpdateRuntime.availableBannerUpdate.value)
            assertFalse("$label deve apagar 7.apk retirado", apk7.exists())
            assertFalse("$label deve apagar 6.apk retirado ou expirado", apk6.exists())
            assertTrue("$label deve limpar aviso retirado", store.isNotificationCleared())
            when (label) {
                "InstallFailedRefetch" -> assertEquals(
                    UpdateCheckState.InstallFailed(UpdateFailureReason.INSTALL_FAILED, v6),
                    UpdateRuntime.state.value,
                )
                "AwaitingConfirmationExpired" -> {
                    assertEquals(UpdateCheckState.Failed(UpdateErrorKind.EXPIRED), UpdateRuntime.state.value)
                    assertEquals(listOf(87), abandoned)
                }
                else -> assertEquals("$label deve transicionar para UpToDate", UpdateCheckState.UpToDate, UpdateRuntime.state.value)
            }
            if (label == "AwaitingConfirmation") {
                assertEquals(listOf(86), abandoned)
            }
        }
    }

    @Test(timeout = 30_000)
    fun `hydrateCachedUpdate preserves onScreen v6 when stamp is unknown or cached v7 is valid`() {
        // (a) v7 retirado mas v6 em tela com stamp desconhecido (0L) permanece
        val (apk6a, v6a) = writeCachedApk(6)
        val (apk7a, v7a) = writeCachedApk(7)
        val storeA = SharedPrefsUpdateCheckStore(app)
        val abandonedA = Collections.synchronizedList(mutableListOf<Int>())
        UpdateRuntime.sessionAbandoner = { _, id -> abandonedA += id }
        UpdateRuntime.setAvailableUpdateForTest(v6a)
        UpdateRuntime.setAwaitingInstallForTest(v6a, sessionId = 88)
        storeA.writeCachedUpdate(v7a, manifestIssuedAt = 2_000L)
        storeA.writeLastNotifiedVersionCode(7, manifestIssuedAt = 2_000L)
        assertTrue(storeA.admitManifestIssuedAt(3_000L))

        UpdateRuntime.ensureStartupCleanup(app)

        assertNull(storeA.readCachedUpdate())
        assertFalse(apk7a.exists())
        assertTrue(storeA.isNotificationCleared())
        assertEquals(UpdateCheckState.AwaitingConfirmation(v6a), UpdateRuntime.state.value)
        assertTrue(abandonedA.isEmpty())
        assertTrue(apk6a.exists())

        // (b) v7 em cache ainda valido (stamp == watermark): preserva K4e/K4m
        resetAll()
        val (apk6b, v6b) = writeCachedApk(6)
        val (apk7b, v7b) = writeCachedApk(7)
        val storeB = SharedPrefsUpdateCheckStore(app)
        val abandonedB = Collections.synchronizedList(mutableListOf<Int>())
        UpdateRuntime.sessionAbandoner = { _, id -> abandonedB += id }
        assertTrue(UpdateRuntime.publishBackgroundUpdate(app, v6b, manifestIssuedAt = 1_000L))
        UpdateRuntime.setAwaitingInstallForTest(v6b, sessionId = 89)
        assertTrue(UpdateRuntime.publishBackgroundUpdate(app, v7b, manifestIssuedAt = 3_000L))

        UpdateRuntime.ensureStartupCleanup(app)

        assertEquals(v7b, storeB.readCachedUpdate())
        assertTrue(apk7b.exists())
        assertEquals(UpdateCheckState.AwaitingConfirmation(v6b), UpdateRuntime.state.value)
        assertTrue(abandonedB.isEmpty())
        assertTrue(apk6b.exists())
    }

    private class StubHttpsConnection(
        url: URL,
        private val payload: ByteArray,
    ) : HttpsURLConnection(url) {
        val headers = linkedMapOf<String, String>()

        override fun setRequestProperty(key: String?, value: String?) {
            if (key != null && value != null) headers[key] = value
        }

        override fun getResponseCode(): Int = 200
        override fun getContentLengthLong(): Long = payload.size.toLong()
        override fun getInputStream(): InputStream = ByteArrayInputStream(payload)
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
        override fun getCipherSuite(): String = "TLS_AES_128_GCM_SHA256"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }
}
