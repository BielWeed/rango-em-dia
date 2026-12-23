package com.barberflow.app.restaurante.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import com.barberflow.app.cardapio.MODELOS
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.FreshSandboxRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1000dp-xhdpi")
class OQueACasaVendeTest : ClientesHarness() {
    private var ocupado by mutableStateOf(false)
    private val chamadas = mutableListOf<Set<String>>()
    private var voltou = 0
    private var aoMontarExtra: () -> Unit = {}

    private fun abrir(primeiraVez: Boolean = true, escala: Float? = null) {
        ocupado = false
        chamadas.clear()
        voltou = 0
        aoMontarExtra = {}
        mostrar(fontScale = escala) {
            OQueACasaVende(
                primeiraVez = primeiraVez,
                ocupado = ocupado,
                onMontar = {
                    chamadas += it
                    aoMontarExtra()
                },
                onVoltar = { voltou++ },
            )
        }
    }

    private fun yDe(texto: String): Float = nodeWithText(texto).boundsInRoot.top

    @Test
    fun `shows all fifteen models and four groups in order`() {
        abrir(primeiraVez = true)

        mostra(
            "O que sua casa vende?",
            "Marque tudo. O cardápio já vem montado, e você só troca nomes e coloca os preços.",
            "REFEIÇÃO",
            "LANCHE",
            "DOCE E GELADO",
            "MAIS",
        )
        assertTrue(
            "o título precisa estar marcado como heading",
            nodeWithText("O que sua casa vende?").config.getOrNull(SemanticsProperties.Heading) != null,
        )

        val grupos = listOf("REFEIÇÃO", "LANCHE", "DOCE E GELADO", "MAIS")
        for (i in 0 until grupos.lastIndex) {
            assertTrue(
                "${grupos[i]} deve aparecer antes de ${grupos[i + 1]}",
                yDe(grupos[i]) < yDe(grupos[i + 1]),
            )
        }

        assertEquals(16, MODELOS.size)
        for (modelo in MODELOS) {
            val cartao = clickableWithText(modelo.nome)
            assertEquals(Role.Checkbox, cartao.role())
            assertEquals(ToggleableState.Off, cartao.config.getOrNull(SemanticsProperties.ToggleableState))
            assertTrue("${modelo.nome} precisa de 48 dp de altura; veio ${cartao.heightDp()}", cartao.heightDp() >= 47.5f)
        }
        assertEquals("cartões e ícones decorativos não repetem descrição", emptyList<String>(), descriptions())
    }

    @Test
    fun `marking one and three updates the button text and empty keeps it disabled`() {
        abrir()

        val vazio = nodeWithText("Marque pelo menos um")
        assertFalse("sem nada marcado o botão fica desligado", vazio.isEnabled())
        assertTrue("botão principal precisa de 56 dp; veio ${vazio.heightDp()}", vazio.heightDp() >= 55.5f)

        clicar("Marmita")
        assertEquals(ToggleableState.On, nodeWithText("Marmita").config.getOrNull(SemanticsProperties.ToggleableState))
        assertTrue(clickableWithText("Montar com 1 marcado").isEnabled())

        clicar("Pizza")
        clicar("Bebidas")
        assertTrue(clickableWithText("Montar com 3 marcados").isEnabled())

        // Desmarcar tudo volta ao estado desligado.
        clicar("Marmita")
        clicar("Pizza")
        clicar("Bebidas")
        assertFalse(nodeWithText("Marque pelo menos um").isEnabled())
    }

    @Test
    fun `tapping montar returns the exact selected ids`() {
        abrir()

        clicar("Marmita")
        clicar("Espetinho e churrasco")
        clicar("Açaí")
        clicar("Montar com 3 marcados")

        assertEquals(listOf(setOf("marmita", "churrasco", "acai")), chamadas)
    }

