package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.WhatsAppTestNotifications.customer
import com.barberflow.app.messaging.WhatsAppTestNotifications.own
import com.barberflow.app.messaging.WhatsAppTestNotifications.ownAttachment
import com.barberflow.app.messaging.WhatsAppTestNotifications.parse
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class TruncatedEchoRecognitionTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val clock: Long = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var fake: FakeMessagingAdapter
    private lateinit var chat: String
    private var t: Long = clock
    private var seq: Int = 0

    private val pizza26FlavorsBody: String = buildString {
        append("🍕 *Escolha o 2º sabor da Pizza Grande (2 sabores)*\n\n")
        val flavors = listOf(
            "Calabresa com Cebola Roxa" to "R$ 74,90",
            "Mussarela Especial da Casa" to "R$ 72,90",
            "Frango com Catupiry Original" to "R$ 82,90",
            "Portuguesa Tradicional Completa" to "R$ 84,90",
            "Quatro Queijos Artesanal" to "R$ 86,90",
            "Margherita com Manjericão Fresco" to "R$ 76,90",
            "Pepperoni Americano Crocante" to "R$ 89,90",
            "Bacon com Milho e Cheddar" to "R$ 85,90",
            "Lombo Canadense com Abacaxi" to "R$ 83,90",
            "Atum Sólido com Cebola" to "R$ 81,90",
            "Napolitana com Parmesão" to "R$ 77,90",
            "Toscana com Pimenta Biquinho" to "R$ 84,90",
            "Baiana Picante com Ovos" to "R$ 82,90",
            "Palmito com Mussarela e Orégano" to "R$ 83,90",
            "Carne Seca com Catupiry" to "R$ 92,90",
            "Strogonoff de Carne com Batata Palha" to "R$ 94,90",
            "Strogonoff de Frango Cremoso" to "R$ 89,90",
            "Filé Mignon com Alho Dourado" to "R$ 98,90",
            "Camarão ao Molho Cremoso" to "R$ 99,90",
            "Rúcula com Tomate Seco" to "R$ 86,90",
            "Brócolis com Bacon e Alho" to "R$ 84,90",
            "Milho Verde com Catupiry" to "R$ 79,90",
            "Cinco Queijos com Gorgonzola" to "R$ 91,90",
            "Vegetariana Especial da Horta" to "R$ 80,90",
            "Moda da Casa com Azeitonas" to "R$ 88,90",
            "Chocolate ao Leite com Morango" to "R$ 79,90",
        )
        flavors.forEachIndexed { idx, (name, price) ->
            append("*${idx + 1}*  $name · $price\n")
        }
        append("\n*27*  Voltar ao menu principal\n")
        append("Mande o número do sabor desejado 🍕")
    }

    private fun processor() = OperationalMessageProcessor(
        db = db,
        adapter = fake,
        enabled = { true },
        now = { t },
        conversationEngine = adegaRoomEngine(),
    )

    private fun hasInboundEvent(eventKey: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
        ).use { cursor -> cursor.moveToFirst() }

    private fun event(
        id: String,
        body: String,
        own: Boolean = false,
        time: Long = t,
        media: Boolean = false,
        mediaKind: MediaKind = if (media) MediaKind.OTHER else MediaKind.TEXT,
        mediaFromBodyOnly: Boolean = false,
    ) = OperationalEvent(id, body, time, own, media, mediaKind, mediaFromBodyOnly)

    private fun batch(vararg events: OperationalEvent) =
        OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, "Gabriel", events.toList())

    @Before
    fun setup() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        bindings = ConversationBindings(db)
        fake = FakeMessagingAdapter()
        t = clock
        seq = 0
        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Manaus"))
        seedAdegaCatalog(db)
        db.dao().saveClient(ClientEntity("client", "Gabriel", ""))

        chat = parse(context, customer("Oi", clock - 60_000L)).identityHash
        bindings.observe(chat, "Gabriel", clock - 60_000L)
        assertTrue(bindings.link(chat, "client"))
        assertTrue(bindings.resume(chat, 0))
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `pizza 26 flavors truncated at 500 chars with ellipsis is recognized as echo and customer 24 is answered`() = runBlocking<Unit> {
        assertTrue(
            "mensagem real de 26 sabores tem ~1100-1500 chars (< 4000)",
            pizza26FlavorsBody.length in 1000..1800 && pizza26FlavorsBody.length < MAX_OUTBOUND_BODY_LENGTH,
        )
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity("sent-pizza-26", chat, pizza26FlavorsBody, "sent-pizza-26", state = "SENT", attempts = 1, createdAt = t - 2_000L),
            ),
        )

        // WhatsApp renderiza negrito sem '*' e entrega a notificação truncada em ~500 chars com '…'.
        val renderedWithoutStars = pizza26FlavorsBody.replace("*", "")
        val truncated500 = renderedWithoutStars.take(500).trimEnd() + "…"

        t += 5_000L
        val incomingBatch = parse(context, own(truncated500, t - 1_000L), customer("24", t))
        val echoEvent = incomingBatch.events.single { it.own }
        val result = processor().process(incomingBatch)

        assertEquals("cliente '24' deve ser respondido normalmente", SendResult.Sent, result)
        assertFalse("eco truncado em ~500 chars não pode pausar a conversa", bindings.get(chat)!!.paused)
        assertTrue("eco truncado deve ser registrado como visto", hasInboundEvent(echoEvent.eventKey))
        assertEquals("o robô deve enviar resposta ao '24'", 1, fake.sent.size)
    }

    @Test
    fun `pizza 26 flavors truncated at 1024 chars across WhatsApp and OEM variants is recognized as echo`() = runBlocking<Unit> {
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity("sent-pizza-variants", chat, pizza26FlavorsBody, "sent-pizza-variants", state = "SENT", attempts = 1, createdAt = t - 2_000L),
            ),
        )

        val rendered = pizza26FlavorsBody.replace("*", "")
        val cut1024 = rendered.take(1024).trimEnd()
        val midWordIndex = rendered.indexOf("Vegetariana") + "Vegetarian".length
        val lineEndIndex = rendered.indexOf("\n*5*".replace("*", ""))
        val variants = listOf(
            "1024 + …" to "$cut1024…",
            "1024 + ..." to "$cut1024...",
            "1024 + … Ler mais" to "$cut1024… Ler mais",
            "1024 + ... read more" to "$cut1024 ... read more",
            "1024 + … Ver mais" to "$cut1024… Ver mais",
            "1024 + ... See more" to "$cut1024... See more",
            "1024 + … Leer más" to "$cut1024… Leer más",
            "1024 + ... Leer mas" to "$cut1024... Leer mas",
            "1024 hard cut" to cut1024,
            "1024 + high surrogate + …" to "$cut1024\uD83C…",
            "1024 + U+FFFD hard cut" to "$cut1024\uFFFD",
            "1024 + high surrogate hard cut" to "$cut1024\uD83C",
            "mid-word glued to …" to rendered.substring(0, midWordIndex) + "…",
            "blank line before …" to rendered.substring(0, lineEndIndex) + "\n\n…",
        )

        for ((label, truncatedBody) in variants) {
            t += 5_000L
            val echoBatch = parse(context, own(truncatedBody, t - 500L))
            val echoEvent = echoBatch.events.single { it.own }
            assertNull(processor().process(echoBatch))
            assertFalse("variante '$label' deve ser reconhecida como eco do robô", bindings.get(chat)!!.paused)
            assertTrue("variante '$label' deve ser gravada em inbound_events", hasInboundEvent(echoEvent.eventKey))
        }
    }

    @Test
    fun `long manual notify truncated with ellipsis is recognized as echo when chat is not waiting`() = runBlocking<Unit> {
        val longManualNotice = "Seu pedido *#42* acabou de sair para entrega com o motoboy Carlos. " +
            "Por favor, fique atento ao interfone e ao telefone cadastrado porque a entrega chegará em cerca de 15 minutos no endereço informado."
        ManualNotifyEcho.record(db, chat, longManualNotice, now = t - 2_000L)

        val truncated = longManualNotice.replace("*", "").take(90) + "…"
        t += 2_000L
        val result = processor().process(batch(event("manual-trunc", truncated, own = true, time = t)))

        assertNull(result)
        assertFalse("aviso manual longo truncado fora de espera não pode pausar", bindings.get(chat)!!.paused)
        assertTrue(hasInboundEvent("manual-trunc"))
    }

    @Test
    fun `long refusal notice truncated with ellipsis ends store wait without pausing`() = runBlocking<Unit> {
        val waitingAt = t - 60_000L
        db.dao().saveMessagingBinding(
            db.dao().messagingBinding(chat)!!.copy(
                attentionReason = AttentionReason.HUMAN.name,
                attentionAt = waitingAt,
            ),
        )
        db.dao().saveConversation(ConversationSessionEntity(chat, "client", "HANDOFF", waitingAt, "espera"))

        val longRefusal = "*Seu pedido #42 foi cancelado pela loja* porque o ingrediente principal acabou agora à noite. " +
            "Se quiser escolher outro item do cardápio, basta responder *0* nesta conversa que o atendimento automático continua na hora."
        ManualNotifyEcho.record(db, chat, longRefusal, now = t - 5_000L, refusal = true)

        val truncatedRefusal = longRefusal.replace("*", "").take(100) + "… Ler mais"
        t += 5_000L
        val result = processor().process(
            batch(
                event("refusal-trunc", truncatedRefusal, own = true, time = t - 1_000L),
                event("after-refusal", "Oi", own = false, time = t),
            ),
        )

        val binding = requireNotNull(bindings.get(chat))
        assertFalse("recusa longa truncada não pode pausar a conversa", binding.paused)
        assertNull("recusa longa truncada deve encerrar a espera pela loja", binding.attentionReason)
        assertEquals("após a recusa truncada, o robô volta a responder ao cliente", SendResult.Sent, result)
        assertEquals(1, fake.sent.size)
    }

    @Test
    fun `human speech safety controls - short messages and short prefixes always pause`() = runBlocking<Unit> {
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity("sent-pizza-guard", chat, pizza26FlavorsBody, "sent-pizza-guard", state = "SENT", attempts = 1, createdAt = t - 2_000L),
            ),
        )
        val rendered = pizza26FlavorsBody.replace("*", "").replace("  ", " ")
        val humanSamples = listOf(
            "curta Ok" to "Ok",
            "saudacao curta" to "Olá, Gabriel!",
            "frase curta com reticencias" to "Já estou vendo...",
            "prefixo 45 chars com ..." to (rendered.take(45) + "..."),
            "prefixo 59 chars com …" to (rendered.take(59) + "…"),
            "prefixo 50 chars sem reticencias" to rendered.take(50),
            "prefixo 119 chars sem reticencias" to rendered.take(119),
            "prefixo 65 chars com Ler mais sem reticencias" to (rendered.take(65) + " Ler mais"),
        )

        for ((label, ownText) in humanSamples) {
            t += 5_000L
            val repliesBefore = fake.sent.size
            val result = processor().process(
                batch(
                    event("human-${++seq}", ownText, own = true, time = t - 500L),
                    event("client-${seq}", "Oi", own = false, time = t),
                ),
            )
            assertNull("fala humana '$label' não pode gerar resposta", result)
            assertTrue("fala humana '$label' TEM que pausar a conversa", bindings.get(chat)!!.paused)
            assertEquals("fala humana '$label' bloqueia resposta ao cliente", repliesBefore, fake.sent.size)
            assertTrue(bindings.resume(chat, t))
        }
    }

    @Test
    fun `human speech safety controls - modified copy, unrelated long text, equal length with ellipsis and attachment pause`() = runBlocking<Unit> {
        val exact120 = "A".repeat(120)
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity("sent-pizza-guard-2", chat, pizza26FlavorsBody, "sent-pizza-guard-2", state = "SENT", attempts = 1, createdAt = t - 3_000L),
            ),
        )
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity("sent-exact-120", chat, exact120, "sent-exact-120", state = "SENT", attempts = 1, createdAt = t - 2_000L),
            ),
        )
        val rendered = pizza26FlavorsBody.replace("*", "").replace("  ", " ")
        val modifiedCopy = rendered.take(150) + " já mando"
        val unrelatedLong = "Oi Gabriel, desculpa a demora aqui na cozinha! Estamos finalizando dois pedidos grandes do salão mas o seu já vai entrar no forno nos próximos minutos e assim que sair com o motoboy eu te aviso por aqui mesmo, combinado?"

        val cases = listOf(
            "copia 150 chars + ja mando" to modifiedCopy,
            "fala humana longa diferente 200+ chars" to unrelatedLong,
            "mensagem igual inteira 120 chars + reticencias" to "$exact120...",
        )

        for ((label, ownText) in cases) {
            t += 5_000L
            val result = processor().process(
                batch(
                    event("human-long-${++seq}", ownText, own = true, time = t - 500L),
                    event("client-long-$seq", "Oi", own = false, time = t),
                ),
            )
            assertNull(result)
            assertTrue("caso '$label' TEM que pausar a conversa", bindings.get(chat)!!.paused)
            assertTrue(bindings.resume(chat, t))
        }

        // Anexo real carregando o texto truncado do eco ainda pausa.
        t += 5_000L
        val truncated = rendered.take(500) + "…"
        assertNull(
            processor().process(
                parse(context, ownAttachment(truncated, t - 500L), customer("24", t)),
            ),
        )
        assertTrue("anexo real com texto de eco truncado ainda TEM que pausar", bindings.get(chat)!!.paused)
    }

    @Test
    fun `cancelled without confirm or handoff prefix and pending outbox rows are never truncated echo`() = runBlocking<Unit> {
        val truncated500 = pizza26FlavorsBody.replace("*", "").take(500).trimEnd() + "…"

        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity(
                    id = "cancelled-long",
                    conversationId = chat,
                    body = pizza26FlavorsBody,
                    deduplicationKey = "reply:cancelled-long",
                    state = "CANCELLED",
                    attempts = 1,
                    createdAt = t - 2_000L,
                ),
            ),
        )
        t += 5_000L
        assertNull(
            processor().process(
                batch(
                    event("own-cancelled-long", truncated500, own = true, time = t - 500L),
                    event("after-cancelled-long", "24", own = false, time = t),
                ),
            ),
        )
        assertTrue("linha CANCELLED sem confirm:/handoff: nunca conta como eco truncado", bindings.get(chat)!!.paused)
        assertTrue(fake.sent.isEmpty())

        assertTrue(bindings.resume(chat, t))
        assertNotEquals(
            -1L,
            db.dao().enqueue(
                OutboxEntity(
                    id = "pending-long",
                    conversationId = chat,
                    body = pizza26FlavorsBody,
                    deduplicationKey = "reply:pending-long",
                    state = "PENDING",
                    attempts = 0,
                    createdAt = t + 500L,
                ),
            ),
        )
        t += 5_000L
        assertNull(
            processor().process(
                batch(
                    event("own-pending-long", truncated500, own = true, time = t - 500L),
                    event("after-pending-long", "24", own = false, time = t),
                ),
            ),
        )
        assertTrue("linha PENDING nunca conta como eco truncado", bindings.get(chat)!!.paused)
        assertEquals("CANCELLED", db.dao().outboxMessage("pending-long")?.state)
        assertTrue(fake.sent.isEmpty())
    }

    @Test
    fun `matchesOutboundEcho enforces exact thresholds and edge boundaries`() {
        val sent200 = "B".repeat(200)
        fun norm(text: String): String = OperationalMessageProcessor.normalizeBody(text)
        fun match(sentRaw: String, incomingNormalized: String): Boolean =
            OperationalMessageProcessor.matchesOutboundEcho(sentRaw, incomingNormalized)

        // Entradas vazias nunca casam
        assertFalse(match("", norm("qualquer")))
        assertFalse(match(sent200, ""))
        assertFalse(match("***", norm("algo")))

        // Igualdade exata e teto MAX_OUTBOUND_BODY_LENGTH
        assertTrue(match("Ok", norm("Ok")))
        val oversized = "Z".repeat(MAX_OUTBOUND_BODY_LENGTH + 300)
        assertTrue(match(oversized, norm(truncateOutboundBody(oversized))))

        // Limiar exato com truncamento explícito: 59 rejeita, 60 aceita
        assertFalse(match(sent200, norm("B".repeat(59) + "…")))
        assertFalse(match(sent200, norm("B".repeat(59) + "...")))
        assertTrue(match(sent200, norm("B".repeat(60) + "…")))
        assertTrue(match(sent200, norm("B".repeat(60) + "...")))
        assertTrue(match(sent200, norm("B".repeat(60) + "… Ler mais")))
        assertTrue(match(sent200, norm("B".repeat(60) + "...\nRead More")))
        assertTrue(match(sent200, norm("B".repeat(60) + "… Ver mais")))
        assertTrue(match(sent200, norm("B".repeat(60) + "... See more")))
        assertTrue(match(sent200, norm("B".repeat(60) + "… Leer más")))
        assertTrue(match(sent200, norm("B".repeat(60) + "... LEER MÁS")))
        assertTrue(match(sent200, norm("B".repeat(60) + "... Leer mas")))

        // Marcadores de expansão SEM reticências não reduzem o limiar nem removem o sufixo
        assertFalse(match(sent200, norm("B".repeat(65) + " Ler mais")))
        assertFalse(match(sent200, norm("B".repeat(130) + " Read more")))
        assertFalse(match(sent200, norm("B".repeat(65) + " Ver mais")))
        assertFalse(match(sent200, norm("B".repeat(65) + " See more")))
        assertFalse(match(sent200, norm("B".repeat(65) + " Leer más")))
        assertFalse(match(sent200, norm("B".repeat(65) + " Leer mas")))
        assertFalse(match(sent200, norm("B".repeat(59) + "… Ver mais")))
        assertFalse(match(sent200, norm("B".repeat(59) + "... See more")))
        assertFalse(match(sent200, norm("B".repeat(59) + "… Leer más")))

        // Limiar exato em corte seco (sem reticências): 119 rejeita, 120 aceita
        assertFalse(match(sent200, norm("B".repeat(119))))
        assertTrue(match(sent200, norm("B".repeat(120))))

        // sent.length precisa ser estritamente maior que prefix.length
        assertFalse(match("B".repeat(60), norm("B".repeat(60) + "…")))
        assertFalse(match("B".repeat(120), norm("B".repeat(120) + "...")))
        assertTrue(match("B".repeat(61), norm("B".repeat(60) + "…")))
        assertTrue(match("B".repeat(121), norm("B".repeat(120))))

        // High surrogate partido e U+FFFD no fim do corte
        assertTrue(match(sent200, norm("B".repeat(60) + "\uD83C…")))
        assertTrue(match(sent200, norm("B".repeat(60) + "\uFFFD...")))
        assertTrue(match(sent200, norm("B".repeat(120) + "\uD83C")))
        assertTrue(match(sent200, norm("B".repeat(120) + "\uFFFD")))
        assertFalse(match(sent200, norm("B".repeat(59) + "\uD83C…")))
        assertFalse(match(sent200, norm("B".repeat(119) + "\uFFFD")))
    }
}
