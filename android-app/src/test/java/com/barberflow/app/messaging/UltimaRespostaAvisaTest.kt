package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.sample.RobotSimulator
import com.barberflow.app.adega.data.*
import com.barberflow.app.adega.domain.*
import com.barberflow.app.cardapio.*
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.conversation.AvisoDeLimite
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class UltimaRespostaAvisaTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val baseClock: Long = LocalDate.of(2026, 12, 22).atTime(12, 0).atZone(ZoneId.of("America/Sao_Paulo")).toInstant().toEpochMilli()
    private val chat: String = "wa:" + "a".repeat(64)

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var settings: MessagingSettings
    private lateinit var fake: FakeMessagingAdapter
    private var now: Long = 0L
    private var eventSeq: Int = 0
    private val avisos = mutableListOf<OwnerNotice>()

    @Before
    fun setUp() = runBlocking<Unit> {
        settings = MessagingSettings(context).apply {
            setListenerConnected(false); clearLocalData()
            operationalEnabled = true; paused = false; setListenerConnected(true)
        }
        context.deleteDatabase(DB_NAME)
        db = Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).build()
        bindings = ConversationBindings(db); fake = FakeMessagingAdapter()
        now = baseClock; eventSeq = 0; avisos.clear()
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        val regAt = baseClock - 86_400_000L
        db.dao().saveClient(ClientEntity(id = "c-lucas", name = "Lucas", phone = "", source = "whatsapp", nameConfirmed = true, age18ConfirmedAt = regAt, lgpdNoticeShownAt = regAt, createdAt = regAt))
        bindings.observe(chat, "Lucas", baseClock - 60_000L)
        assertTrue(bindings.link(chat, "c-lucas")); assertTrue(bindings.resume(chat, 0L))
        val store = RoomStoreRepository(db)
        store.saveSettings(StoreSettings(storeName = "Bistrô da Praça", isOpen = true, pixKey = "pix@bistro.exemplo"))
        store.saveNeighborhood(Neighborhood(id = "centro", name = "Centro", deliveryFeeCents = 500L))
        val cardapio = CardapioDaCasa(
            cardapios = listOf(Cardapio("almoco", "Almoço", TipoCardapio.PRINCIPAL)),
            categorias = listOf(Categoria("pratos", "almoco", "Pratos do dia")),
            itens = listOf(Item("feijoada", "pratos", "Feijoada completa", precoCents = 3_500L)),
        )
        val turnos = (1..7).map { Turno("almoco-$it", "almoco", it, 360, 360, 1_800) }
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to turnos })
    }

    @After
    fun tearDown() {
        settings.setListenerConnected(false); settings.clearLocalData()
        db.close(); context.deleteDatabase(DB_NAME)
    }

    private fun event(body: String, id: String = "ev-${++eventSeq}", time: Long = now) =
        OperationalEvent(eventKey = id, body = body, timestamp = time, own = false, media = false, mediaKind = MediaKind.TEXT)

    private suspend fun sendBatch(
        vararg events: OperationalEvent,
        replyPacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { true },
    ): SendResult? {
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
            settings = settings, replyPacing = replyPacing, snapshotCurrent = snapshotCurrent, onOwnerNotice = { avisos += it },
        ).process(OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, "Lucas", events.toList()))
        if (result != null) settings.recordOperationalResult(result)
        return result
    }

    private suspend fun say(body: String, stepMs: Long = 3_000L): SendResult? {
        now += stepMs
        return sendBatch(event(body, time = now))
    }

    private suspend fun allOrders(): List<OrderWithItems> =
        OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).map { requireNotNull(OrderStore(db).order(it.id)) }

    private suspend fun reachCart() {
        for (input in listOf("Oi", "1", "1")) assertEquals(SendResult.Sent, say(input))
        assertEquals(1, requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido.montagem.carrinho.size)
    }

    private suspend fun reachSummary() {
        reachCart()
        for (input in listOf("1", "1", "Rua das Flores, 120, portão azul", "1", "1")) assertEquals(SendResult.Sent, say(input))
        assertEquals(Parte.RESUMO, requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido.parte)
    }

    private suspend fun fillHourlyTo(target: Int) {
        val gen = requireNotNull(bindings.get(chat)).automationSince
        val missing = target - fake.sent.size
        val start = baseClock + 2 * MessagingSettings.MINUTE_WINDOW_MS
        for (k in 0 until missing) {
            val at = start + (k / 10) * MessagingSettings.MINUTE_WINDOW_MS + (k % 10) * 1_000L
            assertEquals(OperationalQuotaResult.ALLOWED, settings.claimOperationalReplyOutcome(chat, at, gen))
        }
        // Avança para o próximo minuto limpo (minCount = 0) mantendo a mesma janela de 1 hora.
        now = start + ((missing / 10) + 1) * MessagingSettings.MINUTE_WINDOW_MS
    }

    private suspend fun fillMinuteTo(target: Int) {
        val gen = requireNotNull(bindings.get(chat)).automationSince
        repeat(target - fake.sent.size) {
            now += 100L
            assertEquals(OperationalQuotaResult.ALLOWED, settings.claimOperationalReplyOutcome(chat, now, gen))
        }
    }

    @Test
    fun `com carrinho na 240a resposta avisa pausa uma vez e devolver mantem carrinho`() = runBlocking<Unit> {
        reachCart()
        fillHourlyTo(MessagingSettings.MAX_CONVERSATION_HOURLY_REPLIES - 1)
        avisos.clear()

        assertEquals(SendResult.Sent, say("1"))
        assertEquals(AvisoDeLimite.COM_CARRINHO, fake.sent.last().second)
        assertEquals(1, fake.sent.count { it.second == AvisoDeLimite.COM_CARRINHO })
        assertTrue(requireNotNull(bindings.get(chat)).paused)
        assertEquals(MessagingSettings.CONVERSATION_HOURLY_PAUSE_REASON, settings.conversationPauseReason(chat))
        assertEquals(1, avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().count { it.motivo == AttentionReason.QUOTA })

        val antes = fake.sent.size
        assertNull(say("Oi"))
        assertEquals(antes, fake.sent.size)
        assertEquals(1, avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().count { it.motivo == AttentionReason.QUOTA })

        assertTrue(bindings.resume(chat, now + 1_000L)); now += 2_000L
        assertEquals(SendResult.Sent, say("Oi")); assertEquals(SendResult.Sent, say("1"))
        assertTrue(fake.sent.last().second, "Subtotal: R$ 35,00" in fake.sent.last().second)
        assertEquals(1, requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido.montagem.carrinho.size)
    }

    @Test
    fun `cliente que escreve durante a espera ainda recebe o aviso uma vez`() = runBlocking<Unit> {
        reachCart()
        fillHourlyTo(MessagingSettings.MAX_CONVERSATION_HOURLY_REPLIES - 1)
        val antes = fake.sent.size
        now += 3_000L
        val primeira = event("1", time = now)
        var naBandeja = true
        assertNull(sendBatch(primeira, replyPacing = ReplyPacing { naBandeja = false }, snapshotCurrent = { naBandeja }))
        assertEquals(antes, fake.sent.size)
        assertFalse(requireNotNull(bindings.get(chat)).paused)

        now += 1_000L
        assertEquals(SendResult.Sent, sendBatch(primeira, event("2", time = now)))
        assertEquals(listOf(AvisoDeLimite.COM_CARRINHO), fake.sent.drop(antes).map { it.second })
        assertTrue(requireNotNull(bindings.get(chat)).paused)
        assertEquals(MessagingSettings.CONVERSATION_HOURLY_PAUSE_REASON, settings.conversationPauseReason(chat))
        assertNull(say("Oi"))
        assertEquals(antes + 1, fake.sent.size)
    }

    @Test
    fun `sem carrinho envia a frase curta`() = runBlocking<Unit> {
        assertEquals(SendResult.Sent, say("Oi"))
        fillHourlyTo(MessagingSettings.MAX_CONVERSATION_HOURLY_REPLIES - 1)
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(AvisoDeLimite.SEM_CARRINHO, fake.sent.last().second)
        assertTrue(requireNotNull(bindings.get(chat)).paused)
    }

    @Test
    fun `teto por minuto envia a frase na 20a resposta`() = runBlocking<Unit> {
        assertEquals(SendResult.Sent, say("Oi"))
        fillMinuteTo(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES - 1)
        assertEquals(SendResult.Sent, say("1", stepMs = 1_000L))
        assertEquals(AvisoDeLimite.SEM_CARRINHO, fake.sent.last().second)
        assertTrue(requireNotNull(bindings.get(chat)).paused)
        assertEquals(MessagingSettings.CONVERSATION_MINUTE_PAUSE_REASON, settings.conversationPauseReason(chat))
    }

    @Test
    fun `um de confirmar na ultima vaga nao grava pedido e avisa que nao foi confirmado`() = runBlocking<Unit> {
        reachSummary()
        fillMinuteTo(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES - 1)
        assertEquals(SendResult.Sent, say("1", stepMs = 1_000L))
        assertTrue(allOrders().isEmpty())
        assertEquals(AvisoDeLimite.COM_CARRINHO, fake.sent.last().second)
        assertTrue("ainda não foi confirmado" in fake.sent.last().second)
        assertTrue(requireNotNull(bindings.get(chat)).paused)
    }

    @Test
    fun `confirmacao de pedido gravado pendente na ultima vaga sai no lugar da frase`() = runBlocking<Unit> {
        // Mais de 2 s depois do resumo: antes disso o "1" seria um balão atrasado da tela anterior.
        reachSummary(); now += 3_000L
        val confirmEv = event("1", id = "ev-confirm", time = now)
        var snapshotOk = true
        assertNull(sendBatch(confirmEv, replyPacing = ReplyPacing { snapshotOk = false }, snapshotCurrent = { snapshotOk }))
        assertEquals(1, allOrders().size)
        assertEquals("PENDING", db.dao().outboxMessage("reply:ev-confirm")?.state)

        fillMinuteTo(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES - 1); now += 1_000L
        assertEquals(SendResult.Sent, sendBatch(confirmEv, event("menu", id = "ev-after", time = now)))
        assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith("🎉 *Recebemos seu pedido #1!*"))
        assertTrue(fake.sent.none { it.second == AvisoDeLimite.COM_CARRINHO || it.second == AvisoDeLimite.SEM_CARRINHO })
    }

    @Test
    fun `processo morto entre enviar e pausar deixa a proxima mensagem pausar em silencio`() = runBlocking<Unit> {
        reachCart()
        fillMinuteTo(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES)
        assertFalse(requireNotNull(bindings.get(chat)).paused)
        val antes = fake.sent.size
        assertNull(say("1", stepMs = 1_000L))
        assertEquals(antes, fake.sent.size)
        assertTrue(requireNotNull(bindings.get(chat)).paused)
        assertEquals(MessagingSettings.CONVERSATION_MINUTE_PAUSE_REASON, settings.conversationPauseReason(chat))
    }

    @Test
    fun `medida de pedidos grandes fica abaixo de 239 respostas`() {
        val opcoes = Regex("[1-9][0-9]?\\)? .+")
        val meioDia = Instant.parse("2026-12-25T15:00:00Z").toEpochMilli()
        class Papo(modelo: String) {
            var agora = meioDia; val robo = RobotSimulator(clock = { agora }, modeloId = modelo); var respostas = 0
            val fala: String get() = robo.bubbles.value.last { !it.fromClient }.text
            fun numero(c: String): String? = fala.lines().map(Estilo::semEnfeite).firstOrNull { it.matches(opcoes) && it.substringAfter(' ').startsWith(c) }?.substringBefore(' ')?.trimEnd(')')
            fun texto(vararg falas: String): Papo = apply {
                for (f in falas) {
                    val antes = robo.bubbles.value.count { !it.fromClient }
                    runBlocking { robo.send(f) }; agora += 5_000L
                    respostas += robo.bubbles.value.count { !it.fromClient } - antes
                }
            }
            fun escolhe(vararg itens: String): Papo = apply { for (item in itens) texto(requireNotNull(numero(item)) { "Faltou '$item' em:\n$fala" }) }
            fun fechar(): Papo = escolhe("Finalizar", "Entregar", "Centro").texto("Rua das Flores, 120").escolhe("Está certo", "Pix", "Confirmar")
        }

        // 12 marmitas diferentes (6 com Bife acebolado SEM cebola), um número por vez.
        val specs = listOf(
            Triple("P,", listOf("Bife"), listOf("Arroz", "Feijão", "Salada")), Triple("M,", listOf("Bife"), listOf("Arroz", "Feijão", "Farofa")),
            Triple("M,", listOf("Bife"), listOf("Arroz", "Macarrão", "Salada")), Triple("P,", listOf("Bife"), listOf("Arroz", "Salada", "Farofa")),
            Triple("G,", listOf("Bife", "Frango"), listOf("Arroz", "Feijão", "Salada")), Triple("G,", listOf("Bife", "Carne"), listOf("Arroz", "Macarrão", "Farofa")),
            Triple("P,", listOf("Frango"), listOf("Arroz", "Feijão", "Salada")), Triple("M,", listOf("Frango"), listOf("Arroz", "Feijão", "Farofa")),
            Triple("P,", listOf("Carne"), listOf("Arroz", "Macarrão", "Salada")), Triple("M,", listOf("Carne"), listOf("Feijão", "Macarrão", "Farofa")),
            Triple("G,", listOf("Frango", "Carne"), listOf("Arroz", "Feijão", "Macarrão")), Triple("G,", listOf("Frango", "Carne"), listOf("Arroz", "Salada", "Farofa")),
        )
        val pMarmita = Papo("marmita").texto("oi", "Ana")
        var comBife = 0
        for ((i, spec) in specs.withIndex()) {
            val (tam, misturas, acomps) = spec
            if (i > 0) pMarmita.escolhe("Pedir mais")
            pMarmita.escolhe("Marmita", tam, *misturas.toTypedArray(), *acomps.toTypedArray())
            if ("Bife" in misturas) {
                comBife++; pMarmita.escolhe("Tirar ingrediente")
                if (pMarmita.numero("Cebola") == null) pMarmita.texto("$comBife")
                pMarmita.escolhe("Cebola")
            }
        }
        pMarmita.fechar(); assertTrue(pMarmita.fala, pMarmita.fala.startsWith("🎉 *Recebemos seu pedido #1!*"))

        // 10 macarrões completos (4 ingredientes + 3 adicionais pagos), um número por vez.
        val tams = listOf("P,", "M,", "G,"); val massas = listOf("Espaguete", "Penne", "Talharim"); val molhos = listOf("Bolonhesa", "Molho branco", "Ao sugo", "Alho e óleo")
        val pMacarrao = Papo("macarrao").texto("oi", "Ana")
        for (i in 0 until 10) {
            if (i > 0) pMacarrao.escolhe("Pedir mais")
            pMacarrao.escolhe("Macarrão", tams[i % 3], massas[i % 3], molhos[i % 4], "Frango desfiado", "Presunto", "Milho", "Brócolis", "Queijo ralado", "Camarão", "Carne moída extra")
        }
        pMacarrao.fechar(); assertTrue(pMacarrao.fala, pMacarrao.fala.startsWith("🎉 *Recebemos seu pedido #1!*"))

        // 11 açaís com o máximo de acompanhamentos (3) e adicionais do modelo (4 disponíveis), um número por vez.
        val pAcai = Papo("acai").texto("oi", "Ana")
        for (i in 0 until 11) {
            if (i > 0) pAcai.escolhe("Pedir mais")
            pAcai.escolhe("Açaí", if (i % 2 == 0) "500 ml" else "700 ml", "Granola", "Banana", "Leite em pó", "Morango", "Creme de avelã", "Chocolate granulado", "Castanha")
        }
        pAcai.fechar(); assertTrue(pAcai.fala, pAcai.fala.startsWith("🎉 *Recebemos seu pedido #1!*"))

        val teto = MessagingSettings.MAX_CONVERSATION_HOURLY_REPLIES - 1
        println("MEDIDA respostas: 12 marmitas=${pMarmita.respostas}, 10 macarroes=${pMacarrao.respostas}, 11 acais=${pAcai.respostas}")
        assertTrue("12 marmitas: ${pMarmita.respostas}", pMarmita.respostas < teto)
        assertTrue("10 macarroes: ${pMacarrao.respostas}", pMacarrao.respostas < teto)
        assertTrue("11 acais: ${pAcai.respostas}", pAcai.respostas < teto)
    }

    companion object { private const val DB_NAME: String = "ultima-resposta-avisa.db" }
}
