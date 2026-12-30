package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Tela
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O cliente escreve o que quer, e o robô procura. Nada entra no carrinho por palavra parecida. */
class BuscaNaConversaTest {
    private fun cardapio(vararg emFalta: String) = CardapioDaCasa(
        listOf(Cardapio("c", "Cardápio")),
        listOf(Categoria("pratos", "c", "Pratos"), Categoria("beb", "c", "Bebidas", variosDeUmaVez = true, ordem = 1)),
        listOf(
            Item("parm", "pratos", "Parmegiana de frango", descricao = "Com arroz e fritas", precoCents = 3_200, ordem = 0),
            Item("bife", "pratos", "Bife acebolado", precoCents = 2_800, ordem = 1),
            Item("lasanha", "pratos", "Lasanha de berinjela", descricao = "Prato vegetariano", precoCents = 3_000, ordem = 2),
            Item("refri", "beb", "Refrigerante lata", precoCents = 600),
            Item("suco", "beb", "Suco de laranja", precoCents = 900, ordem = 1),
        ).map { if (it.id in emFalta) it.copy(acabou = Acabou(null)) else it },
    )

    private inner class Papo(val c: CardapioDaCasa = cardapio(), nome: String? = "Ana") {
        val conversa = ConversaDoRestaurante { "k" }
        var cliente = if (nome == null) AdegaTestFixture.newCustomer() else AdegaTestFixture.confirmedCustomer()
        var s = OrderConversationState(orderKey = "k0")
        lateinit var d: OrderDecision.Reply
        val fala: String get() = (d.reply as OrderReply.Texto).corpo
        val m get() = s.pedido.montagem

        fun diz(vararg falas: String): Papo {
            for (f in falas) {
                val agora = Instant.parse("2026-12-25T12:00:00-03:00")
                val turnos = (1..7).map { Turno("t$it", "c", it, 660, 660, 840) }
                val loja = SampleRestaurante.loja(c, agora).copy(casa = casaNoTurno(c, turnos, CasaAgora(), agora, SampleRestaurante.FUSO))
                val ctx = AdegaTestFixture.context(customer = cliente, now = agora.toEpochMilli()).copy(loja = loja)
                d = conversa.responder(s, OrderInput(f, MediaKind.TEXT), ctx) as OrderDecision.Reply
                s = d.next
                d.effects.filterIsInstance<OrderEffect.ConfirmName>().forEach { cliente = cliente.copy(name = it.name, nameConfirmed = true) }
            }
            return this
        }
    }

    @Test fun oMenuConvidaAEscrever() {
        val p = Papo().diz("oi")
        assertTrue(p.fala, p.fala.trimEnd().endsWith(TextosDaCasa.OU_ESCREVA)); assertTrue(TextosDaCasa.soMenu(p.fala))
        assertFalse("não é opção numerada", Regex("\\*6\\*").containsMatchIn(p.fala))
    }

    @Test fun noMenuOProdutoCertoEOErrado() {
        val certo = Papo().diz("oi", "parmegiana"); assertEquals(certo.fala, Tela.BUSCA, certo.m.tela); assertTrue(certo.fala, "É esse?" in certo.fala)
        val erro = Papo().diz("oi", "quero uma parmejiana")
        assertTrue(erro.fala, "Você quis dizer?" in erro.fala); assertTrue(erro.fala, "R$ 32,00" in erro.fala); assertTrue(erro.m.carrinho.isEmpty())
        erro.diz("sin"); assertEquals(Tela.BUSCA, erro.m.tela); assertTrue(erro.m.carrinho.isEmpty())
        erro.diz("sim"); assertFalse(erro.m.tela == Tela.BUSCA)
        val tipo = Papo().diz("oi", "bebida"); assertTrue(tipo.fala, "Refrigerante lata" in tipo.fala && "Suco de laranja" in tipo.fala && "Bife" !in tipo.fala)
    }

    @Test fun emFaltaENaoTem() {
        val falta = Papo(cardapio("parm")).diz("oi", "parmegiana")
        assertTrue(falta.fala, "*Parmegiana de frango* acabou por hoje." in falta.fala); assertTrue(falta.fala, "Bife acebolado" in falta.fala)
        val naoTem = Papo().diz("oi", "quero uma feijoada")
        assertTrue(naoTem.fala, "Não achei *feijoada* no cardápio." in naoTem.fala); assertTrue(naoTem.fala, "Bebidas" in naoTem.fala)
    }

