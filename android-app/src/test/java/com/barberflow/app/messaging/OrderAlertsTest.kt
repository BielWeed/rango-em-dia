package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.Temperature
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Aviso no celular de pedido novo e de pedido cancelado (plano 18/12): só quando o robô de verdade GRAVA o pedido, uma vez,
 * depois que a transação do lote gravou. Pedido recusado, repetido ou desfeito não avisa.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrderAlertsTest : OwnerNoticeHarness() {

    private suspend fun confirm(chatId: String = chat, eventKey: String = "confirm-${++eventSeq}", at: Long = clock + 60_000L) =
        processor(now = { at }).process(batch(chatId, event(eventKey, "1", time = at)))

    private suspend fun placeOrder(chatId: String = chat): String {
        say(chatId, *untilReview)
        assertEquals(OrderStep.REVIEW, RoomOrderSessionStore(db).load(chatId)?.state?.step)
        assertEquals(SendResult.Sent, confirm(chatId))
        return allOrders().last { it.order.conversationId == chatId }.order.id
    }

    // ---------- pedido novo ----------

    @Test fun `a confirmed order posts one notice with the customer, the total and the approved channel`() = runBlocking {
        val orderId = placeOrder()
        val order = allOrders().single().order
        assertEquals(orderId, order.id)
        assertEquals(1, delivered)

        val notification = requireNotNull(orderPosted("novo:$orderId"))
        assertEquals("Pedido novo de Lucas Teste — R$ 69,90", notification.title())
        assertEquals(6990L, order.totalCents)
        assertEquals("Pedido #${order.orderNumber} · ${order.neighborhoodName}", notification.bigText())
        assertEquals("pedidos_adega", notification.channelId)
        assertEquals(R.drawable.ic_stat_robo, notification.icon)
        val channel = requireNotNull(manager.getNotificationChannel("pedidos_adega"))
        assertEquals("Pedidos da casa", channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals(Notification.VISIBILITY_PRIVATE, channel.lockscreenVisibility)

        val open = shadowOf(requireNotNull(notification.contentIntent))
        assertTrue(open.isActivityIntent)
        assertEquals(MainActivity::class.java.name, open.savedIntent.component!!.className)
        assertEquals("PEDIDOS", open.savedIntent.getStringExtra(MainActivity.EXTRA_OPEN_TAB))
        assertTrue("FLAG_IMMUTABLE", open.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertNotNull("intenção com data única por pedido", open.savedIntent.data)
    }

    @Test fun `a new order rings until someone reacts and then stays silent in the tray`() = runBlocking {
        val orderId = placeOrder()
        fun toca(tag: String) = requireNotNull(orderPosted(tag)).flags and Notification.FLAG_INSISTENT != 0
        assertTrue(toca("novo:$orderId"))
        assertTrue(OrderStore(db).moveStatus(orderId, OrderStatus.CANCELLED, clock + 1, "teste") is StatusChangeResult.Moved)
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCancelled(orderId))
        assertFalse("cancelado toca uma vez só", toca("cancelado:$orderId"))

        OrderAlerts(context).calar()
        val calado = orderPosted("novo:$orderId")
        assertFalse(toca("novo:$orderId"))
        assertEquals("volta para a bandeja sem som", Notification.GROUP_ALERT_SUMMARY, requireNotNull(calado).groupAlertBehavior)
        assertEquals("Pedido novo de Lucas Teste — R$ 69,90", calado.title())
        assertNotNull("ainda abre o pedido", calado.contentIntent)
        assertNotNull(orderPosted("cancelado:$orderId"))
    }

    @Test fun `the lock screen shows no name and no value`() = runBlocking {
        val orderId = placeOrder()
        val notification = requireNotNull(orderPosted("novo:$orderId"))
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        val publicVersion = requireNotNull(notification.publicVersion)
        val publicTitle = publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        assertEquals("Pedido novo no WhatsApp", publicTitle)
        assertFalse(publicTitle.contains("Lucas") || publicTitle.contains("R$"))
        assertNull(publicVersion.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        assertEquals("Pedido cancelado", OrderAlerts.publicTitle(OrderNoticeKind.CANCELLED))
    }

    @Test fun `the same confirmation arriving again never posts a second notice`() = runBlocking {
        say(chat, *untilReview)
        val same = batch(chat, event("confirm-dup", "1", time = clock + 60_000L))
        processor(now = { clock + 60_000L }).process(same)
        processor(now = { clock + 60_000L }).process(same)
        assertEquals(1, allOrders().size)
        assertEquals(1, delivered)
        assertEquals(1, shadowOf(manager).allNotifications.size)
    }

    @Test fun `two orders get two notices and the same order raised twice replaces itself`() = runBlocking {
        val first = placeOrder(chat)
        val second = placeOrder(otherChat)
        assertEquals(2, shadowOf(manager).allNotifications.size)
        assertNotNull(orderPosted("novo:$first"))
        assertNotNull(orderPosted("novo:$second"))
        val notice = OrderNotice(OrderNoticeKind.CREATED, first, 14, "Lucas Teste", 6990L, "Centro")
        assertTrue(OrderAlerts(context).raise(notice))
        assertEquals(2, shadowOf(manager).allNotifications.size)
    }

    @Test fun `an order that is not confirmed yet never notifies`() = runBlocking {
        say(chat, *untilReview)
        assertEquals(OrderStep.REVIEW, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertTrue(allOrders().isEmpty())
        assertEquals(0, delivered)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `a client who finishes checkout and sends 1 in the same burst stops at review until the summary is sent`() = runBlocking {
        // Até o passo de troco (CHANGE): o próximo "100" monta o resumo (REVIEW), e um "1" no mesmo lote não pode gravar.
        say(chat, *untilReview.dropLast(1).toTypedArray())
        assertEquals(OrderStep.CHANGE, RoomOrderSessionStore(db).load(chat)?.state?.step)
        val at = clock + 60_000L
        assertEquals(
            SendResult.Sent,
            processor(now = { at }).process(
                batch(
                    chat,
                    event("burst-change", "100", time = at - 1),
                    event("burst-confirm", "1", time = at),
                ),
            ),
        )
        assertEquals("o pedido não pode gravar antes de o resumo sair", OrderStep.REVIEW, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertTrue(allOrders().isEmpty())
        assertEquals(0, delivered)
        assertEquals(0, shadowOf(manager).allNotifications.size)
        assertTrue(fake.sent.last().second.contains("Confira seu pedido"))

        // Depois que o resumo saiu, confirmar "1" grava o pedido de verdade e avisa o dono.
        assertEquals(SendResult.Sent, confirm(chat, eventKey = "confirm-after-review", at = at + 1_000L))
        val order = allOrders().single().order
        assertEquals(1, delivered)
        assertNotNull(orderPosted("novo:${order.id}"))
    }

    @Test fun `an order the store refuses never notifies`() = runBlocking {
        say(chat, *untilReview)
        // A loja fecha entre o resumo e o "1": o pedido é recusado e nada é gravado.
        RoomStoreRepository(db).setOpen(false)
        confirm()
        assertTrue(allOrders().isEmpty())
        assertEquals(0, delivered)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `a batch that rolls back after the order was written never notifies`() = runBlocking {
        say(chat, *untilReview)
        // Depois do pedido gravado dentro do lote, o lote é desfeito (a notificação do WhatsApp mudou): nada fica.
        val at = clock + 60_000L
        processor(now = { at }, snapshotCurrent = { allOrders().isEmpty() }).process(batch(chat, event("roll", "1", time = at)))
        assertTrue("o pedido foi desfeito junto", allOrders().isEmpty())
        assertEquals(0, delivered)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `the notice is delivered after the order is committed, never inside the transaction`() = runBlocking {
        say(chat, *untilReview)
        var ordersWhenDelivered = -1
        var inTransaction = true
        val at = clock + 60_000L
        processor(
            now = { at },
            sink = { _ ->
                ordersWhenDelivered = allOrders().size
                inTransaction = db.inTransaction()
            },
        ).process(batch(chat, event("c", "1", time = at)))
        assertEquals(1, ordersWhenDelivered)
        assertFalse("o aviso não pode sair de dentro da transação", inTransaction)
    }

    @Test fun `a failing sink never breaks the robot and the order stays recorded`() = runBlocking {
        say(chat, *untilReview)
        val at = clock + 60_000L
        val result = processor(now = { at }, sink = { throw IllegalStateException("sistema falhou") })
            .process(batch(chat, event("c", "1", time = at)))
        assertEquals(SendResult.Sent, result)
        assertEquals(1, allOrders().size)
    }

    @Test fun `a new order notice is skipped when the owner already moved the order on`() = runBlocking {
        val orderId = placeOrder()
        manager.cancelAll()
        assertTrue(OrderStore(db).moveStatus(orderId, OrderStatus.ACCEPTED, clock) is StatusChangeResult.Moved)
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCreated(orderId))
        assertNull(orderPosted("novo:$orderId"))
        // E um pedido que não existe mais não derruba nada.
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCreated("nao-existe"))
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `the notice follows the denied permission rule and never throws`() {
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val notice = OrderNotice(OrderNoticeKind.CREATED, "o1", 14, "Lucas Teste", 6990L, "Centro")
        assertFalse(OrderAlerts(context).raise(notice))
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(OrderAlerts(context) { _, _, _ -> throw SecurityException("negado") }.raise(notice))
    }

    /** Quem segura o aviso e toca em "Silencioso" não desliga o canal: o pedido chega mudo, e a tela dizia que estava tudo certo. */
    @Test fun `a silenced order channel is reported and a new one vibrates`() {
        OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CREATED, "o1", 14, "Lucas Teste", 6990L, "Centro"))
        assertTrue(manager.getNotificationChannel(OrderAlerts.CHANNEL_ID).shouldVibrate())
        fun troca(importancia: Int, mudo: Boolean) {
            manager.deleteNotificationChannel(OrderAlerts.CHANNEL_ID)
            manager.createNotificationChannel(android.app.NotificationChannel(OrderAlerts.CHANNEL_ID, "x", importancia).apply { if (mudo) setSound(null, null) })
        }
        val acusa = RobotAlertsState.ChannelsOff(listOf(OrderAlerts.CHANNEL_NAME))
        troca(NotificationManager.IMPORTANCE_LOW, false); assertEquals(acusa, RobotAlerts.alertsState(context))
        assertTrue("mudo ainda aparece na bandeja", OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CREATED, "o2", 15, "Lucas Teste", 6990L, "Centro")))
        troca(NotificationManager.IMPORTANCE_HIGH, true); assertEquals(acusa, RobotAlerts.alertsState(context))
        troca(NotificationManager.IMPORTANCE_HIGH, false); assertEquals(RobotAlertsState.Enabled, RobotAlerts.alertsState(context))
    }

    @Test fun `the alerts-enabled check also sees a blocked order channel`() {
        OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CREATED, "o1", 14, "Lucas Teste", 6990L, "Centro"))
        assertTrue(RobotAlerts.areAlertsEnabled(context))
        manager.deleteNotificationChannel(OrderAlerts.CHANNEL_ID)
        manager.createNotificationChannel(android.app.NotificationChannel(OrderAlerts.CHANNEL_ID, "x", NotificationManager.IMPORTANCE_NONE))
        assertFalse(RobotAlerts.areAlertsEnabled(context))
    }

    // ---------- o texto ----------

    @Test fun `the money is written like the rest of the app, in reais from cents`() {
        assertEquals("Pedido novo de Marina — R$ 1.284,90", OrderAlerts.title(OrderNoticeKind.CREATED, "Marina", 128_490L))
        assertEquals("Pedido novo de Marina — R$ 0,05", OrderAlerts.title(OrderNoticeKind.CREATED, "Marina", 5L))
        assertEquals("Pedido cancelado: Marina — R$ 69,90", OrderAlerts.title(OrderNoticeKind.CANCELLED, "Marina", 6_990L))
        assertEquals("Pedido #7 · Centro", OrderAlerts.text(OrderNotice(OrderNoticeKind.CREATED, "o", 7, "Marina", 100L, "Centro")))
        assertEquals(
            "Pedido #7 · Centro\nHeineken Lata 350 ml acabou — o robô parou de vender",
            OrderAlerts.text(
                OrderNotice(
                    kind = OrderNoticeKind.CREATED,
                    orderId = "o",
                    orderNumber = 7,
                    clientName = "Marina",
                    totalCents = 100L,
                    neighborhoodName = "Centro",
                    soldOutItems = listOf("Heineken Lata 350 ml"),
                ),
            ),
        )
        assertEquals(
            "Pedido #7\nHeineken Lata acabou — o robô parou de vender\nGelo 5 kg acabou — o robô parou de vender",
            OrderAlerts.text(
                OrderNotice(
                    kind = OrderNoticeKind.CREATED,
                    orderId = "o",
                    orderNumber = 7,
                    clientName = "Marina",
                    totalCents = 100L,
                    neighborhoodName = "",
                    soldOutItems = listOf("Heineken Lata", "Gelo 5 kg"),
                ),
            ),
        )
        assertEquals("Pedido #7 foi cancelado.", OrderAlerts.text(OrderNotice(OrderNoticeKind.CANCELLED, "o", 7, "Marina", 100L, "Centro")))
    }

    @Test fun `new order notice appends sold out line when the order brings stock count to zero`() = runBlocking {
        val catalog = RoomCatalogRepository(db, now = { clock - 10_000L })
        val heineken = requireNotNull(catalog.snapshot().variant(SampleCatalog.VAR_HEINEKEN_FARDO_ID))
        assertTrue(catalog.saveVariant(heineken.copy(stockCount = 1)))

        val orderId = placeOrder()
        val order = allOrders().single().order
        val notification = requireNotNull(orderPosted("novo:$orderId"))
        assertEquals(
            "Pedido #${order.orderNumber} · ${order.neighborhoodName}\nHeineken 350 ml (fardo c/ 12) acabou — o robô parou de vender",
            notification.bigText(),
        )
    }

    @Test fun `new order notice stays plain when stock count remains above zero`() = runBlocking {
        val catalog = RoomCatalogRepository(db, now = { clock - 10_000L })
        val heineken = requireNotNull(catalog.snapshot().variant(SampleCatalog.VAR_HEINEKEN_FARDO_ID))
        assertTrue(catalog.saveVariant(heineken.copy(stockCount = 3)))

        val orderId = placeOrder()
        val order = allOrders().single().order
        val notification = requireNotNull(orderPosted("novo:$orderId"))
        assertEquals("Pedido #${order.orderNumber} · ${order.neighborhoodName}", notification.bigText())
    }

    @Test fun `new order notice lists a sold out variant only once even when cold and natural share it`() = runBlocking {
        val catalog = RoomCatalogRepository(db, now = { clock - 10_000L })
        val heineken = requireNotNull(catalog.snapshot().variant(SampleCatalog.VAR_HEINEKEN_FARDO_ID))
        assertTrue(catalog.saveVariant(heineken.copy(stockCount = 2)))

        val created = OrderStore(db).createOrder(
            draft = OrderDraft(
                orderKey = "ord-mixed-zero",
                clientId = "client",
                conversationId = chat,
                items = listOf(
                    OrderDraftItem(
                        productId = SampleCatalog.PROD_HEINEKEN_ID,
                        variantId = SampleCatalog.VAR_HEINEKEN_FARDO_ID,
                        temperature = Temperature.COLD,
                        quantity = 1,
                        expectedUnitPriceCents = 6490L,
                    ),
                    OrderDraftItem(
                        productId = SampleCatalog.PROD_HEINEKEN_ID,
                        variantId = SampleCatalog.VAR_HEINEKEN_FARDO_ID,
                        temperature = Temperature.NATURAL,
                        quantity = 1,
                        expectedUnitPriceCents = 5990L,
                    ),
                ),
                customerBringsDeposit = null,
                neighborhoodId = SampleCatalog.NB_CENTRO_ID,
                deliveryAddress = "Rua das Flores, 120",
                paymentMethod = PaymentMethod.PIX,
                expectedTotalCents = 6490L + 5990L + 500L,
            ),
            now = clock + 10_000L,
        ) as CreateOrderResult.Created

        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCreated(created.order.order.id))
        val notification = requireNotNull(orderPosted("novo:${created.order.order.id}"))
        assertEquals(
            "Pedido #${created.order.order.orderNumber} · Centro\nHeineken 350 ml (fardo c/ 12) acabou — o robô parou de vender",
            notification.bigText(),
        )
    }

    // ---------- pedido cancelado ----------

    @Test fun `cancelling an order fires the hook once, after the commit, and never again for the same cancel`() = runBlocking {
        val orderId = placeOrder()
        val fired = mutableListOf<String>()
        var statusWhenFired: OrderStatus? = null
        var inTransaction = true
        val store = OrderStore(db, onOrderCancelled = { id ->
            fired += id
            statusWhenFired = runBlocking { OrderStore(db).order(id)?.order?.status }
            inTransaction = db.inTransaction()
        })
        assertTrue(store.moveStatus(orderId, OrderStatus.CANCELLED, clock + 1, "cliente desistiu") is StatusChangeResult.Moved)
        assertEquals(listOf(orderId), fired)
        assertEquals(OrderStatus.CANCELLED, statusWhenFired)
        assertFalse(inTransaction)
        // Toque duplo, ou cancelar o que já foi cancelado, não avisa de novo.
        assertTrue(store.moveStatus(orderId, OrderStatus.CANCELLED, clock + 2) is StatusChangeResult.Unchanged)
        assertEquals(listOf(orderId), fired)
    }

    @Test fun `a move that is not a cancel, or not allowed, or of an unknown order never fires the cancel hook`() = runBlocking {
        val orderId = placeOrder()
        val fired = mutableListOf<String>()
        val store = OrderStore(db, onOrderCancelled = { fired += it })
        assertTrue(store.moveStatus(orderId, OrderStatus.ACCEPTED, clock + 1) is StatusChangeResult.Moved)
        assertTrue(store.moveStatus(orderId, OrderStatus.OUT_FOR_DELIVERY, clock + 2) is StatusChangeResult.Moved)
        assertTrue(store.moveStatus(orderId, OrderStatus.DELIVERED, clock + 3) is StatusChangeResult.Moved)
        // Entregue não volta atrás: o cancelamento é recusado e nada avisa.
        assertTrue(store.moveStatus(orderId, OrderStatus.CANCELLED, clock + 4) is StatusChangeResult.NotAllowed)
        assertEquals(StatusChangeResult.NotFound, store.moveStatus("nao-existe", OrderStatus.CANCELLED, clock + 5))
        assertTrue(fired.isEmpty())
    }

    @Test fun `the owner own cancel in the screens stays silent, because nothing hooks the plain store`() = runBlocking {
        val orderId = placeOrder()
        manager.cancelAll()
        assertTrue(OrderStore(db).moveStatus(orderId, OrderStatus.CANCELLED, clock + 1) is StatusChangeResult.Moved)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `the cancelled notice reads the committed order and sits beside the new order notice`() = runBlocking {
        val orderId = placeOrder()
        assertTrue(OrderStore(db).moveStatus(orderId, OrderStatus.CANCELLED, clock + 1, "teste") is StatusChangeResult.Moved)
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCancelled(orderId))
        val cancelled = requireNotNull(orderPosted("cancelado:$orderId"))
        assertEquals("Pedido cancelado: Lucas Teste — R$ 69,90", cancelled.title())
        assertEquals("Pedido #${allOrders().single().order.orderNumber} foi cancelado.", cancelled.bigText())
        assertNotNull("o aviso de pedido novo continua", orderPosted("novo:$orderId"))
        assertEquals(2, shadowOf(manager).allNotifications.size)
        assertEquals("Pedido cancelado", requireNotNull(cancelled.publicVersion).extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    @Test fun `a cancelled notice is skipped when the order is not cancelled any more or does not exist`() = runBlocking {
        val orderId = placeOrder()
        manager.cancelAll()
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCancelled(orderId)) // ainda NEW
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCancelled("nao-existe"))
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }
}
