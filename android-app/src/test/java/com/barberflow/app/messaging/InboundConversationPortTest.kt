package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.InboundEventEntity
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
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class InboundConversationPortTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private val chat = "wa:" + "a".repeat(64)
    private val clock = Instant.parse("2026-09-16T12:00:00Z").toEpochMilli()
    private val fake = FakeMessagingAdapter()

    private class FakeInboundEngine(
        private val handles: (MediaKind) -> Boolean = { false },
    ) : InboundConversationEngine {
        val turns = mutableListOf<InboundTurn>()

        override fun handlesMedia(kind: MediaKind): Boolean = handles(kind)

        override fun open(
            db: AppDatabase,
            isBlocked: suspend (conversationId: String) -> Boolean,
        ): InboundConversationCoordinator = object : InboundConversationCoordinator {
            override suspend fun process(
                turn: InboundTurn,
                preservePendingPrompt: Boolean,
            ): InboundTurnResult {
                // Same claim a real engine makes (contract in InboundConversationCoordinator).
                if (db.dao().insertEvent(InboundEventEntity(turn.eventId, turn.now)) == -1L) {
                    return InboundTurnResult(true, null, null, false)
                }
                turns += turn
                return InboundTurnResult(false, null, null, false)
            }
        }
    }

    private class RetiringInboundEngine : InboundConversationEngine {
        val turns = mutableListOf<InboundTurn>()
        val retired = mutableSetOf<String>()

        override fun handlesMedia(kind: MediaKind): Boolean = false

        override suspend fun clientRetired(db: AppDatabase, clientId: String): Boolean =
            clientId in retired

        override fun open(
            db: AppDatabase,
            isBlocked: suspend (conversationId: String) -> Boolean,
        ): InboundConversationCoordinator = object : InboundConversationCoordinator {
            override suspend fun process(
                turn: InboundTurn,
                preservePendingPrompt: Boolean,
            ): InboundTurnResult {
                // Same claim a real engine makes (contract in InboundConversationCoordinator).
                if (db.dao().insertEvent(InboundEventEntity(turn.eventId, turn.now)) == -1L) {
                    return InboundTurnResult(true, null, null, false)
                }
                turns += turn
                // Real engines persist the session with the turn's client on every turn.
                db.dao().saveConversation(
                    ConversationSessionEntity(
                        turn.conversationId, turn.clientId, "ORDER", turn.now, turn.eventId,
                    ),
                )
                if (turn.body.trim().uppercase() == "APAGAR") {
                    retired += turn.clientId
                }
                return InboundTurnResult(false, null, null, false)
            }
        }
    }

    private fun event(id: String, body: String = "oi", own: Boolean = false, time: Long = clock) =
        OperationalEvent(id, body, time, own)

    private fun processor(
        engine: InboundConversationEngine = FakeInboundEngine(),
        now: () -> Long = { clock },
    ) = OperationalMessageProcessor(db, fake, { true }, now = now, conversationEngine = engine)

    private fun hasInboundEvent(eventKey: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
        ).use { cursor -> cursor.moveToFirst() }

    private fun open() = Room.databaseBuilder(context, AppDatabase::class.java, "inbound-port-test.db").build()

    @Before fun setup() = runBlocking<Unit> {
        context.deleteDatabase("inbound-port-test.db")
        db = open()
        bindings = ConversationBindings(db)
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        db.dao().saveClient(ClientEntity("client", "Cliente", ""))
        bindings.observe(chat, "Cliente", clock)
        assertTrue(bindings.link(chat, "client"))
        assertTrue(bindings.resume(chat, 0))
    }

    @After fun teardown() {
        db.close()
        context.deleteDatabase("inbound-port-test.db")
    }

    @Test fun `engine that does not handle a media kind gets it ignored in silence`() = runBlocking<Unit> {
        val batch = OperationalBatch(
            chat,
            OperationalIdentitySource.SHORTCUT,
            "Cliente",
            listOf(
                OperationalEvent(
                    "loc",
                    "📍 Localização",
                    clock,
                    false,
                    media = true,
                    mediaKind = MediaKind.LOCATION,
                ),
            ),
        )

        val result = processor(FakeInboundEngine(handles = { false })).process(batch)

        assertNull(result)
        assertNull(db.dao().conversation(chat))
        assertTrue(hasInboundEvent("loc"))
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `engine receives text turn with phone and kind`() = runBlocking<Unit> {
        val engine = FakeInboundEngine(handles = { false })
        val batch = OperationalBatch(
            chat,
            OperationalIdentitySource.SHORTCUT,
            "Cliente",
            listOf(event("t1", "oi")),
            detectedPhone = "5534999990000",
        )

        val result = processor(engine).process(batch)

        assertNull(result)
        assertEquals(1, engine.turns.size)
        val turn = engine.turns.single()
        assertEquals("t1", turn.eventId)
        assertEquals("oi", turn.body)
        assertEquals(MediaKind.TEXT, turn.mediaKind)
        assertEquals("5534999990000", turn.detectedPhone)
        assertEquals("client", turn.clientId)
        assertEquals(chat, turn.conversationId)
        assertEquals(clock, turn.now)
        assertEquals("", db.dao().client("client")!!.phone)
    }

    @Test fun `engine that handles location receives location turn`() = runBlocking<Unit> {
        val engine = FakeInboundEngine(handles = { it == MediaKind.LOCATION })
        val locationEvent = OperationalEvent(
            "loc",
            "📍 Localização",
            clock - 1,
            false,
            media = true,
            mediaKind = MediaKind.LOCATION,
        )
        val audioEvent = OperationalEvent(
            "aud",
            "🎤 Mensagem de voz",
            clock,
            false,
            media = true,
            mediaKind = MediaKind.AUDIO,
        )
        val batch = OperationalBatch(
            chat,
            OperationalIdentitySource.SHORTCUT,
            "Cliente",
            listOf(locationEvent, audioEvent),
        )

        val result = processor(engine).process(batch)

        assertNull(result)
        assertEquals(1, engine.turns.size)
        val turn = engine.turns.single()
        assertEquals("loc", turn.eventId)
        assertEquals("📍 Localização", turn.body)
        assertEquals(MediaKind.LOCATION, turn.mediaKind)
        assertEquals("client", turn.clientId)
        assertEquals(chat, turn.conversationId)
        assertTrue(hasInboundEvent("loc"))
        assertTrue(hasInboundEvent("aud"))
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `owner media still pauses whatever the engine handles`() = runBlocking<Unit> {
        val engine = FakeInboundEngine(handles = { true })
        val ownerMedia = OperationalEvent(
            "own-img",
            "📷 Foto",
            clock,
            true,
            media = true,
            mediaKind = MediaKind.IMAGE,
        )
        val batch = OperationalBatch(
            chat,
            OperationalIdentitySource.SHORTCUT,
            "Cliente",
            listOf(ownerMedia),
        )

        val result = processor(engine).process(batch)

        assertNull(result)
        assertTrue(bindings.get(chat)!!.paused)
        assertTrue(engine.turns.isEmpty())
        assertTrue(hasInboundEvent("own-img"))
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `apagar keeps the batch and the next batch rebinds the chat to a new client`() = runBlocking<Unit> {
        val engine = RetiringInboundEngine()
        // Advance the processor clock with each batch so timestamps stay within `<= now()`.
        var currentTime = clock
        val proc = processor(engine, now = { currentTime })

        proc.process(
            OperationalBatch(
                chat,
                OperationalIdentitySource.SHORTCUT,
                "Cliente",
                listOf(event("e1", "oi", time = clock)),
            ),
        )
        assertEquals(1, engine.turns.size)
        assertEquals("client", engine.turns[0].clientId)

        currentTime = clock + 1_000
        proc.process(
            OperationalBatch(
                chat,
                OperationalIdentitySource.SHORTCUT,
                "Cliente",
                listOf(event("e2", "APAGAR", time = clock + 1_000)),
            ),
        )
        // The APAGAR batch must keep the binding on the retired client so stale checks do not roll it back.
        assertEquals("client", bindings.get(chat)!!.clientId)
        assertTrue(hasInboundEvent("e2"))

        currentTime = clock + 2_000
        proc.process(
            OperationalBatch(
                chat,
                OperationalIdentitySource.SHORTCUT,
                "Cliente",
                listOf(event("e3", "quero uma cerveja", time = clock + 2_000)),
            ),
        )
        val novo = bindings.get(chat)!!.clientId
        assertNotNull(novo)
        assertNotEquals("client", novo)
        assertEquals(3, engine.turns.size)
        assertEquals(novo, engine.turns.last().clientId)
        assertTrue(hasInboundEvent("e3"))
        // The retired client's session was replaced, not left behind to block every later batch.
        assertEquals(novo, db.dao().conversation(chat)!!.clientId)
        assertFalse(db.dao().client(novo!!)!!.nameConfirmed)
        // The processor rebinds without deleting the anonymized record.
        assertNotNull(db.dao().client("client"))
        assertFalse(bindings.get(chat)!!.paused)
    }

    @Test fun `retired client does not hand the old attention warning to the new client`() = runBlocking<Unit> {
        val engine = RetiringInboundEngine()
        var currentTime = clock
        val proc = processor(engine, now = { currentTime })
        proc.process(OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, "Cliente", listOf(event("r1", "oi", time = clock))))
        currentTime = clock + 1_000
        proc.process(OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, "Cliente", listOf(event("r2", "APAGAR", time = clock + 1_000))))
        // O aviso de atenção ficou no binding do cliente que acabou de ser apagado.
        val before = bindings.get(chat)!!
        db.dao().saveMessagingBinding(before.copy(attentionReason = "PIX_RECEIPT", attentionAt = clock + 1_500))
        assertEquals("PIX_RECEIPT", bindings.get(chat)!!.attentionReason)

        currentTime = clock + 2_000
        proc.process(OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, "Cliente", listOf(event("r3", "oi", time = clock + 2_000))))

        val after = bindings.get(chat)!!
        assertNotEquals("client", after.clientId)
        assertNull("o cliente novo nao herda o aviso do apagado", after.attentionReason)
        assertNull(after.attentionAt)
    }

    @Test fun `first contact without a client does not inherit a stale attention warning`() = runBlocking<Unit> {
        val other = "wa:" + "b".repeat(64)
        bindings.observe(other, "Outro", clock)
        db.dao().saveMessagingBinding(bindings.get(other)!!.copy(attentionReason = "MEDIA", attentionAt = clock))
        assertNull(bindings.get(other)!!.clientId)
        val engine = RetiringInboundEngine()
        val proc = processor(engine, now = { clock + 1_000 })

        proc.process(OperationalBatch(other, OperationalIdentitySource.SHORTCUT, "Outro", listOf(event("n1", "oi", time = clock + 1_000))))

        val after = bindings.get(other)!!
        assertNotNull(after.clientId)
        assertNull(after.attentionReason)
        assertNull(after.attentionAt)
    }

    @Test fun `default engine never retires the client`() = runBlocking<Unit> {
        val engine = FakeInboundEngine()
        var currentTime = clock
        val proc = processor(engine, now = { currentTime })

        proc.process(
            OperationalBatch(
                chat,
                OperationalIdentitySource.SHORTCUT,
                "Cliente",
                listOf(event("x1", "oi", time = clock)),
            ),
        )

        currentTime = clock + 1_000
        proc.process(
            OperationalBatch(
                chat,
                OperationalIdentitySource.SHORTCUT,
                "Cliente",
                listOf(event("x2", "oi", time = clock + 1_000)),
            ),
        )

        assertEquals(2, engine.turns.size)
        assertEquals("client", engine.turns[0].clientId)
        assertEquals("client", engine.turns[1].clientId)
    }
}
