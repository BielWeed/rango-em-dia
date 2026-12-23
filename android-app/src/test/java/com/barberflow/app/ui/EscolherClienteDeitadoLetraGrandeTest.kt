package com.barberflow.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import com.barberflow.app.clientesconversas.ClienteDetalheSheet
import com.barberflow.app.clientesconversas.candidatosDeCliente
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Seletor de cliente ("É outro cliente") em tela deitada de 320 dp com letra 2x e 8 candidatos:
 * a lista cede altura para que Confirmar e Voltar fiquem visíveis, inteiros dentro da raiz, com
 * toque >= 44 dp e acionáveis.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w640dp-h320dp-land-xhdpi")
class EscolherClienteDeitadoLetraGrandeTest : ClientesSheetHarness() {
    private var aberta by mutableStateOf(true)

    private val marcos = cliente("Marcos Silva", "(34) 99633-1290")
    private val candidatos8 = listOf(
        cliente("Amanda Souza", "(34) 99100-0001"),
        cliente("Bruno Lima", "(34) 99100-0002"),
        cliente("Carlos Mendes", "(34) 99100-0003"),
        cliente("Daniela Rocha", "(34) 99100-0004"),
        cliente("Eduardo Alves", "(34) 99100-0005"),
        cliente("Fernanda Costa", "(34) 99100-0006"),
        cliente("Gabriel Dias", "(34) 99100-0007"),
        cliente("Helena Prado", "(34) 99100-0008"),
    )

    private fun abrirSeletorDeitado2x(): String {
        val convA = conversa("m1", "Marcos", marcos, paused = true)
        val convB = conversa("m2", "Marcos Silva", marcos, paused = true)
        semear(listOf(marcos) + candidatos8, listOf(convA, convB))
        aberta = true
        val detalhe = detalheDe("Marcos Silva")
        val candidatos = candidatosDeCliente(clientesNoBanco, conversasNoBanco)
        mostrar(fontScale = 2f) {
            if (aberta) {
                ClienteDetalheSheet(
                    detalhe = detalhe,
                    candidatos = candidatos,
                    acoes = acoes,
                    bindings = bindings,
                    host = hostAgora(),
                    onFechar = { aberta = false },
                    onEditar = {},
                    onBloqueou = { _, _ -> },
                )
            }
        }
        repeat(3) { settle() }
        clicar("Corrigir")
        clicar("É outro cliente")
        repeat(3) { settle() }
        return convA.conversationId
    }

    private fun rolarListaAteEncontrar(nome: String) {
        var tentativas = 0
        while (nodeWithTextOrNull(nome) == null && tentativas++ < 15) {
            val lista = roots().last().walk().firstOrNull {
                it.config.contains(SemanticsActions.ScrollBy) &&
                    it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
            } ?: break
            val moveu = lista.config[SemanticsActions.ScrollBy].action?.invoke(0f, 160f) == true
            if (!moveu) break
            repeat(3) { settle() }
        }
    }

    private fun confereBotaoInteiroNaRaiz(no: SemanticsNode, nome: String) {
        val raiz = roots().last().boundsInRoot
        val b = no.boundsInRoot
        assertTrue("$nome precisa ter largura e altura visíveis; bounds=$b", b.width > 0f && b.height > 0f)
        assertTrue(
            "$nome saiu da raiz ($raiz): bounds=$b",
            b.left >= raiz.left - 0.5f &&
                b.right <= raiz.right + 0.5f &&
                b.top >= raiz.top - 0.5f &&
                b.bottom <= raiz.bottom + 0.5f,
        )
        assertTrue(
            "$nome foi cortado: visível=${b.width}x${b.height}, medido=${no.size.width}x${no.size.height}",
            b.width >= no.size.width - 1f && b.height >= no.size.height - 1f,
        )
        assertTrue(
            "$nome precisa de toque >= 44 dp; veio ${no.widthDp()}x${no.heightDp()} dp",
            no.heightDp() >= 44f && no.widthDp() >= 44f,
        )
        assertTrue(
            "$nome precisa de altura visível >= 44 dp; veio ${b.height / density} dp",
            b.height / density >= 44f,
        )
    }

    @Test
    fun `confirmar and voltar stay visible and whole in landscape 320dp at fontScale 2f with 8 clients and confirmar links client`() {
        val conversaId = abrirSeletorDeitado2x()

        assertFalse("Confirmar começa desligado antes da escolha", clickableWithText("Confirmar").isEnabled())
        rolarListaAteEncontrar("Amanda Souza")
        clicar("Amanda Souza")

        val confirmar = clickableWithText("Confirmar")
        val voltar = clickableWithText("Voltar")
        assertTrue("Confirmar liga depois de escolher cliente", confirmar.isEnabled())
        confereBotaoInteiroNaRaiz(confirmar, "Confirmar")
        confereBotaoInteiroNaRaiz(voltar, "Voltar")
        confereInteiro(unmergedTextInside("Confirmar", confirmar.boundsInRoot), "Confirmar deitado 2x")
        confereInteiro(unmergedTextInside("Voltar", voltar.boundsInRoot), "Voltar deitado 2x")

        clicar("Confirmar")
        esperar("a conversa foi ligada à Amanda Souza") { binding(conversaId)?.clientId == candidatos8.first().id }
        esperar("a folha fechou após confirmar") { !aberta }
        assertEquals(candidatos8.first().id, binding(conversaId)?.clientId)
    }

    @Test
    fun `voltar in landscape 320dp at fontScale 2f with 8 clients returns to corrigir`() {
        abrirSeletorDeitado2x()

        val voltar = clickableWithText("Voltar")
        confereBotaoInteiroNaRaiz(voltar, "Voltar")
        confereInteiro(unmergedTextInside("Voltar", voltar.boundsInRoot), "Voltar deitado 2x")

        clicar("Voltar")
        mostra("Corrigir conversa")
        naoMostra("Confirmar")
    }
}
