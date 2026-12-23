package com.barberflow.app.messaging

import android.content.Context
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.contatos.preBlockId
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pedido já gravado cuja confirmação não consegue mais sair: a linha não pode ficar PENDING para sempre em silêncio. Ela é
 * encerrada e a dona é avisada uma vez, desde que o pedido ainda valha.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StuckConfirmationTest : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private var t: Long = clock
    private var expected: ConversationBinding? = null
    private var notificationCurrent = true
    private var dismissed = false
    private var licensed = true

    private val gated = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String): SendResult = deliverOperationalReply(
            bindings = bindings,
            settings = settings,
            expected = expected,
            conversationId = conversationId,
            now = { t },
            extraPermitted = { notificationCurrent && licensed },
            effect = {
                fake.sent += conversationId to body
                SendResult.Sent
            },
        )
    }

    /** O primeiro envio faz [first] no lugar de entregar; os seguintes vão pela porta de verdade. */
    private fun firstSend(first: suspend () -> SendResult) = object : MessagingAdapter {
        private var calls = 0
        override suspend fun send(conversationId: String, body: String): SendResult =
            if (++calls == 1) first() else gated.send(conversationId, body)
    }

    private fun proc(adapter: MessagingAdapter = gated, pacing: ReplyPacing = ReplyPacing.None) = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = { licensed && !settings.paused },
        now = { t },
        onDispatch = { expected = it },
        settings = settings,
        replyPacing = pacing,
        snapshotCurrent = { notificationCurrent },
        notificationDismissed = { dismissed },
        conversationEngine = orderEngine(),
        onOwnerNotice = { n -> OwnerNoticeDelivery.deliver(context, db, n) },
    )

    private suspend fun row(id: String): OutboxEntity = requireNotNull(db.dao().outboxMessage(id)) { "sem linha $id" }

    private suspend fun goToReview() {
        say(chat, *untilReview)
        assertEquals("REVIEW", db.dao().conversation(chat)?.step)
        fake.sent.clear()
        t = clock + 60_000L
    }

    /** Um pedido antigo com a confirmação ainda na fila e o "1" do pedido novo: duas confirmações no mesmo lote. */
    private suspend fun twoConfirmations(): OperationalBatch {
        goToReview()
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-old", orderNumber = 3, clientId = "client", status = "NEW",
                createdAt = t - OpenOrderPolicy.OPEN_ORDER_WINDOW_MS - 1000,
            ),
        )
        t += 2000
        db.dao().insertEvent(InboundEventEntity("old", t - 500))
        db.dao().enqueue(OutboxEntity("reply:old", chat, "Pedido #3 recebido", "confirm:old|o:ord-old"))
        return batch(chat, event("old", "1", t - 500), event("c1", "1", t))
    }

    private suspend fun assertClosedAndWarned(vararg ids: String) {
        for (id in ids) {
            assertEquals("$id não pode ficar na fila", "CANCELLED", row(id).state)
            assertTrue("a dona precisa saber de $id", settings.isConfirmationWarningRecorded(id))
        }
        assertTrue(settings.dismissedConfirmationWarnings.any { it.message.contains("não foi enviada") })
    }

    private fun fillGlobalHour() {
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit()
            .putLong("op_hour_window", t)
            .putInt("op_hour_count", MessagingSettings.MAX_HOURLY_REPLIES)
            .commit()
    }

    @Before fun setupStuck() {
        settings = MessagingSettings(context).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        t = clock
        expected = null
        notificationCurrent = true
        dismissed = false
        licensed = true
    }

    @After fun teardownStuck() {
        settings.setListenerConnected(false)
    }

    // ---- A primeira confirmação do lote não sai: o que acontece com a segunda --------------------------------------

    @Test fun `the second confirmation is closed and warned when the first one ends as failed`() = runBlocking {
        val events = twoConfirmations()

        proc(adapter = firstSend { SendResult.Failed("recusado pelo celular") }).process(events)

        assertEquals("FAILED", row("reply:old").state)
        assertTrue(settings.isConfirmationWarningRecorded("reply:old"))
        assertClosedAndWarned("reply:c1")
    }

    @Test fun `the second confirmation is closed and warned when the first one ends uncertain`() = runBlocking {
        val events = twoConfirmations()

        proc(adapter = firstSend { throw IllegalStateException("o envio caiu no meio") }).process(events)

        assertEquals("UNCERTAIN", row("reply:old").state)
        assertFalse("a incerta tem alerta próprio de conferência", settings.isConfirmationWarningRecorded("reply:old"))
        assertClosedAndWarned("reply:c1")
    }

    @Test fun `the second confirmation is closed when the notification was dismissed while the first failed`() = runBlocking {
        val events = twoConfirmations()

        proc(adapter = firstSend {
            notificationCurrent = false
            dismissed = true
            SendResult.Failed("recusado pelo celular")
        }).process(events)

        assertClosedAndWarned("reply:c1")
    }

    @Test fun `control - a replaced notification keeps the second confirmation for the newer one`() = runBlocking {
        val events = twoConfirmations()

        proc(adapter = firstSend {
            notificationCurrent = false
            SendResult.Failed("recusado pelo celular")
        }).process(events)

        assertEquals("PENDING", row("reply:c1").state)
        assertFalse(settings.isConfirmationWarningRecorded("reply:c1"))
    }

    @Test fun `the second confirmation is closed and warned when the send quota refuses the first one`() = runBlocking {
        val events = twoConfirmations()

        proc(adapter = firstSend { SendResult.Unavailable(MessagingSettings.RATE_LIMIT_UNAVAILABLE_REASON) }).process(events)

        assertClosedAndWarned("reply:old", "reply:c1")
    }

    @Test fun `a failed confirmation of an order the store cancelled meanwhile is not reported`() = runBlocking {
        goToReview()

        proc(adapter = firstSend {
            val order = requireNotNull(db.orders().order(allOrders().single().order.id))
            db.orders().updateOrder(order.copy(status = "CANCELLED"))
            SendResult.Failed("recusado pelo celular")
        }).process(batch(chat, event("c1", "1", t)))

        assertEquals("FAILED", row("reply:c1").state)
        assertTrue("a loja cancelou: nada de alerta", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `a confirmation left behind by an order already delivered is closed without a warning`() = runBlocking {
        goToReview()

        proc(adapter = firstSend {
            val order = requireNotNull(db.orders().order(allOrders().single().order.id))
            db.orders().updateOrder(order.copy(status = "DELIVERED"))
            SendResult.Failed("recusado pelo celular")
        }).process(batch(chat, event("c1", "1", t)))

        assertEquals("FAILED", row("reply:c1").state)
        assertTrue("já entregue: nada de alerta", settings.dismissedConfirmationWarnings.isEmpty())
    }

    // ---- Licença vence com o envio no meio --------------------------------------------------------------------------

    @Test fun `a license that expires during the pacing closes the confirmation and warns`() = runBlocking {
        goToReview()

        proc(pacing = ReplyPacing { licensed = false }).process(batch(chat, event("c1", "1", t)))

        assertTrue(fake.sent.isEmpty())
        assertEquals(OrderStatus.NEW, allOrders().single().order.status)
        assertClosedAndWarned("reply:c1")
    }

    @Test fun `a license that expires while sending closes the confirmation and warns`() = runBlocking {
        goToReview()

        proc(adapter = firstSend {
            licensed = false
            gated.send(chat, "Pedido recebido")
        }).process(batch(chat, event("c1", "1", t)))

        assertTrue(fake.sent.isEmpty())
        assertClosedAndWarned("reply:c1")
    }

    @Test fun `control - a dropped listener during the pacing keeps the confirmation queued`() = runBlocking {
        goToReview()

        proc(pacing = ReplyPacing {
            licensed = false
            settings.setListenerConnected(false)
        }).process(batch(chat, event("c1", "1", t)))

        assertEquals("PENDING", row("reply:c1").state)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    // ---- Limite geral por hora --------------------------------------------------------------------------------------

    @Test fun `the hourly limit on a resend closes the waiting confirmation and warns`() = runBlocking {
        goToReview()
        val events = batch(chat, event("c1", "1", t))
        proc(adapter = firstSend { SendResult.Unavailable("Sem ação de resposta compatível") }).process(events)
        assertEquals("PENDING", row("reply:c1").state)
        t += 2000
        fillGlobalHour()

        proc().process(events)

        assertTrue(settings.paused)
        assertClosedAndWarned("reply:c1")
    }

    @Test fun `the hourly limit on a new message closes the confirmation that was waiting`() = runBlocking {
        val events = twoConfirmations()
        fillGlobalHour()

        proc().process(events)

        assertTrue(settings.paused)
        assertClosedAndWarned("reply:old")
    }

    // ---- Fala da dona com confirmação pendente na fila --------------------------------------------------------------

    /** Grava um pedido de verdade e deixa a confirmação dele PENDING na fila (notificação mudou durante a espera). */
    private suspend fun leavePendingConfirmation(id: String = "c1", dismiss: Boolean = false): Long {
        goToReview()
        val at = t
        proc(
            pacing = ReplyPacing {
                notificationCurrent = false
                if (dismiss) dismissed = true
            },
        ).process(batch(chat, event(id, "1", at)))
        assertEquals("PENDING", row("reply:$id").state)
        assertEquals(OrderStatus.NEW, allOrders().single().order.status)
        assertTrue(fake.sent.isEmpty())
        notificationCurrent = true
        dismissed = false
        return at
    }

    @Test fun `stale batch with owner speech cancels pending confirmation and warns once`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1")
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
        t += 2_000L
        val warnedAt = t
        val own = event("own-stale", "Pode deixar que eu falo com ele", time = t - 1_000L, own = true)
        val staleBatch = batch(chat, event("c1", "1", confirmAt), own)
        notificationCurrent = false

        assertNull(proc().process(staleBatch))

        assertTrue(bindings.get(chat)!!.paused)
        assertClosedAndWarned("reply:c1")
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertTrue(settings.dismissedConfirmationWarnings.single().message.contains("Lucas Teste"))
        assertEquals(warnedAt, settings.dismissedConfirmationWarnings.single().recordedAt)
        assertTrue(fake.sent.isEmpty())

        // Repetir o mesmo lote antigo não avisa de novo.
        t += 1_000L
        assertNull(proc().process(staleBatch))
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertEquals(warnedAt, settings.dismissedConfirmationWarnings.single().recordedAt)
        assertEquals(1, settings.clearDismissedConfirmationWarnings())
        assertNull(proc().process(staleBatch))
        assertTrue("repetir o lote antigo não reabre o aviso", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `recordOwnerSpeechOfStaleBatch cancels pending confirmation and warns once`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1")
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
        t += 2_000L
        val warnedAt = t
        val own = event("own-service-stale", "Pode deixar que eu falo com ele", time = t - 1_000L, own = true)
        val staleBatch = batch(chat, event("c1", "1", confirmAt), own)

        proc().recordOwnerSpeechOfStaleBatch(staleBatch)

        assertTrue(bindings.get(chat)!!.paused)
        assertClosedAndWarned("reply:c1")
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertTrue(settings.dismissedConfirmationWarnings.single().message.contains("Lucas Teste"))
        assertEquals(warnedAt, settings.dismissedConfirmationWarnings.single().recordedAt)
        assertTrue(fake.sent.isEmpty())

        // Repetir o mesmo lote antigo não avisa de novo.
        t += 1_000L
        proc().recordOwnerSpeechOfStaleBatch(staleBatch)
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertEquals(warnedAt, settings.dismissedConfirmationWarnings.single().recordedAt)
    }

    @Test fun `current batch with owner speech cancels pending confirmation and warns once`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1")
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
        t += 2_000L
        val warnedAt = t
        val own = event("own-current", "Pode deixar que eu falo com ele", time = t - 1_000L, own = true)
        val currentBatch = batch(chat, event("c1", "1", confirmAt), own)

        assertNull(proc().process(currentBatch))

        assertTrue(bindings.get(chat)!!.paused)
        assertClosedAndWarned("reply:c1")
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertTrue(settings.dismissedConfirmationWarnings.single().message.contains("Lucas Teste"))
        assertEquals(warnedAt, settings.dismissedConfirmationWarnings.single().recordedAt)
        assertTrue(fake.sent.isEmpty())

        // Repetir o mesmo lote atual não avisa de novo.
        t += 1_000L
        assertNull(proc().process(currentBatch))
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertEquals(warnedAt, settings.dismissedConfirmationWarnings.single().recordedAt)
        assertEquals(1, settings.clearDismissedConfirmationWarnings())
        assertNull(proc().process(currentBatch))
        assertTrue("repetir o lote atual não reabre o aviso", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `stale owner speech cancels pending confirmation of a cancelled order without warning`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1")
        val order = requireNotNull(db.orders().order(allOrders().single().order.id))
        db.orders().updateOrder(order.copy(status = "CANCELLED"))
        t += 2_000L
        val own = event("own-stale-cancelled", "Cancelei o pedido aqui", time = t - 1_000L, own = true)
        notificationCurrent = false

        assertNull(proc().process(batch(chat, event("c1", "1", confirmAt), own)))

        assertTrue(bindings.get(chat)!!.paused)
        assertEquals("CANCELLED", row("reply:c1").state)
        assertFalse(settings.isConfirmationWarningRecorded("reply:c1"))
        assertTrue("pedido cancelado não gera aviso", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `current batch with owner speech cancels pending confirmation of a cancelled order without warning`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1")
        val order = requireNotNull(db.orders().order(allOrders().single().order.id))
        db.orders().updateOrder(order.copy(status = "CANCELLED"))
        t += 2_000L
        val own = event("own-current-cancelled", "Cancelei o pedido aqui", time = t - 1_000L, own = true)

        assertNull(proc().process(batch(chat, event("c1", "1", confirmAt), own)))

        assertTrue(bindings.get(chat)!!.paused)
        assertEquals("CANCELLED", row("reply:c1").state)
        assertFalse(settings.isConfirmationWarningRecorded("reply:c1"))
        assertTrue("pedido cancelado não gera aviso", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `stale owner speech cancels pending confirmation of a delivered order without warning`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1")
        val order = requireNotNull(db.orders().order(allOrders().single().order.id))
        db.orders().updateOrder(order.copy(status = "DELIVERED"))
        t += 2_000L
        val own = event("own-stale-delivered", "Já entregamos por aqui", time = t - 1_000L, own = true)

        proc().recordOwnerSpeechOfStaleBatch(batch(chat, event("c1", "1", confirmAt), own))

        assertTrue(bindings.get(chat)!!.paused)
        assertEquals("CANCELLED", row("reply:c1").state)
        assertFalse(settings.isConfirmationWarningRecorded("reply:c1"))
        assertTrue("pedido entregue não gera aviso", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `owner speech does not warn again when the pending confirmation was already warned`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1", dismiss = true)
        assertTrue(settings.isConfirmationWarningRecorded("reply:c1"))
        assertEquals(1, settings.clearDismissedConfirmationWarnings())
        t += 2_000L
        val own = event("own-already-warned", "Já te respondo", time = t - 1_000L, own = true)
        notificationCurrent = false

        assertNull(proc().process(batch(chat, event("c1", "1", confirmAt), own)))

        assertTrue(bindings.get(chat)!!.paused)
        assertEquals("CANCELLED", row("reply:c1").state)
        assertTrue("confirmação já avisada não avisa de novo", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `owner speech without a pending confirmation pauses without warning`() = runBlocking {
        db.dao().enqueue(OutboxEntity("reply:normal", chat, "Qual o sabor?", "reply:normal"))
        t += 2_000L
        notificationCurrent = false

        assertNull(proc().process(batch(chat, event("own-stale-plain", "Já te atendo", time = t - 1_000L, own = true))))

        assertTrue(bindings.get(chat)!!.paused)
        assertEquals("CANCELLED", row("reply:normal").state)
        assertTrue("resposta comum não gera aviso de pedido", settings.dismissedConfirmationWarnings.isEmpty())

        // Lote atual sem nenhuma confirmação pendente: também pausa sem aviso.
        notificationCurrent = true
        assertNull(proc().process(batch(otherChat, event("own-current-empty", "Já te atendo", time = t - 500L, own = true))))

        assertTrue(bindings.get(otherChat)!!.paused)
        assertTrue("sem confirmação pendente não gera aviso", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `rolled back stale owner speech transaction records no warning`() = runBlocking {
        leavePendingConfirmation("c1")
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_pause_cancel BEFORE UPDATE ON outbox BEGIN SELECT RAISE(ABORT, 'test rollback'); END",
        )
        try {
            t += 2_000L
            val own = event("own-rollback", "Pode deixar que eu atendo", time = t - 1_000L, own = true)
            val thrown = runCatching { proc().recordOwnerSpeechOfStaleBatch(batch(chat, own)) }.exceptionOrNull()

            assertTrue("a falha do banco interrompe a transação", thrown != null)
            assertFalse("a pausa voltou atrás", bindings.get(chat)!!.paused)
            assertEquals("a confirmação segue pendente", "PENDING", row("reply:c1").state)
            assertFalse(settings.isConfirmationWarningRecorded("reply:c1"))
            assertTrue("transação desfeita não avisa", settings.dismissedConfirmationWarnings.isEmpty())
        } finally {
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_pause_cancel")
        }
    }

    // ---- Bloqueio pelo nome novo com confirmação pendente na fila ---------------------------------------------------

    private suspend fun savePreBlockMarker(label: String = "João", seed: String = "contato-joao"): String {
        val id = preBlockId(seed)
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(id, label, clientId = null, paused = true, lastSeenAt = 0L, blocked = true, pausedAt = 0L),
        )
        return id
    }

    private fun batchWithLabel(chatId: String, label: String, vararg events: OperationalEvent) =
        OperationalBatch(chatId, OperationalIdentitySource.SHORTCUT, label, events.toList())

    @Test fun `label block with pending confirmation cancels it, warns once and never replies`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1")
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
        val markerId = savePreBlockMarker("João")
        t += 2_000L
        val warnedAt = t
        val renamedBatch = batchWithLabel(chat, "João", event("c1", "1", confirmAt), event("msg-renamed", "Oi", t))

        assertNull(proc().process(renamedBatch))

        assertTrue(bindings.get(chat)!!.blocked)
        assertEquals("João", bindings.get(chat)!!.displayLabel)
        assertNull("marcador sem cliente é consumido", bindings.get(markerId))
        assertClosedAndWarned("reply:c1")
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertTrue(settings.dismissedConfirmationWarnings.single().message.contains("Lucas Teste"))
        assertEquals(warnedAt, settings.dismissedConfirmationWarnings.single().recordedAt)
        assertTrue(fake.sent.isEmpty())

        // Repetir o mesmo lote não avisa de novo nem envia nada.
        t += 1_000L
        assertNull(proc().process(renamedBatch))
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertEquals(warnedAt, settings.dismissedConfirmationWarnings.single().recordedAt)
        assertTrue(fake.sent.isEmpty())
        assertEquals(1, settings.clearDismissedConfirmationWarnings())
        assertNull(proc().process(renamedBatch))
        assertTrue("repetir o lote bloqueado não reabre o aviso", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `label block cancels pending confirmation of a cancelled order without warning`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1")
        val order = requireNotNull(db.orders().order(allOrders().single().order.id))
        db.orders().updateOrder(order.copy(status = "CANCELLED"))
        savePreBlockMarker("João")
        t += 2_000L

        assertNull(proc().process(batchWithLabel(chat, "João", event("c1", "1", confirmAt), event("msg-renamed-cancelled", "Oi", t))))

        assertTrue(bindings.get(chat)!!.blocked)
        assertEquals("CANCELLED", row("reply:c1").state)
        assertFalse(settings.isConfirmationWarningRecorded("reply:c1"))
        assertTrue("pedido cancelado não gera aviso", settings.dismissedConfirmationWarnings.isEmpty())
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `label block does not warn again when the pending confirmation was already warned`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1", dismiss = true)
        assertTrue(settings.isConfirmationWarningRecorded("reply:c1"))
        assertEquals(1, settings.clearDismissedConfirmationWarnings())
        savePreBlockMarker("João")
        t += 2_000L

        assertNull(proc().process(batchWithLabel(chat, "João", event("c1", "1", confirmAt), event("msg-renamed-warned", "Oi", t))))

        assertTrue(bindings.get(chat)!!.blocked)
        assertEquals("CANCELLED", row("reply:c1").state)
        assertTrue("confirmação já avisada não avisa de novo", settings.dismissedConfirmationWarnings.isEmpty())
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `label block without a pending confirmation blocks without warning`() = runBlocking {
        db.dao().enqueue(OutboxEntity("reply:normal", chat, "Qual o sabor?", "reply:normal"))
        savePreBlockMarker("João")
        t += 2_000L

        assertNull(proc().process(batchWithLabel(chat, "João", event("msg-renamed-plain", "Oi", t))))

        assertTrue(bindings.get(chat)!!.blocked)
        assertEquals("CANCELLED", row("reply:normal").state)
        assertTrue("resposta comum não gera aviso de pedido", settings.dismissedConfirmationWarnings.isEmpty())
        assertTrue(fake.sent.isEmpty())

        // Conversa sem nenhuma linha na fila: também bloqueia sem aviso.
        savePreBlockMarker("Pedro", seed = "contato-pedro")
        assertNull(proc().process(batchWithLabel(otherChat, "Pedro", event("msg-renamed-empty", "Oi", t))))

        assertTrue(bindings.get(otherChat)!!.blocked)
        assertTrue("sem confirmação na fila não gera aviso", settings.dismissedConfirmationWarnings.isEmpty())
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `label change without a pre-block marker does not cancel the pending confirmation`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1")
        t += 2_000L

        val result = proc().process(batchWithLabel(chat, "João", event("c1", "1", confirmAt), event("msg-renamed-free", "Oi", t)))

        assertEquals(SendResult.Sent, result)
        assertFalse(bindings.get(chat)!!.blocked)
        assertEquals("João", bindings.get(chat)!!.displayLabel)
        assertEquals("SENT", row("reply:c1").state)
        assertFalse(settings.isConfirmationWarningRecorded("reply:c1"))
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `rolled back label block transaction records no warning`() = runBlocking {
        val confirmAt = leavePendingConfirmation("c1")
        val markerId = savePreBlockMarker("João")
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_label_block_cancel BEFORE UPDATE ON outbox BEGIN SELECT RAISE(ABORT, 'test rollback'); END",
        )
        try {
            t += 2_000L
            val thrown = runCatching {
                proc().process(batchWithLabel(chat, "João", event("c1", "1", confirmAt), event("msg-renamed-rollback", "Oi", t)))
            }.exceptionOrNull()

            assertTrue("a falha do banco interrompe a transação", thrown != null)
            assertFalse("o bloqueio voltou atrás", bindings.get(chat)!!.blocked)
            assertTrue("o marcador voltou atrás", bindings.get(markerId) != null)
            assertEquals("a confirmação segue pendente", "PENDING", row("reply:c1").state)
            assertFalse(settings.isConfirmationWarningRecorded("reply:c1"))
            assertTrue("transação desfeita não avisa", settings.dismissedConfirmationWarnings.isEmpty())
        } finally {
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_label_block_cancel")
        }
    }
}
