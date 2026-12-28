package com.barberflow.app.activation

import android.content.Context
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.licensing.DeviceCode
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class ActivationPanelUx05100Test {
    @get:Rule
    val temporary = TemporaryFolder()

    private val t0 = Instant.parse("2026-12-20T12:00:00Z")
    private val otherDevice = UUID.fromString("22222222-2222-4222-8222-222222222222")
    private lateinit var keys: TestKeys
    private var controller: ActivityController<ActivationPanelTestActivity>? = null
    private var now: Instant = t0
    private var uptimeMs: Long = 10_000L

    @Before
    fun setUp() {
        ActivationRuntime.resetForTest()
        ActivationUiAttemptState.resetForTest()
        ActivationPanelTestActivity.playDistribution = false
        keys = TestKeys(File(temporary.root, "keys").apply { mkdirs() })
        now = t0
        uptimeMs = 10_000L
    }

    @After
    fun tearDown() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        controller = null
        ActivationPanelTestActivity.playDistribution = false
        ActivationUiAttemptState.resetForTest()
        ActivationRuntime.resetForTest()
    }

    private fun launchPanel(): ActivationPanelTestActivity {
        val started = Robolectric.buildActivity(ActivationPanelTestActivity::class.java).setup()
        controller = started
        settle()
        return started.get()
    }

    private fun settle() {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            flushPendingLayout()
        }
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun flushPendingLayout() {
        val activity = controller?.get() ?: return
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        windows.filter { it.isAttachedToWindow }.mapNotNull { findRoot(it) }.forEach { it.measureAndLayoutForTest() }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun findRoot(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findRoot(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    @OptIn(InternalComposeUiApi::class)
    private fun roots(activity: ComponentActivity): List<SemanticsNode> {
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return windows.mapNotNull { findRoot(it)?.semanticsOwner?.rootSemanticsNode }
    }

    private fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequence {
        yield(this@walk)
        children.forEach { yieldAll(it.walk()) }
    }

    private fun allTexts(activity: ComponentActivity): List<String> =
        roots(activity).flatMap { it.walk().toList() }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }

    private fun liveRegionTexts(activity: ComponentActivity, mode: LiveRegionMode): List<String> =
        roots(activity).flatMap { it.walk().toList() }
            .filter { it.config.getOrNull(SemanticsProperties.LiveRegion) == mode }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }

    private fun awaitCondition(description: String, condition: () -> Boolean) {
        var tries = 0
        while (!condition() && tries++ < 80) {
            Thread.sleep(25)
            settle()
        }
        assertTrue(description, condition())
    }

    private fun awaitLoaded(activity: ComponentActivity): List<String> {
        awaitCondition("ActivationPanel deveria terminar de carregar") {
            allTexts(activity).any { it == "Código deste aparelho" }
        }
        return allTexts(activity)
    }

    private fun setText(activity: ComponentActivity, label: String, value: String) {
        val node = roots(activity).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum campo '$label' na tela; textos: ${allTexts(activity)}")
        check(node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))) {
            "campo '$label' recusou texto"
        }
        settle()
    }

    private fun click(activity: ComponentActivity, label: String) {
        val node = roots(activity).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum botão '$label' na tela; textos: ${allTexts(activity)}")
        check(node.config[SemanticsActions.OnClick].action!!.invoke()) { "botão '$label' recusou o toque" }
        settle()
    }

    @Test(timeout = 30_000)
    fun `clockJumpHintMessage chooses hint based on pending flag and expiration`() {
        val base = ActivationView(
            initialized = true,
            deviceCode = "ABCD-1234",
            activated = true,
            problem = null,
            plan = ActivationPlan.PAID,
            clockJumpPending = false,
        )
        assertNull(clockJumpHintMessage(base))
        assertEquals(CLOCK_JUMP_ACTIVE_HINT, clockJumpHintMessage(base.copy(clockJumpPending = true)))
        assertEquals(
            CLOCK_JUMP_EXPIRED_HINT,
            clockJumpHintMessage(
                base.copy(
                    activated = false,
                    problem = ActivationProblem.TRIAL_EXPIRED,
                    plan = ActivationPlan.TRIAL,
                    clockJumpPending = true,
                ),
            ),
        )
        assertEquals(
            CLOCK_JUMP_EXPIRED_HINT,
            clockJumpHintMessage(
                base.copy(
                    activated = false,
                    problem = ActivationProblem.PAID_EXPIRED,
                    plan = ActivationPlan.PAID,
                    clockJumpPending = true,
                ),
            ),
        )
    }

    @Test(timeout = 30_000)
    fun `clock jump pending shows polite hint and clears when clock is restored`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val device = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val expires = t0.plus(Duration.ofDays(30))
        val paid = keys.paidToken(device, t0, expires)
        val activation = ActivationController(
            store = MemoryActivationStore(paid),
            verifier = keys.verifier,
            deviceId = { device },
            clockStore = MemoryClockStore(t0),
            uptime = { uptimeMs },
            clock = { now },
        )
        ActivationRuntime.setForTest(activation)

        // Salto de 40 dias no relógio: plano aparece vencido por salto pendente e exibe dica Polite.
        now = expires.plus(Duration.ofDays(10))
        val activity = launchPanel()
        awaitCondition("esperava aviso de salto de data na tela") {
            allTexts(activity).any { it == CLOCK_JUMP_EXPIRED_HINT }
        }
        assertTrue(liveRegionTexts(activity, LiveRegionMode.Polite).any { it == CLOCK_JUMP_EXPIRED_HINT })

        // Ajustar a data de volta restaura o plano e remove a dica.
        now = t0.plus(Duration.ofHours(2))
        awaitCondition("esperava aviso de data pulada sumir ao corrigir o relógio") {
            allTexts(activity).none { it == CLOCK_JUMP_EXPIRED_HINT }
        }
        assertTrue(allTexts(activity).any { it.startsWith("Plano pago até ") })
    }

    @Test(timeout = 30_000)
    fun `play review active without device id hides red no device error`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, null)
        ActivationPanelTestActivity.playDistribution = true
        val reviewToken = keys.paidToken(DeviceCode.REVIEW_DEVICE_ID, t0, t0.plus(Duration.ofDays(12)))
        val activation = ActivationController(
            store = MemoryActivationStore(reviewToken),
            verifier = keys.verifier,
            deviceId = { null },
            clockStore = MemoryClockStore(t0),
            acceptReviewCode = true,
            clock = { now },
        )
        ActivationRuntime.setForTest(activation)

        val activity = launchPanel()
        val texts = awaitLoaded(activity)
        val noDeviceMsg = activationMessage(ActivationResult.NO_DEVICE_ID)
        assertTrue("deve exibir texto neutro quando ativo sem deviceCode; textos: $texts", texts.any { it == DEVICE_CODE_UNAVAILABLE_ACTIVE })
        assertFalse("não deve exibir erro NO_DEVICE_ID quando ativo; textos: $texts", texts.any { it == noDeviceMsg })
        assertFalse("não deve exibir dica de erro quando ativo; textos: $texts", texts.any { it == ACTIVATION_NO_DEVICE_CODE_HINT })
        assertFalse(
            "não deve anunciar NO_DEVICE_ID como Assertive quando ativo",
            liveRegionTexts(activity, LiveRegionMode.Assertive).any { it == noDeviceMsg },
        )
    }

    @Test(timeout = 30_000)
    fun `wrong device problem and feedback render only one assertive message`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val device = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val storedWrong = keys.issuer(issuedAt = t0).issue(otherDevice)
        val pastedWrong = keys.issuer(issuedAt = t0.plus(Duration.ofDays(1))).issue(otherDevice)
        val wrongMsg = activationMessage(ActivationResult.WRONG_DEVICE)
        val activation = ActivationController(
            store = MemoryActivationStore(storedWrong),
            verifier = keys.verifier,
            deviceId = { device },
            clockStore = MemoryClockStore(t0),
            clock = { now },
        )
        ActivationRuntime.setForTest(activation)

        val activity = launchPanel()
        val initial = awaitLoaded(activity)
        assertEquals(1, initial.count { it == wrongMsg })
        assertEquals(1, liveRegionTexts(activity, LiveRegionMode.Assertive).count { it == wrongMsg })
        assertTrue(initial.indexOf(wrongMsg) < initial.indexOf("Código deste aparelho"))

        setText(activity, "Código de ativação", pastedWrong)
        click(activity, "Ativar")
        awaitCondition("esperava feedback WRONG_DEVICE abaixo do botão Ativar") {
            val current = allTexts(activity)
            val msgIdx = current.indexOf(wrongMsg)
            val activateIdx = current.indexOf("Ativar")
            msgIdx >= 0 && activateIdx >= 0 && msgIdx > activateIdx
        }
        val afterClick = allTexts(activity)
        assertEquals("mensagem WRONG_DEVICE não pode duplicar", 1, afterClick.count { it == wrongMsg })
        assertEquals(
            "deve haver exatamente um Assertive WRONG_DEVICE",
            1,
            liveRegionTexts(activity, LiveRegionMode.Assertive).count { it == wrongMsg },
        )

        // Ao editar o campo, feedback limpa e o aviso persistido volta ao topo.
        setText(activity, "Código de ativação", "editado")
        awaitCondition("esperava aviso WRONG_DEVICE voltar ao topo") {
            val current = allTexts(activity)
            val msgIdx = current.indexOf(wrongMsg)
            val headingIdx = current.indexOf("Código deste aparelho")
            msgIdx >= 0 && headingIdx >= 0 && msgIdx < headingIdx
        }
        assertEquals(1, allTexts(activity).count { it == wrongMsg })
    }
}
