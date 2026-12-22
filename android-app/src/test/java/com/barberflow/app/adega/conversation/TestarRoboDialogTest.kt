package com.barberflow.app.adega.conversation

import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.adega.conversation.sample.TestarRoboDialog
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.theme.BarberTheme
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

class TestarRoboDialogTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BarberTheme {
                TestarRoboDialog(onDismiss = {})
            }
        }
    }
}

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class TestarRoboDialogTest {
    private var controller: ActivityController<TestarRoboDialogTestActivity>? = null

    @After
    fun tearDown() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        controller = null
    }

    private fun launch(): TestarRoboDialogTestActivity {
        val started = Robolectric.buildActivity(TestarRoboDialogTestActivity::class.java).setup()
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

    private fun clickButton(activity: ComponentActivity, label: String) {
        val node = roots(activity).asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.contains(SemanticsActions.OnClick) &&
                candidate.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum botão '$label' encontrado; textos: ${allTexts(activity)}")
        val ok = node.config[SemanticsActions.OnClick].action!!.invoke()
        assertTrue("o botão '$label' deveria aceitar o toque", ok)
        shadowOf(Looper.getMainLooper()).idle()
        flushPendingLayout()
        settle()
    }

    @Test(timeout = 30_000)
    fun `shows notice and replies asking for name after sending oi`() {
        val activity = launch()

        val initialTexts = allTexts(activity)
        assertTrue(
            "O aviso fixo deveria aparecer ao abrir o diálogo; textos: $initialTexts",
            initialTexts.any { it.contains("Nada aqui vira pedido de verdade") },
        )

        val textField = roots(activity).asReversed().flatMap { it.walk().toList() }
            .firstOrNull { it.config.contains(SemanticsActions.SetText) }
            ?: error("nenhum campo de texto encontrado; textos: $initialTexts")
        val typed = textField.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("Oi"))
        assertTrue("o campo de texto deveria aceitar 'Oi'", typed)
        settle()

        clickButton(activity, "Enviar")

        val afterSendTexts = allTexts(activity)
        assertTrue(
            "Após enviar 'Oi', o robô deveria perguntar o nome; textos: $afterSendTexts",
            afterSendTexts.any { it.contains("qual é o seu") && it.contains("nome") },
        )

        clickButton(activity, "Recomeçar")

        val afterRestartTexts = allTexts(activity)
        assertFalse(
            "Após tocar em 'Recomeçar', as bolhas anteriores deveriam ser limpas; textos: $afterRestartTexts",
            afterRestartTexts.any { it.contains("qual é o seu") },
        )
        assertTrue(
            "O aviso fixo deveria continuar visível após recomeçar; textos: $afterRestartTexts",
            afterRestartTexts.any { it.contains("Nada aqui vira pedido de verdade") },
        )
    }
}
