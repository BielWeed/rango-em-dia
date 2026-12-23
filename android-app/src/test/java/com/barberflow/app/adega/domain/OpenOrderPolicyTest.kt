package com.barberflow.app.adega.domain

import com.barberflow.app.adega.conversation.AdegaTestFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A regra pura do limite (aprovada pelo dono em 18/12) e a conta da etiqueta "OUTRO PEDIDO ABERTO". */
class OpenOrderPolicyTest {
    private val now = AdegaTestFixture.NOW
    private val hour = 60L * 60_000L

    private fun order(
        number: Int,
        createdAt: Long,
        status: OrderStatus = OrderStatus.NEW,
        deliveredAt: Long? = null,
        cancelledAt: Long? = null,
    ): Order = AdegaTestFixture.sampleOrder(id = "o-$number", orderNumber = number, status = status, createdAt = createdAt)
        .copy(deliveredAt = deliveredAt, cancelledAt = cancelledAt)

    @Test
    fun `the limit for a new number is one and the window is twelve hours`() {
        assertEquals(1, OpenOrderPolicy.NEW_CUSTOMER_OPEN_ORDER_LIMIT)
        assertEquals(12L * 60L * 60L * 1000L, OpenOrderPolicy.OPEN_ORDER_WINDOW_MS)
    }

