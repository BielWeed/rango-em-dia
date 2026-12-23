package com.barberflow.app.messaging

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Guardas de infraestrutura do processador de mensagens que não dependem do que o robô conversa,
 * mas só provam algo com um motor de verdade por baixo: o motor da adega (Room nas duas pontas).
 *
 * Aqui moram as garantias que antes eram provadas pelo roteiro da barbearia: foto/figurinha/apagada,
 * eco do próprio robô, pausa do dono, corta-loop, foto antiga, rajadas antes do primeiro envio,
 * reenvio e fila de confirmação, e as proteções contra confirmar com notificação velha. O pacote de
 * testes anti-banimento do roteiro de pedido continua em `OrderProcessorSafetyTest` (adega).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [OperationalPendingIntentShadow::class])
class ProcessorInfraGuardsTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val clock: Long = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
    private val chat: String = "wa:" + "c".repeat(64)

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var settings: MessagingSettings
    private lateinit var fake: FakeMessagingAdapter
    private var t: Long = clock
    private var seq: Int = 0

    private fun open(): AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).build()

    private fun event(
        id: String,
        body: String = "Oi",
        own: Boolean = false,
        time: Long = t,
        mediaKind: MediaKind = MediaKind.TEXT,
    ): OperationalEvent = OperationalEvent(id, body, time, own, media = mediaKind != MediaKind.TEXT, mediaKind = mediaKind)

    private fun batch(vararg events: OperationalEvent, conversationId: String = chat): OperationalBatch =
        OperationalBatch(
            identityHash = conversationId,
            identitySource = OperationalIdentitySource.SHORTCUT,
            displayLabel = LABEL,
            events = events.toList(),
            detectedPhone = PHONE,
        )

    private fun processor(
        adapter: MessagingAdapter = fake,
        gate: suspend () -> Boolean = { true },
        useSettings: Boolean = false,
        snapshotCurrent: suspend () -> Boolean = { true },
        notificationDismissed: suspend () -> Boolean = { false },
        replyPacing: ReplyPacing = ReplyPacing.None,
        resetBackoffOnEmpty: Boolean = false,
        at: Long? = null,
        engine: InboundConversationEngine = adegaRoomEngine(),
        onDispatch: (ConversationBinding) -> Unit = {},
    ): OperationalMessageProcessor = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = gate,
        now = { at ?: t },
        onDispatch = onDispatch,
        settings = if (useSettings) settings else null,
        replyPacing = replyPacing,
        snapshotCurrent = snapshotCurrent,
        notificationDismissed = notificationDismissed,
        resetBackoffOnEmpty = resetBackoffOnEmpty,
        conversationEngine = engine,
    )

    /** Uma mensagem do cliente, 20 s depois da anterior, processada por um processador novo. */
    private suspend fun say(
        body: String,
        key: String = "s${++seq}",
        conversationId: String = chat,
        proc: OperationalMessageProcessor = processor(),
    ): SendResult? {
        t += 20_000L
        return proc.process(batch(event(key, body, time = t), conversationId = conversationId))
    }

    private suspend fun step(conversationId: String = chat): OrderStep? =
        RoomOrderSessionStore(db).load(conversationId)?.state?.step

    private suspend fun orderCount(): Int = OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).size

    private suspend fun reachReview(conversationId: String = chat) {
        for (body in ADEGA_UNTIL_REVIEW) {
            assertEquals("passo '$body'", SendResult.Sent, say(body, conversationId = conversationId))
        }
        assertEquals(OrderStep.REVIEW, step(conversationId))
        assertEquals(0, orderCount())
    }

    /**
     * Mesma esteira de produção: o envio passa pelo portão de cota (`deliverOperationalReply`) e o
     * resultado volta para as contas de falha. Usado pelos testes de limite por hora.
     */
    private suspend fun sendGated(conversationId: String, key: String, body: String): SendResult? {
        t += 20_000L
        var expected: ConversationBinding? = null
        val allowed: suspend () -> Boolean = {
            settings.operationalEnabled && !settings.paused && settings.listenerConnected
        }
        val gated = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult =
                deliverOperationalReply(
                    bindings = bindings,
                    settings = settings,
                    expected = expected,
                    conversationId = conversationId,
                    now = { t },
                    extraPermitted = { true },
                    effect = {
                        fake.sent += conversationId to body
                        SendResult.Sent
                    },
                )
        }
        val result = processor(adapter = gated, gate = allowed, useSettings = true, onDispatch = { expected = it })
            .process(batch(event(key, body, time = t), conversationId = conversationId))
        if (result != null) settings.recordOperationalResult(result)
        return result
    }

    private suspend fun reachReviewGated(conversationId: String, prefix: String) {
        ADEGA_UNTIL_REVIEW.forEachIndexed { idx, body ->
            assertEquals("passo '$body'", SendResult.Sent, sendGated(conversationId, "$prefix-$idx", body))
        }
        assertEquals(OrderStep.REVIEW, step(conversationId))
        assertEquals(0, orderCount())
    }

    private fun hasInboundEvent(eventKey: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
        ).use { cursor -> cursor.moveToFirst() }

    private suspend fun observeAndResume(conversationId: String, label: String = LABEL) {
        bindings.observe(conversationId, label, clock - 60_000L)
        assertTrue(bindings.resume(conversationId, 0))
    }

    @Before
    fun setup() = runBlocking<Unit> {
        settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        context.deleteDatabase(DB_NAME)
        db = open()
        bindings = ConversationBindings(db)
        fake = FakeMessagingAdapter()
        t = clock
        seq = 0
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedAdegaCatalog(db)
        observeAndResume(chat)
    }

    @After
    fun teardown() {
        settings.setListenerConnected(false)
        settings.clearLocalData()
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    // ---------------------------------------------------------------------------------------------
    // Notificação velha, ordem e licença: nunca confirmar o que o cliente não viu
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `stale notification snapshot records nothing so the newer batch processes both messages`() = runBlocking<Unit> {
        reachReview()
        val repliesBefore = fake.sent.size
        // Também prova que uma linha pendente não é cancelada por um retrato velho.
        db.dao().enqueue(OutboxEntity("pending-keep", chat, "aguarde", "confirm:pending-keep"))
        t += 20_000L
        val m1 = event("m1-confirm", "1", time = t)
        val m2 = event("m2-thanks", "obrigado", time = t + 500L)

        assertNull("retrato desatualizado aborta sem efeito", processor(snapshotCurrent = { false }, at = t + 500L).process(batch(m1)))
        assertFalse("m1 não pode ficar gravado após retrato velho", hasInboundEvent("m1-confirm"))
        assertEquals("PENDING", db.dao().outboxMessage("pending-keep")?.state)
        assertEquals(OrderStep.REVIEW, step())
        assertEquals(0, orderCount())
        assertEquals(repliesBefore, fake.sent.size)

        db.dao().cancelOutboxById("pending-keep")
        assertEquals(SendResult.Sent, processor(at = t + 500L).process(batch(m1, m2)))
        assertTrue(hasInboundEvent("m1-confirm"))
        assertTrue(hasInboundEvent("m2-thanks"))
        assertEquals(1, orderCount())
        assertEquals("SENT", db.dao().outboxMessage("reply:m1-confirm")?.state)
        assertTrue(fake.sent.drop(repliesBefore).first().second.contains("recebido"))
    }

    @Test
    fun `snapshot turning stale during the confirmation rolls back the order and the event`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        val confirm = event("mid-stale-confirm", "1", time = t)
        val repliesBefore = fake.sent.size

        // O retrato só "muda" depois que o pedido foi gravado dentro da transação do turno.
        assertNull(processor(snapshotCurrent = { orderCount() == 0 }).process(batch(confirm)))
        assertEquals("o pedido gravado dentro da transação volta atrás", 0, orderCount())
        assertEquals(OrderStep.REVIEW, step())
        assertNull(db.dao().outboxMessage("reply:mid-stale-confirm"))
        assertFalse(hasInboundEvent("mid-stale-confirm"))
        assertEquals(repliesBefore, fake.sent.size)

        // A mensagem não foi queimada: o mesmo evento, com retrato válido, fecha um único pedido.
        assertEquals(SendResult.Sent, processor().process(batch(confirm)))
        assertEquals(1, orderCount())
        assertEquals("SENT", db.dao().outboxMessage("reply:mid-stale-confirm")?.state)
    }

    @Test
    fun `robot disabled during the confirmation rolls back the order and the event`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        val confirm = event("mid-disabled-confirm", "1", time = t)
        val repliesBefore = fake.sent.size

        // O portão só desliga depois que o pedido foi gravado dentro da transação do turno.
        assertNull(processor(gate = { orderCount() == 0 }).process(batch(confirm)))
        assertEquals("o pedido gravado dentro da transação volta atrás", 0, orderCount())
        assertEquals(OrderStep.REVIEW, step())
        assertNull(db.dao().outboxMessage("reply:mid-disabled-confirm"))
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
        assertFalse(hasInboundEvent("mid-disabled-confirm"))
        assertEquals(repliesBefore, fake.sent.size)

        // Com o portão sempre ligado, o mesmo evento fecha exatamente um pedido.
        assertEquals(SendResult.Sent, processor().process(batch(confirm)))
        assertEquals(1, orderCount())
        assertEquals(OrderStep.COMPLETE, step())
        assertEquals("SENT", db.dao().outboxMessage("reply:mid-disabled-confirm")?.state)
        assertTrue(hasInboundEvent("mid-disabled-confirm"))
        assertEquals(repliesBefore + 1, fake.sent.size)
    }

    @Test
    fun `older batch cannot confirm after a newer event advances the watermark`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        processor(at = t + 10_000L).process(batch(event("newer-invalid", "blablabla", time = t + 5_000L)))
        processor(at = t + 10_000L).process(batch(event("delayed-confirm", "1", time = t + 1_000L)))
        assertEquals("confirmação atrasada não vira pedido", 0, orderCount())
        assertEquals(OrderStep.REVIEW, step())
    }

    @Test
    fun `unseen own event pauses the whole batch before an earlier confirmation can order`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        val repliesBefore = fake.sent.size
        db.dao().enqueue(OutboxEntity("pending", chat, "aguarde", "pending"))

        processor(at = t + 2_000L).process(
            batch(event("confirm", "1", time = t + 1_000L), event("manual", "Já respondi", own = true, time = t + 2_000L)),
        )

        assertTrue(bindings.get(chat)!!.paused)
        assertEquals(0, orderCount())
        assertEquals(repliesBefore, fake.sent.size)
        assertEquals("CANCELLED", db.dao().outboxMessage("pending")?.state)
    }

    @Test
    fun `confirmation observed while the robot is disabled never replays after enabling`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        val ignored = event("disabled-confirm", "1", time = t)
        processor(gate = { false }).process(batch(ignored))
        processor(at = t + 500L).process(batch(ignored, event("fresh", "mensagem inválida", time = t + 500L)))
        assertEquals(0, orderCount())
        assertEquals(OrderStep.REVIEW, step())
    }

    @Test
    fun `license revoked before dispatch stops an already persisted reply`() = runBlocking<Unit> {
        val gate: suspend () -> Boolean = { db.inTransaction() || db.dao().outboxMessages().isEmpty() }
        processor(gate = gate).process(batch(event("revoked", "Oi")))
        assertNotNull(step())
        assertTrue(fake.sent.isEmpty())
        assertNotEquals("SENT", db.dao().outboxMessage("reply:revoked")?.state)
    }

    // ---------------------------------------------------------------------------------------------
    // Pausa, retomada e eco do próprio robô
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `own dedupe survives reopening the database and the operator resume`() = runBlocking<Unit> {
        val own = event("own", "manual", own = true, time = clock - 1L)
        processor().process(batch(own))
        assertTrue(bindings.get(chat)!!.paused)

        db.close()
        db = open()
        bindings = ConversationBindings(db)
        assertTrue(bindings.resume(chat, 0))
        assertEquals(SendResult.Sent, processor().process(batch(own, event("new", "Oi", time = clock))))
        assertFalse(bindings.get(chat)!!.paused)
    }

    @Test
    fun `resume excludes messages at or before the activation boundary`() = runBlocking<Unit> {
        assertTrue(bindings.resume(chat, clock - 1L))
        val result = processor(at = clock).process(
            batch(
                event("before", "atendente", time = clock - 2L),
                event("boundary", "atendente", time = clock - 1L),
                event("after", "Oi", time = clock),
            ),
        )
        assertEquals(SendResult.Sent, result)
        assertEquals(1, fake.sent.size)
        assertNotEquals("pedido de atendente anterior à retomada não vale", OrderStep.HANDOFF, step())
    }

    @Test
    fun `robot echo with extra spaces and crlf is recognized`() = runBlocking<Unit> {
        assertEquals(SendResult.Sent, say("Oi", key = "m1"))
        val robotReply = fake.sent.single().second
        val echoBody = "  ${robotReply.replace("\n", "\r\n")}   \r\n"

        t += 1_000L
        val result = processor().process(
            batch(event("echo-crlf", echoBody, own = true, time = t - 500L), event("m2", "Lucas", time = t)),
        )
        assertEquals(SendResult.Sent, result)
        assertFalse(bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("echo-crlf"))
        assertEquals(2, fake.sent.size)
    }

    @Test
    fun `robot echo ignores bold markdown and the emoji presentation selector`() = runBlocking<Unit> {
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity("sent-bold", chat, "Antes de começarmos, qual é o seu *nome*?", "sent-bold", state = "SENT", attempts = 1),
            ),
        )
        assertNotEquals(
            -1L,
            db.dao().enqueue(OutboxEntity("sent-emoji", chat, "1️⃣ Pedir", "sent-emoji", state = "SENT", attempts = 1)),
        )
        t += 1_000L
        val result = processor().process(
            batch(
                event("echo-bold", "Antes de começarmos, qual é o seu nome?", own = true, time = t - 600L),
                event("echo-emoji", "1⃣ Pedir", own = true, time = t - 500L),
                event("m1", "Oi", time = t),
            ),
        )
        assertEquals(SendResult.Sent, result)
        assertFalse(bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("echo-bold"))
        assertTrue(hasInboundEvent("echo-emoji"))
        assertEquals(1, fake.sent.size)
    }

    @Test
    fun `robot echo strips format characters but keeps the zero width joiner`() = runBlocking<Unit> {
        val zwjEmoji = "👨‍🦱"
        val withoutZwj = "👨🦱"
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity(
                    "sent-format",
                    chat,
                    "  _Olá_   ~mundo~  `ok`\r\n\r\n\r\n  1️⃣\t$zwjEmoji  ",
                    "sent-format",
                    state = "SENT",
                    attempts = 1,
                ),
            ),
        )
        t += 1_000L
        val matched = processor().process(
            batch(
                event("echo-format", "Olá mundo ok\n\n1⃣ $zwjEmoji", own = true, time = t - 600L),
                event("m1", "Oi", time = t),
            ),
        )
        assertEquals(SendResult.Sent, matched)
        assertFalse(bindings.get(chat)!!.paused)
        assertEquals(1, fake.sent.size)

        // U+200D não é removido: o texto sem ele não bate como eco e pausa a conversa.
        t += 1_000L
        val mismatched = processor().process(
            batch(event("own-no-zwj", "Olá mundo ok\n\n1⃣ $withoutZwj", own = true, time = t)),
        )
        assertNull(mismatched)
        assertTrue(bindings.get(chat)!!.paused)
    }

    @Test
    fun `robot echo of an uncertain outbox row does not pause`() = runBlocking<Unit> {
        assertNotEquals(
            -1L,
            db.dao().enqueue(OutboxEntity("uncertain-1", chat, "Já estou te atendendo", "uncertain-1", state = "UNCERTAIN", attempts = 1)),
        )
        t += 1_000L
        val result = processor().process(
            batch(event("echo-uncertain", "Já estou te atendendo", own = true, time = t - 500L), event("m1", "Oi", time = t)),
        )
        assertEquals(SendResult.Sent, result)
        assertFalse(bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("echo-uncertain"))
        assertEquals(1, fake.sent.size)
    }

    @Test
    fun `cancelled or pending outbox rows are not an echo`() = runBlocking<Unit> {
        assertNotEquals(-1L, db.dao().enqueue(OutboxEntity("cancelled-1", chat, "Texto cancelado", "cancelled-1", state = "CANCELLED")))
        assertNull(
            processor(at = t + 10L).process(
                batch(event("own-cancelled", "Texto cancelado", own = true, time = t + 1L), event("after-cancelled", "Oi", time = t + 2L)),
            ),
        )
        assertTrue("linha CANCELLED não conta como eco", bindings.get(chat)!!.paused)
        assertTrue(fake.sent.isEmpty())

        assertTrue(bindings.resume(chat, 0))
        assertNotEquals(-1L, db.dao().enqueue(OutboxEntity("pending-1", chat, "Texto pendente", "pending-1", state = "PENDING")))
        assertNull(
            processor(at = t + 10L).process(
                batch(event("own-pending", "Texto pendente", own = true, time = t + 3L), event("after-pending", "Oi", time = t + 4L)),
            ),
        )
        assertTrue("linha PENDING não conta como eco", bindings.get(chat)!!.paused)
        assertEquals("CANCELLED", db.dao().outboxMessage("pending-1")?.state)
        assertTrue(fake.sent.isEmpty())
    }

    @Test
    fun `echo of a confirmation cancelled during send does not pause while owner text pauses`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        val confirm = event("confirm-cancel-in-flight", "1", time = t)
        var confirmationBody: String? = null
        var cancelledOrderId: String? = null
        val cancelDuringSend = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                confirmationBody = body
                val order = OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).single()
                cancelledOrderId = order.id
                val moved = OrderStore(db).moveStatus(
                    orderId = order.id,
                    to = OrderStatus.CANCELLED,
                    now = t + 100L,
                    cancelReason = "Cancelado durante o envio",
                )
                assertTrue(moved is StatusChangeResult.Moved)
                return SendResult.Sent
            }
        }

        assertEquals(SendResult.Sent, processor(adapter = cancelDuringSend).process(batch(confirm)))
        val sentConfirmation = requireNotNull(confirmationBody)
        val orderId = requireNotNull(cancelledOrderId)
        val cancelledOutbox = requireNotNull(db.dao().outboxMessage("reply:confirm-cancel-in-flight"))
        assertEquals("CANCELLED", cancelledOutbox.state)
        assertEquals(1, cancelledOutbox.attempts)
        assertEquals("confirm:confirm-cancel-in-flight|o:$orderId", cancelledOutbox.deduplicationKey)
        assertEquals(OrderStatus.CANCELLED, OrderStore(db).order(orderId)?.order?.status)

        // O WhatsApp ecoa a confirmação que já havia saído antes do cancelamento: não pode pausar.
        t += 1_000L
        val repliesBeforeEcho = fake.sent.size
        val echoResult = processor().process(
            batch(
                event("echo-cancelled-confirm", sentConfirmation, own = true, time = t - 500L),
                event("after-cancelled-echo", "Oi", time = t),
            ),
        )
        assertEquals(SendResult.Sent, echoResult)
        assertFalse("eco de confirmação cancelada durante o envio não pode pausar", bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("echo-cancelled-confirm"))
        assertEquals(repliesBeforeEcho + 1, fake.sent.size)

        // Controle: mensagem própria diferente (dono escrevendo) pausa a conversa.
        t += 1_000L
        val repliesBeforeOwner = fake.sent.size
        val ownerResult = processor().process(
            batch(
                event("owner-after-cancelled-echo", "Cancelei seu pedido porque acabou o estoque", own = true, time = t - 500L),
                event("client-after-owner-cancel", "Oi", time = t),
            ),
        )
        assertNull(ownerResult)
        assertTrue("mensagem própria diferente do dono precisa pausar", bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("owner-after-cancelled-echo"))
        assertEquals(repliesBeforeOwner, fake.sent.size)

        // Controle: linha CANCELLED com attempts > 0 mas sem prefixo confirm: não conta como eco.
        t += 1_000L
        assertTrue(bindings.resume(chat, t))
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity(
                    id = "cancelled-non-confirm-attempt",
                    conversationId = chat,
                    body = "Resposta comum cancelada",
                    deduplicationKey = "reply:cancelled-non-confirm-attempt",
                    state = "CANCELLED",
                    attempts = 1,
                ),
            ),
        )
        t += 1_000L
        val nonConfirmResult = processor().process(
            batch(
                event("own-cancelled-non-confirm", "Resposta comum cancelada", own = true, time = t - 500L),
                event("after-non-confirm", "Oi", time = t),
            ),
        )
        assertNull(nonConfirmResult)
        assertTrue("linha CANCELLED sem prefixo confirm: não conta como eco", bindings.get(chat)!!.paused)
        assertEquals(repliesBeforeOwner, fake.sent.size)
    }

    @Test
    fun `deleted inbound events are ignored while own media still pauses`() = runBlocking<Unit> {
        assertEquals(SendResult.Sent, say("Oi", key = "ask-hi"))
        assertEquals(OrderStep.ASK_NAME, step())
        val repliesAfterAsk = fake.sent.size
        val clientId = requireNotNull(bindings.get(chat)?.clientId)

        t += 1_000L
        assertNull(processor().process(batch(event("del-1", "🚫 Mensagem apagada", time = t, mediaKind = MediaKind.DELETED))))
        t += 1_000L
        assertNull(processor().process(batch(event("del-2", "Esta mensagem foi apagada", time = t, mediaKind = MediaKind.DELETED))))
        assertTrue(hasInboundEvent("del-1"))
        assertTrue(hasInboundEvent("del-2"))
        assertEquals(repliesAfterAsk, fake.sent.size)
        assertFalse("mensagens apagadas não pausam a conversa", bindings.get(chat)!!.paused)
        assertEquals(0, bindings.get(chat)!!.invalidStreak)
        assertEquals(OrderStep.ASK_NAME, step())
        assertFalse("mensagem apagada não vira nome", db.dao().client(clientId)!!.nameConfirmed)

        // Texto normal depois continua funcionando.
        assertEquals(SendResult.Sent, say("Lucas", key = "ask-name"))
        assertEquals("Lucas", db.dao().client(clientId)!!.name)
        assertTrue(db.dao().client(clientId)!!.nameConfirmed)

        // Mídia do próprio dono (own = true) continua pausando a conversa.
        t += 1_000L
        assertNull(processor().process(batch(event("own-photo", "📷 Foto", own = true, time = t, mediaKind = MediaKind.IMAGE))))
        assertTrue("mídia enviada pelo dono pausa a conversa", bindings.get(chat)!!.paused)
    }

    @Test
    fun `engine that does not handle a media kind gets it ignored in silence`() = runBlocking<Unit> {
        val photo = event("loc", "📍 Localização", mediaKind = MediaKind.LOCATION)
        assertNull(processor(engine = UnrecognizingEngine(handles = { false })).process(batch(photo)))
        assertTrue(hasInboundEvent("loc"))
        assertTrue(fake.sent.isEmpty())
        assertFalse(bindings.get(chat)!!.paused)
        assertEquals(0, bindings.get(chat)!!.invalidStreak)
    }
    @Test
    fun `new conversation gets a provisional client with a name capped at forty characters`() = runBlocking<Unit> {
        val newChat = "wa:" + "e".repeat(64)
        val longLabel = "Contato Muito Longo Que Passa Facilmente De Quarenta Caracteres"
        t += 1_000L
        val result = processor().process(
            OperationalBatch(newChat, OperationalIdentitySource.SHORTCUT, longLabel, listOf(event("m1", "Oi", time = t))),
        )
        assertEquals(SendResult.Sent, result)
        val binding = requireNotNull(bindings.get(newChat))
        assertFalse(binding.paused)
        assertFalse(binding.blocked)
        val provisional = requireNotNull(db.dao().client(requireNotNull(binding.clientId)))
        assertEquals("whatsapp", provisional.source)
        assertFalse(provisional.nameConfirmed)
        assertEquals("", provisional.phone)
        assertEquals(40, provisional.name.length)
        assertEquals(OrderStep.ASK_NAME, step(newChat))
    }

    @Test
    fun `human handoff within a batch stays committed despite later inbound messages`() = runBlocking<Unit> {
        assertEquals(SendResult.Sent, say("Oi"))
        assertEquals(SendResult.Sent, say("Lucas"))
        t += 20_000L
        val repliesBefore = fake.sent.size
        processor(at = t + 500L).process(
            batch(event("human", "loja", time = t), event("later-menu", "Oi", time = t + 500L)),
        )
        assertEquals(OrderStep.HANDOFF, step())
        assertTrue(hasInboundEvent("later-menu"))
        assertNull("a mensagem seguinte do lote não gera resposta", db.dao().outboxMessage("reply:later-menu"))
        assertEquals(repliesBefore + 1, fake.sent.size)
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
    }

    @Test
    fun `edited message at the same timestamp never confirms the order`() = runBlocking<Unit> {
        // Sobe até o resumo; a última resposta do cliente ("100", troco) fica no instante editTs.
        ADEGA_UNTIL_REVIEW.dropLast(1).forEach { assertEquals(SendResult.Sent, say(it)) }
        t += 20_000L
        val editTs = t
        assertEquals(SendResult.Sent, processor().process(batch(event("edit-orig", ADEGA_UNTIL_REVIEW.last(), time = editTs))))
        assertEquals(OrderStep.REVIEW, step())
        assertEquals(editTs, bindings.get(chat)!!.lastProcessedAt)
        val repliesBeforeEdit = fake.sent.size

        // Edição no mesmo segundo: outra chave de evento com o mesmo instante. Não vale como confirmação.
        assertNull(processor().process(batch(event("edit-replaced", "1", time = editTs))))
        assertEquals("mensagem editada no mesmo segundo não fecha pedido", 0, orderCount())
        assertEquals(OrderStep.REVIEW, step())
        assertEquals(repliesBeforeEdit, fake.sent.size)
        assertTrue("a mensagem ignorada fica registrada como vista", hasInboundEvent("edit-replaced"))
    }

    // ---------------------------------------------------------------------------------------------
    // Corta-loop
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `three invalid names hand the conversation to the owner with a farewell and then silence`() = runBlocking<Unit> {
        assertEquals(SendResult.Sent, say("Oi", key = "ctrl-ask"))
        assertEquals("SENT", db.dao().outboxMessage("reply:ctrl-ask")?.state)
        assertEquals(OrderStep.ASK_NAME, step())

        assertEquals(SendResult.Sent, say("12345", key = "inv-1"))
        assertEquals(1, bindings.get(chat)!!.invalidStreak)
        assertEquals(SendResult.Sent, say("???", key = "inv-2"))
        assertEquals(2, bindings.get(chat)!!.invalidStreak)
        assertFalse(bindings.get(chat)!!.paused)

        // A terceira entrega a despedida (o motor da adega encerra o loop) e depois só silêncio.
        assertEquals(SendResult.Sent, say("99999", key = "inv-3"))
        assertEquals(OrderStep.HANDOFF, step())
        assertEquals("SENT", db.dao().outboxMessage("reply:inv-3")?.state)
        val sentAfterFarewell = fake.sent.size
        assertNull(say("menu", key = "after-farewell"))
        assertEquals(sentAfterFarewell, fake.sent.size)
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
    }

    @Test
    fun `three stickers move conversation to needs-you and resume clears attention so next oi gets menu`() = runBlocking<Unit> {
        val stickerChat = "wa:" + "9".repeat(64)
        val registeredAt = clock - 86_400_000L
        db.dao().saveClient(
            ClientEntity(
                id = "c-sticker",
                name = "Lucas",
                phone = "",
                source = "whatsapp",
                nameConfirmed = true,
                age18ConfirmedAt = registeredAt,
                lgpdNoticeShownAt = registeredAt,
                createdAt = registeredAt,
            ),
        )
        bindings.observe(stickerChat, "Lucas", clock - 60_000L)
        assertTrue(bindings.link(stickerChat, "c-sticker"))
        assertTrue(bindings.resume(stickerChat, 0))

        for (idx in 1..3) {
            t += 1_000L
            val result = processor().process(
                batch(event("stk-handoff-$idx", "💟 Figurinha", time = t, mediaKind = MediaKind.STICKER), conversationId = stickerChat),
            )
            assertEquals("figurinha $idx deve enviar resposta (inclusive a despedida na 3ª)", SendResult.Sent, result)
        }
        assertEquals("SENT", db.dao().outboxMessage("reply:stk-handoff-3")?.state)
        assertEquals(OrderStep.HANDOFF, step(stickerChat))

        val bindingAfterHandoff = requireNotNull(bindings.get(stickerChat))
        val sessionAfterHandoff = requireNotNull(db.dao().conversation(stickerChat))
        assertEquals("HANDOFF", sessionAfterHandoff.step)
        assertFalse(bindingAfterHandoff.paused)
        assertEquals("LOOP", bindingAfterHandoff.attentionReason)
        assertNotNull(bindingAfterHandoff.attentionAt)
        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(bindingAfterHandoff, sessionAfterHandoff, now = t))
        assertEquals(
            ConversationStatusCounts(needsYou = 1, blocked = 0),
            conversationStatusCounts(listOf(bindingAfterHandoff), listOf(sessionAfterHandoff), now = t),
        )
        assertEquals(
            0 to 1,
            conversationAttention(listOf(bindingAfterHandoff), listOf(sessionAfterHandoff), now = t),
        )

        // Devolver ao robô limpa attentionReason/attentionAt e a sessão HANDOFF.
        t += 1_000L
        assertTrue(bindings.resume(stickerChat, t))
        val resumed = requireNotNull(bindings.get(stickerChat))
        assertFalse(resumed.paused)
        assertNull(resumed.attentionReason)
        assertNull(resumed.attentionAt)
        assertNull(db.dao().conversation(stickerChat))
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(resumed, null))

        // O próximo "Oi" recebe novamente o menu da adega.
        t += 1_000L
        assertEquals(
            SendResult.Sent,
            processor().process(batch(event("stk-after-resume", "Oi", time = t), conversationId = stickerChat)),
        )
        assertTrue(fake.sent.last().second.contains("Fazer pedido"))
        assertEquals(OrderStep.MAIN_MENU, step(stickerChat))
    }

    @Test
    fun `a valid name after two invalid ones resets the streak and the conversation goes on`() = runBlocking<Unit> {
        assertEquals(SendResult.Sent, say("Oi"))
        assertEquals(SendResult.Sent, say("12345"))
        assertEquals(SendResult.Sent, say("???"))
        assertEquals(2, bindings.get(chat)!!.invalidStreak)
        assertEquals(SendResult.Sent, say("Lucas"))
        assertEquals(0, bindings.get(chat)!!.invalidStreak)
        assertFalse(bindings.get(chat)!!.paused)
        assertNotEquals(OrderStep.HANDOFF, step())
    }

    @Test
    fun `processor loop breaker pauses after three unrecognized replies and a recognized one resets the streak`() = runBlocking<Unit> {
        val engine = UnrecognizingEngine()
        assertEquals(SendResult.Sent, say("oi", proc = processor(engine = engine)))
        assertEquals(SendResult.Sent, say("inv 1", proc = processor(engine = engine)))
        assertEquals(1, bindings.get(chat)!!.invalidStreak)
        assertEquals(SendResult.Sent, say("inv 2", proc = processor(engine = engine)))
        assertEquals(2, bindings.get(chat)!!.invalidStreak)
        assertFalse(bindings.get(chat)!!.paused)

        assertEquals(SendResult.Sent, say("ok", proc = processor(engine = engine)))
        assertEquals(0, bindings.get(chat)!!.invalidStreak)

        assertEquals(SendResult.Sent, say("loop 1", proc = processor(engine = engine)))
        assertEquals(SendResult.Sent, say("loop 2", proc = processor(engine = engine)))
        val repliesBeforeThird = fake.sent.size
        assertNull(say("loop 3", proc = processor(engine = engine)))
        assertEquals(OperationalMessageProcessor.LOOP_BREAKER_LIMIT, bindings.get(chat)!!.invalidStreak)
        assertTrue(bindings.get(chat)!!.paused)
        assertEquals(repliesBeforeThird, fake.sent.size)
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())

        assertNull(say("menu", proc = processor(engine = engine)))
        assertEquals(repliesBeforeThird, fake.sent.size)
    }

    @Test
    fun `loop breaker and duplicate client binding record why the robot paused`() = runBlocking<Unit> {
        val engine = UnrecognizingEngine()
        fun proc() = processor(engine = engine, useSettings = true)
        assertEquals(SendResult.Sent, say("oi", proc = proc()))
        assertEquals(SendResult.Sent, say("inv 1", proc = proc()))
        assertEquals(SendResult.Sent, say("inv 2", proc = proc()))
        assertNull(say("inv 3", proc = proc()))
        assertTrue(bindings.get(chat)!!.paused)
        assertEquals(
            "O cliente mandou mensagens que o robô não entendeu; a conversa precisa de você ($LABEL)",
            settings.lastDiagnostic,
        )

        fake.sent.clear()
        val dupA = "wa:" + "3".repeat(64)
        val dupB = "wa:" + "4".repeat(64)
        db.dao().saveClient(ClientEntity("dup-client", "Marcos", ""))
        db.dao().saveMessagingBinding(MessagingBindingEntity(dupA, "Marcos 1", "dup-client", paused = false, lastSeenAt = t - 10))
        db.dao().saveMessagingBinding(MessagingBindingEntity(dupB, "Marcos 2", "dup-client", paused = false, lastSeenAt = t - 10))
        assertNotEquals(-1L, db.dao().enqueue(OutboxEntity("dup-pending-a", dupA, "Aguarde A", "dup-pending-a")))
        assertNotEquals(-1L, db.dao().enqueue(OutboxEntity("dup-pending-b", dupB, "Aguarde B", "dup-pending-b")))

        t += 1_000L
        assertNull(
            proc().process(
                OperationalBatch(dupA, OperationalIdentitySource.SHORTCUT, "Marcos 1", listOf(event("dup-msg", "Oi"))),
            ),
        )
        assertTrue(bindings.get(dupA)!!.paused)
        assertEquals("CANCELLED", db.dao().outboxMessage("dup-pending-a")?.state)
        assertTrue(db.dao().pendingOutboxForConversation(dupA).isEmpty())
        assertTrue(hasInboundEvent("dup-msg"))
        assertTrue(fake.sent.isEmpty())
        assertEquals(
            "Cliente ligado a mais de uma conversa; o robô pausou por segurança (Marcos 1)",
            settings.lastDiagnostic,
        )

        // A segunda conversa ligada ao mesmo cliente também pausa, cancela sua fila pendente e consome o evento sem enviar.
        t += 1_000L
        assertNull(
            proc().process(
                OperationalBatch(dupB, OperationalIdentitySource.SHORTCUT, "Marcos 2", listOf(event("dup-msg-b", "Oi"))),
            ),
        )
        assertTrue(bindings.get(dupB)!!.paused)
        assertEquals("CANCELLED", db.dao().outboxMessage("dup-pending-b")?.state)
        assertTrue(db.dao().pendingOutboxForConversation(dupB).isEmpty())
        assertTrue(hasInboundEvent("dup-msg-b"))
        assertTrue(fake.sent.isEmpty())
        assertEquals(
            "Cliente ligado a mais de uma conversa; o robô pausou por segurança (Marcos 2)",
            settings.lastDiagnostic,
        )
    }

    @Test
    fun `three thanks after the order is confirmed do not trigger the loop breaker`() = runBlocking<Unit> {
        reachReview()
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(OrderStep.COMPLETE, step())
        assertEquals(1, orderCount())

        for (thanks in listOf("Obrigado", "Valeu", "👍")) {
            say(thanks)
            val binding = requireNotNull(bindings.get(chat))
            assertFalse("agradecimento '$thanks' não pode pausar a conversa", binding.paused)
        }
        assertEquals("agradecer não cria outro pedido", 1, orderCount())
    }

    // ---------------------------------------------------------------------------------------------
    // Rajadas antes do primeiro envio (a espera de cadência deixa chegar mais balões)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `burst before the first reply keeps one pending prompt then sends it once and accepts the real name`() = runBlocking<Unit> {
        var snapshotValid = true
        fun deferDuringPacing() = processor(
            replyPacing = ReplyPacing { snapshotValid = false },
            snapshotCurrent = { snapshotValid },
        )
        val e1 = event("burst-name-1", "Oi", time = t)
        snapshotValid = true
        assertNull(deferDuringPacing().process(batch(e1)))
        assertTrue(fake.sent.isEmpty())
        assertEquals(listOf("reply:burst-name-1"), db.dao().pendingOutboxForConversation(chat).map { it.id })

        t += 500L
        val e2 = event("burst-name-2", "Corte e barba", time = t)
        snapshotValid = true
        assertNull(deferDuringPacing().process(batch(e1, e2)))
        assertTrue("nada foi enviado ainda", fake.sent.isEmpty())
        val binding = requireNotNull(bindings.get(chat))
        assertFalse(binding.paused)
        assertEquals(0, binding.invalidStreak)
        val clientId = requireNotNull(binding.clientId)
        assertFalse("nome não é confirmado antes do envio da pergunta", db.dao().client(clientId)!!.nameConfirmed)
        assertEquals(OrderStep.ASK_NAME, step())
        val pending = db.dao().pendingOutboxForConversation(chat)
        assertEquals(1, pending.size)
        assertEquals("reply:burst-name-1", pending.single().id)
        assertEquals(1, db.dao().outboxForConversation(chat, 10).size)
        assertTrue(hasInboundEvent("burst-name-2"))

        assertEquals(SendResult.Sent, processor().process(batch(e1, e2)))
        assertEquals(1, fake.sent.size)
        assertEquals("SENT", db.dao().outboxMessage("reply:burst-name-1")?.state)
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())

        t += 2_000L
        val e3 = event("burst-name-3", "Gabriel", time = t)
        assertEquals(SendResult.Sent, processor().process(batch(e1, e2, e3)))
        val confirmed = requireNotNull(db.dao().client(clientId))
        assertTrue(confirmed.nameConfirmed)
        assertEquals("Gabriel", confirmed.name)
    }

    @Test
    fun `real name after the name question was sent is kept while an invalid name reply is still queued`() = runBlocking<Unit> {
        var snapshotValid = true
        fun deferDuringPacing() = processor(
            replyPacing = ReplyPacing { snapshotValid = false },
            snapshotCurrent = { snapshotValid },
        )
        val e1 = event("seen-name-1", "Oi", time = t)
        assertEquals(SendResult.Sent, processor().process(batch(e1)))
        assertEquals("SENT", db.dao().outboxMessage("reply:seen-name-1")?.state)

        t += 2_000L
        val e2 = event("seen-name-2", "12345", time = t)
        snapshotValid = true
        assertNull(deferDuringPacing().process(batch(e1, e2)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:seen-name-2")?.state)

        t += 500L
        val e3 = event("seen-name-3", "Gabriel", time = t)
        assertEquals(SendResult.Sent, processor().process(batch(e1, e2, e3)))
        val clientId = requireNotNull(bindings.get(chat)?.clientId)
        val client = requireNotNull(db.dao().client(clientId))
        assertTrue(client.nameConfirmed)
        assertEquals("Gabriel", client.name)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:seen-name-2")?.state)
    }

    @Test
    fun `five short balloons before the first send keep the conversation active with one pending prompt`() = runBlocking<Unit> {
        var snapshotValid = true
        fun deferDuringPacing() = processor(
            replyPacing = ReplyPacing { snapshotValid = false },
            snapshotCurrent = { snapshotValid },
        )
        val accumulated = mutableListOf<OperationalEvent>()
        listOf("oi", "tudo bem?", "queria pedir", "cerveja", "agora").forEachIndexed { idx, body ->
            t += 200L
            accumulated += event("short-$idx", body, time = t)
            snapshotValid = true
            assertNull(deferDuringPacing().process(batch(*accumulated.toTypedArray())))
        }
        assertTrue(fake.sent.isEmpty())
        val binding = requireNotNull(bindings.get(chat))
        assertFalse("rajada antes do primeiro envio não pausa a conversa", binding.paused)
        assertEquals(0, binding.invalidStreak)
        assertEquals(OrderStep.ASK_NAME, step())
        assertFalse(db.dao().client(requireNotNull(binding.clientId))!!.nameConfirmed)
        val pending = db.dao().pendingOutboxForConversation(chat)
        assertEquals(1, pending.size)
        assertEquals("reply:short-0", pending.single().id)
        assertEquals(1, db.dao().outboxForConversation(chat, 10).size)
    }

    // ---------------------------------------------------------------------------------------------
    // Confirmação do pedido: reenvio, notificação que muda no meio, falha terminal, aviso ao dono
    // ---------------------------------------------------------------------------------------------

    private val unavailable = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String) = SendResult.Unavailable("Notificação indisponível")
    }

    // Falha estrutural (conta para a pausa por falhas). "Notificação indisponível" é disputa normal e não conta (V1).
    private val structurallyUnavailable = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String) =
            SendResult.Unavailable("Sem ação de resposta compatível")
    }

    @Test
    fun `notification update without new text during backoff resets the confirmation backoff and sends`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        val confirm = event("e1-confirm", "1", time = t)
        assertTrue(processor(adapter = unavailable).process(batch(confirm)) is SendResult.Unavailable)
        val afterFirst = requireNotNull(db.dao().outboxMessage("reply:e1-confirm"))
        assertEquals("PENDING", afterFirst.state)
        assertEquals(1, afterFirst.attempts)
        assertEquals(t + 1_000L, afterFirst.nextAttemptAt)
        assertEquals("o pedido já existe mesmo com o envio pendente", 1, orderCount())

        // Balão novo (mensagem apagada, sem texto elegível) durante o backoff zera a espera e envia a confirmação.
        val repliesBefore = fake.sent.size
        val media = event("e1-deleted", "🚫 Mensagem apagada", time = t + 200L, mediaKind = MediaKind.DELETED)
        assertEquals(SendResult.Sent, processor(at = t + 200L).process(batch(confirm, media)))
        assertEquals("SENT", db.dao().outboxMessage("reply:e1-confirm")?.state)
        assertEquals(repliesBefore + 1, fake.sent.size)
        assertTrue(fake.sent.last().second.contains("recebido"))
        assertEquals(1, orderCount())
    }

    @Test
    fun `notification reposted without new events resets the confirmation backoff when asked to`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        val confirm = event("e1-confirm-2", "1", time = t)
        assertTrue(processor(adapter = unavailable).process(batch(confirm)) is SendResult.Unavailable)
        assertEquals(t + 1_000L, db.dao().outboxMessage("reply:e1-confirm-2")?.nextAttemptAt)

        val repliesBefore = fake.sent.size
        assertEquals(
            SendResult.Sent,
            processor(at = t + 200L, resetBackoffOnEmpty = true).process(batch(confirm)),
        )
        assertEquals("SENT", db.dao().outboxMessage("reply:e1-confirm-2")?.state)
        assertEquals(repliesBefore + 1, fake.sent.size)
        assertEquals(1, orderCount())
    }

    @Test
    fun `snapshot change between claim and send unclaims the confirmation so the next batch sends it`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        val repliesBefore = fake.sent.size
        val confirm = event("e3-confirm", "1", time = t)

        val racing = processor(snapshotCurrent = { db.dao().outboxMessage("reply:e3-confirm")?.state != "UNCERTAIN" })
        assertNull(racing.process(batch(confirm)))
        assertEquals(repliesBefore, fake.sent.size)
        val unclaimed = requireNotNull(db.dao().outboxMessage("reply:e3-confirm"))
        assertEquals("PENDING", unclaimed.state)
        assertEquals(0, unclaimed.attempts)

        val thanks = event("e3-thanks", "obrigado", time = t + 500L)
        assertEquals(SendResult.Sent, processor(at = t + 500L).process(batch(confirm, thanks)))
        assertEquals("SENT", db.dao().outboxMessage("reply:e3-confirm")?.state)
        assertTrue(fake.sent.drop(repliesBefore).first().second.contains("recebido"))
        assertEquals("o reenvio não duplica o pedido", 1, orderCount())
    }

    @Test
    fun `terminal confirmation failure cancels the trailing batch reply records the failure and schedules no retry`() = runBlocking<Unit> {
        val prefs = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
        reachReview()
        t += 20_000L
        val t1 = t
        val t2 = t + 500L
        val combined = batch(event("e4-confirm", "1", time = t1), event("e4-extra", "1", time = t2))
        fun procAt(at: Long) = processor(adapter = structurallyUnavailable, useSettings = true, at = at)

        val r1 = procAt(t2).process(combined)
        assertTrue(r1 is SendResult.Unavailable)
        assertEquals("PENDING", db.dao().outboxMessage("reply:e4-confirm")?.state)
        assertEquals(1, db.dao().outboxMessage("reply:e4-confirm")?.attempts)
        val retry1 = finalizeOperationalAttempt(
            result = r1,
            work = QueuedOperationalWork(combined, "key-e4", attempt = 0),
            settings = settings,
            canRetry = { true },
            findPendingRetryAt = { findOperationalPendingRetryAt(db, combined) },
        )
        assertEquals(RetryDirective(t2 + 1_000L), retry1)
        assertEquals(0, prefs.getInt("op_failures", 0))

        val r2 = procAt(t2 + 1_000L).process(combined)
        assertTrue(r2 is SendResult.Unavailable)
        assertEquals(2, db.dao().outboxMessage("reply:e4-confirm")?.attempts)
        val retry2 = finalizeOperationalAttempt(
            result = r2,
            work = QueuedOperationalWork(combined, "key-e4", attempt = 1),
            settings = settings,
            canRetry = { true },
            findPendingRetryAt = { findOperationalPendingRetryAt(db, combined) },
        )
        assertEquals(RetryDirective(t2 + 6_000L), retry2)
        assertEquals(0, prefs.getInt("op_failures", 0))

        // Terceira falha da confirmação: terminal. Cancela o que sobrou, registra a falha e não agenda retry.
        val r3 = procAt(t2 + 6_000L).process(combined)
        assertTrue(r3 is SendResult.Unavailable)
        assertEquals("FAILED", db.dao().outboxMessage("reply:e4-confirm")?.state)
        assertNull(findOperationalPendingRetryAt(db, combined))
        val retry3 = finalizeOperationalAttempt(
            result = r3,
            work = QueuedOperationalWork(combined, "key-e4", attempt = 0),
            settings = settings,
            canRetry = { true },
            findPendingRetryAt = { findOperationalPendingRetryAt(db, combined) },
        )
        assertNull(retry3)
        assertEquals(1, prefs.getInt("op_failures", 0))
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
        assertEquals("o pedido gravado continua um só", 1, orderCount())

        val repliesBefore = fake.sent.size
        assertNull(processor(useSettings = true, at = t2 + 7_000L).process(combined))
        assertEquals(repliesBefore, fake.sent.size)
    }

    @Test
    fun `dismissed notification during pacing after the order records a warning while a new balloon does not`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        var snapshotValid = true
        var dismissed = false
        val repliesBefore = fake.sent.size
        val dismissedProc = processor(
            useSettings = true,
            replyPacing = ReplyPacing {
                snapshotValid = false
                dismissed = true
            },
            snapshotCurrent = { snapshotValid },
            notificationDismissed = { dismissed },
        )
        assertNull(dismissedProc.process(batch(event("e2-confirm", "1", time = t))))
        assertEquals(1, orderCount())
        assertEquals(repliesBefore, fake.sent.size)
        val warning = settings.dismissedConfirmationWarnings.single()
        assertEquals(warning.message, settings.lastDiagnostic)
        assertTrue("o aviso nomeia o cliente salvo", warning.message.contains("Lucas"))
    }

    @Test
    fun `balloon that changes the notification during pacing leaves the confirmation pending without a warning`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        settings.diagnostic("Nenhum evento")
        var snapshotValid = true
        val proc = processor(
            useSettings = true,
            replyPacing = ReplyPacing { snapshotValid = false },
            snapshotCurrent = { snapshotValid },
            notificationDismissed = { false },
        )
        assertNull(proc.process(batch(event("e2-confirm-b", "1", time = t))))
        assertEquals("PENDING", db.dao().outboxMessage("reply:e2-confirm-b")?.state)
        assertEquals("Nenhum evento", settings.lastDiagnostic)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test
    fun `failure pause diagnostic survives a later paused message and the dismissed warning survives another client sent`() = runBlocking<Unit> {
        // Parte 1: três falhas pausam, e a próxima mensagem com o robô pausado não apaga a causa.
        repeat(3) { settings.recordOperationalResult(SendResult.Failed("erro-$it")) }
        assertTrue(settings.paused)
        assertEquals(MessagingSettings.FAILURE_PAUSE_DIAGNOSTIC, settings.lastDiagnostic)
        val pausedProc = processor(gate = { !settings.paused }, useSettings = true)
        assertNull(pausedProc.process(batch(event("n2a-while-paused", "Oi", time = t))))
        assertEquals(MessagingSettings.FAILURE_PAUSE_DIAGNOSTIC, settings.lastDiagnostic)
        settings.paused = false
        settings.diagnostic("Robô retomado.")

        // Parte 2: o aviso de pedido gravado e não enviado sobrevive ao próximo envio de outro cliente.
        reachReview()
        t += 20_000L
        var snapshotValid = true
        var dismissed = false
        val dismissedProc = processor(
            useSettings = true,
            replyPacing = ReplyPacing {
                snapshotValid = false
                dismissed = true
            },
            snapshotCurrent = { snapshotValid },
            notificationDismissed = { dismissed },
        )
        assertNull(dismissedProc.process(batch(event("n2b-confirm", "1", time = t))))
        val warning = settings.dismissedConfirmationWarnings.single()

        val otherChat = "wa:" + "d".repeat(64)
        observeAndResume(otherChat, "Outro")
        t += 1_000L
        val otherResult = processor(useSettings = true).process(
            OperationalBatch(otherChat, OperationalIdentitySource.SHORTCUT, "Outro", listOf(event("n2b-other-hi", "Oi", time = t))),
        )
        assertEquals(SendResult.Sent, otherResult)
        settings.recordOperationalResult(requireNotNull(otherResult))

        assertEquals("Resposta encaminhada à ação Android; entrega não confirmada.", settings.lastDiagnostic)
        assertEquals(listOf(warning), settings.dismissedConfirmationWarnings)
        assertEquals(1, settings.clearDismissedConfirmationWarnings())
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test
    fun `outbox insertion failure rolls back the order the session and the inbound dedupe`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        val confirm = event("confirm-event", "1", time = t)
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_reply BEFORE INSERT ON outbox BEGIN SELECT RAISE(ABORT, 'test rollback'); END",
        )
        // Seja qual for o destino da exceção (propagar ou virar silêncio), nada pode ficar pela metade.
        runCatching { processor().process(batch(confirm)) }
        assertEquals("o pedido volta atrás junto com a caixa de saída", 0, orderCount())
        assertEquals(OrderStep.REVIEW, step())
        assertFalse("o evento não pode ficar queimado", hasInboundEvent("confirm-event"))
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_reply")

        assertEquals(SendResult.Sent, processor().process(batch(confirm)))
        assertEquals(1, orderCount())
        assertEquals(OrderStep.COMPLETE, step())
    }

    @Test
    fun `operator resume cancels the pending outbox and preserves the non pending delivery evidence`() = runBlocking<Unit> {
        for (state in listOf("PENDING", "UNCERTAIN", "SENT", "FAILED")) {
            db.dao().enqueue(OutboxEntity(state, chat, "Olá", state, state))
        }
        assertTrue(bindings.resume(chat, clock))
        assertEquals("CANCELLED", db.dao().outboxMessage("PENDING")!!.state)
        for (state in listOf("UNCERTAIN", "SENT", "FAILED")) {
            assertEquals(state, db.dao().outboxMessage(state)!!.state)
        }
    }

    @Test
    fun `cancelling an order cancels its pending and uncertain confirmations so dispatch never sends them`() = runBlocking<Unit> {
        val otherChat = "wa:" + "f".repeat(64)
        observeAndResume(otherChat, "Outro Cliente")
        reachReview(chat)
        reachReview(otherChat)

        // Parte 1: confirmação PENDING (envio anterior indisponível) cancelada pelo dono nunca sai no despacho seguinte.
        t += 20_000L
        val repliesBeforePending = fake.sent.size
        val confirmPending = event("cancel-pending-confirm", "1", time = t)
        assertTrue(processor(adapter = unavailable).process(batch(confirmPending)) is SendResult.Unavailable)
        val pendingOrder = OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).single { it.conversationId == chat }
        val pendingRow = requireNotNull(db.dao().outboxMessage("reply:cancel-pending-confirm"))
        assertEquals("PENDING", pendingRow.state)
        assertEquals("confirm:cancel-pending-confirm|o:${pendingOrder.id}", pendingRow.deduplicationKey)
        assertEquals(repliesBeforePending, fake.sent.size)

        assertTrue(
            OrderStore(db).moveStatus(
                orderId = pendingOrder.id,
                to = OrderStatus.CANCELLED,
                now = t + 500L,
                cancelReason = "Falta de estoque",
            ) is StatusChangeResult.Moved,
        )
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:cancel-pending-confirm")?.state)
        assertTrue(db.dao().pendingConfirmations(chat).isEmpty())

        assertNull(processor(at = t + 1_000L, resetBackoffOnEmpty = true).process(batch(confirmPending)))
        assertEquals(repliesBeforePending, fake.sent.size)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:cancel-pending-confirm")?.state)

        // Parte 2: confirmação UNCERTAIN (já reivindicada antes de adapter.send) cancelada pelo dono também não sai.
        t += 20_000L
        val repliesBeforeUncertain = fake.sent.size
        val confirmUncertain = event("cancel-uncertain-confirm", "1", time = t)
        var cancelledWhileUncertain = false
        val cancelWhenUncertain = processor(
            snapshotCurrent = {
                val row = db.dao().outboxMessage("reply:cancel-uncertain-confirm")
                if (!cancelledWhileUncertain && row?.state == "UNCERTAIN") {
                    cancelledWhileUncertain = true
                    val uncertainOrder = OrderStore(db).ordersBetween(0L, Long.MAX_VALUE)
                        .single { it.conversationId == otherChat }
                    assertTrue(
                        OrderStore(db).moveStatus(
                            orderId = uncertainOrder.id,
                            to = OrderStatus.CANCELLED,
                            now = t + 100L,
                            cancelReason = "Cancelado antes do envio",
                        ) is StatusChangeResult.Moved,
                    )
                }
                true
            },
        )

        assertNull(cancelWhenUncertain.process(batch(confirmUncertain, conversationId = otherChat)))
        assertTrue("o cancelamento precisava acontecer com a linha em UNCERTAIN", cancelledWhileUncertain)
        val uncertainOrder = OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).single { it.conversationId == otherChat }
        assertEquals(OrderStatus.CANCELLED, uncertainOrder.status)
        val uncertainRow = requireNotNull(db.dao().outboxMessage("reply:cancel-uncertain-confirm"))
        assertEquals("CANCELLED", uncertainRow.state)
        assertEquals(1, uncertainRow.attempts)
        assertEquals("confirm:cancel-uncertain-confirm|o:${uncertainOrder.id}", uncertainRow.deduplicationKey)
        assertEquals(repliesBeforeUncertain, fake.sent.size)

        assertNull(
            processor(at = t + 1_000L, resetBackoffOnEmpty = true)
                .process(batch(confirmUncertain, conversationId = otherChat)),
        )
        assertEquals(repliesBeforeUncertain, fake.sent.size)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:cancel-uncertain-confirm")?.state)
    }

    // ---------------------------------------------------------------------------------------------
    // Cota por hora: bater no limite na hora de confirmar nunca fecha pedido em silêncio
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `global hourly cap reached before the confirmation never creates an order silently`() = runBlocking<Unit> {
        reachReviewGated(chat, "g")
        val fillerRemaining = MessagingSettings.MAX_HOURLY_REPLIES - ADEGA_UNTIL_REVIEW.size
        repeat(fillerRemaining) { idx ->
            val fillerChat = "wa:" + (0x100 + idx / 10).toString(16).padStart(64, '0')
            assertTrue("claim de enchimento $idx", settings.claimOperationalReply(fillerChat, t + idx))
        }
        assertFalse("ainda não pausou antes da 301ª tentativa", settings.paused)

        val blocked = sendGated(chat, "global-confirm", "1")
        assertNull("a 301ª resposta é recusada antes de o motor gravar", blocked)
        assertTrue(settings.paused)
        assertEquals(MessagingSettings.HOURLY_LIMIT_DIAGNOSTIC, settings.lastDiagnostic)
        assertEquals("nenhum pedido pode nascer em silêncio", 0, orderCount())
        assertEquals(OrderStep.REVIEW, step())
        assertNull(db.dao().outboxMessage("reply:global-confirm"))
    }

    @Test
    fun `conversation hourly cap reached before the confirmation never creates an order silently`() = runBlocking<Unit> {
        reachReviewGated(chat, "c")
        val generation = requireNotNull(bindings.get(chat)).automationSince
        // Completa o teto de respostas da conversa na hora sem passar de 20 por minuto.
        var remaining = MessagingSettings.MAX_CONVERSATION_HOURLY_REPLIES - ADEGA_UNTIL_REVIEW.size
        while (remaining > 0) {
            t += 60_000L
            repeat(minOf(9, remaining)) {
                assertEquals(OperationalQuotaResult.ALLOWED, settings.claimOperationalReplyOutcome(chat, t + it, generation))
            }
            remaining -= 9
        }
        assertFalse(settings.paused)
        assertFalse(bindings.get(chat)!!.paused)

        val blocked = sendGated(chat, "conv-confirm", "1")
        assertNull("a resposta acima do teto da conversa é recusada antes de o motor gravar", blocked)
        assertEquals(0, orderCount())
        assertEquals(OrderStep.REVIEW, step())
        assertNull(db.dao().outboxMessage("reply:conv-confirm"))
        val pausedBinding = requireNotNull(bindings.get(chat))
        assertTrue(pausedBinding.paused)
        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(pausedBinding, db.dao().conversation(chat), now = pausedBinding.pausedAt))
        assertEquals(MessagingSettings.CONVERSATION_HOURLY_PAUSE_REASON, settings.conversationPauseReason(chat))
        assertFalse("o limite de uma conversa nunca pausa o robô inteiro", settings.paused)
    }

    // ---------------------------------------------------------------------------------------------
    // Cadência de resposta: a espera não derruba o que o cliente confirmou
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `pacing runs once per batch when the confirmation and a follow up go in the same batch`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        var pacingCalls = 0
        val repliesBefore = fake.sent.size
        val result = processor(at = t + 500L, useSettings = true, replyPacing = ReplyPacing { pacingCalls++ }).process(
            batch(event("confirm-multi", "1", time = t), event("thanks-multi", "obrigado", time = t + 500L)),
        )
        assertEquals(SendResult.Sent, result)
        assertEquals(1, orderCount())
        assertTrue(fake.sent.size - repliesBefore >= 1)
        assertEquals("a espera é chamada uma vez no lote, antes do primeiro envio", 1, pacingCalls)
    }

    @Test
    fun `secondary item after the first send is cancelled instead of left pending when the notification changes`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        var currentMatches = true
        var pacingCalls = 0
        val dispatched = mutableListOf<String>()
        val mutating = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                dispatched += body
                currentMatches = false
                return SendResult.Sent
            }
        }
        val result = processor(
            adapter = mutating,
            gate = { settings.operationalEnabled && !settings.paused },
            useSettings = true,
            at = t + 500L,
            replyPacing = ReplyPacing { pacingCalls++ },
            snapshotCurrent = { currentMatches },
        ).process(batch(event("confirm-after-change", "1", time = t), event("thanks-after-change", "obrigado", time = t + 500L)))

        assertEquals(SendResult.Sent, result)
        assertEquals("não repete a espera no segundo item", 1, pacingCalls)
        assertEquals(1, dispatched.size)
        assertTrue(dispatched.single().contains("recebido"))
        assertEquals("SENT", db.dao().outboxMessage("reply:confirm-after-change")?.state)
        assertEquals(
            "o segundo item que cai em DEFER depois do primeiro envio é cancelado, nunca fica PENDING",
            "CANCELLED",
            db.dao().outboxMessage("reply:thanks-after-change")?.state,
        )
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
    }

    @Test
    fun `first dispatch gate still cancels the secondary item on pause after the first send without extra pacing`() = runBlocking<Unit> {
        reachReview()
        t += 20_000L
        var pacingCalls = 0
        val dispatched = mutableListOf<String>()
        val pauseAfterFirst = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                dispatched += body
                settings.paused = true
                return SendResult.Sent
            }
        }
        val result = processor(
            adapter = pauseAfterFirst,
            gate = { settings.operationalEnabled && !settings.paused },
            useSettings = true,
            at = t + 500L,
            replyPacing = ReplyPacing { pacingCalls++ },
        ).process(batch(event("confirm-pause-mid", "1", time = t), event("thanks-pause-mid", "obrigado", time = t + 500L)))

        assertEquals(SendResult.Sent, result)
        assertEquals(1, pacingCalls)
        assertEquals(1, dispatched.size)
        assertEquals("SENT", db.dao().outboxMessage("reply:confirm-pause-mid")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:thanks-pause-mid")?.state)
        assertTrue(db.dao().pendingOutboxForConversation(chat).isEmpty())
    }

    @Test
    fun `valid order confirmation near the five minute limit is not dropped by the pacing delay`() = runBlocking<Unit> {
        val appContext = RuntimeEnvironment.getApplication()
        val confirmTime = clock
        val pending = PendingIntent.getBroadcast(appContext, 77, Intent("local.test.pacing.confirm"), PendingIntent.FLAG_UPDATE_CURRENT)
        shadowOf(pending).setCreatorPackage("com.whatsapp.w4b")
        val action = Notification.Action.Builder(null, "Responder", pending)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .addRemoteInput(RemoteInput.Builder("reply").build())
            .build()
        val style = Notification.MessagingStyle(Person.Builder().setName("Loja").setKey("self").build())
            .setGroupConversation(false)
            .addMessage("1", confirmTime, Person.Builder().setName("Cliente").setKey("peer-pacing").build())
        val notification = Notification.Builder(appContext, "test")
            .setShortcutId("chat-pacing")
            .setStyle(style)
            .addAction(action)
            .build()
        val sbn = StatusBarNotification(
            "com.whatsapp.w4b", "com.whatsapp.w4b", 1, null, 0, 0, 0, notification, Process.myUserHandle(), confirmTime,
        )
        val confirmBatch = requireNotNull(OperationalNotificationParser.parse(sbn.packageName, 7L, sbn.notification))
        val realChat = confirmBatch.identityHash

        observeAndResume(realChat, "Cliente")
        t = confirmTime - 400_000L
        reachReview(realChat)

        // O evento chega aos 4 min 57 s (dentro da janela de 5 min) e a espera de 5 s cruza para 5 min 02 s.
        var currentTime = confirmTime + 297_000L
        var pacingElapsedMs = 0L
        var expectedBinding = bindings.get(realChat)
        val adapter = OperationalAndroidAdapter(
            context = appContext,
            expected = confirmBatch,
            notificationKey = sbn.key,
            currentNotification = { sbn },
            profileSerial = { 7L },
            authorized = { settings.operationalEnabled && !settings.paused },
            deliver = { effect ->
                deliverOperationalReply(
                    bindings = bindings,
                    settings = settings,
                    expected = expectedBinding,
                    conversationId = realChat,
                    now = { currentTime },
                    extraPermitted = { true },
                    effect = effect,
                )
            },
            now = { currentTime },
            maxEventAgeMs = { OperationalAndroidAdapter.MAX_EVENT_AGE_MS + pacingElapsedMs },
        )
        var pacingCalls = 0
        val proc = OperationalMessageProcessor(
            db = db,
            adapter = adapter,
            enabled = { settings.operationalEnabled && !settings.paused },
            now = { currentTime },
            onDispatch = { expectedBinding = it },
            settings = settings,
            replyPacing = ReplyPacing {
                pacingCalls++
                currentTime += 5_000L
                pacingElapsedMs += 5_000L
            },
            conversationEngine = adegaRoomEngine(),
        )

        assertEquals(SendResult.Sent, proc.process(confirmBatch))
        assertEquals(1, pacingCalls)
        assertEquals(1, orderCount())
        val dispatchedText = RemoteInput.getResultsFromIntent(shadowOf(appContext).broadcastIntents.last())
            ?.getCharSequence("reply")
            ?.toString()
        assertNotNull(dispatchedText)
        assertTrue("confirmação válida não pode ser descartada pela espera: $dispatchedText", dispatchedText!!.contains("recebido"))
    }

    /**
     * Motor mínimo que cumpre o contrato do porto (reivindica o evento, enfileira a resposta PENDING) e
     * marca como "não entendi" tudo que não for "oi" ou "ok". Prova o corta-loop do processador sem
     * depender do limiar de erros do roteiro da adega.
     */
    private class UnrecognizingEngine(
        private val handles: (MediaKind) -> Boolean = { false },
    ) : InboundConversationEngine {
        override fun handlesMedia(kind: MediaKind): Boolean = handles(kind)

        override fun open(
            db: AppDatabase,
            isBlocked: suspend (conversationId: String) -> Boolean,
        ): InboundConversationCoordinator = object : InboundConversationCoordinator {
            override suspend fun process(turn: InboundTurn, preservePendingPrompt: Boolean): InboundTurnResult {
                if (db.dao().insertEvent(InboundEventEntity(turn.eventId, turn.now)) == -1L) {
                    return InboundTurnResult(true, null, null, false)
                }
                val id = "reply:${turn.eventId}"
                db.dao().enqueue(OutboxEntity(id, turn.conversationId, "não entendi", id))
                return InboundTurnResult(false, "não entendi", id, unrecognizedInput = turn.body !in setOf("oi", "ok"))
            }
        }
    }

    private companion object {
        const val DB_NAME = "af5-infra-guards.db"
        const val LABEL = "Cliente"
        const val PHONE = "+55 11 90000-0000"
    }
}
