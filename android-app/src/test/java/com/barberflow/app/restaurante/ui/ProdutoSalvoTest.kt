package com.barberflow.app.restaurante.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class ProdutoSalvoTest : ClientesHarness() {
    @Test
    fun `mostra confirmacao, resumo e executa cada acao`() {
        var verCardapio = 0
        var maisUm = 0
        var completar = 0

        mostrar {
            ProdutoSalvo(
                nome = "Marmita",
                cardapio = "Almoço",
                resumo = "P 18 · M 22 · G 26",
                onVerCardapio = { verCardapio++ },
                onMaisUm = { maisUm++ },
                onCompletar = { completar++ },
            )
        }

        mostra(
            "Marmita",
            "já está no cardápio Almoço",
            "P 18 · M 22 · G 26",
            "Completar, se quiser",
            "Alergia, dias, adicionais",
            "Ver o cardápio",
            "Cadastrar mais um",
        )
        assertTrue(
            "nome do produto precisa ser heading",
            nodeWithText("Marmita").config.getOrNull(SemanticsProperties.Heading) != null,
        )
        assertTrue("Ver o cardápio >= 52 dp", clickableWithText("Ver o cardápio").heightDp() >= 51.5f)
        assertTrue("Cadastrar mais um >= 52 dp", clickableWithText("Cadastrar mais um").heightDp() >= 51.5f)
        assertTrue("Completar >= 64 dp", clickableWithText("Completar, se quiser").heightDp() >= 63.5f)

        val resumoNo = nodeWithText("P 18 · M 22 · G 26")
        val botaoVer = clickableWithText("Ver o cardápio")
        val botaoMaisUm = clickableWithText("Cadastrar mais um")
        val botaoCompletar = clickableWithText("Completar, se quiser")
        assertTrue("Ver o cardápio fica abaixo do resumo", botaoVer.positionInRoot.y >= resumoNo.positionInRoot.y + resumoNo.size.height - 1f)
        assertTrue("Cadastrar mais um fica abaixo de Ver o cardápio", botaoMaisUm.positionInRoot.y >= botaoVer.positionInRoot.y + botaoVer.size.height - 1f)
        assertTrue("Completar fica abaixo de Cadastrar mais um", botaoCompletar.positionInRoot.y >= botaoMaisUm.positionInRoot.y + botaoMaisUm.size.height - 1f)

        val meioTela = 180f * density
        val nomeNo = nodeWithText("Marmita")
        val centroNome = nomeNo.positionInRoot.x + nomeNo.size.width / 2f
        assertEquals("nome centralizado na tela", meioTela, centroNome, 8f * density)

        clicar("Ver o cardápio")
        assertEquals(1, verCardapio)

        clicar("Cadastrar mais um")
        assertEquals(1, maisUm)

        clicar("Completar, se quiser")
        assertEquals(1, completar)

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals("voltar do Android leva ao cardápio", 2, verCardapio)
    }

    @Test
    fun `letra grande em 360x640 mantem botoes sem sobreposicao e omite resumo vazio`() {
        mostrar(fontScale = 1.3f) {
            ProdutoSalvo(
                nome = "Filé de frango",
                cardapio = "Almoço",
                resumo = "",
                onVerCardapio = {},
                onMaisUm = {},
                onCompletar = {},
            )
        }

        mostra("Filé de frango", "já está no cardápio Almoço", "Completar, se quiser", "Ver o cardápio", "Cadastrar mais um")
        val ver = clickableWithText("Ver o cardápio")
        val maisUm = clickableWithText("Cadastrar mais um")
        val completar = clickableWithText("Completar, se quiser")

        assertTrue("Cadastrar mais um fica abaixo de Ver o cardápio", maisUm.positionInRoot.y >= ver.positionInRoot.y + ver.size.height - 1f)
        assertTrue("Completar fica abaixo de Cadastrar mais um", completar.positionInRoot.y >= maisUm.positionInRoot.y + maisUm.size.height - 1f)
    }
}
