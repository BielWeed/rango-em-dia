package com.barberflow.app.activation

import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.BuildConfig
import com.barberflow.app.licensing.LicenseVerifier
import com.barberflow.licensing.DeviceCode
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ActivationRuntimeTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var keys: TestKeys

    @Before fun setUp() {
        ActivationRuntime.resetForTest()
        keys = TestKeys(temporary.newFolder("vault"))
        setAndroidId("0123456789abcdef")
    }

    private fun setAndroidId(value: String?) {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, value)
    }

    // ---- o gate nunca lança (E8) ----

    @Test fun get_returnsSameInstance_andUsesRealDeviceCode() = runBlocking {
        val first = ActivationRuntime.get(context)
        assertTrue(first === ActivationRuntime.get(context))
        first.initialize()
        val expected = DeviceCode.format(DeviceCode.deviceIdFor("0123456789abcdef", context.packageName))
        assertEquals(expected, first.view().deviceCode)
    }

    @Test fun get_withBrokenAndroidId_isLockedWithNoDeviceId() = runBlocking {
        for (bad in listOf(null, "", "   ", "9774d56d682e549c", "0000000000000000")) {
            ActivationRuntime.resetForTest()
            setAndroidId(bad)
            val c = ActivationRuntime.get(context)
            c.initialize()
            assertEquals(bad.toString(), ActivationProblem.NO_DEVICE_ID, c.view().problem)
            assertNull(c.view().deviceCode)
            assertFalse(c.view().automationAllowed)
            assertEquals(ActivationResult.NO_DEVICE_ID, c.activate("qualquer coisa"))
        }
    }

    @Test fun get_whenStorageDirectoryThrows_returnsLockedController_andRecoversLater() = runBlocking {
        var broken = true
        val hostile = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File {
                if (broken) throw IllegalStateException("sem armazenamento")
                return super.getNoBackupFilesDir()
            }
        }
        val c = ActivationRuntime.get(hostile) // nunca lança
        c.initialize()
        assertFalse(c.view().automationAllowed)
        assertEquals(ActivationProblem.STORAGE, c.view().problem)
        broken = false
        c.initialize() // tenta de novo enquanto STORAGE
        assertNull(c.view().problem)
    }

    @Test fun get_usesBundledSaleKeys_notTestKeys() = runBlocking {
        // Token válido, mas de um kid que não está em licensing-keys.json: recusado.
        val c = ActivationRuntime.get(context)
        c.initialize()
        val id = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        assertEquals(ActivationResult.INVALID_CODE, c.activate(keys.issuer().issue(id)))
        assertFalse(c.view().automationAllowed)
        // e o APK carrega a chave de venda, nunca a de teste antiga
        assertTrue(BuildConfig.LICENSE_KEYS_JSON.contains("af-venda-2026-12"))
        assertFalse(BuildConfig.LICENSE_KEYS_JSON.contains("bf-teste-2026-09-a"))
        assertFalse(BuildConfig.LICENSE_KEYS_JSON.contains("bf-dev"))
    }

    @Test fun publicKeys_carriesTheBundledSaleKeyAsP256() {
        // A chave de venda embutida no APK chega ao verificador como chave EC P-256 carregada.
        val loaded = ActivationRuntime.publicKeys()
        assertEquals(setOf("af-venda-2026-12"), loaded.keys)
        val key = loaded.getValue("af-venda-2026-12") as java.security.interfaces.ECPublicKey
        assertEquals(256, key.params.order.bitLength())
        assertEquals(256, key.params.curve.field.fieldSize)
    }

    @Test fun barberFlowSaleKeyIsNotAccepted() = runBlocking {
        assertFalse(BuildConfig.LICENSE_KEYS_JSON.contains("bf-venda-2026-12"))
        val barberFlowKeys = TestKeys(temporary.newFolder("bf"), kid = "bf-venda-2026-12")
        val c = ActivationRuntime.get(context)
        c.initialize()
        val id = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        assertEquals(ActivationResult.INVALID_CODE, c.activate(barberFlowKeys.issuer().issue(id)))
        assertFalse(c.view().automationAllowed)
    }

    @Test fun bundledSaleKey_verifiesCodeIssuedByTheRealSaleTool() = runBlocking {
        // Ponta a ponta: código emitido em 17/12/2026 pela ferramenta real (`gerar`, chave af-venda-2026-12) para um
        // aparelho IMPOSSÍVEL: deviceIdFor("0123456789abcdef", "teste:nenhum-app-instalavel"). ":" não vale em nome
        // de pacote Android, então nenhum app instalado chega a esse id e o código não ativa nada de verdade. Só prova
        // que a chave pública embutida no APK é o par da chave de venda guardada no cofre do dono.
        val impossible = DeviceCode.deviceIdFor("0123456789abcdef", "teste:nenhum-app-instalavel")
        val verified = LicenseVerifier(ActivationRuntime.publicKeys())
            .verify(REAL_TOOL_CODE_FOR_IMPOSSIBLE_DEVICE, impossible, impossible, Instant.now())
        assertNotNull(verified)
        // e o mesmo código NÃO ativa o Adega Flow neste aparelho (mesmo ANDROID_ID, pacote real).
        val c = ActivationRuntime.get(context)
        c.initialize()
        assertTrue(c.activate(REAL_TOOL_CODE_FOR_IMPOSSIBLE_DEVICE) != ActivationResult.ACTIVATED)
        assertFalse(c.view().automationAllowed)
    }

    private companion object {
        const val REAL_TOOL_CODE_FOR_IMPOSSIBLE_DEVICE: String =
            "eyJhbGciOiJFUzI1NiIsInR5cCI6IkpXVCIsImtpZCI6ImFmLXZlbmRhLTIwMjYtMTIifQ.eyJ2ZXJzaW9uIjoxLCJsaWNlb" +
            "nNlSWQiOiIwZWU4MDA4NC1hNzM5LTQwMTAtOWFkMC01NzI3ZmZlMGI3ZTciLCJidXNpbmVzc0lkIjoiM2M5ZTZkYmQtOTI1Z" +
            "i04YmY4LTk0ZjYtMDAzYTRkN2UzMTNhIiwiZGV2aWNlSWQiOiIzYzllNmRiZC05MjVmLThiZjgtOTRmNi0wMDNhNGQ3ZTMxM" +
            "2EiLCJwbGFuIjoibGlmZXRpbWUiLCJzdGF0dXMiOiJhY3RpdmUiLCJpc3N1ZWRBdCI6IjIwMjYtMTItMTdUMTc6MDg6MDAuM" +
            "Dk4OTU1NzAwWiIsImV4cGlyZXNBdCI6bnVsbH0.oIkXFS-Xouw_as0KtvhaTREqDe0TSIKhwwm91A2MOOKQ6TPXfcRq0v_bl" +
            "kTb4e8w6ZQdIZJyZXqTT-M7nmIA4w"
    }

    @Test fun publicKeys_brokenInputIsEmptyNeverThrows() {
        assertTrue(ActivationRuntime.publicKeys("").isEmpty())
        assertTrue(ActivationRuntime.publicKeys("{}").isEmpty())
        assertTrue(ActivationRuntime.publicKeys("nao e json").isEmpty())
        assertTrue(ActivationRuntime.publicKeys("""{"kid":"AAAA"}""").isEmpty())
    }

    // ---- ponta a ponta com o arquivo real ----

    @Test fun fileBacked_activationSurvivesRestart() = runBlocking {
        val id = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val first = ActivationRuntime.newController(context, keys.verifier)
        first.initialize()
        assertEquals(ActivationResult.ACTIVATED, first.activate(keys.issuer().issue(id)))
        assertTrue(File(context.noBackupFilesDir, "activation.v1").isFile)

        val restarted = ActivationRuntime.newController(context, keys.verifier)
        restarted.initialize()
        assertTrue(restarted.view().automationAllowed)
    }

    @Test fun fileBacked_corruptedOrEmptyOrHugeFile_isLockedAndReactivable() = runBlocking {
        val id = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val target = File(context.noBackupFilesDir, "activation.v1")
        val bad = listOf(
            "lixo" to "isto não é um código".toByteArray(),
            "vazio" to ByteArray(0),
            "17 KiB" to ByteArray(17 * 1024) { 'A'.code.toByte() },
            "binário" to byteArrayOf(0, -1, -2, 0x7f, 0xC3.toByte()),
        )
        for ((name, bytes) in bad) {
            target.parentFile!!.mkdirs()
            target.writeBytes(bytes)
            val c = ActivationRuntime.newController(context, keys.verifier)
            c.initialize() // não lança
            assertFalse(name, c.view().automationAllowed)
            assertTrue(name, c.view().problem != null)
            assertEquals(name, ActivationResult.ACTIVATED, c.activate(keys.issuer().issue(id)))
            assertTrue(name, c.view().automationAllowed)
            val restarted = ActivationRuntime.newController(context, keys.verifier)
            restarted.initialize()
            assertTrue(name, restarted.view().automationAllowed)
        }
    }

    @Test fun fileBacked_tokenOfAnotherDevice_neverStored() = runBlocking {
        val other = DeviceCode.deviceIdFor("fedcba9876543210", context.packageName)
        val c = ActivationRuntime.newController(context, keys.verifier)
        c.initialize()
        assertEquals(ActivationResult.WRONG_DEVICE, c.activate(keys.issuer().issue(other)))
        assertFalse(File(context.noBackupFilesDir, "activation.v1").exists())
    }

    @Test fun emptyVerifier_locksEverything() = runBlocking {
        val id = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val c = ActivationRuntime.newController(context, LicenseVerifier(emptyMap()))
        c.initialize()
        assertEquals(ActivationResult.INVALID_CODE, c.activate(keys.issuer().issue(id)))
    }

    @Test fun deviceId_whenInitiallyNull_isRetriedLaterAndCachedOnceAvailable() = runBlocking {
        setAndroidId(null)
        val c = ActivationRuntime.newController(context, keys.verifier)
        c.initialize()
        assertEquals(ActivationProblem.NO_DEVICE_ID, c.view().problem)
        assertNull(c.view().deviceCode)
        assertEquals(ActivationResult.NO_DEVICE_ID, c.activate("qualquer coisa"))

        // Assim que ANDROID_ID fica disponível, a próxima leitura recupera sem guardar null para sempre.
        setAndroidId("0123456789abcdef")
        val expectedId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        assertNull(c.view().problem)
        assertEquals(DeviceCode.format(expectedId), c.view().deviceCode)
        assertEquals(ActivationResult.ACTIVATED, c.activate(keys.issuer().issue(expectedId)))
        assertTrue(c.view().automationAllowed)

        // Depois de lido com sucesso, o valor não-nulo continua em cache no processo.
        setAndroidId(null)
        assertEquals(DeviceCode.format(expectedId), c.view().deviceCode)
        assertTrue(c.view().automationAllowed)
    }

    // ---- teste grátis ponta a ponta com os arquivos reais (emenda 4) ----

    private val trialStart = java.time.Instant.parse("2026-12-19T12:00:00Z")

    @Test fun fileBacked_trial_savesClockInItsOwnFile_andSurvivesRestartAndDeactivate(): Unit = runBlocking {
        val id = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        var now = trialStart
        val first = ActivationRuntime.newController(context, keys.verifier) { now }
        first.initialize()
        val expires = trialStart.plus(java.time.Duration.ofDays(7))
        assertEquals(ActivationResult.ACTIVATED, first.activate(keys.trialToken(id, trialStart, expires)))
        val clockFile = File(context.noBackupFilesDir, "activation-clock.v1")
        assertTrue("o relógio do teste mora em arquivo próprio", clockFile.isFile)
        assertTrue(File(context.noBackupFilesDir, "activation.v1").isFile)

        now = expires.plus(java.time.Duration.ofHours(1))
        assertFalse(first.view().automationAllowed)
        first.checkpointClock()
        now = trialStart.plus(java.time.Duration.ofDays(1)) // relógio atrasado + processo novo
        val restarted = ActivationRuntime.newController(context, keys.verifier) { now }
        restarted.initialize()
        assertFalse(restarted.view().automationAllowed)
        assertEquals(ActivationProblem.TRIAL_EXPIRED, restarted.view().problem)

        restarted.deactivate()
        assertFalse(File(context.noBackupFilesDir, "activation.v1").exists())
        assertTrue("apagar o código não apaga o relógio", clockFile.isFile)
    }

    @Test fun fileBacked_permanent_neverCreatesNorReadsTheClockFile(): Unit = runBlocking {
        val id = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val clockFile = File(context.noBackupFilesDir, "activation-clock.v1")
        clockFile.parentFile!!.mkdirs()
        clockFile.deleteRecursively()
        val first = ActivationRuntime.newController(context, keys.verifier)
        first.initialize()
        assertEquals(ActivationResult.ACTIVATED, first.activate(keys.issuer().issue(id)))
        first.checkpointClock()
        assertFalse("permanente não grava relógio nenhum", clockFile.exists())

        // E um arquivo de relógio estragado ou absurdo não toca no permanente.
        val hostile = listOf(
            "lixo" to "isto não é um instante".toByteArray(),
            "2099" to "4070908800000".toByteArray(),
            "vazio" to ByteArray(0),
        )
        for ((name, bytes) in hostile) {
            clockFile.writeBytes(bytes)
            val restarted = ActivationRuntime.newController(context, keys.verifier)
            restarted.initialize()
            assertTrue(name, restarted.view().automationAllowed)
        }
        clockFile.delete()
        // pasta no lugar do arquivo do relógio
        clockFile.mkdirs()
        val restarted = ActivationRuntime.newController(context, keys.verifier)
        restarted.initialize()
        assertTrue("pasta no lugar do relógio", restarted.view().automationAllowed)
        clockFile.delete()
        Unit
    }

    @Test fun fileBacked_permanentOverTrial_replacesTheFile_andTheRobotComesBack(): Unit = runBlocking {
        val id = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        var now = trialStart
        val c = ActivationRuntime.newController(context, keys.verifier) { now }
        c.initialize()
        val expires = trialStart.plus(java.time.Duration.ofDays(7))
        val trialCode = keys.trialToken(id, trialStart, expires)
        assertEquals(ActivationResult.ACTIVATED, c.activate(trialCode))
        now = expires.plus(java.time.Duration.ofDays(3))
        assertFalse(c.view().automationAllowed)
        val forever = keys.issuer().issue(id)
        assertEquals(ActivationResult.ACTIVATED, c.activate(forever))
        assertEquals(forever, File(context.noBackupFilesDir, "activation.v1").readText())
        assertTrue(c.view().automationAllowed)
        Unit
    }

    @Test fun fileBacked_defaultRuntimeFollowsPlayDistributionFlagForReviewCode(): Unit = runBlocking {
        val now = trialStart
        val issued = keys.issuer(issuedAt = now).issuePaid(DeviceCode.REVIEW_DEVICE_ID, 12)
        val c = ActivationRuntime.newController(context, keys.verifier) { now }
        c.initialize()
        val result = c.activate(issued.token)
        if (BuildConfig.PLAY_DISTRIBUTION) {
            assertEquals(ActivationResult.ACTIVATED, result)
            assertTrue(c.view().paidActive)
            assertTrue(File(context.noBackupFilesDir, "activation.v1").isFile)
        } else {
            assertEquals(ActivationResult.WRONG_DEVICE, result)
            assertFalse(c.view().automationAllowed)
            assertFalse(File(context.noBackupFilesDir, "activation.v1").exists())
        }
        Unit
    }

    @Test fun fileBacked_reviewCodeOnPlay_survivesRestart_expires_andIsRejectedByApk(): Unit = runBlocking {
        var now = trialStart
        val issued = keys.issuer(issuedAt = now).issuePaid(DeviceCode.REVIEW_DEVICE_ID, 12)
        val first = ActivationRuntime.newController(context, keys.verifier, acceptReviewCode = true) { now }
        first.initialize()
        assertEquals(ActivationResult.ACTIVATED, first.activate(issued.token))
        assertTrue(File(context.noBackupFilesDir, "activation.v1").isFile)
        assertTrue(File(context.noBackupFilesDir, "activation-clock.v1").isFile)

        val reopenedPlay = ActivationRuntime.newController(context, keys.verifier, acceptReviewCode = true) { now }
        reopenedPlay.initialize()
        assertTrue(reopenedPlay.view().automationAllowed)
        assertTrue(reopenedPlay.view().paidActive)
        assertEquals(issued.expiresAt, reopenedPlay.view().expiresAt)

        val reopenedApk = ActivationRuntime.newController(context, keys.verifier, acceptReviewCode = false) { now }
        reopenedApk.initialize()
        assertFalse(reopenedApk.view().automationAllowed)
        assertEquals(ActivationProblem.WRONG_DEVICE, reopenedApk.view().problem)

        now = issued.expiresAt
        assertFalse(reopenedPlay.view().automationAllowed)
        assertEquals(ActivationProblem.PAID_EXPIRED, reopenedPlay.view().problem)
        Unit
    }
}
