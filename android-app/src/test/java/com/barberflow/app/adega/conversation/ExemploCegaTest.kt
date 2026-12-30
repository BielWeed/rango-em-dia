package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Parte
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
class ExemploCegaTest {
    private fun cardapio(vararg emFalta: String) = CardapioDaCasa(
        listOf(Cardapio("c", "Cardápio")),
        listOf(Categoria("pratos", "c", "Pratos"), Categoria("lan", "c", "Lanches", ordem = 1), Categoria("por", "c", "Porções", ordem = 2), Categoria("beb", "c", "Bebidas", variosDeUmaVez = true, ordem = 3), Categoria("sob", "c", "Sobremesas", ordem = 4)),
        listOf(
            Item("parm", "pratos", "Parmegiana de frango", descricao = "Com arroz e fritas", precoCents = 3200, ordem = 0),
            Item("bife", "pratos", "Bife acebolado", descricao = "Com arroz, feijão e salada", precoCents = 2800, ordem = 1),
            Item("strog", "pratos", "Strogonoff de frango", descricao = "Com arroz e batata palha", precoCents = 2900, ordem = 2),
            Item("lasanha", "pratos", "Lasanha de berinjela", descricao = "Prato vegetariano", precoCents = 3000, ordem = 3),
            Item("feij", "pratos", "Feijoada completa", descricao = "Com couve, farofa e laranja", precoCents = 3500, ordem = 4),
            Item("xsalada", "lan", "X-Salada", descricao = "Hambúrguer, queijo, alface e tomate", precoCents = 2000, ordem = 5),
            Item("xbacon", "lan", "X-Bacon", descricao = "Hambúrguer, queijo e bacon", precoCents = 2400, ordem = 6),
            Item("fritas", "por", "Batata frita", descricao = "Porção de 400 g", precoCents = 2200, ordem = 7),
            Item("coca", "beb", "Coca-Cola lata 350 ml", descricao = "", precoCents = 600, ordem = 8),
            Item("guarana", "beb", "Guaraná Antarctica 2 litros", descricao = "", precoCents = 1400, ordem = 9),
            Item("suco", "beb", "Suco de laranja 500 ml", descricao = "", precoCents = 900, ordem = 10),
            Item("agua", "beb", "Água sem gás", descricao = "", precoCents = 400, ordem = 11),
            Item("pudim", "sob", "Pudim de leite", descricao = "", precoCents = 1000, ordem = 12),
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
                println("@@C " + f)
                val r = conversa.responder(s, OrderInput(f, MediaKind.TEXT), ctx)
                if (r !is OrderDecision.Reply) { println("@@R (PEDIDO CONFIRMADO)"); return this }
                d = r
                s = d.next
                d.effects.filterIsInstance<OrderEffect.ConfirmName>().forEach { cliente = cliente.copy(name = it.name, nameConfirmed = true) }
            }
            return this
        }
    }

    private fun Papo.ateOResumo(): Papo {
        repeat(14) {
            val p = s.pedido
            if (p.parte == Parte.RESUMO) return this
            fun num(vararg rotulos: String) = rotulos.firstNotNullOfOrNull { r -> fala.lines().firstOrNull { l -> r in l && l.startsWith("*") }?.substringAfter("*")?.substringBefore("*") }
            diz(if (p.parte == Parte.ENDERECO) "Rua das Flores, 120" else num("Fechar", "Entregar", "Centro", "Está certo", "Pix", "Dinheiro, sem troco") ?: "1")
        }
        return this
    }

    @Test fun cega() {
        val linhas = requireNotNull(javaClass.getResourceAsStream("/cega.txt")).bufferedReader().readLines().filter { it.isNotBlank() }
        for ((onde, antes) in listOf("menu" to listOf("oi"), "cardapio" to listOf("oi", "1"))) for (f in linhas) {
            println("@@T $onde: $f")
            try { val p = Papo(); for (a in antes) p.diz(a); p.diz(f); println("@@R " + (p.d.reply as? OrderReply.Texto)?.corpo?.replace("\n", "\u00b6") + " @carrinho=" + p.m.carrinho.size) } catch (e: Throwable) { println("@@E $e") }
        }
    }
}
