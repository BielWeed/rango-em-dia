package com.barberflow.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import com.barberflow.app.clientesconversas.ClienteDetalheSheet
import com.barberflow.app.clientesconversas.ClienteEditarSheet
import com.barberflow.app.clientesconversas.PodeRemover
import com.barberflow.app.clientesconversas.candidatosDeCliente
import com.barberflow.app.data.ClientEntity
import kotlinx.coroutines.runBlocking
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

    // ---- As frases dos pedidos ----------------------------------------------------------------------------------------------

    private val joao = cliente("João Pedro", source = "whatsapp")

    /** João pediu duas vezes, a conversa foi ligada ao Marcos, e o Marcos tem pedido próprio feito por ela. */
    private fun conversaTrocada(): String {
        val a = conversa("m1", "Marcos", joao)
        fun pedido(de: ClientEntity, status: String) = pedidoDe(de.id, "08:30", "2026-12-20", status).copy(conversationId = a.conversationId, customerNameSnapshot = de.name)
        semear(listOf(marcos, joao) + candidatos8, listOf(a), pedidos = listOf(pedido(joao, "DELIVERED"), pedido(joao, "ACCEPTED")))
        runBlocking { assertTrue(acoes.religarELimpar(a.conversationId, marcos.id, agora)) }
        semear(pedidos = listOf(pedido(marcos, "DELIVERED"), pedido(marcos, "ACCEPTED"), pedido(marcos, "DELIVERED"))); recarregarConversas()
        return a.conversationId
    }

    private fun abrirFicha() {
        aberta = true
        val detalhe = detalheDe("Marcos Silva"); val candidatos = candidatosDeCliente(clientesNoBanco, conversasNoBanco)
        mostrar(fontScale = 2f) {
            if (aberta) ClienteDetalheSheet(detalhe, candidatos, acoes, bindings, hostAgora(), onFechar = { aberta = false }, onEditar = {}, onBloqueou = { _, _ -> })
        }
        repeat(3) { settle() }
    }

    /** A área que rola na folha ou na caixa de cima. */
    private fun rola(): SemanticsNode = roots().last().walk().first { it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }
    private fun rolarAte(condicao: () -> Boolean) { for (i in 1..60) { if (condicao()) return; rola().config[SemanticsActions.ScrollBy].action?.invoke(0f, 60f); repeat(2) { settle() } } }

    /** Sem reticência nem corte, e do começo ao fim dentro do que rola. */
    private fun confereFrase(frase: String) {
        esperar("a frase aparece: $frase") { allUnmergedNodes().any { frase in textoDe(it) } }
        fun no() = allUnmergedNodes().last { frase in textoDe(it) }
        layoutMedido(no()).let { assertFalse("cortada", it.didOverflowHeight || (0 until it.lineCount).any(it::isLineEllipsized)) }
        val topo = rola().boundsInRoot; assertTrue("o começo da frase está à vista", no().positionInRoot.y >= topo.top - 1f && no().positionInRoot.y < topo.bottom)
        rolarAte { no().positionInRoot.y + no().size.height <= rola().boundsInRoot.bottom + 1f }
        assertTrue("o fim da frase aparece ao rolar", no().positionInRoot.y + no().size.height <= rola().boundsInRoot.bottom + 1f)
    }
    private fun textoDe(no: SemanticsNode) = if (no.config.contains(SemanticsProperties.Text)) no.config[SemanticsProperties.Text].joinToString("") { it.text } else ""

    @Test
    fun `the phrase about the orders is whole in landscape at 2f and confirmar stays in sight`() {
        val id = conversaTrocada(); abrirFicha(); clicar("Corrigir"); clicar("É outro cliente"); repeat(3) { settle() }
        rolarListaAteEncontrar("Bruno Lima"); clicar("Bruno Lima")
        confereFrase("Os 2 pedidos de João Pedro nesta conversa passam para Bruno Lima. Os outros 3 pedidos feitos por esta conversa continuam com Marcos Silva, inclusive 1 em andamento.")
        for (nome in listOf("Confirmar", "Voltar")) confereBotaoInteiroNaRaiz(clickableWithText(nome), nome)
        clicar("Confirmar"); esperar("ligou") { binding(id)?.clientId == candidatos8[1].id }
    }

    @Test
    fun `separar in landscape at 2f shows the whole phrase and the button`() {
        val id = conversaTrocada(); abrirFicha(); clicar("Corrigir"); clicar("Separar de Marcos Silva"); repeat(3) { settle() }
        val frase = "Os 2 pedidos de João Pedro voltam para João Pedro. Os outros continuam com Marcos Silva."
        esperar("a frase") { allUnmergedNodes().any { frase in textoDe(it) } }
        rolarAte { val b = clickableWithText("Separar"); b.boundsInRoot.height >= b.size.height - 1f }
        confereBotaoInteiroNaRaiz(clickableWithText("Separar"), "Separar"); layoutMedido(allUnmergedNodes().last { frase in textoDe(it) }).let { assertFalse(it.didOverflowHeight) }
        clicar("Separar"); esperar("separou") { binding(id)?.clientId == null }
    }

    @Test
    fun `apagar dados in landscape at 2f shows the whole phrase and the button`() {
        conversaTrocada(); aberta = true; val todos = clientesNoBanco.toList()
        mostrar(fontScale = 2f) {
            if (aberta) ClienteEditarSheet(joao, todos, null, emptyList(), PodeRemover.Pode, zone, emptyMap(), db, acoes, hostAgora(), onFechar = { aberta = false }, onUsarCliente = {})
        }
        repeat(3) { settle() }; clicar("Apagar dados")
        val frase = "Inclui 2 pedidos que hoje estão com Marcos Silva, 1 em andamento. Se João Pedro e Marcos Silva são a mesma pessoa, use Remover cliente."
        esperar("a frase") { allUnmergedNodes().any { frase in textoDe(it) } }
        rolarAte { val b = clickableWithText("Confirmar exclusão"); b.boundsInRoot.height >= b.size.height - 1f }
        confereBotaoInteiroNaRaiz(clickableWithText("Confirmar exclusão"), "Confirmar exclusão"); layoutMedido(allUnmergedNodes().last { frase in textoDe(it) }).let { assertFalse(it.didOverflowHeight) }
        clicar("Confirmar exclusão"); esperar("apagou") { clienteNoBanco(joao.id)?.anonymizedAt != null }
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi")
    fun `the phrase about the orders is whole on a small phone at 2f and confirmar stays in sight`() {
        conversaTrocada(); abrirFicha(); clicar("Corrigir"); clicar("É outro cliente"); repeat(3) { settle() }
        rolarListaAteEncontrar("Bruno Lima"); clicar("Bruno Lima")
        confereFrase("Os 2 pedidos de João Pedro nesta conversa passam para Bruno Lima. Os outros 3 pedidos feitos por esta conversa continuam com Marcos Silva, inclusive 1 em andamento.")
        for (nome in listOf("Confirmar", "Voltar")) confereBotaoInteiroNaRaiz(clickableWithText(nome), nome)
    }

    private fun confereMesmaPessoa() {
        val id = conversaTrocada(); val bruno = candidatos8[1]
        semear(pedidos = List(2) { pedidoDe(bruno.id, "08:00", "2026-12-19").copy(conversationId = "wa:" + "9".repeat(64), customerNameSnapshot = bruno.name) })
        abrirFicha(); clicar("Corrigir"); clicar("É outro cliente"); repeat(3) { settle() }; rolarListaAteEncontrar("Bruno Lima"); clicar("Bruno Lima")
        confereFrase("Os 2 pedidos de João Pedro nesta conversa passam para Bruno Lima. Os outros 3 pedidos feitos por esta conversa continuam com Marcos Silva, inclusive 1 em andamento. Bruno Lima já tem 2 pedidos feitos por outra conversa. Só confirme se é a mesma pessoa.")
        for (nome in listOf("Confirmar", "Voltar")) confereBotaoInteiroNaRaiz(clickableWithText(nome), nome)
        clicar("Confirmar"); esperar("ligou") { binding(id)?.clientId == bruno.id }
    }

    @Test
    fun `the question about the same person is whole in landscape at 2f and confirmar stays in sight`() = confereMesmaPessoa()

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi")
    fun `the question about the same person is whole on a small phone at 2f and confirmar stays in sight`() = confereMesmaPessoa()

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
