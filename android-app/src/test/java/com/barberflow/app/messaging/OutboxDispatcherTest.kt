package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.conversation.OutboxDispatcher
import com.barberflow.app.data.OutboxEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Trava de envio da fila de saída, sem motor de conversa nenhum: reivindicar uma vez, nunca reenviar o que ficou
 * incerto, recuo limitado, pausa global, revogação depois de reivindicar e manutenção de dados.
 *
 * Vem de `PersistentConversationTest` (motor da barbearia, apagado na Fase 5): o [OutboxDispatcher] é da infraestrutura
 * anti-banimento e continua valendo para o robô da adega.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OutboxDispatcherTest {
    private lateinit var db: AppDatabase
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun open() = Room.databaseBuilder(context, AppDatabase::class.java, "outbox-dispatcher-test.db").build()

    @Before fun setUp() = runBlocking {
        context.deleteDatabase("outbox-dispatcher-test.db")
        db = open()
        db.dao().saveSettings(BotSettingsEntity(paused = false))
    }
    @After fun tearDown() { db.close(); context.deleteDatabase("outbox-dispatcher-test.db") }

    @Test fun `missing settings default to paused for dispatch`() = runBlocking {
        db.openHelper.writableDatabase.execSQL("DELETE FROM bot_settings")
        db.dao().enqueue(OutboxEntity("reply", "chat", "Olá", "reply"))
        val fake = FakeMessagingAdapter()
        assertNull(OutboxDispatcher(db, fake).dispatch("reply"))
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `dispatcher claims persisted reply and never sends twice`() = runBlocking {
        db.dao().enqueue(OutboxEntity("reply", "chat", "Olá", "reply"))
        val fake = FakeMessagingAdapter()
        val dispatcher = OutboxDispatcher(db, fake)
        assertEquals(SendResult.Sent, dispatcher.dispatch("reply"))
        assertNull(dispatcher.dispatch("reply"))
        assertEquals(1, fake.sent.size)
        assertEquals("SENT", db.dao().outboxMessage("reply")!!.state)
        assertEquals(1, db.dao().outboxMessage("reply")!!.attempts)
    }

    @Test fun `outbox conversation query is bounded newest first and excludes others`() = runBlocking {
        repeat(4) { db.dao().enqueue(OutboxEntity("r$it", "chat", "Olá", "r$it")) }
        db.dao().enqueue(OutboxEntity("other", "other-chat", "Olá", "other"))
        assertEquals(listOf("r3", "r2"), db.dao().outboxForConversation("chat", 2).map { it.id })
        assertTrue(db.dao().outboxForConversation("chat", -1).isEmpty())
        db.dao().cancelAllPendingOutbox()
        assertTrue(db.dao().pendingOutboxForConversation("chat").isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("other")!!.state)
    }

    @Test fun `revocation after claim cancels reply without sending`() = runBlocking {
        db.dao().enqueue(OutboxEntity("reply", "chat", "Olá", "reply"))
        var checks = 0
        val fake = FakeMessagingAdapter()
        val dispatcher = OutboxDispatcher(db, fake, pauseGate = { ++checks > 1 })
        assertNull(dispatcher.dispatch("reply"))
        assertEquals(2, checks)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage("reply")!!.state)
        assertNull(dispatcher.dispatch("reply"))
    }

    @Test fun `failed send retains reply with failed state`() = runBlocking {
        db.dao().enqueue(OutboxEntity("reply", "chat", "Olá", "reply"))
        assertTrue(OutboxDispatcher(db, FakeMessagingAdapter(fail = true)).dispatch("reply") is SendResult.Failed)
        assertEquals("FAILED", db.dao().outboxMessage("reply")!!.state)
    }

    @Test fun `proven unavailable retries with bounded backoff but not before due time`() = runBlocking {
        db.dao().enqueue(OutboxEntity("retry", "chat", "Olá", "retry"))
        var time = 1000L
        var sends = 0
        val adapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult { sends++; return SendResult.Unavailable("Sem ação") }
        }
        val dispatcher = OutboxDispatcher(db, adapter, retryUnavailable = true, now = { time })
        assertTrue(dispatcher.dispatch("retry") is SendResult.Unavailable)
        assertEquals("PENDING", db.dao().outboxMessage("retry")!!.state)
        time = 1999
        assertNull(dispatcher.dispatch("retry"))
        time = 2000
        assertTrue(dispatcher.dispatch("retry") is SendResult.Unavailable)
        time = 6999
        assertNull(dispatcher.dispatch("retry"))
        time = 7000
        assertTrue(dispatcher.dispatch("retry") is SendResult.Unavailable)
        assertEquals("FAILED", db.dao().outboxMessage("retry")!!.state)
        time = 100000
        assertNull(dispatcher.dispatch("retry"))
        assertEquals(3, sends)
    }

    @Test fun `a single row over 4000 chars goes out cut without splitting a surrogate pair and the row keeps the text that went out`() = runBlocking {
        // O emoji (par substituto) cai exatamente no ponto de corte: o corte recua para antes dele, nunca o parte ao meio.
        val oversized = "a".repeat(3998) + "😀" + "z".repeat(600)
        db.dao().enqueue(OutboxEntity("big", "chat", oversized, "big"))
        val fake = FakeMessagingAdapter()
        assertEquals(SendResult.Sent, OutboxDispatcher(db, fake).dispatch("big"))
        val delivered = fake.sent.single().second
        assertEquals("a".repeat(3998) + "…", delivered)
        assertTrue(delivered.length <= MAX_OUTBOUND_BODY_LENGTH)
        assertTrue("sem surrogate órfão", delivered.none { it.isSurrogate() })
        // O eco do robô é reconhecido pelo texto gravado na linha: tem de ser o que de fato foi entregue.
        val row = db.dao().outboxMessage("big")!!
        assertEquals("SENT", row.state)
        assertEquals(delivered, row.body)
    }

    @Test fun `a row over 4000 chars that was not delivered goes back with its full original text and is cut again on the next try`() = runBlocking {
        val oversized = "y".repeat(4500)
        db.dao().enqueue(OutboxEntity("big", "chat", oversized, "big"))
        var time = 1000L
        val received = mutableListOf<String>()
        val adapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                received += body
                return if (received.size == 1) SendResult.Unavailable("Sem ação") else SendResult.Sent
            }
        }
        val dispatcher = OutboxDispatcher(db, adapter, retryUnavailable = true, now = { time })
        assertTrue(dispatcher.dispatch("big") is SendResult.Unavailable)
        val back = db.dao().outboxMessage("big")!!
        assertEquals("PENDING", back.state)
        assertEquals("nada foi entregue: a linha volta com o texto inteiro, não com o cortado", oversized, back.body)
        time = 2000
        assertEquals(SendResult.Sent, dispatcher.dispatch("big"))
        assertEquals(listOf("y".repeat(3999) + "…", "y".repeat(3999) + "…"), received)
        assertEquals("y".repeat(3999) + "…", db.dao().outboxMessage("big")!!.body)
    }

    @Test fun `retry option cannot replay an uncertain or explicit failed send`() = runBlocking {
        for (throws in listOf(false, true)) {
            val id = "failure:$throws"
            db.dao().enqueue(OutboxEntity(id, "chat", "Olá", id))
            var sends = 0
            val adapter = object : MessagingAdapter {
                override suspend fun send(conversationId: String, body: String): SendResult {
                    sends++
                    if (throws) throw IllegalStateException("Uncertain effect")
                    return SendResult.Failed("Failed")
                }
            }
            val dispatcher = OutboxDispatcher(db, adapter, retryUnavailable = true)
            assertTrue(dispatcher.dispatch(id) is SendResult.Failed)
            assertNull(dispatcher.dispatch(id))
            assertEquals(1, sends)
            assertEquals(if (throws) "UNCERTAIN" else "FAILED", db.dao().outboxMessage(id)!!.state)
        }
    }

    @Test fun `dispatcher respects global pause even for already queued replies`() = runBlocking {
        db.dao().enqueue(OutboxEntity("reply", "chat", "Olá", "reply"))
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        val fake = FakeMessagingAdapter()
        assertNull(OutboxDispatcher(db, fake).dispatch("reply"))
        assertTrue(fake.sent.isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply")!!.state)
    }

    @Test fun `uncertain send remains claimed and cannot be replayed after restart`() = runBlocking {
        db.dao().enqueue(OutboxEntity("reply", "chat", "Olá", "reply"))
        val throwing = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult = throw IllegalStateException("connection lost")
        }
        OutboxDispatcher(db, throwing).dispatch("reply")
        assertEquals("UNCERTAIN", db.dao().outboxMessage("reply")!!.state)
        db.close()
        db = open()
        val fake = FakeMessagingAdapter()
        assertNull(OutboxDispatcher(db, fake).dispatch("reply"))
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `defer gate after claim unclaims outbox back to pending with same attempts without sending`() = runBlocking {
        db.dao().enqueue(OutboxEntity("confirm-defer", "chat", "Horário confirmado", "confirm:defer", state = "PENDING", attempts = 1))
        var deferChecks = 0
        val fake = FakeMessagingAdapter()
        val deferredDispatcher = OutboxDispatcher(
            db = db,
            adapter = fake,
            pauseGate = { false },
            deferGate = { ++deferChecks > 1 },
        )
        assertNull(deferredDispatcher.dispatch("confirm-defer"))
        assertEquals(2, deferChecks)
        assertTrue(fake.sent.isEmpty())
        val afterUnclaim = requireNotNull(db.dao().outboxMessage("confirm-defer"))
        assertEquals("PENDING", afterUnclaim.state)
        assertEquals(1, afterUnclaim.attempts)

        val readyDispatcher = OutboxDispatcher(db = db, adapter = fake, pauseGate = { false }, deferGate = { false })
        assertEquals(SendResult.Sent, readyDispatcher.dispatch("confirm-defer"))
        assertEquals(1, fake.sent.size)
        val afterSend = requireNotNull(db.dao().outboxMessage("confirm-defer"))
        assertEquals("SENT", afterSend.state)
        assertEquals(2, afterSend.attempts)
    }

    @Test fun `acknowledgeUncertainOutbox marks uncertain as failed without touching other states or resending`() = runBlocking {
        db.dao().enqueue(OutboxEntity("u1", "chat", "Msg 1", "confirm:u1", state = "UNCERTAIN", attempts = 1))
        db.dao().enqueue(OutboxEntity("u2", "chat", "Msg 2", "reply:u2", state = "UNCERTAIN", attempts = 2))
        db.dao().enqueue(OutboxEntity("p1", "chat", "Msg 3", "reply:p1", state = "PENDING", attempts = 0))
        db.dao().enqueue(OutboxEntity("s1", "chat", "Msg 4", "reply:s1", state = "SENT", attempts = 1))
        db.dao().enqueue(OutboxEntity("f1", "chat", "Msg 5", "reply:f1", state = "FAILED", attempts = 3))
        db.dao().enqueue(OutboxEntity("c1", "chat", "Msg 6", "reply:c1", state = "CANCELLED", attempts = 0))

        assertEquals(2, db.dao().acknowledgeUncertainOutbox())
        assertEquals("FAILED", db.dao().outboxMessage("u1")?.state)
        assertEquals("FAILED", db.dao().outboxMessage("u2")?.state)
        assertEquals("PENDING", db.dao().outboxMessage("p1")?.state)
        assertEquals("SENT", db.dao().outboxMessage("s1")?.state)
        assertEquals("FAILED", db.dao().outboxMessage("f1")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("c1")?.state)

        // Nunca reenvia item conferido.
        val fake = FakeMessagingAdapter()
        assertNull(OutboxDispatcher(db, fake, pauseGate = { false }).dispatch("u1"))
        assertNull(OutboxDispatcher(db, fake, pauseGate = { false }).dispatch("u2"))
        assertTrue(fake.sent.isEmpty())
    }

    @Test(timeout = 30_000) fun `dispatcher defers and unclaims without sending while data maintenance is active`() = runBlocking {
        withTimeout(10_000) {
            db.dao().enqueue(OutboxEntity("maint-before", "chat", "Horário confirmado", "confirm:maint-before|a:a1"))
            db.dao().enqueue(OutboxEntity("maint-after-claim", "chat", "Horário confirmado", "confirm:maint-after-claim|a:a2"))
            val fake = FakeMessagingAdapter()

            // 1) Manutenção já ativa antes do dispatch: não reivindica nem envia.
            val entered1 = CompletableDeferred<Unit>()
            val release1 = CompletableDeferred<Unit>()
            val maint1 = async(Dispatchers.IO) {
                DataMaintenanceLock.withMaintenance {
                    entered1.complete(Unit)
                    release1.await()
                }
            }
            try {
                entered1.await()
                assertTrue(DataMaintenanceLock.isMaintenanceActive)
                assertNull(OutboxDispatcher(db, fake, pauseGate = { false }).dispatch("maint-before"))
                assertTrue(fake.sent.isEmpty())
                val row1 = requireNotNull(db.dao().outboxMessage("maint-before"))
                assertEquals("PENDING", row1.state)
                assertEquals(0, row1.attempts)
            } finally {
                release1.complete(Unit)
                maint1.await()
            }

            // 2) Manutenção fica ativa após claimOutbox: desfaz claim (unclaim) e não envia.
            val release2 = CompletableDeferred<Unit>()
            var maint2: kotlinx.coroutines.Deferred<Unit>? = null
            var checks = 0
            try {
                val dispatcher = OutboxDispatcher(
                    db = db,
                    adapter = fake,
                    pauseGate = { false },
                    deferGate = {
                        if (++checks == 2) {
                            val started = CompletableDeferred<Unit>()
                            maint2 = async(Dispatchers.IO) {
                                DataMaintenanceLock.withMaintenance {
                                    started.complete(Unit)
                                    release2.await()
                                }
                            }
                            started.await()
                        }
                        false
                    },
                )
                assertNull(dispatcher.dispatch("maint-after-claim"))
                assertEquals(2, checks)
                assertTrue(fake.sent.isEmpty())
                val row2 = requireNotNull(db.dao().outboxMessage("maint-after-claim"))
                assertEquals("PENDING", row2.state)
                assertEquals(0, row2.attempts)
            } finally {
                release2.complete(Unit)
                maint2?.await()
            }
        }
    }

    @Test fun `cancellation after Sent still records SENT`() = runBlocking {
        db.dao().enqueue(OutboxEntity("cancel-sent", "chat", "Olá", "cancel-sent"))
        lateinit var dispatchJob: Job
        val cancellingAdapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult {
                // O serviço é cancelado logo depois que o envio já saiu, antes de gravar SENT.
                dispatchJob.cancel()
                return SendResult.Sent
            }
        }
        dispatchJob = launch(start = CoroutineStart.LAZY) {
            OutboxDispatcher(db, cancellingAdapter, pauseGate = { false }).dispatch("cancel-sent")
        }
        dispatchJob.start()
        dispatchJob.join()
        assertEquals("SENT", db.dao().outboxMessage("cancel-sent")?.state)
    }
}
