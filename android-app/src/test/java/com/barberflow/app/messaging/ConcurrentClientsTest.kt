package com.barberflow.app.messaging

import com.barberflow.app.adega.data.StoreSettingsEntity
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * T42 — Várias pessoas chamando o robô ao mesmo tempo.
 *
 * Limitação de concorrência em Robolectric + Room em memória:
 * 1) `OperationalMessageProcessor.processing` é um `Mutex` estático de processo que serializa todas as
 *    chamadas a `process()` na JVM;
 * 2) mesmo sem esse `Mutex`, o `Room.inMemoryDatabaseBuilder` no Robolectric executa `db.withTransaction`
 *    através do `TransactionExecutor` em série sobre uma única conexão SQLite em memória, portanto não
 *    exercita contenção real de arquivo/WAL nem múltiplas conexões SQLite de um aparelho físico.
 * Ainda assim, os testes disparam corrotinas concorrentes em `Dispatchers.IO` com barreira de largada e
 * intercalam mensagens entre clientes em etapas diferentes (A1, B1, C1, A2, B2...) como na vida real.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ConcurrentClientsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val wednesday = LocalDate.of(2026, 9, 16) // Quarta-feira (ISO dayOfWeek = 3)
    private val baseClock = wednesday.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
    private val clockCounter = AtomicLong(baseClock)

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var adapter: RecordingMessagingAdapter

    private class RecordingMessagingAdapter : MessagingAdapter {
        private val records = CopyOnWriteArrayList<Pair<String, String>>()
        override suspend fun send(conversationId: String, body: String): SendResult {
            records.add(conversationId to body)
            return SendResult.Sent
        }
        fun record(conversationId: String, body: String) {
            records.add(conversationId to body)
        }
        fun snapshot(): List<Pair<String, String>> = records.toList()
        fun repliesFor(conversationId: String): List<String> =
            records.filter { it.first == conversationId }.map { it.second }
    }

    private fun nextTimestamp(): Long = clockCounter.addAndGet(100L)

    private fun chatId(scenarioTag: Int, index: Int): String =
        "wa:" + String.format(Locale.ROOT, "%02x%062x", scenarioTag and 0xff, index)

    private fun singleBatch(
        conversationId: String,
        label: String,
        eventKey: String,
        body: String,
        timestamp: Long,
        own: Boolean = false,
    ) = OperationalBatch(
        identityHash = conversationId,
        identitySource = OperationalIdentitySource.SHORTCUT,
        displayLabel = label,
        events = listOf(OperationalEvent(eventKey, body, timestamp, own)),
    )

    private suspend fun registerLinkedClient(
        chat: String,
        clientId: String,
        name: String,
        observeAt: Long = baseClock,
    ) {
        db.dao().saveClient(ClientEntity(id = clientId, name = name, phone = "", source = null, nameConfirmed = true))
        bindings.observe(chat, name, observeAt)
        assertTrue(bindings.link(chat, clientId))
        assertTrue(bindings.resume(chat, 0))
    }

    private suspend fun sendSingle(
        chat: String,
        label: String,
        eventKey: String,
        body: String,
        timestamp: Long = nextTimestamp(),
        targetAdapter: MessagingAdapter = adapter,
        enabled: suspend () -> Boolean = { true },
        onDispatch: (ConversationBinding) -> Unit = {},
        settings: MessagingSettings? = null,
    ): SendResult? = OperationalMessageProcessor(
        db = db,
        adapter = targetAdapter,
        enabled = enabled,
        now = { timestamp },
        onDispatch = onDispatch,
        settings = settings,
        conversationEngine = adegaRoomEngine(),
    ).process(singleBatch(chat, label, eventKey, body, timestamp))

    private suspend fun sendThroughOperationalPipeline(
        settings: MessagingSettings,
        chat: String,
        label: String,
        eventKey: String,
        body: String,
        timestamp: Long = nextTimestamp(),
        passSettingsToProcessor: Boolean = true,
        onSent: (String) -> Unit = {},
    ): SendResult? {
        var expectedBinding: ConversationBinding? = null
        val allowed: suspend () -> Boolean = {
            settings.operationalEnabled && !settings.paused && settings.listenerConnected
        }
        val gatedAdapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, replyBody: String): SendResult =
                deliverOperationalReply(
                    bindings = bindings,
                    settings = settings,
                    expected = expectedBinding,
                    conversationId = conversationId,
                    now = { timestamp },
                    extraPermitted = { true },
                    effect = {
                        onSent(replyBody)
                        adapter.record(conversationId, replyBody)
                        SendResult.Sent
                    },
                )
        }
        val result = sendSingle(
            chat = chat,
            label = label,
            eventKey = eventKey,
            body = body,
            timestamp = timestamp,
            targetAdapter = gatedAdapter,
            enabled = allowed,
            onDispatch = { expectedBinding = it },
            settings = if (passSettingsToProcessor) settings else null,
        )
        if (result != null) settings.recordOperationalResult(result)
        return result
    }

    @Before
    fun setUp() = runBlocking {
        clockCounter.set(baseClock)
        MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
        }
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        bindings = ConversationBindings(db)
        adapter = RecordingMessagingAdapter()
        // Pausa do simulador não bloqueia modo operacional; mantém o fuso America/Sao_Paulo.
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        // Loja cadastrada: sem ela o robô fica calado (regra da Fase 5).
        db.store().upsertSettings(StoreSettingsEntity(storeName = "Adega Teste"))
    }

    @After
    fun tearDown() {
        MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
        }
        db.close()
    }

    @Test(timeout = 60_000)
    fun `slow retrying conversation never blocks other clients in operational event dispatcher`() =
        runBlocking {
            withTimeout(30_000) {
                val settings = MessagingSettings(context).apply {
                    clearLocalData()
                    operationalEnabled = true
                    paused = false
                    setListenerConnected(true)
                }
                val slowChat = chatId(9, 0)
                val fastChats = (1..38).map { chatId(9, it) }
                registerLinkedClient(slowChat, "t44-slow", "Cliente Lento", observeAt = 1L)
                fastChats.forEachIndexed { idx, chat ->
                    registerLinkedClient(chat, "t44-fast-$idx", "Cliente Rápido $idx", observeAt = 1L)
                }

                val slowSendAttempts = AtomicInteger(0)
                val fastCompleted = AtomicInteger(0)
                val fastCompletedWhenSlowRetried = AtomicInteger(-1)
                val allFastDone = CompletableDeferred<Unit>()
                val slowDone = CompletableDeferred<SendResult?>()
                val dispatcherScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                val dispatcher = OperationalEventDispatcher(
                    scope = dispatcherScope,
                    now = System::currentTimeMillis,
                    processAttempt = { work ->
                        val batch = work.batch
                        if (batch.identityHash == slowChat && work.attempt >= 1) {
                            fastCompletedWhenSlowRetried.compareAndSet(-1, fastCompleted.get())
                        }
                        var expectedBinding = bindings.get(batch.identityHash)
                        val allowed: suspend () -> Boolean = {
                            settings.operationalEnabled && !settings.paused && settings.listenerConnected
                        }
                        val workAdapter = object : MessagingAdapter {
                            override suspend fun send(conversationId: String, body: String): SendResult {
                                if (conversationId == slowChat && slowSendAttempts.incrementAndGet() == 1) {
                                    return SendResult.Unavailable("Notificação indisponível")
                                }
                                return deliverOperationalReply(
                                    bindings = bindings,
                                    settings = settings,
                                    expected = expectedBinding,
                                    conversationId = conversationId,
                                    now = System::currentTimeMillis,
                                    extraPermitted = { true },
                                    effect = {
                                        adapter.record(conversationId, body)
                                        SendResult.Sent
                                    },
                                )
                            }
                        }
                        val processor = OperationalMessageProcessor(
                            db = db,
                            adapter = workAdapter,
                            enabled = allowed,
                            now = System::currentTimeMillis,
                            onDispatch = { expectedBinding = it },
                            settings = settings,
                            conversationEngine = adegaRoomEngine(),
                        )
                        val result = processor.process(batch)
                        if (result != null) settings.recordOperationalResult(result)
                        if (batch.identityHash == slowChat && result == SendResult.Sent) {
                            slowDone.complete(result)
                        } else if (batch.identityHash != slowChat && result == SendResult.Sent) {
                            if (fastCompleted.incrementAndGet() == fastChats.size) {
                                allFastDone.complete(Unit)
                            }
                        }
                        if (result is SendResult.Unavailable &&
                            !MessagingSettings.isQuotaUnavailable(result) &&
                            work.attempt < OperationalEventDispatcher.MAX_RETRIES
                        ) {
                            val ids = batch.events.asSequence().filter { !it.own }.map { "reply:${it.eventKey}" }.toSet()
                            val pending = db.dao().pendingOutboxForConversation(batch.identityHash)
                                .firstOrNull { it.id in ids && it.attempts < 3 }
                            pending?.let { RetryDirective(it.nextAttemptAt) }
                        } else {
                            null
                        }
                    },
                )
                try {
                    val eventTime = System.currentTimeMillis() - 50L
                    assertTrue(
                        dispatcher.enqueue(
                            singleBatch(slowChat, "Cliente Lento", "t44-i3-slow", "oi", eventTime),
                            "key-slow",
                        ),
                    )
                    // Enqueue 38 fast chats (> old 32-slot queue limit) immediately behind the slow chat.
                    fastChats.forEachIndexed { idx, chat ->
                        assertTrue(
                            "Queue must accept chat $idx beyond old 32-slot limit",
                            dispatcher.enqueue(
                                singleBatch(chat, "Cliente Rápido $idx", "t44-i3-fast-$idx", "oi", eventTime),
                                "key-fast-$idx",
                            ),
                        )
                    }

                    withTimeout(15_000) { allFastDone.await() }
                    val slowResult = withTimeout(15_000) { slowDone.await() }

                    assertEquals(SendResult.Sent, slowResult)
                    assertEquals(2, slowSendAttempts.get())
                    assertTrue(
                        "Other clients must be served while slow chat waits on 1s retry backoff (completed before retry=${fastCompletedWhenSlowRetried.get()})",
                        fastCompletedWhenSlowRetried.get() >= 5,
                    )
                    assertEquals(fastChats.size, fastCompleted.get())
                    assertFalse("Retry backoff and burst > 32 must never pause robot globally", settings.paused)
                    assertEquals(1, adapter.repliesFor(slowChat).size)
                    fastChats.forEach { chat ->
                        assertEquals(1, adapter.repliesFor(chat).size)
                    }
                } finally {
                    dispatcher.stopAndJoin()
                    dispatcherScope.cancel()
                }
            }
        }

    @Test(timeout = 60_000)
    fun `per conversation minute limit pauses only that conversation never increments device failures or pauses robot`() =
        runBlocking {
            withTimeout(30_000) {
                val settings = MessagingSettings(context).apply {
                    clearLocalData()
                    operationalEnabled = true
                    paused = false
                    setListenerConnected(true)
                }
                val prefs = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
                // Loja ABERTA: com a loja fechada o aviso sai uma vez só por conversa e não há envios para esgotar o limite.
                db.store().upsertSettings(StoreSettingsEntity(storeName = "Adega Teste", isOpen = true))

                // Part A: pre-check path pauses only the flooding conversation; other clients keep working.
                val spamChat = chatId(10, 0)
                val normalChat = chatId(10, 1)
                registerLinkedClient(spamChat, "t44-spam", "Contato Spam")
                registerLinkedClient(normalChat, "t44-normal", "Cliente Normal")
                val validCycle = listOf("menu", "1", "0")

                repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) { idx ->
                    assertEquals(
                        SendResult.Sent,
                        sendThroughOperationalPipeline(
                            settings,
                            spamChat,
                            "Contato Spam",
                            "t44-i4-spam-$idx",
                            validCycle[idx % validCycle.size],
                        ),
                    )
                }
                repeat(4) { extra ->
                    assertNull(
                        sendThroughOperationalPipeline(
                            settings,
                            spamChat,
                            "Contato Spam",
                            "t44-i4-spam-over-$extra",
                            "menu",
                        ),
                    )
                }
                val spamBinding = requireNotNull(bindings.get(spamChat))
                assertTrue(spamBinding.paused)
                assertEquals(
                    ConversationDisplayState.NEEDS_YOU,
                    conversationDisplayState(spamBinding, db.dao().conversation(spamChat), now = spamBinding.pausedAt),
                )
                assertEquals(MessagingSettings.CONVERSATION_MINUTE_PAUSE_REASON, settings.conversationPauseReason(spamChat))
                assertFalse("Per-minute limit on one chat must never pause robot globally", settings.paused)
                assertEquals(0, prefs.getInt("op_failures", 0))

                // Other client continues normally.
                assertEquals(
                    SendResult.Sent,
                    sendThroughOperationalPipeline(settings, normalChat, "Cliente Normal", "t44-i4-normal-hi", "oi"),
                )

                // Operator resumes spamChat -> generation advances and chat can be served again.
                val resumeAt = nextTimestamp()
                assertTrue(bindings.resume(spamChat, resumeAt))
                assertEquals(
                    SendResult.Sent,
                    sendThroughOperationalPipeline(settings, spamChat, "Contato Spam", "t44-i4-spam-resumed", "oi"),
                )
                assertNull(settings.conversationPauseReason(spamChat))

                // Part B: defense-in-depth delivery-time rate limit (without pre-check) still never counts op_failures or retries.
                val directChat = chatId(10, 2)
                registerLinkedClient(directChat, "t44-direct", "Contato Direto")
                val directGen = requireNotNull(bindings.get(directChat)).automationSince
                repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) {
                    assertEquals(
                        OperationalQuotaResult.ALLOWED,
                        settings.claimOperationalReplyOutcome(directChat, nextTimestamp(), directGen),
                    )
                }
                val directResult = sendThroughOperationalPipeline(
                    settings = settings,
                    chat = directChat,
                    label = "Contato Direto",
                    eventKey = "t44-i4-direct-13",
                    body = "oi",
                    passSettingsToProcessor = false,
                )
                assertEquals(SendResult.Unavailable(MessagingSettings.CONVERSATION_MINUTE_PAUSE_REASON), directResult)
                assertEquals("CANCELLED", db.dao().outboxMessage("reply:t44-i4-direct-13")?.state)
                assertTrue(requireNotNull(bindings.get(directChat)).paused)
                assertFalse(settings.paused)

                // A casa fica sabendo na hora, e só da mensagem que não pôde sair.
                val avisoChat = chatId(10, 3)
                registerLinkedClient(avisoChat, "t44-aviso", "Contato Aviso")
                val alvo = requireNotNull(bindings.get(avisoChat))
                var avisos = 0
                val enviar: suspend () -> SendResult = {
                    deliverOperationalReply(bindings, settings, alvo, avisoChat, { nextTimestamp() }, { true }, { avisos++ }) { SendResult.Sent }
                }
                repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) { assertEquals(SendResult.Sent, enviar()) }
                assertEquals(0, avisos)
                assertEquals(SendResult.Unavailable(MessagingSettings.CONVERSATION_MINUTE_PAUSE_REASON), enviar())
                assertEquals(1, avisos)
                assertEquals(0, prefs.getInt("op_failures", 0))
            }
        }

}
