package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.PAGAMENTO_A_CONFERIR
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pausa
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.Tela
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testes ponta a ponta na conversa do restaurante para os 3 itens da frente entregue-cuidado-26:
 * 1) casa toca "Entregue" antes da hora e cliente pergunta sobre a chegada/demora do pedido;
 * 2) recados operacionais ou de cuidado com pagamento chegando ao papel (e bebê chamando a casa + papel);
 * 3) pergunta de restrição no passo do endereço ficando na observação sem sair do passo `ENDERECO`.
 */
class EntregueCuidado26ConversaTest {

    private class Papo(
        var hora: String = "12:00",
        var modelo: String = "marmita",
        passoInicial: OrderStep = OrderStep.START,
    ) {
        var casa = CasaAgora()
        var entregue: Order? = null
        var chaves = 0
        val conversa = ConversaDoRestaurante { "k${++chaves}" }
        var s = OrderConversationState(step = passoInicial, orderKey = "k0")
        lateinit var d: OrderDecision.Reply
        val fala: String? get() = (d.reply as OrderReply.Texto?)?.corpo
        val chamou: Boolean get() = s.step == OrderStep.HANDOFF && OrderEffect.MarkAttention(AttentionReason.HUMAN) in d.effects

        private fun ctx(): OrderTurnContext {
            val cardapio = SampleRestaurante.cardapio(modelo)
            val agora = Instant.parse("2026-12-25T$hora:00-03:00")
            val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
                .flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 660, 660, 840) } }
            val loja = SampleRestaurante.loja(cardapio, agora).copy(
                casa = casaNoTurno(cardapio, turnos, casa, agora, SampleRestaurante.FUSO),
            )
            return AdegaTestFixture.context(
                customer = AdegaTestFixture.confirmedCustomer(),
                openOrders = emptyList(),
                now = agora.toEpochMilli(),
                lastOrder = entregue?.let { OrderWithItems(it, emptyList()) },
            ).copy(loja = loja)
        }

        fun diz(vararg falas: String): Papo {
            for (f in falas) {
                d = conversa.responder(s, OrderInput(f, MediaKind.TEXT), ctx()) as OrderDecision.Reply
                s = d.next
            }
            return this
        }

        fun confirma(fala: String = "1"): Pedido =
            (conversa.responder(s, OrderInput(fala, MediaKind.TEXT), ctx()) as OrderDecision.GravarPedido).state.pedido
    }

    private fun recemEntregue(
        passo: OrderStep = OrderStep.MAIN_MENU,
        hora: String = "12:00",
        haMinutos: Long = 30,
        modelo: String = "marmita",
    ): Papo {
        val agora = Instant.parse("2026-12-25T$hora:00-03:00").toEpochMilli()
        return Papo(hora = hora, modelo = modelo, passoInicial = passo).apply {
            entregue = AdegaTestFixture.sampleOrder(
                id = "ord-14",
                orderNumber = 14,
                status = OrderStatus.DELIVERED,
                paymentMethod = PaymentMethod.CASH,
                createdAt = agora - (haMinutos + 30) * 60_000L,
            ).copy(recebimento = Recebimento.ENTREGA, deliveredAt = agora - haMinutos * 60_000L)
        }
    }

    private fun recemEntregueEmQualquerCasa(passo: OrderStep) = listOf(
        "aberta" to recemEntregue(passo, hora = "12:00", haMinutos = 30),
        "aberta-90m" to recemEntregue(passo, hora = "12:00", haMinutos = 90),
        "fechada" to recemEntregue(passo, hora = "14:30", haMinutos = 45),
        "pausa" to recemEntregue(passo, hora = "12:00", haMinutos = 20).apply { casa = CasaAgora(pausa = Pausa.AteEuVoltar) },
    )

    private fun naEntrega() = Papo("13:50").diz("oi", "1", "1", "2", "1", "1", "pronto", "1").also {
        assertEquals(Parte.RECEBER, it.s.pedido.parte)
    }

    private fun noFechamento(): Map<String, () -> Papo> = mapOf(
        "carrinho" to { Papo("13:50").diz("oi", "1", "1", "2", "1", "1", "pronto").also { assertEquals(Tela.CARRINHO, it.s.pedido.montagem.tela) } },
        "pagamento" to { naEntrega().diz("1", "1", "Rua das Flores, 120", "1").also { assertEquals(Parte.PAGAMENTO, it.s.pedido.parte) } },
        "troco" to { naEntrega().diz("1", "1", "Rua das Flores, 120", "1", "4").also { assertEquals(Parte.TROCO, it.s.pedido.parte) } },
        "resumo" to { naEntrega().diz("1", "1", "Rua das Flores, 120", "1", "1").also { assertEquals(Parte.RESUMO, it.s.pedido.parte) } },
    )

    private val passosParados = listOf(OrderStep.START, OrderStep.MAIN_MENU, OrderStep.COMPLETE)
    private val marca = " $PAGAMENTO_A_CONFERIR"

    // ---- Item 1: Casa toca "Entregue" antes da hora

    @Test fun perguntaCurtaSobrePedidoRecemEntregueChamaACasaComSom() {
        val esperado = TextosDaCasa.entregueNaoChegou(14)
        val perguntas = listOf(
            "vai demorar?",
            "tá pronto?",
            "ta pronto?",
            "tá vindo?",
            "ta vindo?",
            "saiu pra entrega?",
            "ja saiu?",
            "cadê?",
            "cade?",
            "chegou?",
            "demora muito?",
            "já chegou?",
            "chegou já?",
            "tá chegando?",
            "vai chegar?",
            "vai chegar logo?",
            "falta muito?",
            "pronto?",
            "oi, vai demorar?",
            "vai demorar meu pedido?",
            "o entregador chegou?",
        )
        for (passo in passosParados) {
            for (fala in perguntas) {
                for ((nomeCasa, p) in recemEntregueEmQualquerCasa(passo)) {
                    p.diz(fala)
                    assertEquals("$nomeCasa | $passo | $fala", esperado, p.fala)
                    assertTrue("$nomeCasa | $passo | $fala deve chamar a casa", p.chamou)
                    assertFalse("$nomeCasa | $passo | $fala não pode ir para bandeja sem som", OrderEffect.DeixaNaBandeja in p.d.effects)
                }
            }
        }
        // Outros cardápios (pizza, pastel) seguem o mesmo comportamento.
        for ((modelo, fala) in listOf("pizza" to "vai demorar minha pizza?", "pastel" to "meu pastel tá pronto?")) {
            val p = recemEntregue(OrderStep.COMPLETE, modelo = modelo).diz(fala)
            assertEquals("$modelo | $fala", esperado, p.fala)
            assertTrue("$modelo | $fala", p.chamou)
        }
    }

    @Test fun elogiosAgradecimentosEAgradoDepoisDaEntregaNaoChamamComSom() {
        val silenciosos = listOf(
            "obrigado",
            "chegou tudo ótimo",
            "muito bom",
            "adorei",
            "chegou sim",
            "chegou agorinha, obrigada",
            "demorou mas chegou",
        )
        for (passo in passosParados) {
            for (fala in silenciosos) {
                val p = recemEntregue(passo).diz(fala)
                assertNull("$passo | $fala deve calar", p.fala)
                assertTrue("$passo | $fala sem efeitos", p.d.effects.isEmpty())
                assertFalse("$passo | $fala não chama a casa", p.chamou)
            }
            val bandeja = recemEntregue(passo).diz("arrasou hein")
            assertEquals("$passo | arrasou hein", TextosDaCasa.DEIXEI, bandeja.fala)
            assertEquals("$passo | arrasou hein", listOf(OrderEffect.DeixaNaBandeja), bandeja.d.effects)
            assertFalse("$passo | arrasou hein", bandeja.chamou)
        }
    }

    @Test fun perguntasDeCompraNovaEComandosDepoisDaEntregaContinuamComORobo() {
        val compras = listOf(
            "qual o cardápio?",
            "aceita pix?",
            "tem pizza?",
            "0",
            "oi",
            "quanto tempo demora?",
            "quanto tempo demora a entrega?",
            "vai demorar pra entregar no Centro?",
            "demora muito se eu pedir agora?",
            "que horas abre?",
            "já saiu o almoço de hoje?",
            "3",
            "meu pedido",
            "status",
        )
        for (passo in passosParados) {
            for (fala in compras) {
                val p = recemEntregue(passo).diz(fala)
                assertFalse("$passo | $fala não chama a casa", p.chamou)
                assertTrue("$passo | $fala sem atenção", p.d.effects.isEmpty())
            }
        }
        // Passada a janela de 4 horas, volta a responder prazo normal de compra nova.
        val antigo = recemEntregue(OrderStep.MAIN_MENU, haMinutos = 241).diz("vai demorar?")
        assertFalse("entregue antigo não chama a casa", antigo.chamou)
        assertTrue(antigo.fala.orEmpty(), "consta como entregue" !in antigo.fala.orEmpty())
    }

    @Test fun saudeAlergiaEPixContinuamComPrecedenciaNoEntregue() {
        assertEquals(TextosDaCasa.PASSOU_MAL, recemEntregue().diz("vai demorar? tô passando mal").fala)
        assertEquals(TextosDaCasa.ALERGIA, recemEntregue().diz("vai demorar? tenho alergia a camarão").fala)
        assertEquals(TextosDaCasa.PESSOA, recemEntregue().diz("cadê meu pix?").fala)
    }

    // ---- Item 2: Recados operacionais ou de cuidado com pagamento na conversa

    @Test fun recadosComPagamentoVaoAoPapelNaConversaEFrasesPurasNao() {
        val operacionais = listOf(
            "pago em dinheiro, manda pouco",
            "ja paguei, vou buscar",
            "já paguei, vou retirar",
            "pago no cartao, o endereco e novo",
            "pago no pix, meu filho tem problema",
            "ja paguei, estou na porta",
            "ja paguei, espera na porta",
        )
        for ((passo, abre) in noFechamento() + ("menu" to { Papo("13:50").diz("oi") })) {
            for (fala in operacionais) {
                val p = abre().diz(fala)
                assertEquals("$passo | $fala | ${p.fala}", fala + marca, p.s.pedido.observacao)
            }
            for (bebe in listOf("ja paguei, e pro meu bebe", "já paguei, é pro meu bebê")) {
                val p = abre().diz(bebe)
                assertTrue("$passo | $bebe deve chamar a casa", p.chamou)
                assertEquals("$passo | $bebe | ${p.fala}", bebe + marca, p.s.pedido.observacao)
            }
            for (pura in listOf(
                "pago no pix",
                "vou pagar no cartao",
                "ja paguei",
                "meu filho já pagou",
                "cobraram a taxa e eu fui buscar",
                "vou pagar um pouco no pix e um pouco no dinheiro",
                "espera um pouco",
                "espera um pouquinho",
                "vou pagar daqui a pouco",
                "o pix deu problema",
                "meu cartao deu problema",
                "pago na porta",
                "vou pagar na porta",
                "vou pagar no cartao novo",
            )) {
                val p = abre().diz(pura)
                assertEquals("$passo | $pura não deve sujar papel", "", p.s.pedido.observacao)
            }
        }
    }

    // ---- Item 3: Pergunta de restrição no passo do endereço na conversa

    @Test fun perguntaDeRestricaoNoEnderecoGuardaNaConversaESegueParaOEndereco() {
        val perguntas = listOf(
            "pode vir sem pimenta?",
            "da pra mandar sem cebola?",
            "dá pra fazer sem cebola?",
            "pode tirar o alho?",
            "pode mandar sem sal?",
            "pode entregar sem pimenta?",
        )
        for (fala in perguntas) {
            val p = naEntrega().diz("1", "1")
            assertEquals(Parte.ENDERECO, p.s.pedido.parte)
            p.diz(fala)
            assertEquals("$fala: fica em PEDIDO", OrderStep.PEDIDO, p.s.step)
            assertEquals("$fala: mantém passo ENDERECO", Parte.ENDERECO, p.s.pedido.parte)
            assertNull("$fala: não grava como rua", p.s.pedido.endereco)
            assertEquals("$fala: guarda na observação", fala, p.s.pedido.observacao)
            assertFalse("$fala: não chama a casa", p.chamou)
            assertTrue("$fala | ${p.fala}", TextosDaCasa.vaiComoRecado(fala) in p.fala.orEmpty())

            // Digita o endereço em seguida e conclui o pedido sem perder a observação.
            p.diz("Rua das Flores, 120", "1", "1")
            assertEquals("$fala: chegou ao resumo", Parte.RESUMO, p.s.pedido.parte)
            assertTrue("$fala | ${p.fala}", "Observação: $fala" in p.fala.orEmpty())
            assertEquals(fala, p.confirma().observacao)
        }
    }

    @Test fun duvidasReaisSobreEntregaNoPassoDoEnderecoContinuamSemSujarObservacao() {
        for (duvida in listOf(
            "voces entregam no centro?",
            "qual a taxa?",
            "pode retirar aí?",
            "dá pra retirar no local?",
            "tem como retirar na loja?",
            "dá pra tirar a taxa?",
            "pode tirar o frete?",
            "pode tirar uma dúvida?",
            "pode ser sem entrega?",
        )) {
            val p = naEntrega().diz("1", "1").diz(duvida)
            assertEquals("$duvida: fica em PEDIDO", OrderStep.PEDIDO, p.s.step)
            assertEquals("$duvida: mantém passo ENDERECO", Parte.ENDERECO, p.s.pedido.parte)
            assertNull("$duvida: não grava como rua", p.s.pedido.endereco)
            assertEquals("$duvida: não suja observação", "", p.s.pedido.observacao)
            assertFalse("$duvida: não chama a casa", p.chamou)
        }
    }
}
