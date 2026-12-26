package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.MessagingAdapter
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.OwnerNotice
import com.barberflow.app.messaging.ReplyPacing
import com.barberflow.app.messaging.SendResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import java.time.LocalDate
import java.time.ZoneId

/**
 * Base dos testes da conversa do restaurante no WhatsApp: sobe banco Room real, processador real e motor padrão
 * (`ProductionOrderEngine` -> `roomOrderTurnRunner` -> `RoomLojaRepository`), simulando apenas o envio pelo WhatsApp.
 * Só dados inventados.
 */
abstract class RestauranteWhatsAppHarness {

    protected open val dbName: String = "restaurante-wa.db"

    protected val context: Context = ApplicationProvider.getApplicationContext()
    protected val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    protected val baseClock: Long = LocalDate.of(2026, 12, 22)
        .atTime(12, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    protected val chat: String = "wa:" + "a".repeat(64)
    protected val otherChat: String = "wa:" + "b".repeat(64)

    protected lateinit var db: AppDatabase
    protected lateinit var bindings: ConversationBindings
    protected lateinit var fake: FakeMessagingAdapter
    protected var now: Long = 0L
    protected var eventSeq: Int = 0
    protected val avisos = mutableListOf<OwnerNotice>()

    @Before
    fun setUp() = runBlocking<Unit> {
        context.deleteDatabase(dbName)
        db = Room.databaseBuilder(context, AppDatabase::class.java, dbName).build()
        bindings = ConversationBindings(db)
        fake = FakeMessagingAdapter()
        now = baseClock
        eventSeq = 0
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedClient(chat, "c-lucas", "Lucas")
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(dbName)
    }

    protected suspend fun seedClient(
        conversationId: String,
        clientId: String,
        name: String,
    ) {
        val registeredAt = baseClock - 86_400_000L
        db.dao().saveClient(
            ClientEntity(
                id = clientId,
                name = name,
                phone = "",
                source = "whatsapp",
                nameConfirmed = true,
                age18ConfirmedAt = registeredAt,
                lgpdNoticeShownAt = registeredAt,
                createdAt = registeredAt,
            ),
        )
        bindings.observe(conversationId, name, baseClock - 60_000L)
        assertTrue(bindings.link(conversationId, clientId))
        assertTrue(bindings.resume(conversationId, 0L))
    }

    /** Monta um cardápio próprio da casa (diferente da adega e do exemplo da Cantina da Vila), aberto 24 h. */
    protected suspend fun seedCasaDaPraca(
        precoFeijoadaCents: Long = 3_500L,
        taxaCentroCents: Long = 500L,
        retiradaAtiva: Boolean = false,
    ) {
        val store = RoomStoreRepository(db)
        store.saveSettings(
            StoreSettings(
                storeName = "Bistrô da Praça",
                isOpen = true,
                pixKey = "pix@bistrodapraca.exemplo",
                acceptPix = true,
                acceptCardOnDelivery = true,
                acceptCash = true,
            ),
        )
        store.saveNeighborhood(Neighborhood(id = "centro", name = "Centro", deliveryFeeCents = taxaCentroCents))
        val cardapio = CardapioDaCasa(
            cardapios = listOf(Cardapio(id = "almoco", nome = "Almoço", tipo = TipoCardapio.PRINCIPAL)),
            categorias = listOf(Categoria(id = "pratos", cardapioId = "almoco", nome = "Pratos do dia")),
            itens = listOf(Item(id = "feijoada", categoriaId = "pratos", nome = "Feijoada completa", precoCents = precoFeijoadaCents)),
        )
        val turnos = (1..7).map { Turno("almoco-$it", "almoco", it, 360, 360, 1_800) }
        val casa = RoomCasaRepository(db)
        assertEquals(ResultadoDaMudanca.Gravada, casa.mudar { _, _ -> cardapio to turnos })
        if (retiradaAtiva) {
            casa.mudarCasa { it.copy(entregaAtiva = true, retiradaAtiva = true, enderecoDaCasa = "Rua Central, 10") }
        }
    }

    /** Processador padrão (sem injetar motor): exercita `ProductionOrderEngine` -> `roomOrderTurnRunner` -> `RoomLojaRepository`. */
    protected fun processor(
        adapter: MessagingAdapter = fake,
        at: () -> Long = { now },
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { true },
    ): OperationalMessageProcessor = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = { true },
        now = at,
        replyPacing = pacing,
        snapshotCurrent = snapshotCurrent,
        onOwnerNotice = { avisos += it },
    )

