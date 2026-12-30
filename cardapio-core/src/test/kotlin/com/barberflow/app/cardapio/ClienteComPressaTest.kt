package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quem lê pouco responde com palavra simples, copia a opção da tela e não rola a mensagem para cima. */
class ClienteComPressaTest {
    private fun noPagamento() = marmitaPronta().faz("Finalizar", "Retirar").also { assertEquals(Parte.PAGAMENTO, it.parte) }

    @Test fun dinheiroCopiadoDaTelaVale() {
        for (sem in listOf("dinheiro sem troco", "Dinheiro, sem troco", "sem troco")) {
            val c = noPagamento().diz(sem); assertEquals(sem, Parte.RESUMO, c.parte); assertEquals(Pagamento.DINHEIRO, c.p.pagamento)
        }
        for (com in listOf("dinheiro com troco", "Dinheiro, com troco.", "com troco")) assertEquals(com, Parte.TROCO, noPagamento().diz(com).parte)
        val duvida = noPagamento().diz("dinheiro"); assertEquals(Parte.PAGAMENTO, duvida.parte)
        assertEquals("Em dinheiro: mande 3 para sem troco ou 4 para com troco.", duvida.avisos)
    }

    @Test fun totalApareceAntesDePagar() {
        assertTrue("*Total: R$ 22,00*\n" in noPagamento().texto)
        val entrega = marmitaPronta().faz("Finalizar", "Entregar", "Centro").diz("Rua das Flores, 120").diz("1")
        assertTrue(entrega.texto, "*Total: R$ 27,00*\n_com a entrega_\n" in entrega.texto)
        assertTrue("*Total: R$ 27,00*\n_com a entrega_\n" in entrega.diz("4").texto)
    }

    /** O exemplo do troco cobre o total que está logo acima dele. */
    @Test fun exemploDoTrocoCobreOTotal() {
        assertTrue("Exemplo: 100." in noPagamento().diz("4").texto)
        val caro = marmitaPronta().faz("Mudar quantidade").diz("5").faz("Finalizar", "Retirar").diz("4")
        assertTrue(caro.texto, "*Total: R$ 110,00*\n\nExemplo: 200." in caro.texto)
        assertEquals("Em dinheiro: mande 3 para sem troco ou 4 para com troco.", noPagamento().diz("com troco para 100").avisos)
    }

    @Test fun naoESimNaMontagem() {
        val sem = Fechando(pizza()).comeca().faz("Pizza", "Grande", "1 3"); assertEquals("bor", sem.p.montagem.etapaId)
        sem.diz("não"); assertEquals(Tela.CARRINHO, sem.p.montagem.tela); assertTrue(sem.p.montagem.carrinho.single().escolhas.porEtapa["bor"].orEmpty().isEmpty())
        val sim = Fechando(pizza()).comeca().faz("Pizza", "Grande", "1 3").diz("sim"); assertEquals("sim não diz qual borda", "bor", sim.p.montagem.etapaId)

        val certo = Fechando(hamburguer().item("xis") { it.copy(retiraveis = it.retiraveis.take(1)) }).comeca().faz("X-salada", "Tirar ingrediente").diz("1")
        certo.faz("Mudar"); if (certo.p.montagem.tela != Tela.INGREDIENTES) certo.diz("${certo.opcoes.indexOfFirst { "ingrediente" in it } + 1}")
        assertTrue(certo.texto, "Está certo assim?" in certo.texto); certo.diz("não"); assertEquals("não diz o que mudar", Tela.INGREDIENTES, certo.p.montagem.tela)
        certo.diz("sim"); assertFalse("sim segue adiante", certo.p.montagem.tela == Tela.INGREDIENTES)

        // "Como você quer?" não se responde com "não"; depois do adicional, "Quer mudar mais alguma coisa?" sim.
        val burguer = Fechando(hamburguer()).comeca().faz("X-salada").diz("não"); assertEquals(Tela.COMO_QUER, burguer.p.montagem.tela)
        burguer.faz("Colocar adicionais", "Bacon,"); assertTrue(burguer.texto, "Quer mudar mais alguma coisa?" in burguer.texto)
        burguer.diz("não"); assertEquals(Tela.CARRINHO, burguer.p.montagem.tela); assertEquals(listOf("adi.bacon"), burguer.p.montagem.carrinho.single().escolhas.porEtapa["adi"])
    }

    @Test fun carrinhoDizQueORestoContinuaLa() {
        val c = Conversa(marmita().comBebidas()).comeca().escolhe("Marmita").escolhe("M,").escolhe("Frango").escolhe("Arroz")
        assertFalse(c.texto, "Já no pedido:" in c.texto)
        c.escolhe("Pedir mais").escolhe("Bebidas").escolhe("Refrigerante"); if (c.m.tela == Tela.QUANTAS) c.diz("1")
        assertTrue(c.texto, "🛒 *Seu pedido até agora*\n\n*1x Refrigerante lata* · R$ 6,00\n\nJá no pedido: 1x Marmita M.\n\n*Subtotal: R$ 28,00*" in c.texto)
    }

    @Test fun erroEmDuasQuantidadesPedeOsNumerosJuntos() {
        val c = Conversa(esfirras()).comeca().escolhe("Carne", "Queijo"); assertEquals(Tela.QUANTAS, c.m.tela)
        c.diz("2 de carne e 3 de queijo"); assertEquals("Mande os 2 números na mesma mensagem, com espaço.", c.avisos)
        assertEquals("Mande os 2 números na mesma mensagem, com espaço.", c.diz("2").avisos)
        assertEquals(Tela.CARRINHO, c.diz("2x 3x").m.tela); assertEquals(listOf(2, 3), c.carrinho.map { it.quantidade })
    }

    /** Com letra grande a mensagem abre no fim: em lista comprida o aviso fica junto do que ele tem de fazer. */
    @Test fun avisoFicaEmbaixoEmListaComprida() {
        fun fala(opcoes: Int) = texto(Fala(avisos = listOf("AVISO"), titulo = "Sabores", opcoes = (1..opcoes).map { OpcaoDaFala("Sabor $it") }, extra = listOf("Mande um número por vez.")))
        assertTrue(fala(10).startsWith("AVISO\n\n*Sabores*"))
        assertTrue(fala(20), fala(20).endsWith("*20*  Sabor 20\n\nAVISO\n\nMande um número por vez.\n\n*0*  Menu principal"))
    }
}
