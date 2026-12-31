package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "E uma coca" na pergunta de outro prato, da rua ou do pagamento. */
class OutroPratoTest {
    private val casa = marmita().let { base ->
        base.copy(categorias = base.categorias + Categoria("bebidas", "c", "Bebidas", ordem = 1), itens = base.itens + Item("coca", "bebidas", "Coca-Cola lata", precoCents = 600))
    }
    private val loja = Fechando(casa).comeca().loja
    private val prato: String = casa.itens.first().id

    private fun quantas(vararg itens: String) = Pedido(montagem = Montagem(tela = Tela.QUANTAS, escolhidos = itens.toList()))

    @Test
    fun naQuantidadeDuasCocasNaoSaoDuasMarmitas() {
        assertTrue(avisoDeOutroPrato("e duas cocas", quantas(prato), loja).orEmpty().startsWith("Ainda não anotei \"e duas cocas\"."))
        // "Duas marmitas" responde a pergunta da marmita, e "duas" também.
        assertNull(avisoDeOutroPrato("duas marmitas", quantas(prato), loja))
        assertNull(avisoDeOutroPrato("duas", quantas(prato), loja))
        assertNull(avisoDeOutroPrato("duas cocas", quantas(prato, "coca"), loja))
    }

    @Test
    fun soPratoAchadoDeVerdade() {
        for (dito in listOf("coca", "e uma coca", "quero uma coca também")) assertTrue(dito, achaPrato(dito, loja))
        for (dito in listOf("tem coca?", "sem coca", "sin", "confima", "pixx", "Rua Bela, 12", "obrigado")) assertFalse(dito, achaPrato(dito, loja))
    }

    @Test
    fun observacaoEListasSeguemComoSempre() {
        assertNull(avisoDeOutroPrato("e uma coca", Pedido(parte = Parte.OBSERVACAO), loja))
        assertNull(avisoDeOutroPrato("e uma coca", Pedido(montagem = Montagem(tela = Tela.ITENS)), loja))
        assertNull(avisoDeOutroPrato("e uma coca", Pedido(montagem = Montagem(tela = Tela.CARRINHO)), loja))
    }

    @Test
    fun oNumeroNaoVaiParaOutraTela() {
        assertEquals("Ainda não anotei \"e uma coca\".", Avisos.semNumeroDeOutraTela("Ainda não anotei \"e uma coca\". Para mudar o pedido, mande 3.", deLista = false))
        assertEquals("Ainda não marquei \"frango\".", Avisos.semNumeroDeOutraTela(avisoDeOpcaoSemLer("frango"), deLista = false))
    }

    @Test
    fun ruaComNomeDeComidaERua() {
        val rua = Pedido(parte = Parte.ENDERECO)
        for (dito in listOf("Rua da Coca, 45", "Avenida Marmita", "Marmita 900", "casa da marmita, fundos")) assertNull(dito, avisoDeOutroPrato(dito, rua, loja))
        assertTrue(avisoDeOutroPrato("e uma coca", rua, loja) != null)
    }

    @Test
    fun vouBuscarComOPedidoJuntoNaoEPratoNovo() {
        for (parte in listOf(Parte.ENDERECO, Parte.PAGAMENTO, Parte.RESUMO)) assertNull(avisoDeOutroPrato("vou buscar, 2 cocas", Pedido(parte = parte), loja))
    }

    @Test
    fun soOPratoEOPedidoDeleNaoSaoRecado() {
        val grelhado = Fechando(casa.copy(itens = casa.itens + Item("file", "bebidas", "Frango grelhado", precoCents = 3_000))).comeca().loja
        for (dito in listOf("coca também", "traz a coca", "2 cocas", "me vê uma coca por favor")) assertTrue(dito, soPedeOPrato(dito, loja))
        assertTrue(soPedeOPrato("frango grelhado", grelhado))
        for (dito in listOf("coca bem quente", "coca com pouco gelo", "coca com gelo por cima", "coca assada")) assertFalse(dito, soPedeOPrato(dito, loja))
        assertFalse(soPedeOPrato("frango grelhado bem passado", grelhado))
    }

    @Test
    fun quantidadeNaFrenteNaoENumeroDaCasa() {
        val rua = Pedido(parte = Parte.ENDERECO)
        for (dito in listOf("2 cocas", "e 2 cocas")) assertTrue(dito, avisoDeOutroPrato(dito, rua, loja) != null)
    }
}