    protected fun event(
        body: String,
        id: String = "ev-${++eventSeq}",
        time: Long = now,
        own: Boolean = false,
        mediaKind: MediaKind = MediaKind.TEXT,
    ): OperationalEvent = OperationalEvent(
        eventKey = id,
        body = body,
        timestamp = time,
        own = own,
        media = mediaKind != MediaKind.TEXT,
        mediaKind = mediaKind,
    )

    protected fun batch(
        vararg events: OperationalEvent,
        conversationId: String = chat,
        label: String = "Lucas",
    ): OperationalBatch = OperationalBatch(
        identityHash = conversationId,
        identitySource = OperationalIdentitySource.SHORTCUT,
        displayLabel = label,
        events = events.toList(),
    )

    protected suspend fun say(
        body: String,
        conversationId: String = chat,
        label: String = "Lucas",
        mediaKind: MediaKind = MediaKind.TEXT,
        stepMs: Long = 3_000L,
    ): SendResult? {
        now += stepMs
        return processor().process(batch(event(body, time = now, mediaKind = mediaKind), conversationId = conversationId, label = label))
    }

    protected suspend fun allOrders(): List<OrderWithItems> {
        val store = OrderStore(db)
        return store.ordersBetween(0L, Long.MAX_VALUE).map { requireNotNull(store.order(it.id)) }
    }

    protected suspend fun reachCart(conversationId: String = chat, label: String = "Lucas") {
        // Oi -> menu; 1 -> Feijoada completa; 1 -> carrinho (1x Feijoada completa, R$ 35,00)
        assertEquals(SendResult.Sent, say("Oi", conversationId = conversationId, label = label))
        assertEquals(SendResult.Sent, say("1", conversationId = conversationId, label = label))
        assertEquals(SendResult.Sent, say("1", conversationId = conversationId, label = label))
        val session = requireNotNull(RoomOrderSessionStore(db).load(conversationId))
        assertEquals(OrderStep.PEDIDO, session.state.step)
        assertEquals(1, session.state.pedido.montagem.carrinho.size)
    }

    protected suspend fun reachSummary(conversationId: String = chat, label: String = "Lucas") {
        val pedidosAntes = allOrders().size
        reachCart(conversationId, label)
        // 1 Fechar -> Bairro (retirada desligada); 1 Centro -> Endereço; Rua -> Confere; 1 Está certo -> Pagamento; 1 Pix -> Resumo
        for (input in listOf("1", "1", "Rua das Flores, 120, portão azul", "1", "1")) {
            assertEquals("passo '$input'", SendResult.Sent, say(input, conversationId = conversationId, label = label))
        }
        val session = requireNotNull(RoomOrderSessionStore(db).load(conversationId))
        assertEquals(OrderStep.PEDIDO, session.state.step)
        assertEquals(Parte.RESUMO, session.state.pedido.parte)
        assertEquals("o resumo não grava pedido", pedidosAntes, allOrders().size)
    }

    protected suspend fun baloes(vararg falas: String) {
        now += 60_000L
        processor().process(batch(*falas.mapIndexed { i, fala -> event(fala, time = now - (falas.size - i) * 300L) }.toTypedArray()))
    }

    protected suspend fun pedido(): Pedido = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido
}
