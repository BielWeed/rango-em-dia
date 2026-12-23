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
import com.barberflow.app.adega.data.CasaParaTestar
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.CardapioDaCasa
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
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class TestarRoboDialogTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val casa = casaParaTeste
        setContent {
            BarberTheme {
                TestarRoboDialog(casa = casa, onDismiss = {})
            }
        }
    }

    companion object {
        var casaParaTeste: CasaParaTestar? = null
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
        TestarRoboDialogTestActivity.casaParaTeste = null
    }

    private fun launch(casa: CasaParaTestar? = null): TestarRoboDialogTestActivity {
        TestarRoboDialogTestActivity.casaParaTeste = casa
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
            initialTexts.any { it.contains("Conversa de teste com o cardápio de exemplo. Nada aqui vira pedido de verdade.") },
        )
        assertTrue(
            "No modo exemplo o cabeçalho e os modelos deveriam aparecer; textos: $initialTexts",
            initialTexts.contains("Cantina da Vila · exemplo") &&
                initialTexts.contains("Teste cada tipo de cardápio") &&
                initialTexts.contains("Marmita"),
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
            afterSendTexts.any { it.contains("Qual é o seu") && it.contains("nome") },
        )

        clickButton(activity, "Recomeçar")

        val afterRestartTexts = allTexts(activity)
        assertFalse(
            "Após tocar em 'Recomeçar', as bolhas anteriores deveriam ser limpas; textos: $afterRestartTexts",
            afterRestartTexts.any { it.contains("Qual é o seu") },
        )
        assertTrue(
            "O aviso fixo deveria continuar visível após recomeçar; textos: $afterRestartTexts",
            afterRestartTexts.any { it.contains("Nada aqui vira pedido de verdade") },
        )
    }

    @Test(timeout = 30_000)
    fun `house mode shows house name, initials and closed notice without sample models`() {
        val fuso = ZoneId.of("America/Sao_Paulo")
        val quintaOnze = LocalDateTime.parse("2026-12-24T11:00:00").atZone(fuso).toInstant()
        val casa = CasaParaTestar(
            nome = "Casa da Praça",
            fingeQueE = quintaOnze,
            fuso = fuso,
            ajustes = StoreSettings(storeName = "Casa da Praça"),
            casa = RestauranteEntity(),
            bairros = emptyList(),
            cardapio = CardapioDaCasa(),
            turnos = emptyList(),
            fotografadaEm = quintaOnze.minusSeconds(3_600),
            fechadoNaMao = listOf("a casa"),
        )

        val activity = launch(casa)
        val textos = allTexts(activity)

        assertTrue("nome da casa no cabeçalho; textos: $textos", textos.contains("Casa da Praça · teste"))
        assertTrue("iniciais da casa no avatar; textos: $textos", textos.contains("CP"))
        assertTrue(
            "aviso do cardápio da casa com hora fingida; textos: $textos",
            textos.contains(
                "Conversa de teste com o seu cardápio. Nada aqui vira pedido de verdade. " +
                    "Está fora do horário agora: o teste finge que é quinta, 11:00. Você fechou a casa: no teste o robô vende assim mesmo.",
            ),
        )
        assertTrue("botão Recomeçar continua visível; textos: $textos", textos.contains("Recomeçar"))
        assertFalse("não mostra subtítulo de exemplo; textos: $textos", textos.contains("Cantina da Vila · exemplo"))
        assertFalse("não mostra rótulo dos modelos; textos: $textos", textos.contains("Teste cada tipo de cardápio"))
        assertFalse("não mostra chips de modelos; textos: $textos", textos.contains("Marmita") || textos.contains("Pizza"))
    }

    @Test(timeout = 30_000)
    fun `house mode without name falls back to Sua casa and omits closed notice when open`() {
        val fuso = ZoneId.of("America/Sao_Paulo")
        val agora = Instant.parse("2026-12-25T15:00:00Z")
        val casa = CasaParaTestar(
            nome = "   ",
            fingeQueE = null,
            fuso = fuso,
            ajustes = StoreSettings(storeName = ""),
            casa = RestauranteEntity(),
            bairros = emptyList(),
            cardapio = CardapioDaCasa(),
            turnos = emptyList(),
            fotografadaEm = agora,
            pausada = true,
        )

        val activity = launch(casa)
        val textos = allTexts(activity)

        assertTrue("fallback do nome da casa; textos: $textos", textos.contains("Sua casa · teste"))
        assertTrue("fallback das iniciais; textos: $textos", textos.contains("SC"))
        assertTrue(
            "aviso sem frase de casa fechada; textos: $textos",
            textos.contains(
                "Conversa de teste com o seu cardápio. Nada aqui vira pedido de verdade. " +
                    "Falta o nome da casa: sem ele, o robô não responde no WhatsApp. Os pedidos estão pausados: no teste o robô vende assim mesmo.",
            ),
        )
        assertFalse("não menciona casa fechada; textos: $textos", textos.any { it.contains("fora do horário") })
    }
}
