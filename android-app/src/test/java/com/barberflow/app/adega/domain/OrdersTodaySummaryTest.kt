package com.barberflow.app.adega.domain

import com.barberflow.app.cardapio.Recebimento
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class OrdersTodaySummaryTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val thursday = LocalDate.of(2026, 12, 17)
    private val friday = LocalDate.of(2026, 12, 18)

    private fun epochMs(date: LocalDate, hour: Int, minute: Int, second: Int = 0): Long =
        ZonedDateTime.of(date, LocalTime.of(hour, minute, second), zone).toInstant().toEpochMilli()

    private fun order(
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
    ) = Order(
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
        containsAlcohol = true,
        age18ConfirmedAt = 1L,
        needsBottleExchange = false,
        estimatedDeliveryLabel = "30 a 45 min",
        createdAt = createdAt,
        acceptedAt = acceptedAt,
        dispatchedAt = dispatchedAt,
        deliveredAt = deliveredAt,
        cancelledAt = cancelledAt,
    )

    @Test
    fun `05h59 counts in previous day and 06h00 in the new one`() {
        val at0559 = epochMs(friday, 5, 59, 59)
        val at0600 = epochMs(friday, 6, 0, 0)

        assertEquals(thursday, CashierDay.businessDate(at0559, zone))
        assertEquals(friday, CashierDay.businessDate(at0600, zone))

        val orders = listOf(
            order("ord-late", 1, OrderStatus.DELIVERED, 5000L, PaymentMethod.PIX, createdAt = at0559),
            order("ord-new-day", 2, OrderStatus.DELIVERED, 8000L, PaymentMethod.CASH, createdAt = at0600),
        )

        val thursdaySummary = summarizeOrders(orders, thursday, zone)
        assertEquals(thursday, thursdaySummary.businessDate)
        assertEquals(1, thursdaySummary.cashierOrderCount)
        assertEquals(5000L, thursdaySummary.cashierTotalCents)
        assertEquals(PaymentTotals(1, 5000L), thursdaySummary.byPayment[PaymentMethod.PIX])
        assertEquals(PaymentTotals(0, 0L), thursdaySummary.byPayment[PaymentMethod.CASH])

        val fridaySummary = summarizeOrders(orders, friday, zone)
        assertEquals(friday, fridaySummary.businessDate)
        assertEquals(1, fridaySummary.cashierOrderCount)
        assertEquals(8000L, fridaySummary.cashierTotalCents)
        assertEquals(PaymentTotals(0, 0L), fridaySummary.byPayment[PaymentMethod.PIX])
        assertEquals(PaymentTotals(1, 8000L), fridaySummary.byPayment[PaymentMethod.CASH])
    }

    /** Pediu às 5h55 e a casa aceitou às 6h05: sem isto a venda não entrava no caixa de dia nenhum que a tela mostra. */
    @Test
    fun `order accepted after the turn of the day is a sale of the new day`() {
        val pedido = order("ord-virada", 1, OrderStatus.DELIVERED, 5000L, PaymentMethod.PIX, createdAt = epochMs(friday, 5, 55)).copy(acceptedAt = epochMs(friday, 6, 5))
        assertEquals(1, summarizeOrders(listOf(pedido), friday, zone).cashierOrderCount)
        assertEquals("e só dele", 0, summarizeOrders(listOf(pedido), thursday, zone).cashierOrderCount)
    }

    /** O total e a lista do dia que passou usam a mesma régua: a soma dos cartões tem de bater com o total. */
    @Test
    fun `a past day lists the same orders it sums plus its cancelled ones`() {
        val dia = diaDeVenda(
            listOf(
                order("de-antes", 1, OrderStatus.DELIVERED, 1000L, createdAt = epochMs(thursday, 5, 0)),
                order("virada", 2, OrderStatus.DELIVERED, 2000L, createdAt = epochMs(thursday, 5, 55)).copy(acceptedAt = epochMs(thursday, 6, 5)),
                order("noite", 3, OrderStatus.ACCEPTED, 3000L, createdAt = epochMs(friday, 1, 0)),
                order("cancelado", 4, OrderStatus.CANCELLED, 9000L, createdAt = epochMs(thursday, 20, 0)),
                order("sem-resposta", 5, OrderStatus.NEW, 9000L, createdAt = epochMs(thursday, 21, 0)),
                order("hoje", 6, OrderStatus.DELIVERED, 7000L, createdAt = epochMs(friday, 6, 0)),
            ),
            thursday, zone,
        )
        assertEquals(listOf("noite", "cancelado", "virada"), dia.pedidos.map { it.id })
        assertEquals(2, dia.resumo.cashierOrderCount)
        assertEquals(5000L, dia.resumo.cashierTotalCents)
        assertEquals(1, dia.resumo.cancelledCount)
    }

    /** As taxas usam a mesma régua do VENDIDO: o mesmo dia da casa, sem o que não foi aceito, o cancelado e a retirada. */
    @Test
    fun `delivery fees of the day follow the same rule as the sales`() {
        fun entrega(id: String, status: OrderStatus, taxa: Long, em: Long) = order(id, 1, status, 3000L, createdAt = em).copy(deliveryFeeCents = taxa, totalCents = 3000L + taxa)
        val noite = epochMs(thursday, 20, 0)
        val pedidos = listOf(
            entrega("aceito", OrderStatus.ACCEPTED, 500L, noite),
            entrega("na-rua", OrderStatus.OUT_FOR_DELIVERY, 750L, noite),
            entrega("entregue", OrderStatus.DELIVERED, 500L, epochMs(friday, 5, 59)),
            entrega("gratis", OrderStatus.DELIVERED, 0L, noite),
            entrega("virada", OrderStatus.DELIVERED, 900L, epochMs(friday, 5, 55)).copy(acceptedAt = epochMs(friday, 6, 5)),
            entrega("novo", OrderStatus.NEW, 9900L, noite),
            entrega("cancelado", OrderStatus.CANCELLED, 9900L, noite),
            entrega("retirada", OrderStatus.DELIVERED, 0L, noite).copy(recebimento = Recebimento.RETIRADA),
            entrega("de-antes", OrderStatus.DELIVERED, 9900L, epochMs(thursday, 5, 59)),
        )
        assertEquals(TaxasDeEntrega(entregas = 4, totalCents = 1750L), taxasDeEntrega(pedidos, thursday, zone))
        assertEquals("aceito depois das 6h", TaxasDeEntrega(entregas = 1, totalCents = 900L), taxasDeEntrega(pedidos, friday, zone))
        assertEquals(TaxasDeEntrega(entregas = 0, totalCents = 0L), taxasDeEntrega(emptyList(), thursday, zone))
    }

    @Test
    fun `only accepted out and delivered enter the cashier`() {
        val at2000 = epochMs(thursday, 20, 0)
        val orders = listOf(
            order("o-new", 1, OrderStatus.NEW, 4000L, PaymentMethod.PIX, at2000),
            order("o-acc", 2, OrderStatus.ACCEPTED, 6490L, PaymentMethod.PIX, at2000 + 1_000L),
            order("o-out", 3, OrderStatus.OUT_FOR_DELIVERY, 2500L, PaymentMethod.CARD, at2000 + 2_000L),
            order("o-del", 4, OrderStatus.DELIVERED, 3010L, PaymentMethod.CASH, at2000 + 3_000L),
            order("o-can", 5, OrderStatus.CANCELLED, 9900L, PaymentMethod.CASH, at2000 + 4_000L),
        )

        val summary = summarizeOrders(orders, thursday, zone)
        assertEquals(3, summary.cashierOrderCount)
        assertEquals(6490L + 2500L + 3010L, summary.cashierTotalCents)
        assertEquals(1, summary.newOrderCount)
        assertEquals(1, summary.cancelledCount)
        assertEquals(PaymentTotals(1, 6490L), summary.byPayment[PaymentMethod.PIX])
        assertEquals(PaymentTotals(1, 2500L), summary.byPayment[PaymentMethod.CARD])
        assertEquals(PaymentTotals(1, 3010L), summary.byPayment[PaymentMethod.CASH])
    }

    @Test
    fun `totals split by payment with zero rows present`() {
        val at2200 = epochMs(thursday, 22, 0)
        val orders = listOf(
            order("o-pix-1", 1, OrderStatus.DELIVERED, 4500L, PaymentMethod.PIX, at2200),
            order("o-pix-2", 2, OrderStatus.ACCEPTED, 3500L, PaymentMethod.PIX, at2200 + 1_000L),
            order("o-cash-1", 3, OrderStatus.OUT_FOR_DELIVERY, 2000L, PaymentMethod.CASH, at2200 + 2_000L),
        )

        val summary = summarizeOrders(orders, thursday, zone)
        assertEquals(3, summary.cashierOrderCount)
        assertEquals(10000L, summary.cashierTotalCents)
        assertEquals(
            mapOf(
                PaymentMethod.PIX to PaymentTotals(count = 2, totalCents = 8000L),
                PaymentMethod.CARD to PaymentTotals(count = 0, totalCents = 0L),
                PaymentMethod.CASH to PaymentTotals(count = 1, totalCents = 2000L),
            ),
            summary.byPayment,
        )
    }

    @Test
    fun `window is 24h from 06h local`() {
        val window = CashierDay.window(thursday, zone)
        val expectedFrom = epochMs(thursday, 6, 0)
        val expectedUntil = epochMs(friday, 6, 0)

        assertEquals(6, CashierDay.TURNOVER_HOUR)
        assertEquals(expectedFrom, window.fromEpochMs)
        assertEquals(expectedUntil, window.untilEpochMs)
        assertEquals(24L * 60L * 60L * 1000L, window.untilEpochMs - window.fromEpochMs)

        assertEquals(thursday.minusDays(1), CashierDay.businessDate(window.fromEpochMs - 1L, zone))
        assertEquals(thursday, CashierDay.businessDate(window.fromEpochMs, zone))
        assertEquals(thursday, CashierDay.businessDate(window.untilEpochMs - 1L, zone))
        assertEquals(friday, CashierDay.businessDate(window.untilEpochMs, zone))
    }

    @Test
    fun `empty list and outside window orders produce zeroed counts`() {
        val window = CashierDay.window(thursday, zone)
        val outsideOrders = listOf(
            order("o-before-new", 1, OrderStatus.NEW, 1500L, PaymentMethod.PIX, window.fromEpochMs - 1L),
            order("o-before-del", 2, OrderStatus.DELIVERED, 2500L, PaymentMethod.CARD, window.fromEpochMs - 60_000L),
            order("o-at-until-can", 3, OrderStatus.CANCELLED, 3500L, PaymentMethod.CASH, window.untilEpochMs),
            order("o-after-del", 4, OrderStatus.DELIVERED, 4500L, PaymentMethod.PIX, window.untilEpochMs + 1_000L),
        )

        val expectedZeroByPayment = mapOf(
            PaymentMethod.PIX to PaymentTotals(0, 0L),
            PaymentMethod.CARD to PaymentTotals(0, 0L),
            PaymentMethod.CASH to PaymentTotals(0, 0L),
        )

        val emptySummary = summarizeOrders(emptyList(), thursday, zone)
        assertEquals(0, emptySummary.cashierOrderCount)
        assertEquals(0L, emptySummary.cashierTotalCents)
        assertEquals(0, emptySummary.newOrderCount)
        assertEquals(0, emptySummary.cancelledCount)
        assertEquals(expectedZeroByPayment, emptySummary.byPayment)

        val filteredSummary = summarizeOrders(outsideOrders, thursday, zone)
        assertEquals(0, filteredSummary.cashierOrderCount)
        assertEquals(0L, filteredSummary.cashierTotalCents)
        assertEquals(0, filteredSummary.newOrderCount)
        assertEquals(0, filteredSummary.cancelledCount)
        assertEquals(expectedZeroByPayment, filteredSummary.byPayment)
    }

    @Test
    fun `order created at 05h55 and accepted at 06h05 counts today and not yesterday`() {
        val created0555 = epochMs(friday, 5, 55)
        val accepted0605 = epochMs(friday, 6, 5)
        val order = order(
            id = "ord-turnover",
            number = 1,
            status = OrderStatus.ACCEPTED,
            totalCents = 6500L,
            paymentMethod = PaymentMethod.PIX,
            createdAt = created0555,
            acceptedAt = accepted0605,
        )

        val yesterdaySummary = summarizeOrders(listOf(order), thursday, zone)
        assertEquals(0, yesterdaySummary.cashierOrderCount)
        assertEquals(0L, yesterdaySummary.cashierTotalCents)
        assertEquals(PaymentTotals(0, 0L), yesterdaySummary.byPayment[PaymentMethod.PIX])

        val todaySummary = summarizeOrders(listOf(order), friday, zone)
        assertEquals(1, todaySummary.cashierOrderCount)
        assertEquals(6500L, todaySummary.cashierTotalCents)
        assertEquals(PaymentTotals(1, 6500L), todaySummary.byPayment[PaymentMethod.PIX])
    }

    @Test
    fun `order created and accepted before 06h00 and delivered after counts yesterday and not today`() {
        val created0540 = epochMs(friday, 5, 40)
        val accepted0550 = epochMs(friday, 5, 50)
        val dispatched0605 = epochMs(friday, 6, 5)
        val delivered0620 = epochMs(friday, 6, 20)
        val order = order(
            id = "ord-late-delivery",
            number = 1,
            status = OrderStatus.DELIVERED,
            totalCents = 7200L,
            paymentMethod = PaymentMethod.CARD,
            createdAt = created0540,
            acceptedAt = accepted0550,
            dispatchedAt = dispatched0605,
            deliveredAt = delivered0620,
        )

        val yesterdaySummary = summarizeOrders(listOf(order), thursday, zone)
        assertEquals(1, yesterdaySummary.cashierOrderCount)
        assertEquals(7200L, yesterdaySummary.cashierTotalCents)
        assertEquals(PaymentTotals(1, 7200L), yesterdaySummary.byPayment[PaymentMethod.CARD])

        val todaySummary = summarizeOrders(listOf(order), friday, zone)
        assertEquals(0, todaySummary.cashierOrderCount)
        assertEquals(0L, todaySummary.cashierTotalCents)
        assertEquals(PaymentTotals(0, 0L), todaySummary.byPayment[PaymentMethod.CARD])
    }

    @Test
    fun `new and cancelled orders still use createdAt and accepted without acceptedAt falls back to createdAt`() {
        val at0550 = epochMs(friday, 5, 50)
        val at0555 = epochMs(friday, 5, 55)
        val at0605 = epochMs(friday, 6, 5)
        val at0610 = epochMs(friday, 6, 10)
        val orders = listOf(
            order("o-new", 1, OrderStatus.NEW, 3000L, PaymentMethod.PIX, createdAt = at0555),
            order(
                id = "o-can",
                number = 2,
                status = OrderStatus.CANCELLED,
                totalCents = 4000L,
                paymentMethod = PaymentMethod.CASH,
                createdAt = at0555,
                acceptedAt = at0605,
                cancelledAt = at0610,
            ),
            order("o-legacy-acc", 3, OrderStatus.ACCEPTED, 4500L, PaymentMethod.CARD, createdAt = at0550),
        )

        val yesterdaySummary = summarizeOrders(orders, thursday, zone)
        assertEquals(1, yesterdaySummary.newOrderCount)
        assertEquals(1, yesterdaySummary.cancelledCount)
        assertEquals(1, yesterdaySummary.cashierOrderCount)
        assertEquals(4500L, yesterdaySummary.cashierTotalCents)
        assertEquals(PaymentTotals(1, 4500L), yesterdaySummary.byPayment[PaymentMethod.CARD])

        val todaySummary = summarizeOrders(orders, friday, zone)
        assertEquals(0, todaySummary.newOrderCount)
        assertEquals(0, todaySummary.cancelledCount)
        assertEquals(0, todaySummary.cashierOrderCount)
        assertEquals(0L, todaySummary.cashierTotalCents)
    }
}
