package com.barberflow.app.adega.ui

import com.barberflow.app.adega.conversation.PedidoCodec
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.adega.domain.TaxasDeEntrega
import com.barberflow.app.adega.domain.diaDeVenda
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.cardapio.DetalheDaEtapa
import com.barberflow.app.cardapio.Escolhas
import com.barberflow.app.cardapio.Jeito
import com.barberflow.app.cardapio.LinhaDoCarrinho
import com.barberflow.app.cardapio.OpcaoEscolhida
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.Retiravel
import com.barberflow.app.cardapio.Retrato
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.data.HandoffRow
import com.barberflow.app.data.MessagingBindingEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class OrderPresentationTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val thursday = LocalDate.of(2026, 12, 17)
    private val friday = LocalDate.of(2026, 12, 18)

    private fun epochMs(date: LocalDate, hour: Int, minute: Int, second: Int = 0): Long =
        ZonedDateTime.of(date, LocalTime.of(hour, minute, second), zone).toInstant().toEpochMilli()

    private fun pngOrder24(
        status: OrderStatus = OrderStatus.NEW,
        paymentMethod: PaymentMethod = PaymentMethod.CASH,
        cashChangeForCents: Long? = 10_000L,
        createdAt: Long = epochMs(thursday, 21, 38),
    ): OrderWithItems {
        val heineken = OrderItem(
            id = "o24:0",
            orderId = "ord-24",
            productId = "p-hnk",
            variantId = "v-fardo",
            productNameSnapshot = "Heineken 350 ml",
            variantLabelSnapshot = "fardo c/ 12",
            temperature = Temperature.COLD,
            quantity = 1,
            unitPriceCents = 6990L,
            lineTotalCents = 6990L,
            isAlcoholicSnapshot = true,
            hasReturnableDepositSnapshot = false,
            customerBringsDeposit = null,
            depositUnitCentsSnapshot = 0L,
            depositLineTotalCents = 0L,
        )
        val gelo = OrderItem(
            id = "o24:1",
            orderId = "ord-24",
            productId = "p-gelo",
            variantId = "v-gelo",
            productNameSnapshot = "Gelo 5 kg",
            variantLabelSnapshot = "",
            temperature = Temperature.NONE,
            quantity = 1,
            unitPriceCents = 1400L,
            lineTotalCents = 1400L,
            isAlcoholicSnapshot = false,
            hasReturnableDepositSnapshot = false,
            customerBringsDeposit = null,
            depositUnitCentsSnapshot = 0L,
            depositLineTotalCents = 0L,
        )
        val order = Order(
            id = "ord-24",
            orderNumber = 24,
            clientId = "cli-ana",
            conversationId = "wa:ana",
            status = status,
            subtotalCents = 8390L,
            depositTotalCents = 0L,
            deliveryFeeCents = 600L,
            totalCents = 8990L,
            paymentMethod = paymentMethod,
            cashChangeForCents = if (paymentMethod == PaymentMethod.CASH) cashChangeForCents else null,
            pixPrepayRequired = false,
            neighborhoodId = "b-jardim",
            neighborhoodName = "Jardim América",
            deliveryAddress = "Rua das Flores, 120",
            deliveryReference = "portão azul",
            hasLocationPin = false,
            customerNameSnapshot = "Ana Paula",
            customerPhoneSnapshot = "5534999990000",
            isNewCustomer = true,
            containsAlcohol = true,
            age18ConfirmedAt = createdAt - 60_000L,
            needsBottleExchange = false,
            estimatedDeliveryLabel = "30 a 45 min",
            createdAt = createdAt,
        )
        return OrderWithItems(order, listOf(heineken, gelo))
    }

    private fun simpleOrder(
        id: String,
        number: Int,
        status: OrderStatus,
        totalCents: Long,
        paymentMethod: PaymentMethod = PaymentMethod.PIX,
        createdAt: Long,
        acceptedAt: Long? = null,
        dispatchedAt: Long? = null,
        deliveredAt: Long? = null,
        cancelledAt: Long? = null,
    ): OrderWithItems {
        val item = OrderItem(
            id = "$id:0",
            orderId = id,
            productId = "p-1",
            variantId = "v-1",
            productNameSnapshot = "Produto",
            variantLabelSnapshot = "",
            temperature = Temperature.NONE,
            quantity = 1,
            unitPriceCents = totalCents,
            lineTotalCents = totalCents,
            isAlcoholicSnapshot = false,
            hasReturnableDepositSnapshot = false,
            customerBringsDeposit = null,
            depositUnitCentsSnapshot = 0L,
            depositLineTotalCents = 0L,
        )
        val order = Order(
            id = id,
            orderNumber = number,
            clientId = "cli-1",
            conversationId = "wa:1",
            status = status,
            subtotalCents = totalCents,
            depositTotalCents = 0L,
            deliveryFeeCents = 0L,
            totalCents = totalCents,
            paymentMethod = paymentMethod,
            cashChangeForCents = null,
            pixPrepayRequired = false,
            neighborhoodId = "b-centro",
            neighborhoodName = "Centro",
            deliveryAddress = "Rua A, 10",
            deliveryReference = "",
            hasLocationPin = false,
            customerNameSnapshot = "Lucas",
            customerPhoneSnapshot = "",
            isNewCustomer = false,
            containsAlcohol = false,
            age18ConfirmedAt = null,
            needsBottleExchange = false,
            estimatedDeliveryLabel = "30 a 45 min",
            createdAt = createdAt,
            acceptedAt = acceptedAt,
            dispatchedAt = dispatchedAt,
            deliveredAt = deliveredAt,
            cancelledAt = cancelledAt,
        )
        return OrderWithItems(order, listOf(item))
    }

    @Test
    fun `card shows png lines`() {
        val order = pngOrder24()
        val now = epochMs(thursday, 21, 40)

        val card = orderCardModel(order, now, zone)

        assertEquals("ord-24", card.orderId)
        assertEquals("#24 · 21:38 · há 2 min", card.header)
        assertEquals("NOVO", card.statusLabel)
        assertEquals("Ana Paula", card.customerName)
        assertEquals(
            listOf(
                "1× Heineken 350 ml · fardo c/ 12 · gelada",
                "1× Gelo 5 kg",
            ),
            card.itemLines,
        )
        assertEquals("Jardim América · Rua das Flores, 120 — portão azul", card.addressLine)
        assertEquals("Dinheiro · troco p/ R$ 100", card.paymentChip)
        assertEquals(listOf(OrderBadge.NEW_CUSTOMER, OrderBadge.CHECK_ID), card.badges)
        assertEquals("R$ 89,90", card.totalText)
    }

    /** Pastel e esfirra de carne, com uma pergunta de sim ou não, do jeito que ficam gravados. */
    @Test
    fun `card and sheet tell the repeated name by its category and the bare answer by its question`() {
        val base = pngOrder24(); val now = epochMs(thursday, 21, 40)
        fun item(id: String, categoria: String, pergunta: Boolean) = base.items[1].copy(
            id = id, productNameSnapshot = "Carne", variantLabelSnapshot = if (pergunta) "Sim." else "",
            detailsJson = """{"itemId":"$id","cardapioId":"c","escolhas":{"porEtapa":{},"sem":[]},"quantidade":1,"unidadeCents":1400,"nome":"Carne","categoria":"$categoria","alcool":false,"temEtapas":$pergunta,"detalhes":[""" +
                (if (pergunta) """{"etapaId":"t","etapa":"Quer talher?","jeito":"LISTA","opcoes":[{"id":"s","nome":"Sim"}]}""" else "") + """],"retiraveis":[]}""",
        )
        val o = base.copy(items = listOf(item("a", "Pastéis", pergunta = true), item("b", "Esfirras", pergunta = false)))
        assertEquals(listOf("1× Carne (Pastéis) · Quer talher: sim.", "1× Carne (Esfirras)"), orderCardModel(o, now, zone).itemLines)
        val folha = orderSheetModel(o, now, zone)
        assertEquals(listOf("1× Carne (Pastéis)", "1× Carne (Esfirras)"), folha.lines.take(2).map { it.first })
        assertEquals(listOf(listOf("Quer talher: sim"), emptyList()), folha.details.map { d -> d.map { it.texto } })
    }

    @Test
    fun `elapsed minutes disappear after 59 minutes`() {
        val order = pngOrder24(createdAt = epochMs(thursday, 21, 38))

        assertEquals("#24 · 21:38 · há 59 min", orderCardModel(order, epochMs(thursday, 22, 37), zone).header)
        assertEquals("#24 · 21:38", orderCardModel(order, epochMs(thursday, 22, 38), zone).header)
        assertEquals("#24 · 21:38", orderCardModel(order, epochMs(thursday, 21, 38), zone).header)
    }

    @Test
    fun `actions follow status`() {
        val now = epochMs(thursday, 21, 40)

        assertEquals(
            listOf(OrderAction.REJECT, OrderAction.ACCEPT),
            orderCardModel(pngOrder24(status = OrderStatus.NEW), now, zone).actions,
        )
        assertEquals(
            listOf(OrderAction.DISPATCH, OrderAction.SEND_TO_KITCHEN, OrderAction.SEND_TO_COURIER, OrderAction.CANCEL),
            orderCardModel(pngOrder24(status = OrderStatus.ACCEPTED), now, zone).actions,
        )
        assertEquals(
            listOf(
                OrderAction.DELIVER,
                OrderAction.NOTIFY_CUSTOMER,
                OrderAction.SEND_TO_COURIER,
                OrderAction.CANCEL,
            ),
            orderCardModel(pngOrder24(status = OrderStatus.OUT_FOR_DELIVERY), now, zone).actions,
        )
        assertEquals(
            emptyList<OrderAction>(),
            orderCardModel(pngOrder24(status = OrderStatus.DELIVERED), now, zone).actions,
        )
        assertEquals(
            emptyList<OrderAction>(),
            orderCardModel(pngOrder24(status = OrderStatus.CANCELLED), now, zone).actions,
        )
    }

    @Test
    fun `sheet payment line shows change due`() {
        val now = epochMs(thursday, 21, 40)
        val sheet = orderSheetModel(pngOrder24(), now, zone)

        assertEquals("Dinheiro · levar troco de R$ 10,10", sheet.paymentLine)
        assertEquals("R$ 89,90", sheet.totalText)
        assertEquals(
            "CONFERIR DOCUMENTO com foto na entrega: tem bebida alcoólica.",
            sheet.documentWarning,
        )
        assertEquals(OrderAction.ACCEPT, sheet.primaryAction)
        assertEquals(
            listOf(
                "1× Heineken 350 ml · fardo c/ 12 · gelada" to "R$ 69,90",
                "1× Gelo 5 kg" to "R$ 14,00",
                "Entrega Jardim América" to "R$ 6,00",
            ),
            sheet.lines,
        )
        assertEquals(
            listOf(
                "Novo" to StepState.CURRENT,
                "Em preparo" to StepState.TODO,
                "Saiu" to StepState.TODO,
                "Entregue" to StepState.TODO,
            ),
            sheet.steps,
        )

        val noChange = orderSheetModel(pngOrder24(cashChangeForCents = null), now, zone)
        assertEquals("Dinheiro (sem troco)", noChange.paymentLine)

        val card = orderSheetModel(pngOrder24(paymentMethod = PaymentMethod.CARD), now, zone)
        assertEquals("Cartão na maquininha (levar maquininha)", card.paymentLine)

        val cancelled = orderSheetModel(pngOrder24(status = OrderStatus.CANCELLED), now, zone)
        assertEquals(
            listOf(
                "Novo" to StepState.TODO,
                "Em preparo" to StepState.TODO,
                "Saiu" to StepState.TODO,
                "Entregue" to StepState.TODO,
            ),
            cancelled.steps,
        )
        assertNull(cancelled.primaryAction)
    }

    @Test
    fun `note promise and lateness are on the card`() {
        val base = pngOrder24()
        val o = base.copy(order = base.order.copy(observacao = " cortar em 12 ", previsaoAte = epochMs(thursday, 22, 20)))
        val card = orderCardModel(o, epochMs(thursday, 22, 20), zone)
        assertEquals("cortar em 12", card.note); assertEquals("Prometido até 22:20", card.promise); assertEquals(false, card.late)
        val late = orderCardModel(o, epochMs(thursday, 22, 21), zone)
        assertEquals("ATRASADO: prometido até 22:20", late.promise); assertEquals(true, late.late)
        val cedo = o.copy(order = o.order.copy(previsaoDe = epochMs(thursday, 21, 50)))
        assertEquals("Prometido entre 21:50 e 22:20", orderCardModel(cedo, epochMs(thursday, 21, 0), zone).promise)
        val naRua = o.copy(order = cedo.order.copy(status = OrderStatus.OUT_FOR_DELIVERY))
        for (minuto in listOf(0, 20)) assertNull("na rua, no prazo", orderCardModel(naRua, epochMs(thursday, 22, minuto), zone).promise)
        val vencido = orderCardModel(naRua, epochMs(thursday, 22, 21), zone)
        assertEquals("Prometido até 22h20. Já chegou?", vencido.promise); assertEquals("cor normal, sem ATRASADO", false, vencido.late)
        assertNull("retirada pronta espera o cliente", orderCardModel(naRua.copy(order = naRua.order.copy(recebimento = Recebimento.RETIRADA)), epochMs(thursday, 23, 0), zone).promise)
        assertNull("entregue", orderCardModel(naRua.copy(order = naRua.order.copy(status = OrderStatus.DELIVERED)), epochMs(thursday, 23, 0), zone).promise)
        assertNull("pedido antigo, sem previsão", orderCardModel(naRua.copy(order = naRua.order.copy(previsaoAte = null)), epochMs(thursday, 23, 0), zone).promise)
        assertNull(orderCardModel(base, epochMs(thursday, 21, 40), zone).note)
    }

    @Test
    fun `cancelling reminds the house of who already has the order`() {
        val pedido = pngOrder24().order
        fun avisar(status: OrderStatus, cozinha: Boolean, recebimento: Recebimento = Recebimento.ENTREGA) =
            quemAvisarDoCancelamento(pedido.copy(status = status, recebimento = recebimento), mandaParaCozinha = cozinha)
        assertEquals("Avise a cozinha.", avisar(OrderStatus.ACCEPTED, cozinha = true))
        assertEquals("Avise a cozinha.", avisar(OrderStatus.ACCEPTED, cozinha = true, Recebimento.RETIRADA))
        assertNull("a casa não manda para a cozinha", avisar(OrderStatus.ACCEPTED, cozinha = false))
        for (cozinha in listOf(true, false)) {
            assertEquals("Avise o entregador.", avisar(OrderStatus.OUT_FOR_DELIVERY, cozinha))
            assertNull("pronto no balcão: ninguém saiu com ele", avisar(OrderStatus.OUT_FOR_DELIVERY, cozinha, Recebimento.RETIRADA))
            assertNull("ninguém começou", avisar(OrderStatus.NEW, cozinha))
        }
    }

    @Test
    fun `pickup never talks about delivery`() {
        val base = pngOrder24()
        fun pickup(status: OrderStatus, pay: PaymentMethod = PaymentMethod.CASH) = base.copy(order = base.order.copy(
            status = status, recebimento = Recebimento.RETIRADA, deliveryFeeCents = 0L, totalCents = 8390L, neighborhoodId = null, neighborhoodName = "",
            deliveryAddress = "", deliveryReference = "", paymentMethod = pay, cashChangeForCents = if (pay == PaymentMethod.CASH) 10_000L else null,
        ))
        val now = epochMs(thursday, 21, 40)
        for (status in OrderStatus.entries) for (pay in PaymentMethod.entries) {
            val s = orderSheetModel(pickup(status, pay), now, zone)
            val tudo = (listOf(s.card.statusLabel, s.paymentLine, s.addressBlock, s.documentWarning) + s.steps.map { it.first } + s.lines.map { it.first }).joinToString("|").replace("ANTES DE ENTREGAR", "") // na mão de quem veio buscar
            for (ruim in listOf("Entrega ", "ENTREGA", "SAIU", "Saiu", "na entrega", "levar", "SAIR", "Entregue")) assertFalse("$status $pay: $ruim em $tudo", tudo.contains(ruim))
            assertFalse(OrderAction.SEND_TO_COURIER in s.card.actions); assertTrue(OrderBadge.PICKUP in s.card.badges)
        }
        assertEquals("Dinheiro · separar troco de R$ 16,10", orderSheetModel(pickup(OrderStatus.NEW), now, zone).paymentLine)
        assertEquals("PRONTO PARA RETIRAR", orderCardModel(pickup(OrderStatus.OUT_FOR_DELIVERY), now, zone).statusLabel)
        assertEquals("Pedido #24 pronto para retirar.", statusMovedMessage(24, OrderStatus.OUT_FOR_DELIVERY, pickup = true))
    }

    @Test
    fun `sheet shows deposit line only when deposit is charged`() {
        val now = epochMs(thursday, 21, 40)
        val litrao = OrderItem(
            id = "dep:0",
            orderId = "ord-dep",
            productId = "p-brahma",
            variantId = "v-litrao",
            productNameSnapshot = "Brahma Litrão",
            variantLabelSnapshot = "1 L",
            temperature = Temperature.COLD,
            quantity = 2,
            unitPriceCents = 999L,
            lineTotalCents = 1998L,
            isAlcoholicSnapshot = true,
            hasReturnableDepositSnapshot = true,
            customerBringsDeposit = false,
            depositUnitCentsSnapshot = 800L,
            depositLineTotalCents = 1600L,
        )
        val order = Order(
            id = "ord-dep",
            orderNumber = 25,
            clientId = "cli-1",
            conversationId = "wa:1",
            status = OrderStatus.ACCEPTED,
            subtotalCents = 1998L,
            depositTotalCents = 1600L,
            deliveryFeeCents = 500L,
            totalCents = 4098L,
            paymentMethod = PaymentMethod.CARD,
            cashChangeForCents = null,
            pixPrepayRequired = false,
            neighborhoodId = "b-centro",
            neighborhoodName = "Centro",
            deliveryAddress = "Rua B, 40",
            deliveryReference = "",
            hasLocationPin = false,
            customerNameSnapshot = "Carlos",
            customerPhoneSnapshot = "",
            isNewCustomer = false,
            containsAlcohol = true,
            age18ConfirmedAt = now - 60_000L,
            needsBottleExchange = false,
            estimatedDeliveryLabel = "30 a 45 min",
            createdAt = now - 120_000L,
        )

        val sheet = orderSheetModel(OrderWithItems(order, listOf(litrao)), now, zone)

        assertEquals(
            listOf(
                "2× Brahma Litrão · 1 L · gelada" to "R$ 19,98",
                "Entrega Centro" to "R$ 5,00",
                "Casco (2)" to "R$ 16,00",
            ),
            sheet.lines,
        )
        assertEquals(OrderAction.DISPATCH, sheet.primaryAction)
    }

    @Test
    fun `pix order asks to check bank`() {
        val now = epochMs(thursday, 21, 40)
        val pixOrder = pngOrder24(paymentMethod = PaymentMethod.PIX)

        val card = orderCardModel(pixOrder, now, zone)
        val sheet = orderSheetModel(pixOrder, now, zone)

        assertEquals("Pix", card.paymentChip)
        assertEquals(
            listOf(OrderBadge.NEW_CUSTOMER, OrderBadge.CHECK_ID, OrderBadge.PIX_CHECK),
            card.badges,
        )
        assertEquals("Pix — CONFERIR NO BANCO ANTES DE SAIR", sheet.paymentLine)
    }

    /** A folha diz que a conta é dividida, e nenhuma conta de troco sobre o total. */
    @Test
    fun `split payment says the same on the card and on the sheet`() {
        val now = epochMs(thursday, 21, 40)
        fun pedido(recado: String, forma: PaymentMethod = PaymentMethod.CASH, status: OrderStatus = OrderStatus.NEW) = pngOrder24(status = status, paymentMethod = forma, cashChangeForCents = null).let { it.copy(order = it.order.copy(observacao = recado)) }
        val recado = "2 no pix e 2 em dinheiro, troco pra 100"
        for (forma in listOf(PaymentMethod.CASH, PaymentMethod.PIX)) {
            val card = orderCardModel(pedido(recado, forma), now, zone); assertEquals("Pagamento dividido", card.paymentChip); assertTrue(OrderBadge.PIX_CHECK in card.badges)
            assertEquals("PAGAMENTO DIVIDIDO, veja a observação.\nPix — CONFERIR NO BANCO ANTES DE SAIR", orderSheetModel(pedido(recado, forma), now, zone).paymentLine)
        }
        assertEquals("PAGAMENTO DIVIDIDO, veja a observação.\nCartão na maquininha (levar maquininha)", orderSheetModel(pedido("metade no cartão, metade em dinheiro"), now, zone).paymentLine)
        assertEquals("Dinheiro (sem troco)", orderSheetModel(pedido("metade frango metade carne"), now, zone).paymentLine)
        // Encerrado: devolver o total a quem pagou só uma parte no Pix seria dinheiro a mais.
        assertEquals("Pagamento dividido. Veja no banco: se caiu alguma parte no Pix, devolva pelo próprio Pix recebido.", orderSheetModel(pedido(recado, PaymentMethod.PIX, OrderStatus.CANCELLED), now, zone).paymentLine)
        assertEquals("Dinheiro (dividido, veja a observação)", orderSheetModel(pedido(recado, PaymentMethod.CASH, OrderStatus.DELIVERED), now, zone).paymentLine)
    }

    @Test
    fun `payment line of a closed order tells how it was paid and never what is left to do`() {
        val now = epochMs(thursday, 21, 40)
        fun linha(status: OrderStatus, pay: PaymentMethod, troco: Long? = null) =
            orderSheetModel(pngOrder24(status = status, paymentMethod = pay, cashChangeForCents = troco), now, zone).paymentLine
        assertEquals("Pix", linha(OrderStatus.DELIVERED, PaymentMethod.PIX))
        assertEquals("Cartão na maquininha", linha(OrderStatus.DELIVERED, PaymentMethod.CARD))
        assertEquals("Dinheiro", linha(OrderStatus.DELIVERED, PaymentMethod.CASH))
        assertEquals("Dinheiro · troco de R$ 10,10", linha(OrderStatus.DELIVERED, PaymentMethod.CASH, 10_000L))
        assertEquals("Pix. Veja no banco: se caiu, devolva R$ 89,90 pelo próprio Pix recebido.", linha(OrderStatus.CANCELLED, PaymentMethod.PIX))
        assertEquals("Cartão", linha(OrderStatus.CANCELLED, PaymentMethod.CARD))
        assertEquals("Dinheiro", linha(OrderStatus.CANCELLED, PaymentMethod.CASH, 10_000L))
        for (status in listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) {
            assertEquals("Pix — CONFERIR NO BANCO ANTES DE SAIR", linha(status, PaymentMethod.PIX))
            assertEquals("Cartão na maquininha (levar maquininha)", linha(status, PaymentMethod.CARD))
            assertEquals("Dinheiro (sem troco)", linha(status, PaymentMethod.CASH))
            assertEquals("Dinheiro · levar troco de R$ 10,10", linha(status, PaymentMethod.CASH, 10_000L))
        }
    }

    @Test
    fun `delivery fees line tells how many went out and what was charged`() {
        assertEquals("17 entregas · R$ 85 de taxa", textoDasTaxas(TaxasDeEntrega(17, 8_500L)))
        assertEquals("1 entrega · R$ 5 de taxa", textoDasTaxas(TaxasDeEntrega(1, 500L)))
        assertEquals("2 entregas · R$ 12,50 de taxa", textoDasTaxas(TaxasDeEntrega(2, 1_250L)))
        assertEquals("3 entregas, sem taxa cobrada", textoDasTaxas(TaxasDeEntrega(3, 0L)))
        assertEquals("1 entrega, sem taxa cobrada", textoDasTaxas(TaxasDeEntrega(1, 0L)))
        assertNull("só retirada", textoDasTaxas(TaxasDeEntrega(0, 0L)))
    }

    @Test
    fun `cashier counts only accepted out and delivered`() {
        val at2000 = epochMs(thursday, 20, 0)
        val orders = listOf(
            simpleOrder("o-new", 1, OrderStatus.NEW, 5000L, PaymentMethod.PIX, at2000),
            simpleOrder("o-can", 2, OrderStatus.CANCELLED, 7000L, PaymentMethod.CASH, at2000 + 1_000L),
            simpleOrder("o-acc", 3, OrderStatus.ACCEPTED, 6120L, PaymentMethod.PIX, at2000 + 2_000L),
            simpleOrder("o-out", 4, OrderStatus.OUT_FOR_DELIVERY, 4300L, PaymentMethod.CARD, at2000 + 3_000L),
            simpleOrder("o-del", 5, OrderStatus.DELIVERED, 2420L, PaymentMethod.CASH, at2000 + 4_000L),
        )

        val board = buildOrdersBoard(orders, epochMs(thursday, 21, 0), zone)

        assertEquals(3, board.cashier.orderCount)
        assertEquals("R$ 128,40", board.cashier.totalText)
        assertEquals("Pix R$ 61,20 · Cartão R$ 43 · Dinheiro R$ 24,20", board.cashier.breakdown)
        assertEquals(1, board.newCount)
    }

    @Test
    fun `open order from previous business day stays in queue but not in cashier`() {
        val yesterday2300 = epochMs(thursday, 23, 0)
        val today0610 = epochMs(friday, 6, 10)
        val openNew = simpleOrder("o-old-new", 10, OrderStatus.NEW, 4500L, PaymentMethod.PIX, yesterday2300)
        val openAccepted = simpleOrder("o-old-acc", 11, OrderStatus.ACCEPTED, 6000L, PaymentMethod.CARD, yesterday2300 + 60_000L)

        val board = buildOrdersBoard(listOf(openNew, openAccepted), today0610, zone)

        assertEquals(listOf("o-old-new", "o-old-acc"), board.queue.map { it.order.id })
        assertEquals(1, board.newCount)
        assertEquals(0, board.cashier.orderCount)
        assertEquals("R$ 0", board.cashier.totalText)
        assertEquals("Pix R$ 0 · Cartão R$ 0 · Dinheiro R$ 0", board.cashier.breakdown)

        assertEquals(CashierDay.window(friday, zone).fromEpochMs, ordersBoardFrom(today0610, zone))
    }

    @Test
    fun `same order coming from open and today lists counts once`() {
        val at2000 = epochMs(thursday, 20, 0)
        val accepted = simpleOrder("o-acc", 3, OrderStatus.ACCEPTED, 6120L, PaymentMethod.PIX, at2000)
        val delivered = simpleOrder("o-del", 5, OrderStatus.DELIVERED, 2420L, PaymentMethod.CASH, at2000 + 1_000L)

        val board = buildOrdersBoard(listOf(accepted, delivered, accepted), epochMs(thursday, 21, 0), zone)

        assertEquals(2, board.cashier.orderCount)
        assertEquals("R$ 85,40", board.cashier.totalText)
        assertEquals(listOf("o-acc"), board.queue.map { it.order.id })
    }

    @Test
    fun `queue orders new oldest first then accepted then out`() {
        val t1 = epochMs(thursday, 20, 0)
        val t2 = epochMs(thursday, 20, 10)
        val t3 = epochMs(thursday, 20, 20)
        val orders = listOf(
            simpleOrder("out-newer", 6, OrderStatus.OUT_FOR_DELIVERY, 2000L, createdAt = t3),
            simpleOrder("acc-newer", 4, OrderStatus.ACCEPTED, 2000L, createdAt = t2),
            simpleOrder("new-newer", 2, OrderStatus.NEW, 2000L, createdAt = t2),
            simpleOrder("out-older", 5, OrderStatus.OUT_FOR_DELIVERY, 2000L, createdAt = t1),
            simpleOrder("new-older", 1, OrderStatus.NEW, 2000L, createdAt = t1),
            simpleOrder("acc-older", 3, OrderStatus.ACCEPTED, 2000L, createdAt = t1),
        )

        val board = buildOrdersBoard(orders, epochMs(thursday, 21, 0), zone)

        assertEquals(
            listOf("new-older", "new-newer", "acc-older", "acc-newer", "out-older", "out-newer"),
            board.queue.map { it.order.id },
        )
        assertEquals(2, board.newCount)
    }

    @Test
    fun `accepted orders of another day are offered to be closed and new ones are not`() {
        val ontem = epochMs(thursday, 20, 0)
        val orders = listOf(
            simpleOrder("acc", 1, OrderStatus.ACCEPTED, 2000L, createdAt = ontem),
            simpleOrder("out", 2, OrderStatus.OUT_FOR_DELIVERY, 2000L, createdAt = ontem),
            simpleOrder("new", 3, OrderStatus.NEW, 2000L, createdAt = ontem),
            simpleOrder("hoje", 4, OrderStatus.ACCEPTED, 2000L, createdAt = epochMs(friday, 11, 0)),
        )
        assertEquals(listOf("acc", "out"), buildOrdersBoard(orders, epochMs(friday, 11, 30), zone).forgotten.map { it.id })
        assertEquals("na madrugada ainda é o mesmo dia", emptyList<String>(), buildOrdersBoard(orders.take(3), epochMs(friday, 2, 0), zone).forgotten.map { it.id })
    }

    @Test
    fun `order of yesterday closed today is on the list of today and says it is from yesterday`() {
        val ontem = simpleOrder("virada", 1, OrderStatus.DELIVERED, 3000L, createdAt = epochMs(thursday, 23, 30)).let { o -> o.copy(order = o.order.copy(acceptedAt = epochMs(thursday, 23, 40), deliveredAt = epochMs(friday, 9, 0))) }
        val board = buildOrdersBoard(listOf(ontem), epochMs(friday, 9, 30), zone)
        assertEquals(listOf("virada"), board.closedToday.map { it.order.id })
        assertEquals("a venda é do dia em que foi aceita", 0, board.cashier.orderCount)
        assertEquals("#1 · ontem, 23:30", orderCardModel(ontem, epochMs(friday, 9, 30), zone).header)
        assertEquals("de madrugada ainda é o mesmo dia", "#1 · 23:30", orderCardModel(ontem, epochMs(friday, 1, 0), zone).header)
        assertEquals("#1 · 17 dez, 23:30", orderCardModel(ontem, epochMs(friday, 9, 30) + 2 * 86_400_000L, zone).header)
    }

    @Test
    fun `last sales day is called yesterday only when it is the calendar yesterday`() {
        val venda = diaDeVenda(listOf(simpleOrder("o", 1, OrderStatus.DELIVERED, 3000L, createdAt = epochMs(thursday, 20, 0)).order, simpleOrder("c", 2, OrderStatus.CANCELLED, 900L, createdAt = epochMs(thursday, 21, 0)).order), thursday, zone)
        val manha = ultimoDiaModel(venda, epochMs(friday, 10, 0), zone)
        assertEquals("Ontem, quinta 17", manha.titulo)
        assertEquals("1 pedido · R$ 30", manha.resumo)
        assertEquals("Quinta, 17 de dezembro", manha.dia)
        assertEquals("Pix R$ 30 · Cartão R$ 0 · Dinheiro R$ 0", manha.porPagamento)
        assertEquals("Das 6h de quinta às 6h de sexta.", manha.periodo)
        assertEquals("1 cancelado não entra na conta.", manha.cancelados)
        assertEquals("2h de sábado: o dia da casa ainda é sexta", "Quinta, 17 dez", ultimoDiaModel(venda, epochMs(friday, 2, 0) + 86_400_000L, zone).titulo)
    }

    @Test
    fun `closed today excludes yesterday`() {
        val yesterday2300 = epochMs(thursday, 23, 0)
        val today0700 = epochMs(friday, 7, 0)
        val today0800 = epochMs(friday, 8, 0)
        val orders = listOf(
            simpleOrder("yest-del", 1, OrderStatus.DELIVERED, 3000L, createdAt = yesterday2300),
            simpleOrder("yest-can", 2, OrderStatus.CANCELLED, 3000L, createdAt = yesterday2300 + 1_000L),
            simpleOrder("today-del", 3, OrderStatus.DELIVERED, 4000L, createdAt = today0700),
            simpleOrder("today-can", 4, OrderStatus.CANCELLED, 5000L, createdAt = today0800),
        )

        val board = buildOrdersBoard(orders, epochMs(friday, 9, 0), zone)

        assertEquals(listOf("today-can", "today-del"), board.closedToday.map { it.order.id })
    }

    @Test
    fun `previous day order delivered today stays in closedToday without adding to today cashier when accepted yesterday`() {
        val yesterday2350 = epochMs(thursday, 23, 50)
        val yesterday2355 = epochMs(thursday, 23, 55)
        val today0620 = epochMs(friday, 6, 20)
        val today0700 = epochMs(friday, 7, 0)
        val deliveredTodayFromYesterday = simpleOrder(
            id = "yest-acc-today-del",
            number = 10,
            status = OrderStatus.DELIVERED,
            totalCents = 5500L,
            paymentMethod = PaymentMethod.PIX,
            createdAt = yesterday2350,
            acceptedAt = yesterday2355,
            deliveredAt = today0620,
        )

        val board = buildOrdersBoard(listOf(deliveredTodayFromYesterday), today0700, zone)

        assertEquals(listOf("yest-acc-today-del"), board.closedToday.map { it.order.id })
        assertEquals(emptyList<String>(), board.queue.map { it.order.id })
        assertEquals(0, board.cashier.orderCount)
        assertEquals("R$ 0", board.cashier.totalText)
        assertEquals("Pix R$ 0 · Cartão R$ 0 · Dinheiro R$ 0", board.cashier.breakdown)
    }

    @Test
    fun `previous day order cancelled today stays in closedToday without adding to cashier`() {
        val yesterday2350 = epochMs(thursday, 23, 50)
        val today0605 = epochMs(friday, 6, 5)
        val today0615 = epochMs(friday, 6, 15)
        val today0700 = epochMs(friday, 7, 0)
        val cancelledTodayFromYesterday = simpleOrder(
            id = "yest-today-can",
            number = 11,
            status = OrderStatus.CANCELLED,
            totalCents = 4800L,
            paymentMethod = PaymentMethod.CASH,
            createdAt = yesterday2350,
            acceptedAt = today0605,
            cancelledAt = today0615,
        )

        val board = buildOrdersBoard(listOf(cancelledTodayFromYesterday), today0700, zone)

        assertEquals(listOf("yest-today-can"), board.closedToday.map { it.order.id })
        assertEquals(emptyList<String>(), board.queue.map { it.order.id })
        assertEquals(0, board.cashier.orderCount)
        assertEquals("R$ 0", board.cashier.totalText)
        assertEquals("Pix R$ 0 · Cartão R$ 0 · Dinheiro R$ 0", board.cashier.breakdown)
    }

    @Test
    fun `other open order badge shows with the number of the other order and not without it`() {
        val order = pngOrder24()
        val now = epochMs(thursday, 21, 40)

        val without = orderCardModel(order, now, zone)
        assertEquals(false, OrderBadge.OTHER_OPEN_ORDER in without.badges)
        assertNull(without.otherOpenOrderNumber)

        val with = orderCardModel(order, now, zone, otherOpenOrderNumber = 12)
        assertEquals(
            listOf(OrderBadge.NEW_CUSTOMER, OrderBadge.CHECK_ID, OrderBadge.OTHER_OPEN_ORDER),
            with.badges,
        )
        assertEquals("OUTRO PEDIDO ABERTO: #12", with.badgeText(OrderBadge.OTHER_OPEN_ORDER))
        // As outras etiquetas não mudam de texto.
        assertEquals("CLIENTE NOVO", with.badgeText(OrderBadge.NEW_CUSTOMER))
        assertEquals("TROCAR CASCO", with.badgeText(OrderBadge.BOTTLE_EXCHANGE))
    }

    @Test
    fun `pedidoTemRecadoSemResposta checks every status and millisecond boundary`() {
        val created = 10_000L
        val handoff = 20_000L

        // Acende em todo pedido aberto (NEW, ACCEPTED e OUT_FOR_DELIVERY) quando o handoff é mais novo que o pedido e sem resposta/devolução.
        assertTrue(pedidoTemRecadoSemResposta(created, OrderStatus.NEW, created + 1, pausedAt = 0L, automationSince = 0L))
        assertTrue(pedidoTemRecadoSemResposta(created, OrderStatus.ACCEPTED, created + 1, pausedAt = 0L, automationSince = 0L))
        assertTrue(pedidoTemRecadoSemResposta(created, OrderStatus.OUT_FOR_DELIVERY, created + 1, pausedAt = 0L, automationSince = 0L))

        // Apaga quando o pedido já foi entregue ou cancelado.
        for (status in listOf(OrderStatus.DELIVERED, OrderStatus.CANCELLED)) {
            assertFalse("$status não acende", pedidoTemRecadoSemResposta(created, status, handoff, pausedAt = 0L, automationSince = 0L))
        }

        // Limite contra createdAt: nulo, 1 ms antes e igual não acendem; só 1 ms depois.
        assertFalse(pedidoTemRecadoSemResposta(created, OrderStatus.NEW, null, pausedAt = 0L, automationSince = 0L))
        assertFalse(pedidoTemRecadoSemResposta(created, OrderStatus.NEW, created - 1, pausedAt = 0L, automationSince = 0L))
        assertFalse(pedidoTemRecadoSemResposta(created, OrderStatus.NEW, created, pausedAt = 0L, automationSince = 0L))

        // Limite da resposta da casa (pausedAt): 1 ms antes continua aceso; igual ou depois apaga.
        assertTrue(pedidoTemRecadoSemResposta(created, OrderStatus.NEW, handoff, pausedAt = handoff - 1, automationSince = 0L))
        assertFalse(pedidoTemRecadoSemResposta(created, OrderStatus.NEW, handoff, pausedAt = handoff, automationSince = 0L))
        assertFalse(pedidoTemRecadoSemResposta(created, OrderStatus.NEW, handoff, pausedAt = handoff + 1, automationSince = 0L))

        // Limite da devolução ao robô (automationSince): 1 ms antes continua aceso; igual ou depois apaga.
        assertTrue(pedidoTemRecadoSemResposta(created, OrderStatus.ACCEPTED, handoff, pausedAt = 0L, automationSince = handoff - 1))
        assertFalse(pedidoTemRecadoSemResposta(created, OrderStatus.ACCEPTED, handoff, pausedAt = 0L, automationSince = handoff))
        assertFalse(pedidoTemRecadoSemResposta(created, OrderStatus.ACCEPTED, handoff, pausedAt = 0L, automationSince = handoff + 1))
    }

    @Test
    fun `pedidosComRecadoSemResposta handles two open orders, missing binding and non-handoff keys`() {
        val chat = "wa:" + "a".repeat(64)
        val outroChat = "wa:" + "b".repeat(64)
        val p1 = simpleOrder("o1", 1, OrderStatus.NEW, 2_000L, createdAt = 10_000L).order.copy(conversationId = chat)
        val p2 = simpleOrder("o2", 2, OrderStatus.ACCEPTED, 2_000L, createdAt = 20_000L).order.copy(conversationId = chat)
        val semConversa = simpleOrder("o3", 3, OrderStatus.NEW, 2_000L, createdAt = 10_000L).order.copy(conversationId = null)
        val semVinculo = simpleOrder("o4", 4, OrderStatus.NEW, 2_000L, createdAt = 10_000L).order.copy(conversationId = outroChat)
        val binding = MessagingBindingEntity(chat, "Ana", "cli-1", paused = false, lastSeenAt = 30_000L, pausedAt = 0L, automationSince = 0L)

        // Recado entre p1 e p2 acende só no primeiro; o segundo nasceu depois desse recado.
        val entreOsDois = listOf(HandoffRow(chat, HumanWaiting.handoffKey(chat, 15_000L, "e1")))
        assertEquals(setOf("o1"), pedidosComRecadoSemResposta(listOf(p1, p2, semConversa, semVinculo), listOf(binding), entreOsDois))

        // Recado posterior aos dois acende nos dois; sem vínculo ou sem conversa nunca acende.
        val depoisDosDois = entreOsDois + listOf(
            HandoffRow(chat, HumanWaiting.handoffKey(chat, 25_000L, "e2")),
            HandoffRow(outroChat, HumanWaiting.handoffKey(outroChat, 25_000L, "e3")),
        )
        assertEquals(setOf("o1", "o2"), pedidosComRecadoSemResposta(listOf(p1, p2, semConversa, semVinculo), listOf(binding), depoisDosDois))

        // Lembrete wait:, comprovante Pix (|p:) e chave de outra conversa nunca acendem.
        val naoHandoff = listOf(
            HandoffRow(chat, HumanWaiting.waitKey(chat, 30_000L, "w1")),
            HandoffRow(chat, "reply:pix1|p:o1"),
            HandoffRow(chat, HumanWaiting.handoffKey(outroChat, 30_000L, "e4")),
        )
        assertEquals(emptySet<String>(), pedidosComRecadoSemResposta(listOf(p1, p2), listOf(binding), naoHandoff))
    }

    @Test
    fun `card model extracts sem swaps with quantity and item name on multi-item orders`() {
        val base = pngOrder24(status = OrderStatus.ACCEPTED)
        val now = epochMs(thursday, 21, 40)

        fun itemRestaurante(
            id: String,
            nome: String,
            categoria: String? = null,
            sem: List<Pair<String, String>> = emptyList(),
            detalhes: List<DetalheDaEtapa> = emptyList(),
        ): OrderItem {
            val retiraveis = sem.map { (chave, ing) -> Retiravel(chave, ing, null) }
            val linha = LinhaDoCarrinho(
                itemId = id,
                cardapioId = "c1",
                escolhas = Escolhas(semIngredientes = sem.map { it.first }.toSet()),
                quantidade = 1,
                unidadeCents = 1_400L,
                retrato = Retrato(
                    nome = nome,
                    detalhes = detalhes,
                    retiraveis = retiraveis,
                    alcool = false,
                    temEtapas = detalhes.isNotEmpty(),
                    categoria = categoria,
                ),
            )
            return base.items[1].copy(
                id = id,
                productNameSnapshot = nome,
                variantLabelSnapshot = "",
                detailsJson = PedidoCodec.encodeLinha(linha),
            )
        }

        // Valor padrão do campo novo em OrderCardModel é lista vazia.
        val semTrocasPadrao = OrderCardModel(
            orderId = "o1",
            header = "#1 · 21:38",
            statusLabel = "EM PREPARO",
            customerName = "Ana",
            itemLines = emptyList(),
            addressLine = "",
            paymentChip = "Pix",
            badges = emptyList(),
            totalText = "R$ 14,00",
            actions = emptyList(),
        )
        assertEquals(emptyList<String>(), semTrocasPadrao.trocas)
        assertEquals(emptyList<String>(), orderCardModel(base, now, zone).trocas)

        // Pedido com 1 item: pílula leva só "SEM ..." (sem prefixo do nome do item).
        val yakisobaSemCamarao = itemRestaurante("i1", "Yakisoba", sem = listOf("item/cam" to "Camarão"))
        assertEquals(
            listOf("SEM camarão"),
            orderCardModel(base.copy(items = listOf(yakisobaSemCamarao)), now, zone).trocas,
        )

        // Pedido com mais de um item: leva a quantidade e o nome do item na frente, e cada item fala por si.
        val marmita = itemRestaurante(
            "i0",
            "Marmita M",
            detalhes = listOf(DetalheDaEtapa("e1", "Mistura", Jeito.LISTA, listOf(OpcaoEscolhida("o1", "Frango")))),
        )
        val yakisobaRepetido = itemRestaurante("i2", "Yakisoba", sem = listOf("item/cam" to "Camarão", "item/ceb" to "Cebola"))
        assertEquals(
            listOf("1× Yakisoba: SEM camarão", "1× Yakisoba: SEM camarão", "1× Yakisoba: SEM cebola"),
            orderCardModel(base.copy(items = listOf(marmita, yakisobaSemCamarao, yakisobaRepetido)), now, zone).trocas,
        )

        // Nome repetido com categoria: o prefixo usa nomeEscrito para diferenciar os itens.
        val pastelCarne = itemRestaurante("i3", "Carne", categoria = "Pastéis", sem = listOf("item/az" to "Azeitona"))
        val esfirraCarne = itemRestaurante("i4", "Carne", categoria = "Esfirras")
        assertEquals(
            listOf("1× Carne (Pastéis): SEM azeitona"),
            orderCardModel(base.copy(items = listOf(pastelCarne, esfirraCarne)), now, zone).trocas,
        )

        // Pizza dividida: a pílula diz de qual metade sai, e o que sai da pizza inteira não parece da última metade.
        val pizza = itemRestaurante(
            "i6",
            "Pizza G",
            sem = listOf("cal/ceb" to "Cebola", "item/az" to "Azeitona"),
            detalhes = listOf(DetalheDaEtapa("e2", "Sabores", Jeito.METADES, listOf(OpcaoEscolhida("cal", "Calabresa"), OpcaoEscolhida("fra", "Frango")))),
        )
        assertEquals(
            listOf("1/2 Calabresa SEM cebola", "SEM azeitona em tudo"),
            orderCardModel(base.copy(items = listOf(pizza)), now, zone).trocas,
        )

        // A quantidade da etiqueta é a do item.
        val tres = yakisobaSemCamarao.run { copy(quantity = 3, lineTotalCents = unitPriceCents * 3, depositLineTotalCents = depositLineTotalCents * 3) }
        assertEquals(
            listOf("3× Yakisoba: SEM camarão"),
            orderCardModel(base.copy(items = listOf(marmita, tres)), now, zone).trocas,
        )

        // Linha com JSON estragado é ignorada sem falhar.
        val quebrado = base.items[1].copy(id = "i5", detailsJson = "{nao-abre")
        assertEquals(emptyList<String>(), orderCardModel(base.copy(items = listOf(quebrado)), now, zone).trocas)
    }
}
