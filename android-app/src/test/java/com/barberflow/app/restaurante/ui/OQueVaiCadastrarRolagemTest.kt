package com.barberflow.app.restaurante.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.cardapio.GrupoDeTipo
import com.barberflow.app.cardapio.TipoDeProduto
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * O dono, 29/12/2026: "a rolagem para baixo é muito esquisita". O topo inteiro rolava junto e sumia, e o respiro da barra de baixo
 * estava dentro da rolagem, medido pela posição na tela. Aqui: topo parado, lista com espaço, e o fim no último cartão.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h568dp-xhdpi")
class OQueVaiCadastrarRolagemTest : ClientesHarness() {
    private fun fimDaRolagem(): Float =
        allNodes().firstNotNullOf { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) }.maxValue()

    private fun confere(letra: Float) {
        mostrar(fontScale = letra) { OQueVaiCadastrar(cardapio = "Marmitas", ocupado = false, onEscolher = {}, onVoltar = {}) }
        fun topo() = listOf(nodeWithDescription("Voltar").boundsInRoot, nodeWithText("O que vai cadastrar?").boundsInRoot)
        val parado = topo()
        val altura = activity.window.decorView.height
        assertTrue("a seta aparece inteira", parado[0].top >= 0f && parado[0].height >= 47 * density)
        assertTrue("o topo não espreme a lista", parado.maxOf { it.bottom } <= altura * 0.35f)

        val fim = fimDaRolagem()
        assertTrue("a lista não cabe na tela", fim > 0f)
        repeat(6) { rolarLista(1_000f); assertEquals("a tela não cresce enquanto rola", fim, fimDaRolagem(), 1f) }
        rolarLista(100_000f)
        assertEquals("seta e título não saem do lugar", parado, topo())

        val textoFinal = TipoDeProduto.entries.last { it.grupo == GrupoDeTipo.entries.last() }.explica
        val ultimo = allUnmergedNodes().last { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { t -> t.text == textoFinal } }.boundsInRoot
        assertTrue("o último cartão aparece inteiro", ultimo.height > 0f && ultimo.top >= parado[0].bottom && ultimo.bottom <= altura)
        assertTrue("e nada de vazio depois dele", altura - ultimo.bottom < 80 * density)
    }

    @Test fun rolaAteOUltimoCartaoEPara() = confere(1f)

    @Test fun rolaAteOUltimoCartaoEParaComLetraGrande() = confere(2f)

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun naTelaDeitadaOTopoFicaEmUmaLinha() = confere(1.3f)
}
