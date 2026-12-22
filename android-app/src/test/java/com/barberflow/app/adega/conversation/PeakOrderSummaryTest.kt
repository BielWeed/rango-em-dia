// DÚVIDA: no Teste 2, ao soltar o envio do resumo com SendResult.Unavailable("x"), OutboxDispatcher.kt:54-57
// recoloca a linha do resumo (reply:s2-11) em PENDING (attempts = 1, nextAttemptAt = now + 1000). Quando o "1"
// roda em seguida, OperationalMessageProcessor.kt:391 chama OrderConversationCoordinator.process com
// preservePendingPrompt = true; o bloco de prompt pendente (OrderConversationCoordinator.kt:129-203 e 327-329)
// vê reply:s2-11 ainda PENDING em OrderStep.REVIEW, recusa o "1" sem gravar pedido e devolve a PRÓPRIA
// reply:s2-11 (sem chegar à linha 214 reviewUndelivered nem cancelar reply:s2-11). Em seguida
// OperationalMessageProcessor.kt:446-454 zera o backoff de reply:s2-11 e a reenvia; como o adaptador passa a
// responder SendResult.Sent, ao final reply:s2-11 termina SENT com attempts = 2 (e nenhuma linha nova é criada
// para o "1"). Por isso o Teste 2 afirma state != "SENT" (PENDING, attempts = 1) logo antes do "1" processar e,
// ao final, afirma 0 pedidos, attempts = 2 na linha do resumo, nenhuma outbox confirm: e resumo entregue ao "1".
package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.MessagingAdapter
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalEventDispatcher
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.RetryDirective
import com.barberflow.app.messaging.SendResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Integração da fila por conversa ([OperationalEventDispatcher]) com a regra de resumo da adega
 * usando banco Room real: o "1" que chega durante o envio do resumo só grava pedido se o resumo saiu.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PeakOrderSummaryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val baseClock: Long = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
    private val chat: String = "wa:" + "d".repeat(64)
    private val clockMs: AtomicLong = AtomicLong(baseClock)

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings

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

    private fun cumulativeBatch(events: List<OperationalEvent>): OperationalBatch = OperationalBatch(
        identityHash = chat,
        identitySource = OperationalIdentitySource.SHORTCUT,
        displayLabel = SUMMARY_LABEL,
        events = events,
        detectedPhone = SUMMARY_PHONE,
    )

    private fun isSummaryBody(body: String): Boolean =
        body.contains("Confira seu pedido") && body.contains("R$ 91,90")

    private suspend fun processBeforeSummary(
        proc: OperationalMessageProcessor,
        adapter: HoldingSummaryAdapter,
        prefix: String,
    ): MutableList<OperationalEvent> {
        val history = mutableListOf<OperationalEvent>()
        val preSummaryCount = EXAMPLE_A_MESSAGES.size - 2
        for (index in 0 until preSummaryCount) {
            val at = baseClock + (index + 1) * 20_000L
            clockMs.set(at)
            history += OperationalEvent(
                eventKey = "$prefix-$index",
                body = EXAMPLE_A_MESSAGES[index],
                timestamp = at,
                own = false,
            )
            val result = proc.process(cumulativeBatch(history.toList()))
            assertEquals("mensagem ${index + 1} precisa sair antes do resumo", SendResult.Sent, result)
        }
        assertEquals(preSummaryCount, adapter.sentBodies().size)
        return history
    }

    /** Adaptador que segura uma única vez o envio do resumo e permite escolher o resultado. */
    private inner class HoldingSummaryAdapter : MessagingAdapter {
        private val sent = CopyOnWriteArrayList<Pair<String, String>>()
        private val holdNextSummary = AtomicBoolean(false)
        @Volatile private var defaultResult: SendResult = SendResult.Sent
        @Volatile var summaryEntered: CompletableDeferred<Unit> = CompletableDeferred()
            private set
        @Volatile private var summaryRelease: CompletableDeferred<SendResult> = CompletableDeferred()

        fun sentBodies(): List<String> = sent.map { it.second }

        fun armHoldOnSummary() {
            summaryEntered = CompletableDeferred()
            summaryRelease = CompletableDeferred()
            holdNextSummary.set(true)
        }

        fun releaseSummary(result: SendResult, nextDefault: SendResult = SendResult.Sent) {
            defaultResult = nextDefault
            summaryRelease.complete(result)
        }

        override suspend fun send(conversationId: String, body: String): SendResult {
            val result = if (isSummaryBody(body) && holdNextSummary.compareAndSet(true, false)) {
                summaryEntered.complete(Unit)
                summaryRelease.await()
            } else {
                defaultResult
            }
            if (result == SendResult.Sent) {
                sent += conversationId to body
            }
            return result
        }
    }

    @Before fun setup() = runBlocking<Unit> {
        context.deleteDatabase(SUMMARY_DB_NAME)
        db = Room.databaseBuilder(context, AppDatabase::class.java, SUMMARY_DB_NAME).build()
        bindings = ConversationBindings(db)
        clockMs.set(baseClock)
        // Fuso da loja vem do banco: 21:00 em São Paulo = 20:00 em Manaus (loja aberta 20:00-21:00).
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

        bindings.observe(chat, SUMMARY_LABEL, baseClock - 60_000L)
        assertTrue(bindings.resume(chat, 0))
    }

    @After fun teardown() {
        db.close()
        context.deleteDatabase(SUMMARY_DB_NAME)
    }

    @Test(timeout = 60_000)
    fun `summary sent while 1 arrives creates one order`() = runBlocking<Unit> {
        val adapter = HoldingSummaryAdapter()
        val proc = OperationalMessageProcessor(db, adapter, { true }, now = { clockMs.get() }, conversationEngine = engine())
        val history = processBeforeSummary(proc, adapter, prefix = "s1")

        val fatal = AtomicReference<Throwable?>(null)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val dispatcher = OperationalEventDispatcher(
            scope = scope,
            now = { clockMs.get() },
            onFatalError = { fatal.set(it) },
            processAttempt = { work ->
                val result = proc.process(work.batch, work.receivedAt, work.carriedOwnEvents)
                if (result is SendResult.Unavailable) RetryDirective(clockMs.get()) else null
            },
        )
        try {
            // 1. Enfileira a penúltima ("100") e segura o envio do resumo em andamento.
            adapter.armHoldOnSummary()
            val summaryIdx = EXAMPLE_A_MESSAGES.size - 2
            val atSummary = baseClock + (summaryIdx + 1) * 20_000L
            clockMs.set(atSummary)
            history += OperationalEvent("s1-$summaryIdx", EXAMPLE_A_MESSAGES[summaryIdx], atSummary, false)
            assertTrue(dispatcher.enqueue(cumulativeBatch(history.toList()), "k-s1-$summaryIdx"))
            withTimeout(10_000) { adapter.summaryEntered.await() }

            // 2. Enquanto o resumo está preso no envio, chega a notificação acumulada com o "1".
            val confirmIdx = EXAMPLE_A_MESSAGES.size - 1
            val atConfirm = baseClock + (confirmIdx + 1) * 20_000L
            clockMs.set(atConfirm)
            history += OperationalEvent("s1-$confirmIdx", EXAMPLE_A_MESSAGES[confirmIdx], atConfirm, false)
            assertTrue("notificação com o '1' deve ser aceita na fila", dispatcher.enqueue(cumulativeBatch(history.toList()), "k-s1-$confirmIdx"))

            // 3. Solta o envio do resumo como entregue.
            adapter.releaseSummary(SendResult.Sent)

            // 4. Espera nascer 1 pedido e sair a confirmação.
            val orderStore = OrderStore(db)
            withTimeout(10_000) {
                while (
                    orderStore.ordersBetween(0L, Long.MAX_VALUE).size != 1 ||
                    adapter.sentBodies().none { it.contains("Pedido #") }
                ) {
                    delay(20)
                }
            }

            assertNull("fila não pode sofrer erro fatal", fatal.get())
            val orders = orderStore.ordersBetween(0L, Long.MAX_VALUE)
            assertEquals(1, orders.size)
            val order = orders.single()
            assertEquals(9190L, order.totalCents)

            val summaryRow = db.dao().outboxForConversation(chat, 100).single {
                isSummaryBody(it.body) && !it.deduplicationKey.startsWith("confirm:")
            }
            assertEquals("SENT", summaryRow.state)

            val confirmation = adapter.sentBodies().last()
            assertTrue(confirmation, confirmation.contains("Pedido #"))

            // 5. Após espera curta, continua exatamente 1 pedido.
            delay(300)
            assertEquals(1, orderStore.ordersBetween(0L, Long.MAX_VALUE).size)
        } finally {
            dispatcher.stopAndJoin()
            scope.cancel()
        }
    }

    @Test(timeout = 60_000)
    fun `failed summary superseded by 1 creates no order and resends summary`() = runBlocking<Unit> {
        val adapter = HoldingSummaryAdapter()
        val proc = OperationalMessageProcessor(db, adapter, { true }, now = { clockMs.get() }, conversationEngine = engine())
        val history = processBeforeSummary(proc, adapter, prefix = "s2")

        val fatal = AtomicReference<Throwable?>(null)
        val attemptsCompleted = AtomicInteger(0)
        val seenAttempts = CopyOnWriteArrayList<Int>()
        val summaryBeforeConfirm = AtomicReference<OutboxEntity?>(null)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val dispatcher = OperationalEventDispatcher(
            scope = scope,
            now = { clockMs.get() },
            onFatalError = { fatal.set(it) },
            processAttempt = { work ->
                seenAttempts += work.attempt
                // Antes do "1" rodar, registra a outbox do resumo deixada pela falha anterior.
                if (seenAttempts.size == 2) {
                    val row = db.dao().outboxForConversation(chat, 100)
                        .firstOrNull { isSummaryBody(it.body) }
                    summaryBeforeConfirm.set(row)
                }
                val result = proc.process(work.batch, work.receivedAt, work.carriedOwnEvents)
                attemptsCompleted.incrementAndGet()
                if (result is SendResult.Unavailable) RetryDirective(clockMs.get()) else null
            },
        )
        try {
            // 1. Enfileira a penúltima ("100"), segura o envio e enfileira + última ("1") antes de soltar.
            adapter.armHoldOnSummary()
            val summaryIdx = EXAMPLE_A_MESSAGES.size - 2
            val atSummary = baseClock + (summaryIdx + 1) * 20_000L
            clockMs.set(atSummary)
            history += OperationalEvent("s2-$summaryIdx", EXAMPLE_A_MESSAGES[summaryIdx], atSummary, false)
            assertTrue(dispatcher.enqueue(cumulativeBatch(history.toList()), "k-s2-$summaryIdx"))
            withTimeout(10_000) { adapter.summaryEntered.await() }

            val confirmIdx = EXAMPLE_A_MESSAGES.size - 1
            val atConfirm = baseClock + (confirmIdx + 1) * 20_000L
            clockMs.set(atConfirm)
            history += OperationalEvent("s2-$confirmIdx", EXAMPLE_A_MESSAGES[confirmIdx], atConfirm, false)
            assertTrue("notificação com o '1' deve ser aceita na fila", dispatcher.enqueue(cumulativeBatch(history.toList()), "k-s2-$confirmIdx"))

            // 2 e 3. Solta o resumo com Unavailable (retry descartado) e libera Sent para o resto.
            adapter.releaseSummary(result = SendResult.Unavailable("x"), nextDefault = SendResult.Sent)

            // 4. Espera a fila esvaziar, o "1" terminar e dá folga para provar ausência de retry velho.
            withTimeout(10_000) {
                while (dispatcher.pendingConversations != 0 || attemptsCompleted.get() < 2) {
                    delay(20)
                }
            }
            delay(500)

            // 5. Nenhum pedido nasce; a falha ficou registrada antes do "1", e o "1" reenvia o resumo.
            assertNull("fila não pode sofrer erro fatal", fatal.get())
            assertEquals("retry do item em processamento precisa ser descartado", listOf(0, 0), seenAttempts.toList())
            assertTrue("nenhum pedido pode ser gravado", OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).isEmpty())

            val rowBeforeConfirm = requireNotNull(summaryBeforeConfirm.get())
            assertEquals("reply:s2-$summaryIdx", rowBeforeConfirm.id)
            assertNotEquals("o resumo falho não pode estar SENT ao chegar o '1'", "SENT", rowBeforeConfirm.state)
            assertEquals(1, rowBeforeConfirm.attempts)

            val outbox = db.dao().outboxForConversation(chat, 100)
            val summaryRow = outbox.single { isSummaryBody(it.body) }
            assertEquals("reply:s2-$summaryIdx", summaryRow.id)
            assertEquals("mesma linha do resumo preservada e reenviada na 2ª tentativa", 2, summaryRow.attempts)
            assertEquals("SENT", summaryRow.state)
            assertTrue("nenhuma outbox de confirmação pode existir", outbox.none { it.deduplicationKey.startsWith("confirm:") })

            val sentBodies = adapter.sentBodies()
            assertEquals(EXAMPLE_A_MESSAGES.size - 1, sentBodies.size)
            val replyToConfirm = sentBodies.last()
            assertTrue(replyToConfirm, replyToConfirm.contains("R$ 91,90"))
            assertTrue(replyToConfirm, replyToConfirm.contains("Confira seu pedido"))
            assertFalse(replyToConfirm, replyToConfirm.contains("Pedido #"))
            assertTrue("nenhuma confirmação pode ter sido enviada", sentBodies.none { it.contains("Pedido #") })
            assertEquals(OrderStep.REVIEW, RoomOrderSessionStore(db).load(chat)?.state?.step)
        } finally {
            dispatcher.stopAndJoin()
            scope.cancel()
        }
    }

    private companion object {
        const val SUMMARY_DB_NAME = "pos.db"
        const val SUMMARY_LABEL = "Lu"
        const val SUMMARY_PHONE = "+55 11 90000-0000"
        val EXAMPLE_A_MESSAGES = listOf(
            "Oi, boa noite", "Lucas", "1", "1", "1", "1", "1", "7", "1", "1", "1", "1",
            "Rua das Flores, 120, portão azul", "4", "100", "1",
        )
    }
}
