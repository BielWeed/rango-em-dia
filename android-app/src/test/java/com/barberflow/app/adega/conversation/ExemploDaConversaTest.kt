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
class ExemploDaConversaTest {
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

    @Test fun exemplos() {
        fun cena(t: String, f: () -> Unit) { println("@@T $t"); try { f() } catch (e: Throwable) { println("@@E $e") } }
        fun Papo.diz1(vararg f: String): Papo { for (x in f) { diz(x); println("@@R " + (d.reply as? OrderReply.Texto)?.corpo?.replace("\n", "\u00b6")) }; return this }
        cena("Escreveu errado") { Papo().diz1("oi", "quero uma parmejiana", "ok") }
        cena("Pediu duas") { Papo().diz1("oi", "quero 2 parmegianas", "1") }
        cena("Pediu um tipo") { Papo().diz1("oi", "tem bebida?", "1") }
        cena("Em falta") { Papo(cardapio("parm")).diz1("oi", "parmegiana") }
        cena("A casa não tem") { Papo().diz1("oi", "quero uma feijoada") }
        cena("Vegetariano") { Papo().diz1("oi", "tem opção vegetariana?") }
        cena("Sou vegetariana") { Papo().diz1("oi", "sou vegetariana") }
        cena("Celíaca") { Papo().diz1("oi", "sem glúten") }
        cena("Recado") { Papo().diz1("oi", "arroz bem soltinho por favor") }
        cena("Antes do nome") { Papo(nome = null).diz1("oi", "parmejiana", "Ana") }
        for (f in listOf("ok", "pode seguir", "confima", "👍🏽", "pode ser", "sim?", "ok, mas troca a coca")) cena("No resumo: $f") {
            val p = Papo(); p.diz("oi", "1"); p.diz("1"); p.diz("1"); p.ateOResumo(); println("@@X " + p.fala.replace("\n", "\u00b6")); p.diz(f); println("@@R " + p.fala.replace("\n", "\u00b6"))
        }
    }
}
