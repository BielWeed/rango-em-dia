package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import java.time.ZoneId
import java.time.ZonedDateTime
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

/** P74 item 1: teto global de 900 respostas/hora preserva fala do dono e alergia/saúde sem mensagem nova ao cliente. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class P74LimiteGlobalTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val inicioJanela: Long = ZonedDateTime.of(2026, 12, 31, 23, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val pico2320: Long = ZonedDateTime.of(2026, 12, 31, 23, 20, 0, 0, zone).toInstant().toEpochMilli()
    private val retomada0020: Long = ZonedDateTime.of(2027, 1, 1, 0, 20, 1, 0, zone).toInstant().toEpochMilli()
    private val chatLucas: String = "wa:" + "a".repeat(64)
    private val chatMaria: String = "wa:" + "b".repeat(64)

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var settings: MessagingSettings
    private lateinit var fake: FakeMessagingAdapter
    private var now: Long = 0L
    private var eventSeq: Int = 0

    @Before
    fun setUp() = runBlocking<Unit> {
        now = inicioJanela
        eventSeq = 0
        settings = MessagingSettings(context, now = { now }).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        context.deleteDatabase(DB_NAME)
        db = Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).build()
        bindings = ConversationBindings(db)
        fake = FakeMessagingAdapter()
        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = zone.id))
        val regAt = inicioJanela - 86_400_000L
        db.dao().saveClient(ClientEntity(id = "c-lucas", name = "Lucas", phone = "", source = "whatsapp", nameConfirmed = true, age18ConfirmedAt = regAt, lgpdNoticeShownAt = regAt, createdAt = regAt))
        db.dao().saveClient(ClientEntity(id = "c-maria", name = "Maria", phone = "", source = "whatsapp", nameConfirmed = true, age18ConfirmedAt = regAt, lgpdNoticeShownAt = regAt, createdAt = regAt))
        bindings.observe(chatLucas, "Lucas", inicioJanela - 60_000L)
        assertTrue(bindings.link(chatLucas, "c-lucas"))
        assertTrue(bindings.resume(chatLucas, 0L))
        bindings.observe(chatMaria, "Maria", inicioJanela - 60_000L)
        assertTrue(bindings.link(chatMaria, "c-maria"))
        assertTrue(bindings.resume(chatMaria, 0L))

        val store = RoomStoreRepository(db)
        store.saveSettings(StoreSettings(storeName = "Pizzaria da Vila", isOpen = true, pixKey = "pix@pizzaria.exemplo"))
        store.saveNeighborhood(Neighborhood(id = "centro", name = "Centro", deliveryFeeCents = 500L))
        val cardapio = CardapioDaCasa(
            cardapios = listOf(Cardapio("pizzas", "Pizzas", TipoCardapio.PRINCIPAL)),
            categorias = listOf(Categoria("cat", "pizzas", "Pizzas")),
            itens = listOf(Item("calabresa", "cat", "Pizza Calabresa", precoCents = 4_800L)),
        )
        // Turno 18h às 02h todos os dias: aberta às 22h25, 23h20 e 00h20.
        val turnos = (1..7).map { Turno("pizzas-$it", "pizzas", it, 1080, 1080, 1560) }
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to turnos })
    }

    @After
    fun tearDown() {
        settings.setListenerConnected(false)
        settings.clearLocalData()
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    private val avisos = mutableListOf<OwnerNotice>()
    private fun assuntos() = avisos.filterIsInstance<OwnerNotice.AssuntoNaEspera>().flatMap { it.assuntos }

    private fun event(body: String, own: Boolean = false, id: String = "ev-${++eventSeq}", time: Long = now) =
        OperationalEvent(eventKey = id, body = body, timestamp = time, own = own, media = false, mediaKind = MediaKind.TEXT)

    private suspend fun sendBatch(chat: String, label: String, vararg events: OperationalEvent): SendResult? {
        var expected: ConversationBinding? = null
        val allowed: suspend () -> Boolean = { settings.operationalEnabled && !settings.paused && settings.listenerConnected }
        val adapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult = deliverOperationalReply(
                bindings = bindings, settings = settings, expected = expected, conversationId = conversationId,
                now = { now }, extraPermitted = { true }, effect = { fake.sent += conversationId to body; SendResult.Sent },
            )
        }
        val result = OperationalMessageProcessor(
            db = db, adapter = adapter, enabled = allowed, now = { now }, onDispatch = { expected = it },
            settings = settings, replyPacing = ReplyPacing.None, onOwnerNotice = { avisos += it },
        ).process(OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, label, events.toList()))
        if (result != null) settings.recordOperationalResult(result)
        return result
    }

    private suspend fun say(chat: String, label: String, body: String, stepMs: Long = 3_000L): SendResult? {
        now += stepMs
        return sendBatch(chat, label, event(body, time = now))
    }

    private suspend fun reachSummary(chat: String = chatLucas, label: String = "Lucas") {
        for (input in listOf("Oi", "1", "1", "1", "1", "Rua das Flores, 120, portão azul", "1", "1")) {
            assertEquals(SendResult.Sent, say(chat, label, input))
        }
        assertEquals(Parte.RESUMO, requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido.parte)
    }

    private fun fillGlobalHourlyTo(target: Int) {
        val missing = target - fake.sent.size
        for (k in 0 until missing) {
            val other = "wa:${(k % 5).toString().repeat(64)}"
            val idx = k / 5
            val at = inicioJanela + (2 + idx / 10) * MessagingSettings.MINUTE_WINDOW_MS + (idx % 10) * 1_000L
            assertEquals(OperationalQuotaResult.ALLOWED, settings.claimOperationalReplyOutcome(other, at, 0L))
        }
        now = pico2320
    }

    private suspend fun allOrders(): List<OrderWithItems> =
        OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).map { requireNotNull(OrderStore(db).order(it.id)) }

    // Caso que quebrava hoje: alergia no lote que estoura o teto global (900/h) era descartada sem anotaCalado
    @Test
    fun loteQueEstouraTetoGlobalSalvaAlergiaSemEnviarMensagemNovaERetomaAs00h20() = runBlocking<Unit> {
        reachSummary(chatLucas, "Lucas")
        fillGlobalHourlyTo(MessagingSettings.MAX_HOURLY_REPLIES)
        val enviadasAntes = fake.sent.size

        assertNull(sendBatch(chatLucas, "Lucas", event("sou alérgico a amendoim", time = now)))

        // Sem mensagem nova ao cliente, teto global continua pausando, mas a alergia foi anotada no pedido guardado.
        assertEquals(enviadasAntes, fake.sent.size)
        assertTrue(settings.pausedOnlyForHourlyLimit())
        assertTrue(allOrders().isEmpty())
        val obs = requireNotNull(RoomOrderSessionStore(db).load(chatLucas)).state.pedido.observacao
        assertTrue("alergia deveria ficar guardada no pedido; observacao='$obs'", "amendoim" in obs.lowercase())

        // Às 00h20m01s de 01/01/2027 a pausa global libera automaticamente e a alergia segue no pedido.
        now = retomada0020
        assertFalse(settings.paused)
        assertEquals(SendResult.Sent, sendBatch(chatLucas, "Lucas", event("Oi", time = now)))
        assertTrue("amendoim" in requireNotNull(RoomOrderSessionStore(db).load(chatLucas)).state.pedido.observacao.lowercase())
    }

    // Caso parecido que NÃO pode mudar: fala do dono durante a pausa do teto pausa a conversa dele
    @Test
    fun falaDoDonoNoTetoGlobalPausaConversaSemEnviarMensagemNova() = runBlocking<Unit> {
        reachSummary(chatLucas, "Lucas")
        fillGlobalHourlyTo(MessagingSettings.MAX_HOURLY_REPLIES)
        val enviadasAntes = fake.sent.size

        // Primeiro estoura o teto com Maria (sem fala do dono) e depois o dono fala na conversa de Lucas durante a pausa.
        assertNull(sendBatch(chatMaria, "Maria", event("Oi", time = now)))
        assertTrue(settings.pausedOnlyForHourlyLimit())
        assertEquals(enviadasAntes, fake.sent.size)

        now = ZonedDateTime.of(2026, 12, 31, 23, 40, 0, 0, zone).toInstant().toEpochMilli()
        assertNull(sendBatch(chatLucas, "Lucas", event("Oi Lucas, já estou olhando seu pedido", own = true, time = now)))
        assertTrue(requireNotNull(bindings.get(chatLucas)).paused)
        assertEquals(enviadasAntes, fake.sent.size)

        // Quando o teto global libera às 00h20, a conversa do Lucas (dono falou às 23h40) segue pausada até 00h40.
        now = retomada0020
        assertFalse(settings.paused)
        assertNull(sendBatch(chatLucas, "Lucas", event("Obrigado", time = now)))
        assertEquals(enviadasAntes, fake.sent.size)
    }

    // Caso parecido 1 que NÃO pode mudar: "1" no resumo estourando o teto não grava pedido sem resposta
    @Test
    fun confirmacaoNoLoteQueEstouraTetoGlobalNaoGravaPedidoSemResposta() = runBlocking<Unit> {
        reachSummary(chatLucas, "Lucas")
        fillGlobalHourlyTo(MessagingSettings.MAX_HOURLY_REPLIES)
        val enviadasAntes = fake.sent.size

        assertNull(sendBatch(chatLucas, "Lucas", event("1", time = now)))
        assertEquals(enviadasAntes, fake.sent.size)
        assertTrue(settings.pausedOnlyForHourlyLimit())
        assertTrue("pedido não pode ser gravado sem resposta", allOrders().isEmpty())
    }

    // Caso parecido 2 que NÃO pode mudar: abaixo de 900 respostas (899) responde e confirma normalmente
    @Test
    fun abaixoDe900RespostasContinuaConfirmandoNormalmente() = runBlocking<Unit> {
        reachSummary(chatLucas, "Lucas")
        fillGlobalHourlyTo(MessagingSettings.MAX_HOURLY_REPLIES - 1)

        assertEquals(SendResult.Sent, sendBatch(chatLucas, "Lucas", event("1", time = now)))
        assertFalse(settings.pausedOnlyForHourlyLimit())
        assertEquals(1, allOrders().size)
    }

    // Caso parecido 3 que NÃO pode mudar: alergia recebida durante a pausa global já ativa continua sendo anotada
    @Test
    fun alergiaDurantePausaGlobalAtivaContinuaAnotadaSemResponder() = runBlocking<Unit> {
        reachSummary(chatLucas, "Lucas")
        reachSummary(chatMaria, "Maria")
        fillGlobalHourlyTo(MessagingSettings.MAX_HOURLY_REPLIES)
        val enviadasAntes = fake.sent.size

        // Lucas dispara a pausa global às 23h20.
        assertNull(sendBatch(chatLucas, "Lucas", event("1", time = now)))
        assertTrue(settings.pausedOnlyForHourlyLimit())

        // Maria envia intolerância às 23h25 já durante a pausa: não responde, mas anota no pedido dela.
        now += 5 * MessagingSettings.MINUTE_WINDOW_MS
        assertNull(sendBatch(chatMaria, "Maria", event("tenho intolerância à lactose", time = now)))
        assertEquals(enviadasAntes, fake.sent.size)
        val obsMaria = requireNotNull(RoomOrderSessionStore(db).load(chatMaria)).state.pedido.observacao
        assertTrue("esperava lactose anotada; observacao='$obsMaria'", "lactose" in obsMaria.lowercase())
    }

    // Quem passou mal na hora em que o teto estoura, sem pedido em montagem: ninguém respondeu, então a casa é avisada.
    @Test
    fun passouMalNoLoteQueEstouraOTetoAvisaACasa() = runBlocking<Unit> {
        fillGlobalHourlyTo(MessagingSettings.MAX_HOURLY_REPLIES)
        avisos.clear()
        assertNull(sendBatch(chatMaria, "Maria", event("passei mal com a comida de ontem", time = now)))
        assertTrue(settings.pausedOnlyForHourlyLimit())
        assertTrue(fake.sent.isEmpty())
        assertEquals(listOf(AssuntoGrave.PASSOU_MAL), assuntos())
    }

    @Test
    fun conversaComumNoLoteQueEstouraOTetoNaoAvisaDeSaude() = runBlocking<Unit> {
        fillGlobalHourlyTo(MessagingSettings.MAX_HOURLY_REPLIES)
        avisos.clear()
        assertNull(sendBatch(chatMaria, "Maria", event("oi, boa noite", time = now)))
        assertTrue(settings.pausedOnlyForHourlyLimit())
        assertTrue(assuntos().isEmpty())
    }

    companion object {
        private const val DB_NAME: String = "p74-limite-global.db"
    }
}