    @Test
    fun `counts only open orders younger than twelve hours`() {
        for (status in listOf(OrderStatus.NEW, OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) {
            assertTrue("$status", OpenOrderPolicy.counts(order(1, now - 11 * hour - 59 * 60_000L, status), now))
            assertFalse("$status 12h", OpenOrderPolicy.counts(order(1, now - 12 * hour, status), now))
            assertFalse("$status 12h01", OpenOrderPolicy.counts(order(1, now - 12 * hour - 60_000L, status), now))
        }
        for (status in listOf(OrderStatus.DELIVERED, OrderStatus.CANCELLED)) {
            assertFalse("$status", OpenOrderPolicy.counts(order(1, now - 60_000L, status), now))
        }
    }

    @Test
    fun `an order from the future counts as recent`() {
        assertTrue(OpenOrderPolicy.counts(order(1, now + 5 * 60_000L), now))
    }

    @Test
    fun `latest counting is the most recent one and ties go to the higher number`() {
        val orders = listOf(
            order(10, now - 3 * hour),
            order(12, now - 60_000L),
            order(11, now - 60_000L),
            order(9, now - 20 * hour),
        )
        assertEquals(listOf(12, 11, 10), OpenOrderPolicy.countingOpenOrders(orders, now).map { it.orderNumber })
        assertEquals(12, OpenOrderPolicy.latestCounting(orders, now)?.orderNumber)
        assertNull(OpenOrderPolicy.latestCounting(listOf(order(9, now - 20 * hour)), now))
        assertNull(OpenOrderPolicy.latestCounting(emptyList(), now))
    }

    @Test
    fun `blocks only a new number that already has the limit`() {
        assertTrue(OpenOrderPolicy.blocksNewOrder(isNewCustomer = true, countingOpen = 1))
        assertTrue(OpenOrderPolicy.blocksNewOrder(isNewCustomer = true, countingOpen = 3))
        assertFalse(OpenOrderPolicy.blocksNewOrder(isNewCustomer = true, countingOpen = 0))
        assertFalse(OpenOrderPolicy.blocksNewOrder(isNewCustomer = false, countingOpen = 1))
        assertFalse(OpenOrderPolicy.blocksNewOrder(isNewCustomer = false, countingOpen = 50))
    }

    // ---------- etiqueta: o que estava aberto NO MOMENTO da criação ----------

    @Test
    fun `other open order at creation finds the one still open when the new one arrived`() {
        val earlier = order(12, now - 2 * hour)
        val newer = order(13, now)
        assertEquals(12, OpenOrderPolicy.otherOpenAtCreation(newer, listOf(earlier, newer))?.orderNumber)
    }

    @Test
    fun `other open order at creation also finds one that was closed LATER than the new order arrived`() {
        // O #12 foi entregue depois da chegada do #13: no momento da criação ele estava em andamento.
        val earlier = order(12, now - 2 * hour, OrderStatus.DELIVERED, deliveredAt = now + 30 * 60_000L)
        val newer = order(13, now)
        assertEquals(12, OpenOrderPolicy.otherOpenAtCreation(newer, listOf(earlier))?.orderNumber)
        val cancelledLater = earlier.copy(status = OrderStatus.CANCELLED, deliveredAt = null, cancelledAt = now + 1L)
        assertEquals(12, OpenOrderPolicy.otherOpenAtCreation(newer, listOf(cancelledLater))?.orderNumber)
    }

    @Test
    fun `other open order at creation ignores one already closed before the new order arrived`() {
        val newer = order(13, now)
        val deliveredBefore = order(12, now - 3 * hour, OrderStatus.DELIVERED, deliveredAt = now - hour)
        val cancelledBefore = order(11, now - 3 * hour, OrderStatus.CANCELLED, cancelledAt = now - 2 * hour)
        assertNull(OpenOrderPolicy.otherOpenAtCreation(newer, listOf(deliveredBefore, cancelledBefore)))
        // Fechado no mesmo instante da chegada: já não estava em andamento.
        val closedAtSameMoment = order(10, now - 3 * hour, OrderStatus.DELIVERED, deliveredAt = now)
        assertNull(OpenOrderPolicy.otherOpenAtCreation(newer, listOf(closedAtSameMoment)))
    }

    @Test
    fun `other open order at creation ignores one that was open for 12 hours or more or that came later`() {
        val newer = order(13, now)
        assertNull(OpenOrderPolicy.otherOpenAtCreation(newer, listOf(order(12, now - 12 * hour))))
        assertEquals(
            12,
            OpenOrderPolicy.otherOpenAtCreation(newer, listOf(order(12, now - 12 * hour + 1L)))?.orderNumber,
        )
        // Um pedido que chegou DEPOIS não pode marcar o anterior.
        val earlier = order(12, now - hour)
        assertNull(OpenOrderPolicy.otherOpenAtCreation(earlier, listOf(newer)))
        // Nunca cita o próprio pedido.
        assertNull(OpenOrderPolicy.otherOpenAtCreation(newer, listOf(newer)))
    }

    @Test
    fun `other open order at creation cites the most recent one when there are several`() {
        val newer = order(14, now)
        val others = listOf(order(11, now - 5 * hour), order(13, now - hour), order(12, now - 2 * hour))
        assertEquals(13, OpenOrderPolicy.otherOpenAtCreation(newer, others)?.orderNumber)
    }

    @Test
    fun `other open order at creation breaks a same-millisecond tie by order number`() {
        val a = order(12, now)
        val b = order(13, now)
        assertEquals(12, OpenOrderPolicy.otherOpenAtCreation(b, listOf(a))?.orderNumber)
        assertNull(OpenOrderPolicy.otherOpenAtCreation(a, listOf(b)))
    }

    @Test
    fun `both open orders of the same client point to each other and only while open`() {
        val a = order(12, now - hour); val b = order(13, now); val deOutro = order(14, now).copy(clientId = "outro")
        assertEquals(mapOf("o-12" to 13, "o-13" to 12), OpenOrderPolicy.outrosAbertos(listOf(a, b, deOutro)))
        assertEquals("um já entregue", emptyMap<String, Int>(), OpenOrderPolicy.outrosAbertos(listOf(a.copy(status = OrderStatus.DELIVERED, deliveredAt = now), b)))
        assertEquals("esquecido de outro dia", emptyMap<String, Int>(), OpenOrderPolicy.outrosAbertos(listOf(order(11, now - 12 * hour), b)))
        assertEquals("cliente apagado", emptyMap<String, Int>(), OpenOrderPolicy.outrosAbertos(listOf(a.copy(clientId = null), b.copy(clientId = null))))
        assertEquals("com três, o mais recente", mapOf("o-12" to 15, "o-13" to 15, "o-15" to 13), OpenOrderPolicy.outrosAbertos(listOf(a, b, order(15, now + 1))))
    }
}
