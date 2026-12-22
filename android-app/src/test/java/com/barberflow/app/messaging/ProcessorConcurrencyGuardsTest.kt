package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.DataMaintenanceLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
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
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * Várias pessoas chamando o robô ao mesmo tempo, com o motor da adega no meio.
 *
 * Limitação (a mesma de sempre em Robolectric + Room em memória): `OperationalMessageProcessor`
 * serializa `process()` num `Mutex` de processo e o Room em memória usa uma conexão só. Os testes
 * disparam corrotinas concorrentes em `Dispatchers.IO` com barreira de largada e intercalam clientes
 * em etapas diferentes, mas não exercitam contenção de arquivo em aparelho físico.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ProcessorConcurrencyGuardsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val baseClock = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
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
        fun repliesFor(conversationId: String): List<String> =
            records.filter { it.first == conversationId }.map { it.second }
    }

    private val unavailableAdapter = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String) = SendResult.Unavailable("Notificação indisponível")
    }

    /** Um telefone diferente por conversa, para o cadastro provisório de uma não esbarrar no de outra. */
    private fun phoneFor(chat: String): String =
        "+55 11 9" + (chat.hashCode().toLong() and 0x7fffffffL).rem(100_000_000L).toString().padStart(8, '0')

    private fun nextTimestamp(): Long = clockCounter.addAndGet(100L)

    private fun chatId(scenarioTag: Int, index: Int): String =
        "wa:" + String.format(Locale.ROOT, "%02x%062x", scenarioTag and 0xff, index)

    private fun singleBatch(
        conversationId: String,
        label: String,
        eventKey: String,
        body: String,
        timestamp: Long,
        phone: String? = phoneFor(conversationId),
    ) = OperationalBatch(
        identityHash = conversationId,
        identitySource = OperationalIdentitySource.SHORTCUT,
        displayLabel = label,
        events = listOf(OperationalEvent(eventKey, body, timestamp, own = false)),
        detectedPhone = phone,
    )

    private fun processor(
        database: AppDatabase = db,
        target: MessagingAdapter = adapter,
        settings: MessagingSettings? = null,
        at: Long,
        replyPacing: ReplyPacing = ReplyPacing.None,
        enabled: suspend () -> Boolean = { true },
    ) = OperationalMessageProcessor(
        db = database,
        adapter = target,
        enabled = enabled,
        now = { at },
        settings = settings,
        replyPacing = replyPacing,
        conversationEngine = adegaRoomEngine(),
    )

    private suspend fun sendSingle(
        chat: String,
        label: String,
        eventKey: String,
        body: String,
        timestamp: Long = nextTimestamp(),
        target: MessagingAdapter = adapter,
        phone: String? = phoneFor(chat),
    ): SendResult? = processor(target = target, at = timestamp)
        .process(singleBatch(chat, label, eventKey, body, timestamp, phone))

    private suspend fun observeAndResume(chat: String, label: String, database: AppDatabase = db, links: ConversationBindings = bindings) {
        links.observe(chat, label, baseClock)
        assertTrue(links.resume(chat, 0))
    }

    private suspend fun step(chat: String): OrderStep? = RoomOrderSessionStore(db).load(chat)?.state?.step

    private suspend fun orderCount(): Int = OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).size

    /** Anda pelo roteiro de primeiro contato até o resumo; o primeiro passo é `Oi, boa noite`. */
    private suspend fun reachReview(chat: String, label: String, prefix: String, skipFirst: Boolean = false) {
        ADEGA_UNTIL_REVIEW.forEachIndexed { idx, body ->
            if (skipFirst && idx == 0) return@forEachIndexed
            assertEquals("passo '$body'", SendResult.Sent, sendSingle(chat, label, "$prefix-$idx", body))
        }
        assertEquals(OrderStep.REVIEW, step(chat))
    }

    @Before
    fun setUp() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        bindings = ConversationBindings(db)
        adapter = RecordingMessagingAdapter()
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedAdegaCatalog(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test(timeout = 60_000)
    fun `duplicate notification with the same event id arriving concurrently is processed once with a single reply`() =
        runBlocking {
            withTimeout(30_000) {
                val chat = chatId(3, 0)
                observeAndResume(chat, "Cliente Duplicado")

                // Parte A: duplicação simultânea na abertura da conversa.
                val startTimestamp = nextTimestamp()
                val startGate = CompletableDeferred<Unit>()
                val startResults = coroutineScope {
                    val jobs = (0 until 2).map {
                        async(Dispatchers.IO) {
                            startGate.await()
                            sendSingle(chat, "Cliente Duplicado", "c3-dup-start", ADEGA_UNTIL_REVIEW.first(), timestamp = startTimestamp)
                        }
                    }
                    startGate.complete(Unit)
                    jobs.awaitAll()
                }
                assertEquals(1, startResults.count { it == SendResult.Sent })
                assertEquals(1, startResults.count { it == null })
                assertEquals(1, adapter.repliesFor(chat).size)
                val startOutbox = requireNotNull(db.dao().outboxMessage("reply:c3-dup-start"))
                assertEquals("SENT", startOutbox.state)
                assertEquals(1, startOutbox.attempts)

                // Anda até o resumo (o primeiro passo já foi dado acima).
                reachReview(chat, "Cliente Duplicado", "c3-step", skipFirst = true)
                val repliesBeforeConfirm = adapter.repliesFor(chat).size

                // Parte B: duplicação simultânea na confirmação do pedido.
                val confirmTimestamp = nextTimestamp()
                val confirmGate = CompletableDeferred<Unit>()
                val confirmResults = coroutineScope {
                    val jobs = (0 until 2).map {
                        async(Dispatchers.IO) {
                            confirmGate.await()
                            sendSingle(chat, "Cliente Duplicado", "c3-dup-confirm", "1", timestamp = confirmTimestamp)
                        }
                    }
                    confirmGate.complete(Unit)
                    jobs.awaitAll()
                }
                assertEquals(1, confirmResults.count { it == SendResult.Sent })
                assertEquals(1, confirmResults.count { it == null })
                assertEquals(repliesBeforeConfirm + 1, adapter.repliesFor(chat).size)
                assertTrue(adapter.repliesFor(chat).last().contains("recebido"))
                val confirmOutbox = requireNotNull(db.dao().outboxMessage("reply:c3-dup-confirm"))
                assertEquals("SENT", confirmOutbox.state)
                assertEquals(1, confirmOutbox.attempts)
                assertEquals("um único pedido", 1, orderCount())
                assertEquals(OrderStep.COMPLETE, step(chat))
            }
        }

    @Test(timeout = 60_000)
    fun `ten new phone numbers arriving simultaneously each receive the name prompt with no duplicate clients or swapped names`() =
        runBlocking {
            withTimeout(30_000) {
                val chats = (0 until 10).map { i -> chatId(5, i) }
                val expectedNames = listOf(
                    "Ana Paula", "Bruno Costa", "Carlos Eduardo", "Daniela Souza", "Eduardo Lima",
                    "Fernanda Alves", "Gabriel Rocha", "Helena Martins", "Igor Ferreira", "Juliana Dias",
                )
                chats.forEachIndexed { i, chat -> observeAndResume(chat, "Contato Novo $i") }

                val firstWaveGate = CompletableDeferred<Unit>()
                val firstWave = coroutineScope {
                    val jobs = chats.mapIndexed { i, chat ->
                        async(Dispatchers.IO) {
                            firstWaveGate.await()
                            sendSingle(chat, "Contato Novo $i", "c5-hi-$i", "Oi", phone = null)
                        }
                    }
                    firstWaveGate.complete(Unit)
                    jobs.awaitAll()
                }
                assertTrue(firstWave.all { it == SendResult.Sent })

                val clientIds = mutableListOf<String>()
                for (chat in chats) {
                    val replies = adapter.repliesFor(chat)
                    assertEquals(1, replies.size)
                    assertTrue("deve pedir o nome para $chat: ${replies.single()}", replies.single().contains("nome", ignoreCase = true))
                    val binding = requireNotNull(bindings.get(chat))
                    assertFalse(binding.paused)
                    assertFalse(binding.blocked)
                    val clientId = requireNotNull(binding.clientId)
                    clientIds += clientId
                    assertFalse(requireNotNull(db.dao().client(clientId)).nameConfirmed)
                    assertEquals(OrderStep.ASK_NAME, step(chat))
                }
                assertEquals("nenhum cliente compartilhado entre conversas", 10, clientIds.toSet().size)
                assertEquals("nenhum cliente duplicado", 10, db.dao().clients().first().size)

                val secondWaveGate = CompletableDeferred<Unit>()
                val secondWave = coroutineScope {
                    val jobs = chats.mapIndexed { i, chat ->
                        async(Dispatchers.IO) {
                            secondWaveGate.await()
                            sendSingle(chat, "Contato Novo $i", "c5-name-$i", expectedNames[i], phone = null)
                        }
                    }
                    secondWaveGate.complete(Unit)
                    jobs.awaitAll()
                }
                assertTrue(secondWave.all { it == SendResult.Sent })
                assertEquals("responder o nome não cria cliente duplicado", 10, db.dao().clients().first().size)

                for (i in 0 until 10) {
                    val chat = chats[i]
                    val binding = requireNotNull(bindings.get(chat))
                    assertEquals("o vínculo mantém o mesmo cliente provisório", clientIds[i], binding.clientId)
                    val client = requireNotNull(db.dao().client(requireNotNull(binding.clientId)))
                    assertEquals(expectedNames[i], client.name)
                    assertTrue(client.nameConfirmed)
                    val replies = adapter.repliesFor(chat)
                    assertEquals(2, replies.size)
                    for (j in 0 until 10) {
                        if (j != i) {
                            assertFalse(
                                "o nome de outra conversa (${expectedNames[j]}) vazou para $chat: ${replies[1]}",
                                replies[1].contains(expectedNames[j]),
                            )
                        }
                    }
                }
            }
        }

    @Test(timeout = 60_000)
    fun `messages with an identical timestamp are all processed without losing one or replaying duplicates`() =
        runBlocking {
            withTimeout(30_000) {
                val chat = chatId(11, 0)
                observeAndResume(chat, "Cliente Mesmo Segundo")

                val sameTs = nextTimestamp()
                val ev1 = OperationalEvent("t44-ts-1", "Oi, boa noite", sameTs, own = false)
                val ev2 = OperationalEvent("t44-ts-2", "Lucas", sameTs, own = false)
                val ev3 = OperationalEvent("t44-ts-3", "1", sameTs, own = false)

                fun proc() = processor(at = sameTs)
                fun batchOf(vararg events: OperationalEvent) = OperationalBatch(
                    identityHash = chat,
                    identitySource = OperationalIdentitySource.SHORTCUT,
                    displayLabel = "Cliente Mesmo Segundo",
                    events = events.toList(),
                    detectedPhone = phoneFor(chat),
                )

                assertEquals(SendResult.Sent, proc().process(batchOf(ev1)))
                assertEquals(sameTs, bindings.get(chat)!!.lastProcessedAt)
                assertEquals(1, adapter.repliesFor(chat).size)

                // A mensagem seguinte, com o mesmo segundo, é processada sem repetir a primeira.
                assertEquals(SendResult.Sent, proc().process(batchOf(ev1, ev2)))
                assertEquals(2, adapter.repliesFor(chat).size)
                assertEquals(SendResult.Sent, proc().process(batchOf(ev1, ev2, ev3)))
                assertEquals(3, adapter.repliesFor(chat).size)
                assertNotEquals("o roteiro avançou além do nome", OrderStep.ASK_NAME, step(chat))

                // Repetir o lote inteiro não reprocessa nada.
                assertNull(proc().process(batchOf(ev1, ev2, ev3)))
                assertEquals(3, adapter.repliesFor(chat).size)

                // Evento estritamente mais velho continua de fora.
                assertNull(processor(at = sameTs).process(batchOf(OperationalEvent("t44-ts-older", "menu", sameTs - 1L, own = false))))
                assertEquals(3, adapter.repliesFor(chat).size)

                // Evento exatamente na fronteira da retomada continua de fora.
                val resumeTs = sameTs + 100L
                assertTrue(bindings.resume(chat, resumeTs))
                assertNull(
                    processor(at = resumeTs + 10L)
                        .process(batchOf(OperationalEvent("t44-ts-boundary", "oi", resumeTs, own = false))),
                )
                assertEquals(3, adapter.repliesFor(chat).size)
            }
        }

    @Test(timeout = 60_000)
    fun `operator relink and resume cancel the pending confirmation outbox`() =
        runBlocking {
            withTimeout(30_000) {
                // Parte A: retomar cancela a confirmação pendente.
                val chatResume = chatId(14, 0)
                observeAndResume(chatResume, "Cliente Resume")
                reachReview(chatResume, "Cliente Resume", "t45-res")
                val tResumeConfirm = nextTimestamp()
                assertTrue(
                    sendSingle(chatResume, "Cliente Resume", "t45-res-confirm", "1", timestamp = tResumeConfirm, target = unavailableAdapter)
                        is SendResult.Unavailable,
                )
                assertEquals("PENDING", db.dao().outboxMessage("reply:t45-res-confirm")?.state)
                assertEquals(1, db.dao().pendingConfirmations(chatResume).size)

                val resumeAt = tResumeConfirm + 1_000L
                assertTrue(bindings.resume(chatResume, resumeAt))
                assertEquals("CANCELLED", db.dao().outboxMessage("reply:t45-res-confirm")?.state)
                assertTrue(db.dao().pendingConfirmations(chatResume).isEmpty())

                val repliesBefore = adapter.repliesFor(chatResume).size
                val tPostResume = resumeAt + 1_000L
                assertEquals(
                    SendResult.Sent,
                    sendSingle(chatResume, "Cliente Resume", "t45-res-hi", "Oi", timestamp = tPostResume),
                )
                val postResume = adapter.repliesFor(chatResume).drop(repliesBefore)
                assertEquals(1, postResume.size)
                assertFalse("depois de retomar não se reenvia a confirmação velha", postResume.single().contains("recebido"))

                // Parte B: Trocar cliente cancela a confirmação pendente e isola o cliente novo.
                val chatRelink = chatId(14, 1)
                observeAndResume(chatRelink, "Cliente Antigo")
                db.dao().saveClient(ClientEntity("t45-relink-client-b", "Cliente Novo", ""))
                reachReview(chatRelink, "Cliente Antigo", "t45-rel")
                val tRelinkConfirm = nextTimestamp()
                assertTrue(
                    sendSingle(chatRelink, "Cliente Antigo", "t45-rel-confirm", "1", timestamp = tRelinkConfirm, target = unavailableAdapter)
                        is SendResult.Unavailable,
                )
                assertEquals("PENDING", db.dao().outboxMessage("reply:t45-rel-confirm")?.state)
                assertEquals(1, db.dao().pendingConfirmations(chatRelink).size)

                val relinkAt = tRelinkConfirm + 1_000L
                assertTrue(bindings.relink(chatRelink, "t45-relink-client-b", relinkAt))
                assertEquals("CANCELLED", db.dao().outboxMessage("reply:t45-rel-confirm")?.state)
                assertTrue(db.dao().pendingConfirmations(chatRelink).isEmpty())

                val repliesBeforeRelink = adapter.repliesFor(chatRelink).size
                val tPostRelink = relinkAt + 1_000L
                assertEquals(
                    SendResult.Sent,
                    sendSingle(chatRelink, "Cliente Novo", "t45-rel-hi", "Oi", timestamp = tPostRelink),
                )
                val postRelink = adapter.repliesFor(chatRelink).drop(repliesBeforeRelink)
                assertEquals(1, postRelink.size)
                assertFalse(postRelink.single().contains("recebido"))
            }
        }

    @Test(timeout = 60_000)
    fun `no static state leaks between independent databases reusing the same conversation id and event e1`() =
        runBlocking {
            withTimeout(30_000) {
                val sharedChat = chatId(15, 0)
                val settings = MessagingSettings(context).apply {
                    clearLocalData()
                    operationalEnabled = true
                    paused = false
                    setListenerConnected(true)
                }
                try {
                    // Banco 1 deixa uma confirmação PENDING com eventKey = "e1" para a conversa.
                    observeAndResume(sharedChat, "Cliente Isolado 1")
                    reachReview(sharedChat, "Cliente Isolado 1", "t45-iso-prep")
                    val t1 = nextTimestamp()
                    assertTrue(
                        processor(settings = settings, at = t1, target = unavailableAdapter)
                            .process(singleBatch(sharedChat, "Cliente Isolado 1", "e1", "1", t1)) is SendResult.Unavailable,
                    )
                    assertEquals("PENDING", db.dao().outboxMessage("reply:e1")?.state)
                    assertTrue(db.dao().outboxMessage("reply:e1")!!.deduplicationKey.startsWith("confirm:e1|o:"))

                    // Banco 2 reaproveita a mesma conversa e o mesmo eventKey, sem limpar nada do processo.
                    val db2 = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
                    try {
                        val bindings2 = ConversationBindings(db2)
                        val adapter2 = RecordingMessagingAdapter()
                        db2.dao().saveSettings(BotSettingsEntity(paused = true))
                        seedAdegaCatalog(db2)
                        observeAndResume(sharedChat, "Cliente Isolado 2", db2, bindings2)

                        val t2a = t1 + 1_000L
                        val t2b = t2a + 1L
                        val batch2 = OperationalBatch(
                            sharedChat,
                            OperationalIdentitySource.SHORTCUT,
                            "Cliente Isolado 2",
                            listOf(
                                OperationalEvent("e1", "Oi", t2a, own = false),
                                OperationalEvent("e2", "Oi de novo", t2b, own = false),
                            ),
                            detectedPhone = phoneFor(sharedChat),
                        )
                        assertEquals(
                            SendResult.Sent,
                            processor(database = db2, target = adapter2, settings = settings, at = t2b).process(batch2),
                        )
                        // "e1" no banco 2 é uma resposta comum (a pergunta do nome); "e2" chega antes de ela sair e é
                        // consumido em silêncio. Nada da confirmação do banco 1 vazou para cá.
                        assertEquals("SENT", db2.dao().outboxMessage("reply:e1")?.state)
                        // A pergunta do nome leva a chave "askname:" (cliente + pedido): é o que a faz valer como "a pergunta saiu".
                        val askKey = db2.dao().outboxMessage("reply:e1")!!.deduplicationKey
                        assertTrue(askKey, askKey.startsWith("askname:") && askKey.endsWith(":e1"))
                        assertNull(db2.dao().outboxMessage("reply:e2"))
                        assertEquals(1, adapter2.repliesFor(sharedChat).size)
                        assertTrue(db2.dao().pendingConfirmations(sharedChat).isEmpty())
                    } finally {
                        db2.close()
                    }
                } finally {
                    settings.setListenerConnected(false)
                    settings.clearLocalData()
                }
            }
        }

    @Test(timeout = 60_000)
    fun `active data maintenance during reply pacing blocks the confirmation send without diagnostic and clears the outbox`() =
        runBlocking {
            withTimeout(30_000) {
                val settings = MessagingSettings(context).apply {
                    clearLocalData()
                    operationalEnabled = true
                    paused = false
                    setListenerConnected(true)
                    diagnostic("Nenhum evento")
                }
                try {
                    val chat = chatId(17, 0)
                    observeAndResume(chat, "Cliente Manutencao")
                    reachReview(chat, "Cliente Manutencao", "r1-prep")

                    val fake = FakeMessagingAdapter()
                    val enteredPacing = CompletableDeferred<Unit>()
                    val maintenanceWaiting = CompletableDeferred<Unit>()
                    val confirmTs = nextTimestamp()
                    val confirmBatch = singleBatch(chat, "Cliente Manutencao", "r1-confirm", "1", confirmTs)

                    val processorJob = async(Dispatchers.IO) {
                        processor(
                            target = fake,
                            settings = settings,
                            at = confirmTs,
                            enabled = { settings.operationalEnabled && !settings.paused && settings.listenerConnected },
                            replyPacing = ReplyPacing {
                                enteredPacing.complete(Unit)
                                maintenanceWaiting.await()
                            },
                        ).process(confirmBatch)
                    }

                    enteredPacing.await()
                    val maintenanceJob = async(Dispatchers.IO) { LocalDataTransfer(db).erase() }
                    try {
                        var tries = 0
                        while (!DataMaintenanceLock.isMaintenanceActive && tries++ < 400) {
                            Thread.sleep(5)
                        }
                        assertTrue(
                            "a manutenção precisa sinalizar isMaintenanceActive enquanto espera a trava",
                            DataMaintenanceLock.isMaintenanceActive,
                        )
                    } finally {
                        maintenanceWaiting.complete(Unit)
                    }

                    val result = processorJob.await()
                    maintenanceJob.await()

                    assertNull("com manutenção ativa o portão de envio adia sem enviar", result)
                    assertTrue("nada pode ser enviado com manutenção ativa: ${fake.sent}", fake.sent.isEmpty())
                    assertEquals("Nenhum evento", settings.lastDiagnostic)
                    assertTrue("a manutenção apaga a caixa de saída em seguida", db.dao().outboxMessages().isEmpty())
                    assertFalse(DataMaintenanceLock.isMaintenanceActive)
                } finally {
                    settings.setListenerConnected(false)
                    settings.clearLocalData()
                }
            }
        }

}
