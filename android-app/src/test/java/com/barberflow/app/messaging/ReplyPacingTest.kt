package com.barberflow.app.messaging

import com.barberflow.app.adega.data.StoreSettingsEntity
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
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
import java.time.Instant
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [OperationalPendingIntentShadow::class])
class ReplyPacingTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var settings: MessagingSettings
    private val chat = "wa:" + "9".repeat(64)
    private val clock = Instant.parse("2026-09-16T12:00:00Z").toEpochMilli()
    private lateinit var fake: FakeMessagingAdapter

    private fun event(id: String, body: String = "oi", own: Boolean = false, time: Long = clock) =
        OperationalEvent(id, body, time, own)

    private fun batch(vararg events: OperationalEvent, conversationId: String = chat) =
        OperationalBatch(conversationId, OperationalIdentitySource.SHORTCUT, "Cliente", events.toList())

    @Before
    fun setUp() = runBlocking {
        settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        bindings = ConversationBindings(db)
        fake = FakeMessagingAdapter()
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        // Loja cadastrada: sem ela o robô fica calado (regra da Fase 5).
        db.store().upsertSettings(StoreSettingsEntity(storeName = "Adega Teste"))
        db.dao().saveClient(ClientEntity("client", "Cliente", ""))
        bindings.observe(chat, "Cliente", clock)
        assertTrue(bindings.link(chat, "client"))
        assertTrue(bindings.resume(chat, 0))
    }

    @After
    fun tearDown() {
        settings.setListenerConnected(false)
        settings.clearLocalData()
        db.close()
    }

    @Test
    fun `default delay sampler stays within 2_5s to 6s uniformly across seeded draws`() = runBlocking {
        val seeded = Random(20261216L)
        val samples = LongArray(10_000) { ReplyPacing.nextDelayMs(seeded) }
        assertTrue(
            "Todos os valores sorteados devem ficar entre 2,5 s e 6 s",
            samples.all { it in ReplyPacing.MIN_DELAY_MS..ReplyPacing.MAX_DELAY_MS },
        )
        assertTrue("Distribuição deve alcançar perto do piso (2,5 s)", samples.min() <= 2_550L)
        assertTrue("Distribuição deve alcançar perto do teto (6 s)", samples.max() >= 5_950L)
        assertTrue("Distribuição deve variar de verdade entre envios", samples.distinct().size > 1_000)
        val average = samples.average()
        assertTrue("Média uniforme esperada perto de 4250 ms; veio $average", average in 4_150.0..4_350.0)

        val slept = mutableListOf<Long>()
        val pacing = ReplyPacing.random(random = Random(42L), sleeper = { ms -> slept += ms })
        repeat(20) { pacing.beforeSend() }
        assertEquals(20, slept.size)
        assertTrue(slept.all { it in 2_500L..6_000L })
        slept.clear(); repeat(200) { pacing.beforeSend(podeContinuar = true) }
        assertTrue("resposta em vários balões espera de 5 a 6 s", slept.all { it in 5_000L..6_000L })
    }

    @Test
    fun `pacing is called once per send outside database transaction and before outbox claim`() = runBlocking {
        var calls = 0
        var sawTransaction = true
        var stateDuringWait: String? = null
        var attemptsDuringWait = -1
        var sentCountDuringWait = -1

        val pacing = ReplyPacing {
            calls++
            sawTransaction = db.inTransaction()
            val row = db.dao().outboxMessage("reply:pace-1")
            stateDuringWait = row?.state
            attemptsDuringWait = row?.attempts ?: -1
            sentCountDuringWait = fake.sent.size
        }

        val processor = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { settings.operationalEnabled && !settings.paused },
            now = { clock },
            settings = settings,
            replyPacing = pacing,
        )

        assertEquals(SendResult.Sent, processor.process(batch(event("pace-1", "oi"))))
        assertEquals(1, calls)
        assertFalse("A espera precisa rodar fora de transação de banco", sawTransaction)
        assertEquals("PENDING", stateDuringWait)
        assertEquals(0, attemptsDuringWait)
        assertEquals(0, sentCountDuringWait)
        assertEquals(1, fake.sent.size)
        assertEquals("SENT", db.dao().outboxMessage("reply:pace-1")?.state)

        // Evento duplicado (sem envio) não deve chamar a espera.
        assertNull(processor.process(batch(event("pace-1", "oi"))))
        assertEquals(1, calls)
        assertEquals(1, fake.sent.size)
    }

    @Test
    fun `pausing robot during pacing prevents sending and never leaves uncertain outbox`() = runBlocking {
        var pacingCalls = 0
        val processor = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { settings.operationalEnabled && !settings.paused },
            now = { clock },
            settings = settings,
            replyPacing = ReplyPacing {
                pacingCalls++
                settings.paused = true
            },
        )

        assertNull(processor.process(batch(event("pause-during-wait", "oi"))))
        assertEquals(1, pacingCalls)
        assertTrue("Nada pode ser enviado se o robô foi pausado durante a espera", fake.sent.isEmpty())
        val row = requireNotNull(db.dao().outboxMessage("reply:pause-during-wait"))
        assertEquals("CANCELLED", row.state)
        assertEquals(0, row.attempts)
    }

    @Test
    fun `blocking conversation or operator taking over during pacing prevents sending`() = runBlocking {
        // 1) Bloqueio da conversa durante a espera.
        var blockPacingCalls = 0
        val blockProcessor = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { settings.operationalEnabled && !settings.paused },
            now = { clock },
            settings = settings,
            replyPacing = ReplyPacing {
                blockPacingCalls++
                assertTrue(bindings.block(chat))
            },
        )

        assertNull(blockProcessor.process(batch(event("block-during-wait", "oi"))))
        assertEquals(1, blockPacingCalls)
        assertTrue("Nada pode ser enviado se a conversa foi bloqueada durante a espera", fake.sent.isEmpty())
        assertTrue(bindings.get(chat)!!.blocked)
        val blockedRow = requireNotNull(db.dao().outboxMessage("reply:block-during-wait"))
        assertEquals("CANCELLED", blockedRow.state)
        assertEquals(0, blockedRow.attempts)

        // 2) Operador assumindo atendimento (HUMAN) durante a espera.
        val humanChat = "wa:" + "8".repeat(64)
        db.dao().saveClient(ClientEntity("client-human", "Outro Cliente", ""))
        bindings.observe(humanChat, "Outro Cliente", clock)
        assertTrue(bindings.link(humanChat, "client-human"))
        assertTrue(bindings.resume(humanChat, 0))

        var humanPacingCalls = 0
        val humanProcessor = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { settings.operationalEnabled && !settings.paused },
            now = { clock },
            settings = settings,
            replyPacing = ReplyPacing {
                humanPacingCalls++
                val current = requireNotNull(db.dao().conversation(humanChat))
                db.dao().saveConversation(current.copy(step = "HUMAN"))
            },
        )

        assertNull(humanProcessor.process(batch(event("human-during-wait", "oi"), conversationId = humanChat)))
        assertEquals(1, humanPacingCalls)
        assertTrue("Nada pode ser enviado se o operador assumiu (HUMAN) durante a espera", fake.sent.isEmpty())
        val humanRow = requireNotNull(db.dao().outboxMessage("reply:human-during-wait"))
        assertEquals("CANCELLED", humanRow.state)
        assertEquals(0, humanRow.attempts)
    }

}
