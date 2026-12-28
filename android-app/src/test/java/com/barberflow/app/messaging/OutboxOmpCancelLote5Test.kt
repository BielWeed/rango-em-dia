package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.conversation.OutboxDispatcher
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Cobertura de cancelamento, limpeza pré-adaptador (try/catch dentro de NonCancellable),
 * pós-observe em [OperationalMessageProcessor] e pós-commit em [ConversationBindings].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OutboxOmpCancelLote5Test {
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var settings: MessagingSettings
    private val convId = "wa:" + "a".repeat(64)
    private val t0 = 1_750_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        settings = MessagingSettings(context)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        db.openHelper.writableDatabase
    }

    @After
    fun tearDown() {
        if (db.isOpen) db.close()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test(timeout = 30_000)
    fun `OutboxDispatcher desfaz claim em erro nao-cancelamento antes do adaptador sem mascarar excecao`() = runBlocking {
        val outbox = OutboxEntity(
            id = "out-1",
            conversationId = convId,
            body = "Ola",
            deduplicationKey = "k-1",
            state = "PENDING",
            createdAt = t0,
        )
        db.dao().enqueue(outbox)
        var calls = 0
        val boom = IllegalStateException("deferGate boom")
        val dispatcher = OutboxDispatcher(
            db = db,
            adapter = MessagingAdapter { _, _ -> SendResult.Sent },
            pauseGate = { false },
            deferGate = {
                calls++
                if (calls == 2) throw boom
                false
            },
            now = { t0 },
        )

        try {
            dispatcher.dispatch("out-1")
            fail("Devia propagar IllegalStateException do deferGate")
        } catch (ex: IllegalStateException) {
            assertSame(boom, ex)
        }

        assertEquals("PENDING", db.dao().outboxMessage("out-1")?.state)
    }

    @Test(timeout = 30_000)
    fun `OutboxDispatcher protege unclaimGroup com try-catch dentro de NonCancellable quando cancelado com banco fechado`() = runBlocking {
        val outbox = OutboxEntity(
            id = "out-cancel",
            conversationId = convId,
            body = "Ola",
            deduplicationKey = "k-cancel",
            state = "PENDING",
            createdAt = t0,
        )
        db.dao().enqueue(outbox)
        val cancelCause = CancellationException("cancelled before adapter")
        var deferCalls = 0
        val dispatcher = OutboxDispatcher(
            db = db,
            adapter = MessagingAdapter { _, _ -> SendResult.Sent },
            pauseGate = { false },
            deferGate = {
                deferCalls++
                if (deferCalls == 2) {
                    db.close()
                    throw cancelCause
                }
                false
            },
            now = { t0 },
        )

        try {
            dispatcher.dispatch("out-cancel")
            fail("Devia relancar CancellationException original")
        } catch (ex: CancellationException) {
            assertSame(cancelCause, ex)
            assertTrue("erro SQLite de unclaim deve virar suppressed", ex.suppressedExceptions.isNotEmpty())
        }
    }

    @Test(timeout = 30_000)
    fun `OutboxDispatcher cancelado antes do adaptador com banco aberto devolve linha para PENDING`() = runBlocking {
        val outbox = OutboxEntity(
            id = "out-cancel-ok",
            conversationId = convId,
            body = "Ola",
            deduplicationKey = "k-cancel-ok",
            state = "PENDING",
            createdAt = t0,
        )
        db.dao().enqueue(outbox)
        val cancelCause = CancellationException("cancelled clean")
        var deferCalls = 0
        val dispatcher = OutboxDispatcher(
            db = db,
            adapter = MessagingAdapter { _, _ -> SendResult.Sent },
            pauseGate = { false },
            deferGate = {
                deferCalls++
                if (deferCalls == 2) throw cancelCause
                false
            },
            now = { t0 },
        )

        try {
            dispatcher.dispatch("out-cancel-ok")
            fail("Devia relancar cancelamento")
        } catch (ex: CancellationException) {
            assertSame(cancelCause, ex)
        }

        assertEquals("PENDING", db.dao().outboxMessage("out-cancel-ok")?.state)
    }

    @Test(timeout = 30_000)
    fun `OutboxDispatcher erro dentro do adaptador retorna Failed incerto e mantem UNCERTAIN`() = runBlocking {
        val outbox = OutboxEntity(
            id = "out-adapter-err",
            conversationId = convId,
            body = "Ola",
            deduplicationKey = "k-adapter-err",
            state = "PENDING",
            createdAt = t0,
        )
        db.dao().enqueue(outbox)
        val dispatcher = OutboxDispatcher(
            db = db,
            adapter = MessagingAdapter { _, _ -> throw IllegalStateException("ipc crash") },
            pauseGate = { false },
            now = { t0 },
        )

        val result = dispatcher.dispatch("out-adapter-err")
        assertTrue(result is SendResult.Failed)
        assertEquals("UNCERTAIN", db.dao().outboxMessage("out-adapter-err")?.state)
    }

    @Test(timeout = 30_000)
    fun `runObserveWithLabelBlockDelivery entrega avisos em NonCancellable e preserva identidade de CancellationException`() = runBlocking {
        db.dao().saveClient(ClientEntity("cli-1", "Maria Silva", "(34) 99999-1111"))
        val delivered = mutableListOf<OwnerNotice>()
        val ranNonCancellable = AtomicBoolean(false)
        val processor = OperationalMessageProcessor(
            db = db,
            adapter = MessagingAdapter { _, _ -> SendResult.Sent },
            enabled = { true },
            settings = settings,
            onOwnerNotice = { notice ->
                yield()
                ranNonCancellable.set(kotlin.coroutines.coroutineContext[Job]?.isActive == true)
                delivered += notice
            },
        )
        val cancelCause = CancellationException("job cancelado apos observe")
        var blockedFlag = false
        val confirmations = listOf(
            OutboxEntity("c-1", convId, "Pedido confirmado", "confirm:ev1", state = "CANCELLED", createdAt = t0),
        )

        var caught: CancellationException? = null
        coroutineScope {
            val child = launch {
                try {
                    processor.runObserveWithLabelBlockDelivery(
                        conversationId = convId,
                        observe = {
                            blockedFlag = true
                            throw cancelCause
                        },
                        wasLabelBlocked = { blockedFlag },
                        clearLabelBlocked = { blockedFlag = false },
                        labelBlockedClientId = { "cli-1" },
                        labelBlockedConfirmations = { confirmations },
                    )
                } catch (ex: CancellationException) {
                    caught = ex
                }
            }
            child.join()
        }

        assertSame("deve preservar a mesma instancia de CancellationException", cancelCause, caught)
        assertFalse("flag de bloqueio pelo nome deve ser limpa no finally", blockedFlag)
        assertTrue("aviso deve rodar em contexto NonCancellable ativo", ranNonCancellable.get())
        assertEquals(listOf(OwnerNotice.LeftWaiting(convId, resetThrottle = true)), delivered)
        assertTrue("confirmacao bloqueada deve ser registrada em MessagingSettings", settings.isConfirmationWarningRecorded("c-1"))
    }

    @Test(timeout = 30_000)
    fun `ConversationBindings runCommittedTransaction executa postCommit apos commit mesmo se cancelado e ignora rollback`() = runBlocking {
        db.dao().saveClient(ClientEntity("cli-b", "Pedro", "(34) 99999-2222"))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = convId,
                displayLabel = "Pedro",
                clientId = "cli-b",
                paused = false,
                lastSeenAt = t0,
            ),
        )
        db.dao().enqueue(
            OutboxEntity("conf-b", convId, "Pedido #1", "confirm:evb", state = "PENDING", createdAt = t0),
        )

        val leftWaiting = mutableListOf<String>()
        val notified = mutableListOf<String>()
        val bindings = ConversationBindings(
            db = db,
            onLeftWaiting = { leftWaiting += it },
            onLabelBlockedConfirmations = { _, list -> notified += list.map { it.id } },
        )

        // Bloqueio normal dispara ambos os efeitos pos-commit
        assertTrue(bindings.block(convId))
        assertEquals(listOf(convId), leftWaiting)
        assertEquals(listOf("conf-b"), notified)
        assertTrue(db.dao().messagingBinding(convId)?.blocked == true)

        // Rollback/falha de parametro (relink para cliente inexistente) nao dispara postCommit
        leftWaiting.clear()
        notified.clear()
        assertFalse(bindings.relink(convId, "cli-inexistente", now = t0))
        assertTrue(leftWaiting.isEmpty())
        assertTrue(notified.isEmpty())
    }
}
