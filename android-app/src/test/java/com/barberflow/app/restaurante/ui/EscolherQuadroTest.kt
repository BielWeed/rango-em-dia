package com.barberflow.app.restaurante.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.cardapio.Quadro
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class EscolherQuadroTest : ClientesHarness() {
    @Test
    fun `escolher quadro mostra os quadros, mantem topo fixo e devolve o tocado`() {
        val escolhidos = mutableListOf<Quadro>()
        var voltou = 0

        mostrar(fontScale = 1.3f) {
            EscolherQuadro(
                ocupado = false,
                onEscolher = { escolhidos += it },
                onVoltar = { voltou++ },
            )
        }

        mostra("O que vai cadastrar?", Quadro.MARMITA.nome, Quadro.MARMITA.explica)
        assertTrue(
            "título precisa ser heading",
            nodeWithText("O que vai cadastrar?").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        val topoAntes = nodeWithText("O que vai cadastrar?").boundsInRoot
        assertTrue("voltar >= 48 dp", nodeWithDescription("Voltar").heightDp() >= 47.5f)
        assertTrue("cartão >= 64 dp", clickableWithText(Quadro.MARMITA.nome).heightDp() >= 63.5f)

        clicar(Quadro.MARMITA.nome)
        assertEquals(listOf(Quadro.MARMITA), escolhidos)

        // Rola até o último quadro e confirma que o topo continua parado.
        rolarLista(100_000f)
        assertEquals("topo fica parado na rolagem", topoAntes, nodeWithText("O que vai cadastrar?").boundsInRoot)
        val ultimo = Quadro.entries.last()
        mostra(ultimo.nome)
        clicar(ultimo.nome)
        assertEquals(listOf(Quadro.MARMITA, ultimo), escolhidos)

        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(2, voltou)
    }

    @Test
    fun `escolher quadro bloqueia toques e voltar quando ocupado`() {
        val escolhidos = mutableListOf<Quadro>()
        var voltou = 0
        var ocupado by mutableStateOf(true)

        mostrar {
            EscolherQuadro(
                ocupado = ocupado,
                onEscolher = { escolhidos += it },
                onVoltar = { voltou++ },
            )
        }

        assertFalse(nodeWithDescription("Voltar").isEnabled())
        assertFalse(nodeWithText(Quadro.MARMITA.nome).isEnabled())
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(0, voltou)
        assertTrue(escolhidos.isEmpty())

        ocupado = false
        settle()
        clicar(Quadro.PIZZA.nome)
        assertEquals(listOf(Quadro.PIZZA), escolhidos)
    }

    @Test
    fun `como vende salgados devolve um por um, caixa e voltar com letra grande`() {
        var umPorUm = 0
        var caixa = 0
        var voltou = 0

        mostrar(fontScale = 1.3f) {
            ComoVendeSalgados(
                onUmPorUm = { umPorUm++ },
                onCaixa = { caixa++ },
                onVoltar = { voltou++ },
            )
        }

        mostra("Salgados", "Como você vende?", "Um por um", "Por caixa ou cento")
        assertTrue(
            "pergunta precisa ser heading",
            nodeWithText("Como você vende?").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        val cartaoUm = clickableWithText("Um por um")
        val cartaoCaixa = clickableWithText("Por caixa ou cento")
        assertTrue("cartão Um por um >= 64 dp", cartaoUm.heightDp() >= 63.5f)
        assertTrue("cartões não se sobrepõem", cartaoCaixa.boundsInRoot.top >= cartaoUm.boundsInRoot.bottom - 1f)

        clicar("Um por um")
        assertEquals(1, umPorUm)

        clicar("Por caixa ou cento")
        assertEquals(1, caixa)

        tocar(nodeWithDescription("Voltar"), "Voltar")
        assertEquals(1, voltou)
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(2, voltou)
    }

    @Test
    fun `escolher quadro em letra normal usa duas colunas de mesma altura e outro em largura inteira`() {
        mostrar(fontScale = 1f) {
            EscolherQuadro(
                ocupado = false,
                onEscolher = {},
                onVoltar = {},
            )
        }

        val marmita = clickableWithText(Quadro.MARMITA.nome)
        val pizza = clickableWithText(Quadro.PIZZA.nome)
        assertEquals("Marmita e Pizza ficam na mesma linha", marmita.positionInRoot.y, pizza.positionInRoot.y, 2f)
        assertTrue(
            "Pizza fica à direita de Marmita",
            pizza.positionInRoot.x >= marmita.positionInRoot.x + marmita.size.width - 1f,
        )
        assertEquals("cartões da mesma linha têm a mesma altura", marmita.size.height.toFloat(), pizza.size.height.toFloat(), 2f)
        assertTrue("Marmita >= 64 dp", marmita.heightDp() >= 63.5f)
        assertTrue("Pizza >= 64 dp", pizza.heightDp() >= 63.5f)

        rolarLista(100_000f)
        val salgados = clickableWithText(Quadro.SALGADOS.nome)
        val combo = clickableWithText(Quadro.COMBO.nome)
        assertEquals("Salgados e Combo ficam na mesma linha", salgados.positionInRoot.y, combo.positionInRoot.y, 2f)
        assertEquals("Salgados e Combo têm a mesma altura", salgados.size.height.toFloat(), combo.size.height.toFloat(), 2f)

        val outro = clickableWithText(Quadro.OUTRO.nome)
        assertTrue("Não achei ocupa largura inteira", outro.widthDp() > marmita.widthDp() * 1.5f)
        assertTrue("Não achei >= 64 dp", outro.heightDp() >= 63.5f)
        val ultimoPar = clickableWithText(Quadro.POR_PESO.nome)
        assertTrue(
            "Não achei fica sozinho abaixo do último par",
            outro.positionInRoot.y >= ultimoPar.positionInRoot.y + ultimoPar.size.height - 1f,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
    fun `escolher quadro volta para uma coluna com largura menor que 340 dp`() {
        mostrar(fontScale = 1f) {
            EscolherQuadro(
                ocupado = false,
                onEscolher = {},
                onVoltar = {},
            )
        }

        val marmita = clickableWithText(Quadro.MARMITA.nome)
        val pizza = clickableWithText(Quadro.PIZZA.nome)
        assertTrue(
            "em 320 dp Pizza fica abaixo de Marmita",
            pizza.positionInRoot.y >= marmita.positionInRoot.y + marmita.size.height - 1f,
        )
    }

    @Test
    fun `escolher quadro volta para uma coluna com fonte 1_3`() {
        mostrar(fontScale = 1.3f) {
            EscolherQuadro(
                ocupado = false,
                onEscolher = {},
                onVoltar = {},
            )
        }

        val marmita = clickableWithText(Quadro.MARMITA.nome)
        val pizza = clickableWithText(Quadro.PIZZA.nome)
        assertTrue(
            "em fonte 1,3 Pizza fica abaixo de Marmita",
            pizza.positionInRoot.y >= marmita.positionInRoot.y + marmita.size.height - 1f,
        )
    }
}
