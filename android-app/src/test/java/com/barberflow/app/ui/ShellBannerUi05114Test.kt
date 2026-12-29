package com.barberflow.app.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.instalacao.BateriaScreen
import com.barberflow.app.instalacao.EtapaInstalacao
import com.barberflow.app.instalacao.KEY_PASSO2_FEITO
import com.barberflow.app.instalacao.KEY_PASSO3_FEITO
import com.barberflow.app.instalacao.PREFS_BATERIA
import com.barberflow.app.instalacao.RoboGuiaScreen
import com.barberflow.app.instalacao.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.AppShell
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.licensing.DeviceCode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import kotlin.math.abs

private const val FINAL_BUTTON_LABEL = "Voltar para a Instalação"
private const val TEST_BANNER_TEXT = "Aviso de teste visível"
private const val TEST_BANNER_TAG = "test_feedback_banner_05114"

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class ShellBannerUi05114Test : ClientesHarness() {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val openDbs = mutableListOf<AppDatabase>()
    private var keysDir: File? = null

    @After
    fun tearDown() {
        ActivationRuntime.resetForTest()
        openDbs.forEach { runCatching { it.close() } }
        openDbs.clear()
        keysDir?.deleteRecursively()
        keysDir = null
    }

    private fun openInMemoryDb(): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { openDbs += it }

    private fun awaitCondition(description: String, timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            settle()
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20L)
        }
        settle()
        assertTrue("tempo esgotado ($description); textos=${texts()}", condition())
    }

    private fun aplicarInsetsHorizontais(
        cutoutEsquerdaDp: Int = 0,
        cutoutDireitaDp: Int = 0,
        navEsquerdaDp: Int = 0,
        navDireitaDp: Int = 0,
    ) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        settle()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(
                WindowInsetsCompat.Type.displayCutout(),
                Insets.of((cutoutEsquerdaDp * density).toInt(), 0, (cutoutDireitaDp * density).toInt(), 0),
            )
            .setInsets(
                WindowInsetsCompat.Type.navigationBars(),
                Insets.of((navEsquerdaDp * density).toInt(), 0, (navDireitaDp * density).toInt(), 0),
            )
            .build()
        activity.window.decorView.dispatchApplyWindowInsets(insets.toWindowInsets()!!)
        settle()
    }

    private fun prepareReadyRobot(db: AppDatabase) {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val now = Instant.parse("2026-12-20T12:00:00Z")
        val expiresAt = Instant.parse("2027-12-20T12:00:00Z")
        val tempKeysDir = File(context.cacheDir, "test-keys-05114-${System.nanoTime()}").apply { mkdirs() }
        keysDir = tempKeysDir
        val keys = TestKeys(tempKeysDir)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val activation = ActivationController(
            MemoryActivationStore(),
            keys.verifier,
            { deviceId },
            MemoryClockStore(),
            clock = { now },
        )
        runBlocking {
            activation.initialize()
            assertEquals(ActivationResult.ACTIVATED, activation.activate(keys.paidToken(deviceId, now, expiresAt)))
            db.store().upsertSettings(StoreSettingsEntity(storeName = "Adega Teste"))
        }
        ActivationRuntime.setForTest(activation)

        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
        )
        shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
                applicationInfo = ApplicationInfo().apply {
                    packageName = WHATSAPP_BUSINESS_PACKAGE
                    enabled = true
                }
            },
        )
        MessagingSettings(context).apply {
            operationalEnabled = true
            setListenerConnected(true)
            paused = false
        }
    }

    private fun assertBannerAboveFinalFooter(reserveDp: Float, screenName: String) {
        assertTrue("$screenName: reserva precisa ser > 0.dp; veio ${reserveDp}dp", reserveDp > 0f)
        val buttonNode = clickableWithText(FINAL_BUTTON_LABEL)
        val bannerNode = clickableWithText(TEST_BANNER_TEXT)
        assertTrue(
            "$screenName: banner (${bannerNode.boundsInRoot}) não pode cobrir o botão final (${buttonNode.boundsInRoot})",
            bannerNode.boundsInRoot.bottom <= buttonNode.boundsInRoot.top + 0.5f,
        )
        val gapAboveButtonDp = (buttonNode.boundsInRoot.top - bannerNode.boundsInRoot.bottom) / density
        assertTrue(
            "$screenName: folga acima do botão final deveria ficar perto de 20dp (12dp Box + 8dp banner); veio ${gapAboveButtonDp}dp",
            abs(gapAboveButtonDp - 20f) <= 2f,
        )
    }

    @Test(timeout = 30_000)
    fun `BateriaScreen publishes bottom footer reserve, clears when hidden and resets onDispose`() {
        context.getSharedPreferences(PREFS_BATERIA, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PASSO2_FEITO, true)
            .putBoolean(KEY_PASSO3_FEITO, true)
            .commit()
        val powerManager = context.getSystemService(PowerManager::class.java)
        shadowOf(powerManager).setIgnoringBatteryOptimizations(context.packageName, true)

        val reserve = mutableStateOf(0.dp)
        val showScreen = mutableStateOf(true)
        val etapas = mutableStateOf<List<EtapaInstalacao>?>(emptyList())

        mostrar {
            Box(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalFeedbackBottomReserve provides reserve) {
                    if (showScreen.value) {
                        BateriaScreen(
                            onBack = {},
                            etapasPendentes = etapas.value,
                        )
                    }
                }
                FeedbackBanner(
                    message = TEST_BANNER_TEXT,
                    kind = FeedbackKind.WARNING,
                    onDismiss = {},
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .imePadding()
                        .padding(start = 24.dp, end = 24.dp, bottom = 16.dp + reserve.value),
                )
            }
        }
        repeat(2) { settle() }
        assertBannerAboveFinalFooter(reserve.value.value, "BateriaScreen")

        etapas.value = null
        repeat(2) { settle() }
        assertEquals("BateriaScreen sem rodapé precisa publicar 0.dp", 0.dp, reserve.value)

        etapas.value = emptyList()
        repeat(2) { settle() }
        assertTrue("BateriaScreen com rodapé restaurado precisa voltar a > 0.dp", reserve.value > 0.dp)

        showScreen.value = false
        repeat(2) { settle() }
        assertEquals("BateriaScreen deve zerar reserva no onDispose", 0.dp, reserve.value)
    }

    @Test(timeout = 30_000)
    fun `RoboGuiaScreen publishes bottom footer reserve, clears when hidden and resets onDispose`() {
        val roboDb = openInMemoryDb()
        prepareReadyRobot(roboDb)
        val reserve = mutableStateOf(0.dp)
        val showScreen = mutableStateOf(true)
        val etapas = mutableStateOf<List<EtapaInstalacao>?>(emptyList())

        mostrar {
            Box(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalFeedbackBottomReserve provides reserve) {
                    if (showScreen.value) {
                        RoboGuiaScreen(
                            db = roboDb,
                            onBack = {},
                            onCadastrarLoja = {},
                            etapasPendentes = etapas.value,
                        )
                    }
                }
                FeedbackBanner(
                    message = TEST_BANNER_TEXT,
                    kind = FeedbackKind.WARNING,
                    onDismiss = {},
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .imePadding()
                        .padding(start = 24.dp, end = 24.dp, bottom = 16.dp + reserve.value),
                )
            }
        }

        awaitCondition("RoboGuiaScreen pronto não publicou reserva > 0.dp; atual=${reserve.value}") {
            reserve.value > 0.dp && nodeWithTextOrNull(FINAL_BUTTON_LABEL) != null
        }
        repeat(2) { settle() }
        assertBannerAboveFinalFooter(reserve.value.value, "RoboGuiaScreen")

        etapas.value = null
        repeat(2) { settle() }
        assertEquals("RoboGuiaScreen sem rodapé precisa publicar 0.dp", 0.dp, reserve.value)

        etapas.value = emptyList()
        repeat(2) { settle() }
        awaitCondition("RoboGuiaScreen com rodapé restaurado não voltou a > 0.dp") {
            reserve.value > 0.dp
        }

        showScreen.value = false
        repeat(2) { settle() }
        assertEquals("RoboGuiaScreen deve zerar reserva no onDispose", 0.dp, reserve.value)
    }

    @Test
    fun `FeedbackBanner exposes Fechar aviso click label, preserves liveRegion and dismisses once`() {
        for (kind in FeedbackKind.entries) {
            var dismissals = 0
            mostrar {
                FeedbackBanner(
                    message = TEST_BANNER_TEXT,
                    kind = kind,
                    onDismiss = { dismissals++ },
                    modifier = Modifier.semantics { testTag = TEST_BANNER_TAG },
                )
            }
            val banner = allNodes().firstOrNull {
                it.config.getOrNull(SemanticsProperties.TestTag) == TEST_BANNER_TAG
            } ?: error("FeedbackBanner ($kind) com testTag '$TEST_BANNER_TAG' não encontrado")
            val expectedRegion = if (kind == FeedbackKind.ERROR) LiveRegionMode.Assertive else LiveRegionMode.Polite
            assertTrue("FeedbackBanner $kind precisa de altura >= 48dp; veio ${banner.heightDp()}dp", banner.heightDp() >= 47.5f)
            assertEquals("FeedbackBanner $kind deve preservar Role.Button", Role.Button, banner.role())
            assertEquals(
                "FeedbackBanner $kind deve preservar liveRegion=$expectedRegion",
                expectedRegion,
                banner.config.getOrNull(SemanticsProperties.LiveRegion),
            )
            val onClick = requireNotNull(banner.config.getOrNull(SemanticsActions.OnClick)) {
                "FeedbackBanner $kind deve expor SemanticsActions.OnClick"
            }
            assertEquals("Fechar aviso", onClick.label)
            assertTrue(
                "FeedbackBanner $kind não deve expor contentDescription redundante (ícone Close decorativo)",
                descriptions().isEmpty(),
            )
            assertEquals(
                "FeedbackBanner $kind deve expor exatamente 1 nó clicável",
                1,
                allNodes().count { it.config.contains(SemanticsActions.OnClick) },
            )
            assertTrue("ação Fechar aviso precisa ser aceita", onClick.action?.invoke() == true)
            settle()
            assertEquals("FeedbackBanner $kind deve chamar onDismiss exatamente 1x", 1, dismissals)
            fechaHarness()
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
    fun `AppShell subtracts horizontal cutout and navigation insets so Clientes fits at 320dp 2x`() {
        mostrar(fontScale = 2.0f) {
            AppShell(
                state = AppNavigationState(destination = Destination.Tab(MainTab.CLIENTES)),
                onStateChange = {},
            ) {
                Box(Modifier.fillMaxSize())
            }
        }
        val sizeSemInsets = layoutMedido(textoSolto(MainTab.CLIENTES.label)).layoutInput.style.fontSize.value
        val rootBounds = roots().first().boundsInRoot

        fun assertTabsFitInSafeBounds(leftInsetDp: Int, rightInsetDp: Int, caso: String): Float {
            val leftPx = leftInsetDp * density
            val rightPx = rightInsetDp * density
            val tamanhos = MainTab.entries.map { tab ->
                val clickable = clickableWithText(tab.label)
                val b = clickable.boundsInRoot
                assertTrue("$caso: '${tab.label}' invadiu margem esquerda ($b; livre >= $leftPx)", b.left >= leftPx - 0.5f)
                assertTrue(
                    "$caso: '${tab.label}' invadiu margem direita ($b; livre <= ${rootBounds.right - rightPx})",
                    b.right <= rootBounds.right - rightPx + 0.5f,
                )
                val textNode = textoSolto(tab.label)
                val layout = layoutMedido(textNode)
                assertEquals("$caso: '${tab.label}' deve caber em 1 linha", 1, layout.lineCount)
                assertFalse("$caso: '${tab.label}' não pode ter reticências", layout.isLineEllipsized(0))
                assertEquals("$caso: '${tab.label}' inteiro na linha 0", tab.label.length, layout.getLineEnd(0))
                assertFalse("$caso: '${tab.label}' não pode transbordar altura", layout.didOverflowHeight)
                val maiorLinha = layout.getLineRight(0) - layout.getLineLeft(0)
                val larguraCaixa = minOf(layout.size.width, textNode.size.width)
                assertTrue(
                    "$caso: '${tab.label}' estourou largura (maiorLinha=$maiorLinha, caixa=$larguraCaixa)",
                    maiorLinha <= larguraCaixa + 1f,
                )
                layout.layoutInput.style.fontSize.value
            }
            assertEquals("$caso: todas as abas devem usar o mesmo fontSize ($tamanhos)", 1, tamanhos.toSet().size)
            return tamanhos.first()
        }

        aplicarInsetsHorizontais(cutoutEsquerdaDp = 40, navDireitaDp = 48)
        val sizeComInsets = assertTabsFitInSafeBounds(leftInsetDp = 40, rightInsetDp = 48, caso = "cutout 40 + nav 48")
        assertTrue(
            "tamanhoRotulo precisa reduzir com insets horizontais (antes=$sizeSemInsets, comInsets=$sizeComInsets)",
            sizeComInsets < sizeSemInsets,
        )

        aplicarInsetsHorizontais(navEsquerdaDp = 48, cutoutDireitaDp = 40)
        assertTabsFitInSafeBounds(leftInsetDp = 48, rightInsetDp = 40, caso = "nav 48 + cutout 40")
    }
}
