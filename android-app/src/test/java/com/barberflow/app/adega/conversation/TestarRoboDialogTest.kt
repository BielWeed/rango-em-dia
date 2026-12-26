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
import com.barberflow.app.adega.conversation.sample.TestarRoboDialogComRelogio
import com.barberflow.app.adega.conversation.sample.avisoCurtoDoTeste
import com.barberflow.app.adega.data.CasaParaTestar
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.theme.BarberTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        val teclado = tecladoAbertoParaTeste
        setContent {
            BarberTheme {
                if (teclado == null) {
                    TestarRoboDialog(casa = casa, onDismiss = {})
                } else {
                    TestarRoboDialogComRelogio(casa = casa, tecladoAberto = teclado, onDismiss = {})
                }
            }
        }
    }

    companion object {
        var casaParaTeste: CasaParaTestar? = null
        var tecladoAbertoParaTeste: Boolean? = null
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
        TestarRoboDialogTestActivity.tecladoAbertoParaTeste = null
    }

    private fun launch(
        casa: CasaParaTestar? = null,
        tecladoAberto: Boolean? = null,
    ): TestarRoboDialogTestActivity {
        TestarRoboDialogTestActivity.casaParaTeste = casa
        TestarRoboDialogTestActivity.tecladoAbertoParaTeste = tecladoAberto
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

    private fun casaBase(
        nome: String = "Casa da Praça",
        semHorario: List<String> = emptyList(),
        pausada: Boolean = false,
        fechadoNaMao: List<String> = emptyList(),
        fingeQueE: Instant? = null,
        faltaLigar: List<String> = emptyList(),
    ): CasaParaTestar {
        val fuso = ZoneId.of("America/Sao_Paulo")
        val agora = Instant.parse("2026-12-25T15:00:00Z")
        return CasaParaTestar(
            nome = nome,
            fingeQueE = fingeQueE,
            fuso = fuso,
            ajustes = StoreSettings(storeName = nome.trim()),
            casa = RestauranteEntity(),
            bairros = emptyList(),
            cardapio = CardapioDaCasa(),
            turnos = emptyList(),
            fotografadaEm = agora,
            semHorario = semHorario,
            pausada = pausada,
            fechadoNaMao = fechadoNaMao,
            faltaLigar = faltaLigar,
        )
    }

    @Test
    fun `shop without delivery nor payment still sells in the test`() {
        val loja = casaBase().loja(Instant.parse("2026-12-25T15:00:00Z"))
        assertTrue("retirada de mentira", loja.retirada != null)
        assertTrue("alguma forma de pagar", loja.pagamentos.isNotEmpty())
        assertEquals("Falta ligar a entrega ou a retirada", avisoCurtoDoTeste(casaBase(pausada = true, faltaLigar = listOf("a entrega ou a retirada", "um pagamento"))))
    }

    @Test
    fun `short notice picks the exact accented line in priority order name then hours then paused then closed`() {
        // Todos os 4 juntos: nome vem primeiro.
        assertEquals(
            "Falta o nome da casa",
            avisoCurtoDoTeste(casaBase(nome = " ", semHorario = listOf("Almoço"), pausada = true, fechadoNaMao = listOf("a casa"))),
        )
        // Sem horário, pausada e fechada: horário vem primeiro.
        assertEquals(
            "Falta colocar o horário",
            avisoCurtoDoTeste(casaBase(semHorario = listOf("Almoço"), pausada = true, fechadoNaMao = listOf("a casa"))),
        )
        // Pausada e fechada: pausa vem antes de fechada.
        assertEquals(
            "No WhatsApp os pedidos estão pausados",
            avisoCurtoDoTeste(casaBase(pausada = true, fechadoNaMao = listOf("a casa"))),
        )
        // Só fechada na mão.
        assertEquals(
            "No WhatsApp a casa está fechada",
            avisoCurtoDoTeste(casaBase(fechadoNaMao = listOf("a casa"))),
        )
    }

    @Test
    fun `short notice is null when nothing is missing or in sample mode`() {
        assertNull(avisoCurtoDoTeste(null))
        assertNull(avisoCurtoDoTeste(casaBase()))
        // Fora do horário normal (com horário cadastrado) não entra nos 4 avisos de pendência.
        assertNull(avisoCurtoDoTeste(casaBase(fingeQueE = Instant.parse("2026-12-24T14:00:00Z"))))
    }

    @Test(timeout = 30_000)
    fun `with keyboard open shows one short warning line when something is missing and hides full notice`() {
        val casa = casaBase(semHorario = listOf("Almoço"), pausada = true, fechadoNaMao = listOf("a casa"))
        val activity = launch(casa = casa, tecladoAberto = true)
        val textos = allTexts(activity)

        assertTrue("linha curta com o problema mais grave; textos: $textos", textos.contains("Falta colocar o horário"))
        assertFalse(
            "com teclado aberto não mostra o aviso longo inteiro; textos: $textos",
            textos.any { it.contains("Conversa de teste com o seu cardápio") },
        )
        assertFalse("mostra só uma linha, sem empilhar os outros avisos; textos: $textos", textos.contains("No WhatsApp os pedidos estão pausados"))
    }

    @Test(timeout = 30_000)
    fun `with keyboard open hides the notice bar when nothing is missing in house mode`() {
        val casaPronta = launch(casa = casaBase(), tecladoAberto = true)
        val textosCasa = allTexts(casaPronta)
        assertFalse(
            "sem pendência a faixa continua escondida com o teclado aberto; textos: $textosCasa",
            textosCasa.any {
                it.contains("Conversa de teste") ||
                    it.contains("Falta") ||
                    it.contains("No WhatsApp")
            },
        )
    }

    @Test(timeout = 30_000)
    fun `with keyboard open hides the notice bar and model chips in sample mode`() {
        val exemplo = launch(casa = null, tecladoAberto = true)
        val textosExemplo = allTexts(exemplo)
        assertFalse(
            "no modo exemplo a faixa de aviso e os chips seguem escondidos com o teclado aberto; textos: $textosExemplo",
            textosExemplo.any { it.contains("Conversa de teste") || it == "Marmita" || it == "Pizza" },
        )
    }
}
