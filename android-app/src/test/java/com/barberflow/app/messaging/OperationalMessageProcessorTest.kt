package com.barberflow.app.messaging

import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.contatos.preBlockId
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OperationalMessageProcessorTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private val chat = "wa:" + "a".repeat(64)
    private val clock = Instant.parse("2026-09-16T12:00:00Z").toEpochMilli()
    private val fake = FakeMessagingAdapter()
    private fun event(id: String, body: String = "oi", own: Boolean = false, time: Long = clock) = OperationalEvent(id, body, time, own)
    private fun batch(vararg events: OperationalEvent) = OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, "Cliente", events.toList())
    private fun processor(gate: suspend () -> Boolean = { true }) = OperationalMessageProcessor(db, fake, gate, now = { clock })
    private fun hasInboundEvent(eventKey: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
        ).use { cursor -> cursor.moveToFirst() }
    private fun open() = Room.databaseBuilder(context, AppDatabase::class.java, "op-proc.db").build()

    @Before fun setup() = runBlocking {
        context.deleteDatabase("op-proc.db")
        db = open()
        bindings = ConversationBindings(db)
        db.dao().saveSettings(BotSettingsEntity(paused = true)) // Simulator consent must not authorize or block real mode.
        // Loja cadastrada: sem ela o robô fica calado (regra da Fase 5).
        db.store().upsertSettings(StoreSettingsEntity(storeName = "Adega Teste"))
        db.dao().saveClient(ClientEntity("client", "Cliente", ""))
        bindings.observe(chat, "Cliente", clock)
        assertTrue(bindings.link(chat, "client"))
        assertTrue(bindings.resume(chat, 0))
    }
    @After fun teardown() { db.close(); context.deleteDatabase("op-proc.db") }

    @Test fun `pending unavailable reply survives restart without replaying booking transition`() = runBlocking {
        var time = clock
        val unavailable = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String) = SendResult.Unavailable("No current action")
        }
        val snapshot = batch(event("retry-start"))
        assertTrue(OperationalMessageProcessor(db, unavailable, { true }, { time }).process(snapshot) is SendResult.Unavailable)
        assertEquals("PENDING", db.dao().outboxMessage("reply:retry-start")!!.state)
        val session = db.dao().conversation(chat)!!
        db.close()
        db = open()
        bindings = ConversationBindings(db)
        assertNull(OperationalMessageProcessor(db, fake, { true }, { time }).process(snapshot))
        time += 1000
        assertEquals(SendResult.Sent, OperationalMessageProcessor(db, fake, { true }, { time }).process(snapshot))
        assertEquals(session, db.dao().conversation(chat))
        assertEquals(1, db.dao().outboxMessages().size)
        assertEquals(2, db.dao().outboxMessage("reply:retry-start")!!.attempts)
        assertEquals(1, fake.sent.size)
    }

    private fun clientCount(): Int =
        db.openHelper.writableDatabase.query(SimpleSQLiteQuery("SELECT COUNT(*) FROM clients")).use { c ->
            c.moveToFirst(); c.getInt(0)
        }

    @Test fun `store not registered keeps robot silent without creating a provisional client`() = runBlocking {
        val newChat = "wa:" + "e".repeat(64)
        bindings.observe(newChat, "Maria", clock - 2_000)
        db.store().upsertSettings(StoreSettingsEntity(storeName = "  "))
        val before = clientCount()
        val first = batch(event("novo-oi", time = clock - 1_000)).copy(identityHash = newChat, displayLabel = "Maria")

        processor().process(first)

        assertEquals("nenhum cliente provisório pode nascer com a loja sem cadastro", before, clientCount())
        assertNull("a conversa continua sem cliente ligado", bindings.get(newChat)?.clientId)
        assertTrue("o evento fica reivindicado", hasInboundEvent("novo-oi"))
        assertNull(db.dao().conversation(newChat))
        assertTrue(db.dao().outboxMessages().isEmpty())
        assertTrue(fake.sent.isEmpty())

        // Cadastrar a loja depois não faz o robô responder atrasado a mesma mensagem.
        db.store().upsertSettings(StoreSettingsEntity(storeName = "Adega Teste"))
        processor().process(first)
        assertTrue("mensagem antiga não ganha resposta atrasada", fake.sent.isEmpty())

        // Controle positivo: mensagem nova com a loja cadastrada é atendida normalmente.
        val second = batch(event("novo-oi-2", time = clock)).copy(identityHash = newChat, displayLabel = "Maria")
        assertEquals(SendResult.Sent, processor().process(second))
        assertEquals(before + 1, clientCount())
    }

    @Test fun `consent disabled paused unlinked and blocked never create session or send`() = runBlocking {
        val blockedChat = "wa:" + "b".repeat(64)
        bindings.observe(blockedChat, "Spam", clock - 10)
        assertTrue(bindings.block(blockedChat))
        processor { false }.process(batch(event("disabled")))
        bindings.pause(chat, now = clock)
        processor().process(batch(event("paused")))
        bindings.unlink(chat)
        processor().process(batch(event("unlinked")))
        processor().process(batch(event("blocked-msg")).copy(identityHash = blockedChat))
        assertNull(db.dao().conversation(chat))
        assertNull(db.dao().conversation(blockedChat))
        assertNull(bindings.get(blockedChat)?.clientId)
        assertTrue(db.dao().outboxMessages().isEmpty())
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `stale and future events cannot transition or send`() = runBlocking {
        processor().process(batch(event("old", time = clock - 300001)))
        processor().process(batch(event("future", time = clock + 1)))
        assertNull(db.dao().conversation(chat))
        assertTrue(fake.sent.isEmpty())
        assertEquals(SendResult.Sent, processor().process(batch(event("boundary", time = clock - 300000))))
    }

    @Test fun `duplicate delivery across concurrent instances never duplicates reply`() = runBlocking {
        coroutineScope {
            val one = async { processor().process(batch(event("once"))) }
            val two = async { processor().process(batch(event("once"))) }
            one.await(); two.await()
        }
        assertEquals(1, fake.sent.size)
        assertEquals(1, db.dao().outboxMessages().size)
    }

    @Test fun `relink before dispatch never sends old customer reply`() = runBlocking {
        db.dao().saveClient(ClientEntity("other", "Outro", ""))
        var changed = false
        val gate: suspend () -> Boolean = {
            if (!changed && !db.inTransaction() && db.dao().outboxMessages().isNotEmpty()) {
                changed = true
                bindings.unlink(chat)
                bindings.link(chat, "other")
                bindings.resume(chat, 0)
            }
            true
        }
        processor(gate).process(batch(event("old-customer")))
        assertEquals("other", bindings.get(chat)?.clientId)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:old-customer")?.state)
    }

    @Test fun `own event while disabled persists human pause`() = runBlocking {
        processor { false }.process(batch(event("disabled-own", "resposta manual", own = true)))
        assertTrue(bindings.get(chat)!!.paused)
        processor().process(batch(event("later")))
        assertTrue(fake.sent.isEmpty())
        assertNull(db.dao().conversation(chat))
    }

    @Test fun `newly revealed own event pauses even when older than inbound watermark`() = runBlocking {
        processor().process(batch(event("newer-inbound", time = clock)))
        assertEquals(1, fake.sent.size)
        processor().process(batch(event("late-own", "manual", own = true, time = clock - 1), event("newer-inbound", time = clock)))
        assertTrue(bindings.get(chat)!!.paused)
        assertEquals(1, fake.sent.size)
    }

    @Test fun `blocked conversation ignores messages and unblock resumes on next message`() = runBlocking {
        val blockedChat = "wa:" + "d".repeat(64)
        var t = clock
        fun proc() = OperationalMessageProcessor(db, fake, { true }, now = { t })
        fun send(id: String, body: String, at: Long = t) =
            OperationalBatch(blockedChat, OperationalIdentitySource.SHORTCUT, "Contato", listOf(OperationalEvent(id, body, at, false)))

        bindings.observe(blockedChat, "Contato", t - 10)
        assertTrue(bindings.block(blockedChat))
        assertNull(proc().process(send("b1", "Oi")))
        assertNull(bindings.get(blockedChat)!!.clientId)
        assertTrue(fake.sent.isEmpty())

        t += 5_000L
        assertTrue(bindings.unblock(blockedChat, t))
        // Mensagem de antes do desbloqueio continua ignorada.
        assertNull(proc().process(send("b-old", "Oi antigo", at = t - 1)))
        assertTrue(fake.sent.isEmpty())

        t += 1_000L
        assertEquals(SendResult.Sent, proc().process(send("b2", "Oi agora")))
        assertNotNull(bindings.get(blockedChat)!!.clientId)
        assertEquals(1, fake.sent.size)
        assertTrue(fake.sent.single().second.contains("nome", ignoreCase = true))
    }

    @Test fun `resume after correcting ahead clock unblocks operational quota and replies to next message`() = runBlocking {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val ahead = clock + 86_400_000L
            assertTrue(bindings.resume(chat, ahead - 10_000L))
            val aheadGen = requireNotNull(bindings.get(chat)).automationSince
            assertEquals(
                OperationalQuotaResult.ALLOWED,
                settings.claimOperationalReplyOutcome(chat, ahead, aheadGen),
            )
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, fake, { true }, now = { ahead }, settings = settings)
                    .process(batch(event("ahead-hi", "oi", time = ahead))),
            )
            assertEquals(1, fake.sent.size)

            assertTrue(bindings.resume(chat, clock))
            val afterFix = clock + 5_000L
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, fake, { true }, now = { afterFix }, settings = settings)
                    .process(batch(event("after-clock-fix", "oi", time = afterFix))),
            )
            assertEquals(2, fake.sent.size)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `reprocessing event seen while disabled never creates provisional ghost client after enabling`() = runBlocking {
        val newChat = "wa:" + "5".repeat(64)
        bindings.observe(newChat, "Visitante", clock - 10_000L)
        val clientsBefore = db.dao().clients().first().size

        val pausedEvent = event("seen-while-paused", "oi", time = clock - 1_000L)
        val pausedBatch = OperationalBatch(newChat, OperationalIdentitySource.SHORTCUT, "Visitante", listOf(pausedEvent))
        assertNull(processor { false }.process(pausedBatch))
        assertTrue(hasInboundEvent("seen-while-paused"))
        assertNull(bindings.get(newChat)!!.clientId)
        assertEquals(0L, bindings.get(newChat)!!.lastProcessedAt)

        assertNull(processor { true }.process(pausedBatch))
        assertNull("Evento já visto durante pausa não pode criar cliente provisório fantasma", bindings.get(newChat)!!.clientId)
        assertEquals(clientsBefore, db.dao().clients().first().size)
        assertTrue(fake.sent.isEmpty())

        val freshEvent = event("fresh-after-enable", "oi de novo", time = clock)
        val freshBatch = OperationalBatch(newChat, OperationalIdentitySource.SHORTCUT, "Visitante", listOf(pausedEvent, freshEvent))
        assertEquals(SendResult.Sent, processor { true }.process(freshBatch))
        assertNotNull(bindings.get(newChat)!!.clientId)
        assertEquals(1, fake.sent.size)
    }

    @Test fun `own message different from outbox pauses`() = runBlocking {
        assertEquals(SendResult.Sent, processor().process(batch(event("m1", "oi", time = clock - 2))))
        assertEquals("SENT", db.dao().outboxMessage("reply:m1")?.state)
        val repliesBefore = fake.sent.size

        val result = processor().process(
            batch(
                event("owner-msg", "Pode deixar que eu te atendo por aqui", own = true, time = clock - 1),
                event("m2", "1", time = clock),
            ),
        )

        assertNull(result)
        assertTrue(bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("owner-msg"))
        assertEquals(repliesBefore, fake.sent.size)
    }

    @Test fun `cancelled or pending outbox is not echo`() = runBlocking {
        assertNotEquals(-1L, db.dao().enqueue(OutboxEntity("cancelled-1", chat, "Texto cancelado", "cancelled-1", state = "CANCELLED")))
        assertNull(
            processor().process(
                batch(
                    event("own-cancelled", "Texto cancelado", own = true, time = clock - 1),
                    event("after-cancelled", "oi", time = clock),
                ),
            ),
        )
        assertTrue("Linha CANCELLED não pode contar como eco", bindings.get(chat)!!.paused)
        assertTrue(fake.sent.isEmpty())

        assertTrue(bindings.resume(chat, 0))
        assertNotEquals(-1L, db.dao().enqueue(OutboxEntity("pending-1", chat, "Texto pendente", "pending-1", state = "PENDING")))
        assertNull(
            processor().process(
                batch(
                    event("own-pending", "Texto pendente", own = true, time = clock - 1),
                    event("after-pending", "oi", time = clock),
                ),
            ),
        )
        assertTrue("Linha PENDING não pode contar como eco", bindings.get(chat)!!.paused)
        assertEquals("CANCELLED", db.dao().outboxMessage("pending-1")?.state)
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `robot echo while disabled does not pause`() = runBlocking {
        assertNotEquals(-1L, db.dao().enqueue(OutboxEntity("sent-before-disable", chat, "Olá! Como posso ajudar?", "sent-before-disable", state = "SENT", attempts = 1)))

        assertNull(
            processor { false }.process(
                batch(event("disabled-echo", "Olá! Como posso ajudar?", own = true, time = clock)),
            ),
        )

        assertFalse(bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("disabled-echo"))
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `owner pause records diagnostic reason`() = runBlocking {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val proc = OperationalMessageProcessor(db, fake, { true }, now = { clock }, settings = settings)
            assertEquals(SendResult.Sent, proc.process(batch(event("m1", "oi", time = clock - 2))))
            assertNull(
                proc.process(
                    batch(
                        event("owner-1", "Fala amigo, já te atendo", own = true, time = clock - 1),
                        event("m2", "1", time = clock),
                    ),
                ),
            )
            assertTrue(bindings.get(chat)!!.paused)
            assertEquals(
                "Você respondeu nesta conversa; o robô volta nela 1 hora depois da sua última mensagem (Cliente)",
                settings.lastDiagnostic,
            )
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `silence reasons recorded without noise`() = runBlocking {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            fun proc(gate: suspend () -> Boolean = { true }) =
                OperationalMessageProcessor(db, fake, gate, now = { clock }, settings = settings)

            // Relógio adiantado (acima de MAX_RETRY_DELAY_MS: sem nova tentativa, grava diagnóstico)
            assertNull(proc().process(batch(event("ahead", "oi", time = clock + 60_000L))))
            assertTrue(settings.lastDiagnostic.contains("adiantado", ignoreCase = true))
            assertTrue(settings.lastDiagnostic.endsWith("(Cliente)"))

            // Fora da janela de 5 minutos
            assertNull(proc().process(batch(event("old", "oi", time = clock - 300_001L))))
            assertTrue(settings.lastDiagnostic.contains("5 minutos"))
            assertTrue(settings.lastDiagnostic.endsWith("(Cliente)"))

            // Robô desligado
            assertNull(proc { false }.process(batch(event("off-1", "oi", time = clock - 10))))
            assertTrue(settings.lastDiagnostic.contains("Robô desligado"))
            assertTrue(settings.lastDiagnostic.endsWith("(Cliente)"))

            // Conversa pausada
            assertTrue(bindings.pause(chat, now = clock))
            val pausedEvent = event("paused-1", "oi", time = clock - 5)
            assertNull(proc().process(batch(pausedEvent)))
            assertEquals(
                "Conversa com o dono; o robô volta 1 hora depois da sua última mensagem, ou quando você devolver (Cliente)",
                settings.lastDiagnostic,
            )

            // Evento repetido já visto não deve sobrescrever o diagnóstico (sem ruído).
            settings.diagnostic("Estado anterior")
            assertNull(proc().process(batch(pausedEvent)))
            assertEquals("Estado anterior", settings.lastDiagnostic)

            // Evento repetido já visto em conversa ativa também não grava ruído.
            assertTrue(bindings.resume(chat, 0))
            val activeEvent = event("active-1", "oi", time = clock)
            assertEquals(SendResult.Sent, proc().process(batch(activeEvent)))
            settings.diagnostic("Estado ativo")
            assertNull(proc().process(batch(activeEvent)))
            assertEquals("Estado ativo", settings.lastDiagnostic)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `old own event before resume does not repause conversation when robot is globally disabled`() = runBlocking {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val ownAt1000 = Instant.parse("2026-09-16T13:00:00Z").toEpochMilli() // 10:00 America/Sao_Paulo
            val resumedAt1001 = Instant.parse("2026-09-16T13:01:00Z").toEpochMilli() // 10:01 America/Sao_Paulo
            val clientAt1002 = Instant.parse("2026-09-16T13:02:00Z").toEpochMilli() // 10:02 America/Sao_Paulo

            assertTrue(bindings.pause(chat, now = ownAt1000))
            assertTrue(bindings.resume(chat, resumedAt1001))
            assertFalse(bindings.get(chat)!!.paused)
            assertEquals(resumedAt1001, bindings.get(chat)!!.automationSince)

            val disabledProcessor = OperationalMessageProcessor(
                db = db,
                adapter = fake,
                enabled = { false },
                now = { clientAt1002 },
                settings = settings,
            )
            val result = disabledProcessor.process(
                batch(
                    event("own-1000", "Já te respondi por aqui", own = true, time = ownAt1000),
                    event("client-1002", "oi", own = false, time = clientAt1002),
                ),
            )

            assertNull(result)
            assertFalse(
                "Mensagem própria anterior ao resume com robô global desligado não pode re-pausar a conversa",
                bindings.get(chat)!!.paused,
            )
            assertTrue("Mensagem própria antiga continua registrada em inbound_events", hasInboundEvent("own-1000"))
            assertTrue(hasInboundEvent("client-1002"))
            assertTrue(fake.sent.isEmpty())
            assertEquals("Robô desligado; não respondeu (Cliente)", settings.lastDiagnostic)

            // Ao religar o robô global, a conversa segue ativa e responde à próxima mensagem do cliente.
            val clientAt1003 = clientAt1002 + 60_000L
            val enabledProcessor = OperationalMessageProcessor(
                db = db,
                adapter = fake,
                enabled = { true },
                now = { clientAt1003 },
                settings = settings,
            )
            assertEquals(
                SendResult.Sent,
                enabledProcessor.process(batch(event("client-1003", "oi", own = false, time = clientAt1003))),
            )
            assertFalse(bindings.get(chat)!!.paused)
            assertEquals(1, fake.sent.size)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test
    @Config(sdk = [26])
    fun `android 8 does not create client session or outbox and records silence reason`() = runBlocking {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val newChat = "wa:" + "6".repeat(64)
            val clientsBefore = db.dao().clients().first().size
            val incoming = OperationalBatch(
                newChat,
                OperationalIdentitySource.SHORTCUT,
                "Visitante",
                listOf(event("api26-hi", "oi")),
            )

            assertNull(
                OperationalMessageProcessor(db, fake, { true }, now = { clock }, settings = settings)
                    .process(incoming),
            )
            assertNull(bindings.get(newChat))
            assertEquals(clientsBefore, db.dao().clients().first().size)
            assertNull(db.dao().conversation(newChat))
            assertTrue(db.dao().outboxMessages().isEmpty())
            assertTrue(fake.sent.isEmpty())
            assertEquals("$UNSUPPORTED_ANDROID_ROBOT_MESSAGE (Visitante)", settings.lastDiagnostic)

            // API 27 (Android 8.1) também recusa sem criar dados.
            settings.diagnostic("Nenhum evento")
            assertNull(
                OperationalMessageProcessor(db, fake, { true }, now = { clock }, settings = settings, sdkInt = 27)
                    .process(incoming),
            )
            assertNull(bindings.get(newChat))
            assertEquals(clientsBefore, db.dao().clients().first().size)
            assertTrue(db.dao().outboxMessages().isEmpty())
            assertEquals("$UNSUPPORTED_ANDROID_ROBOT_MESSAGE (Visitante)", settings.lastDiagnostic)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `cancelled confirmation without send attempt or from another chat is not robot echo`() = runBlocking {
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity(
                    id = "never-sent-confirm",
                    conversationId = chat,
                    body = "✅ Horário confirmado",
                    deduplicationKey = "confirm:never-sent|a:a1",
                    state = "CANCELLED",
                    attempts = 0,
                ),
            ),
        )
        assertNull(
            processor().process(
                batch(
                    event("own-never-sent", "✅ Horário confirmado", own = true, time = clock - 1),
                    event("after-never-sent", "oi", time = clock),
                ),
            ),
        )
        assertTrue("Confirmação cancelada antes de qualquer tentativa de envio não conta como eco", bindings.get(chat)!!.paused)
        assertTrue(fake.sent.isEmpty())

        assertTrue(bindings.resume(chat, 0))
        val otherChat = "wa:" + "b".repeat(64)
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity(
                    id = "other-chat-confirm",
                    conversationId = otherChat,
                    body = "✅ Horário em outra conversa",
                    deduplicationKey = "confirm:other|a:a2",
                    state = "CANCELLED",
                    attempts = 1,
                ),
            ),
        )
        assertNull(
            processor().process(
                batch(
                    event("own-other-chat", "✅ Horário em outra conversa", own = true, time = clock - 1),
                    event("after-other-chat", "oi", time = clock),
                ),
            ),
        )
        assertTrue("Confirmação cancelada de outra conversa não pode contar como eco", bindings.get(chat)!!.paused)
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `100 reaction-only contacts do not consume unknown binding cap, reaction stays silent, and owner speech still pauses`() = runBlocking {
        repeat(100) { n ->
            val mediaChat = "wa:" + (n + 1).toString(16).padStart(64, '0')
            val mediaBatch = OperationalBatch(
                identityHash = mediaChat,
                identitySource = OperationalIdentitySource.SHORTCUT,
                displayLabel = "Mídia $n",
                events = listOf(
                    OperationalEvent(
                        "n6-media-$n",
                        "Reagiu com 👍 a: \"Oi\"",
                        clock,
                        own = false,
                        media = true,
                        mediaKind = MediaKind.REACTION,
                        mediaFromBodyOnly = true,
                    ),
                ),
            )
            assertNull(processor().process(mediaBatch))
            assertNull("Contato novo que só reagiu não pode ocupar vínculo desconhecido", bindings.get(mediaChat))
        }
        assertEquals(0, db.dao().unknownBindingCount())

        // 101º contato novo manda texto e precisa ser atendido normalmente.
        val freshTextChat = "wa:" + "9".repeat(64)
        val textBatch = OperationalBatch(
            identityHash = freshTextChat,
            identitySource = OperationalIdentitySource.SHORTCUT,
            displayLabel = "Cliente Novo",
            events = listOf(event("n6-text-101", "Oi", time = clock)),
        )
        assertEquals(SendResult.Sent, processor().process(textBatch))
        assertNotNull(bindings.get(freshTextChat)?.clientId)

        // Fala do dono em conversa que ainda não existe precisa criar vínculo já pausado e calar o robô.
        val ownerFirstChat = "wa:" + "8".repeat(64)
        val ownerBatch = OperationalBatch(
            identityHash = ownerFirstChat,
            identitySource = OperationalIdentitySource.SHORTCUT,
            displayLabel = "Contato Manual",
            events = listOf(event("n6-own-first", "Fala amigo, já te atendo", own = true, time = clock - 1_000L)),
        )
        assertNull(processor().process(ownerBatch))
        val pausedBinding = requireNotNull(bindings.get(ownerFirstChat))
        assertTrue("Fala do dono em conversa nova precisa pausar", pausedBinding.paused)

        val repliesBefore = fake.sent.size
        assertNull(
            processor().process(
                OperationalBatch(
                    identityHash = ownerFirstChat,
                    identitySource = OperationalIdentitySource.SHORTCUT,
                    displayLabel = "Contato Manual",
                    events = listOf(event("n6-after-own", "Oi", own = false, time = clock)),
                ),
            ),
        )
        assertEquals(repliesBefore, fake.sent.size)

        // Reação em conversa já existente é ignorada em silêncio (não responde nem dispara fluxo de mídia),
        // e ainda atualiza nome e lastSeenAt.
        val later = clock + 5_000L
        assertNull(
            OperationalMessageProcessor(db, fake, { true }, now = { later }).process(
                OperationalBatch(
                    identityHash = chat,
                    identitySource = OperationalIdentitySource.SHORTCUT,
                    displayLabel = "Cliente Renomeado",
                    events = listOf(
                        OperationalEvent(
                            "n1-existing-reaction",
                            "Reagiu com 👍 a: \"Oi\"",
                            later,
                            own = false,
                            media = true,
                            mediaKind = MediaKind.REACTION,
                            mediaFromBodyOnly = true,
                        ),
                    ),
                ),
            ),
        )
        assertEquals("Reação nunca deve gerar resposta do robô", repliesBefore, fake.sent.size)
        assertEquals("Cliente Renomeado", bindings.get(chat)!!.displayLabel)
        assertEquals(later, bindings.get(chat)!!.lastSeenAt)
    }

    @Test fun `failed order confirmation records unsent warning once while uncertain relies on uncertain outbox alert`() = runBlocking {
        seedAdegaCatalog(db)
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        fun untilReview(customerName: String): List<String> = listOf(
            // 18+, menu, categoria, produto, temperatura, quantidade (CART), fechar, bairro. Aqui o cliente chega com o
            // nome conhecido: o 2º texto cai na pergunta de 18+ como resposta inválida, como sempre caiu.
            "Oi, boa noite", customerName, "1", "1", "1", "1", "1", "1", "1", "1",
            "Rua das Flores, 120, portão azul", "4", "100",
        )
        suspend fun advanceToReview(targetChat: String, label: String, customerName: String, prefix: String) {
            untilReview(customerName).forEachIndexed { i, text ->
                val t = clock - 30_000L + i * 1_000L
                val res = OperationalMessageProcessor(
                    db = db,
                    adapter = fake,
                    enabled = { true },
                    now = { t },
                    conversationEngine = adegaRoomEngine(),
                ).process(
                    OperationalBatch(
                        targetChat,
                        OperationalIdentitySource.SHORTCUT,
                        label,
                        listOf(event("$prefix-$i", text, time = t)),
                    ),
                )
                assertEquals("Passo $i ($text) deve responder", SendResult.Sent, res)
            }
            assertEquals("REVIEW", db.dao().conversation(targetChat)?.step)
        }
        try {
            // Parte A: confirmação de pedido falha imediatamente com SendResult.Failed -> grava aviso 1 vez e cancela secundária.
            advanceToReview(chat, "Ana", "Ana", "n5-a-setup")

            val failingAdapter = object : MessagingAdapter {
                override suspend fun send(conversationId: String, body: String) =
                    SendResult.Failed("A ação de resposta expirou")
            }
            val failedBatch = batch(
                event("n5-fail-confirm", "1", time = clock - 1),
                event("n5-fail-extra", "obrigado", time = clock),
            )
            val failedResult = OperationalMessageProcessor(
                db = db,
                adapter = failingAdapter,
                enabled = { true },
                now = { clock },
                settings = settings,
                conversationEngine = adegaRoomEngine(),
            ).process(failedBatch)
            assertTrue(failedResult is SendResult.Failed)
            assertEquals(1, OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).size)
            val confirmRowA = requireNotNull(db.dao().outboxMessage("reply:n5-fail-confirm"))
            assertEquals("FAILED", confirmRowA.state)
            assertTrue(confirmRowA.deduplicationKey.startsWith(CONFIRMATION_DEDUP_PREFIX))
            assertEquals("CANCELLED", db.dao().outboxMessage("reply:n5-fail-extra")?.state)
            val expectedWarningA =
                "A resposta do pedido de Cliente já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
            assertEquals(
                listOf(DismissedConfirmationWarning(expectedWarningA, clock)),
                settings.dismissedConfirmationWarnings.map { it.copy(clientId = null) },
            )
            assertEquals(expectedWarningA, settings.lastDiagnostic)

            // Reprocessar o mesmo lote não gera segundo aviso.
            assertNull(
                OperationalMessageProcessor(
                    db = db,
                    adapter = fake,
                    enabled = { true },
                    now = { clock + 1_000L },
                    settings = settings,
                    conversationEngine = adegaRoomEngine(),
                ).process(failedBatch),
            )
            assertEquals(
                listOf(DismissedConfirmationWarning(expectedWarningA, clock)),
                settings.dismissedConfirmationWarnings.map { it.copy(clientId = null) },
            )

            // Parte B: confirmação esgotando 3 tentativas Unavailable -> só avisa na 3ª (quando vira FAILED).
            settings.clearDismissedConfirmationWarnings()
            val chatB = "wa:" + "b".repeat(64)
            db.dao().saveClient(ClientEntity("client-n5-b", "Lucas", ""))
            bindings.observe(chatB, "Lucas", clock - 60_000L)
            assertTrue(bindings.link(chatB, "client-n5-b"))
            assertTrue(bindings.resume(chatB, 0))
            advanceToReview(chatB, "Lucas", "Lucas", "n5-b-setup")

            val unavailableAdapter = object : MessagingAdapter {
                override suspend fun send(conversationId: String, body: String) =
                    SendResult.Unavailable("Sem ação de resposta compatível")
            }
            fun procBAt(at: Long) = OperationalMessageProcessor(
                db = db,
                adapter = unavailableAdapter,
                enabled = { true },
                now = { at },
                settings = settings,
                conversationEngine = adegaRoomEngine(),
            )
            val unavailBatch = OperationalBatch(
                chatB,
                OperationalIdentitySource.SHORTCUT,
                "Lucas",
                listOf(
                    event("n5-unavail-confirm", "1", time = clock - 1),
                    event("n5-unavail-extra", "obrigado", time = clock),
                ),
            )
            assertTrue(procBAt(clock).process(unavailBatch) is SendResult.Unavailable)
            assertEquals("PENDING", db.dao().outboxMessage("reply:n5-unavail-confirm")?.state)
            assertTrue("1ª tentativa ainda vai tentar de novo: não deve avisar", settings.dismissedConfirmationWarnings.isEmpty())

            assertTrue(procBAt(clock + 1_000L).process(unavailBatch) is SendResult.Unavailable)
            assertEquals("PENDING", db.dao().outboxMessage("reply:n5-unavail-confirm")?.state)
            assertTrue("2ª tentativa ainda vai tentar de novo: não deve avisar", settings.dismissedConfirmationWarnings.isEmpty())

            assertTrue(procBAt(clock + 6_000L).process(unavailBatch) is SendResult.Unavailable)
            assertEquals("FAILED", db.dao().outboxMessage("reply:n5-unavail-confirm")?.state)
            assertEquals("CANCELLED", db.dao().outboxMessage("reply:n5-unavail-extra")?.state)
            val expectedWarningB =
                "A resposta do pedido de Lucas já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
            assertEquals(
                listOf(DismissedConfirmationWarning(expectedWarningB, clock + 6_000L)),
                settings.dismissedConfirmationWarnings.map { it.copy(clientId = null) },
            )

            // Parte C: confirmação que estoura em voo fica UNCERTAIN -> cancela secundária, mas não grava aviso de "não foi enviada"
            // (o envio pode ter saído e outbox.uncertain já acende o alerta dedicado de conferência).
            settings.clearDismissedConfirmationWarnings()
            val chatC = "wa:" + "c".repeat(64)
            db.dao().saveClient(ClientEntity("client-n5-c", "Marcos", ""))
            bindings.observe(chatC, "Marcos", clock - 60_000L)
            assertTrue(bindings.link(chatC, "client-n5-c"))
            assertTrue(bindings.resume(chatC, 0))
            advanceToReview(chatC, "Marcos", "Marcos", "n5-c-setup")

            val throwingAdapter = object : MessagingAdapter {
                override suspend fun send(conversationId: String, body: String): SendResult =
                    throw IllegalStateException("falha em voo")
            }
            val uncertainBatch = OperationalBatch(
                chatC,
                OperationalIdentitySource.SHORTCUT,
                "Marcos",
                listOf(
                    event("n5-unc-confirm", "1", time = clock - 1),
                    event("n5-unc-extra", "obrigado", time = clock),
                ),
            )
            val uncResult = OperationalMessageProcessor(
                db = db,
                adapter = throwingAdapter,
                enabled = { true },
                now = { clock },
                settings = settings,
                conversationEngine = adegaRoomEngine(),
            ).process(uncertainBatch)
            assertTrue(uncResult is SendResult.Failed)
            assertEquals("UNCERTAIN", db.dao().outboxMessage("reply:n5-unc-confirm")?.state)
            assertEquals("CANCELLED", db.dao().outboxMessage("reply:n5-unc-extra")?.state)
            assertTrue(
                "UNCERTAIN pode ter saído e já tem alerta próprio em outbox.uncertain",
                settings.dismissedConfirmationWarnings.isEmpty(),
            )
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `a failed confirmation after the dismissed-notification warning for the same client keeps a single warning entry`() = runBlocking {
        seedAdegaCatalog(db)
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val script = listOf(
                "Oi, boa noite", "Ana", "1", "1", "1", "1", "1", "1", "1", "1",
                "Rua das Flores, 120, portão azul", "4", "100",
            )
            script.forEachIndexed { i, text ->
                val t = clock - 30_000L + i * 1_000L
                val res = OperationalMessageProcessor(
                    db = db,
                    adapter = fake,
                    enabled = { true },
                    now = { t },
                    conversationEngine = adegaRoomEngine(),
                ).process(batch(event("d5-setup-$i", text, time = t)))
                assertEquals("Passo $i ($text) deve responder", SendResult.Sent, res)
            }
            assertEquals("REVIEW", db.dao().conversation(chat)?.step)

            // O aviso do caminho "notificação dispensada" já foi gravado para este cliente (mesma frase).
            val warning =
                "A resposta do pedido de Cliente já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
            settings.recordDismissedConfirmationWarning(warning, clock - 5_000L)
            assertEquals(1, settings.dismissedConfirmationWarnings.size)

            val failing = object : MessagingAdapter {
                override suspend fun send(conversationId: String, body: String) = SendResult.Failed("A ação de resposta expirou")
            }
            val result = OperationalMessageProcessor(
                db = db,
                adapter = failing,
                enabled = { true },
                now = { clock },
                settings = settings,
                conversationEngine = adegaRoomEngine(),
            ).process(batch(event("d5-confirm", "1", time = clock)))
            assertTrue(result is SendResult.Failed)
            assertEquals("FAILED", db.dao().outboxMessage("reply:d5-confirm")?.state)

            // O dono não é avisado duas vezes pela mesma confirmação: continua UMA entrada (a mais recente).
            assertEquals(
                listOf(DismissedConfirmationWarning(warning, clock)),
                settings.dismissedConfirmationWarnings.map { it.copy(clientId = null) },
            )
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `chatty burst after name question was sent does not trip loop breaker and keeps real name`() = runBlocking {
        val newChat = "wa:" + "8".repeat(64)
        var t = clock
        var snapshotValid = true
        fun deferDuringPacingProc() = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { true },
            now = { t },
            replyPacing = ReplyPacing { snapshotValid = false },
            snapshotCurrent = { snapshotValid },
            conversationEngine = adegaRoomEngine(),
        )
        fun normalProc() = OperationalMessageProcessor(db, fake, { true }, now = { t }, conversationEngine = adegaRoomEngine())
        fun newBatch(vararg evs: OperationalEvent) =
            OperationalBatch(newChat, OperationalIdentitySource.SHORTCUT, "Contato Novo", evs.toList())

        val e1 = OperationalEvent("chatty-name-1", "Oi", t, own = false)
        assertEquals(SendResult.Sent, normalProc().process(newBatch(e1)))
        assertEquals("SENT", db.dao().outboxMessage("reply:chatty-name-1")?.state)
        assertEquals("ASK_NAME", db.dao().conversation(newChat)?.step)

        t += 2_000L
        val e2 = OperationalEvent("chatty-name-2", "Bom dia", t, own = false)
        snapshotValid = true
        assertNull(deferDuringPacingProc().process(newBatch(e1, e2)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:chatty-name-2")?.state)
        assertEquals(1, bindings.get(newChat)!!.invalidStreak)
        assertFalse(bindings.get(newChat)!!.paused)

        t += 500L
        val e3 = OperationalEvent("chatty-name-3", "Tudo bem?", t, own = false)
        snapshotValid = true
        assertNull(deferDuringPacingProc().process(newBatch(e1, e2, e3)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:chatty-name-2")?.state)
        assertNull(db.dao().outboxMessage("reply:chatty-name-3"))
        assertEquals(1, bindings.get(newChat)!!.invalidStreak)
        assertFalse(bindings.get(newChat)!!.paused)

        t += 500L
        val e4 = OperationalEvent("chatty-name-4", "Quero pedir cerveja", t, own = false)
        snapshotValid = true
        assertNull(deferDuringPacingProc().process(newBatch(e1, e2, e3, e4)))
        assertEquals("PENDING", db.dao().outboxMessage("reply:chatty-name-2")?.state)
        assertNull(db.dao().outboxMessage("reply:chatty-name-4"))
        assertEquals(1, bindings.get(newChat)!!.invalidStreak)
        assertFalse(bindings.get(newChat)!!.paused)

        t += 500L
        val e5 = OperationalEvent("chatty-name-5", "Gabriel", t, own = false)
        assertEquals(SendResult.Sent, normalProc().process(newBatch(e1, e2, e3, e4, e5)))
        val binding = requireNotNull(bindings.get(newChat))
        assertFalse("Rajada tagarela não pode pausar a conversa", binding.paused)
        assertEquals(0, binding.invalidStreak)
        val client = requireNotNull(db.dao().client(requireNotNull(binding.clientId)))
        assertTrue(client.nameConfirmed)
        assertEquals("Gabriel", client.name)
        assertEquals("ASK_AGE_18", db.dao().conversation(newChat)?.step)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:chatty-name-2")?.state)
        assertTrue(fake.sent.last().second.contains("Prazer, *Gabriel*!"))
    }

    @Test fun `unavailable confirmation after dismissal between gate and send records warning`() = runBlocking {
        seedAdegaCatalog(db)
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val setup = listOf(
                "Oi, boa noite", "1", "1", "1", "1", "1", "1", "1", "1",
                "Rua das Flores, 120, portão azul", "4", "100",
            )
            setup.forEachIndexed { i, text ->
                val t = clock - 30_000L + i * 1_000L
                val res = OperationalMessageProcessor(
                    db = db,
                    adapter = fake,
                    enabled = { true },
                    now = { t },
                    conversationEngine = adegaRoomEngine(),
                ).process(batch(event("b1-setup-$i", text, time = t)))
                assertEquals("Passo $i ($text) deve responder", SendResult.Sent, res)
            }
            assertEquals("REVIEW", db.dao().conversation(chat)?.step)

            var snapshotValid = true
            var dismissed = false
            val dismissedBetweenGateAndSend = object : MessagingAdapter {
                override suspend fun send(conversationId: String, body: String): SendResult {
                    // A notificação some exatamente entre o gate (OutboxDispatcher) e a entrega.
                    snapshotValid = false
                    dismissed = true
                    return SendResult.Unavailable("Notificação indisponível")
                }
            }
            val result = OperationalMessageProcessor(
                db = db,
                adapter = dismissedBetweenGateAndSend,
                enabled = { true },
                now = { clock },
                settings = settings,
                snapshotCurrent = { snapshotValid },
                notificationDismissed = { dismissed },
                conversationEngine = adegaRoomEngine(),
            ).process(batch(event("b1-confirm", "1", time = clock)))

            assertEquals(SendResult.Unavailable("Notificação indisponível"), result)
            assertEquals(1, OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).size)
            val row = requireNotNull(db.dao().outboxMessage("reply:b1-confirm"))
            assertEquals("regra de nova tentativa preservada: linha volta a PENDING", "PENDING", row.state)
            assertEquals(1, row.attempts)
            assertEquals(clock + 1_000L, row.nextAttemptAt)
            val expectedWarning =
                "A resposta do pedido de Cliente já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
            assertEquals(
                listOf(DismissedConfirmationWarning(expectedWarning, clock)),
                settings.dismissedConfirmationWarnings.map { it.copy(clientId = null) },
            )
            assertEquals(expectedWarning, settings.lastDiagnostic)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `echo of reply acknowledged with Ja conferi does not pause conversation`() = runBlocking {
        seedAdegaCatalog(db)
        val throwingAdapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult =
                throw IllegalStateException("falha em voo")
        }
        val first = OperationalMessageProcessor(db, throwingAdapter, { true }, now = { clock - 2 }, conversationEngine = adegaRoomEngine())
            .process(batch(event("b4-hi", "oi", time = clock - 2)))
        assertTrue(first is SendResult.Failed)
        val uncertainRow = requireNotNull(db.dao().outboxMessage("reply:b4-hi"))
        assertEquals("UNCERTAIN", uncertainRow.state)
        assertEquals(1, uncertainRow.attempts)

        // Dono toca "Já conferi": a linha UNCERTAIN vira FAILED mantendo attempts > 0.
        assertEquals(1, db.dao().acknowledgeUncertainOutbox())
        val failedRow = requireNotNull(db.dao().outboxMessage("reply:b4-hi"))
        assertEquals("FAILED", failedRow.state)
        assertEquals(1, failedRow.attempts)

        // Eco da própria resposta chega depois: não pode pausar a conversa como fala humana.
        val adegaProc = OperationalMessageProcessor(db, fake, { true }, now = { clock }, conversationEngine = adegaRoomEngine())
        val afterEcho = adegaProc.process(
            batch(
                event("b4-echo", failedRow.body, own = true, time = clock - 1),
                event("b4-next", "1", time = clock),
            ),
        )
        assertEquals(SendResult.Sent, afterEcho)
        assertFalse("eco de resposta marcada com Já conferi não pode pausar a conversa", bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("b4-echo"))
        assertEquals(1, fake.sent.size)
        assertEquals("MAIN_MENU", db.dao().conversation(chat)?.step)

        // Controle: linha FAILED sem nenhuma tentativa de envio (attempts == 0) não conta como eco.
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity("failed-never-tried", chat, "Texto nunca tentado", "failed-never-tried", state = "FAILED", attempts = 0),
            ),
        )
        assertNull(
            adegaProc.process(
                batch(event("b4-own-zero-attempts", "Texto nunca tentado", own = true, time = clock)),
            ),
        )
        assertTrue(bindings.get(chat)!!.paused)
    }

    // ---------- a pausa da conversa volta sozinha 1 hora depois da última fala do dono ----------

    @Test fun `owner message pauses with pausedAt and a second owner message 50 min later renews the hour`() = runBlocking {
        var t = clock
        val minute = 60_000L
        fun proc() = OperationalMessageProcessor(db, fake, { true }, now = { t })

        assertNull(proc().process(batch(event("own-1", "Já te respondo", own = true, time = t))))
        val firstPause = requireNotNull(bindings.get(chat))
        assertTrue(firstPause.paused)
        assertEquals(clock, firstPause.pausedAt)

        // 50 minutos depois: a segunda fala do dono renova a contagem de 1 hora.
        t = clock + 50 * minute
        assertNull(proc().process(batch(event("own-2", "Pode vir às 14h", own = true, time = t))))
        val renewed = requireNotNull(bindings.get(chat))
        assertTrue(renewed.paused)
        assertEquals(clock + 50 * minute, renewed.pausedAt)

        // 65 minutos depois da 1ª (15 min depois da 2ª): ainda está pausada.
        t = clock + 65 * minute
        assertNull(proc().process(batch(event("c-still-paused", "Beleza", time = t))))
        assertTrue(bindings.get(chat)!!.paused)
        assertTrue(fake.sent.isEmpty())

        // 111 minutos depois da 1ª (61 min depois da 2ª): volta sozinha e responde.
        t = clock + 111 * minute
        assertEquals(SendResult.Sent, proc().process(batch(event("c-after-renewed", "oi", time = t))))
        val resumed = requireNotNull(bindings.get(chat))
        assertFalse(resumed.paused)
        assertEquals(0L, resumed.pausedAt)
        assertEquals(1, fake.sent.size)
    }

    @Test fun `customer message 59 min after the owner stays silent and 61 min after auto-resumes with a fresh session`() = runBlocking {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            var t = clock
            val minute = 60_000L
            fun proc() = OperationalMessageProcessor(db, fake, { true }, now = { t }, settings = settings)

            // Começa uma conversa (sessão e menu) antes de o dono assumir.
            assertEquals(SendResult.Sent, proc().process(batch(event("start-hi", "oi", time = t))))
            val sessionBefore = requireNotNull(db.dao().conversation(chat))
            val repliesBefore = fake.sent.size

            // Dono fala à mão em t0.
            t += 1_000L
            val pausedAt = t
            assertNull(proc().process(batch(event("owner-takeover", "Eu te atendo por aqui", own = true, time = t))))
            assertEquals(pausedAt, bindings.get(chat)!!.pausedAt)
            assertEquals(
                "Você respondeu nesta conversa; o robô volta nela 1 hora depois da sua última mensagem (Cliente)",
                settings.lastDiagnostic,
            )

            // 59 min depois: continua em silêncio, com o texto novo.
            t = pausedAt + 59 * minute
            assertNull(proc().process(batch(event("c-59", "oi", time = t))))
            assertEquals(repliesBefore, fake.sent.size)
            assertTrue(bindings.get(chat)!!.paused)
            assertEquals(
                "Conversa com o dono; o robô volta 1 hora depois da sua última mensagem, ou quando você devolver (Cliente)",
                settings.lastDiagnostic,
            )

            // 61 min depois: retoma sozinho, zera pausedAt, reinicia a sessão e responde.
            t = pausedAt + 61 * minute
            assertEquals(SendResult.Sent, proc().process(batch(event("c-61", "oi", time = t))))
            val resumed = requireNotNull(bindings.get(chat))
            assertFalse(resumed.paused)
            assertEquals(0L, resumed.pausedAt)
            assertEquals(resumeGeneration(pausedAt), resumed.automationSince)
            assertEquals(repliesBefore + 1, fake.sent.size)
            val sessionAfter = requireNotNull(db.dao().conversation(chat))
            assertNotEquals("a sessão foi apagada e recomeçou", sessionBefore.orderKey, sessionAfter.orderKey)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `batch after expiry with messages inside the hour and after the hour answers only the one after the hour`() = runBlocking {
        var t = clock
        val minute = 60_000L
        fun proc() = OperationalMessageProcessor(db, fake, { true }, now = { t })

        assertNull(proc().process(batch(event("owner-0", "Fala amigo", own = true, time = t))))
        val pausedAt = t

        // Mensagem vista durante a hora pausada (58 min).
        t = pausedAt + 58 * minute
        val insideSeen = event("inside-seen", "1", time = t)
        assertNull(proc().process(batch(insideSeen)))
        assertTrue(fake.sent.isEmpty())

        // Em 61 min chega um lote com a vista de 58 min, uma NÃO vista de 59 min ("atendente") e uma nova de 61 min ("oi").
        // A geração nova é pausedAt + 60 min: só a mensagem de 61 min é processada, e a de dentro da hora não leva a conversa
        // para a loja nem recebe resposta.
        t = pausedAt + 61 * minute
        val insideUnseen = event("inside-unseen", "atendente", time = pausedAt + 59 * minute)
        val afterHour = event("after-hour", "oi", time = t)
        assertEquals(SendResult.Sent, proc().process(batch(insideSeen, insideUnseen, afterHour)))

        assertEquals(1, fake.sent.size)
        assertNotEquals("mensagem de dentro da hora não pode levar para a loja", "HANDOFF", db.dao().conversation(chat)?.step)
        assertNull(db.dao().outboxMessage("reply:inside-unseen"))
        assertEquals("SENT", db.dao().outboxMessage("reply:after-hour")?.state)
    }

    @Test fun `batch at 61 min containing a new owner message renews the pause instead of resuming`() = runBlocking {
        var t = clock
        val minute = 60_000L
        fun proc() = OperationalMessageProcessor(db, fake, { true }, now = { t })

        assertNull(proc().process(batch(event("own-first", "Já vejo", own = true, time = t))))
        val pausedAt = t

        t = pausedAt + 61 * minute
        assertNull(
            proc().process(
                batch(
                    event("own-new", "Pronto, confirmado!", own = true, time = t - 1_000L),
                    event("client-at-61", "oi", time = t),
                ),
            ),
        )
        val renewed = requireNotNull(bindings.get(chat))
        assertTrue("fala nova do dono no lote das 61 min renova a pausa sem retomar", renewed.paused)
        // A hora da pausa conta da fala da dona (t - 1 s), não de quando o robô a viu.
        assertEquals(t - 1_000L, renewed.pausedAt)
        assertTrue(fake.sent.isEmpty())
        assertNull(db.dao().conversation(chat))
    }

    @Test fun `blocked, client linked elsewhere, missing client and link-unlink pauses never auto-resume`() = runBlocking {
        val minute = 60_000L
        val t0 = clock
        val t61 = t0 + 61 * minute
        fun procAt(at: Long) = OperationalMessageProcessor(db, fake, { true }, now = { at })
        fun batchOf(identity: String, label: String, vararg events: OperationalEvent) =
            OperationalBatch(identity, OperationalIdentitySource.SHORTCUT, label, events.toList())

        // 1) Conversa bloqueada.
        val blockedChat = "wa:" + "b".repeat(64)
        bindings.observe(blockedChat, "Bloqueado", t0)
        assertTrue(bindings.block(blockedChat))
        assertNull(procAt(t61).process(batchOf(blockedChat, "Bloqueado", event("blk-61", "oi", time = t61))))
        assertTrue(bindings.get(blockedChat)!!.blocked)
        assertTrue(bindings.get(blockedChat)!!.paused)

        // 2) Cliente ligado a outra conversa: a pausa vira "sem hora" e nunca volta sozinha.
        val dupA = "wa:" + "c".repeat(64)
        val dupB = "wa:" + "d".repeat(64)
        db.dao().saveClient(ClientEntity("shared-exp", "Carlos", ""))
        db.dao().saveMessagingBinding(MessagingBindingEntity(dupA, "Carlos A", "shared-exp", paused = true, lastSeenAt = t0, pausedAt = t0))
        db.dao().saveMessagingBinding(MessagingBindingEntity(dupB, "Carlos B", "shared-exp", paused = false, lastSeenAt = t0))
        assertNull(procAt(t61).process(batchOf(dupA, "Carlos A", event("dup-61", "oi", time = t61))))
        assertTrue(bindings.get(dupA)!!.paused)
        assertEquals(0L, bindings.get(dupA)!!.pausedAt)

        // 3) Cliente apagado / inexistente.
        val missingChat = "wa:" + "e".repeat(64)
        db.dao().saveMessagingBinding(MessagingBindingEntity(missingChat, "Fantasma", "deleted-client", paused = true, lastSeenAt = t0, pausedAt = t0))
        assertNull(procAt(t61).process(batchOf(missingChat, "Fantasma", event("miss-61", "oi", time = t61))))
        assertTrue(bindings.get(missingChat)!!.paused)

        // 4) Pausa permanente de ligar e desligar cliente (pausedAt = 0).
        val linkedChat = "wa:" + "f".repeat(64)
        db.dao().saveClient(ClientEntity("c-link", "Pedro", ""))
        bindings.observe(linkedChat, "Pedro", t0)
        assertTrue(bindings.link(linkedChat, "c-link"))
        assertEquals(0L, bindings.get(linkedChat)!!.pausedAt)
        assertNull(procAt(t61).process(batchOf(linkedChat, "Pedro", event("link-61", "oi", time = t61))))
        assertTrue(bindings.get(linkedChat)!!.paused)

        assertTrue(bindings.unlink(linkedChat))
        assertEquals(0L, bindings.get(linkedChat)!!.pausedAt)
        assertNull(procAt(t61 + minute).process(batchOf(linkedChat, "Pedro", event("unlink-62", "oi", time = t61 + minute))))
        assertTrue(bindings.get(linkedChat)!!.paused)
        assertTrue("nenhuma das exceções pode responder", fake.sent.isEmpty())
    }

    @Test fun `rate-limit pauses record pausedAt and auto-resume after 1 hour`() = runBlocking {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            var t = clock
            val minute = 60_000L
            fun proc() = OperationalMessageProcessor(db, fake, { true }, now = { t }, settings = settings)

            // Parte A: pausa por limite de cota por conversa (checagem do processador).
            val gen = bindings.get(chat)!!.automationSince
            repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) {
                assertEquals(OperationalQuotaResult.ALLOWED, settings.claimOperationalReplyOutcome(chat, t, gen))
            }
            assertNull(proc().process(batch(event("rl-hit", "oi", time = t))))
            val quotaPaused = requireNotNull(bindings.get(chat))
            assertTrue(quotaPaused.paused)
            assertEquals(OperationalMessageProcessor.LOOP_BREAKER_LIMIT, quotaPaused.invalidStreak)
            assertEquals(t, quotaPaused.pausedAt)

            // 59 min depois: ainda pausada.
            t = clock + 59 * minute
            assertNull(proc().process(batch(event("rl-59", "oi", time = t))))
            assertTrue(bindings.get(chat)!!.paused)
            assertTrue(fake.sent.isEmpty())

            // 61 min depois: expira, sobe a geração (libera a cota) e responde normalmente.
            t = clock + 61 * minute
            assertEquals(SendResult.Sent, proc().process(batch(event("rl-61", "oi", time = t))))
            val afterQuota = requireNotNull(bindings.get(chat))
            assertFalse(afterQuota.paused)
            assertEquals(0L, afterQuota.pausedAt)
            assertEquals(0, afterQuota.invalidStreak)
            assertEquals(1, fake.sent.size)

            // Parte B: pausa por limite pelo caminho de entrega do serviço (deliverOperationalReply).
            val serviceChat = "wa:" + "1".repeat(64)
            db.dao().saveClient(ClientEntity("c-svc", "Lucas", ""))
            bindings.observe(serviceChat, "Lucas", t)
            assertTrue(bindings.link(serviceChat, "c-svc"))
            assertTrue(bindings.resume(serviceChat, t))
            val expectedSvc = requireNotNull(bindings.get(serviceChat))
            repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) {
                assertEquals(OperationalQuotaResult.ALLOWED, settings.claimOperationalReplyOutcome(serviceChat, t, expectedSvc.automationSince))
            }
            val deliverAt = t
            val deliveryResult = deliverOperationalReply(
                bindings = bindings,
                settings = settings,
                expected = expectedSvc,
                conversationId = serviceChat,
                now = { deliverAt },
                extraPermitted = { true },
                effect = { SendResult.Sent },
            )
            assertTrue(deliveryResult is SendResult.Unavailable)
            val svcPaused = requireNotNull(bindings.get(serviceChat))
            assertTrue(svcPaused.paused)
            assertEquals(OperationalMessageProcessor.LOOP_BREAKER_LIMIT, svcPaused.invalidStreak)
            assertEquals(deliverAt, svcPaused.pausedAt)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `owner speech with no binding yet sets pausedAt and the robot comes back after 1 hour`() = runBlocking {
        val freshChat = "wa:" + "9".repeat(64)
        val minute = 60_000L
        val t0 = clock
        assertNull(
            OperationalMessageProcessor(db, fake, { false }, now = { t0 }).process(
                OperationalBatch(
                    freshChat,
                    OperationalIdentitySource.SHORTCUT,
                    "Novo Contato",
                    listOf(event("fresh-own", "Já te chamo", own = true, time = t0)),
                ),
            ),
        )
        val created = requireNotNull(bindings.get(freshChat))
        assertTrue(created.paused)
        assertEquals(t0, created.pausedAt)

        // Dentro da hora o robô segue calado.
        val t30 = t0 + 30 * minute
        assertNull(
            OperationalMessageProcessor(db, fake, { true }, now = { t30 }).process(
                OperationalBatch(freshChat, OperationalIdentitySource.SHORTCUT, "Novo Contato", listOf(event("fresh-30", "oi", time = t30))),
            ),
        )
        assertTrue(bindings.get(freshChat)!!.paused)
        assertTrue(fake.sent.isEmpty())

        val t61 = t0 + 61 * minute
        assertEquals(
            SendResult.Sent,
            OperationalMessageProcessor(db, fake, { true }, now = { t61 }).process(
                OperationalBatch(freshChat, OperationalIdentitySource.SHORTCUT, "Novo Contato", listOf(event("fresh-hi", "oi", time = t61))),
            ),
        )
        val resumed = requireNotNull(bindings.get(freshChat))
        assertFalse(resumed.paused)
        assertEquals(0L, resumed.pausedAt)
        assertNotNull(resumed.clientId)
        assertEquals(1, fake.sent.size)
    }

    @Test fun `with the robot switched off an expired pause is not resumed and nothing is sent`() = runBlocking {
        var t = clock
        val minute = 60_000L
        assertNull(OperationalMessageProcessor(db, fake, { true }, now = { t }).process(batch(event("own-off", "Eu atendo", own = true, time = t))))
        val pausedAt = bindings.get(chat)!!.pausedAt
        assertEquals(clock, pausedAt)

        // 2 horas depois, com o robô DESLIGADO: a mensagem não retoma nada (a volta só vale com o robô ligado).
        t = clock + 120 * minute
        assertNull(OperationalMessageProcessor(db, fake, { false }, now = { t }).process(batch(event("off-late", "oi", time = t))))
        val still = requireNotNull(bindings.get(chat))
        assertTrue(still.paused)
        assertEquals(pausedAt, still.pausedAt)
        assertTrue(fake.sent.isEmpty())

        // Religado, a próxima mensagem retoma.
        t += minute
        assertEquals(SendResult.Sent, OperationalMessageProcessor(db, fake, { true }, now = { t }).process(batch(event("on-again", "oi", time = t))))
        assertFalse(bindings.get(chat)!!.paused)
    }

    @Test fun `owner message 35 min old that only shows up with the customer's next message still renews the hour`() = runBlocking {
        var t = clock
        val minute = 60_000L
        fun proc() = OperationalMessageProcessor(db, fake, { true }, now = { t })

        assertNull(proc().process(batch(event("own-a", "Já te respondo", own = true, time = t))))
        assertEquals(clock, bindings.get(chat)!!.pausedAt)

        // O dono respondeu de novo aos 40 min, mas o robô só vê essa fala aos 75 min, junto da mensagem nova do cliente.
        t = clock + 75 * minute
        assertNull(
            proc().process(
                batch(
                    event("own-b", "Pode vir às 14h", own = true, time = clock + 40 * minute),
                    event("c-75", "Beleza, obrigado", time = t),
                ),
            ),
        )
        assertTrue("a fala de 35 min atrás renova a pausa", bindings.get(chat)!!.paused)
        assertTrue(bindings.get(chat)!!.pausedAt >= clock + 40 * minute)
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `owner message from before a client switch does not renew a pause that has expired, the customer is answered`() = runBlocking {
        var t = clock
        val minute = 60_000L
        fun proc() = OperationalMessageProcessor(db, fake, { true }, now = { t })
        db.dao().saveClient(ClientEntity("other", "Outro", ""))

        // 0:00 o dono assume a conversa.
        assertNull(proc().process(batch(event("own-0", "Já te respondo", own = true, time = t))))
        assertEquals(clock, bindings.get(chat)!!.pausedAt)

        // 0:30 o dono troca o cliente da conversa no painel: a pausa ativa segue e a geração sobe.
        assertTrue(bindings.relink(chat, "other", clock + 30 * minute))
        val relinked = requireNotNull(bindings.get(chat))
        assertTrue(relinked.paused)
        assertEquals(clock, relinked.pausedAt)
        assertEquals(clock + 30 * minute, relinked.automationSince)

        // 1:05 o cliente escreve e chega junto uma fala do dono de 0:20 que o robô nunca viu: ela é ANTERIOR à troca
        // (geração), então não conta como fala nova; a pausa de 0:00 já venceu e o cliente tem que ser atendido.
        t = clock + 65 * minute
        assertEquals(
            SendResult.Sent,
            proc().process(
                batch(
                    event("own-20", "Fica tranquilo, já resolvo", own = true, time = clock + 20 * minute),
                    event("c-65", "oi", time = t),
                ),
            ),
        )
        val resumed = requireNotNull(bindings.get(chat))
        assertFalse(resumed.paused)
        assertEquals(0L, resumed.pausedAt)
        assertEquals("other", resumed.clientId)
        assertEquals(1, fake.sent.size)
    }

    @Test fun `customer message whose timestamp WhatsApp cut to the second right at the end of the hour is answered after the auto-resume`() = runBlocking {
        val minute = 60_000L
        // pausedAt com milissegundos (10:00:00.500); o cliente escreve às 11:00:00.800 e o WhatsApp entrega 11:00:00.000.
        val pausedAt = (clock / 1000) * 1000 + 500
        var t = pausedAt
        fun proc() = OperationalMessageProcessor(db, fake, { true }, now = { t })
        assertNull(proc().process(batch(event("own-ms", "Já te respondo", own = true, time = t))))
        assertEquals(pausedAt, bindings.get(chat)!!.pausedAt)

        // Dentro da hora: mensagem silenciada e registrada como vista; a reentrega dela depois da hora não é respondida.
        t = pausedAt + 59 * minute
        val inside = event("inside-ms", "oi", time = pausedAt + 59 * minute - 700)
        assertNull(proc().process(batch(inside)))
        assertTrue(fake.sent.isEmpty())

        t = (pausedAt / 1000) * 1000 + 60 * minute + 800 // 11:00:00.800, 300 ms depois do fim da hora
        val truncated = event("edge-ms", "oi", time = (t / 1000) * 1000)
        assertTrue("o corte do WhatsApp cai ANTES do fim exato da hora", truncated.timestamp < pausedAt + 60 * minute)
        assertEquals(SendResult.Sent, proc().process(batch(inside, truncated)))
        assertEquals(1, fake.sent.size)
        assertEquals("SENT", db.dao().outboxMessage("reply:edge-ms")?.state)
        assertNull("a mensagem de dentro da pausa não reabre", db.dao().outboxMessage("reply:inside-ms"))
        assertFalse(bindings.get(chat)!!.paused)
    }

    @Test fun `customer message stamped exactly at pausedAt plus 1 hour is answered after the auto-resume`() = runBlocking {
        val minute = 60_000L
        val pausedAt = (clock / 1000) * 1000 // como a migração grava: milissegundo zero
        var t = pausedAt
        fun proc() = OperationalMessageProcessor(db, fake, { true }, now = { t })
        assertNull(proc().process(batch(event("own-0ms", "Já te respondo", own = true, time = t))))
        t = pausedAt + 60 * minute + 300
        assertEquals(SendResult.Sent, proc().process(batch(event("edge-exact", "oi", time = pausedAt + 60 * minute))))
        assertEquals(1, fake.sent.size)
    }

    @Test fun `a shared client in the paused branch never gets an hour even when the owner spoke in that conversation`() = runBlocking {
        db.dao().saveClient(ClientEntity("shared", "Compartilhado", ""))
        val twin = "wa:" + "7".repeat(64)
        db.dao().saveMessagingBinding(MessagingBindingEntity(twin, "Gêmea", "shared", paused = false, lastSeenAt = clock))
        // A conversa em pedido da loja, ainda sem resposta, com o mesmo cliente da outra.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(chat, "Cliente", "shared", paused = false, lastSeenAt = clock, attentionReason = "HUMAN", attentionAt = clock),
        )
        db.dao().saveConversation(ConversationSessionEntity(chat, "shared", "HANDOFF", clock, "k-shared"))

        assertNull(
            OperationalMessageProcessor(db, fake, { true }, now = { clock + 1_000L })
                .process(batch(event("own-dup", "Pode vir", own = true, time = clock + 500L))),
        )
        val after = requireNotNull(bindings.get(chat))
        assertTrue(after.paused)
        assertEquals("cliente duplicado nunca expira: a fala do dono não grava hora", 0L, after.pausedAt)
    }

    // ---------- Relógio adiantado: adiantamento pequeno ganha nova tentativa (porte do Barber Flow 4b9ff24) ----------

    private fun connectedSettings() = MessagingSettings(context).apply {
        setListenerConnected(false)
        clearLocalData()
        operationalEnabled = true
        paused = false
        setListenerConnected(true)
    }

    @Test fun `small future clock skew refuses the batch, exposes futureSkewRetryAt with no diagnostic and replies after that instant`() = runBlocking {
        val settings = connectedSettings()
        try {
            settings.diagnostic("Nenhum evento")
            var nowMs = clock
            val skewed = event("skew-oi", "oi", time = clock + 800L)
            val proc = OperationalMessageProcessor(db, fake, { true }, now = { nowMs }, settings = settings)
            assertNull(proc.process(batch(skewed)))
            val expectedRetryAt = skewed.timestamp + OperationalMessageProcessor.FUTURE_SKEW_BUFFER_MS
            assertEquals(expectedRetryAt, proc.futureSkewRetryAt)
            assertEquals("Adiantamento pequeno com nova tentativa não grava diagnóstico", "Nenhum evento", settings.lastDiagnostic)
            assertEquals(0, fake.sent.size)
            assertFalse("o lote recusado não pode gastar a mensagem", hasInboundEvent("skew-oi"))

            nowMs = expectedRetryAt
            assertEquals(SendResult.Sent, proc.process(batch(skewed)))
            assertNull(proc.futureSkewRetryAt)
            assertEquals(1, fake.sent.size)
            assertTrue(hasInboundEvent("skew-oi"))

            // Fala do dono carregada, levemente no futuro: também recusa e expõe o instante, sem pausar antes da hora.
            val carriedNow = clock + 10_000L
            val carriedOwner = event("skew-carried-own", "Já respondi", own = true, time = carriedNow + 800L)
            val clientAfter = event("skew-carried-client", "menu", time = carriedNow)
            var carriedClock = carriedNow
            val carriedProc = OperationalMessageProcessor(db, fake, { true }, now = { carriedClock }, settings = settings)
            settings.diagnostic("Nenhum evento")
            assertNull(carriedProc.process(batch(clientAfter), carriedOwnEvents = listOf(carriedOwner)))
            assertEquals(carriedOwner.timestamp + OperationalMessageProcessor.FUTURE_SKEW_BUFFER_MS, carriedProc.futureSkewRetryAt)
            assertEquals("Nenhum evento", settings.lastDiagnostic)
            assertFalse(bindings.get(chat)!!.paused)

            carriedClock = requireNotNull(carriedProc.futureSkewRetryAt)
            assertNull(carriedProc.process(batch(clientAfter), carriedOwnEvents = listOf(carriedOwner)))
            assertNull(carriedProc.futureSkewRetryAt)
            assertTrue("passado o instante, a fala do dono pausa normalmente", bindings.get(chat)!!.paused)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `large future skew, the exact 5 s limit plus 1 ms, and mixed invalid timestamp expose no retry and record the diagnostic`() = runBlocking {
        val settings = connectedSettings()
        try {
            val proc60s = OperationalMessageProcessor(db, fake, { true }, now = { clock }, settings = settings)
            assertNull(proc60s.process(batch(event("skew-60s", "oi", time = clock + 60_000L))))
            assertNull(proc60s.futureSkewRetryAt)
            assertTrue(settings.lastDiagnostic.contains("adiantado", ignoreCase = true))
            assertTrue(settings.lastDiagnostic.endsWith("(Cliente)"))

            // Fronteira exata (MAX_RETRY_DELAY_MS = 5000 ms): tenta de novo; 1 ms acima: não.
            settings.diagnostic("Nenhum evento")
            val procExact = OperationalMessageProcessor(db, fake, { true }, now = { clock }, settings = settings)
            assertNull(procExact.process(batch(event("skew-5s", "oi", time = clock + OperationalEventDispatcher.MAX_RETRY_DELAY_MS))))
            assertEquals(
                clock + OperationalEventDispatcher.MAX_RETRY_DELAY_MS + OperationalMessageProcessor.FUTURE_SKEW_BUFFER_MS,
                procExact.futureSkewRetryAt,
            )
            assertEquals("Nenhum evento", settings.lastDiagnostic)

            val procOver = OperationalMessageProcessor(db, fake, { true }, now = { clock }, settings = settings)
            assertNull(procOver.process(batch(event("skew-over", "oi", time = clock + OperationalEventDispatcher.MAX_RETRY_DELAY_MS + 1L))))
            assertNull(procOver.futureSkewRetryAt)
            assertTrue(settings.lastDiagnostic.contains("adiantado", ignoreCase = true))

            // Adiantamento pequeno misturado com horário <= 0: nunca agenda nova tentativa.
            settings.diagnostic("Nenhum evento")
            val procMixed = OperationalMessageProcessor(db, fake, { true }, now = { clock }, settings = settings)
            assertNull(procMixed.process(batch(event("skew-zero", "oi", time = 0L), event("skew-small", "oi", time = clock + 800L))))
            assertNull(procMixed.futureSkewRetryAt)
            assertTrue(settings.lastDiagnostic.contains("adiantado", ignoreCase = true))
            assertEquals(0, fake.sent.size)
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `finalizeOperationalAttempt schedules the retry for futureSkewRetryAt until MAX_SKEW_RETRIES without counting a failure`() = runBlocking {
        val settings = connectedSettings()
        val prefs = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
        try {
            val skewedBatch = batch(event("fin-skew", "oi", time = clock + 800L))
            val proc = OperationalMessageProcessor(db, fake, { true }, now = { clock }, settings = settings)
            assertNull(proc.process(skewedBatch))
            val retryAt = requireNotNull(proc.futureSkewRetryAt)
            settings.diagnostic("Nenhum evento")

            // Passadas 0 e 1 (< MAX_SKEW_RETRIES): devolve a nova tentativa, sem contar falha nem gravar diagnóstico.
            for (skewAttempt in 0 until OperationalEventDispatcher.MAX_SKEW_RETRIES) {
                assertEquals(
                    RetryDirective(retryAt, skew = true),
                    finalizeOperationalAttempt(
                        result = null,
                        work = QueuedOperationalWork(skewedBatch, "k-skew", skewAttempt = skewAttempt),
                        settings = settings,
                        canRetry = { true },
                        findPendingRetryAt = { null },
                        futureSkewRetryAt = retryAt,
                        onFutureSkewExhausted = { proc.recordFutureSkewSilence(skewedBatch) },
                    ),
                )
            }
            assertEquals(0, prefs.getInt("op_failures", 0))
            assertEquals("Nenhum evento", settings.lastDiagnostic)

            // canRetry = false (notificação trocada ou robô pausado): sem nova tentativa, sem falha, sem diagnóstico.
            assertNull(
                finalizeOperationalAttempt(
                    result = null,
                    work = QueuedOperationalWork(skewedBatch, "k-skew", skewAttempt = 0),
                    settings = settings,
                    canRetry = { false },
                    findPendingRetryAt = { null },
                    futureSkewRetryAt = retryAt,
                    onFutureSkewExhausted = { proc.recordFutureSkewSilence(skewedBatch) },
                ),
            )
            assertEquals(0, prefs.getInt("op_failures", 0))
            assertEquals("Nenhum evento", settings.lastDiagnostic)

            // Esgotou (skewAttempt == MAX_SKEW_RETRIES): sem nova tentativa, grava o diagnóstico e não conta falha operacional.
            assertNull(
                finalizeOperationalAttempt(
                    result = null,
                    work = QueuedOperationalWork(skewedBatch, "k-skew", skewAttempt = OperationalEventDispatcher.MAX_SKEW_RETRIES),
                    settings = settings,
                    canRetry = { true },
                    findPendingRetryAt = { null },
                    futureSkewRetryAt = retryAt,
                    onFutureSkewExhausted = { proc.recordFutureSkewSilence(skewedBatch) },
                ),
            )
            assertEquals(0, prefs.getInt("op_failures", 0))
            assertFalse(settings.paused)
            assertTrue(settings.lastDiagnostic.contains("adiantado", ignoreCase = true))
            assertTrue(settings.lastDiagnostic.endsWith("(Cliente)"))

            // Sem o callback, finalizeOperationalAttempt grava o mesmo diagnóstico sozinho.
            settings.diagnostic("Nenhum evento")
            assertNull(
                finalizeOperationalAttempt(
                    result = null,
                    work = QueuedOperationalWork(skewedBatch, "k-skew", skewAttempt = OperationalEventDispatcher.MAX_SKEW_RETRIES),
                    settings = settings,
                    canRetry = { true },
                    findPendingRetryAt = { null },
                    futureSkewRetryAt = retryAt,
                ),
            )
            assertEquals(0, prefs.getInt("op_failures", 0))
            assertTrue(settings.lastDiagnostic.contains("adiantado", ignoreCase = true))
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    // ---------- nº8b: mensagem editada durante a espera com 0 tentativas ----------

    @Test fun `edited message during pacing rescues pending prompt with zero attempts without duplicating on replay`() = runBlocking {
        // Parte A: cliente vinculado manda "oi" e edita durante o ReplyPacing (mesmo timestamp, nova chave).
        val editTs = clock - 2_000L
        val original = event("edit-wait-orig", "oi", time = editTs)
        var snapshotValid = true
        val deferredProc = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { true },
            now = { editTs },
            replyPacing = ReplyPacing { snapshotValid = false },
            snapshotCurrent = { snapshotValid },
            conversationEngine = adegaRoomEngine(),
        )
        assertNull(deferredProc.process(batch(original)))
        val pending = requireNotNull(db.dao().outboxMessage("reply:edit-wait-orig"))
        assertEquals("PENDING", pending.state)
        assertEquals(0, pending.attempts)
        assertEquals(editTs, bindings.get(chat)?.lastProcessedAt)
        assertEquals("ASK_AGE_18", db.dao().conversation(chat)?.step)
        assertTrue(fake.sent.isEmpty())

        val edited = event("edit-wait-replaced", "oii", time = editTs)
        val editedBatch = batch(edited)
        val rescueProc = OperationalMessageProcessor(db, fake, { true }, now = { clock }, conversationEngine = adegaRoomEngine())
        assertEquals(SendResult.Sent, rescueProc.process(editedBatch))
        assertEquals("reply:edit-wait-orig", rescueProc.lastCarriedOutboxId)
        assertEquals(1, fake.sent.size)
        assertTrue(fake.sent.single().second.contains("1️⃣ *Sim, tenho 18 anos ou mais*"))
        assertEquals("SENT", db.dao().outboxMessage("reply:edit-wait-orig")?.state)
        assertNull(db.dao().outboxMessage("reply:edit-wait-replaced"))
        assertTrue(hasInboundEvent("edit-wait-replaced"))

        // Reprocessar a notificação editada não duplica a resposta.
        assertNull(OperationalMessageProcessor(db, fake, { true }, now = { clock }, conversationEngine = adegaRoomEngine()).process(editedBatch))
        assertEquals(1, fake.sent.size)

        // Parte B: cliente novo em ASK_NAME edita durante o pacing, e o resgate também sofre Defer antes do envio;
        // ao reprocessar (ex.: reconexão do ouvinte), a pergunta do nome com 0 tentativas ainda é entregue.
        val newChat = "wa:" + "e".repeat(64)
        val askTs = clock - 3_000L
        val firstAsk = OperationalEvent("edit-ask-orig", "Oi", askTs, own = false)
        fun newBatch(vararg evs: OperationalEvent) =
            OperationalBatch(newChat, OperationalIdentitySource.SHORTCUT, "Visitante", evs.toList())
        var askSnapshotValid = true
        val askDeferredProc = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { true },
            now = { askTs },
            replyPacing = ReplyPacing { askSnapshotValid = false },
            snapshotCurrent = { askSnapshotValid },
            conversationEngine = adegaRoomEngine(),
        )
        assertNull(askDeferredProc.process(newBatch(firstAsk)))
        assertEquals("ASK_NAME", db.dao().conversation(newChat)?.step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:edit-ask-orig")?.state)
        assertEquals(0, db.dao().outboxMessage("reply:edit-ask-orig")?.attempts)

        val editedAsk = OperationalEvent("edit-ask-replaced", "Oi, boa tarde", askTs, own = false)
        val editedAskBatch = newBatch(editedAsk)
        askSnapshotValid = true
        assertNull(askDeferredProc.process(editedAskBatch))
        assertEquals("PENDING", db.dao().outboxMessage("reply:edit-ask-orig")?.state)
        assertEquals(0, db.dao().outboxMessage("reply:edit-ask-orig")?.attempts)
        assertTrue(hasInboundEvent("edit-ask-replaced"))

        val sentAskProc = OperationalMessageProcessor(db, fake, { true }, now = { clock }, conversationEngine = adegaRoomEngine())
        assertEquals(SendResult.Sent, sentAskProc.process(editedAskBatch))
        assertEquals("reply:edit-ask-orig", sentAskProc.lastCarriedOutboxId)
        assertEquals("SENT", db.dao().outboxMessage("reply:edit-ask-orig")?.state)
        assertEquals(2, fake.sent.size)
        assertTrue(fake.sent.last().second.contains("qual é o seu *nome*", ignoreCase = true))

        // Depois que a pergunta do nome saiu, o nome enviado pelo cliente é confirmado normalmente.
        val nameEvent = OperationalEvent("edit-ask-name", "Lucas", clock, own = false)
        assertEquals(SendResult.Sent, OperationalMessageProcessor(db, fake, { true }, now = { clock }, conversationEngine = adegaRoomEngine()).process(newBatch(editedAsk, nameEvent)))
        val clientId = requireNotNull(bindings.get(newChat)?.clientId)
        val confirmed = requireNotNull(db.dao().client(clientId))
        assertTrue(confirmed.nameConfirmed)
        assertEquals("Lucas", confirmed.name)
    }

    @Test fun `edited message during pacing rescues pending review via Unavailable retry without confirming order`() = runBlocking {
        seedAdegaCatalog(db)
        val setup = listOf(
            "Oi, boa noite", "1", "1", "1", "1", "1", "1", "1", "1",
            "Rua das Flores, 120, portão azul",
        )
        setup.forEachIndexed { i, text ->
            val t = clock - 30_000L + i * 1_000L
            val res = OperationalMessageProcessor(
                db = db,
                adapter = fake,
                enabled = { true },
                now = { t },
                conversationEngine = adegaRoomEngine(),
            ).process(batch(event("edit-rev-setup-$i", text, time = t)))
            assertEquals("Passo $i ($text) deve responder", SendResult.Sent, res)
        }
        assertEquals("PAYMENT", db.dao().conversation(chat)?.step)
        val repliesBefore = fake.sent.size

        // Em PAYMENT, cliente escolhe "2" (Cartão na maquininha -> REVIEW), mas a resposta fica adiada no ReplyPacing (0 tentativas).
        val editTs = clock - 5L
        var nowMs = clock
        var snapshotValid = true
        val pickTwo = event("edit-rev-pick", "2", time = editTs)
        assertNull(
            OperationalMessageProcessor(
                db = db,
                adapter = fake,
                enabled = { true },
                now = { nowMs },
                replyPacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
                conversationEngine = adegaRoomEngine(),
            ).process(batch(pickTwo)),
        )
        assertEquals("REVIEW", db.dao().conversation(chat)?.step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:edit-rev-pick")?.state)
        assertEquals(0, db.dao().outboxMessage("reply:edit-rev-pick")?.attempts)
        assertTrue(OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).isEmpty())
        assertEquals(repliesBefore, fake.sent.size)

        // Cliente edita "2" para "1" no mesmo segundo: a edição não confirma o pedido, mas resgata o resumo pendente;
        // se essa tentativa der Unavailable, agenda retry e entrega o resumo depois do backoff.
        val editedBatch = batch(event("edit-rev-edited", "1", time = editTs))
        val unavailable = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String) =
                SendResult.Unavailable("Notificação indisponível")
        }
        val firstRescue = OperationalMessageProcessor(
            db = db,
            adapter = unavailable,
            enabled = { true },
            now = { nowMs },
            conversationEngine = adegaRoomEngine(),
        )
        assertTrue(firstRescue.process(editedBatch) is SendResult.Unavailable)
        assertEquals("reply:edit-rev-pick", firstRescue.lastCarriedOutboxId)
        val afterUnavail = requireNotNull(db.dao().outboxMessage("reply:edit-rev-pick"))
        assertEquals("PENDING", afterUnavail.state)
        assertEquals(1, afterUnavail.attempts)
        assertEquals(
            afterUnavail.nextAttemptAt,
            findOperationalPendingRetryAt(db, editedBatch, adegaRoomEngine(), firstRescue.lastCarriedOutboxId),
        )
        assertTrue(
            "Mensagem editada para '1' no mesmo segundo não pode confirmar pedido",
            OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).isEmpty(),
        )
        assertEquals("REVIEW", db.dao().conversation(chat)?.step)

        nowMs = afterUnavail.nextAttemptAt
        assertEquals(
            SendResult.Sent,
            OperationalMessageProcessor(
                db = db,
                adapter = fake,
                enabled = { true },
                now = { nowMs },
                conversationEngine = adegaRoomEngine(),
            ).process(editedBatch),
        )
        assertEquals("SENT", db.dao().outboxMessage("reply:edit-rev-pick")?.state)
        assertTrue(OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).isEmpty())
        assertEquals("REVIEW", db.dao().conversation(chat)?.step)
        assertEquals(repliesBefore + 1, fake.sent.size)
        assertTrue(fake.sent.last().second.contains("*Pagamento:* Cartão na maquininha"))
    }

    @Test fun `label block still silences customer after small backward clock correction when message is newer than lastProcessedAt`() = runBlocking {
        val minute = 60_000L
        val realAt1000 = clock
        val aheadAt1005 = realAt1000 + 5 * minute
        val realAt1001 = realAt1000 + minute
        fun batchWithLabel(chatId: String, label: String, vararg events: OperationalEvent) =
            OperationalBatch(chatId, OperationalIdentitySource.SHORTCUT, label, events.toList())

        // 1. Celular 5 min adiantado (10:05); cliente escreve às 10:00 reais -> grava lastSeenAt 10:05 e lastProcessedAt 10:00.
        val firstResult = OperationalMessageProcessor(db, fake, { true }, now = { aheadAt1005 })
            .process(batchWithLabel(chat, "Cliente", event("skew-blk-1", "oi", time = realAt1000)))
        assertEquals(SendResult.Sent, firstResult)
        assertEquals(1, fake.sent.size)
        val afterFirst = requireNotNull(bindings.get(chat))
        assertEquals(aheadAt1005, afterFirst.lastSeenAt)
        assertEquals(realAt1000, afterFirst.lastProcessedAt)
        assertFalse(afterFirst.blocked)

        // 2. O relógio se corrige e a dona salva o contato com um nome bloqueado.
        val markerId = preBlockId("contato-carlos-skew")
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(markerId, "Carlos Bloqueado", null, paused = true, lastSeenAt = 0L, blocked = true, pausedAt = 0L),
        )

        // 3. Cliente escreve às 10:01 (> lastProcessedAt), já com o nome bloqueado: bloqueia, mantém lastSeenAt e o robô não responde.
        val secondResult = OperationalMessageProcessor(db, fake, { true }, now = { realAt1001 })
            .process(batchWithLabel(chat, "Carlos Bloqueado", event("skew-blk-2", "1", time = realAt1001)))
        assertNull("robô não pode responder após bloqueio pelo nome com relógio atrás", secondResult)
        assertEquals(1, fake.sent.size)
        val blocked = requireNotNull(bindings.get(chat))
        assertTrue(blocked.blocked)
        assertTrue(blocked.paused)
        assertEquals(0L, blocked.pausedAt)
        assertEquals("Carlos Bloqueado", blocked.displayLabel)
        assertEquals("lastSeenAt não pode recuar", aheadAt1005, blocked.lastSeenAt)
        assertNull("marcador consumido", bindings.get(markerId))
        assertNull(db.dao().conversation(chat))
        assertNull(db.dao().outboxMessage("reply:skew-blk-2"))
        assertTrue(hasInboundEvent("skew-blk-2"))
    }
}
