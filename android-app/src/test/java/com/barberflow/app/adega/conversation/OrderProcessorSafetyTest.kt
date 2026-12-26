package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.data.toEntity
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.conversation.AvisoDeLimite
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.ConversationBinding
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.MessagingAdapter
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.deliverOperationalReply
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
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OrderProcessorSafetyTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val clock: Long = LocalDate.of(2026, 12, 17)
        .atTime(21, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    private val chat: String = "wa:" + "a".repeat(64)

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var fake: FakeMessagingAdapter
    private var orderKeySeq: Int = 0
    private var eventSeq: Int = 0

    private fun open(): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).build()

    private fun orderEngine(): OrderInboundEngine = OrderInboundEngine { database ->
        val nextKey = { "ord-${++orderKeySeq}" }
        OrderTurnRunner(
            catalog = RoomCatalogRepository(database),
            store = RoomStoreRepository(database),
            orders = OrderStore(database),
            customers = RoomCustomerRepository(database),
            writes = RoomOrderCustomerWrites(database),
            sessions = RoomOrderSessionStore(database, newOrderKey = nextKey),
            storeStatus = DefaultStoreStatusProvider,
            newOrderKey = nextKey,
        )
    }

    private suspend fun allOrders(): List<OrderWithItems> {
        val store = OrderStore(db)
        return store.ordersBetween(0L, Long.MAX_VALUE).map { requireNotNull(store.order(it.id)) }
    }

    private suspend fun attentionFor(conversationId: String): AttentionReason? =
        bindings.get(conversationId)?.attentionReason?.let(AttentionReason::valueOf)

    private fun event(
        id: String,
        body: String = "Oi",
        own: Boolean = false,
        time: Long = clock,
        mediaKind: MediaKind = MediaKind.TEXT,
    ): OperationalEvent = OperationalEvent(
        eventKey = id,
        body = body,
        timestamp = time,
        own = own,
        media = mediaKind != MediaKind.TEXT,
        mediaKind = mediaKind,
    )

    private fun batch(
        vararg events: OperationalEvent,
        conversationId: String = chat,
        label: String = "Lucas",
    ): OperationalBatch = OperationalBatch(
        identityHash = conversationId,
        identitySource = OperationalIdentitySource.SHORTCUT,
        displayLabel = label,
        events = events.toList(),
    )

    private fun processor(
        adapter: MessagingAdapter = fake,
        gate: suspend () -> Boolean = { true },
        now: () -> Long = { clock },
        onDispatch: (ConversationBinding) -> Unit = {},
        settings: MessagingSettings? = null,
    ): OperationalMessageProcessor = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = gate,
        now = now,
        onDispatch = onDispatch,
        settings = settings,
        conversationEngine = orderEngine(),
    )

    private fun hasInboundEvent(eventKey: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
        ).use { cursor -> cursor.moveToFirst() }

    private fun chatFor(index: Int): String =
        "wa:" + index.toString(16).padStart(64, '0')

    private suspend fun registerLinkedClient(
        conversationId: String,
        clientId: String,
        name: String,
        observeAt: Long = clock,
    ) {
        val registeredAt = clock - 86_400_000L
        db.dao().saveClient(
            ClientEntity(
                id = clientId,
                name = name,
                phone = "",
                source = "whatsapp",
                nameConfirmed = true,
                age18ConfirmedAt = registeredAt,
                lgpdNoticeShownAt = registeredAt,
                createdAt = registeredAt,
            ),
        )
        bindings.observe(conversationId, name, observeAt)
        assertTrue(bindings.link(conversationId, clientId))
        assertTrue(bindings.resume(conversationId, 0))
    }

    private suspend fun sendThroughOperationalPipeline(
        settings: MessagingSettings,
        targetChat: String,
        label: String,
        eventKey: String,
        messageBody: String,
        timestamp: Long,
    ): SendResult? {
        var expectedBinding: ConversationBinding? = null
        val allowed: suspend () -> Boolean = {
            settings.operationalEnabled && !settings.paused && settings.listenerConnected
        }
        val gatedAdapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult =
                deliverOperationalReply(
                    bindings = bindings,
                    settings = settings,
                    expected = expectedBinding,
                    conversationId = conversationId,
                    now = { timestamp },
                    extraPermitted = { true },
                    effect = {
                        fake.sent += conversationId to body
                        SendResult.Sent
                    },
                )
        }
        val result = processor(
            adapter = gatedAdapter,
            gate = allowed,
            now = { timestamp },
            onDispatch = { expectedBinding = it },
            settings = settings,
        ).process(
            batch(
                event(eventKey, messageBody, time = timestamp),
                conversationId = targetChat,
                label = label,
            ),
        )
        if (result != null) settings.recordOperationalResult(result)
        return result
    }

    private suspend fun advanceToAddressText(startTime: Long): Long {
        // Oi -> MAIN_MENU; 1 -> CATEGORY; 1 -> PRODUCT (Cervejas); 1 -> TEMPERATURE (Heineken);
        // 1 -> QUANTITY (Gelada); 1 -> CART (1x); 1 -> NEIGHBORHOOD (sem casco, sem endereço salvo); 1 -> ADDRESS_TEXT (Centro).
        var t = startTime
        for (input in listOf("Oi", "1", "1", "1", "1", "1", "1", "1")) {
            t += 1_000L
            assertEquals(
                SendResult.Sent,
                processor(now = { t }).process(batch(event("prep-${++eventSeq}", input, time = t))),
            )
        }
        assertEquals(OrderStep.ADDRESS_TEXT, RoomOrderSessionStore(db).load(chat)?.state?.step)
        return t
    }

    @Before
    fun setup() = runBlocking<Unit> {
        MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
        }
        context.deleteDatabase(DB_NAME)
        db = open()
        bindings = ConversationBindings(db)
        fake = FakeMessagingAdapter()
        orderKeySeq = 0
        eventSeq = 0
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        val sample = SampleCatalog.adegaDoZe()
        val catalog = RoomCatalogRepository(db)
        val store = RoomStoreRepository(db)
        db.store().upsertSettings(sample.settings.toEntity(nextOrderNumber = 14))
        sample.hours.forEach { store.saveHours(it) }
        sample.neighborhoods.forEach { store.saveNeighborhood(it) }
        sample.categories.forEach { catalog.saveCategory(it) }
        sample.products.forEach { assertTrue(catalog.saveProduct(it)) }
        sample.variants.forEach { assertTrue(catalog.saveVariant(it)) }
        registerLinkedClient(chat, "client", "Lucas")
    }

    @After
    fun teardown() {
        MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
        }
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun `order robot echo does not pause`() = runBlocking<Unit> {
        assertEquals(SendResult.Sent, processor().process(batch(event("m1", "Oi", time = clock - 2))))
        val robotReply = fake.sent.single().second
        assertEquals("SENT", db.dao().outboxMessage("reply:m1")?.state)

        val result = processor().process(
            batch(
                event("echo-1", robotReply, own = true, time = clock - 1),
                event("m2", "1", time = clock),
            ),
        )

        assertEquals(SendResult.Sent, result)
        assertFalse(bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("echo-1"))
        assertEquals(2, fake.sent.size)
        assertEquals(OrderStep.CATEGORY, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertTrue(fake.sent.last().second.contains("Cervejas"))
    }

    @Test
    fun `order owner text pauses and robot stays silent`() = runBlocking<Unit> {
        var t = clock
        assertEquals(SendResult.Sent, processor(now = { t }).process(batch(event("m1", "Oi", time = t))))
        assertEquals("SENT", db.dao().outboxMessage("reply:m1")?.state)
        val repliesBefore = fake.sent.size

        t += 1_000L
        assertNull(
            processor(now = { t }).process(
                batch(event("owner-msg", "Pode deixar que eu te atendo por aqui", own = true, time = t)),
            ),
        )
        assertTrue(bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("owner-msg"))
        assertEquals(repliesBefore, fake.sent.size)

        t += 1_000L
        assertNull(processor(now = { t }).process(batch(event("client-after-owner", "1", time = t))))
        assertEquals(repliesBefore, fake.sent.size)
        assertTrue(hasInboundEvent("client-after-owner"))
        assertEquals(OrderStep.MAIN_MENU, RoomOrderSessionStore(db).load(chat)?.state?.step)
    }

    @Test
    fun `order owner media pauses`() = runBlocking<Unit> {
        var t = clock
        assertEquals(SendResult.Sent, processor(now = { t }).process(batch(event("m1", "Oi", time = t))))
        val repliesBefore = fake.sent.size

        t += 1_000L
        assertNull(
            processor(now = { t }).process(
                batch(event("owner-photo", "📷 Foto", own = true, time = t, mediaKind = MediaKind.IMAGE)),
            ),
        )
        assertTrue(bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("owner-photo"))
        assertEquals(repliesBefore, fake.sent.size)

        t += 1_000L
        assertNull(processor(now = { t }).process(batch(event("client-after-media", "1", time = t))))
        assertEquals(repliesBefore, fake.sent.size)
        assertEquals(OrderStep.MAIN_MENU, RoomOrderSessionStore(db).load(chat)?.state?.step)
    }

    @Test
    fun `order burst of three messages answers once`() = runBlocking<Unit> {
        val result = processor().process(
            batch(
                event("b1", "Oi", time = clock - 2),
                event("b2", "1", time = clock - 1),
                event("b3", "1", time = clock),
            ),
        )

        assertEquals(SendResult.Sent, result)
        assertEquals(1, fake.sent.size)
        assertTrue(fake.sent.single().second.contains("*Cervejas*"))
        assertTrue(fake.sent.single().second.contains("Heineken"))
        assertEquals(OrderStep.PRODUCT, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:b1")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:b2")?.state)
        assertEquals("SENT", db.dao().outboxMessage("reply:b3")?.state)
    }

    @Test
    fun `order address burst sends payment once`() = runBlocking<Unit> {
        val t = advanceToAddressText(clock)
        val sentBefore = fake.sent.size

        val t1 = t + 1_000L
        val t2 = t1 + 500L
        val result = processor(now = { t2 }).process(
            batch(
                event("addr-1", "Rua B, 45", time = t1),
                event("addr-2", "portão azul", time = t2),
            ),
        )

        assertEquals(SendResult.Sent, result)
        assertEquals(1, fake.sent.size - sentBefore)
        assertTrue(fake.sent.last().second.contains("*Como você vai pagar?*"))
        val loaded = requireNotNull(RoomOrderSessionStore(db).load(chat))
        assertEquals(OrderStep.PAYMENT, loaded.state.step)
        assertEquals("Rua B, 45, portão azul", loaded.state.address)
        assertEquals("SENT", db.dao().outboxMessage("reply:addr-1")?.state)
        assertNull(db.dao().outboxMessage("reply:addr-2"))
        assertFalse(bindings.get(chat)!!.paused)
        assertEquals(0, bindings.get(chat)!!.invalidStreak)
    }

    @Test
    fun `order uncertain outbox is not resent`() = runBlocking<Unit> {
        var t = clock
        var uncertainBody = ""
        val throwingAdapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                uncertainBody = body
                throw IllegalStateException("falha incerta no envio")
            }
        }
        val firstEvent = event("u1", "Oi", time = t)
        val firstResult = processor(adapter = throwingAdapter, now = { t }).process(batch(firstEvent))

        assertTrue(firstResult is SendResult.Failed)
        assertTrue(uncertainBody.contains("*Olá, Lucas!*"))
        val uncertainRow = requireNotNull(db.dao().outboxMessage("reply:u1"))
        assertEquals("UNCERTAIN", uncertainRow.state)
        assertEquals(1, uncertainRow.attempts)
        assertTrue(fake.sent.isEmpty())

        // Próximo lote com o mesmo evento não reenvia linha UNCERTAIN.
        t += 1_000L
        assertNull(processor(now = { t }).process(batch(firstEvent)))
        assertTrue(fake.sent.isEmpty())
        assertEquals("UNCERTAIN", db.dao().outboxMessage("reply:u1")?.state)
        assertEquals(1, db.dao().outboxMessage("reply:u1")?.attempts)

        // O eco da mensagem UNCERTAIN não pausa a conversa e permite seguir normalmente.
        val echoTime = t + 500L
        val nextTime = t + 1_000L
        val afterEcho = processor(now = { nextTime }).process(
            batch(
                firstEvent,
                event("echo-u1", uncertainBody, own = true, time = echoTime),
                event("u2", "1", time = nextTime),
            ),
        )

        assertEquals(SendResult.Sent, afterEcho)
        assertFalse(bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("echo-u1"))
        assertEquals(1, fake.sent.size)
        assertTrue(fake.sent.single().second.contains("Cervejas"))
        assertEquals("UNCERTAIN", db.dao().outboxMessage("reply:u1")?.state)
        assertEquals(1, db.dao().outboxMessage("reply:u1")?.attempts)
        assertEquals("SENT", db.dao().outboxMessage("reply:u2")?.state)
    }

    private suspend fun setStoreOpen(open: Boolean) {
        val store = RoomStoreRepository(db)
        store.saveSettings(store.settings().copy(isOpen = open))
    }

    private fun freshSettings(): MessagingSettings = MessagingSettings(context).apply {
        setListenerConnected(false)
        clearLocalData()
        operationalEnabled = true
        paused = false
        setListenerConnected(true)
    }

    @Test
    fun `closed store warns once and stays silent for ten random texts 3 seconds apart`() = runBlocking<Unit> {
        setStoreOpen(false)
        val settings = freshSettings()
        try {
            val texts = listOf(
                "bom dia", "alguem ai?", "oi", "quero cerveja", "vcs abrem hoje", "kkk", "ok", "???", "teste", "tudo bem",
            )
            texts.forEachIndexed { idx, text ->
                sendThroughOperationalPipeline(
                    settings = settings,
                    targetChat = chat,
                    label = "Lucas",
                    eventKey = "closed-$idx",
                    messageBody = text,
                    timestamp = clock + idx * 3_000L,
                )
            }
            assertEquals("loja fechada avisa UMA vez por conversa", 1, fake.sent.size)
            assertTrue(fake.sent.single().second.contains("fechados"))
            assertFalse("cliente humano com loja fechada não fica pausado", bindings.get(chat)!!.paused)
            assertNull(settings.conversationPauseReason(chat))
            assertNull("sem 'Precisa de você'", attentionFor(chat))
            assertFalse(settings.paused)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    /** Processa um lote em que o envio fica adiado (o aviso nasce PENDING e não sai), como no deferGate real. */
    private suspend fun processAndDeferDelivery(batch: OperationalBatch, at: Long) {
        // Adiar de verdade é o ouvinte cair na hora do envio; licença vencida ou robô desligado cancela.
        val settings = freshSettings()
        try {
            processor(
                gate = { settings.listenerConnected },
                now = { at },
                onDispatch = { settings.setListenerConnected(false) },
                settings = settings,
            ).process(batch)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test
    fun `closed store burst of three texts in one batch sends exactly one notice`() = runBlocking<Unit> {
        setStoreOpen(false)
        val t = clock + 1_000L
        val result = processor(now = { t + 2_000L }).process(
            batch(
                event("burst-1", "Oi", time = t),
                event("burst-2", "tem cerveja?", time = t + 1_000L),
                event("burst-3", "alguem?", time = t + 2_000L),
            ),
        )
        assertEquals(SendResult.Sent, result)
        assertEquals("rajada com a loja fechada: exatamente 1 aviso", 1, fake.sent.size)
        assertTrue(fake.sent.single().second.contains("fechados"))
        assertFalse(bindings.get(chat)!!.paused)
    }

    @Test
    fun `closed store notice deferred in the first batch is not lost when the second batch arrives`() = runBlocking<Unit> {
        setStoreOpen(false)
        val t = clock + 1_000L
        processAndDeferDelivery(batch(event("def-1", "Oi", time = t)), at = t)
        assertTrue("o aviso do 1º lote ficou na fila sem sair", fake.sent.isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:def-1")?.state)

        val result = processor(now = { t + 3_000L }).process(batch(event("def-2", "tem cerveja?", time = t + 3_000L)))
        assertEquals(SendResult.Sent, result)
        assertEquals("exatamente 1 aviso no total", 1, fake.sent.size)
        assertTrue(fake.sent.single().second.contains("fechados"))

        // Agora o aviso saiu: o próximo texto fica em silêncio.
        assertNull(processor(now = { t + 6_000L }).process(batch(event("def-3", "kkk", time = t + 6_000L))))
        assertEquals(1, fake.sent.size)
    }

    @Test
    fun `closed store notice that ended cancelled or failed does not open the silence window`() = runBlocking<Unit> {
        for ((idx, ending) in listOf("CANCELLED", "FAILED").withIndex()) {
            fake.sent.clear()
            val targetChat = chatFor(40 + idx)
            registerLinkedClient(targetChat, "ending-$idx", "Cliente $idx")
            setStoreOpen(false)
            val t = clock + 1_000L + idx * 10_000L
            val first = event("end-$idx-1", "Oi", time = t)
            var hold = false
            processor(gate = { !hold }, now = { t }, onDispatch = { hold = true })
                .process(batch(first, conversationId = targetChat, label = "Cliente $idx"))
            assertTrue(fake.sent.isEmpty())
            db.openHelper.writableDatabase.execSQL(
                "UPDATE outbox SET state = '$ending' WHERE id = 'reply:end-$idx-1'",
            )
            assertEquals(ending, db.dao().outboxMessage("reply:end-$idx-1")?.state)

            val second = event("end-$idx-2", "e aí?", time = t + 2_000L)
            val result = processor(now = { t + 2_000L })
                .process(batch(second, conversationId = targetChat, label = "Cliente $idx"))
            assertEquals("aviso $ending não vale: o próximo texto recebe o aviso", SendResult.Sent, result)
            assertEquals(1, fake.sent.size)
            assertTrue(fake.sent.single().second.contains("fechados"))
        }
    }

    @Test
    fun `closed store warns again only after 60 minutes`() = runBlocking<Unit> {
        setStoreOpen(false)
        val settings = freshSettings()
        try {
            suspend fun say(key: String, text: String, at: Long) = sendThroughOperationalPipeline(
                settings = settings,
                targetChat = chat,
                label = "Lucas",
                eventKey = key,
                messageBody = text,
                timestamp = at,
            )
            say("c0", "oi", clock)
            assertEquals(1, fake.sent.size)
            say("c1", "alguem ai?", clock + 59 * 60_000L)
            assertEquals("aos 59 min ainda é a mesma janela", 1, fake.sent.size)
            say("c2", "e agora?", clock + 61 * 60_000L)
            assertEquals("passou de 60 min: avisa de novo", 2, fake.sent.size)
            assertTrue(fake.sent.last().second.contains("fechados"))
            say("c3", "kkk", clock + 62 * 60_000L)
            assertEquals(2, fake.sent.size)
            assertFalse(bindings.get(chat)!!.paused)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test
    fun `after the store opens the next message is served with the menu and a new closing warns again`() = runBlocking<Unit> {
        setStoreOpen(false)
        val settings = freshSettings()
        try {
            suspend fun say(key: String, text: String, at: Long) = sendThroughOperationalPipeline(
                settings = settings,
                targetChat = chat,
                label = "Lucas",
                eventKey = key,
                messageBody = text,
                timestamp = at,
            )
            say("o0", "oi", clock)
            say("o1", "oi?", clock + 3_000L)
            assertEquals(1, fake.sent.size)

            setStoreOpen(true)
            assertEquals(SendResult.Sent, say("o2", "oi", clock + 10 * 60_000L))
            assertEquals(2, fake.sent.size)
            assertFalse(fake.sent.last().second.contains("fechados"))
            assertEquals(OrderStep.MAIN_MENU, RoomOrderSessionStore(db).load(chat)?.state?.step)
            assertFalse(bindings.get(chat)!!.paused)

            // Fechou de novo dentro dos 60 min do primeiro aviso: a conversa volta a receber aviso.
            setStoreOpen(false)
            say("o3", "oi", clock + 20 * 60_000L)
            assertEquals(3, fake.sent.size)
            assertTrue(fake.sent.last().second.contains("fechados"))
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test
    fun `a normal long order of 25 replies at 3_5 seconds apart is never cut by the conversation limit`() = runBlocking<Unit> {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val script = listOf("menu", "1", "0")
            // Caso medido no celular (17/12): pedido longo passa de 12 respostas num minuto; 3,5 s fica dentro do espaçamento real e abaixo da 20ª vaga em 1 min.
            repeat(25) { idx ->
                val res = sendThroughOperationalPipeline(
                    settings = settings,
                    targetChat = chat,
                    label = "Lucas",
                    eventKey = "long-$idx",
                    messageBody = script[idx % script.size],
                    timestamp = clock + idx * 3_500L,
                )
                assertEquals("Resposta $idx de um pedido normal não pode ser barrada", SendResult.Sent, res)
            }
            assertEquals(25, fake.sent.size)
            assertFalse(bindings.get(chat)!!.paused)
            assertNull(settings.conversationPauseReason(chat))
            assertFalse(settings.paused)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test
    fun `order conversation minute limit warns on the last reply and pauses at 20`() = runBlocking<Unit> {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val script = listOf("menu", "1", "0")
            val minuteLimit = MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES
            var t = clock
            repeat(minuteLimit - 1) { idx ->
                val res = sendThroughOperationalPipeline(
                    settings = settings,
                    targetChat = chat,
                    label = "Lucas",
                    eventKey = "min-$idx",
                    messageBody = script[idx % script.size],
                    timestamp = t,
                )
                assertEquals("Envio $idx dentro do limite de $minuteLimit/min deve passar", SendResult.Sent, res)
                t += 1_000L
            }
            assertEquals(minuteLimit - 1, fake.sent.size)
            assertFalse(bindings.get(chat)!!.paused)
            assertFalse(settings.paused)

            // Última vaga no minuto: envia o aviso e já pausa a conversa.
            val lastInMinute = sendThroughOperationalPipeline(
                settings = settings,
                targetChat = chat,
                label = "Lucas",
                eventKey = "min-last",
                messageBody = "menu",
                timestamp = t,
            )
            assertEquals(SendResult.Sent, lastInMinute)
            assertEquals(minuteLimit, fake.sent.size)
            assertEquals(AvisoDeLimite.SEM_CARRINHO, fake.sent.last().second)
            assertTrue(bindings.get(chat)!!.paused)
            assertEquals(MessagingSettings.CONVERSATION_MINUTE_PAUSE_REASON, settings.conversationPauseReason(chat))
            assertFalse("Limite por minuto de uma conversa não pode pausar o robô globalmente", settings.paused)

            t += 1_000L
            val overLimit = sendThroughOperationalPipeline(
                settings = settings,
                targetChat = chat,
                label = "Lucas",
                eventKey = "min-over-1",
                messageBody = "menu",
                timestamp = t,
            )
            assertNull(overLimit)
            assertEquals(minuteLimit, fake.sent.size)

            t += 1_000L
            assertNull(
                sendThroughOperationalPipeline(
                    settings = settings,
                    targetChat = chat,
                    label = "Lucas",
                    eventKey = "min-over-2",
                    messageBody = "Oi",
                    timestamp = t,
                ),
            )
            assertEquals(minuteLimit, fake.sent.size)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test
    fun `order conversation hourly limit warns on the last reply and pauses at cap`() = runBlocking<Unit> {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val script = listOf("menu", "1", "0")
            val hourlyLimit = MessagingSettings.MAX_CONVERSATION_HOURLY_REPLIES
            // 10 envios por minuto (abaixo de 20/min) até a penúltima vaga do teto horário.
            for (seq in 0 until hourlyLimit - 1) {
                val minute = seq / 10
                val i = seq % 10
                val at = clock + minute * MessagingSettings.MINUTE_WINDOW_MS + i * 1_000L
                val res = sendThroughOperationalPipeline(
                    settings = settings,
                    targetChat = chat,
                    label = "Lucas",
                    eventKey = "hour-$seq",
                    messageBody = script[seq % script.size],
                    timestamp = at,
                )
                assertEquals("Envio $seq dentro do limite de $hourlyLimit/h deve passar", SendResult.Sent, res)
            }
            assertEquals(hourlyLimit - 1, fake.sent.size)
            assertFalse(bindings.get(chat)!!.paused)
            assertFalse(settings.paused)

            // Última vaga da hora: envia o aviso e já pausa a conversa.
            val lastSeq = hourlyLimit - 1
            val lastAt = clock + (lastSeq / 10) * MessagingSettings.MINUTE_WINDOW_MS + (lastSeq % 10) * 1_000L
            val lastHourly = sendThroughOperationalPipeline(
                settings = settings,
                targetChat = chat,
                label = "Lucas",
                eventKey = "hour-last",
                messageBody = "menu",
                timestamp = lastAt,
            )
            assertEquals(SendResult.Sent, lastHourly)
            assertEquals(hourlyLimit, fake.sent.size)
            assertEquals(AvisoDeLimite.SEM_CARRINHO, fake.sent.last().second)
            assertTrue(bindings.get(chat)!!.paused)
            assertEquals(MessagingSettings.CONVERSATION_HOURLY_PAUSE_REASON, settings.conversationPauseReason(chat))
            assertFalse("Limite horário por conversa não pode pausar o robô globalmente", settings.paused)

            // Mensagem seguinte na hora seguinte de minuto (janela de minuto limpa, conversa já pausada): silêncio.
            val overHourly = sendThroughOperationalPipeline(
                settings = settings,
                targetChat = chat,
                label = "Lucas",
                eventKey = "hour-over",
                messageBody = "menu",
                timestamp = clock + ((hourlyLimit / 10) + 1) * MessagingSettings.MINUTE_WINDOW_MS,
            )
            assertNull(overHourly)
            assertEquals(hourlyLimit, fake.sent.size)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test
    fun `order global hourly limit stops everyone at the cap`() = runBlocking<Unit> {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val script = listOf("menu", "1", "0")
            val chats = (1..30).map { idx ->
                val id = chatFor(idx)
                registerLinkedClient(id, "global-client-$idx", "Cliente $idx")
                id
            }
            val extraChat = chatFor(31)
            registerLinkedClient(extraChat, "global-client-31", "Cliente 31")

            var t = clock
            // Outras conversas já gastaram o começo do teto; daqui em diante, 30 conversas x 10 envios reais.
            repeat(MessagingSettings.MAX_HOURLY_REPLIES - 300) { idx -> assertTrue(settings.claimOperationalReply("enchimento-${idx / 10}", t)) }
            for (chatIdx in chats.indices) {
                val targetChat = chats[chatIdx]
                val label = "Cliente ${chatIdx + 1}"
                for (msgIdx in 0 until 10) {
                    t += 100L
                    val res = sendThroughOperationalPipeline(
                        settings = settings,
                        targetChat = targetChat,
                        label = label,
                        eventKey = "glob-$chatIdx-$msgIdx",
                        messageBody = script[msgIdx % script.size],
                        timestamp = t,
                    )
                    assertEquals("Envio global ($chatIdx, $msgIdx) deve passar", SendResult.Sent, res)
                }
            }
            assertEquals(300, fake.sent.size)
            assertFalse(settings.paused)

            t += 100L
            val overGlobal = sendThroughOperationalPipeline(
                settings = settings,
                targetChat = extraChat,
                label = "Cliente 31",
                eventKey = "glob-over-301",
                messageBody = "Oi",
                timestamp = t,
            )
            assertNull(overGlobal)
            assertEquals(300, fake.sent.size)
            assertTrue(settings.paused)
            assertEquals(MessagingSettings.HOURLY_LIMIT_DIAGNOSTIC, settings.lastDiagnostic)
            assertFalse(bindings.get(extraChat)!!.paused)

            t += 100L
            assertNull(
                sendThroughOperationalPipeline(
                    settings = settings,
                    targetChat = extraChat,
                    label = "Cliente 31",
                    eventKey = "glob-over-302",
                    messageBody = "menu",
                    timestamp = t,
                ),
            )
            assertEquals(300, fake.sent.size)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test
    fun `order handoff farewell is delivered then silence`() = runBlocking<Unit> {
        var t = clock
        val handoffResult = processor(now = { t }).process(batch(event("h1", "loja", time = t)))

        assertEquals(SendResult.Sent, handoffResult)
        assertEquals(1, fake.sent.size)
        assertTrue(fake.sent.single().second.contains("Já avisei a *Adega do Zé*"))
        assertEquals("SENT", db.dao().outboxMessage("reply:h1")?.state)
        assertEquals(OrderStep.HANDOFF, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertEquals(AttentionReason.HUMAN, attentionFor(chat))

        // Dentro dos 10 min do aviso o robô segue mudo, seja qual for a conversa do cliente (só o "0" volta, ver abaixo).
        for ((idx, followUp) in listOf("tem alguém aí?", "10", "Oi").withIndex()) {
            t += 1_000L
            val evId = "h-follow-$idx"
            assertNull(processor(now = { t }).process(batch(event(evId, followUp, time = t))))
            assertTrue(hasInboundEvent(evId))
            assertNull(db.dao().outboxMessage("reply:$evId"))
        }
        assertEquals(1, fake.sent.size)

        // O "0" sozinho é o único que o cliente usa para voltar ao atendimento automático (decisão do dono, 18/12/2026).
        t += 1_000L
        assertEquals(SendResult.Sent, processor(now = { t }).process(batch(event("h-zero", "0", time = t))))
        assertEquals(2, fake.sent.size)
        assertEquals(OrderStep.MAIN_MENU, RoomOrderSessionStore(db).load(chat)?.state?.step)
    }

    @Test
    fun `order sticker loop sends farewell on third`() = runBlocking<Unit> {
        var t = clock
        val first = processor(now = { t }).process(
            batch(event("st1", "💟 Figurinha", time = t, mediaKind = MediaKind.STICKER)),
        )
        assertEquals(SendResult.Sent, first)
        assertEquals(1, fake.sent.size)
        assertTrue(fake.sent[0].second.contains("não consigo ouvir áudio nem abrir foto ou figurinha"))
        assertFalse(fake.sent[0].second.contains("Já avisei a *Adega do Zé*"))
        assertFalse(bindings.get(chat)!!.paused)

        t += 1_000L
        val second = processor(now = { t }).process(
            batch(event("st2", "💟 Figurinha", time = t, mediaKind = MediaKind.STICKER)),
        )
        assertEquals(SendResult.Sent, second)
        assertEquals(2, fake.sent.size)
        assertTrue(fake.sent[1].second.contains("não consigo ouvir áudio nem abrir foto ou figurinha"))
        assertFalse(fake.sent[1].second.contains("Já avisei a *Adega do Zé*"))
        assertFalse(bindings.get(chat)!!.paused)

        t += 1_000L
        val third = processor(now = { t }).process(
            batch(event("st3", "💟 Figurinha", time = t, mediaKind = MediaKind.STICKER)),
        )
        assertEquals(SendResult.Sent, third)
        assertEquals(3, fake.sent.size)
        assertTrue(
            "Despedida do corta-loop precisa chegar ao adapter: ${fake.sent[2].second}",
            fake.sent[2].second.contains("Não consegui entender sua escolha. Já avisei a *Adega do Zé*"),
        )
        assertEquals("SENT", db.dao().outboxMessage("reply:st3")?.state)
        assertEquals(OrderStep.HANDOFF, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertEquals(AttentionReason.LOOP, attentionFor(chat))
        assertFalse(bindings.get(chat)!!.paused)

        // Depois da despedida: silêncio tanto para nova figurinha quanto para texto.
        t += 1_000L
        assertNull(
            processor(now = { t }).process(
                batch(event("st4", "💟 Figurinha", time = t, mediaKind = MediaKind.STICKER)),
            ),
        )
        t += 1_000L
        assertNull(processor(now = { t }).process(batch(event("st5-text", "Oi", time = t))))
        assertEquals(3, fake.sent.size)
    }

    @Test
    fun `order duplicate confirmation notification creates one order`() = runBlocking<Unit> {
        var t = advanceToAddressText(clock)
        // Completa o fluxo do exemplo (a) até REVIEW: endereço -> pagamento (4 dinheiro c/ troco) -> troco 100.
        for (input in listOf("Rua das Flores, 120, portão azul", "4", "100")) {
            t += 1_000L
            assertEquals(
                SendResult.Sent,
                processor(now = { t }).process(batch(event("rev-${++eventSeq}", input, time = t))),
            )
        }
        assertEquals(OrderStep.REVIEW, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertTrue(allOrders().isEmpty())

        val sentBeforeConfirm = fake.sent.size
        t += 1_000L
        val confirmEvent = event("confirm-dup-1", "1", time = t)

        val first = processor(now = { t }).process(batch(confirmEvent))
        assertEquals(SendResult.Sent, first)
        assertEquals(1, allOrders().size)
        val order = allOrders().single().order
        assertEquals(1, fake.sent.size - sentBeforeConfirm)
        assertTrue(fake.sent.last().second.contains("Pedido #${order.orderNumber} recebido, Lucas!"))
        assertEquals(OrderStep.COMPLETE, RoomOrderSessionStore(db).load(chat)?.state?.step)

        val confirmOutbox = requireNotNull(db.dao().outboxMessage("reply:confirm-dup-1"))
        assertTrue(confirmOutbox.deduplicationKey.startsWith("confirm:"))
        assertEquals("confirm:confirm-dup-1|o:${order.id}", confirmOutbox.deduplicationKey)
        assertEquals("SENT", confirmOutbox.state)
        assertEquals(1, confirmOutbox.attempts)

        // Mesma notificação de confirmação processada novamente não duplica pedido nem envio.
        val second = processor(now = { t }).process(batch(confirmEvent))
        assertNull(second)
        assertEquals(1, allOrders().size)
        assertEquals(1, fake.sent.size - sentBeforeConfirm)
        val confirmRows = db.dao().outboxMessages().filter { it.deduplicationKey.startsWith("confirm:") }
        assertEquals(1, confirmRows.size)
        assertEquals("SENT", confirmRows.single().state)
        assertEquals(1, confirmRows.single().attempts)
    }

    @Test
    fun `double 1 after payment creates no order and sends review`() = runBlocking<Unit> {
        var t = advanceToAddressText(clock)
        t += 1_000L
        assertEquals(
            SendResult.Sent,
            processor(now = { t }).process(batch(event("pay-prompt", "Rua B, 45", time = t))),
        )
        assertEquals(OrderStep.PAYMENT, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertEquals("SENT", db.dao().outboxMessage("reply:pay-prompt")?.state)

        val sentBefore = fake.sent.size
        val t1 = t + 1_000L
        val t2 = t1 + 500L
        val result = processor(now = { t2 }).process(
            batch(
                event("double-1-a", "1", time = t1),
                event("double-1-b", "1", time = t2),
            ),
        )

        assertEquals(SendResult.Sent, result)
        assertTrue(allOrders().isEmpty())
        assertEquals(1, fake.sent.size - sentBefore)
        assertTrue(fake.sent.last().second.contains("Confira seu pedido antes de confirmar"))
        assertEquals(OrderStep.REVIEW, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertEquals("SENT", db.dao().outboxMessage("reply:double-1-a")?.state)
        assertNull(db.dao().outboxMessage("reply:double-1-b"))
        assertTrue(hasInboundEvent("double-1-b"))
        assertEquals(0, bindings.get(chat)!!.invalidStreak)
    }

    @Test
    fun `price change notice cancelled by sticker never confirms unseen price`() = runBlocking<Unit> {
        var t = advanceToAddressText(clock)
        for (input in listOf("Rua B, 45", "1")) {
            t += 1_000L
            assertEquals(
                SendResult.Sent,
                processor(now = { t }).process(batch(event("stk-${++eventSeq}", input, time = t))),
            )
        }
        assertEquals(OrderStep.REVIEW, RoomOrderSessionStore(db).load(chat)?.state?.step)
        // Resumo a R$ 69,90 saiu. O dono sobe o preço (total vai a R$ 74,90).
        val catalog = RoomCatalogRepository(db)
        val heinekenVariant = catalog.snapshot().variant(SampleCatalog.VAR_HEINEKEN_FARDO_ID)!!
        assertTrue(catalog.saveVariant(heinekenVariant.copy(coldPriceCents = 6990L)))

        // "1" gera o aviso de preço novo (pendente) e uma figurinha no mesmo lote o substitui.
        val t1 = t + 1_000L
        val t2 = t1 + 500L
        processor(now = { t2 }).process(
            batch(
                event("stk-1", "1", time = t1),
                event("stk-sticker", "💟 Figurinha", time = t2, mediaKind = MediaKind.STICKER),
            ),
        )
        assertTrue(allOrders().isEmpty())
        assertFalse("o aviso de preço não saiu", fake.sent.any { it.second.contains("R$ 74,90") })

        // O "1" seguinte NÃO grava: reenvia o resumo com o preço novo e mantém o destaque de preço atualizado.
        val t3 = t2 + 1_000L
        processor(now = { t3 }).process(batch(event("stk-1-again", "1", time = t3)))
        assertTrue(allOrders().isEmpty())
        assertTrue(fake.sent.last().second.contains("R$ 74,90"))
        assertTrue(fake.sent.last().second.contains("O preço de *Heineken 350 ml (fardo c/ 12) · gelada* foi atualizado."))
        assertEquals(OrderStep.REVIEW, RoomOrderSessionStore(db).load(chat)?.state?.step)

        // Agora que o resumo com R$ 74,90 saiu, o "1" grava exatamente esse total.
        val t4 = t3 + 1_000L
        processor(now = { t4 }).process(batch(event("stk-1-final", "1", time = t4)))
        assertEquals(1, allOrders().size)
        assertEquals(7490L, allOrders().single().order.totalCents)
    }

    @Test
    fun `failed review delivery never confirms`() = runBlocking<Unit> {
        var t = advanceToAddressText(clock)
        for (input in listOf("Rua B, 45", "1")) {
            t += 1_000L
            processor(now = { t }).process(batch(event("fail-${++eventSeq}", input, time = t)))
        }
        val reviewId = "reply:fail-$eventSeq"
        assertEquals("SENT", db.dao().outboxMessage(reviewId)?.state)
        db.openHelper.writableDatabase.execSQL("UPDATE outbox SET state = 'FAILED' WHERE id = ?", arrayOf<Any>(reviewId))

        val t1 = t + 1_000L
        processor(now = { t1 }).process(batch(event("fail-1", "1", time = t1)))
        assertTrue(allOrders().isEmpty())
        assertTrue(fake.sent.last().second.contains("Confira seu pedido antes de confirmar"))

        val t2 = t1 + 1_000L
        processor(now = { t2 }).process(batch(event("fail-1-final", "1", time = t2)))
        assertEquals(1, allOrders().size)
    }

    @Test
    fun `double 1 on price change creates no order`() = runBlocking<Unit> {
        var t = advanceToAddressText(clock)
        for (input in listOf("Rua B, 45", "1")) {
            t += 1_000L
            assertEquals(
                SendResult.Sent,
                processor(now = { t }).process(batch(event("rev-price-${++eventSeq}", input, time = t))),
            )
        }
        assertEquals(OrderStep.REVIEW, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertTrue(allOrders().isEmpty())

        // Preço da Heineken gelada sobe de R$ 64,90 para R$ 69,90 (total vai de R$ 69,90 para R$ 74,90).
        val catalog = RoomCatalogRepository(db)
        val heinekenVariant = catalog.snapshot().variant(SampleCatalog.VAR_HEINEKEN_FARDO_ID)!!
        assertTrue(catalog.saveVariant(heinekenVariant.copy(coldPriceCents = 6990L)))

        val sentBefore = fake.sent.size
        val t1 = t + 1_000L
        val t2 = t1 + 500L
        val burst = processor(now = { t2 }).process(
            batch(
                event("price-1-a", "1", time = t1),
                event("price-1-b", "1", time = t2),
            ),
        )

        assertEquals(SendResult.Sent, burst)
        assertTrue(allOrders().isEmpty())
        assertEquals(1, fake.sent.size - sentBefore)
        assertTrue(fake.sent.last().second.contains("foi atualizado"))
        assertTrue(fake.sent.last().second.contains("R$ 74,90"))
        assertEquals(OrderStep.REVIEW, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertEquals("SENT", db.dao().outboxMessage("reply:price-1-a")?.state)
        assertNull(db.dao().outboxMessage("reply:price-1-b"))
        assertTrue(hasInboundEvent("price-1-b"))

        // No lote seguinte, com o aviso já SENT, "1" confirma 1 pedido com o preço novo.
        val t3 = t2 + 1_000L
        val confirmed = processor(now = { t3 }).process(batch(event("price-1-confirm", "1", time = t3)))

        assertEquals(SendResult.Sent, confirmed)
        assertEquals(1, allOrders().size)
        val created = allOrders().single()
        assertEquals(7490L, created.order.totalCents)
        assertEquals(6990L, created.items.single().unitPriceCents)
        assertEquals(OrderStep.COMPLETE, RoomOrderSessionStore(db).load(chat)?.state?.step)
        assertTrue(fake.sent.last().second.contains("Pedido #14 recebido"))
    }

    @Test
    fun `name then 1 does not confirm age`() = runBlocking<Unit> {
        val newChat = chatFor(99)
        val newClientId = "client-new-age"
        db.dao().saveClient(
            ClientEntity(
                id = newClientId,
                name = "Contato",
                phone = "",
                source = "whatsapp",
                nameConfirmed = false,
                age18ConfirmedAt = null,
                lgpdNoticeShownAt = null,
                createdAt = clock,
            ),
        )
        bindings.observe(newChat, "Contato", clock)
        assertTrue(bindings.link(newChat, newClientId))
        assertTrue(bindings.resume(newChat, 0))

        val t = clock + 1_000L
        assertEquals(
            SendResult.Sent,
            processor(now = { t }).process(
                batch(event("age-hi", "Oi", time = t), conversationId = newChat, label = "Contato"),
            ),
        )
        assertEquals(OrderStep.ASK_NAME, RoomOrderSessionStore(db).load(newChat)?.state?.step)
        assertEquals("SENT", db.dao().outboxMessage("reply:age-hi")?.state)

        val sentBefore = fake.sent.size
        val t1 = t + 1_000L
        val t2 = t1 + 500L
        val burst = processor(now = { t2 }).process(
            batch(
                event("age-name", "Lucas", time = t1),
                event("age-1", "1", time = t2),
                conversationId = newChat,
                label = "Contato",
            ),
        )

        assertEquals(SendResult.Sent, burst)
        assertEquals(1, fake.sent.size - sentBefore)
        assertTrue(fake.sent.last().second.contains("18 anos ou mais"))
        assertEquals(OrderStep.ASK_AGE_18, RoomOrderSessionStore(db).load(newChat)?.state?.step)
        assertEquals("Lucas", db.dao().client(newClientId)?.name)
        assertTrue(db.dao().client(newClientId)!!.nameConfirmed)
        assertNull(RoomCustomerRepository(db).profile(newClientId)?.age18ConfirmedAt)
        assertEquals("SENT", db.dao().outboxMessage("reply:age-name")?.state)
        assertNull(db.dao().outboxMessage("reply:age-1"))
        assertTrue(hasInboundEvent("age-1"))

        // Lote seguinte, já com a pergunta 18+ SENT, confirma maioridade normalmente.
        val t3 = t2 + 1_000L
        val confirmedAge = processor(now = { t3 }).process(
            batch(event("age-1-real", "1", time = t3), conversationId = newChat, label = "Contato"),
        )
        assertEquals(SendResult.Sent, confirmedAge)
        assertEquals(OrderStep.CATEGORY, RoomOrderSessionStore(db).load(newChat)?.state?.step)
        assertEquals(t3, RoomCustomerRepository(db).profile(newClientId)?.age18ConfirmedAt)
    }

    @Test
    fun defaultProcessorUsesOrderEngine() = runBlocking<Unit> {
        val defaultProc = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { true },
            now = { clock },
        )

        // Mesmo com o catálogo da adega no banco, sem cardápio da casa o padrão responde como casa fechada.
        val closedResult = defaultProc.process(batch(event("default-closed", "oi", time = clock - 1_000L)))
        assertEquals(SendResult.Sent, closedResult)
        assertEquals(1, fake.sent.size)
        assertTrue("Sem cardápio da casa deve responder como casa fechada: ${fake.sent.single().second}", fake.sent.single().second.startsWith("🕐 Estamos fechados agora."))

        // Com cardápio montado na casa, o processador padrão atende pela conversa do restaurante.
        val cardapio = SampleRestaurante.cardapio("marmita")
        val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
            .flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 360, 360, 1_800) } }
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to turnos })

        val result = defaultProc.process(batch(event("default-hi", "oi", time = clock)))

        assertEquals(SendResult.Sent, result)
        assertEquals(2, fake.sent.size)
        val reply = fake.sent.last().second
        assertTrue("Esperava abertura do restaurante: $reply", reply.contains("Olá, *Lucas*!"))
        assertTrue("Esperava menu do restaurante: $reply", reply.contains("*1*  🍽️ Fazer pedido"))
        assertFalse("Não pode usar o menu da adega: $reply", reply.contains("1️⃣ *Fazer pedido*"))
        assertEquals(OrderStep.MAIN_MENU, RoomOrderSessionStore(db).load(chat)?.state?.step)
    }

    companion object {
        private const val DB_NAME: String = "af3-safety.db"
    }
}
