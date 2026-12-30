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
class ExemploSaudacaoTest {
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
                                val r = conversa.responder(s, OrderInput(f, MediaKind.TEXT), ctx)
                if (r !is OrderDecision.Reply) { println("@@R (PEDIDO CONFIRMADO)"); return this }
                d = r
                s = d.next
                d.effects.filterIsInstance<OrderEffect.ConfirmName>().forEach { cliente = cliente.copy(name = it.name, nameConfirmed = true) }
            }
            return this
        }
    }

    private val soltas = listOf("oi", "opa", "e aí", "eae", "opa, e aí", "opa e ai blz", "fala", "fala chefe", "salve", "oii", "oie", "olá", "bom dia", "boa noite", "boa tarde, tudo bem?", "tudo bem?", "blz?", "beleza", "suave", "alô", "ei", "hey", "opa bom dia", "oi, td bem?", "e aí, beleza?", "valeu", "vlw", "obrigado", "tá aí?", "ta ai", "tem alguém aí?", "tem alguem ai", "alguém aí?", "alguem me atende", "tá me ouvindo?", "tem gente?", "opa opa", "eita", "psiu")
    private val comPedido = listOf("opa, tem feijoada?", "e aí, me vê uma feijoada", "opa quero uma parmegiana", "fala chefe, tem x-bacon?", "bom dia, uma coca", "valeu, quero um pudim")

    @Test fun saudacoes() {
        val casa = cardapio()
        val fotos = LinkedHashMap<String, Papo>()
        fun foto(nome: String, p: Papo) { if (nome !in fotos) fotos[nome] = Papo(casa).also { it.s = p.s; it.cliente = p.cliente } }
        val novo = Papo(casa, null); novo.diz("oi"); foto("NOME", novo)
        val p = Papo(casa); p.diz("oi"); foto("MENU", p); p.diz("1"); foto("LISTA", p)
        val b = Papo(casa); b.diz("oi", "feijoada"); foto("E_ESSE", b)
        p.diz("feijoada", "1")
        repeat(16) {
            val g = p.s.pedido
            foto(if (g.parte == Parte.MONTANDO) "MONTANDO_" + g.montagem.tela else g.parte.name, p)
            if (g.parte == Parte.RESUMO) return@repeat
            fun num(vararg r: String) = r.firstNotNullOfOrNull { x -> p.fala.lines().firstOrNull { l -> x in l && l.startsWith("*") }?.substringAfter("*")?.substringBefore("*") }
            p.diz(if (g.parte == Parte.ENDERECO) "Rua das Flores, 120" else num("Fechar", "Entregar", "Centro", "Está certo", "Dinheiro, sem troco", "Dinheiro") ?: "1")
        }
        for ((onde, f) in fotos) for (frase in soltas + comPedido) {
            val q = Papo(casa); q.s = f.s; q.cliente = f.cliente
            println("@@T $onde: $frase")
            try {
                q.diz(frase)
                val igual = if (q.s.pedido == f.s.pedido) "igual" else "MUDOU"
                println("@@R " + q.fala.replace("\n", "\u00b6") + " @pedido=" + igual + " @erros=" + (q.s.invalidCount - f.s.invalidCount) + " @passo=" + q.s.step)
            } catch (e: Throwable) { println("@@E $e") }
        }
    }
}
