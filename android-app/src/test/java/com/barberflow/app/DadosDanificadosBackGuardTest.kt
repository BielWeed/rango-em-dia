package com.barberflow.app

import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BancoDanificado
import com.barberflow.app.data.DanoNoBanco
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.theme.BarberTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

class DadosDanificadosBackTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = requireNotNull(conteudo)
        setContent { BarberTheme { content() } }
    }

    companion object {
        var conteudo: (@Composable () -> Unit)? = null
    }
}

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class DadosDanificadosBackGuardTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<DadosDanificadosBackTestActivity>? = null
    private var db: AppDatabase? = null

    @Before
    fun setUp() {
        EstadoSaidaDoDano.limpar()
        BancoDanificado.resetForTest()
        context.getSharedPreferences("banco_danificado", Context.MODE_PRIVATE).edit().clear().commit()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }

    @After
    fun tearDown() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        controller = null
        DadosDanificadosBackTestActivity.conteudo = null
        shadowOf(Looper.getMainLooper()).idle()
        EstadoSaidaDoDano.limpar()
        BancoDanificado.resetForTest()
        context.getSharedPreferences("banco_danificado", Context.MODE_PRIVATE).edit().clear().commit()
        db?.close()
        db = null
    }

    @Test(timeout = 30_000)
    fun `back press is swallowed while recovery is in progress and released once idle`() {
        val dano = DanoNoBanco(hora = 1_750_000_000_000L, arquivo = "rango-em-dia.db.danificado-1")
        context.getSharedPreferences("banco_danificado", Context.MODE_PRIVATE)
            .edit()
            .putLong("hora", dano.hora)
            .putString("arquivo", dano.arquivo)
            .putBoolean("guardado", dano.guardado)
            .commit()
        val release = CompletableDeferred<RestoreCompletion>()
        val started = CompletableDeferred<Unit>()
        val database = requireNotNull(db)

        val activity = mount {
            DadosDanificadosTela(
                db = database,
                dano = dano,
                zerar = {
                    started.complete(Unit)
                    release.await()
                },
            )
        }

        // Inicia "Começar do zero" e mantém ocupado = true (EstadoSaidaDoDano.emCurso == true).
        click("Começar do zero")
        click("Sim, começar do zero")
        assertTrue(EstadoSaidaDoDano.emCurso)

        // Com operação em curso, voltar é bloqueado e não fecha a Activity.
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertFalse("BackHandler(enabled = ocupado) deve impedir fechar a tela durante a recuperação", activity.isFinishing)

        // Ao terminar a operação, ocupado volta a false e voltar passa a agir normalmente.
        release.complete(RestoreCompletion.COMPLETE)
        waitUntil { !EstadoSaidaDoDano.emCurso }
        settle()

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertTrue("Com ocupado = false, voltar deve voltar ao comportamento normal", activity.isFinishing)
    }

    private fun mount(content: @Composable () -> Unit): DadosDanificadosBackTestActivity {
        DadosDanificadosBackTestActivity.conteudo = content
        val started = Robolectric.buildActivity(DadosDanificadosBackTestActivity::class.java).setup()
        controller = started
        settle()
        return started.get()
    }

    private fun settle() {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            measureAll()
        }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (!condition() && System.currentTimeMillis() < deadline) {
            settle()
            Thread.sleep(20)
        }
        assertTrue("condição não atingida a tempo", condition())
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun measureAll() {
        roots().forEach { it.measureAndLayoutForTest() }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun roots(): List<RootForTest> {
        val activity = controller?.get() ?: return emptyList()
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return windows.filter { it.isAttachedToWindow }.mapNotNull { findRoot(it) }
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

    private fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequence {
        yield(this@walk)
        children.forEach { yieldAll(it.walk()) }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun click(label: String) {
        val node = roots().asReversed()
            .flatMap { it.semanticsOwner.rootSemanticsNode.walk().toList() }
            .firstOrNull { candidate ->
                candidate.config.contains(SemanticsActions.OnClick) &&
                    candidate.walk().any { child ->
                        child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                    }
            } ?: error("Botão '$label' não encontrado")
        assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
        settle()
    }
}
