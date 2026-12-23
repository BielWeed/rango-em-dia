package com.barberflow.app.messaging

import androidx.sqlite.db.SimpleSQLiteQuery
import com.barberflow.app.adega.conversation.CartLine
import com.barberflow.app.adega.conversation.OrderConversationState
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Visto
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ConversationPreferencesEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * O cliente manda a MESMA mensagem duas vezes enquanto o robô espera de 2,5 a 6 s para responder (porte do Barber Flow
 * 0a788b1). Na adega o cliente MONTA O PEDIDO POR NÚMERO: "1","1" seguidos podem ser DOIS passos de propósito (escolher a
 * categoria e já o produto) ou duas unidades. Perder um deles é perder item do pedido. Por isso a repetição só é descartada
 * quando o MOTOR confirma que repetir não muda nada naquele ponto (hoje: o "1" que grava o pedido, e o "1" repetido logo
 * depois de o pedido gravado, enquanto a confirmação ainda não saiu); em qualquer outro passo o robô responde às duas.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrderRepeatedAnswerTest : OwnerNoticeHarness() {
    /** Depois de tudo que `say` manda (1 s por fala): as falas do teste nunca empatam com as do roteiro. */
    private val base: Long get() = clock + 600_000L

    private fun hasInboundEvent(eventKey: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
        ).use { cursor -> cursor.moveToFirst() }

    private fun sent(): List<String> = fake.sent.map { it.second }
    private suspend fun step(chatId: String = chat): String? = db.dao().conversation(chatId)?.step
    private suspend fun row(key: String) = db.dao().outboxMessage("reply:$key")

    private suspend fun burst(
        chatId: String,
        vararg events: OperationalEvent,
        adapter: MessagingAdapter = fake,
        engine: InboundConversationEngine = orderEngine(),
    ): SendResult? = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = { true },
        now = { events.maxOf { it.timestamp } + 500L },
        conversationEngine = engine,
    ).process(batch(chatId, *events))

    /** Leva a conversa até o resumo do pedido (REVIEW), com o resumo já ENVIADO, e limpa o que o roteiro mandou. */
    private suspend fun goToReview(chatId: String = chat): String {
        say(chatId, *untilReview)
        assertEquals("REVIEW", step(chatId))
        val summary = fake.sent.last().second
        fake.sent.clear()
        return summary
    }

    private fun chatN(n: Int) = "wa:" + n.toString(16).padStart(64, '0')

    private suspend fun snapshot(chatId: String): Triple<String?, List<CartLine>, List<String>> {
        val state = RoomOrderSessionStore(db).load(chatId)?.state
        return Triple(state?.step?.name, state?.cart.orEmpty(), state?.menu.orEmpty())
    }

    /** Motor que aprova QUALQUER repetição: prova que o processador só descarta o que o motor aprova, e só nas condições dele. */
    private class ApprovingEngine(private val real: InboundConversationEngine) : InboundConversationEngine by real {
        val asked = mutableListOf<String?>()
        override suspend fun isRedundantRepeat(
            db: AppDatabase,
            conversationId: String,
            body: String,
            priorReplyDedupKey: String?,
            now: Long,
        ): Boolean {
            asked += priorReplyDedupKey
            return true
        }
    }

    // ---------- o caso do dono: "1" duas vezes na confirmação do pedido ----------

    @Test fun `1 repeated in the same batch at the order summary places ONE order and sends ONE confirmation`() = runBlocking {
        goToReview()
        val a = base
        val result = burst(chat, event("r1", "1", a), event("r2", "1", a + 1_000))

        assertEquals(SendResult.Sent, result)
        assertEquals("COMPLETE", step())
        assertEquals("um pedido só", 1, allOrders().size)
        assertEquals("uma mensagem só (a confirmação): ${sent()}", 1, sent().size)
        assertTrue(sent().single(), sent().single().contains("Pedido #14"))
        assertEquals("SENT", row("r1")?.state)
        assertNull("a repetição não vira segunda resposta", row("r2"))
        assertTrue("a repetição fica gravada como vista", hasInboundEvent("r2"))
        assertEquals(a + 1_000, bindings.get(chat)?.lastProcessedAt)
    }

    @Test fun `1 repeated three times at the order summary still places ONE order`() = runBlocking {
        goToReview()
        val a = base
        assertEquals(
            SendResult.Sent,
            burst(chat, event("t1", "1", a), event("t2", "1", a + 1_000), event("t3", " 1 ", a + 2_000)),
        )
        assertEquals(1, allOrders().size)
        assertEquals(1, sent().size)
        assertNull(row("t2"))
        assertNull(row("t3"))
        assertTrue(hasInboundEvent("t2") && hasInboundEvent("t3"))
    }

    @Test fun `1 repeated in the next batch while the confirmation is still unsent is marked seen and only the confirmation goes out`() = runBlocking {
        goToReview()
        val a = base
        val unavailable = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String) = SendResult.Unavailable("sem ação de resposta")
        }
        val first = event("p1", "1", a)
        assertTrue(burst(chat, first, adapter = unavailable) is SendResult.Unavailable)
        assertEquals("PENDING", row("p1")?.state)
        assertEquals("COMPLETE", step())
        assertEquals(1, allOrders().size)
        assertEquals(0, sent().size)

        val second = event("p2", "1", a + 1_000)
        assertEquals(SendResult.Sent, burst(chat, first, second))
        assertEquals("só a confirmação pendente sai: ${sent()}", 1, sent().size)
        assertTrue(sent().single().contains("Pedido #14"))
        assertEquals("SENT", row("p1")?.state)
        assertNull(row("p2"))
        assertTrue(hasInboundEvent("p2"))
        assertEquals(1, allOrders().size)
        assertEquals(a + 1_000, bindings.get(chat)?.lastProcessedAt)
    }

    @Test fun `1 after the confirmation was already SENT is a new message and is answered`() = runBlocking {
        goToReview()
        val a = base
        val first = event("s1", "1", a)
        assertEquals(SendResult.Sent, burst(chat, first))
        assertEquals("SENT", row("s1")?.state)

        val second = event("s2", "1", a + 1_000)
        assertEquals(SendResult.Sent, burst(chat, first, second))
        assertEquals("SENT", row("s2")?.state)
        assertEquals("MAIN_MENU", step())
        assertEquals(1, allOrders().size)
    }

    @Test fun `a batch refused by the temporary send limit does not burn the repeat, so the original and its repeat are decided again next time`() = runBlocking {
        goToReview()
        val a = base
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        try {
            val generation = bindings.get(chat)!!.automationSince
            // Janela de cota datada de 30 s à frente: um lote agora cai em REJECTED (limite temporário), sem pausar a conversa.
            assertEquals(OperationalQuotaResult.ALLOWED, settings.claimOperationalReplyOutcome(chat, a + 30_000L, generation))
            fun processorAt(now: Long) = OperationalMessageProcessor(
                db = db,
                adapter = fake,
                enabled = { true },
                now = { now },
                settings = settings,
                conversationEngine = orderEngine(),
            )
            val original = event("j1", "1", a)
            val repeat = event("j2", "1", a + 1_000)

            assertNull(processorAt(a + 1_500L).process(batch(chat, original, repeat)))
            assertEquals("nada foi gravado", 0, allOrders().size)
            assertFalse("o original não foi processado nem gasto", hasInboundEvent("j1"))
            assertFalse("a repetição não pode ser gasta se o original não foi processado", hasInboundEvent("j2"))
            assertEquals(0, sent().size)

            // Passada a janela, o mesmo retrato é decidido de novo: um pedido, uma confirmação, repetição vista.
            assertEquals(SendResult.Sent, processorAt(a + 40_000L).process(batch(chat, original, repeat)))
            assertEquals(1, allOrders().size)
            assertEquals(1, sent().size)
            assertNull(row("j2"))
            assertTrue(hasInboundEvent("j2"))
        } finally {
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test fun `robot echo between the two 1 keeps both messages`() = runBlocking {
        val summary = goToReview()
        val a = base
        val result = burst(
            chat,
            event("e1", "1", a),
            event("e-echo", summary, a + 1_000, own = true),
            event("e2", "1", a + 2_000),
        )
        assertEquals(SendResult.Sent, result)
        assertFalse("o eco do robô não pausa a conversa", bindings.get(chat)!!.paused)
        assertEquals(1, allOrders().size)
        assertNotNull("sem prova de que a anterior ficou sem resposta, as duas são respondidas", row("e2"))
    }

    // ---------- o lado que NÃO pode perder item: repetição em passo que escolhe/adiciona ----------

    @Test fun `1 and 1 typed ahead at the main menu are BOTH processed`() = runBlocking {
        say(chat, "Oi")
        assertEquals("MAIN_MENU", step())
        val a = base
        assertEquals(SendResult.Sent, burst(chat, event("m1", "1", a), event("m2", "1", a + 1_000)))
        assertNotNull(row("m1"))
        assertNotNull("o segundo 1 escolheu a primeira categoria", row("m2"))
        assertEquals("PRODUCT", step())
    }

    @Test fun `1 and 1 at a product choice step are BOTH processed and the second chooses the next thing`() = runBlocking {
        say(chat, "Oi", "1", "1")
        assertEquals("PRODUCT", step())
        val a = base
        assertEquals(SendResult.Sent, burst(chat, event("c1", "1", a), event("c2", "1", a + 1_000)))
        assertNotNull(row("c1"))
        assertNotNull("o segundo 1 avançou o pedido", row("c2"))
        val control = chatN(1)
        registerLinkedClient(control, "client-control", "Controle")
        say(control, "Oi", "1", "1", "1", "1")
        assertEquals("o lote avança igual a dois lotes seguidos", snapshot(control), snapshot(chat))
    }

    @Test fun `the same number typed twice at the quantity step is processed twice, like two separate messages`() = runBlocking {
        // Acha o passo da quantidade pelo próprio roteiro e repete o mesmo número duas vezes.
        var played = 0
        for (text in untilReview) {
            if (step() == "QUANTITY") break
            say(chat, text)
            played++
        }
        assertEquals("QUANTITY", step())
        val a = base
        assertEquals(SendResult.Sent, burst(chat, event("q1", "3", a), event("q2", "3", a + 1_000)))
        assertNotNull(row("q1"))
        assertNotNull("a segunda quantidade igual também é processada", row("q2"))

        val control = chatN(2)
        registerLinkedClient(control, "client-control", "Controle")
        say(control, *untilReview.take(played).toTypedArray())
        assertEquals("QUANTITY", step(control))
        say(control, "3", "3")
        assertEquals("o lote avança igual a dois lotes seguidos", snapshot(control), snapshot(chat))
    }

    @Test fun `in every step of the order script, 1 and 1 in one batch end exactly like 1 and 1 in two batches, except the summary`() = runBlocking {
        for (k in untilReview.indices) {
            if (untilReview[k] != "1") continue
            val a = chatN(100 + k)
            val b = chatN(200 + k)
            registerLinkedClient(a, "client-a$k", "A$k")
            registerLinkedClient(b, "client-b$k", "B$k")
            val prefix = untilReview.take(k).toTypedArray()
            say(a, *prefix)
            say(b, *prefix)
            val at = base + k * 10_000L
            burst(a, event("a1-$k", "1", at), event("a2-$k", "1", at + 1_000))
            burst(b, event("b1-$k", "1", at))
            burst(b, event("b1-$k", "1", at), event("b2-$k", "1", at + 1_000))
            assertEquals("passo do roteiro k=$k", snapshot(b), snapshot(a))
            assertTrue("a segunda mensagem foi vista (k=$k)", hasInboundEvent("a2-$k"))
        }
    }

    @Test fun `1 then 1 and 1 after another message at the summary never discards the repeats that follow a different message`() = runBlocking {
        goToReview()
        val a = base
        val approving = ApprovingEngine(orderEngine())
        burst(chat, event("x1", "2", a), event("x2", "1", a + 1_000), event("x3", "1", a + 2_000), engine = approving)
        assertTrue("o 1 repetido depois de outra mensagem do mesmo lote nem chega a ser perguntado ao motor: ${approving.asked}", approving.asked.isEmpty())
        assertEquals("nada foi gravado", 0, allOrders().size)
    }

    // ---------- regras do processador (com um motor que aprova toda repetição) ----------

    @Test fun `with an approving engine, the same text with other spacing in the same batch gets one reply`() = runBlocking {
        say(chat, "Oi")
        val a = base
        val approving = ApprovingEngine(orderEngine())
        assertEquals(SendResult.Sent, burst(chat, event("k1", "1", a), event("k2", " 1 ", a + 1_000), engine = approving))
        assertEquals(listOf<String?>(null), approving.asked)
        assertNotNull(row("k1"))
        assertNull(row("k2"))
        assertTrue(hasInboundEvent("k2"))
        assertEquals(a + 1_000, bindings.get(chat)?.lastProcessedAt)
    }

    @Test fun `with an approving engine, different messages are never merged`() = runBlocking {
        say(chat, "Oi")
        val a = base
        val approving = ApprovingEngine(orderEngine())
        burst(chat, event("d1", "1", a), event("d2", "2", a + 1_000), engine = approving)
        assertTrue(approving.asked.isEmpty())
        assertNotNull(row("d1"))
        assertNotNull(row("d2"))
    }

    @Test fun `with an approving engine, a robot echo between the two messages keeps both`() = runBlocking {
        say(chat, "Oi")
        val menu = fake.sent.last().second
        val a = base
        val approving = ApprovingEngine(orderEngine())
        burst(chat, event("o1", "1", a), event("o-echo", menu, a + 1_000, own = true), event("o2", "1", a + 2_000), engine = approving)
        assertTrue(approving.asked.isEmpty())
        assertNotNull(row("o2"))
        assertFalse(bindings.get(chat)!!.paused)
    }

    @Test fun `with an approving engine, a media message between the two never lets the second be discarded`() = runBlocking {
        say(chat, "Oi")
        val a = base
        val approving = ApprovingEngine(orderEngine())
        burst(
            chat,
            event("g1", "1", a),
            event("g-media", "1", a + 1_000, mediaKind = MediaKind.AUDIO),
            event("g2", "1", a + 2_000),
            engine = approving,
        )
        assertTrue(approving.asked.isEmpty())
        assertNotNull(row("g2"))
    }

    @Test fun `with an approving engine, three equal messages in a row leave only the first processed`() = runBlocking {
        say(chat, "Oi")
        val a = base
        val approving = ApprovingEngine(orderEngine())
        burst(chat, event("h1", "1", a), event("h2", "1", a + 1_000), event("h3", "1", a + 2_000), engine = approving)
        assertNotNull(row("h1"))
        assertNull(row("h2"))
        assertNull(row("h3"))
        assertTrue(hasInboundEvent("h2") && hasInboundEvent("h3"))
    }

    // ---------- o motor: a lista do que é redundante ----------

    private suspend fun saveStep(step: OrderStep, updatedAt: Long) {
        RoomOrderSessionStore(db).save(chat, "client", OrderConversationState(step = step, orderKey = "k-${step.name}"), updatedAt)
    }

    @Test fun `restaurant order - the repeated 1 is redundant only on the summary`() = runBlocking {
        val engine = orderEngine()
        for (parte in Parte.entries) {
            val pedido = Pedido(parte = parte, visto = Visto(0L, 100L))
            RoomOrderSessionStore(db).save(chat, "client", OrderConversationState(step = OrderStep.PEDIDO, orderKey = "k", pedido = pedido), base - 1_000L)
            assertEquals("$parte", parte == Parte.RESUMO, engine.isRedundantRepeat(db, chat, "1", null, base))
            assertFalse("$parte", engine.isRedundantRepeat(db, chat, "2", null, base))
        }
    }

    @Test fun `engine allowlist - only the summary with 1 and the just placed order are redundant repeats, in no other step`() = runBlocking {
        val engine = orderEngine()
        val now = base
        for (step in OrderStep.values()) {
            saveStep(step, now - 1_000L)
            for (body in listOf("1", " 1 ", "2", "3", "4", "0", "oi", "sim", "")) {
                val isOne = body.trim() == "1"
                assertEquals(
                    "anterior ainda não processada: $step / '$body'",
                    step == OrderStep.REVIEW && isOne,
                    engine.isRedundantRepeat(db, chat, body, null, now),
                )
                assertEquals(
                    "anterior era uma confirmação de pedido pendente: $step / '$body'",
                    // "Sim" confirma o resumo tanto quanto o "1": repetido, também não é resposta nova.
                    step == OrderStep.COMPLETE && (isOne || body == "sim"),
                    engine.isRedundantRepeat(db, chat, body, "confirm:x|o:pedido", now),
                )
                assertFalse(
                    "anterior era uma resposta comum pendente: $step / '$body'",
                    engine.isRedundantRepeat(db, chat, body, "reply:x", now),
                )
                assertFalse(
                    "anterior era um aviso da loja pendente: $step / '$body'",
                    engine.isRedundantRepeat(db, chat, body, "handoff:x", now),
                )
            }
        }
    }

    @Test fun `engine says no without a saved session and after the conversation timed out`() = runBlocking {
        val engine = orderEngine()
        val now = base
        assertFalse("sem sessão", engine.isRedundantRepeat(db, chat, "1", null, now))
        val timeoutMs = ConversationPreferencesEntity().timeoutMinutes * 60_000L
        saveStep(OrderStep.REVIEW, now - timeoutMs)
        assertTrue("no limite ainda vale", engine.isRedundantRepeat(db, chat, "1", null, now))
        saveStep(OrderStep.REVIEW, now - timeoutMs - 1L)
        assertFalse("passou do tempo: o 1 de uma conversa vencida não confirma nada", engine.isRedundantRepeat(db, chat, "1", null, now))
        saveStep(OrderStep.COMPLETE, now - timeoutMs - 1L)
        assertFalse(engine.isRedundantRepeat(db, chat, "1", "confirm:x|o:pedido", now))
    }
}
