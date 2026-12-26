package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.ResultadoDaGravacao
import com.barberflow.app.adega.domain.UltimoPedido
import com.barberflow.app.cardapio.Bairro
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pausa
import com.barberflow.app.cardapio.Prazo
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.cardapio.momento
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P79 itens 1 e 2 na conversa: casa sem jeito de receber/pagar chama uma pessoa antes da lista e confirmação sem promessa de aviso. */
class P79CasaNovaConversaTest {

    private fun cardapioMarmitaria(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("marmitas", "Marmitas", TipoCardapio.PRINCIPAL)),
        categorias = listOf(Categoria("cat", "marmitas", "Marmitas")),
        itens = listOf(Item("marmita", "cat", "Marmita M", precoCents = 2_200L)),
    )

    private fun turnos11a14(c: CardapioDaCasa): List<Turno> =
        (1..7).map { Turno("m-$it", c.cardapios.first().id, it, 660, 660, 840) }

    private class Papo(
        var instante: String = "2026-12-25T12:00:00-03:00",
        val cardapio: CardapioDaCasa,
        val turnos: List<Turno>,
        var cliente: CustomerProfile = AdegaTestFixture.confirmedCustomer(),
        var casa: CasaAgora = CasaAgora(),
    ) {
        var abertos: List<Order> = emptyList()
        var ultimo: UltimoPedido? = null
        var ajuste: (LojaNoTurno) -> LojaNoTurno = { it }
        var chaves = 0
        val conversa = ConversaDoRestaurante { "k${++chaves}" }
        var s = OrderConversationState(orderKey = "k0")
        lateinit var d: OrderDecision.Reply
        val fala: String? get() = (d.reply as OrderReply.Texto?)?.corpo
        val agoraMs: Long get() = Instant.parse(instante).toEpochMilli()

        fun ctx(): OrderTurnContext {
            val agora = Instant.parse(instante)
            val loja = ajuste(
                LojaNoTurno(
                    casa = casaNoTurno(cardapio, turnos, casa, agora, SampleRestaurante.FUSO),
                    agora = agora,
                    voltaAs = momento(cardapio.cardapios, turnos, casa, agora, SampleRestaurante.FUSO).voltaAs,
                    nome = "Cantina da Vila",
                    entrega = Prazo(30, 45),
                    retirada = Prazo(20, 30),
                    enderecoDaCasa = "Rua do Mercado, 10",
                    bairros = listOf(Bairro("centro", "Centro", 500)),
                    pagamentos = Pagamento.entries.toSet(),
                    pixChave = "pix@cantinadavila.exemplo",
                ),
            )
            return AdegaTestFixture.context(customer = cliente, openOrders = abertos, now = agora.toEpochMilli()).copy(
                loja = loja,
                closedNoticeDelivered = true,
                ultimo = ultimo,
            )
        }

        fun diz(vararg falas: String): Papo {
            for (f in falas) {
                d = conversa.responder(s, OrderInput(f, MediaKind.TEXT), ctx()) as OrderDecision.Reply
                s = d.next
                d.effects.filterIsInstance<OrderEffect.ConfirmName>().lastOrNull()?.let {
                    cliente = cliente.copy(name = it.name, nameConfirmed = true)
                }
            }
            return this
        }

        fun confirma(fala: String = "1"): OrderDecision.GravarPedido =
            conversa.responder(s, OrderInput(fala, MediaKind.TEXT), ctx()) as OrderDecision.GravarPedido

        fun devolveAoRobo(): Papo {
            s = OrderStateMachine().resumed(s)
            return this
        }
    }

    private fun papo(
        instante: String = "2026-12-25T12:00:00-03:00",
        cliente: CustomerProfile = AdegaTestFixture.confirmedCustomer(),
        casa: CasaAgora = CasaAgora(),
    ): Papo {
        val c = cardapioMarmitaria()
        return Papo(instante = instante, cardapio = c, turnos = turnos11a14(c), cliente = cliente, casa = casa)
    }

    @Test fun semBairroOiNomeEUmaChamaACasaSemMostrarItensEGravaONome() {
        val p = papo(cliente = AdegaTestFixture.newCustomer()).apply {
            ajuste = { it.copy(bairros = emptyList(), retirada = null) }
        }
        p.diz("oi")
        assertEquals(OrderStep.ASK_NAME, p.s.step)
        assertTrue(p.fala.orEmpty(), "Qual é o seu nome?" in p.fala.orEmpty())
        assertFalse(p.fala.orEmpty(), "Marmita" in p.fala.orEmpty())

        p.diz("Ana Paula")
        assertEquals(OrderStep.HANDOFF, p.s.step)
        assertEquals(TextosDaCasa.PESSOA_ANOTA, p.fala)
        assertFalse(p.fala.orEmpty(), "Marmita" in p.fala.orEmpty())
        assertTrue("o nome precisa ser gravado nos efeitos", OrderEffect.ConfirmName("Ana Paula") in p.d.effects)
        assertTrue(OrderEffect.MarkAttention(AttentionReason.HUMAN) in p.d.effects)
        assertTrue(p.cliente.nameConfirmed)
        assertEquals("Ana Paula", p.cliente.name)

        // Devolvendo com 0, o robô lembra do nome e não pergunta de novo; escolher "1" chama a casa sem abrir itens.
        p.devolveAoRobo().diz("0")
        assertEquals(OrderStep.MAIN_MENU, p.s.step)
        assertTrue(p.fala.orEmpty(), "Ana Paula" in p.fala.orEmpty())
        assertFalse(p.fala.orEmpty(), "Qual é o seu nome?" in p.fala.orEmpty())

        p.diz("1")
        assertEquals(OrderStep.HANDOFF, p.s.step)
        assertEquals(TextosDaCasa.PESSOA_ANOTA, p.fala)
        assertFalse(p.fala.orEmpty(), "Marmita" in p.fala.orEmpty())
    }

    @Test fun repetirUltimoSemFormaDePagamentoChamaACasaSemMostrarItens() {
        val montado = papo().diz("oi", "1", "1")
        val linhas = montado.s.pedido.montagem.carrinho
        assertEquals(1, linhas.size)

        val p = papo().apply {
            ajuste = { it.copy(pagamentos = emptySet()) }
            ultimo = UltimoPedido(linhas = linhas, perdidas = emptyList(), habitual = null)
        }
        p.diz("oi", "2")
        assertEquals(OrderStep.HANDOFF, p.s.step)
        assertEquals(TextosDaCasa.PESSOA_ANOTA, p.fala)
        assertTrue(p.s.pedido.montagem.carrinho.isEmpty())
        assertFalse(p.fala.orEmpty(), "Marmita" in p.fala.orEmpty())
    }

    @Test fun queHorasFechaSemBairroRespondeNormal() {
        val p = papo().apply { ajuste = { it.copy(bairros = emptyList(), retirada = null) } }
        p.diz("que horas fecha?")
        assertEquals(OrderStep.MAIN_MENU, p.s.step)
        assertTrue(p.fala.orEmpty(), "14h" in p.fala.orEmpty())
        assertFalse(p.fala.orEmpty(), TextosDaCasa.PESSOA_ANOTA in p.fala.orEmpty())
    }

    @Test fun emPausaESemBairroDizAPausa() {
        val p = papo(casa = CasaAgora(pausa = Pausa.AteEuVoltar)).apply {
            ajuste = { it.copy(bairros = emptyList(), retirada = null) }
        }
        p.diz("oi")
        assertEquals(OrderStep.START, p.s.step)
        assertTrue(p.fala.orEmpty(), "Demos uma pausa nos pedidos." in p.fala.orEmpty())
        assertFalse(p.fala.orEmpty(), TextosDaCasa.PESSOA_ANOTA in p.fala.orEmpty())

        val novo = papo(cliente = AdegaTestFixture.newCustomer(), casa = CasaAgora(pausa = Pausa.AteEuVoltar)).apply {
            ajuste = { it.copy(bairros = emptyList(), retirada = null) }
        }
        novo.diz("oi", "Ana")
        assertEquals(OrderStep.START, novo.s.step)
        assertTrue(novo.fala.orEmpty(), "Demos uma pausa nos pedidos." in novo.fala.orEmpty())
        assertTrue(novo.cliente.nameConfirmed)
    }

    @Test fun soRetiradaLigadaEComPagamentoVende() {
        val p = papo().apply {
            ajuste = { it.copy(entrega = null, bairros = emptyList(), retirada = Prazo(20, 30), pagamentos = setOf(Pagamento.CARTAO)) }
        }
        p.diz("oi", "1")
        assertEquals(OrderStep.PEDIDO, p.s.step)
        assertTrue(p.fala.orEmpty(), "Marmita M" in p.fala.orEmpty())

        p.diz("1", "1")
        assertEquals(Parte.RESUMO, p.s.pedido.parte)
        val gravar = p.confirma("1")
        assertEquals(1, gravar.state.pedido.montagem.carrinho.size)
    }

    @Test fun carrinhoJaMontadoEBairroApagadoNoMeioSegueComTextoAntigo() {
        val p = papo().diz("oi", "1", "1")
        assertEquals(OrderStep.PEDIDO, p.s.step)
        assertEquals(1, p.s.pedido.montagem.carrinho.size)

        p.ajuste = { it.copy(bairros = emptyList(), retirada = null) }
        p.diz("1")
        assertEquals(OrderStep.HANDOFF, p.s.step)
        assertEquals(TextosDaCasa.SO_PESSOA, p.fala)
        assertEquals(1, p.s.pedido.montagem.carrinho.size)
    }

    @Test fun confirmaEMandaMeuPedidoMostraRecebidoEDepoisEmPreparo() {
        val p = papo().apply {
            ajuste = { it.copy(entrega = null, bairros = emptyList(), retirada = Prazo(20, 30), pagamentos = setOf(Pagamento.CARTAO)) }
        }
        p.diz("oi", "1", "1", "1")
        assertEquals(Parte.RESUMO, p.s.pedido.parte)
        val gravar = p.confirma("1")

        val pedidoNovo = Order(
            id = gravar.state.orderKey,
            orderNumber = 1,
            clientId = p.cliente.clientId,
            conversationId = "wa:test",
            status = OrderStatus.NEW,
            subtotalCents = 2_200L,
            depositTotalCents = 0L,
            deliveryFeeCents = 0L,
            totalCents = 2_200L,
            paymentMethod = PaymentMethod.CARD,
            cashChangeForCents = null,
            pixPrepayRequired = false,
            neighborhoodId = null,
            neighborhoodName = "",
            deliveryAddress = "",
            deliveryReference = "",
            hasLocationPin = false,
            customerNameSnapshot = p.cliente.name,
            customerPhoneSnapshot = "",
            isNewCustomer = false,
            containsAlcohol = false,
            age18ConfirmedAt = null,
            needsBottleExchange = false,
            estimatedDeliveryLabel = "20 a 30 min",
            createdAt = p.agoraMs,
            recebimento = Recebimento.RETIRADA,
            previsaoDe = p.agoraMs + 20 * 60_000L,
            previsaoAte = p.agoraMs + 30 * 60_000L,
        )

        val confirmacao = p.conversa.depoisDeGravar(gravar.state, ResultadoDaGravacao.Gravado(pedidoNovo, novo = true), p.ctx())
        val textoConfirmacao = (confirmacao.reply as OrderReply.Texto).corpo
        assertTrue(textoConfirmacao, "A casa vai conferir. Para saber como está, mande *meu pedido*." in textoConfirmacao)
        assertFalse(textoConfirmacao, "avisar por aqui" in textoConfirmacao)

        p.s = confirmacao.next
        p.abertos = listOf(pedidoNovo)
        for (frase in listOf(
            "meu pedido", "oi, meu pedido", "boa tarde meu pedido", "meu pedido por favor", "meu pedido 🙏", "*meu pedido*", "mande *meu pedido*.",
            "ver meu pedido", "como está meu pedido?",
        )) {
            p.s = confirmacao.next
            p.diz(frase)
            assertTrue("'$frase': ${p.fala}", "Recebido. A casa vai conferir." in p.fala.orEmpty())
            assertTrue("'$frase' não cala o robô", p.s.step != OrderStep.HANDOFF)
        }

        p.abertos = listOf(pedidoNovo.copy(status = OrderStatus.ACCEPTED, acceptedAt = p.agoraMs + 60_000L))
        p.diz("meu pedido")
        assertTrue(p.fala.orEmpty(), "Em preparo." in p.fala.orEmpty())
    }

    @Test fun confirmaNoPixMantemChaveSozinhaNaLinhaENovaFrase() {
        val p = papo().apply {
            ajuste = { it.copy(entrega = null, bairros = emptyList(), retirada = Prazo(20, 30), pagamentos = setOf(Pagamento.PIX)) }
        }
        p.diz("oi", "1", "1", "1")
        val gravar = p.confirma("1")
        val pedidoPix = Order(
            id = gravar.state.orderKey,
            orderNumber = 2,
            clientId = p.cliente.clientId,
            conversationId = "wa:test",
            status = OrderStatus.NEW,
            subtotalCents = 2_200L,
            depositTotalCents = 0L,
            deliveryFeeCents = 0L,
            totalCents = 2_200L,
            paymentMethod = PaymentMethod.PIX,
            cashChangeForCents = null,
            pixPrepayRequired = true,
            neighborhoodId = null,
            neighborhoodName = "",
            deliveryAddress = "",
            deliveryReference = "",
            hasLocationPin = false,
            customerNameSnapshot = p.cliente.name,
            customerPhoneSnapshot = "",
            isNewCustomer = false,
            containsAlcohol = false,
            age18ConfirmedAt = null,
            needsBottleExchange = false,
            estimatedDeliveryLabel = "20 a 30 min",
            createdAt = p.agoraMs,
            recebimento = Recebimento.RETIRADA,
            previsaoDe = p.agoraMs + 20 * 60_000L,
            previsaoAte = p.agoraMs + 30 * 60_000L,
        )

        val confirmacao = p.conversa.depoisDeGravar(gravar.state, ResultadoDaGravacao.Gravado(pedidoPix, novo = true), p.ctx())
        val textoConfirmacao = (confirmacao.reply as OrderReply.Texto).corpo
        assertTrue(textoConfirmacao, "A casa vai conferir. Para saber como está, mande *meu pedido*." in textoConfirmacao)
        assertFalse(textoConfirmacao, "avisar por aqui" in textoConfirmacao)
        val chave = "pix@cantinadavila.exemplo"
        assertEquals(listOf(chave), textoConfirmacao.lines().filter { chave in it })
    }
}
