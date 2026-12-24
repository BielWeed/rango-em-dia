package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O Pix do pedido ao comprovante: quem pede a chave antes da hora, e a foto que chega em qualquer momento do pedido aberto. */
class OPixInteiroTest {
    private class Papo(var hora: String = "12:00") {
        val cardapio = SampleRestaurante.cardapio("marmita")
        var casa = CasaAgora()
        var abertos: List<Order> = emptyList()
        var pixCancelado: Order? = null
        var naoSaiu = false
        var ajuste: (LojaNoTurno) -> LojaNoTurno = { it }
        private var chaves = 0
        private val conversa = ConversaDoRestaurante { "k${++chaves}" }
        var s = OrderConversationState(orderKey = "k0")
        lateinit var d: OrderDecision.Reply
        val fala: String? get() = (d.reply as OrderReply.Texto?)?.corpo
        val agora: Long get() = Instant.parse("2026-12-25T$hora:00-03:00").toEpochMilli()

        private fun ctx(): OrderTurnContext {
            val instante = Instant.ofEpochMilli(agora)
            val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }.flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 660, 660, 840) } }
            val loja = ajuste(SampleRestaurante.loja(cardapio, instante).copy(casa = casaNoTurno(cardapio, turnos, casa, instante, SampleRestaurante.FUSO)))
            return AdegaTestFixture.context(customer = AdegaTestFixture.confirmedCustomer(), openOrders = abertos, now = agora)
                .copy(loja = loja, closedNoticeDelivered = true, pixCancelado = pixCancelado, screenUndelivered = naoSaiu)
        }

        fun diz(vararg falas: String) = apply { for (f in falas) vai(OrderInput(f, MediaKind.TEXT)) }
        fun manda(tipo: MediaKind, legenda: String = "") = vai(OrderInput(legenda, tipo))
        private fun vai(i: OrderInput) = apply { d = conversa.responder(s, i, ctx()) as OrderDecision.Reply; s = d.next }
    }

    private fun noPagamento(semPix: Boolean = false, hora: String = "12:00") = Papo(hora).apply { if (semPix) ajuste = SEM_PIX }.diz("oi", "1", "1", "2", "1", "1", "pronto", "1", "2")
        .also { assertEquals(Parte.PAGAMENTO, it.s.pedido.parte) }
    private fun noResumo(forma: String, semPix: Boolean = false) = noPagamento(semPix).diz(forma).also { assertEquals(Parte.RESUMO, it.s.pedido.parte) }

    /** "Manda a chave" virava "para mandar um recado, mande 2", e o pedido da chave ia parar no papel da cozinha. */
    @Test fun quemPedeAChaveAntesDeConfirmarSabeQueElaVemDepois() {
        val depois = "A chave Pix vai na próxima mensagem, assim que você confirmar"
        val semPix = "A casa não está aceitando Pix agora."
        for (fala in PEDEM_A_CHAVE) {
            confere("pagamento", fala, noPagamento(), "$depois o pedido.", "*Como vai pagar?*")
            confere("resumo no Pix", fala, noResumo("Pix"), "$depois. Para confirmar, mande 1.", "1 Confirmar")
            for ((forma, dito) in listOf("cartão" to "no cartão", "sem troco" to "em dinheiro"))
                confere("resumo $forma", fala, noResumo(forma), "Este pedido está $dito. Para pagar no Pix, mande 4 e mude o pagamento. $depois.", "4 Mudar entrega ou pagamento")
            confere("observação", fala, noResumo("Pix").diz("2", "sem cebola", "2"), "$depois. Para confirmar, mande 1.", "Observação: sem cebola", ficaNaParte = false)
            confere("observação, sem Pix", fala, noResumo("cartão", semPix = true).diz("2"), semPix, "1 Confirmar", ficaNaParte = false)
            confere("pagamento, sem Pix", fala, noPagamento(semPix = true), semPix, "*Como vai pagar?*")
            confere("resumo, sem Pix", fala, noResumo("cartão", semPix = true), semPix, "1 Confirmar")
        }
    }

    private fun confere(onde: String, fala: String, p: Papo, resposta: String, tela: String, ficaNaParte: Boolean = true) {
        val antes = p.s.pedido; p.diz(fala); val nome = "$onde: $fala: ${p.fala}"
        assertTrue(nome, p.fala!!.startsWith("$resposta\n")); assertTrue(nome, tela in p.fala!!)
        assertEquals(nome, if (ficaNaParte) antes else antes.copy(parte = Parte.RESUMO, mostrados = p.s.pedido.mostrados), p.s.pedido)
        assertEquals("não é erro: $nome", 0, p.s.invalidCount); assertFalse(nome, p.d.unrecognizedInput); assertTrue(nome, p.d.effects.isEmpty())
    }

    /** O outro robô que repete "manda a chave" não vira laço, e passado o teto a frase continua fora do papel da cozinha. */
    @Test fun pedirAChaveTemOTetoDasDuvidas() {
        val p = noResumo("Pix").diz("2"); repeat(5) { p.diz("manda a chave"); assertEquals(0, p.s.invalidCount) }
        p.diz("manda a chave"); assertEquals(1, p.s.invalidCount); assertEquals("", p.s.pedido.observacao)
        p.diz("manda a chave", "manda a chave"); assertEquals("a casa é chamada", OrderStep.HANDOFF, p.s.step); assertEquals("", p.s.pedido.observacao)
    }

    @Test fun outraChaveContinuaSendoRecado() {
        val p = noResumo("Pix").diz("2", "a chave do portão está com o porteiro"); assertEquals("a chave do portão está com o porteiro", p.s.pedido.observacao)
        val junto = noResumo("Pix").diz("2", "sem cebola e manda a chave do cadeado"); assertEquals("sem cebola e manda a chave do cadeado", junto.s.pedido.observacao)
        val noResumo = noResumo("Pix").diz("a chave do portão está com o porteiro"); assertTrue(noResumo.fala, "Para mandar um recado para a casa, mande 2 e escreva." in noResumo.fala!!)
        for (fala in listOf("pix", "no pix")) assertEquals(fala, Pagamento.PIX, noPagamento().diz(fala).s.pedido.pagamento)
    }

    /** O pedido da chave chegou antes de a tela sair, ou depois que a casa fechou: a tela volta e nada é confirmado. */
    @Test fun chavePedidaComATelaPresaOuComACasaFechada() {
        val presa = noResumo("Pix").apply { naoSaiu = true }.diz("manda a chave"); assertTrue(presa.fala, presa.fala!!.startsWith("A chave Pix vai na próxima mensagem"))
        assertTrue("a tela nova precisa sair antes de valer", presa.d.menuRebuilt); assertEquals(Parte.RESUMO, presa.s.pedido.parte)
        val fechou = noPagamento().apply { hora = "14:20" }.diz("manda a chave"); assertTrue(fechou.fala, fechou.fala!!.startsWith("Estamos fechados agora."))
    }

    private companion object {
        val SEM_PIX = { l: LojaNoTurno -> l.copy(pagamentos = setOf(Pagamento.CARTAO, Pagamento.DINHEIRO)) }
        val PEDEM_A_CHAVE = listOf(
            "qual a chave pix?", "manda a chave pix", "qual a chave pra pagar?", "manda a chave", "manda o qr code", "tem pix copia e cola?", "chave", "qual o pix de vocês?", "a chave não chegou",
        )
    }
}
