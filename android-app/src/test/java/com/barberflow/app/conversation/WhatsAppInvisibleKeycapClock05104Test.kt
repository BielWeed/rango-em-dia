package com.barberflow.app.conversation

import android.app.Notification
import android.app.Person
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.CashAnswer
import com.barberflow.app.adega.conversation.OrderConversationState
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.isBackCommand
import com.barberflow.app.adega.conversation.isHumanCommand
import com.barberflow.app.adega.conversation.isMenuCommand
import com.barberflow.app.adega.conversation.normalizeCommand
import com.barberflow.app.adega.conversation.parseCashChange
import com.barberflow.app.adega.conversation.parseMenuNumber
import com.barberflow.app.adega.conversation.parseOrderClientName
import com.barberflow.app.adega.conversation.parseQuantity
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.MotivoRuim
import com.barberflow.app.cardapio.Resposta
import com.barberflow.app.cardapio.lerEscolhas
import com.barberflow.app.cardapio.lerQuantidades
import com.barberflow.app.cardapio.numeroSozinho
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FUTURE_GENERATION_TOLERANCE_MS
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.InboundTurn
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.OperationalNotificationParser
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.TestReplyProcessor
import com.barberflow.app.messaging.adegaRoomEngine
import com.barberflow.app.messaging.sanitizeClientDisplayNameOrNull
import com.barberflow.app.messaging.seedAdegaCatalog
import java.time.LocalDateTime
import java.time.ZoneId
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

