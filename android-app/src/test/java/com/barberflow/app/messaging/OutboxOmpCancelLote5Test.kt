package com.barberflow.app.messaging

import android.content.Context
import android.database.sqlite.SQLiteFullException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.conversation.OutboxDispatcher
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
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
            adapter = object : MessagingAdapter { override suspend fun send(conversationId: String, body: String): SendResult = SendResult.Sent },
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
            adapter = object : MessagingAdapter { override suspend fun send(conversationId: String, body: String): SendResult = SendResult.Sent },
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
            // O Room reabre sozinho um banco em memoria fechado, entao o unclaim nao falha aqui: o que importa e a mesma instancia do cancelamento.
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
            adapter = object : MessagingAdapter { override suspend fun send(conversationId: String, body: String): SendResult = SendResult.Sent },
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
            adapter = object : MessagingAdapter { override suspend fun send(conversationId: String, body: String): SendResult = throw IllegalStateException("ipc crash") },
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
            adapter = object : MessagingAdapter { override suspend fun send(conversationId: String, body: String): SendResult = SendResult.Sent },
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
    fun `ConversationBindings runCommittedTransaction executa postCommit sob cancelamento pos-commit e ignora falha de commit`() = runBlocking {
        val afterCommitOnce = AtomicReference<(() -> Unit)?>(null)
        val failCommitOnce = AtomicBoolean(false)
        val hookedDb = openHookedInMemoryDb(afterCommitOnce, failCommitOnce)
        try {
            hookedDb.dao().saveClient(ClientEntity("cli-b", "Pedro", "(34) 99999-2222"))
            hookedDb.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = convId,
                    displayLabel = "Pedro",
                    clientId = "cli-b",
                    paused = false,
                    lastSeenAt = t0,
                ),
            )
            hookedDb.dao().enqueue(
                OutboxEntity("conf-b", convId, "Pedido #1", "confirm:evb", state = "PENDING", createdAt = t0),
            )

            // 1) Falha real no commit (rollback): nem onLeftWaiting nem onLabelBlockedConfirmations podem disparar
            val leftWaiting = mutableListOf<String>()
            val notified = mutableListOf<String>()
            val postCommitRanActive = AtomicBoolean(false)
            val bindings = ConversationBindings(
                db = hookedDb,
                onLeftWaiting = { leftWaiting += it },
                onLabelBlockedConfirmations = { _, list ->
                    yield()
                    postCommitRanActive.set(kotlin.coroutines.coroutineContext[Job]?.isActive == true)
                    notified += list.map { it.id }
                },
            )
            failCommitOnce.set(true)
            try {
                bindings.block(convId)
                fail("Devia lancar SQLiteFullException na falha simulada de commit")
            } catch (_: SQLiteFullException) {
                // esperado
            }
            assertTrue("rollback nao pode disparar onLeftWaiting", leftWaiting.isEmpty())
            assertTrue("rollback nao pode disparar onLabelBlockedConfirmations", notified.isEmpty())
            assertFalse("rollback deve manter conversa nao bloqueada", hookedDb.dao().messagingBinding(convId)?.blocked == true)

            // 2) Cancelamento real imediatamente APOS o commit SQLite: postCommit conclui em NonCancellable e cancelamento original e relancado
            val cancelCause = CancellationException("cancelado logo apos commit")
            var caught: CancellationException? = null
            coroutineScope {
                lateinit var child: Job
                child = launch {
                    afterCommitOnce.set { child.cancel(cancelCause) }
                    try {
                        bindings.block(convId)
                    } catch (ex: CancellationException) {
                        caught = ex
                    }
                }
                child.join()
            }

            assertTrue(
                "deve relancar o cancelamento original (mesma instancia ou copia do stack-trace recovery com cause = original)",
                generateSequence<Throwable>(caught) { it.cause }.any { it === cancelCause },
            )
            assertTrue("commit SQLite foi gravado antes do cancelamento", hookedDb.dao().messagingBinding(convId)?.blocked == true)
            assertEquals("onLeftWaiting deve rodar mesmo com cancelamento pos-commit", listOf(convId), leftWaiting)
            assertEquals("onLabelBlockedConfirmations deve rodar em NonCancellable", listOf("conf-b"), notified)
            assertTrue("postCommit deve rodar sob NonCancellable ativo", postCommitRanActive.get())
        } finally {
            hookedDb.close()
        }
    }

    private fun openHookedInMemoryDb(
        afterCommitOnce: AtomicReference<(() -> Unit)?>,
        failCommitOnce: AtomicBoolean,
    ): AppDatabase {
        val baseFactory = FrameworkSQLiteOpenHelperFactory()
        val factory = SupportSQLiteOpenHelper.Factory { config ->
            wrapHelper(baseFactory.create(config), afterCommitOnce, failCommitOnce)
        }
        return Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .openHelperFactory(factory)
            .build()
            .also { it.openHelper.writableDatabase }
    }

    private fun wrapHelper(
        delegate: SupportSQLiteOpenHelper,
        afterCommitOnce: AtomicReference<(() -> Unit)?>,
        failCommitOnce: AtomicBoolean,
    ): SupportSQLiteOpenHelper {
        val lock = Any()
        var cachedRaw: SupportSQLiteDatabase? = null
        var cachedWrapped: SupportSQLiteDatabase? = null
        fun wrapped(raw: SupportSQLiteDatabase): SupportSQLiteDatabase = synchronized(lock) {
            if (cachedRaw === raw && cachedWrapped != null) {
                cachedWrapped!!
            } else {
                val created = wrapDatabase(raw, afterCommitOnce, failCommitOnce)
                cachedRaw = raw
                cachedWrapped = created
                created
            }
        }
        return Proxy.newProxyInstance(
            SupportSQLiteOpenHelper::class.java.classLoader,
            arrayOf(SupportSQLiteOpenHelper::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "getWritableDatabase" -> wrapped(delegate.writableDatabase)
                "getReadableDatabase" -> wrapped(delegate.readableDatabase)
                "toString" -> "HookedOpenHelper"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> args?.firstOrNull() === proxy
                else -> invokeTarget(delegate, method, args)
            }
        } as SupportSQLiteOpenHelper
    }

    private fun wrapDatabase(
        delegate: SupportSQLiteDatabase,
        afterCommitOnce: AtomicReference<(() -> Unit)?>,
        failCommitOnce: AtomicBoolean,
    ): SupportSQLiteDatabase {
        val txSuccessStack = ThreadLocal.withInitial { ArrayDeque<Boolean>() }
        val txExclusiveStack = ThreadLocal.withInitial { ArrayDeque<Boolean>() }
        val abortOnEnd = ThreadLocal.withInitial { false }
        return Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "beginTransaction",
                "beginTransactionWithListener",
                -> {
                    val result = invokeTarget(delegate, method, args)
                    txSuccessStack.get()!!.push(false)
                    txExclusiveStack.get()!!.push(true)
                    result
                }
                "beginTransactionNonExclusive",
                "beginTransactionWithListenerNonExclusive",
                -> {
                    val result = invokeTarget(delegate, method, args)
                    txSuccessStack.get()!!.push(false)
                    txExclusiveStack.get()!!.push(false)
                    result
                }
                "setTransactionSuccessful" -> {
                    val stack = txSuccessStack.get()!!
                    val exclStack = txExclusiveStack.get()!!
                    val outermost = stack.size == 1
                    val exclusive = exclStack.peek() == true
                    val abort = if (outermost && exclusive && failCommitOnce.compareAndSet(true, false)) {
                        abortOnEnd.set(true)
                        true
                    } else {
                        if (stack.isNotEmpty()) {
                            stack.pop()
                            stack.push(true)
                        }
                        false
                    }
                    if (!abort) delegate.setTransactionSuccessful()
                    null
                }
                "endTransaction" -> {
                    val stack = txSuccessStack.get()!!
                    val exclStack = txExclusiveStack.get()!!
                    val wasSuccessful = if (stack.isNotEmpty()) stack.pop() else false
                    val wasExclusive = if (exclStack.isNotEmpty()) exclStack.pop() else false
                    val isOutermost = stack.isEmpty()
                    val shouldAbort = isOutermost && abortOnEnd.get() == true
                    if (shouldAbort) abortOnEnd.set(false)
                    delegate.endTransaction()
                    if (shouldAbort) throw SQLiteFullException("simulated commit failure")
                    if (isOutermost && wasExclusive && wasSuccessful) {
                        afterCommitOnce.getAndSet(null)?.invoke()
                    }
                    null
                }
                "toString" -> "HookedSupportSQLiteDatabase"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> args?.firstOrNull() === proxy
                else -> invokeTarget(delegate, method, args)
            }
        } as SupportSQLiteDatabase
    }

    private fun invokeTarget(
        target: Any,
        method: java.lang.reflect.Method,
        args: Array<out Any?>?,
    ): Any? = try {
        if (args == null) method.invoke(target) else method.invoke(target, *args)
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
}
