package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Quero uma feijoada" e logo "e uma coca", antes de a primeira resposta sair: a tela traz os pratos das duas mensagens. */
class JuntarAchadosTest {
    private val casa = marmita().let { base ->
        base.copy(
            categorias = base.categorias + Categoria("pratos", "c", "Pratos", ordem = 1),
            itens = base.itens + listOf(
                Item("feijoada", "pratos", "Feijoada completa", precoCents = 3_500, ordem = 0),
                Item("coca", "pratos", "Coca-Cola lata", precoCents = 600, ordem = 1),
                Item("frango", "pratos", "Parmegiana de frango", precoCents = 3_200, ordem = 2),
                Item("carne", "pratos", "Parmegiana de carne", precoCents = 3_600, ordem = 3),
                Item("laranja", "pratos", "Suco de laranja", precoCents = 900, ordem = 4),
            ),
        )
    }
    private val c = Fechando(casa).comeca()

    private fun acha(p: Pedido, frase: String) = requireNotNull(procurarNoCardapio(p, frase, null, c.loja, noMenu = true)) { frase }

    private fun rajada(vararg frases: String): Andamento.Falar {
        var a = acha(c.p, frases.first())
        for (f in frases.drop(1)) a = juntarAchados(a.pedido, acha(a.pedido, f), null, c.loja)
        return a as Andamento.Falar
    }

    private fun Andamento.Falar.ids() = pedido.montagem.achados.map { it.removePrefix("item:") }

    @Test fun osPratosDasDuasMensagensFicamNaTelaENadaVaiAoCarrinho() {
        val a = rajada("quero uma feijoada", "e uma coca")
        assertEquals(listOf("feijoada", "coca"), a.ids())
        assertEquals("Achei no cardápio", a.fala.titulo)
        assertTrue("número digitado antes de ler não vale", a.refeita)
        assertTrue(a.pedido.montagem.carrinho.isEmpty())
        assertEquals(listOf("item:feijoada", "item:coca"), a.pedido.montagem.mostrados.take(2))
        assertEquals(listOf("feijoada", "coca", "frango", "carne"), rajada("feijoada", "coca", "parmegiana").ids().sortedBy { listOf("feijoada", "coca", "frango", "carne").indexOf(it) })
    }

    @Test fun oMesmoPratoDuasVezesContinuaSendoUmaPerguntaSo() {
        val a = rajada("feijoada", "feijoada completa")
        assertEquals(listOf("feijoada"), a.ids()); assertEquals("É esse?", a.fala.titulo)
    }

    @Test fun oQueACasaNaoTemEDitoSemPerderOPratoDeAntes() {
        val a = rajada("feijoada", "suco de maracujá")
        assertTrue(a.fala.avisos.toString(), a.fala.avisos.any { "maracujá" in it })
        assertEquals(listOf("feijoada", "laranja"), a.ids()); assertEquals("Temos também", a.fala.titulo)
        // Ao contrário também: o suco de laranja não passa pelo que falta. O "não achei" da primeira quem leva é a conversa (SegundaMensagemTest).
        val b = rajada("suco de maracujá", "feijoada")
        assertEquals(setOf("feijoada", "laranja"), b.ids().toSet()); assertEquals("Temos também", b.fala.titulo)
    }

    @Test fun aListaAbertaPelaSegundaMensagemNaoApagaOPratoDaPrimeira() {
        val feijoada = acha(c.p, "feijoada")
        val lista = (reexibir(c.p, null, c.loja) as Andamento.Falar).let { it.copy(fala = it.fala.copy(avisos = listOf(TextosDaCasa.naoAchei("lasanha")))) }
        val a = juntarAchados(feijoada.pedido, lista, null, c.loja) as Andamento.Falar
        assertEquals(listOf("feijoada"), a.ids())
        assertEquals(listOf("Não achei *lasanha* no cardápio."), a.fala.avisos)
        assertFalse("sem a lista embaixo, não promete mostrar", a.fala.avisos.any { "Veja" in it })
    }

    @Test fun oQueJaEntrouNoPedidoEDitoParaEleNaoPedirDeNovo() {
        val feijoada = Fechando(casa).comeca().let { f -> f.also { it.p = (acha(f.p, "feijoada") as Andamento.Falar).pedido; it.diz("1") } }
        assertEquals(Tela.CARRINHO, feijoada.p.montagem.tela)
        val a = juntarAchados(feijoada.p, acha(feijoada.p, "e uma coca"), null, c.loja) as Andamento.Falar
        assertEquals(listOf("coca"), a.ids()); assertEquals("Já no pedido: 1x Feijoada completa.", a.fala.topo)
        assertEquals(1, a.pedido.montagem.carrinho.size)
    }

    @Test fun oNumeroDaTelaQueNaoSaiuNaoVaiParaOutraTela() {
        val aviso = "Não achei *lasanha* no cardápio.\n" + Avisos.qualNumero("Feijoada completa", 1)
        assertEquals("Não achei *lasanha* no cardápio.\nTemos *Feijoada completa*.", semNumeroDeOutraTela(aviso, deLista = true))
        assertEquals("Não achei *lasanha* no cardápio.", semNumeroDeOutraTela(aviso, deLista = false))
        assertEquals("", semNumeroDeOutraTela(Avisos.qualNumero("Cheddar", 2), deLista = false))
    }

    @Test fun segundaBuscaCompridaNaoEmpurraOPratoDaPrimeira() {
        val muitas = casa.copy(itens = casa.itens + (1..9).map { Item("refri$it", "pratos", "Refrigerante sabor ${"ABCDEFGHI"[it - 1]}", precoCents = 500, ordem = 10 + it) })
        val f = Fechando(muitas).comeca()
        val um = requireNotNull(procurarNoCardapio(f.p, "quero uma feijoada", null, f.loja, noMenu = true))
        val dois = requireNotNull(procurarNoCardapio(um.pedido, "e um refrigerante", null, f.loja, noMenu = true))
        val achou = (dois as Andamento.Falar).ids(); assertTrue(achou.toString(), achou.size >= 8)
        val a = juntarAchados(um.pedido, dois, null, f.loja) as Andamento.Falar
        assertEquals(listOf("feijoada") + achou, a.ids()); assertEquals("item:feijoada", a.pedido.montagem.mostrados.first())
    }

    @Test fun oQueAcabouEntreAsDuasMensagensEDito() {
        val um = acha(c.p, "feijoada"); val dois = acha(um.pedido, "coca")
        val f = Fechando(casa.copy(itens = casa.itens.map { if (it.id == "feijoada") it.copy(ativo = false) else it }))
        val a = juntarAchados(um.pedido, dois, null, f.loja) as Andamento.Falar
        assertEquals(listOf("coca"), a.ids()); assertEquals(listOf("Acabou agora: Feijoada completa."), a.fala.avisos)
    }

    @Test fun oBlocoDeMaisDeUmaOpcaoTambemNaoVaiParaOutraTela() {
        val bloco = Avisos.maisDeUma(listOf("portuguesa" to listOf("Portuguesa paulista · R$ 46,00: número 2")), listOf("Calabresa · R$ 46,50: número 1"))
        assertEquals("Acabou agora: Pudim.", semNumeroDeOutraTela("Acabou agora: Pudim.\n$bloco", deLista = false))
        assertEquals("", semNumeroDeOutraTela(TelasDoFechamento.paraConfirmar(1), deLista = false))
    }

    @Test fun foraDaBuscaNadaMuda() {
        val coca = acha(c.p, "coca")
        assertEquals(coca, juntarAchados(c.p, coca, null, c.loja))
    }
}