/**
 * Regressões TDD do lote 0.5.104 adaptado ao Rango em Dia:
 * 1. OperationalNotificationParser.hasVisibleBody rejeita fillers/tags/VS15 e preserva emojis ZWJ/bandeiras e reações keycap.
 * 2. OrderInputParsing e cardapio-core/Resposta aceitam keycaps com VS-15 (U+FE0E) e ignoram fillers invisíveis.
 * 3. parseClientName, parseOrderClientName, sanitizeClientDisplayNameOrNull e TestReplyProcessor.isTestCommand unificam a sonda invisível.
 * 4. OrderConversationCoordinator.timedOut expira sessões presas no futuro acima de FUTURE_GENERATION_TOLERANCE_MS
 *    mantendo OrderStep.HANDOFF e now < 0L intactos, sem overflow perto de Long.MAX_VALUE.
 * 5. OperationalMessageProcessor (comClienteProvisorio) valida provisionalName com contactDisplayName + isReadableDisplayName + safeTake(40).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WhatsAppInvisibleKeycapClock05104Test {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val familyEmoji = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
    private val coupleKissEmoji = "\uD83D\uDC69\u200D\u2764\uFE0F\u200D\uD83D\uDC8B\u200D\uD83D\uDC68"
    private val womanTechEmoji = "\uD83D\uDC69\u200D\uD83D\uDCBB"
    private val brazilFlagEmoji = "\uD83C\uDDE7\uD83C\uDDF7"
    private val scotlandFlagEmoji =
        "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC73\uDB40\uDC63\uDB40\uDC74\uDB40\uDC7F"

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun chatId(hexDigit: Char): String = "wa:" + hexDigit.toString().repeat(64)

    private fun at(hhmm: String, day: String = "2026-12-18"): Long =
        LocalDateTime.parse("${day}T$hhmm:00").atZone(zone).toInstant().toEpochMilli()

    private fun buildNotification(
        shortcut: String,
        body: String,
        timestamp: Long = 10_000L,
        senderName: String = "Cliente",
        senderKey: String = "peer-$shortcut",
        selfName: String = "Loja",
        selfKey: String = "self",
        ownMessage: Boolean = false,
    ): Notification {
        val self = Person.Builder().setName(selfName).setKey(selfKey).build()
        val sender = if (ownMessage) self else Person.Builder().setName(senderName).setKey(senderKey).build()
        val style = Notification.MessagingStyle(self)
            .addMessage(Notification.MessagingStyle.Message(body, timestamp, sender))
        return Notification.Builder(context, "test")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setShortcutId(shortcut)
            .setStyle(style)
            .build()
    }

    private suspend fun seedAskNameSession(
        conversationId: String,
        clientId: String,
        updatedAt: Long,
        orderKey: String = "ord-keep",
        step: OrderStep = OrderStep.ASK_NAME,
    ) {
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
        seedAdegaCatalog(db)
        dao.saveClient(ClientEntity(id = clientId, name = "Cliente", phone = "", nameConfirmed = false))
        RoomOrderSessionStore(db).save(
            conversationId = conversationId,
            clientId = clientId,
            state = OrderConversationState(step = step, orderKey = orderKey),
            now = updatedAt,
        )
    }

    // ---- 1. OperationalNotificationParser.hasVisibleBody e isNonTextBody ----

    @Test(timeout = 30_000)
    fun `hasVisibleBody rejects invisible fillers unicode tags and VS15 and preserves ZWJ flags and keycap reaction`() {
        val invisibleBodies = listOf(
            "\u3164",
            "\u3164\u3164",
            "\uFFA0",
            "\u115F\u1160",
            "\u2800",
            "\u034F",
            "\u17B4\u17B5",
            "\u180E",
            "\uFE0E",
            "\uFE0F",
            "\u200D",
            "\u20E3",
            "\uDB40\uDC20\uDB40\uDC67",
            "\u3164\uFE0E\u200D\u00A0",
        )
        for ((idx, body) in invisibleBodies.withIndex()) {
            val peerNotification = buildNotification("chat-invis-$idx", body)
            assertNull(
                "corpo invisivel indice=$idx deve ser ignorado",
                OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, peerNotification),
            )
            val ownNotification = buildNotification("chat-invis-own-$idx", body, ownMessage = true)
            assertNull(
                "fala propria invisivel indice=$idx deve falhar fechado",
                OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, ownNotification),
            )
        }

        val invisibleSenderLabel = OperationalNotificationParser.parse(
            "com.whatsapp.w4b",
            7L,
            buildNotification("chat-invis-label", "Oi", senderName = "\u3164\uFFA0\uFE0E"),
        )
        assertNotNull(invisibleSenderLabel)
        assertEquals("Conversa", invisibleSenderLabel!!.displayLabel)

        val visibleBodies = listOf(
            familyEmoji,
            coupleKissEmoji,
            brazilFlagEmoji,
            scotlandFlagEmoji,
            "\u3164Oi\uFE0E",
            "\uFFA0Quero pedir\u2800",
        )
        for ((idx, body) in visibleBodies.withIndex()) {
            val batch = OperationalNotificationParser.parse(
                "com.whatsapp.w4b",
                7L,
                buildNotification("chat-vis-$idx", body),
            )
            assertNotNull("corpo visivel indice=$idx deve ser preservado", batch)
            assertEquals(body, batch!!.events.single().body)
        }

        // Regressao da armadilha: isNonTextBody precisa preservar U+20E3 para reconhecer reacao keycap.
        val keycapReaction = OperationalNotificationParser.parse(
            "com.whatsapp.w4b",
            7L,
            buildNotification("chat-keycap-react", "Reagiu com 1\uFE0F\u20E3 a uma foto"),
        )
        assertNotNull(keycapReaction)
        val reactionEvent = keycapReaction!!.events.single()
        assertTrue(reactionEvent.media)
        assertTrue(reactionEvent.mediaFromBodyOnly)
    }

    // ---- 2. OrderInputParsing e cardapio-core/Resposta (keycap VS-15 e fillers invisíveis) ----

    @Test(timeout = 30_000)
    fun `OrderInputParsing and cardapio Resposta accept VS15 keycaps and strip invisible fillers`() {
        // OrderInputParsing
        assertEquals(1, parseMenuNumber("1\uFE0E\u20E3"))
        assertEquals(0, parseMenuNumber("0\uFE0E\u20E3"))
        assertEquals(12, parseMenuNumber("1\uFE0E\u20E32\uFE0E\u20E3"))
        assertEquals(1, parseMenuNumber("*1\uFE0E\u20E3*"))
        assertEquals(1, parseMenuNumber("\u31641\uFE0E\u20E3\uFFA0"))
        assertEquals(9, parseMenuNumber("opção 9\uFE0E\u20E3!"))
        assertEquals(10, parseMenuNumber("\u3164\uD83D\uDD1F\uFE0E"))
        assertNull(parseMenuNumber("\u3164\uFE0E\u20E3"))
        assertNull(parseMenuNumber("1\uFE0E\u20E3 lanche"))
        assertTrue(HumanWaiting.isReturnCommand("0\uFE0E\u20E3"))
        assertTrue(HumanWaiting.isReturnCommand("\u31640\uFE0E\u20E3\u200B"))

        assertEquals(2, parseQuantity("2\uFE0E\u20E3"))
        assertEquals(10, parseQuantity("\u3164\uD83D\uDD1F\uFE0E"))
        assertEquals(3, parseQuantity("\uFFA0*3*\u2800"))
        assertNull(parseQuantity("\u3164\uFE0E"))
        assertNull(parseQuantity("0\uFE0E\u20E3"))

        assertEquals(CashAnswer.NoChange, parseCashChange("1\uFE0E\u20E3"))
        assertEquals(CashAnswer.NoChange, parseCashChange("\u3164sem troco\u200B"))
        assertEquals(CashAnswer.Amount(5_000L), parseCashChange("\uFFA0troco pra 50\uFE0E"))

        assertEquals("menu", normalizeCommand("\u3164menu\u3164"))
        assertEquals("atendente", normalizeCommand("\uFFA0atendente\uFE0E"))
        assertEquals("voltar", normalizeCommand("\u2800voltar\u115F"))
        assertEquals("", normalizeCommand("\u3164\uFFA0\uFE0E\uDB40\uDC20"))
        assertTrue(isMenuCommand(normalizeCommand("\u3164menu\u3164"), "\u3164menu\u3164"))
        assertTrue(isMenuCommand(normalizeCommand("0\uFE0E\u20E3"), "0\uFE0E\u20E3"))
        assertTrue(isHumanCommand(normalizeCommand("\uFFA0atendente\uFE0E")))
        assertTrue(isBackCommand(normalizeCommand("\u2800voltar\u115F")))

        // cardapio-core/Resposta.kt
        assertEquals(1, numeroSozinho("1\uFE0E\u20E3"))
        assertEquals(0, numeroSozinho("0\uFE0E\u20E3"))
        assertEquals(12, numeroSozinho("1\uFE0E\u20E32\uFE0E\u20E3"))
        assertEquals(3, numeroSozinho("\u3164*3\uFE0E\u20E3*\uFFA0"))
        assertEquals(10, numeroSozinho("\u3164\uD83D\uDD1F\uFE0E"))
        assertNull(numeroSozinho("\u3164\uFFA0\uFE0E"))
        assertNull(numeroSozinho("\u20E3"))

        assertEquals(
            Resposta.Numeros(listOf(1, 2)),
            lerEscolhas(listOf("\u31641\uFE0E\u20E3 e 2\uFE0E\u20E3\u200B"), opcoes = 5, limite = Limite(1, 3)),
        )
        assertEquals(
            Resposta.Menu,
            lerEscolhas(listOf("\u31640\uFE0E\u20E3\uFFA0"), opcoes = 5, limite = Limite(1, 3)),
        )
        assertEquals(
            Resposta.Nenhum,
            lerEscolhas(listOf("\u3164nenhum\u200B"), opcoes = 5, limite = Limite(0, 3)),
        )
        assertEquals(
            Resposta.Ruim(MotivoRuim.NAO_ENTENDI),
            lerEscolhas(listOf("\u3164\uFFA0\uFE0E"), opcoes = 5, limite = Limite(1, 3)),
        )

        assertEquals(
            Resposta.Numeros(listOf(2)),
            lerQuantidades(listOf("\u31642\uFE0E\u20E3\uFFA0"), esperadas = 1),
        )
        assertEquals(
            Resposta.Numeros(listOf(2)),
            lerQuantidades(listOf("\u31642x\u200B"), esperadas = 1),
        )
        assertEquals(
            Resposta.Menu,
            lerQuantidades(listOf("\u31640\uFE0E\u20E3"), esperadas = 1),
        )
    }

    // ---- 3. ClientNames, parseOrderClientName, MessagingSettings (sanitize e TestReplyProcessor) ----

    @Test(timeout = 30_000)
    fun `parseClientName sanitizeClientDisplayNameOrNull and TestReplyProcessor reject invisible fillers and masked wa prefix`() {
        val rejected = listOf(
            "\u3164\u3164",
            "\uFFA0",
            "\u115F\u1160",
            "\u2800",
            "\uFE0E\uFE0F",
            "\uDB40\uDC20\uDB40\uDC67",
            "\u3164wa:123",
            "\uFFA0WA:abc",
        )
        for (sample in rejected) {
            assertNull("parseClientName deve rejeitar amostra invisivel/tecnica", parseClientName(sample))
            assertNull("parseOrderClientName deve rejeitar amostra invisivel/tecnica", parseOrderClientName(sample))
            assertNull("sanitizeClientDisplayNameOrNull deve rejeitar amostra invisivel/tecnica", sanitizeClientDisplayNameOrNull(sample))
        }

        assertNull(parseClientName("\u3164oi\u3164"))
        assertNull(parseClientName("\uFFA0menu\uFE0E"))
        assertNull(parseOrderClientName("\u3164cardapio\u3164"))

        assertEquals("Ana", parseClientName("\u3164Ana\u3164"))
        assertEquals("João Silva", parseClientName("\uFFA0João\u2800 Silva\uFE0E"))
        assertEquals("Maria Clara", parseClientName("\u115FMaria\u1160 Clara"))
        assertEquals("Ana", parseOrderClientName("\u3164Ana\u3164"))

        assertEquals("Ana $womanTechEmoji", sanitizeClientDisplayNameOrNull("  Ana $womanTechEmoji  "))

        assertTrue(TestReplyProcessor.isTestCommand("teste adega flow"))
        assertTrue(TestReplyProcessor.isTestCommand("\u3164teste adega flow\u3164"))
        assertTrue(TestReplyProcessor.isTestCommand("\uFFA0*teste adega flow!*\uFE0E"))
        assertFalse(TestReplyProcessor.isTestCommand("\u3164\u3164"))
        assertFalse(TestReplyProcessor.isTestCommand("outro comando"))
    }

    // ---- 4. OrderConversationCoordinator.timedOut com updatedAt no futuro + keycap VS-15 ----

    @Test(timeout = 30_000)
    fun `OrderConversationCoordinator expires session stuck in future beyond tolerance and preserves HANDOFF and negative now`() = runBlocking {
        val engine = adegaRoomEngine()
        val coordinator = engine.open(db) { false }
        val baseNow = at("20:00")

        // 1) Borda exata (stored.updatedAt - now == FUTURE_GENERATION_TOLERANCE_MS): mantem sessao.
        val chatBoundary = chatId('2')
        seedAskNameSession(chatBoundary, "c-fut-bound", updatedAt = baseNow + FUTURE_GENERATION_TOLERANCE_MS)
        coordinator.process(
            InboundTurn("ev-fut-bound", chatBoundary, "c-fut-bound", "Maria Silva", MediaKind.TEXT, baseNow),
            preservePendingPrompt = true,
        )
        assertTrue("na fronteira exata de 10 min, o nome deve ser confirmado", requireNotNull(db.dao().client("c-fut-bound")).nameConfirmed)
        assertEquals("ord-keep", RoomOrderSessionStore(db).load(chatBoundary)?.state?.orderKey)

        // 2) Borda + 1ms: expira sessao.
        val chatPlusOne = chatId('3')
        seedAskNameSession(chatPlusOne, "c-fut-plus1", updatedAt = baseNow + FUTURE_GENERATION_TOLERANCE_MS + 1L)
        coordinator.process(
            InboundTurn("ev-fut-plus1", chatPlusOne, "c-fut-plus1", "Maria Silva", MediaKind.TEXT, baseNow),
            preservePendingPrompt = true,
        )
        assertFalse("1 ms alem da tolerancia deve expirar a sessao", requireNotNull(db.dao().client("c-fut-plus1")).nameConfirmed)
        val plusOneSession = requireNotNull(RoomOrderSessionStore(db).load(chatPlusOne))
        assertEquals(OrderStep.ASK_NAME, plusOneSession.state.step)
        assertNotEquals("ord-keep", plusOneSession.state.orderKey)

        // 3) +3h no futuro: expira sessao.
        val chatThreeHours = chatId('4')
        seedAskNameSession(chatThreeHours, "c-fut-3h", updatedAt = baseNow + 3L * 3_600_000L)
        coordinator.process(
            InboundTurn("ev-fut-3h", chatThreeHours, "c-fut-3h", "Maria Silva", MediaKind.TEXT, baseNow),
            preservePendingPrompt = true,
        )
        assertFalse(requireNotNull(db.dao().client("c-fut-3h")).nameConfirmed)
        assertNotEquals("ord-keep", RoomOrderSessionStore(db).load(chatThreeHours)?.state?.orderKey)

        // 4) Long.MAX_VALUE com now = 0L: expira sem overflow.
        val chatMaxZero = chatId('5')
        seedAskNameSession(chatMaxZero, "c-fut-max0", updatedAt = Long.MAX_VALUE)
        coordinator.process(
            InboundTurn("ev-fut-max0", chatMaxZero, "c-fut-max0", "Maria Silva", MediaKind.TEXT, 0L),
            preservePendingPrompt = true,
        )
        assertFalse(requireNotNull(db.dao().client("c-fut-max0")).nameConfirmed)
        assertNotEquals("ord-keep", RoomOrderSessionStore(db).load(chatMaxZero)?.state?.orderKey)

        // 5) OrderStep.HANDOFF com updatedAt muito no futuro permanece HANDOFF intacto.
        val chatHandoff = chatId('6')
        seedAskNameSession(
            chatHandoff,
            "c-fut-handoff",
            updatedAt = baseNow + 3L * 3_600_000L,
            orderKey = "ord-handoff",
            step = OrderStep.HANDOFF,
        )
        val handoffResult = coordinator.process(
            InboundTurn("ev-fut-handoff", chatHandoff, "c-fut-handoff", "Oi", MediaKind.TEXT, baseNow),
            preservePendingPrompt = true,
        )
        assertNull(handoffResult.reply)
        val handoffSession = requireNotNull(RoomOrderSessionStore(db).load(chatHandoff))
        assertEquals(OrderStep.HANDOFF, handoffSession.state.step)
        assertEquals("ord-handoff", handoffSession.state.orderKey)

        // 6) now < 0L com updatedAt == Long.MAX_VALUE mantem sessao sem expirar.
        val chatNegNow = chatId('7')
        seedAskNameSession(chatNegNow, "c-fut-neg", updatedAt = Long.MAX_VALUE)
        coordinator.process(
            InboundTurn("ev-fut-neg", chatNegNow, "c-fut-neg", "Maria Silva", MediaKind.TEXT, -1_000L),
            preservePendingPrompt = true,
        )
        assertTrue("now < 0L nunca deve expirar a sessao", requireNotNull(db.dao().client("c-fut-neg")).nameConfirmed)
        assertEquals("ord-keep", RoomOrderSessionStore(db).load(chatNegNow)?.state?.orderKey)
    }

    // ---- 5. OperationalMessageProcessor provisionalName ----

    @Test(timeout = 30_000)
    fun `OperationalMessageProcessor provisionalName rejects filler-truncated and masked wa labels and preserves readable ZWJ name`() = runBlocking {
        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
        seedAdegaCatalog(db)
        val bindings = ConversationBindings(db)
        val clock = at("20:00")

        suspend fun runProvisionalCase(chatHex: Char, label: String, eventId: String): String {
            val id = chatId(chatHex)
            bindings.observe(id, label, clock - 2_000L)
            val adapter = FakeMessagingAdapter()
            val processor = OperationalMessageProcessor(
                db = db,
                adapter = adapter,
                enabled = { true },
                now = { clock },
                conversationEngine = adegaRoomEngine(),
            )
            val batch = OperationalBatch(
                identityHash = id,
                identitySource = OperationalIdentitySource.SHORTCUT,
                displayLabel = label,
                events = listOf(
                    OperationalEvent(
                        eventKey = eventId,
                        body = "oi",
                        timestamp = clock - 1_000L,
                        own = false,
                    ),
                ),
            )
            assertEquals(SendResult.Sent, processor.process(batch))
            val linkedClientId = requireNotNull(db.dao().messagingBinding(id)?.clientId)
            return requireNotNull(db.dao().client(linkedClientId)).name
        }

        assertEquals("Cliente WhatsApp", runProvisionalCase('a', "\u3164".repeat(40) + "Ana", "ev-prov-1"))
        assertEquals("Cliente WhatsApp", runProvisionalCase('b', "\u3164".repeat(39) + "wa:123", "ev-prov-2"))
        assertEquals("Cliente WhatsApp", runProvisionalCase('c', "\u3164".repeat(36) + "wa:123456", "ev-prov-3"))
        assertEquals("Cliente WhatsApp", runProvisionalCase('d', "\u3164\uFFA0\u115F\u1160\u2800", "ev-prov-4"))
        assertEquals("Cliente WhatsApp", runProvisionalCase('e', "wa:abcdef", "ev-prov-5"))

        val readableZwj = "Ana $womanTechEmoji"
        val keptName = runProvisionalCase('f', readableZwj, "ev-prov-6")
        assertEquals(readableZwj, keptName)
        assertTrue(keptName.contains('\u200D'))
    }
}
