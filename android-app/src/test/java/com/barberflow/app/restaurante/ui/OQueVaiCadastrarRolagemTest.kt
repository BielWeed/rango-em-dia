package com.barberflow.app.restaurante.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.cardapio.TipoDeProduto
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * O dono, 29/12/2026: "a rolagem para baixo é muito esquisita". O respiro da barra de baixo estava DENTRO da rolagem: ele se mede pela
 * posição na tela, e quanto mais alto ficava o conteúdo, mais ele crescia. A lista descia para um vazio que não acabava.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h568dp-xhdpi")
class OQueVaiCadastrarRolagemTest : ClientesHarness() {
    private fun fimDaRolagem(): Float =
        allNodes().firstNotNullOf { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) }.maxValue()

    private fun confere(letra: Float) {
        mostrar(fontScale = letra) { OQueVaiCadastrar(cardapio = "Marmitas", ocupado = false, onEscolher = {}, onVoltar = {}) }
        val fim = fimDaRolagem()
        assertTrue("a lista não cabe na tela", fim > 0f)
        repeat(6) { rolarLista(1_000f); assertEquals("a tela não cresce enquanto rola", fim, fimDaRolagem(), 1f) }
        rolarLista(100_000f)

        val ultimo = allUnmergedNodes().last { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { t -> t.text == TipoDeProduto.entries.maxBy { tipo -> tipo.grupo.ordinal * 100 + tipo.ordinal }.explica } }
        val altura = activity.window.decorView.height
        assertTrue("o último cartão aparece inteiro", ultimo.boundsInRoot.height > 0f && ultimo.boundsInRoot.bottom <= altura)
        assertTrue("e nada de vazio depois dele", altura - ultimo.boundsInRoot.bottom < 80 * density)

        rolarLista(-100_000f)
        val voltar = nodeWithDescription("Voltar").boundsInRoot
        assertTrue("a seta volta inteira", voltar.top >= 0f && voltar.height >= 40 * density)
    }

    @Test fun rolaAteOUltimoCartaoEPara() = confere(1f)

    @Test fun rolaAteOUltimoCartaoEParaComLetraGrande() = confere(2f)
}
