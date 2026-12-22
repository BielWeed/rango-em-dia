package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.InMemoryAdega
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.messaging.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class OrderTurnRunnerTest {

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val baseNow: Long = LocalDate.of(2026, 12, 17)
        .atTime(21, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()

    private fun newAdega(nextOrderNumber: Int = 1): InMemoryAdega =
        SampleCatalog.adegaDoZe().toInMemory(nextOrderNumber = nextOrderNumber, zone = zone)

    private fun runnerFor(adega: InMemoryAdega, keyPrefix: String = "key"): OrderTurnRunner {
        var counter = 0
        return OrderTurnRunner(
            catalog = adega,
            store = adega,
            orders = adega,
            customers = adega,
            writes = adega,
            sessions = adega,
            storeStatus = DefaultStoreStatusProvider,
            newOrderKey = { "$keyPrefix-${++counter}" },
        )
    }

    private fun seedConfirmedCustomer(
        adega: InMemoryAdega,
        clientId: String = "c-1",
        name: String = "Lucas",
        savedAddress: String? = "Rua das Flores, 120, portão azul",
        savedNeighborhoodId: String? = SampleCatalog.NB_CENTRO_ID,
    ) {
        adega.addCustomer(
            clientId = clientId,
            name = name,
            nameConfirmed = true,
            savedAddress = savedAddress,
            savedNeighborhoodId = savedNeighborhoodId,
            age18ConfirmedAt = baseNow - 86_400_000L,
            lgpdNoticeShownAt = baseNow - 86_400_000L,
            createdAt = baseNow - 86_400_000L,
        )
    }

    @Test
    fun `same confirmation twice creates one order`() = runBlocking {
        val adega = newAdega(nextOrderNumber = 14)
        seedConfirmedCustomer(adega, clientId = "c-dup", name = "Lucas")
        val runner = runnerFor(adega, keyPrefix = "ord-dup")
        val convId = "wa:dup"

        // Monta um estado pronto na REVIEW (1x Heineken gelada + Centro + Pix)
        val heinekenOffer = adega.snapshot().offer(
            SampleCatalog.PROD_HEINEKEN_ID,
            SampleCatalog.VAR_HEINEKEN_FARDO_ID,
            Temperature.COLD,
        )!!
        val reviewState = OrderConversationState(
            step = OrderStep.REVIEW,
            orderKey = "idempotent-order-key",
            cart = listOf(toCartLine(heinekenOffer, quantity = 1)),
            neighborhoodId = SampleCatalog.NB_CENTRO_ID,
            address = "Rua das Flores, 120, portão azul",
            paymentMethod = PaymentMethod.PIX,
            reviewedTotalCents = 6990L,
        )
        adega.save(convId, "c-dup", reviewState, baseNow)

        val first = runner.run(
            conversationId = convId,
            clientId = "c-dup",
            input = OrderInput("1"),
            now = baseNow + 1_000L,
            withEmojis = true,
            timeoutMinutes = 30,
        )
        assertTrue(first.isConfirmation)
        assertEquals(OrderStep.COMPLETE, first.step)
        assertEquals("idempotent-order-key", first.orderId)
        assertEquals(1, adega.allOrders().size)

        // Simula reentrega da mesma confirmação restaurando o estado salvo de REVIEW com o mesmo orderKey
        adega.save(convId, "c-dup", reviewState, baseNow + 1_500L)
        val second = runner.run(
            conversationId = convId,
            clientId = "c-dup",
            input = OrderInput("1"),
            now = baseNow + 2_000L,
            withEmojis = true,
            timeoutMinutes = 30,
        )
        assertTrue(second.isConfirmation)
        assertEquals(OrderStep.COMPLETE, second.step)
        assertEquals(first.orderId, second.orderId)
        assertEquals(first.reply, second.reply)
        assertEquals(1, adega.allOrders().size)
        assertEquals(14, adega.allOrders().single().order.orderNumber)
    }

    @Test
    fun `outcome flags only a new order and only a request for a person, for the owner notices`() = runBlocking {
        val adega = newAdega(nextOrderNumber = 14)
        seedConfirmedCustomer(adega, clientId = "c-flag", name = "Lucas")
        val runner = runnerFor(adega, keyPrefix = "ord-flag")
        val convId = "wa:flag"
        val heinekenOffer = adega.snapshot().offer(
            SampleCatalog.PROD_HEINEKEN_ID,
            SampleCatalog.VAR_HEINEKEN_FARDO_ID,
            Temperature.COLD,
        )!!
        val reviewState = OrderConversationState(
            step = OrderStep.REVIEW,
            orderKey = "flag-order-key",
            cart = listOf(toCartLine(heinekenOffer, quantity = 1)),
            neighborhoodId = SampleCatalog.NB_CENTRO_ID,
            address = "Rua das Flores, 120, portão azul",
            paymentMethod = PaymentMethod.PIX,
            reviewedTotalCents = 6990L,
        )
        adega.save(convId, "c-flag", reviewState, baseNow)

        val first = runner.run(convId, "c-flag", OrderInput("1"), baseNow + 1_000L, true, 30)
        assertEquals("o pedido gravado agora é o que avisa", "flag-order-key", first.createdOrderId)
        assertFalse(first.humanRequested)

        // A mesma confirmação entregue de novo devolve o pedido JÁ gravado (AlreadyCreated): nunca é "pedido novo".
        adega.save(convId, "c-flag", reviewState, baseNow + 1_500L)
        val second = runner.run(convId, "c-flag", OrderInput("1"), baseNow + 2_000L, true, 30)
        assertEquals(first.orderId, second.orderId)
        assertNull(second.createdOrderId)

        // Pedido recusado (loja sem item/preço novo) também não: reabre o resumo sem gravar.
        val noOrder = runner.run(convId, "c-flag", OrderInput("menu"), baseNow + 3_000L, true, 30)
        assertNull(noOrder.createdOrderId)
        assertEquals(1, adega.allOrders().size)

        // Mídia marca atenção (MEDIA), mas só o pedido de uma pessoa (HUMAN) conta como "pediu a loja".
        val media = runner.run("wa:flag2", "c-flag", OrderInput("🎤 Mensagem de voz", MediaKind.AUDIO), baseNow + 4_000L, true, 30)
        assertFalse(media.humanRequested)
        val human = runner.run("wa:flag2", "c-flag", OrderInput("loja"), baseNow + 5_000L, true, 30)
        assertTrue(human.humanRequested)
        assertNull(human.createdOrderId)
        // Já em atendimento, as mensagens seguintes ficam em silêncio e não pedem de novo.
        val silent = runner.run("wa:flag2", "c-flag", OrderInput("tem alguém aí?"), baseNow + 6_000L, true, 30)
        assertFalse(silent.humanRequested)
    }

    @Test
    fun `attention marked for media and handoff`() = runBlocking {
        val adega = newAdega()
        seedConfirmedCustomer(adega, clientId = "c-att", name = "Rafael")
        val runner = runnerFor(adega)
        val convId = "wa:att"

        val mediaTurn = runner.run(
            conversationId = convId,
            clientId = "c-att",
            input = OrderInput("🎤 Mensagem de voz", MediaKind.AUDIO),
            now = baseNow,
            withEmojis = true,
            timeoutMinutes = 30,
        )
        assertEquals(OrderStep.MAIN_MENU, mediaTurn.step)
        assertNotNull(mediaTurn.reply)
        assertEquals(AttentionReason.MEDIA, adega.attentionFor(convId))

        val handoffTurn = runner.run(
            conversationId = convId,
            clientId = "c-att",
            input = OrderInput("loja"),
            now = baseNow + 60_000L,
            withEmojis = true,
            timeoutMinutes = 30,
        )
        assertEquals(OrderStep.HANDOFF, handoffTurn.step)
        assertNotNull(handoffTurn.reply)
        assertEquals(AttentionReason.HUMAN, adega.attentionFor(convId))
        assertEquals(listOf(AttentionReason.MEDIA, AttentionReason.HUMAN), adega.attentionHistory(convId))

        val silentTurn = runner.run(
            conversationId = convId,
            clientId = "c-att",
            input = OrderInput("tem alguém aí?"),
            now = baseNow + 120_000L,
            withEmojis = true,
            timeoutMinutes = 30,
        )
        assertEquals(OrderStep.HANDOFF, silentTurn.step)
        assertNull(silentTurn.reply)
    }

    @Test
    fun `resume after handoff answers again`() = runBlocking {
        val adega = newAdega()
        seedConfirmedCustomer(adega, clientId = "c-res", name = "Mariana")
        val runner = runnerFor(adega)
        val convId = "wa:res"

        // Sem estar em HANDOFF, resume devolve false
        assertFalse(runner.resume(convId, baseNow))

        val handoff = runner.run(
            conversationId = convId,
            clientId = "c-res",
            input = OrderInput("falar com a loja"),
            now = baseNow,
            withEmojis = true,
            timeoutMinutes = 30,
        )
        assertEquals(OrderStep.HANDOFF, handoff.step)

        val silent = runner.run(
            conversationId = convId,
            clientId = "c-res",
            input = OrderInput("Oi"),
            now = baseNow + 60_000L,
            withEmojis = true,
            timeoutMinutes = 30,
        )
        assertNull(silent.reply)

        assertTrue(runner.resume(convId, baseNow + 120_000L))
        assertFalse(runner.resume(convId, baseNow + 121_000L))
        assertNull(adega.attentionFor(convId))

        val answeredAgain = runner.run(
            conversationId = convId,
            clientId = "c-res",
            input = OrderInput("Oi"),
            now = baseNow + 180_000L,
            withEmojis = true,
            timeoutMinutes = 30,
        )
        assertEquals(OrderStep.MAIN_MENU, answeredAgain.step)
        assertNotNull(answeredAgain.reply)
        assertTrue(answeredAgain.reply!!.contains("*Olá, Mariana!*"))
    }

    @Test
    fun `timeout clears cart`() = runBlocking {
        val adega = newAdega()
        seedConfirmedCustomer(adega, clientId = "c-to", name = "Lucas")
        val runner = runnerFor(adega)
        val convId = "wa:to"

        // Inicia, abre categorias, escolhe Cervejas -> Heineken -> Gelada -> 1x e abre o carrinho
        runner.run(convId, "c-to", OrderInput("Oi"), baseNow, withEmojis = true, timeoutMinutes = 30)
        runner.run(convId, "c-to", OrderInput("1"), baseNow + 10_000L, withEmojis = true, timeoutMinutes = 30)
        runner.run(convId, "c-to", OrderInput("1"), baseNow + 20_000L, withEmojis = true, timeoutMinutes = 30)
        runner.run(convId, "c-to", OrderInput("1"), baseNow + 22_000L, withEmojis = true, timeoutMinutes = 30)
        runner.run(convId, "c-to", OrderInput("1"), baseNow + 25_000L, withEmojis = true, timeoutMinutes = 30)
        val inCart = runner.run(convId, "c-to", OrderInput("1"), baseNow + 30_000L, withEmojis = true, timeoutMinutes = 30)
        assertEquals(OrderStep.CART, inCart.step)
        assertEquals(1, inCart.state.cart.size)

        // Passam 31 minutos (> timeoutMinutes = 30)
        val afterTimeout = runner.run(
            conversationId = convId,
            clientId = "c-to",
            input = OrderInput("1"),
            now = baseNow + 30_000L + 31L * 60_000L,
            withEmojis = true,
            timeoutMinutes = 30,
        )
        assertEquals(OrderStep.MAIN_MENU, afterTimeout.step)
        assertTrue(afterTimeout.state.cart.isEmpty())
        assertTrue(afterTimeout.reply!!.contains("recomeçamos seu atendimento"))
    }

    @Test
    fun `apagar calls erase client and starts over`() = runBlocking {
        val adega = newAdega(nextOrderNumber = 20)
        val clientId = "c-lgpd"
        val convId = "wa:lgpd"
        seedConfirmedCustomer(adega, clientId = clientId, name = "Lucas")

        val deliveredOrder = OrderWithItems(
            order = Order(
                id = "ord-closed",
                orderNumber = 10,
                clientId = clientId,
                conversationId = convId,
                status = OrderStatus.DELIVERED,
                subtotalCents = 6490L,
                depositTotalCents = 0L,
                deliveryFeeCents = 500L,
                totalCents = 6990L,
                paymentMethod = PaymentMethod.PIX,
                cashChangeForCents = null,
                pixPrepayRequired = false,
                neighborhoodId = SampleCatalog.NB_CENTRO_ID,
                neighborhoodName = "Centro",
                deliveryAddress = "Rua das Flores, 120",
                deliveryReference = "",
                hasLocationPin = false,
                customerNameSnapshot = "Lucas",
                customerPhoneSnapshot = "11999990000",
                isNewCustomer = false,
                containsAlcohol = true,
                age18ConfirmedAt = baseNow - 86_400_000L,
                needsBottleExchange = false,
                estimatedDeliveryLabel = "30 a 45 min",
                createdAt = baseNow - 86_400_000L,
                deliveredAt = baseNow - 84_000_000L,
            ),
            items = listOf(
                OrderItem(
                    id = "oi-c1",
                    orderId = "ord-closed",
                    productId = SampleCatalog.PROD_HEINEKEN_ID,
                    variantId = SampleCatalog.VAR_HEINEKEN_FARDO_ID,
                    productNameSnapshot = "Heineken",
                    variantLabelSnapshot = "350 ml (fardo c/ 12)",
                    temperature = Temperature.COLD,
                    quantity = 1,
                    unitPriceCents = 6490L,
                    lineTotalCents = 6490L,
                    isAlcoholicSnapshot = true,
                    hasReturnableDepositSnapshot = false,
                    customerBringsDeposit = null,
                    depositUnitCentsSnapshot = 0L,
                    depositLineTotalCents = 0L,
                ),
            ),
        )
        val openOrder = OrderWithItems(
            order = deliveredOrder.order.copy(
                id = "ord-open",
                orderNumber = 19,
                status = OrderStatus.OUT_FOR_DELIVERY,
                createdAt = baseNow - 600_000L,
                deliveredAt = null,
                dispatchedAt = baseNow - 300_000L,
            ),
            items = listOf(deliveredOrder.items.single().copy(id = "oi-o1", orderId = "ord-open")),
        )
        adega.addPastOrder(deliveredOrder)
        adega.addPastOrder(openOrder)

        val runner = runnerFor(adega)
        val askConfirm = runner.run(convId, clientId, OrderInput("APAGAR"), baseNow, withEmojis = true, timeoutMinutes = 30)
        assertEquals(OrderStep.LGPD_CONFIRM, askConfirm.step)
        assertTrue(askConfirm.reply!!.contains("*Apagar seus dados?*"))

        val erased = runner.run(convId, clientId, OrderInput("1"), baseNow + 60_000L, withEmojis = true, timeoutMinutes = 30)
        assertEquals(OrderStep.START, erased.step)
        assertTrue(erased.state.cart.isEmpty())
        assertTrue(erased.reply!!.contains("Seus dados foram apagados"))
        assertTrue(erased.reply!!.contains("O pedido #19 que já está em andamento segue normalmente até a entrega."))

        val profileAfter = adega.profile(clientId)!!
        assertNotNull(profileAfter.anonymizedAt)
        assertFalse(profileAfter.nameConfirmed)
        assertEquals("Cliente removido", profileAfter.name)
        assertNull(profileAfter.savedAddress)
        assertNull(profileAfter.age18ConfirmedAt)

        // Pedido entregue foi anonimizado preservando o valor do caixa; pedido em entrega segue intacto
        val closedAfter = adega.order("ord-closed")!!.order
        assertNull(closedAfter.clientId)
        assertEquals("Cliente removido", closedAfter.customerNameSnapshot)
        assertEquals("", closedAfter.deliveryAddress)
        assertEquals(6990L, closedAfter.totalCents)

        val openAfter = adega.order("ord-open")!!.order
        assertEquals(clientId, openAfter.clientId)
        assertEquals("Lucas", openAfter.customerNameSnapshot)

        // Próxima mensagem na conversa recomeça do zero pedindo o nome
        val restarted = runner.run(convId, clientId, OrderInput("Oi"), baseNow + 120_000L, withEmojis = true, timeoutMinutes = 30)
        assertEquals(OrderStep.ASK_NAME, restarted.step)
        assertTrue(restarted.reply!!.contains("qual é o seu *nome*?"))
    }
}