    @Test fun vegetarianoMostraOEscritoESouVegetarianaNao() {
        val p = Papo().diz("oi", "vegetariano")
        assertTrue(p.fala, "Lasanha de berinjela" in p.fala && "Isto é o que está escrito no cardápio" in p.fala); assertFalse(p.fala, "Bife" in p.fala)
        for (f in listOf("sou vegetariana", "sou celíaca", "sem cebola", "tenho alergia a frango")) assertFalse(f, Papo().diz("oi", f).m.tela == Tela.BUSCA)
    }

    @Test fun outroPratoEmEEsseTrocaAProcura() {
        val p = Papo().diz("oi", "parmegiana"); assertTrue(p.fala, "É esse?" in p.fala)
        p.diz("quero lasanha"); assertEquals(p.fala, Tela.BUSCA, p.m.tela)
        assertTrue(p.fala, "Lasanha de berinjela" in p.fala && "Parmegiana" !in p.fala && "Não entendi" !in p.fala); assertTrue(p.m.carrinho.isEmpty())
    }

    /** Quem pediu duas e respondeu "sim" sem aviso receberia uma. */
    @Test fun quantidadeJuntoDoNomeAvisaQueNaoFoiAnotada() {
        for (f in listOf("quero duas parmegianas", "duas parmegianas", "três parmegianas", "2 parmegianas")) {
            val p = Papo().diz("oi", f); assertEquals(f, Tela.BUSCA, p.m.tela)
            assertTrue("$f: ${p.fala}", TextosDaCasa.NAO_ANOTEI in p.fala && "Parmegiana de frango" in p.fala); assertTrue(p.m.carrinho.isEmpty())
        }
        for (f in listOf("quero uma parmegiana", "parmegiana")) assertFalse(f, TextosDaCasa.NAO_ANOTEI in Papo().diz("oi", f).fala)
        // Antes do nome a frase só espera: o aviso vem com o prato, igual ao menu.
        val novo = Papo(nome = null).diz("oi", "quero duas parmegianas"); assertTrue(novo.fala, "qual é o seu nome" in novo.fala)
        novo.diz("Ana"); assertTrue(novo.fala, TextosDaCasa.NAO_ANOTEI in novo.fala && "Parmegiana de frango" in novo.fala)
        Papo(nome = null).diz("oi", "quero uma parmegiana", "Ana").let { assertFalse(it.fala, TextosDaCasa.NAO_ANOTEI in it.fala) }
    }

    @Test fun pratoEmFaltaAntesDoNomeContaQueAcabou() {
        val p = Papo(cardapio("parm"), nome = null).diz("oi", "parmegiana")
        assertTrue(p.fala, "qual é o seu nome" in p.fala)
        p.diz("Ana"); assertTrue(p.fala, "acabou por hoje" in p.fala && "Temos também" in p.fala && "Bife acebolado" in p.fala)
    }

    @Test fun naListaAbertaProcuraNoCardapioInteiro() {
        val p = Papo().diz("oi", "1")
        if (p.m.tela != Tela.ITENS) p.diz("1")
        p.diz("suco"); assertEquals(p.fala, Tela.BUSCA, p.m.tela); assertTrue(p.fala, "Suco de laranja" in p.fala)
    }

    @Test fun produtoNoLugarDoNome() {
        val p = Papo(nome = null).diz("oi", "parmejiana")
        assertFalse("não vira nome", p.cliente.nameConfirmed); assertTrue(p.fala, "qual é o seu nome" in p.fala)
        p.diz("Ana"); assertEquals("Ana", p.cliente.name)
        assertTrue(p.fala, "Prazer, *Ana*" in p.fala && "Você quis dizer?" in p.fala && "Parmegiana de frango" in p.fala)
        assertTrue("quem repete se chama assim", Papo(nome = null).diz("oi", "parmejiana", "Parmejiana").cliente.nameConfirmed)
        assertTrue(Papo(nome = null).diz("oi", "Bia").cliente.nameConfirmed)
    }
}