    @Test
    fun `double tap calls onMontar once and fast failure does not lock button`() {
        abrir()
        aoMontarExtra = {
            ocupado = true
            ocupado = false
        }

        clicar("Pizza")
        val botao = clickableWithText("Montar com 1 marcado")
        val acao = botao.config[SemanticsActions.OnClick].action!!
        acao.invoke()
        // Segundo toque antes da recomposição não chama de novo.
        runCatching { acao.invoke() }
        settle()

        assertEquals(listOf(setOf("pizza")), chamadas)
        assertTrue("falha rápida não pode travar o Montar", clickableWithText("Montar com 1 marcado").isEnabled())

        // Permite tentar de novo imediatamente após falha rápida.
        clicar("Montar com 1 marcado")
        assertEquals(listOf(setOf("pizza"), setOf("pizza")), chamadas)

        // Enquanto ocupado o botão fica desligado e volta a ligar ao terminar.
        ocupado = true
        settle()
        assertFalse(nodeWithText("Montar com 1 marcado").isEnabled())
        ocupado = false
        settle()
        assertTrue("voltou de ocupado: pode enviar de novo", clickableWithText("Montar com 1 marcado").isEnabled())

        clicar("Pastel")
        clicar("Montar com 2 marcados")
        assertEquals(listOf(setOf("pizza"), setOf("pizza"), setOf("pizza", "pastel")), chamadas)
    }

    @Test
    fun `busy disables button and cards`() {
        abrir()
        clicar("Marmita")

        ocupado = true
        settle()

        val botao = nodeWithText("Montar com 1 marcado")
        assertFalse(botao.isEnabled())
        assertFalse(nodeWithText("Marmita").isEnabled())
        botao.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        settle()
        assertEquals(emptyList<Set<String>>(), chamadas)
    }

    @Test
    fun `step indicator is removed and back arrow appears only when not first time`() {
        abrir(primeiraVez = true)
        naoMostra("PASSO 1 DE 3")
        assertTrue("na primeira vez não há seta de voltar", descriptions().none { it == "Voltar" })
        fechaHarness()

        abrir(primeiraVez = false)
        naoMostra("PASSO 1 DE 3")
        mostra("O que mais sua casa vende?")
        val voltar = nodeWithDescription("Voltar")
        assertTrue("seta de voltar precisa de 48 dp; veio ${voltar.heightDp()}", voltar.heightDp() >= 47.5f)
        tocar(voltar, "Voltar")
        assertEquals(1, voltou)

        ocupado = true
        settle()
        val voltarOcupado = nodeWithDescription("Voltar")
        assertFalse("ocupado desabilita a seta de voltar", voltarOcupado.isEnabled())
        voltarOcupado.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        settle()
        assertEquals(1, voltou)
    }

    @Test
    fun `marks survive screen rotation`() {
        abrir()
        clicar("Marmita")
        clicar("Doces e bolos")

        girar()

        assertEquals(ToggleableState.On, clickableWithText("Marmita").config.getOrNull(SemanticsProperties.ToggleableState))
        assertEquals(ToggleableState.On, clickableWithText("Doces e bolos").config.getOrNull(SemanticsProperties.ToggleableState))
        clicar("Montar com 2 marcados")
        assertEquals(listOf(setOf("marmita", "doces")), chamadas)
    }

    @Test
    fun `two columns by default and one column above 1_5 font scale`() {
        abrir(escala = 1f)
        val marmita = clickableWithText("Marmita")
        val macarrao = clickableWithText("Macarrão")
        val acai = clickableWithText("Açaí")
        val doces = clickableWithText("Doces e bolos")

        assertEquals("em escala normal os dois primeiros ficam na mesma linha", marmita.boundsInRoot.top, macarrao.boundsInRoot.top, 1f)
        assertTrue(marmita.boundsInRoot.right < macarrao.boundsInRoot.left)
        assertEquals("colunas têm a mesma largura", marmita.widthDp(), macarrao.widthDp(), 1f)
        assertEquals("grupo ímpar mantém a largura de meia linha no último cartão", acai.widthDp(), doces.widthDp(), 1f)
        fechaHarness()

        abrir(escala = 1.5f)
        assertEquals(
            "em 1,5x exato ainda mantém duas colunas",
            clickableWithText("Marmita").boundsInRoot.top,
            clickableWithText("Macarrão").boundsInRoot.top,
            1f,
        )
        fechaHarness()

        abrir(escala = 1.6f)
        val marmitaGrande = clickableWithText("Marmita")
        val macarraoGrande = clickableWithText("Macarrão")

        assertTrue(
            "acima de 1,5x vira uma coluna só",
            macarraoGrande.boundsInRoot.top >= marmitaGrande.boundsInRoot.bottom - 1f,
        )
        assertEquals("em uma coluna o cartão ocupa a largura útil inteira (360 - 48)", 312f, marmitaGrande.widthDp(), 1.5f)
    }
}
