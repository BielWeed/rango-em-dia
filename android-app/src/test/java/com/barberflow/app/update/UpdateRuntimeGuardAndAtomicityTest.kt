package com.barberflow.app.update

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInstaller
import android.util.AndroidRuntimeException
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateRuntimeGuardAndAtomicityTest {
    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private lateinit var testConfig: UpdateConfiguration
    private val nowMs = 1_800_000_000_000L

    @Before
    fun setUp() {
        val keyPair = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()
        testConfig = UpdateConfiguration(
            manifestUrl = "https://updates.example.test/manifest.json",
            publicKey = Base64.getEncoder().encodeToString(keyPair.public.encoded),
        )
        resetEnvironment()
    }

    @After
    fun tearDown() {
        UpdateRuntime.resetForTest()
        UpdateCleanup.updatesDir(app).deleteRecursively()
        app.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        drainStartedActivities()
    }

    private fun resetEnvironment() {
        UpdateRuntime.resetForTest()
        UpdateCleanup.updatesDir(app).deleteRecursively()
        app.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        UpdateRuntime.selfUpdateEnabled = { true }
        UpdateRuntime.configProvider = { testConfig }
        UpdateRuntime.clockMillis = { nowMs }
        UpdateRuntime.canInstallChecker = { true }
        UpdateRuntime.installedVersionCodeProvider = { 5 }
        drainStartedActivities()
    }

    private fun drainStartedActivities() {
        val shadowApp = shadowOf(app)
        while (shadowApp.nextStartedActivity != null) {
            // limpa intents anteriores
        }
    }

    private fun apkBytes(tag: Int): ByteArray = byteArrayOf(0x50, 0x4B, 0x03, 0x04, tag.toByte())

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toLowerHex()

    private fun sampleUpdate(
        versionCode: Int,
        sha256: String = sha256Hex(apkBytes(versionCode)),
        expiresAt: Long = nowMs + 86_400_000L,
    ): VerifiedUpdate = VerifiedUpdate(
        versionCode = versionCode,
        versionName = "0.5.$versionCode",
        downloadUrl = "https://updates.example.test/v$versionCode.apk",
        sha256 = sha256,
        expiresAt = expiresAt,
    )

    private fun writeCachedApk(versionCode: Int): Pair<File, VerifiedUpdate> {
        val bytes = apkBytes(versionCode)
        val dir = UpdateCleanup.updatesDir(app).apply { mkdirs() }
        val file = File(dir, "$versionCode.apk").apply { writeBytes(bytes) }
        return file to sampleUpdate(versionCode = versionCode, sha256 = sha256Hex(bytes))
    }

    private fun throwingContext(errorFactory: () -> Throwable): Context = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun startActivity(intent: Intent) {
            throw errorFactory()
        }
    }

    private class TrackingPrefsContext(
        base: Context,
    ) : ContextWrapper(base) {
        val commitCalls = AtomicInteger(0)
        val applyCalls = AtomicInteger(0)

        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            val delegate = super.getSharedPreferences(name, mode)
            return object : SharedPreferences by delegate {
                override fun edit(): SharedPreferences.Editor {
                    val editor = delegate.edit()
                    return object : SharedPreferences.Editor by editor {
                        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                            editor.putString(key, value)
                            return this
                        }

                        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
                            editor.putStringSet(key, values)
                            return this
                        }

                        override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                            editor.putInt(key, value)
                            return this
                        }

                        override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                            editor.putLong(key, value)
                            return this
                        }

                        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                            editor.putFloat(key, value)
                            return this
                        }

                        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                            editor.putBoolean(key, value)
                            return this
                        }

                        override fun remove(key: String?): SharedPreferences.Editor {
                            editor.remove(key)
                            return this
                        }

                        override fun clear(): SharedPreferences.Editor {
                            editor.clear()
                            return this
                        }

                        override fun commit(): Boolean {
                            commitCalls.incrementAndGet()
                            return editor.commit()
                        }

                        override fun apply() {
                            applyCalls.incrementAndGet()
                            editor.apply()
                        }
                    }
                }
            }
        }
    }

    @Test(timeout = 30_000)
    fun `launchConfirmationIntent maps runtime exceptions to INSTALL_FAILED preserves SecurityException and rethrows CancellationException`() {
        val confirmIntent = Intent("android.content.pm.action.CONFIRM_INSTALL.rango")

        assertEquals(
            UpdateFailureReason.INSTALL_FAILED,
            UpdateInstaller.launchConfirmationIntent(
                throwingContext { ActivityNotFoundException("no installer") },
                confirmIntent,
            ),
        )
        assertEquals(
            UpdateFailureReason.INSTALL_BLOCKED,
            UpdateInstaller.launchConfirmationIntent(
                throwingContext { SecurityException("bal blocked") },
                confirmIntent,
            ),
        )
        assertEquals(
            UpdateFailureReason.INSTALL_FAILED,
            UpdateInstaller.launchConfirmationIntent(
                throwingContext { IllegalStateException("binder dead") },
                confirmIntent,
            ),
        )
        assertEquals(
            UpdateFailureReason.INSTALL_FAILED,
            UpdateInstaller.launchConfirmationIntent(
                throwingContext { AndroidRuntimeException("android runtime") },
                confirmIntent,
            ),
        )

        val cancelled = CancellationException("caller cancelled")
        try {
            UpdateInstaller.launchConfirmationIntent(throwingContext { cancelled }, confirmIntent)
            fail("CancellationException deveria ser relançada")
        } catch (caught: CancellationException) {
            assertSame(cancelled, caught)
        }
    }

    @Test(timeout = 30_000)
    fun `UpdateInstallReceiver falls back to PendingUserAction on RuntimeException and rethrows CancellationException`() {
        val received = AtomicReference<InstallCallbackEvent?>()
        UpdateInstaller.setEventListener { received.set(it) }
        val confirmIntent = Intent("android.content.pm.action.CONFIRM_INSTALL.rango")
        val broadcast = Intent(UpdateInstaller.ACTION_INSTALL_RESULT).apply {
            putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
            putExtra(PackageInstaller.EXTRA_SESSION_ID, 42)
            putExtra(Intent.EXTRA_INTENT, confirmIntent)
        }

        UpdateInstallReceiver().onReceive(throwingContext { IllegalStateException("binder") }, broadcast)
        val event = received.get() as? InstallCallbackEvent.PendingUserAction
        assertNotNull(event)
        assertEquals(42, event!!.sessionId)
        assertFalse(event.launchedFromReceiver)
        assertEquals(confirmIntent.action, event.confirmIntent?.action)

        val cancelled = CancellationException("cancel")
        try {
            UpdateInstallReceiver().onReceive(throwingContext { cancelled }, broadcast)
            fail("CancellationException deveria ser relançada")
        } catch (caught: CancellationException) {
            assertSame(cancelled, caught)
        }
    }

    @Test(timeout = 30_000)
    fun `SharedPrefsUpdateCheckStore commits critical writes atomically and serializes diagnostic writes under STORE_LOCK`() {
        val tracking = TrackingPrefsContext(app)
        val store = SharedPrefsUpdateCheckStore(tracking)
        val v6 = sampleUpdate(versionCode = 6)

        store.writeCachedUpdate(v6, manifestIssuedAt = 10_000L)
        assertTrue(store.admitManifestIssuedAt(12_000L))
        store.writeLastNotifiedVersionCode(6, manifestIssuedAt = 10_000L)
        store.markNotificationCleared()
        store.writeLastBackgroundDiagnostic("available:6")
        store.commitCheckDone(nowMs)
        store.commitBackgroundSuccess(checkMs = nowMs + 10L, successMs = nowMs + 20L, clearFailure = true)

        assertEquals(0, tracking.applyCalls.get())
        assertEquals(7, tracking.commitCalls.get())
        assertEquals(v6, store.readCachedUpdate())
        assertEquals(12_000L, store.readMaxManifestIssuedAt())
        assertEquals("available:6", store.readLastBackgroundDiagnostic())
        assertEquals(nowMs, store.readLastCheckMs())
        assertEquals(0L, store.readLastFailureMs())
        assertEquals(nowMs + 10L, store.readLastBackgroundCheckMs())
        assertEquals(nowMs + 20L, store.readLastBackgroundSuccessMs())
        assertEquals(0L, store.readLastBackgroundFailureMs())

        // Contenção paralela entre diagnóstico, cache e marca d'água não pode falhar nem corromper estado.
        val start = CountDownLatch(1)
        val failures = Collections.synchronizedList(mutableListOf<Throwable>())
        val threads = (1..4).map { idx ->
            thread(start = true) {
                try {
                    assertTrue(start.await(5, TimeUnit.SECONDS))
                    repeat(25) { step ->
                        store.writeLastBackgroundDiagnostic("diag-$idx-$step")
                        store.admitManifestIssuedAt(12_000L + step.toLong())
                        store.writeCachedUpdate(v6, manifestIssuedAt = 12_000L + step.toLong())
                    }
                } catch (t: Throwable) {
                    failures += t
                }
            }
        }
        start.countDown()
        threads.forEach { it.join(10_000L) }
        assertTrue("sem falhas sob concorrência: $failures", failures.isEmpty())
        assertEquals(12_024L, store.readMaxManifestIssuedAt())
    }

    @Test(timeout = 30_000)
    fun `sessionAbandoner runs outside scopeLock so other threads can acquire scopeLock without deadlock`() {
        val v6 = sampleUpdate(versionCode = 6)
        UpdateRuntime.setAwaitingInstallForTest(v6, sessionId = 501)
        val scopeLockFree = AtomicBoolean(false)
        val abandonedIds = Collections.synchronizedList(mutableListOf<Int>())

        UpdateRuntime.sessionAbandoner = { _, sessionId ->
            abandonedIds += sessionId
            val probeDone = CountDownLatch(1)
            thread(start = true) {
                UpdateRuntime.withScopeLockForTest {
                    scopeLockFree.set(true)
                }
                probeDone.countDown()
            }
            assertTrue(
                "scopeLock não pode estar retido durante sessionAbandoner",
                probeDone.await(3, TimeUnit.SECONDS),
            )
        }

        UpdateRuntime.publishBackgroundNoUpdate(app, readingIssuedAt = 50_000L)
        assertEquals(listOf(501), abandonedIds)
        assertTrue(scopeLockFree.get())
        assertEquals(UpdateCheckState.UpToDate, UpdateRuntime.state.value)
    }

    @Test(timeout = 30_000)
    fun `cancelling install job before session registration clears activeInstallUpdate without touching newer attempt`() {
        val job1Entered = CountDownLatch(1)
        val releaseJob1 = CountDownLatch(1)
        val job1Exited = CountDownLatch(1)

        val (_, v6) = writeCachedApk(6)
        SharedPrefsUpdateCheckStore(app).writeCachedUpdate(v6, manifestIssuedAt = 2_000L)
        UpdateRuntime.setAvailableUpdateForTest(v6)
        UpdateRuntime.apkValidator = { _, _, _ -> ApkValidationResult.Valid }
        UpdateRuntime.apkInstaller = { _, _, _, _, _ ->
            try {
                job1Entered.countDown()
                assertTrue(releaseJob1.await(5, TimeUnit.SECONDS))
                -1
            } finally {
                job1Exited.countDown()
            }
        }
        UpdateRuntime.startUpdate(app, v6)
        assertTrue(job1Entered.await(5, TimeUnit.SECONDS))
        assertEquals(v6, UpdateRuntime.activeInstallUpdateForTest())

        // Cancela antes de registrar sessionId (activeSessionId == -1): finally limpa activeInstallUpdate.
        UpdateRuntime.cancelActiveJobForTest()
        releaseJob1.countDown()
        assertTrue(job1Exited.await(5, TimeUnit.SECONDS))
        UpdateRuntime.awaitIdleForTest()
        assertNull(UpdateRuntime.activeInstallUpdateForTest())

        // Agora valida que um job obsoleto não limpa activeInstallUpdate de uma tentativa substituta mais nova.
        val oldEntered = CountDownLatch(1)
        val releaseOld = CountDownLatch(1)
        val oldExited = CountDownLatch(1)
        val newEntered = CountDownLatch(1)
        val releaseNew = CountDownLatch(1)
        val (_, v7) = writeCachedApk(7)
        val abandoned = Collections.synchronizedList(mutableListOf<Int>())

        UpdateRuntime.apkInstaller = { _, _, _, _, onCreated ->
            try {
                oldEntered.countDown()
                assertTrue(releaseOld.await(5, TimeUnit.SECONDS))
                onCreated(801)
                801
            } finally {
                oldExited.countDown()
            }
        }
        UpdateRuntime.startUpdate(app, v6)
        assertTrue(oldEntered.await(5, TimeUnit.SECONDS))

        UpdateRuntime.resetForTest()
        UpdateRuntime.selfUpdateEnabled = { true }
        UpdateRuntime.configProvider = { testConfig }
        UpdateRuntime.clockMillis = { nowMs }
        UpdateRuntime.canInstallChecker = { true }
        UpdateRuntime.installedVersionCodeProvider = { 5 }
        UpdateRuntime.sessionAbandoner = { _, id -> abandoned += id }
        SharedPrefsUpdateCheckStore(app).writeCachedUpdate(v7, manifestIssuedAt = 3_000L)
        UpdateRuntime.setAvailableUpdateForTest(v7)
        UpdateRuntime.apkValidator = { _, _, _ -> ApkValidationResult.Valid }
        UpdateRuntime.apkInstaller = { _, _, _, _, onCreated ->
            newEntered.countDown()
            assertTrue(releaseNew.await(5, TimeUnit.SECONDS))
            onCreated(802)
            802
        }
        UpdateRuntime.startUpdate(app, v7)
        assertTrue(newEntered.await(5, TimeUnit.SECONDS))
        assertEquals(v7, UpdateRuntime.activeInstallUpdateForTest())

        releaseOld.countDown()
        assertTrue(oldExited.await(5, TimeUnit.SECONDS))
        Thread.sleep(50L)
        assertEquals(v7, UpdateRuntime.activeInstallUpdateForTest())
        assertTrue("sessão obsoleta 801 deve ser abandonada", 801 in abandoned)
        assertFalse("sessão nova 802 não pode ser abandonada", 802 in abandoned)

        releaseNew.countDown()
        UpdateRuntime.awaitIdleForTest()
        assertEquals(UpdateCheckState.AwaitingConfirmation(v7), UpdateRuntime.state.value)
        assertEquals(v7, UpdateRuntime.activeInstallUpdateForTest())

        UpdateInstaller.dispatchInstallEvent(InstallCallbackEvent.Succeeded(802))
        assertEquals(UpdateCheckState.Installed(v7), UpdateRuntime.state.value)
        assertNull(UpdateRuntime.activeInstallUpdateForTest())
    }

    @Test(timeout = 30_000)
    fun `UpdatePresentation guides manual permission path for Rango em Dia and storage cleanup`() {
        val v6 = sampleUpdate(versionCode = 6)

        val expectedPermissionMessage =
            "Não deu certo: não foi possível abrir a tela de permissão. Abra Configurações › Apps › Rango em Dia e ative 'Permitir desta fonte'."
        assertEquals(
            expectedPermissionMessage,
            formatInstallFailureMessage(UpdateFailureReason.PERMISSION_SETTINGS_UNAVAILABLE),
        )
        val permissionView = presentUpdateState(
            UpdateCheckState.InstallFailed(UpdateFailureReason.PERMISSION_SETTINGS_UNAVAILABLE, v6),
            installedVersionName = "0.5.0",
        )
        assertEquals(expectedPermissionMessage, permissionView.statusMessage)
        assertEquals(UpdateStatusTone.RED, permissionView.statusTone)
        assertTrue(permissionView.showCheckButton)
        assertEquals("Tentar de novo", permissionView.checkButtonLabel)

        val expectedStorageMessage =
            "Não deu certo: falta espaço livre no celular. Libere espaço e tente de novo."
        assertEquals(
            expectedStorageMessage,
            formatInstallFailureMessage(UpdateFailureReason.STORAGE_FULL),
        )
        val storageView = presentUpdateState(
            UpdateCheckState.InstallFailed(UpdateFailureReason.STORAGE_FULL, v6),
            installedVersionName = "0.5.0",
        )
        assertEquals(expectedStorageMessage, storageView.statusMessage)
        assertEquals(UpdateStatusTone.RED, storageView.statusTone)
        assertTrue(storageView.showCheckButton)
        assertEquals("Tentar de novo", storageView.checkButtonLabel)
    }
}
