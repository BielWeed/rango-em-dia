package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.conversation.OutboxDispatcher
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.MAX_OUTBOUND_BODY_LENGTH
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.truncateOutboundBody
import com.barberflow.app.messaging.WhatsAppTestNotifications.customer
import com.barberflow.app.messaging.WhatsAppTestNotifications.own
import com.barberflow.app.messaging.WhatsAppTestNotifications.ownAttachment
import com.barberflow.app.messaging.WhatsAppTestNotifications.parse
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Defeito de campo de 18/12: o robô mandava a lista de bairros ("📍 Qual é o seu bairro?") e logo ficava mudo, com a
 * conversa em "Você assumiu". O WhatsApp devolve a resposta do robô como fala "Você"; o leitor de notificações a lia
 * como localização (mídia) e o processador pausava sem conferir o eco. Aqui um cliente novo vai de "Oi" ao pedido
 * confirmado e, depois de CADA resposta, o eco chega como o aparelho entrega (notificação de verdade, passando pelo
 * [com.barberflow.app.messaging.OperationalNotificationParser.parse]): a conversa nunca pode pausar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OrderEchoEndToEndTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val clock: Long = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var fake: FakeMessagingAdapter
    private lateinit var chat: String
    private var now: Long = clock

    private fun engine(): OrderInboundEngine = OrderInboundEngine { database ->
        OrderTurnRunner(
            catalog = RoomCatalogRepository(database),
            store = RoomStoreRepository(database),
            orders = OrderStore(database),
            customers = RoomCustomerRepository(database),
            writes = RoomOrderCustomerWrites(database),
            sessions = RoomOrderSessionStore(database),
        )
    }

    private fun processor() = OperationalMessageProcessor(db, fake, { true }, now = { now }, conversationEngine = engine())

    private fun hasInboundEvent(eventKey: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
        ).use { cursor -> cursor.moveToFirst() }

    @Before fun setup() = runBlocking<Unit> {
        context.deleteDatabase(DB_NAME)
        db = Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).build()
        bindings = ConversationBindings(db)
        fake = FakeMessagingAdapter()
        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Manaus"))

        val sample = SampleCatalog.adegaDoZe()
        val catalog = RoomCatalogRepository(db)
        val store = RoomStoreRepository(db)
        store.saveSettings(sample.settings.copy(useSchedule = true))
        store.saveHours(StoreHours("qui", 4, 20 * 60, 21 * 60))
        sample.neighborhoods.forEach { store.saveNeighborhood(it) }
        sample.categories.forEach { catalog.saveCategory(it) }
        sample.products.forEach { assertTrue("produto ${it.id}", catalog.saveProduct(it)) }
        sample.variants.forEach { assertTrue("variante ${it.id}", catalog.saveVariant(it)) }

        // A identidade da conversa sai do parser, como em produção (atalho da notificação).
        chat = parse(context, customer("Oi", clock - 60_000L)).identityHash
        bindings.observe(chat, "Cliente Teste", clock - 60_000L)
        assertTrue(bindings.resume(chat, 0))
    }

    @After fun teardown() {
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    private fun setStyle(withEmojis: Boolean) = runBlocking {
        db.dao().saveConversationPreferences(
            ConversationPreferencesEntity(stylePresetId = if (withEmojis) "PADRAO" else "ENXUTO"),
        )
    }

    /** Novo cliente: nome, 18+, menu, categoria, produto, quantidade, carrinho, endereço, bairro, rua, pagamento, resumo, "1". */
    private val customerInputs = listOf(
        "Oi, boa noite", "Lucas", "1", "1", "1", "1", "1", "7", "1", "1", "1", "1",
        "Rua das Flores, 120, portão azul", "4", "100", "1",
    )

    private fun runWholeConversation(withEmojis: Boolean) = runBlocking<Unit> {
        setStyle(withEmojis)
        val proc = processor()
        val replies = mutableListOf<String>()
        customerInputs.forEachIndexed { index, body ->
            val at = clock + (index + 1) * 20_000L
            now = at
            proc.process(parse(context, customer(body, at)))
            assertEquals("cada mensagem do cliente recebe uma resposta (mensagem ${index + 1}: '$body')", index + 1, fake.sent.size)
            val reply = fake.sent.last().second
            replies += reply

            // O eco: o WhatsApp devolve exatamente o texto enviado como fala "Você", junto da mensagem do cliente.
            now = at + 1_000L
            val echoBatch = parse(context, customer(body, at), own(reply, at + 500L))
            val echo = echoBatch.events.single { it.own }
            proc.process(echoBatch)
            assertFalse(
                "a conversa pausou ('Você assumiu') depois da resposta ${index + 1} (emojis=$withEmojis): ${reply.lineSequence().first()}",
                bindings.get(chat)!!.paused,
            )
            assertTrue("eco ${index + 1} não foi registrado", hasInboundEvent(echo.eventKey))
            assertEquals("o eco não pode gerar resposta nova", index + 1, fake.sent.size)
        }

        assertTrue(
            "a lista de bairros (a resposta que travava o robô) tem de ter sido enviada",
            replies.any { it.contains("Qual é o seu bairro?") },
        )
        if (withEmojis) {
            assertTrue("o visual com emojis fica: o pino continua na lista", replies.any { it.contains("📍") })
        }
        val orders = OrderStore(db).ordersBetween(0L, Long.MAX_VALUE)
        assertEquals("o pedido fecha", 1, orders.size)
        assertTrue(replies.last().contains("Pedido #${orders.single().orderNumber} recebido, Lucas!"))
    }

    @Test fun `new customer reaches a confirmed order with the robot echoes coming back - with emojis`() {
        runWholeConversation(withEmojis = true)
    }

    @Test fun `new customer reaches a confirmed order with the robot echoes coming back - without emojis`() {
        runWholeConversation(withEmojis = false)
    }

    /** Primeira resposta do robô já enviada; devolve a mensagem do cliente (instante e texto) e a resposta. */
    private fun afterFirstReply(proc: OperationalMessageProcessor): Triple<Long, String, String> = runBlocking {
        val at = clock + 20_000L
        now = at
        proc.process(parse(context, customer("Oi", at)))
        assertEquals(1, fake.sent.size)
        Triple(at, "Oi", fake.sent.single().second)
    }

    @Test fun `control - owner shares a real location that matches no robot message and the robot pauses`() = runBlocking<Unit> {
        val proc = processor()
        val (at, _, _) = afterFirstReply(proc)

        now = at + 5_000L
        proc.process(parse(context, customer("Oi", at), own("📍 Localização", at + 4_000L)))
        assertTrue("dono mandou localização de verdade: o robô cala", bindings.get(chat)!!.paused)

        now = at + 30_000L
        proc.process(parse(context, customer("Lucas", at + 30_000L)))
        assertEquals("pausado: nada de resposta nova", 1, fake.sent.size)
    }

    @Test fun `control - owner sends a real attachment and the robot pauses`() = runBlocking<Unit> {
        val proc = processor()
        val (at, _, _) = afterFirstReply(proc)

        now = at + 5_000L
        proc.process(parse(context, customer("Oi", at), ownAttachment("📷 Foto", at + 4_000L)))
        assertTrue("dono mandou foto de verdade: o robô cala", bindings.get(chat)!!.paused)

        now = at + 30_000L
        proc.process(parse(context, customer("Lucas", at + 30_000L)))
        assertEquals(1, fake.sent.size)
    }

    @Test fun `control - a real attachment captioned with the exact text of a robot reply still pauses`() = runBlocking<Unit> {
        val proc = processor()
        val (at, _, reply) = afterFirstReply(proc)

        now = at + 5_000L
        proc.process(parse(context, customer("Oi", at), ownAttachment(reply, at + 4_000L)))
        assertTrue("anexo de verdade nunca é eco", bindings.get(chat)!!.paused)
    }

    @Test fun `owner message over 4096 chars pauses the robot instead of being skipped`() = runBlocking<Unit> {
        val proc = processor()
        val (at, _, _) = afterFirstReply(proc)
        val repliesBefore = fake.sent.size

        // Nenhum envio do robô passa de 4000: uma fala própria de 5000 caracteres só pode ser o dono escrevendo.
        now = at + 5_000L
        val batch = parse(context, own("R".repeat(5000), at + 2_000L), customer("Lucas", at + 4_000L))
        assertEquals(listOf(true, false), batch.events.map { it.own })
        assertTrue("a fala do dono segue cortada", batch.events.first().body.length <= 4096)

        proc.process(batch)
        assertTrue("o dono falou: o robô se cala", bindings.get(chat)!!.paused)
        assertEquals("o robô não responde por cima do dono", repliesBefore, fake.sent.size)
    }

    @Test fun `truncated oversized outbox reply is recognized as robot echo when echoed back`() = runBlocking<Unit> {
        val proc = processor()
        val (at, _, _) = afterFirstReply(proc)

        // 1) Envio pelo OutboxDispatcher trunca para 4000 e o eco devolvido pelo WhatsApp é reconhecido.
        val dispatchedId = "oversized-dispatch"
        db.dao().enqueue(OutboxEntity(dispatchedId, chat, "M".repeat(4500), dispatchedId))
        assertEquals(
            SendResult.Sent,
            OutboxDispatcher(db, fake, pauseGate = { false }, now = { at + 1_000L }).dispatch(dispatchedId),
        )
        val sentTruncated = fake.sent.last().second
        assertEquals(MAX_OUTBOUND_BODY_LENGTH, sentTruncated.length)
        assertTrue(sentTruncated.endsWith("…"))

        now = at + 3_000L
        val batch1 = parse(context, own(sentTruncated, at + 2_000L), customer("Lucas", at + 3_000L))
        assertEquals(SendResult.Sent, proc.process(batch1))
        assertFalse("eco do texto truncado é reconhecido e não pausa a conversa", bindings.get(chat)!!.paused)
        assertEquals(OrderStep.ASK_AGE_18, RoomOrderSessionStore(db).load(chat)?.state?.step)

        // 2) Linha SENT gravada na outbox com > 4000 chars: o eco truncado em 4000 também é reconhecido.
        val rawId = "oversized-raw-outbox"
        val rawBody = "N".repeat(4500)
        db.dao().enqueue(OutboxEntity(rawId, chat, rawBody, rawId, state = "SENT"))
        val echoedTruncated = truncateOutboundBody(rawBody)
        assertEquals(MAX_OUTBOUND_BODY_LENGTH, echoedTruncated.length)
        assertTrue(echoedTruncated.endsWith("…"))

        now = at + 6_000L
        val batch2 = parse(context, own(echoedTruncated, at + 5_000L), customer("1", at + 6_000L))
        assertEquals(SendResult.Sent, proc.process(batch2))
        assertFalse("eco do texto truncado de outbox longa é reconhecido e não pausa a conversa", bindings.get(chat)!!.paused)
        assertEquals(OrderStep.CATEGORY, RoomOrderSessionStore(db).load(chat)?.state?.step)
    }

    private companion object {
        const val DB_NAME = "echo-e2e-order.db"
    }
}
