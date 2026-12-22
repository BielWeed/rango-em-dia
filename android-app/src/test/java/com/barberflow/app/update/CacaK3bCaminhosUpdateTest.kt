package com.barberflow.app.update

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

/**
 * Caça K3b, os dois caminhos de ponta a ponta (21/12/2026): o VIGIA (`UpdateBackgroundCheck.runIfDue`) e a ABERTURA do app
 * (`UpdateRuntime.runStartupTasks`) passam o carimbo `issuedAt` do manifesto que leram até o descarte da oferta.
 *
 * A lacuna que o Barber Flow deixou: o `CacaK3bUpdateTest` prova a regra chamando `publishBackgroundNoUpdate(readingIssuedAt = ...)`
 * direto, e os dois testes que passam por estes caminhos só leem um manifesto MAIS VELHO. Só que "mais velho" também é o que acontece
 * quando o caminho esquece de passar o carimbo (leitura sem carimbo, 0, nunca prova nada contra oferta carimbada): tirar a passagem
 * do carimbo do vigia ou da abertura não derrubava nenhum teste, e a leitura MAIS NOVA, que deve retirar a oferta, deixaria de retirar.
 *
 * Cada caminho tem aqui os dois lados: a leitura de um CDN atrasado (carimbo menor que o da oferta) NÃO retira a oferta, não apaga o
 * APK conferido nem o cache nem abandona a sessão do instalador; a leitura igual ou mais nova RETIRA tudo isso.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CacaK3bCaminhosUpdateTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val prefs get() = app.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE)
    private val store: SharedPrefsUpdateCheckStore get() = SharedPrefsUpdateCheckStore(app)
    private val nowMs = 1_800_000_000_000L
    private val installed = 5
    private val abandoned = mutableListOf<Int>()
    private val config = UpdateConfiguration(
        manifestUrl = "https://updates.example.test/manifest.json",
        publicKey = java.util.Base64.getEncoder().encodeToString(
            java.security.KeyPairGenerator.getInstance("EC")
                .apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }
                .generateKeyPair().public.encoded,
        ),
    )

    @Before fun setUp() {
        UpdateRuntime.resetForTest()
        UpdateBackgroundCheck.resetForTest()
        abandoned.clear()
        UpdateCleanup.updatesDir(app).deleteRecursively()
        prefs.edit().clear().commit()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        UpdateRuntime.selfUpdateEnabled = { true }
        UpdateRuntime.configProvider = { config }
        UpdateRuntime.clockMillis = { nowMs }
        UpdateRuntime.installedVersionCodeProvider = { installed }
        UpdateRuntime.canInstallChecker = { true }
        UpdateRuntime.apkValidator = { _, _, _ -> ApkValidationResult.Valid }
        UpdateRuntime.sessionAbandoner = { _, id -> abandoned += id }
        UpdateBackgroundCheck.alarmBackground = { it.run() }
        UpdateRuntime.ensureStartupCleanup(app)
    }

    @After fun tearDown() {
        UpdateBackgroundCheck.resetForTest()
        UpdateRuntime.resetForTest()
        UpdateCleanup.updatesDir(app).deleteRecursively()
        prefs.edit().clear().commit()
    }

    private fun apkOnDisk(versionCode: Int): Pair<File, String> {
        val content = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2)
        val file = File(UpdateCleanup.updatesDir(app).apply { mkdirs() }, "$versionCode.apk").apply { writeBytes(content) }
        return file to MessageDigest.getInstance("SHA-256").digest(content).toLowerHex()
    }

    /** A 6 foi anunciada por um manifesto assinado em [issuedAt] e baixada e conferida: oferta na tela, no cache (com o carimbo) e o APK no disco. */
    private fun offerStamped(issuedAt: Long): Pair<VerifiedUpdate, File> {
        val (apk, sha) = apkOnDisk(6)
        val offered = VerifiedUpdate(
            versionCode = 6,
            versionName = "0.6.6",
            downloadUrl = "https://updates.example.test/v6.apk",
            sha256 = sha,
            expiresAt = nowMs + 86_400_000L,
        )
        store.writeCachedUpdate(offered, issuedAt)
        UpdateRuntime.setAvailableUpdateForTest(offered)
        return offered to apk
    }

    private fun assertOfferIntact(offered: VerifiedUpdate, apk: File, state: UpdateCheckState = UpdateCheckState.Available(offered)) {
        assertEquals(state, UpdateRuntime.state.value)
        assertEquals("a oferta segue na tela", offered, UpdateRuntime.availableBannerUpdate.value)
        assertEquals("o cache segue", offered, store.readCachedUpdate())
        assertEquals("o carimbo da oferta segue no cache", 2_000L, store.readCachedOfferIssuedAt(6))
        assertTrue("o APK conferido segue no disco", apk.exists())
        assertTrue("nenhuma sessao do instalador foi abandonada", abandoned.isEmpty())
    }

    private fun assertWithdrawn(apk: File) {
        assertEquals(UpdateCheckState.UpToDate, UpdateRuntime.state.value)
        assertNull("a oferta sai da tela", UpdateRuntime.availableBannerUpdate.value)
        assertNull("o cache da oferta sai", store.readCachedUpdate())
        assertFalse("o APK sai do disco", apk.exists())
    }

    /** O vigia consulta o canal e lê um manifesto SEM versão nova assinado em [stamp]. */
    private fun watchdogReads(stamp: Long) {
        UpdateBackgroundCheck.manifestReader = { _, _, _ -> ManifestReading(null, stamp) }
        UpdateBackgroundCheck.runIfDue(app)
    }

    /** A abertura do app consulta o canal e lê um manifesto SEM versão nova assinado em [stamp]. */
    private fun openingReads(stamp: Long) = runBlocking {
        UpdateRuntime.manifestReader = { ManifestReading(null, stamp) }
        UpdateRuntime.runStartupTasks(app)
    }

    // ---------- o vigia ----------

    @Test fun `caca K3b paths - the watchdog reads a lagging CDN older than the offer - nothing is withdrawn`() {
        val (offered, apk) = offerStamped(issuedAt = 2_000L)
        watchdogReads(stamp = 1_000L)
        assertOfferIntact(offered, apk)
    }

    @Test fun `caca K3b paths - the watchdog reads a lagging CDN while the system dialog is open - the session is not abandoned`() {
        val (offered, apk) = offerStamped(issuedAt = 2_000L)
        UpdateRuntime.setAwaitingInstallForTest(offered, sessionId = 60)
        watchdogReads(stamp = 1_000L)
        assertOfferIntact(offered, apk, UpdateCheckState.AwaitingConfirmation(offered))
    }

    @Test fun `caca K3b paths - the watchdog reads a manifest newer than the offer - the offer, the cache and the apk go`() {
        val (_, apk) = offerStamped(issuedAt = 2_000L)
        watchdogReads(stamp = 3_000L)
        assertWithdrawn(apk)
    }

    @Test fun `caca K3b paths - the watchdog reads a manifest signed at the same instant as the offer - it withdraws it`() {
        val (_, apk) = offerStamped(issuedAt = 2_000L)
        watchdogReads(stamp = 2_000L)
        assertWithdrawn(apk)
    }

    @Test fun `caca K3b paths - the watchdog reads a newer manifest while the system dialog is open - the session is abandoned`() {
        val (offered, apk) = offerStamped(issuedAt = 2_000L)
        UpdateRuntime.setAwaitingInstallForTest(offered, sessionId = 60)
        watchdogReads(stamp = 3_000L)
        assertWithdrawn(apk)
        assertEquals("a sessao do dialogo e abandonada", listOf(60), abandoned)
    }

    @Test fun `caca K3b paths - the watchdog sees the lagging CDN first and the real withdrawal an hour later - only the second one withdraws`() {
        val (offered, apk) = offerStamped(issuedAt = 2_000L)
        watchdogReads(stamp = 1_000L)
        assertOfferIntact(offered, apk)

        UpdateRuntime.clockMillis = { nowMs + 2 * 3_600_000L } // passou a janela de 1 h do vigia
        watchdogReads(stamp = 3_000L)
        assertWithdrawn(apk)
    }

    // ---------- a abertura do app ----------

    @Test fun `caca K3b paths - the open-app check reads a lagging CDN older than the offer - nothing is withdrawn`() {
        val (offered, apk) = offerStamped(issuedAt = 2_000L)
        openingReads(stamp = 1_000L)
        assertOfferIntact(offered, apk)
    }

    @Test fun `caca K3b paths - the open-app check reads a lagging CDN while the system dialog is open - the session is not abandoned`() {
        val (offered, apk) = offerStamped(issuedAt = 2_000L)
        UpdateRuntime.setAwaitingInstallForTest(offered, sessionId = 60)
        openingReads(stamp = 1_000L)
        assertOfferIntact(offered, apk, UpdateCheckState.AwaitingConfirmation(offered))
    }

    @Test fun `caca K3b paths - the open-app check reads a manifest newer than the offer - the offer, the cache and the apk go`() {
        val (_, apk) = offerStamped(issuedAt = 2_000L)
        openingReads(stamp = 3_000L)
        assertWithdrawn(apk)
    }

    @Test fun `caca K3b paths - the open-app check reads a manifest signed at the same instant as the offer - it withdraws it`() {
        val (_, apk) = offerStamped(issuedAt = 2_000L)
        openingReads(stamp = 2_000L)
        assertWithdrawn(apk)
    }

    @Test fun `caca K3b paths - the open-app check reads a newer manifest while the system dialog is open - the session is abandoned`() {
        val (offered, apk) = offerStamped(issuedAt = 2_000L)
        UpdateRuntime.setAwaitingInstallForTest(offered, sessionId = 60)
        openingReads(stamp = 3_000L)
        assertWithdrawn(apk)
        assertEquals("a sessao do dialogo e abandonada", listOf(60), abandoned)
    }

    @Test fun `caca K3b paths - the open-app check sees the lagging CDN first and the real withdrawal an hour later - only the second one withdraws`() {
        val (offered, apk) = offerStamped(issuedAt = 2_000L)
        openingReads(stamp = 1_000L)
        assertOfferIntact(offered, apk)

        UpdateRuntime.clockMillis = { nowMs + 2 * 3_600_000L } // passou a janela de 1 h da abertura
        openingReads(stamp = 3_000L)
        assertWithdrawn(apk)
    }
}
