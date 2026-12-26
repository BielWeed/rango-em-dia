package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.ui.MotivoDaRecusa
import com.barberflow.app.adega.ui.OrderMessages
import com.barberflow.app.adega.ui.cancelarPedido
import com.barberflow.app.adega.ui.pedidosNowEpochMs
import com.barberflow.app.adega.ui.pedidosComRecadoSemResposta
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.MAX_TEXTO
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.clientesconversas.ClientesAcoes
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.InboundConversationEngine
import com.barberflow.app.messaging.InboundTurn
import com.barberflow.app.messaging.ManualNotifyEcho
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.MessagingAdapter
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.ReturnToRobotResult
import com.barberflow.app.messaging.OwnerNotice
import com.barberflow.app.messaging.RobotDiary
import com.barberflow.app.messaging.OwnerNoticeDelivery
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.isWaitingForStoreNow
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Ligação do WhatsApp com o cardápio real da casa (Tarefa 5 da Fase 3):
 * usa o processador e o motor padrão (`ProductionOrderEngine` -> `roomOrderTurnRunner` -> `RoomLojaRepository`)
 * sobre um banco Room real, cobrindo cardápio da casa, casa sem cardápio/estragado, carrinho guardado após
 * "Falar com a casa"/alergia, localização logo após confirmar, rajadas e atualização de preço no banco.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RestauranteWhatsAppTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val baseClock: Long = LocalDate.of(2026, 12, 22)
        .atTime(12, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    private val chat: String = "wa:" + "a".repeat(64)
    private val otherChat: String = "wa:" + "b".repeat(64)

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var fake: FakeMessagingAdapter
    private var now: Long = 0L
    private var eventSeq: Int = 0
    private val avisos = mutableListOf<OwnerNotice>()

    @Before
    fun setUp() = runBlocking<Unit> {
        context.deleteDatabase(DB_NAME)
        db = Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).build()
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
        context.deleteDatabase(DB_NAME)
    }

    private suspend fun seedClient(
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

    /** Popula o catálogo da adega para provar que nenhum caminho do WhatsApp continua lendo dele. */
    private suspend fun seedAdegaCatalogNoBanco() {
        val sample = SampleCatalog.adegaDoZe()
        val catalog = RoomCatalogRepository(db)
        val store = RoomStoreRepository(db)
        store.saveSettings(sample.settings.copy(isOpen = true, useSchedule = false))
        // "Centro" fica para a casa: dois bairros ativos com o mesmo nome são recusados.
        sample.neighborhoods.filter { it.name != "Centro" }.forEach { store.saveNeighborhood(it) }
        sample.categories.forEach { catalog.saveCategory(it) }
        sample.products.forEach { assertTrue(catalog.saveProduct(it)) }
        sample.variants.forEach { assertTrue(catalog.saveVariant(it)) }
    }

    /** Monta um cardápio próprio da casa (diferente da adega e do exemplo da Cantina da Vila), aberto 24 h. */
    private suspend fun seedCasaDaPraca(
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
    private fun processor(
        adapter: MessagingAdapter = fake,
        at: () -> Long = { now },
    ): OperationalMessageProcessor = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = { true },
        now = at,
        onOwnerNotice = { avisos += it },
    )

    private fun event(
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

    private fun batch(
        vararg events: OperationalEvent,
        conversationId: String = chat,
        label: String = "Lucas",
    ): OperationalBatch = OperationalBatch(
        identityHash = conversationId,
        identitySource = OperationalIdentitySource.SHORTCUT,
        displayLabel = label,
        events = events.toList(),
    )

    private suspend fun say(
        body: String,
        conversationId: String = chat,
        label: String = "Lucas",
        mediaKind: MediaKind = MediaKind.TEXT,
        stepMs: Long = 3_000L,
    ): SendResult? {
        now += stepMs
        return processor().process(batch(event(body, time = now, mediaKind = mediaKind), conversationId = conversationId, label = label))
    }

    private suspend fun allOrders(): List<OrderWithItems> {
        val store = OrderStore(db)
        return store.ordersBetween(0L, Long.MAX_VALUE).map { requireNotNull(store.order(it.id)) }
    }

    private suspend fun reachCart(conversationId: String = chat, label: String = "Lucas") {
        // Oi -> menu; 1 -> Feijoada completa; 1 -> carrinho (1x Feijoada completa, R$ 35,00)
        assertEquals(SendResult.Sent, say("Oi", conversationId = conversationId, label = label))
        assertEquals(SendResult.Sent, say("1", conversationId = conversationId, label = label))
        assertEquals(SendResult.Sent, say("1", conversationId = conversationId, label = label))
        val session = requireNotNull(RoomOrderSessionStore(db).load(conversationId))
        assertEquals(OrderStep.PEDIDO, session.state.step)
        assertEquals(1, session.state.pedido.montagem.carrinho.size)
    }

    private suspend fun reachSummary(conversationId: String = chat, label: String = "Lucas") {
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

    // -------------------------------------------------------------------------
    // 1. WhatsApp usa o cardápio montado pela casa no banco (nem exemplo, nem adega)
    // -------------------------------------------------------------------------

    @Test
    fun `whatsapp uses house menu from database instead of sample or adega catalog`() = runBlocking<Unit> {
        seedAdegaCatalogNoBanco()
        seedCasaDaPraca(precoFeijoadaCents = 3_500L, taxaCentroCents = 500L)

        assertEquals(SendResult.Sent, say("Oi"))
        assertTrue(fake.sent.last().second.contains("👋 Olá, *Lucas*!"))

        assertEquals(SendResult.Sent, say("1"))
        val itensTexto = fake.sent.last().second
        assertTrue("Deve mostrar o item gravado pela casa: $itensTexto", itensTexto.contains("Feijoada completa"))
        assertTrue("Deve mostrar o preço do banco: $itensTexto", itensTexto.contains("R$ 35,00"))
        assertFalse("Não pode mostrar item da adega: $itensTexto", itensTexto.contains("Heineken", ignoreCase = true))
        assertFalse("Não pode mostrar item do exemplo da Cantina: $itensTexto", itensTexto.contains("Marmita", ignoreCase = true))

        // Fecha e confirma o pedido inteiro pelo processador padrão.
        for (step in listOf("1", "1", "1", "Rua das Flores, 120, portão azul", "1", "1", "1")) {
            assertEquals("passo '$step'", SendResult.Sent, say(step))
        }

        val confirmReply = fake.sent.last().second
        assertTrue("Confirmação do restaurante: $confirmReply", confirmReply.contains("✅ *Recebemos seu pedido #1.*"))
        assertTrue("Total com entrega: $confirmReply", confirmReply.contains("R$ 40,00"))
        val order = allOrders().single()
        assertEquals(1, order.order.orderNumber)
        assertEquals(3_500L, order.order.subtotalCents)
        assertEquals(500L, order.order.deliveryFeeCents)
        assertEquals(4_000L, order.order.totalCents)
        assertEquals("Feijoada completa", order.items.single().productNameSnapshot)
    }

    // -------------------------------------------------------------------------
    // 2. Casa sem cardápio ou com cardápio estragado age como fechada e não grava pedido
    // -------------------------------------------------------------------------

    @Test
    fun `house without menu answers as closed even with adega catalog open and saves no order`() = runBlocking<Unit> {
        // Adega aberta e cheia de produtos no banco, mas tabela `restaurante` sem cardápio montado.
        seedAdegaCatalogNoBanco()

        assertEquals(SendResult.Sent, say("Oi"))
        val closedReply = fake.sent.last().second
        assertTrue("Sem cardápio da casa deve avisar que está fechada: $closedReply", closedReply.startsWith("🕐 Estamos fechados agora."))
        assertFalse("Não pode abrir menu de pedidos: $closedReply", closedReply.contains("Fazer pedido"))

        // Tentar pedir ("1") continua sem vender nada e sem gravar pedido (e respeita janela de silêncio).
        assertNull(say("1"))
        assertEquals(1, fake.sent.size)
        assertTrue("Nenhum pedido pode ser gravado sem cardápio", allOrders().isEmpty())
    }

    @Test
    fun `corrupted menu json answers as closed, keeps raw json untouched and saves no order`() = runBlocking<Unit> {
        seedAdegaCatalogNoBanco()
        db.restaurante().salvar(RestauranteEntity(cardapioJson = "{estragado"))

        assertEquals(SendResult.Sent, say("Oi"))
        val closedReply = fake.sent.last().second
        assertTrue("Cardápio estragado deve responder como casa fechada: $closedReply", closedReply.startsWith("🕐 Estamos fechados agora."))
        assertNull(say("1"))
        assertEquals("{estragado", db.restaurante().casa()?.cardapioJson)
        assertTrue("Nenhum pedido pode ser gravado com cardápio estragado", allOrders().isEmpty())
    }

    /** A casa mandou o pedido para a cozinha, e a cozinha respondeu "acabou o frango": não é cliente. */
    @Test
    fun `the kitchen answering is never served by the robot`() = runBlocking<Unit> {
        seedCasaDaPraca()
        db.restaurante().salvar(db.restaurante().casa()!!.copy(telefoneDaCozinha = "(34) 99999-1111"))
        val cozinha = "wa:" + "9".repeat(64)
        fun lote(telefone: String) = batch(event("beleza, já estou fazendo", time = now), conversationId = cozinha, label = "Dona Cida").copy(detectedPhone = telefone)
        now += 3_000L; processor().process(lote("553499991111"))
        assertTrue(fake.sent.isEmpty()); assertNull("nem vira cliente", db.dao().messagingBinding(cozinha))
        now += 3_000L; processor().process(lote("5534988882222"))
        assertEquals("outro número é cliente", 1, fake.sent.size)
    }

    @Test
    fun `menu becoming corrupted before confirmation blocks order creation and answers as closed`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()

        // Cardápio estraga antes do "1" de confirmar.
        db.restaurante().salvar(RestauranteEntity(cardapioJson = "{quebrado"))

        assertEquals(SendResult.Sent, say("1"))
        val reply = fake.sent.last().second
        assertTrue("Deve avisar casa fechada ao tentar confirmar: $reply", reply.startsWith("🕐 Estamos fechados agora."))
        assertEquals("{quebrado", db.restaurante().casa()?.cardapioJson)
        assertTrue("Nenhum pedido pode ser gravado", allOrders().isEmpty())
    }

    // -------------------------------------------------------------------------
    // 3. Carrinho guardado depois de "Falar com a casa" / alergia (regra da fase 2b)
    // -------------------------------------------------------------------------

    @Test
    fun `cart is kept after allergy or falar com a casa when client returns with 0 within 2 hours and dropped after 2 hours`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart()

        // Alergia coloca em HANDOFF guardando o carrinho.
        assertEquals(SendResult.Sent, say("tenho alergia a amendoim"))
        assertTrue(fake.sent.last().second.contains("alergia"))
        assertEquals("HANDOFF", db.dao().conversation(chat)?.step)
        assertEquals(AttentionReason.HUMAN.name, bindings.get(chat)?.attentionReason)

        // 30 minutos depois (dentro das 2 horas): "0" volta ao menu e "1" mostra o carrinho guardado.
        assertEquals(SendResult.Sent, say("0", stepMs = 30 * 60_000L))
        assertTrue(fake.sent.last().second.contains("*1*  🍽️ Fazer pedido"))
        assertEquals(SendResult.Sent, say("1"))
        val cartReply = fake.sent.last().second
        assertTrue("Carrinho guardado deve reaparecer dentro das 2 horas: $cartReply", cartReply.contains("Feijoada completa"))
        assertTrue("Subtotal do carrinho deve reaparecer: $cartReply", cartReply.contains("R$ 35,00"))

        // Agora pede "Falar com a casa" e só volta depois de 2 horas e 1 minuto -> carrinho some.
        assertEquals(SendResult.Sent, say("Falar com a casa"))
        assertEquals("HANDOFF", db.dao().conversation(chat)?.step)
        assertEquals(SendResult.Sent, say("0", stepMs = 121 * 60_000L))
        assertTrue(fake.sent.last().second.contains("*1*  🍽️ Fazer pedido"))
        assertEquals(SendResult.Sent, say("1"))
        val freshReply = fake.sent.last().second
        assertFalse("Depois de 2 horas o carrinho não pode voltar: $freshReply", freshReply.contains("Subtotal"))
        assertTrue("Deve recomeçar mostrando o cardápio: $freshReply", freshReply.contains("*1*  Feijoada completa"))
    }

    @Test
    fun `owner returning conversation to robot keeps cart without extending the 2 hour window`() = runBlocking<Unit> {
        seedCasaDaPraca()
        seedClient(otherChat, "c-maria", "Maria")

        // Conversa A: dono devolve em 1h30 e cliente fala em 1h50 -> ainda dentro das 2h originais -> mostra carrinho.
        reachCart(chat, "Lucas")
        assertEquals(SendResult.Sent, say("Falar com a casa", conversationId = chat, label = "Lucas"))
        val handoffAtA = requireNotNull(db.dao().conversation(chat)).updatedAt

        val returnAtA = handoffAtA + 90 * 60_000L
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat, requireWaitingForStore = true, now = returnAtA))
        val resumedSessionA = requireNotNull(db.dao().conversation(chat))
        assertEquals("START", resumedSessionA.step)
        assertEquals("Devolver não pode esticar o updatedAt original", handoffAtA, resumedSessionA.updatedAt)

        now = handoffAtA + 110 * 60_000L
        assertEquals(SendResult.Sent, say("Oi", conversationId = chat, label = "Lucas"))
        assertEquals(SendResult.Sent, say("1", conversationId = chat, label = "Lucas"))
        assertTrue("Dentro das 2h originais o carrinho continua guardado", fake.sent.last().second.contains("Subtotal: R$ 35,00"))

        // Conversa B: dono devolve em 1h30, mas cliente só fala em 2h05 (35 min após devolver, > 2h do HANDOFF) -> carrinho some.
        now = baseClock
        reachCart(otherChat, "Maria")
        assertEquals(SendResult.Sent, say("Falar com a casa", conversationId = otherChat, label = "Maria"))
        val handoffAtB = requireNotNull(db.dao().conversation(otherChat)).updatedAt

        val returnAtB = handoffAtB + 90 * 60_000L
        assertTrue(bindings.resume(otherChat, returnAtB))
        assertEquals(handoffAtB, db.dao().conversation(otherChat)?.updatedAt)

        now = handoffAtB + 125 * 60_000L
        assertEquals(SendResult.Sent, say("Oi", conversationId = otherChat, label = "Maria"))
        assertEquals(SendResult.Sent, say("1", conversationId = otherChat, label = "Maria"))
        val expiredReply = fake.sent.last().second
        assertFalse("Passou de 2h desde o HANDOFF: devolver em 1h30 não esticou o prazo: $expiredReply", expiredReply.contains("Subtotal"))
        assertTrue(expiredReply.contains("*1*  Feijoada completa"))
    }

    @Test
    fun `auto resume after 1 hour owner pause keeps cart within 2 hours and drops it after 2 hours`() = runBlocking<Unit> {
        seedCasaDaPraca()
        seedClient(otherChat, "c-maria", "Maria")

        // Conversa A: HANDOFF em t1, dona responde em t1 + 10 min, cliente volta em t1 + 71 min (< 2h) -> carrinho preservado.
        reachCart(chat, "Lucas")
        assertEquals(SendResult.Sent, say("Falar com a casa", conversationId = chat, label = "Lucas"))
        val handoffAtA = now

        now = handoffAtA + 10 * 60_000L
        assertNull(processor().process(batch(event("Já vou te responder", own = true, time = now))))
        assertTrue(bindings.get(chat)!!.paused)

        now = handoffAtA + 71 * 60_000L
        assertEquals(SendResult.Sent, say("Oi", conversationId = chat, label = "Lucas", stepMs = 0L))
        assertEquals(SendResult.Sent, say("1", conversationId = chat, label = "Lucas"))
        assertTrue("Volta automática dentro de 2h preserva o carrinho", fake.sent.last().second.contains("Subtotal: R$ 35,00"))

        // Conversa B: HANDOFF em t1, dona responde em t1 + 70 min, cliente volta em t1 + 131 min (> 2h) -> carrinho apagado.
        now = baseClock
        reachCart(otherChat, "Maria")
        assertEquals(SendResult.Sent, say("Falar com a casa", conversationId = otherChat, label = "Maria"))
        val handoffAtB = now

        now = handoffAtB + 70 * 60_000L
        assertNull(processor().process(batch(event("Pode aguardar só um instante", own = true, time = now), conversationId = otherChat, label = "Maria")))

        now = handoffAtB + 131 * 60_000L
        assertEquals(SendResult.Sent, say("Oi", conversationId = otherChat, label = "Maria", stepMs = 0L))
        assertEquals(SendResult.Sent, say("1", conversationId = otherChat, label = "Maria"))
        assertFalse("Volta automática depois de 2h apaga o carrinho", fake.sent.last().second.contains("Subtotal"))
    }

    @Test
    fun `order turn runner resume preserves original updatedAt`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart()
        assertEquals(SendResult.Sent, say("Falar com a casa"))
        val originalUpdatedAt = requireNotNull(db.dao().conversation(chat)).updatedAt

        val runner = roomOrderTurnRunner(db)
        assertTrue(runner.resume(chat, originalUpdatedAt + 90 * 60_000L))
        val after = requireNotNull(RoomOrderSessionStore(db).load(chat))
        assertEquals(OrderStep.START, after.state.step)
        assertEquals(originalUpdatedAt, after.updatedAt)
        assertEquals(1, after.state.pedido.montagem.carrinho.size)
    }

    // -------------------------------------------------------------------------
    // 4. Localização mandada logo depois de confirmar o pedido
    // -------------------------------------------------------------------------

    @Test
    fun `location right after confirming marks MEDIA attention, says house will see, creates no new order and keeps address`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()

        assertEquals(SendResult.Sent, say("1"))
        val orderBefore = allOrders().single()
        assertEquals(1, orderBefore.order.orderNumber)
        assertEquals("Rua das Flores, 120, portão azul", orderBefore.order.deliveryAddress)
        assertFalse(orderBefore.order.hasLocationPin)

        // Cliente manda localização logo depois de confirmar.
        assertEquals(SendResult.Sent, say("📍 Localização", mediaKind = MediaKind.LOCATION))
        val reply = fake.sent.last().second
        assertTrue("Deve citar o pedido e avisar que a casa vai ver: $reply", reply.contains("#1") && reply.contains("A casa vai ver"))

        val binding = requireNotNull(bindings.get(chat))
        assertEquals(AttentionReason.MEDIA.name, binding.attentionReason)
        assertNotNull(binding.attentionAt)
        assertFalse(binding.paused)
        assertEquals(0, binding.invalidStreak)

        val ordersAfter = allOrders()
        assertEquals("Não pode criar pedido novo", 1, ordersAfter.size)
        assertEquals("Não pode alterar o endereço do pedido", "Rua das Flores, 120, portão azul", ordersAfter.single().order.deliveryAddress)
        assertTrue("Deve marcar hasLocationPin no pedido de entrega aberto", ordersAfter.single().order.hasLocationPin)
        assertTrue("Texto do entregador deve citar a localização", "O cliente mandou a localização" in OrderMessages.courierText(ordersAfter.single(), withEmojis = true, zone = zone))
        assertEquals("Rua das Flores, 120, portão azul", db.dao().client("c-lucas")?.savedAddress)
        assertEquals(OrderStep.COMPLETE, RoomOrderSessionStore(db).load(chat)?.state?.step)
    }

    @Test
    fun `location arriving in the same batch right after confirmation sends both replies, marks MEDIA and creates one order`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        val sentBefore = fake.sent.size

        now += 3_000L
        val confirm = event("1", id = "same-batch-confirm", time = now - 500L)
        val location = event("📍 Localização", id = "same-batch-loc", time = now, mediaKind = MediaKind.LOCATION)
        assertEquals(SendResult.Sent, processor().process(batch(confirm, location)))

        val newReplies = fake.sent.drop(sentBefore).map { it.second }
        assertEquals("Confirmação e resposta da localização devem sair na ordem", 2, newReplies.size)
        assertTrue(newReplies[0].contains("✅ *Recebemos seu pedido #1.*"))
        assertTrue(newReplies[1].contains("#1") && newReplies[1].contains("A casa vai ver"))
        assertEquals(AttentionReason.MEDIA.name, bindings.get(chat)?.attentionReason)
        assertEquals(1, allOrders().size)
        assertEquals("Rua das Flores, 120, portão azul", allOrders().single().order.deliveryAddress)
    }

    // -------------------------------------------------------------------------
    // 5. Mensagens em rajada no restaurante
    // -------------------------------------------------------------------------

    @Test
    fun `same message delivered twice sequentially or concurrently never duplicates reply or order`() = runBlocking<Unit> {
        seedCasaDaPraca()

        // Duplicação concorrente no "Oi" inicial.
        now += 3_000L
        val hiEvent = event("Oi", id = "dup-hi", time = now)
        val hiResults = coroutineScope {
            val one = async { processor().process(batch(hiEvent)) }
            val two = async { processor().process(batch(hiEvent)) }
            listOf(one.await(), two.await())
        }
        assertEquals(1, hiResults.count { it == SendResult.Sent })
        assertEquals(1, hiResults.count { it == null })
        assertEquals(1, fake.sent.size)
        // Reentrega sequencial também não repete.
        assertNull(processor().process(batch(hiEvent)))
        assertEquals(1, fake.sent.size)

        // Avança até o resumo (1 -> Feijoada; 1 -> carrinho; 1 -> bairro; 1 -> endereço; Rua -> confere; 1 -> pagamento; 1 -> resumo).
        for (step in listOf("1", "1", "1", "1", "Rua das Flores, 120, portão azul", "1", "1")) {
            assertEquals(SendResult.Sent, say(step))
        }
        val sentBeforeConfirm = fake.sent.size

        // Duplicação concorrente da mesma confirmação ("1").
        now += 3_000L
        val confirmEvent = event("1", id = "dup-confirm", time = now)
        val confirmResults = coroutineScope {
            val one = async { processor().process(batch(confirmEvent)) }
            val two = async { processor().process(batch(confirmEvent)) }
            listOf(one.await(), two.await())
        }
        assertEquals(1, confirmResults.count { it == SendResult.Sent })
        assertEquals(1, confirmResults.count { it == null })
        assertEquals(sentBeforeConfirm + 1, fake.sent.size)
        assertEquals("Mesmo evento entregue duas vezes gera um pedido só", 1, allOrders().size)
        assertEquals(4_000L, allOrders().single().order.totalCents)
    }

    /** Toque duplo na cerveja: o segundo "1" não pode dizer "tenho 18 anos" a uma pergunta que ainda não saiu. */
    @Test
    fun `double tap never answers the age question before it is sent`() = runBlocking<Unit> {
        seedCasaDaPraca()
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { c, t -> c.copy(itens = listOf(Item(id = "cerveja", categoriaId = "pratos", nome = "Cerveja lata", precoCents = 600L, alcool = true))) to t })
        say("Oi"); say("1")
        now += 3_000L
        processor().process(batch(event("1", id = "dobro-1", time = now - 500L), event("1", id = "dobro-2", time = now)))
        var p = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido
        assertNull("ninguém respondeu a idade", p.montagem.maiorDeIdade); assertTrue(p.montagem.carrinho.isEmpty())
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("18 anos"))
        assertEquals("agora que a pergunta chegou, o 1 vale", SendResult.Sent, say("1"))
        p = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido
        assertEquals(true, p.montagem.maiorDeIdade)
    }

    @Test
    fun `a number that was already on its way does not answer the question that just went out`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart()
        assertEquals(SendResult.Sent, say("1")) // fechar -> bairro
        val antes = fake.sent.last().second
        assertEquals("a pergunta volta", SendResult.Sent, say("1", stepMs = 1_000L))
        assertEquals(Parte.BAIRRO, RoomOrderSessionStore(db).load(chat)?.state?.pedido?.parte)
        assertEquals(antes, fake.sent.last().second)
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(Parte.ENDERECO, RoomOrderSessionStore(db).load(chat)?.state?.pedido?.parte)
    }

    /** Sexta à noite: o "1" chegou junto da pergunta e só foi lido segundos depois. Conta a hora em que ele chegou. */
    @Test
    fun `a number that waited in the queue does not answer the question that went out after it`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart()
        assertEquals(SendResult.Sent, say("1")) // fechar -> bairro
        val chegou = now + 500L
        now += 9_000L
        processor().process(batch(event("1", id = "na-fila", time = chegou)), receivedAt = mapOf("na-fila" to chegou))
        assertEquals(Parte.BAIRRO, RoomOrderSessionStore(db).load(chat)?.state?.pedido?.parte)
        now += 3_000L
        processor().process(batch(event("1", id = "lido", time = now)), receivedAt = mapOf("lido" to now))
        assertEquals(Parte.ENDERECO, RoomOrderSessionStore(db).load(chat)?.state?.pedido?.parte)
    }

    @Test
    fun `two messages sent together in one batch are handled in order`() = runBlocking<Unit> {
        seedCasaDaPraca(retiradaAtiva = true)

        // Rajada 1: "Oi" + "1" juntos -> abre direto o cardápio em ordem, numa única resposta final.
        now += 3_000L
        val r1 = processor().process(
            batch(
                event("Oi", id = "ord-1", time = now - 500L),
                event("1", id = "ord-2", time = now),
            ),
        )
        assertEquals(SendResult.Sent, r1)
        assertEquals("Resposta intermediária do menu é substituída pela do cardápio", 1, fake.sent.size)
        assertTrue(fake.sent.single().second.contains("*1*  Feijoada completa"))

        // Escolhe Feijoada (1) e fecha (1) -> Parte.RECEBER (Entregar / Retirar na casa).
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(Parte.RECEBER, RoomOrderSessionStore(db).load(chat)?.state?.pedido?.parte)

        // Rajada 2: "1" (Entregar) + "1" juntos: o segundo não escolhe bairro (e taxa) de uma lista que o cliente ainda não viu.
        val sentBeforeBurst = fake.sent.size
        now += 3_000L
        val r2 = processor().process(
            batch(
                event("1", id = "ord-3", time = now - 500L),
                event("1", id = "ord-4", time = now),
            ),
        )
        assertEquals(SendResult.Sent, r2)
        assertEquals(sentBeforeBurst + 1, fake.sent.size)
        val semBairro = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido
        assertEquals(Recebimento.ENTREGA, semBairro.recebimento)
        assertEquals(Parte.BAIRRO, semBairro.parte)
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("*1*  Centro"))
        assertEquals(SendResult.Sent, say("1"))
        val pedido = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido
        assertEquals("centro", pedido.bairroId)
        assertEquals(Parte.ENDERECO, pedido.parte)

        // Rajada 3: endereço em duas mensagens juntas -> unidas em ordem.
        now += 3_000L
        val r3 = processor().process(
            batch(
                event("Rua das Flores", id = "ord-5", time = now - 500L),
                event("120, portão azul", id = "ord-6", time = now),
            ),
        )
        assertEquals(SendResult.Sent, r3)
        val comEndereco = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido
        assertEquals("Rua das Flores, 120, portão azul", comEndereco.endereco)
        assertEquals(Parte.CONFERE_ENDERECO, comEndereco.parte)
    }

    /** "*1*" e "1" são a mesma resposta: a segunda é descartada, e por isso a primeira tem de ser entendida, senão o pedido some. */
    @Test
    fun `confirming with the number copied in bold and then typed makes one order`() = runBlocking<Unit> {
        seedCasaDaPraca(); val erros = ArrayList<String>()
        for ((i, rajada) in listOf(listOf("*1*", "1"), listOf("1", "*1*"), listOf("_1_", "1"), listOf("1", "*sim*"), listOf("*sim*", "sim"), listOf("*1*")).withIndex()) {
            val conversa = "wa:" + "$i".repeat(64); seedClient(conversa, "c-$i", "Maria"); reachSummary(conversa, "Maria")
            val pedidos = allOrders().size; val antes = fake.sent.size
            now += 3_000L
            processor().process(batch(*rajada.mapIndexed { n, f -> event(f, time = now - (rajada.size - n) * 400L) }.toTypedArray(), conversationId = conversa, label = "Maria"))
            val saiu = fake.sent.drop(antes).map { it.second }
            if (allOrders().size != pedidos + 1 || saiu.size != 1 || "*Recebemos seu pedido #" !in saiu[0]) erros += "$rajada: ${allOrders().size - pedidos} pedidos, ${saiu.map { it.take(60) }}"
        }
        assertTrue(erros.joinToString("\n"), erros.isEmpty())
    }

    /** Riscado pode ser "desisti": nada é gravado, ele lê o resumo de novo, e o "1" que vem depois confirma. */
    @Test
    fun `a struck through yes on the summary does not record the order`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        for (riscado in listOf("~sim~", "~1~")) {
            val antes = fake.sent.size; now += 60_000L
            processor().process(batch(event(riscado, time = now)))
            assertEquals(riscado, 0, allOrders().size); assertEquals(riscado, antes + 1, fake.sent.size)
            assertEquals(riscado, Parte.RESUMO, requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido.parte)
        }
        now += 60_000L; processor().process(batch(event("1", time = now)))
        assertEquals(1, allOrders().size); assertTrue(fake.sent.last().second, "*Recebemos seu pedido #" in fake.sent.last().second)
    }

    @Test
    fun `confirming with 1 and then the same answer written another way sends only the confirmation`() = runBlocking<Unit> {
        seedCasaDaPraca()
        seedClient(otherChat, "c-maria", "Maria")
        for ((i, caso) in listOf(Triple(chat, "Lucas", "1."), Triple(otherChat, "Maria", "opção 1")).withIndex()) {
            val (conversa, nome, repetido) = caso
            reachSummary(conversa, nome)
            val antes = fake.sent.size
            now += 3_000L
            processor().process(batch(event("1", time = now - 400L), event(repetido, time = now), conversationId = conversa, label = nome))
            assertEquals("\"1\" e \"$repetido\"", antes + 1, fake.sent.size)
            assertTrue(fake.sent.last().second, fake.sent.last().second.contains("✅ *Recebemos seu pedido #${i + 1}.*"))
            assertEquals(i + 1, allOrders().size)
        }
    }

    @Test
    fun `confirming twice in burst or while confirmation is pending creates one order with the same total`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        val sentBefore = fake.sent.size

        // Caso A: dois "1" no mesmo lote -> descarta o segundo "1" redundante e grava um pedido só.
        now += 3_000L
        val res = processor().process(
            batch(
                event("1", id = "c2-a1", time = now - 400L),
                event("1", id = "c2-a2", time = now),
            ),
        )
        assertEquals(SendResult.Sent, res)
        assertEquals(sentBefore + 1, fake.sent.size)
        assertEquals(1, allOrders().size)
        assertEquals(4_000L, allOrders().single().order.totalCents)

        // Caso B: outra conversa, confirmação fica PENDING (1ª tentativa indisponível) e chega outro "1" antes de sair.
        seedClient(otherChat, "c-maria", "Maria")
        reachSummary(otherChat, "Maria")
        val sentBeforeB = fake.sent.size

        val unavailable = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String) = SendResult.Unavailable("Notificação indisponível")
        }
        now += 3_000L
        val firstConfirmEvent = event("1", id = "c2-b1", time = now)
        val firstAttempt = processor(adapter = unavailable).process(
            batch(firstConfirmEvent, conversationId = otherChat, label = "Maria"),
        )
        assertTrue(firstAttempt is SendResult.Unavailable)
        assertEquals("PENDING", db.dao().outboxMessage("reply:c2-b1")?.state)
        assertEquals(2, allOrders().size)

        now += 3_000L
        val secondConfirmEvent = event("1", id = "c2-b2", time = now)
        val secondConfirm = processor().process(
            batch(firstConfirmEvent, secondConfirmEvent, conversationId = otherChat, label = "Maria"),
        )
        assertEquals(SendResult.Sent, secondConfirm)
        assertEquals("Deve entregar apenas a confirmação pendente, sem abrir menu nem segundo pedido", sentBeforeB + 1, fake.sent.size)
        assertTrue(fake.sent.last().second.contains("✅ *Recebemos seu pedido #2.*"))
        assertEquals("SENT", db.dao().outboxMessage("reply:c2-b1")?.state)
        assertNull(db.dao().outboxMessage("reply:c2-b2"))
        assertEquals(2, allOrders().size)
        assertEquals(4_000L, allOrders().first { it.order.orderNumber == 2 }.order.totalCents)
    }

    @Test
    fun `early 1 sent together with payment before summary is delivered never creates an order`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart()
        for (input in listOf("1", "1", "Rua das Flores, 120, portão azul", "1")) {
            assertEquals(SendResult.Sent, say(input))
        }
        assertEquals(Parte.PAGAMENTO, RoomOrderSessionStore(db).load(chat)?.state?.pedido?.parte)

        // Cliente manda "1" (Pix) e logo "1" (tentando confirmar antes de ver o resumo) no mesmo lote.
        now += 3_000L
        assertEquals(
            SendResult.Sent,
            processor().process(
                batch(
                    event("1", id = "early-pay", time = now - 300L),
                    event("1", id = "early-confirm", time = now),
                ),
            ),
        )
        assertTrue("Resumo ainda não tinha saído: nenhum pedido pode nascer", allOrders().isEmpty())
        assertTrue(fake.sent.last().second.contains("📋 *Confira seu pedido*"))
        assertEquals(Parte.RESUMO, RoomOrderSessionStore(db).load(chat)?.state?.pedido?.parte)
    }

    // -------------------------------------------------------------------------
    // 6. Preço cobrado é sempre o do banco no instante de confirmar
    // -------------------------------------------------------------------------

    @Test
    fun `item price changed in database mid conversation shows new total before confirming and charges database price`() = runBlocking<Unit> {
        seedCasaDaPraca(precoFeijoadaCents = 3_500L, taxaCentroCents = 500L)
        reachSummary()
        assertTrue("Resumo inicial mostra preço velho: ${fake.sent.last().second}", fake.sent.last().second.contains("R$ 40,00"))

        // Casa sobe a Feijoada completa no banco de R$ 35,00 para R$ 42,00 antes de o cliente confirmar.
        assertEquals(
            ResultadoDaMudanca.Gravada,
            RoomCasaRepository(db).mudar { c, t ->
                c.copy(itens = c.itens.map { if (it.id == "feijoada") it.copy(precoCents = 4_200L) else it }) to t
            },
        )

        // 1º "1": não grava pelo preço velho; mostra o novo resumo com o novo valor (R$ 47,00).
        assertEquals(SendResult.Sent, say("1"))
        assertTrue("Nenhum pedido pode ser gravado com preço antigo", allOrders().isEmpty())
        val updatedSummary = fake.sent.last().second
        assertTrue("Deve avisar que o preço mudou: $updatedSummary", updatedSummary.contains("mudou de R$ 35,00 para R$ 42,00"))
        assertTrue("Deve mostrar novo total antes de confirmar: $updatedSummary", updatedSummary.contains("R$ 47,00"))
        assertEquals(Parte.RESUMO, RoomOrderSessionStore(db).load(chat)?.state?.pedido?.parte)

        // 2º "1": agora sim, cliente viu o preço novo -> grava com o preço do banco.
        assertEquals(SendResult.Sent, say("1"))
        val confirmReply = fake.sent.last().second
        assertTrue(confirmReply.contains("✅ *Recebemos seu pedido #1.*"))
        assertTrue(confirmReply.contains("R$ 47,00"))

        val saved = allOrders().single()
        assertEquals(4_200L, saved.order.subtotalCents)
        assertEquals(500L, saved.order.deliveryFeeCents)
        assertEquals(4_700L, saved.order.totalCents)
        assertEquals(4_200L, saved.items.single().unitPriceCents)
    }

    @Test
    fun `delivery fee changed in database mid conversation shows new total before confirming and charges database fee`() = runBlocking<Unit> {
        seedCasaDaPraca(precoFeijoadaCents = 3_500L, taxaCentroCents = 500L)
        reachSummary()
        assertTrue(fake.sent.last().second.contains("R$ 40,00"))

        // Casa muda a taxa do bairro Centro de R$ 5,00 para R$ 8,00 no banco.
        RoomStoreRepository(db).saveNeighborhood(Neighborhood(id = "centro", name = "Centro", deliveryFeeCents = 800L))

        // 1º "1": não grava; reexibe resumo com a taxa nova (R$ 8,00) e total R$ 43,00.
        assertEquals(SendResult.Sent, say("1"))
        assertTrue("Nenhum pedido pode ser gravado com taxa antiga", allOrders().isEmpty())
        val updatedSummary = fake.sent.last().second
        assertTrue("Deve avisar a nova taxa de entrega: $updatedSummary", updatedSummary.contains("Entrega para Centro: R$ 8,00"))
        assertTrue("Deve mostrar novo total: $updatedSummary", updatedSummary.contains("R$ 43,00"))

        // 2º "1": confirma com a taxa do banco.
        assertEquals(SendResult.Sent, say("1"))
        val saved = allOrders().single()
        assertEquals(3_500L, saved.order.subtotalCents)
        assertEquals(800L, saved.order.deliveryFeeCents)
        assertEquals(4_300L, saved.order.totalCents)
    }

    // -------------------------------------------------------------------------
    // 7. Recado que promete a casa: a resposta sai e a casa é avisada, pelo caminho inteiro
    // -------------------------------------------------------------------------

    private suspend fun assertHouseCalled(texto: String) {
        assertEquals("a resposta precisa SAIR: $texto", SendResult.Sent, say(texto))
        assertTrue("a casa precisa ser avisada: $texto", isWaitingForStoreNow(db, chat))
    }

    @Test
    fun `note after the order is answered and reaches the house and zero returns to the robot`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertHouseCalled("esqueci de falar, é sem cebola")
        assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith("Avisei a casa para ler sua mensagem sobre o pedido #1."))
        assertEquals(SendResult.Sent, say("0"))
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("*1*  🍽️ Fazer pedido"))
    }

    @Test
    fun `asking for a late order is answered and reaches the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertTrue(OrderStore(db).moveStatus(allOrders().single().order.id, OrderStatus.ACCEPTED, now) is StatusChangeResult.Moved)
        now = requireNotNull(allOrders().single().order.previsaoAte) + 60_000L
        assertHouseCalled("cadê meu pedido?")
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("Passou da hora prevista."))
    }

    @Test
    fun `client who paid a pix order the house refused reaches the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertTrue(OrderStore(db).moveStatus(allOrders().single().order.id, OrderStatus.CANCELLED, now, "Acabou um item") is StatusChangeResult.Moved)
        assertHouseCalled("já fiz o pix")
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("pedido #1"))
    }

    /** O app cancela com motivo, a casa toca em enviar e o WhatsApp mostra o recado como mensagem dela. Devolve o recado, sem mandar processar. */
    private suspend fun casaRecusa(motivo: MotivoDaRecusa = MotivoDaRecusa.ACABOU): OperationalEvent {
        now += 3_000L
        val relogio = pedidosNowEpochMs
        pedidosNowEpochMs = { now }
        try {
            cancelarPedido(context, db, allOrders().maxBy { it.order.orderNumber }.order.id, motivo, semMotivo = null)
        } finally {
            pedidosNowEpochMs = relogio
        }
        return event(db.dao().outboxMessages().last { it.state == ManualNotifyEcho.STATE }.body, time = now, own = true)
    }

    private suspend fun pedidoEsperandoACasa(fala: String = "manda talher por favor") {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertHouseCalled(fala)
        avisos.clear()
    }

    @Test
    fun `the refusal message ends the wait and the zero it teaches brings the menu`() = runBlocking<Unit> {
        pedidoEsperandoACasa()
        val antes = fake.sent.size
        processor().process(batch(casaRecusa()))
        assertFalse("o recado não é a casa atendendo na mão", requireNotNull(bindings.get(chat)).paused)
        assertFalse(isWaitingForStoreNow(db, chat))
        assertEquals("o recado já foi a resposta", antes, fake.sent.size)
        assertTrue("o aviso de quem espera sai da bandeja", avisos.any { it is OwnerNotice.LeftWaiting })
        assertTrue("a casa acabou de responder", avisos.none { it is OwnerNotice.PrecisaOlhar })
        assertEquals(SendResult.Sent, say("0"))
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("*1*  Fazer pedido"))
    }

    @Test
    fun `the zero in the same batch as the refusal message brings the menu`() = runBlocking<Unit> {
        pedidoEsperandoACasa()
        val recado = casaRecusa()
        now += 5_000L
        assertEquals(SendResult.Sent, processor().process(batch(recado, event("0"))))
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("*1*  Fazer pedido"))
    }

    @Test
    fun `saying the pix was paid after the refusal message calls the house again`() = runBlocking<Unit> {
        pedidoEsperandoACasa()
        processor().process(batch(casaRecusa()))
        avisos.clear()
        assertHouseCalled("já fiz o pix")
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("pedido #1"))
        assertTrue("o celular da casa toca", avisos.any { it is OwnerNotice.StoreRequested })
    }

    @Test
    fun `the house that also typed keeps the conversation after the refusal message`() = runBlocking<Unit> {
        pedidoEsperandoACasa()
        val recado = casaRecusa()
        now += 5_000L
        processor().process(batch(recado, event("mas tenho strogonoff, quer?", own = true)))
        assertTrue("no mesmo lote", requireNotNull(bindings.get(chat)).paused)
        val antes = fake.sent.size
        say("quero sim")
        assertEquals(antes, fake.sent.size)

        // Digitou antes, e a pausa ainda vale quando o recado sai.
        assertTrue(bindings.resume(chat, now))
        reachSummary(); say("1"); assertHouseCalled("manda talher por favor")
        now += 3_000L
        processor().process(batch(event("oi, já vejo aqui", own = true)))
        processor().process(batch(casaRecusa()))
        assertTrue("em lotes separados", requireNotNull(bindings.get(chat)).paused)
    }

    @Test
    fun `other notices sent by the house still pause the conversation that waited`() = runBlocking<Unit> {
        pedidoEsperandoACasa()
        now += 3_000L
        ManualNotifyEcho.record(db, chat, "*Seu pedido #1 foi aceito!*")
        processor().process(batch(event("Seu pedido #1 foi aceito!", own = true)))
        assertTrue(requireNotNull(bindings.get(chat)).paused)
    }

    @Test
    fun `what the client said before the refusal message is not answered late`() = runBlocking<Unit> {
        pedidoEsperandoACasa()
        now += 3_000L
        val atrasada = event("0")
        val recado = casaRecusa()
        val antes = fake.sent.size
        processor().process(batch(atrasada, recado))
        assertFalse(isWaitingForStoreNow(db, chat))
        assertEquals(antes, fake.sent.size)
        now += 5_000L
        assertEquals(SendResult.Sent, processor().process(batch(atrasada, recado, event("oi"))))
        assertEquals("só a mensagem nova tem resposta", antes + 1, fake.sent.size)
    }

    /** O primeiro pedido já foi entregue, o segundo está na casa e o terceiro está no carrinho. */
    private suspend fun carrinhoComPedidoNaCasa() {
        seedCasaDaPraca()
        // Quem já recebeu um pedido pode montar outro com o segundo ainda na casa.
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        for (passo in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) OrderStore(db).moveStatus(allOrders().single().order.id, passo, now)
        reachCart()
        repeat(8) { if (allOrders().size < 2) say(if (pedido().parte == Parte.ENDERECO) "Rua das Flores, 120" else "1") }
        assertEquals(2, allOrders().size)
        say("Oi"); repeat(4) { if (RoomOrderSessionStore(db).load(chat)?.state?.pedido?.montagem?.carrinho.isNullOrEmpty()) say("1") }
        assertEquals(fake.sent.last().second, 1, pedido().montagem.carrinho.size)
    }

    @Test
    fun `cart and allergy said while waiting survive the refusal message as they survive the zero`() = runBlocking<Unit> {
        carrinhoComPedidoNaCasa()
        say("tenho alergia")
        assertTrue(isWaitingForStoreNow(db, chat)); avisos.clear()
        // O resto da frase chega junto com o recado.
        now += 3_000L; val resto = event("a camarão")
        processor().process(batch(resto, casaRecusa()))
        assertFalse(isWaitingForStoreNow(db, chat))
        assertEquals("tenho alergia a camarão", pedido().observacao)
        assertEquals(1, pedido().montagem.carrinho.size)
        assertEquals("alergia a casa sempre lê", 1, avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().count { it.motivo == AttentionReason.HUMAN })
    }

    /** O WhatsApp às vezes entrega depois do recado o que o cliente escreveu antes dele: ninguém leu ainda. */
    @Test
    fun `allergy written before the refusal message and delivered after it is not lost`() = runBlocking<Unit> {
        carrinhoComPedidoNaCasa()
        say("tenho alergia a camarão"); assertTrue(isWaitingForStoreNow(db, chat))
        val recado = casaRecusa()
        processor().process(batch(recado)); assertFalse(isWaitingForStoreNow(db, chat))
        now += 2_000L
        processor().process(batch(event("tenho alergia a amendoim", time = recado.timestamp - 1_000L), recado))
        val nota = pedido().observacao
        assertTrue(nota, "camarão" in nota && "amendoim" in nota)
    }

    @Test
    fun `pix paid before the refusal message and delivered after it still calls the house`() = runBlocking<Unit> {
        pedidoEsperandoACasa()
        val recado = casaRecusa()
        processor().process(batch(recado)); avisos.clear()
        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("já fiz o pix", time = recado.timestamp - 1_000L), recado)))
        assertTrue(isWaitingForStoreNow(db, chat)); assertTrue(avisos.any { it is OwnerNotice.StoreRequested })
    }

    /** Processador que já não acha na bandeja a notificação do lote: [confere] diz o que ele encontra a cada conferência. */
    private fun semNotificacao(ligado: Boolean = true, settings: MessagingSettings? = null, confere: () -> Boolean = { false }) = OperationalMessageProcessor(
        db = db, adapter = fake, enabled = { ligado }, now = { now }, settings = settings, snapshotCurrent = { confere() }, onOwnerNotice = { avisos += it },
    )

    @Test
    fun `message that replaces the notification of the refusal message is still answered`() = runBlocking<Unit> {
        // A notificação muda antes de o robô começar, ou já com a gravação em curso.
        for (conferenciasBoas in 0..2) {
            if (conferenciasBoas == 0) seedCasaDaPraca()
            reachSummary(); say("1"); assertHouseCalled("manda talher por favor"); avisos.clear()
            val recado = casaRecusa()
            now += 1_000L; val poxa = event("poxa")
            var conferencias = 0
            assertNull(semNotificacao { conferencias++ < conferenciasBoas }.process(batch(recado, poxa)))
            assertFalse("a espera acaba ($conferenciasBoas)", isWaitingForStoreNow(db, chat))
            assertFalse(requireNotNull(bindings.get(chat)).paused)
            assertTrue("sai da bandeja", avisos.any { it is OwnerNotice.LeftWaiting }); avisos.clear()
            now += 1_000L
            assertEquals(SendResult.Sent, processor().process(batch(recado, poxa, event("já fiz o pix"))))
            assertTrue("a casa é chamada ($conferenciasBoas)", isWaitingForStoreNow(db, chat)); assertTrue(avisos.any { it is OwnerNotice.StoreRequested })
            say("0")
        }
    }

    @Test
    fun `refusal message in a dismissed notification ends the wait`() = runBlocking<Unit> {
        pedidoEsperandoACasa()
        semNotificacao().recordOwnerSpeechOfStaleBatch(batch(casaRecusa()))
        assertFalse(isWaitingForStoreNow(db, chat)); assertFalse(requireNotNull(bindings.get(chat)).paused)
        assertTrue(avisos.any { it is OwnerNotice.LeftWaiting })
        assertEquals(SendResult.Sent, say("0"))
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("*1*  Fazer pedido"))
    }

    /** A espera acaba com o recado: o que a casa ainda não leu precisa de aviso próprio. */
    @Test
    fun `photo, complaint or payment sent right before the refusal message still warns the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val casos = listOf(
            Triple("📷 Foto", MediaKind.IMAGE, AttentionReason.MEDIA),
            Triple("🎤 Mensagem de voz (0:05)", MediaKind.AUDIO, AttentionReason.MEDIA),
            Triple("passei mal com a comida de vocês", MediaKind.TEXT, AttentionReason.HUMAN),
            Triple("já fiz o pix", MediaKind.TEXT, AttentionReason.HUMAN),
            Triple("poxa", MediaKind.TEXT, null),
        )
        for (dispensada in listOf(false, true)) for ((fala, tipo, motivo) in casos) {
            reachSummary(); say("1"); assertHouseCalled("manda talher por favor")
            now += 2_000L; val antes = event(fala, mediaKind = tipo)
            val recado = casaRecusa(); avisos.clear()
            if (dispensada) semNotificacao().recordOwnerSpeechOfStaleBatch(batch(antes, recado)) else processor().process(batch(antes, recado))
            assertFalse(fala, isWaitingForStoreNow(db, chat))
            assertTrue("o aviso novo vem depois de tirar o de espera", avisos.first() is OwnerNotice.LeftWaiting)
            assertEquals("$fala, dispensada=$dispensada", listOfNotNull(motivo), avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().map { it.motivo })
        }
    }

    /** O recado da recusa encerra a espera, e o que é grave toca como em toda espera: escrito antes dele, ou depois numa notificação já dispensada. */
    @Test
    fun `allergy and being sick around the refusal message ring as they ring in any wait`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val casos = listOf(
            "sou alérgica a camarão" to listOf(AssuntoGrave.ALERGIA), "passei mal com a comida de vocês" to listOf(AssuntoGrave.PASSOU_MAL), "comi camarão e minha garganta fechou, sou alérgica" to listOf(AssuntoGrave.ALERGIA, AssuntoGrave.PASSOU_MAL),
            "poxa" to null, "já fiz o pix" to null, "veio errado" to null,
        )
        for (jeito in listOf("antes", "antes, dispensada", "depois, dispensada")) for ((fala, assuntos) in casos) {
            reachSummary(); say("1"); assertHouseCalled("manda talher por favor")
            now += 2_000L; val antes = event(fala, id = "$jeito-$fala"); val recado = casaRecusa(); avisos.clear()
            when (jeito) {
                "antes" -> processor().process(batch(antes, recado))
                "antes, dispensada" -> repeat(2) { semNotificacao().recordOwnerSpeechOfStaleBatch(batch(antes, recado)) }
                else -> { now += 1_000L; val depois = event(fala, id = "$jeito-$fala"); repeat(2) { semNotificacao().recordOwnerSpeechOfStaleBatch(batch(recado, depois)) } }
            }
            assertFalse("$jeito, $fala", isWaitingForStoreNow(db, chat)); assertTrue("$jeito, $fala", avisos.first() is OwnerNotice.LeftWaiting)
            assertEquals("$jeito, $fala", listOfNotNull(assuntos), avisos.filterIsInstance<OwnerNotice.AssuntoNaEspera>().map { it.assuntos }); say("0")
        }
    }

    /** Resposta ao recado numa notificação já dispensada: o robô não responde sem ela, e ninguém ficaria sabendo. */
    @Test
    fun `payment, complaint or photo sent after the refusal message in a dismissed notification warns the house once`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val casos = listOf(
            Triple("já fiz o pix", MediaKind.TEXT, AttentionReason.HUMAN),
            Triple("passei mal com a comida de vocês", MediaKind.TEXT, AttentionReason.HUMAN),
            Triple("📷 Foto", MediaKind.IMAGE, AttentionReason.MEDIA),
            // O recado do Pix pede resposta: só o obrigado e o voto não dizem nada.
            Triple("poxa", MediaKind.TEXT, AttentionReason.HUMAN),
            Triple("ok, aguardo", MediaKind.TEXT, AttentionReason.HUMAN),
            Triple("obrigado", MediaKind.TEXT, null),
        )
        for ((fala, tipo, motivo) in casos) {
            reachSummary(); say("1"); assertHouseCalled("manda talher por favor")
            val recado = casaRecusa(); avisos.clear()
            now += 1_000L; val depois = event(fala, mediaKind = tipo)
            fun porOlhar() = avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().map { it.motivo }
            repeat(2) { semNotificacao().recordOwnerSpeechOfStaleBatch(batch(recado, depois)) }
            assertFalse("a espera acaba: $fala", isWaitingForStoreNow(db, chat)); assertFalse(requireNotNull(bindings.get(chat)).paused)
            assertTrue("o aviso novo vem depois de tirar o de espera", avisos.first() is OwnerNotice.LeftWaiting)
            assertEquals(fala, listOfNotNull(motivo), porOlhar())
            // O que ele escreveu não consta como visto: se a notificação voltar, o robô responde.
            now += 1_000L; val saiu = fake.sent.size
            val resultado = processor().process(batch(recado, depois))
            if (motivo != null) assertEquals(fala, SendResult.Sent, resultado)
            assertEquals(fala, if (motivo == null) saiu else saiu + 1, fake.sent.size)
            assertEquals("não avisa em dobro: $fala", listOfNotNull(motivo), porOlhar())
            say("0")
        }
    }

    /** Quem já pagou e foi cancelado tem dinheiro a receber: qualquer jeito de dizer que pagou avisa, e a cortesia não. */
    @Test
    fun `every way of saying the pix was paid before the refusal message warns the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pagou = listOf("o pix", "a transferência", "o depósito", "o comprovante").flatMap { coisa ->
            val nome = coisa.drop(2)
            listOf("fiz $coisa", "mandei $coisa", "enviei $coisa", "passei $coisa", "$nome feito", "$nome enviado", "$coisa já foi")
        } + listOf(
            "tá pago", "já tá pago", "está pago", "pago", "paguei", "já paguei", "acabei de pagar", "vou pagar agora", "pagamento feito", "fiz o pagamento",
            "quero meu dinheiro de volta", "cadê meu dinheiro", "já enviei", "mandei os 40 reais", "o valor saiu da minha conta", "e meus 40 reais?", "tá quitado",
        )
        val cortesia = listOf("ok", "obrigado", "tudo bem", "poxa")
        for (dispensada in listOf(false, true)) for (fala in pagou + cortesia) {
            // A casa é chamada de novo e manda o recado, sem montar um pedido a cada volta. Os minutos folgam o limite de respostas por hora.
            now += 120_000L; assertHouseCalled("falar com a casa")
            now += 2_000L; val antes = event(fala)
            now += 2_000L; ManualNotifyEcho.record(db, chat, "*Seu pedido #1 foi cancelado.*", now = now, refusal = true)
            val recado = event("*Seu pedido #1 foi cancelado.*", own = true); avisos.clear()
            if (dispensada) semNotificacao().recordOwnerSpeechOfStaleBatch(batch(antes, recado)) else processor().process(batch(antes, recado))
            assertFalse(fala, isWaitingForStoreNow(db, chat))
            val motivos = avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().map { it.motivo }
            assertEquals("$fala, dispensada=$dispensada", if (fala in cortesia) emptyList() else listOf(AttentionReason.HUMAN), motivos)
        }
    }

    @Test
    fun `refusal message seen with the listener down ends the wait but not with the robot off`() = runBlocking<Unit> {
        pedidoEsperandoACasa()
        semNotificacao(ligado = false).recordOwnerSpeechOfStaleBatch(batch(casaRecusa()))
        assertTrue("robô desligado: a conversa continua com a casa", isWaitingForStoreNow(db, chat))
        say("0"); reachSummary(); say("1"); assertHouseCalled("manda talher por favor")
        val settings = MessagingSettings(context).apply { clearLocalData(); operationalEnabled = true; paused = false; setListenerConnected(false) }
        try {
            semNotificacao(ligado = false, settings = settings).recordOwnerSpeechOfStaleBatch(batch(casaRecusa()))
        } finally {
            settings.clearLocalData()
        }
        assertFalse(isWaitingForStoreNow(db, chat))
    }

    /** Fora do turno, um erro solto para o robô para todos os clientes: o defeito de uma conversa só não pode chegar lá. */
    @Test
    fun `defect in one conversation does not stop the robot when the refusal message is gone from the tray`() = runBlocking<Unit> {
        pedidoEsperandoACasa()
        now += 1_000L; val antes = event("sou alérgica a camarão")
        val comDefeito = object : InboundConversationEngine by ProductionOrderEngine {
            override suspend fun anotaSemResponder(db: AppDatabase, conversationId: String, clientId: String, body: String, mediaKind: MediaKind, now: Long) = error("defeito")
        }
        val settings = MessagingSettings(context).apply { clearLocalData(); operationalEnabled = true; paused = false; setListenerConnected(true) }
        val errosAntes = RobotDiary(context).events().count { it.type.startsWith(RobotDiary.ERRO_NA_CONVERSA) }
        try {
            OperationalMessageProcessor(db, fake, { true }, { now }, settings = settings, conversationEngine = comDefeito, onOwnerNotice = { avisos += it })
                .recordOwnerSpeechOfStaleBatch(batch(antes, casaRecusa()))
            assertTrue("o robô segue ligado", settings.operationalEnabled); assertFalse(settings.paused)
        } finally {
            settings.clearLocalData()
        }
        assertTrue("continua na lista de quem espera a casa", isWaitingForStoreNow(db, chat)); assertTrue(avisos.isEmpty())
        val erros = RobotDiary(context).events().map { it.type }.filter { it.startsWith(RobotDiary.ERRO_NA_CONVERSA) }
        assertEquals("o defeito fica no diário", errosAntes + 1, erros.size)
        assertTrue(erros.last(), Regex(".*IllegalStateException em \\w+\\.kt:\\d+, ao encerrar a espera").matches(erros.last()))
    }

    @Test
    fun `house speech next to the refusal message in a dismissed notification still pauses`() = runBlocking<Unit> {
        pedidoEsperandoACasa()
        val recado = casaRecusa()
        now += 1_000L
        semNotificacao().recordOwnerSpeechOfStaleBatch(batch(recado, event("mas tenho strogonoff, quer?", own = true)))
        assertTrue(requireNotNull(bindings.get(chat)).paused)
    }

    /** O cancelado pode ser o mais antigo dos dois, e pago no cartão: nem o último pedido nem o último Pix falam dele. */
    @Test
    fun `my order names the open one and the one just cancelled whichever came first`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); say("1")
        val store = OrderStore(db); val modelo = requireNotNull(db.orders().newestOrderForClient("c-lucas"))
        assertTrue(store.moveStatus(modelo.id, OrderStatus.CANCELLED, now) is StatusChangeResult.Moved); now += 24 * 3_600_000L + 60_000L
        for (forma in listOf("PIX", "CARD")) for (maisAntigo in listOf(false, true)) {
            val (primeiro, segundo) = listOf(20, 10).map { minutos ->
                val numero = requireNotNull(allOrders().maxOfOrNull { it.order.orderNumber }) + 1
                modelo.copy(id = "o$numero", orderNumber = numero, paymentMethod = forma, createdAt = now - minutos * 60_000L, previsaoDe = null, previsaoAte = null).also { db.orders().insertOrder(it) }
            }
            val (cancelado, aberto) = if (maisAntigo) primeiro to segundo else segundo to primeiro
            assertTrue(store.moveStatus(cancelado.id, OrderStatus.CANCELLED, now, "Acabou um item") is StatusChangeResult.Moved)
            assertEquals(SendResult.Sent, say("meu pedido"))
            val fala = fake.sent.last().second; val onde = "forma=$forma, maisAntigo=$maisAntigo: $fala"
            assertTrue(onde, "*Pedido #${aberto.orderNumber}*" in fala); assertTrue(onde, "O pedido #${cancelado.orderNumber} foi cancelado." in fala)
            assertEquals(onde, forma == "PIX", "Se você já fez o Pix, responda aqui para a casa devolver o valor." in fala)
            // Passa do prazo em que o robô ainda conta o cancelado, para a volta seguinte começar limpa.
            assertTrue(store.moveStatus(aberto.id, OrderStatus.CANCELLED, now) is StatusChangeResult.Moved); now += 24 * 3_600_000L + 60_000L
        }
    }

    /** Pagou o Pix, a casa recusou e ele respondeu "ok, aguardo" ao recado: calado, ninguém devolvia. */
    @Test
    fun `short answer to the pix refusal reaches the house once`() = runBlocking<Unit> {
        seedCasaDaPraca()
        for (esperava in listOf(true, false)) for (falas in listOf(listOf("ok, aguardo"), listOf("ok", "estou no aguardo"), listOf("👍"))) {
            now += 300_000L; reachSummary(); say("1"); val numero = allOrders().maxOf { it.order.orderNumber }
            // Com a conversa esperando a casa, o recado a leva ao começo; sem esperar, ela continua em "pedido confirmado".
            if (esperava) assertHouseCalled("manda talher por favor")
            processor().process(batch(casaRecusa()))
            val onde = "esperava=$esperava, $falas"; assertFalse(onde, isWaitingForStoreNow(db, chat))
            assertEquals(onde, if (esperava) OrderStep.START else OrderStep.COMPLETE, RoomOrderSessionStore(db).load(chat)?.state?.step ?: OrderStep.START)
            now += 5_000L; val antes = fake.sent.size; avisos.clear()
            processor().process(batch(*falas.map { event(it) }.toTypedArray()))
            assertTrue(onde, isWaitingForStoreNow(db, chat)); assertEquals(onde, antes + 1, fake.sent.size); // Quem aguarda não sabe do cancelamento, e lê isso também. Depois do "ok" a casa já foi chamada, e o balão seguinte não tem resposta.
            assertEquals(onde, (if ("aguardo" in falas.first()) "O pedido #$numero foi cancelado.\n\n" else "") + TextosDaCasa.recado(numero), fake.sent.last().second)
            val avisou = avisos.toList(); assertTrue(onde, avisou.isNotEmpty())
            say("ok"); say("aguardo")
            assertEquals("$onde, de novo", antes + 1, fake.sent.size); assertEquals("um aviso só: $onde", avisou, avisos.toList())
            say("0")
        }
    }

    /** O robô pede "responda aqui para a casa devolver o valor", e a resposta não podia morrer no menu. */
    @Test
    fun `answering the invitation about the cancelled pix reaches the house from the menu`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); say("1")
        val pix = requireNotNull(db.orders().newestOrderForClient("c-lucas")); assertEquals("PIX", pix.paymentMethod)
        assertTrue(OrderStore(db).moveStatus(pix.id, OrderStatus.CANCELLED, now) is StatusChangeResult.Moved)
        for (comOutro in listOf(false, true)) {
            if (comOutro) db.orders().insertOrder(pix.copy(id = "o-novo", orderNumber = pix.orderNumber + 1, status = "NEW", paymentMethod = "CARD", createdAt = now, previsaoDe = null, previsaoAte = null))
            for (fala in listOf("sim", "34999990000")) {
                now += 60_000L; say("0"); assertEquals(SendResult.Sent, say("cadê?"))
                assertTrue(fake.sent.last().second, "responda aqui para a casa devolver o valor" in fake.sent.last().second)
                assertHouseCalled(fala); assertTrue(fake.sent.last().second, "#${pix.orderNumber}." in fake.sent.last().second)
            }
        }
    }

    @Test
    fun `asking for the pix back reaches the house even after a newer order`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertTrue(OrderStore(db).moveStatus(allOrders().single().order.id, OrderStatus.CANCELLED, now, "Acabou um item") is StatusChangeResult.Moved)
        // Segundo pedido: o endereço já é conhecido, então o número de perguntas pode ser outro.
        reachCart()
        repeat(8) {
            if (allOrders().size == 2) return@repeat
            val parte = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido.parte
            assertEquals("parte $parte", SendResult.Sent, say(if (parte == Parte.ENDERECO) "Rua das Flores, 120" else "1"))
        }
        assertEquals(2, allOrders().size)
        for (fala in listOf("cadê meu pix de volta?", "manda meu pix de volta", "tem como mandar o pix de volta?", "cadê meu pix?", "o pix caiu?")) {
            assertHouseCalled(fala)
            // O 0 devolve ao robô e deixa o menu na tela: a próxima fala chega por lá.
            assertEquals(SendResult.Sent, say("0"))
            assertFalse(isWaitingForStoreNow(db, chat))
        }
    }

    @Test
    fun `audio, pix photo and three misunderstandings warn the house as the reply promises`() = runBlocking<Unit> {
        seedCasaDaPraca()
        fun motivos() = avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().map { it.motivo }
        assertEquals(SendResult.Sent, say("Oi"))
        assertEquals(SendResult.Sent, say("🎤 Mensagem de voz (0:05)", mediaKind = MediaKind.AUDIO))
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("já avisei a casa"))
        assertEquals(listOf(AttentionReason.MEDIA), motivos())
        assertEquals(SendResult.Sent, say("0"))
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("📷 Foto", mediaKind = MediaKind.IMAGE))
        assertEquals(listOf(AttentionReason.MEDIA, AttentionReason.PIX_RECEIPT), motivos())
        // Com pedido na casa, o que o robô não entendeu pode ser do pedido, e chama a casa de primeira.
        say("0"); say("abacate")
        assertEquals(TextosDaCasa.recado(1), fake.sent.last().second); assertTrue("a casa foi chamada", avisos.last() is OwnerNotice.StoreRequested)
        // Sem pedido, só no terceiro erro.
        seedClient(otherChat, "c-bia", "Bia")
        for (ruim in listOf("Oi", "abacate", "acerola", "pitanga")) say(ruim, otherChat, "Bia")
        assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith("Não consegui entender. Já avisei a casa"))
        assertTrue("a casa foi chamada", avisos.last() is OwnerNotice.StoreRequested)
        assertEquals("quem errou três vezes volta com o 0", SendResult.Sent, say("0", otherChat, "Bia"))
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("*1*  🍽️ Fazer pedido"))
        assertEquals("depois do 0, um erro não cala o robô", SendResult.Sent, say("abacate", otherChat, "Bia"))
    }

    @Test
    fun `pix photo sent while the note waits for the house still warns the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertHouseCalled("manda talher por favor")
        avisos.clear()
        now += 2 * 60_000L
        say("📷 Foto", mediaKind = MediaKind.IMAGE)
        assertEquals(listOf(AttentionReason.PIX_RECEIPT), avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().map { it.motivo })
        now += 11 * 60_000L
        assertEquals("o lembrete sai", SendResult.Sent, say("viram?"))
        assertTrue("e a casa é avisada de novo", avisos.any { it is OwnerNotice.StoreRequested })
        say("🎤 Mensagem de voz (0:05)", mediaKind = MediaKind.AUDIO)
        assertEquals(AttentionReason.MEDIA, avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().last().motivo)
    }

    @Test
    fun `hours after a note nobody gave back the robot serves the client again`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertHouseCalled("manda talher por favor")
        now += 60 * 60_000L
        say("e guardanapo")
        assertTrue("uma hora depois ainda espera", isWaitingForStoreNow(db, chat))
        now += 3 * 60 * 60_000L
        assertEquals(SendResult.Sent, say("oi"))
        assertFalse(isWaitingForStoreNow(db, chat))
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("*1*  🍽️ Fazer pedido"))
    }

    /** A cópia restaurada liga o robô de novo: o que já estava na bandeja antes disso ele não responde, e a espera não pode sumir calada. */
    @Test
    fun `message older than the restored robot does not end the wait`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); assertHouseCalled("manda talher por favor")
        now += 4 * 60 * 60_000L
        val conversa = requireNotNull(db.dao().messagingBinding(chat))
        db.dao().saveMessagingBinding(conversa.copy(automationSince = now))
        val antes = fake.sent.size
        processor().process(batch(event("viram meu recado?", time = now - 2 * 60_000L)))
        assertTrue("a casa ainda precisa ver", isWaitingForStoreNow(db, chat)); assertEquals(antes, fake.sent.size)
        assertEquals(SendResult.Sent, say("oi")); assertFalse(isWaitingForStoreNow(db, chat))
    }

    @Test
    fun `client who erases the data leaves no notice behind`() = runBlocking<Unit> {
        seedCasaDaPraca()
        assertEquals(SendResult.Sent, say("Oi")); assertEquals(SendResult.Sent, say("Ana Paula"))
        say("🎤 Mensagem de voz (0:05)", mediaKind = MediaKind.AUDIO)
        assertEquals(SendResult.Sent, say("apagar")); assertEquals(SendResult.Sent, say("1"))
        assertEquals(OwnerNotice.LeftWaiting(chat, resetThrottle = true), avisos.last())
    }

    @Test
    fun `nothing written in an old order comes back after the client erases the data`() = runBlocking<Unit> {
        seedCasaDaPraca()
        // Um pedido entregue e um aberto, os dois com recado: o aberto só perde o nome quando termina.
        for (recado in listOf("sou alérgica a camarão", "tocar no 12")) {
            // O segundo já é de cliente conhecido: menu, "Fazer pedido" e "Igual à última vez?".
            if (recado == "tocar no 12") for (resposta in listOf("oi", "1", "1", "1", "1")) assertEquals(SendResult.Sent, say(resposta)) else reachSummary()
            assertEquals(SendResult.Sent, say("1"))
            val feito = allOrders().maxBy { it.order.orderNumber }.order
            db.orders().updateOrder(requireNotNull(db.orders().order(feito.id)).copy(observacao = recado))
            if (recado == "tocar no 12") continue
            for (passo in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) assertTrue("$passo", OrderStore(db).moveStatus(feito.id, passo, now) is StatusChangeResult.Moved)
        }
        assertEquals("com os dados no lugar, o recado volta", "tocar no 12", requireNotNull(OrderStore(db).ultimoDoRestaurante("c-lucas")).observacao)
        assertEquals(SendResult.Sent, say("oi")); assertEquals(SendResult.Sent, say("2")); assertTrue(requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido.observacao, "tocar no 12" in requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido.observacao)
        assertEquals(SendResult.Sent, say("apagar")); assertEquals(SendResult.Sent, say("1"))
        val apartir = fake.sent.size
        assertEquals("o entregue já ficou sem recado", listOf(""), allOrders().filter { it.order.status == OrderStatus.DELIVERED }.map { it.order.observacao })
        assertEquals(SendResult.Sent, say("oi")); assertEquals(SendResult.Sent, say("Lucas Novo")); assertEquals(SendResult.Sent, say("o mesmo de sempre"))
        val ditas = fake.sent.drop(apartir).joinToString("\n") { it.second }
        assertFalse(ditas, "camarão" in ditas || "tocar no 12" in ditas || "Trouxe também" in ditas)
        val estado = RoomOrderSessionStore(db).load(chat)?.state?.pedido
        assertEquals("", estado?.observacao.orEmpty()); assertEquals("", estado?.observacaoTrazida.orEmpty())
        // O aberto termina: o recado dele sai junto com o nome.
        val aberto = allOrders().single { it.order.status == OrderStatus.NEW }.order.id
        for (passo in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) OrderStore(db).moveStatus(aberto, passo, now)
        assertEquals(setOf(""), allOrders().map { it.order.observacao }.toSet())
    }

    @Test
    fun `cancel right after the address is never glued to the address`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart()
        assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
        now += 3_000L
        processor().process(batch(event("Rua das Flores, 120", id = "rua", time = now - 300L), event("cancelar", id = "desiste", time = now)))
        val pedido = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido
        assertTrue("esvaziou: $pedido", pedido.montagem.carrinho.isEmpty())
        assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith("Pronto, cancelei"))
    }

    @Test
    fun `second balloon right after the greeting is answered instead of vanishing`() = runBlocking<Unit> {
        seedCasaDaPraca()
        suspend fun doisBaloes(segundo: String, id: String) {
            now += 5 * 60_000L
            processor().process(batch(event("oi", id = "$id-a", time = now - 300L), event(segundo, id = "$id-b", time = now)))
        }
        doisBaloes("vocês entregam no Centro?", "entrega")
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("Entregamos em Centro"))
        assertTrue("o menu vai junto", fake.sent.last().second.contains("*1*  🍽️ Fazer pedido"))
        doisBaloes("tudo bem?", "nada")
        assertTrue("sem assunto, só o menu", fake.sent.last().second.contains("*1*  🍽️ Fazer pedido"))
        doisBaloes("quero fazer um pedido", "pedir")
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("Feijoada completa"))
        doisBaloes("cadê meu pix de volta?", "pix")
        assertTrue("a casa precisa ser avisada", isWaitingForStoreNow(db, chat))
    }

    /** "oi" e logo "faz desconto?", antes de o menu (ou a pergunta do nome) sair: a pergunta não some. */
    @Test
    fun `asking for a discount right after the greeting is answered`() = runBlocking<Unit> {
        seedCasaDaPraca()
        now += 5 * 60_000L
        processor().process(batch(event("oi", id = "desconto-a", time = now - 300L), event("faz desconto?", id = "desconto-b", time = now)))
        assertTrue(fake.sent.last().second, "Sobre promoção e desconto" in fake.sent.last().second)
        val nova = "wa:" + "c".repeat(64); now += 60_000L
        processor().process(batch(event("oi", id = "promo-a", time = now - 300L), event("tem promoção?", id = "promo-b", time = now), conversationId = nova, label = "Contato"))
        assertTrue(fake.sent.last().second, "Sobre promoção e desconto" in fake.sent.last().second)
    }

    @Test
    fun `new client who greets and asks gets the welcome with the answer inside`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val nova = "wa:" + "c".repeat(64)
        suspend fun baloes(vararg falas: String) {
            now += 60_000L
            processor().process(batch(*falas.mapIndexed { i, f -> event(f, time = now - 300L * (falas.size - i)) }.toTypedArray(), conversationId = nova, label = "Contato"))
        }
        baloes("boa noite", "entregam no Centro?")
        val fala = fake.sent.last().second
        assertTrue(fala, fala.startsWith("👋 *Olá! Que bom ter você aqui.*\nEste é o atendimento automático")); assertTrue(fala, "Entregamos em Centro" in fala)
        assertTrue("as boas-vindas não perdem o aviso dos dados", "Para apagar, use o número 5" in fala); assertTrue(fala, fala.endsWith("*Qual é o seu nome?*"))
        assertEquals("uma mensagem só", 1, fake.sent.size)
    }

    @Test
    fun `asking for the pix back before the name question went out still reaches the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val nova = "wa:" + "c".repeat(64); now += 60_000L
        processor().process(batch(event("oi", time = now - 300L), event("cadê meu pix de volta?", time = now), conversationId = nova, label = "Contato"))
        assertTrue("a casa precisa ser avisada", isWaitingForStoreNow(db, nova))
    }

    @Test
    fun `complaint right after the greeting reaches the house even when it is closed`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        RoomCasaRepository(db).fechar(soHoje = false, agora = java.time.Instant.ofEpochMilli(now))
        now += 60_000L
        processor().process(batch(event("boa noite", time = now - 300L), event("meu pedido veio errado", time = now)))
        assertTrue("a casa precisa ser avisada", isWaitingForStoreNow(db, chat))
    }

    @Test
    fun `complaint in two balloons about a delivered order reaches the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        val id = allOrders().single().order.id
        for (passo in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) assertTrue("$passo", OrderStore(db).moveStatus(id, passo, now) is StatusChangeResult.Moved)
        now += 60_000L
        processor().process(batch(event("meu pedido", time = now - 300L), event("veio errado", time = now)))
        assertTrue("a casa precisa ser avisada", isWaitingForStoreNow(db, chat))
    }

    @Test
    fun `not wanting it anymore behind a menu with a notice still reaches the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("oi"))
        now += 60_000L
        // O "1" responde o aviso de limite com o menu; o segundo balão chega antes de ele sair.
        processor().process(batch(event("1", time = now - 300L), event("não quero mais", time = now)))
        assertTrue("a casa precisa ser avisada", isWaitingForStoreNow(db, chat))
    }

    @Test
    fun `the erased data notice is not replaced by the next balloon`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("apagar"))
        now += 60_000L
        processor().process(batch(event("1", time = now - 300L), event("cancela meu pedido também", time = now)))
        assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith("Apagamos seu nome"))
    }

    private suspend fun pedidoNoBanco(id: String, numero: Int, dono: String, conversa: String, nome: String) = db.orders().insertOrder(
        testOrderEntity(id, numero, clientId = dono, status = "ACCEPTED", createdAt = now - 60_000L + numero).copy(conversationId = conversa, customerNameSnapshot = nome, acceptedAt = now),
    )

    /** A casa ligou a conversa do João ao Lucas antes de a dele chegar, e depois a bloqueou. */
    private suspend fun joaoPassaParaOLucas() {
        val doLucas = requireNotNull(db.dao().messagingBinding(chat)); db.dao().saveMessagingBinding(doLucas.copy(blocked = true))
        assertTrue(ClientesAcoes(db).religarELimpar(otherChat, "c-lucas", now)); assertTrue(bindings.block(otherChat)); db.dao().saveMessagingBinding(doLucas)
    }

    /** O pedido do João estava com o Lucas por engano da casa: volta para o João no mesmo turno, e a resposta sai, falando só do pedido do Lucas. */
    @Test
    fun `erasing returns the order of somebody else in the same turn and the answer still goes out`() = runBlocking<Unit> {
        seedCasaDaPraca()
        seedClient(otherChat, "c-joao", "João"); pedidoNoBanco("p-lucas", 7, "c-lucas", chat, "Lucas"); pedidoNoBanco("p-joao", 8, "c-joao", otherChat, "João")
        val doJoao = db.orders().order("p-joao"); joaoPassaParaOLucas(); assertEquals("c-lucas", db.orders().order("p-joao")?.clientId)
        assertEquals(SendResult.Sent, say("apagar"))
        assertEquals(
            "*Apagar seus dados?*\n\nVamos apagar seu nome, telefone e endereço do cadastro desta conversa. Os pedidos ficam no histórico da casa sem o seu nome.\n\n*1*  Sim, apagar\n*2*  Não\n\n*0*  Menu principal",
            fake.sent.last().second,
        )
        val antes = fake.sent.size; assertEquals(SendResult.Sent, say("1")); assertEquals(antes + 1, fake.sent.size)
        assertEquals(
            "Apagamos seu nome, telefone e endereço do cadastro desta conversa. Se quiser pedir de novo, é só mandar uma mensagem por aqui.\n\n" +
                "O pedido #7 que já está em andamento segue normalmente. Seus dados saem dele quando terminar. Para falar dele, mande *falar com a casa*.",
            fake.sent.last().second,
        )
        assertEquals(doJoao, db.orders().order("p-joao")); assertNull(db.dao().client("c-joao")?.anonymizedAt); assertNotNull(db.dao().client("c-lucas")?.anonymizedAt)
        // O pedido do João não prende a conversa: a próxima mensagem começa um cadastro novo.
        assertEquals(SendResult.Sent, say("oi")); assertFalse("c-lucas" == db.dao().messagingBinding(chat)?.clientId)
    }

    /** O que uma conversa sem pedido nenhum não pode dizer: número, chave ou valor de pedido que não é dela. */
    private suspend fun naoFalaDePedidoNenhum(vararg numeros: Int) {
        for (fala in listOf("oi", "manda a chave", "quanto deu?", "qual o valor do pix?", "meu pedido", "já paguei", "sim", "34999990000")) {
            now += 60_000L; bindings.resume(chat, now - 5_000L); say(fala); val dito = fake.sent.last().second
            assertFalse("$fala: $dito", numeros.any { "#$it" in dito } || "pix@" in dito || TextosDaCasa.PIX_A_DEVOLVER in dito)
        }
    }

    /** O #1 recusado com Pix a devolver e o #50 aberto: quem apaga os dados encerra o convite, e o "sim" seguinte não chama a casa pelo #1. */
    @Test
    fun `erasing ends the invitation of the refused pix and nothing of it stays in the conversation`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); val primeiro = allOrders().single().order
        now += 60_000L; db.orders().insertOrder(requireNotNull(db.orders().newestOrderForClient("c-lucas")).copy(id = "o50", orderNumber = 50, createdAt = now, observacao = "sou alérgica a camarão"))
        assertTrue(OrderStore(db).moveStatus(primeiro.id, OrderStatus.CANCELLED, now) is StatusChangeResult.Moved)
        assertEquals(SendResult.Sent, say("meu pedido")); assertTrue(fake.sent.last().second, TextosDaCasa.PIX_A_DEVOLVER in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("apagar")); assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith("*Apagar seus dados?*"))
        assertEquals(SendResult.Sent, say("1")); val apagou = fake.sent.last().second
        assertTrue(apagou, apagou.startsWith("Apagamos seu nome")); assertFalse(apagou, "#1 " in apagou || "pix@" in apagou || TextosDaCasa.PIX_A_DEVOLVER in apagou); assertFalse(isWaitingForStoreNow(db, chat))
        now += 60_000L; avisos.clear(); assertEquals(SendResult.Sent, say("sim")); assertFalse("não há mais convite", isWaitingForStoreNow(db, chat))
        naoFalaDePedidoNenhum(1, 50)
        // Pedindo de novo, não há último pedido a repetir, nem a observação dele.
        val ate = fake.sent.size; var repetiu = false; bindings.resume(chat, now); say("0")
        repeat(11) {
            now += 60_000L; val tela = fake.sent.last().second
            say(when {
                "*Qual é o seu nome?*" in tela -> "Lucas"
                "ponto de referência?" in tela -> "Rua das Flores, 120"
                "*2*  🔁 Repetir o último" in tela && !repetiu -> { repetiu = true; "2" }
                else -> "1"
            })
        }
        assertTrue("tentou repetir", repetiu)
        val depois = fake.sent.drop(ate).map { it.second }; assertTrue("chegou ao resumo: $depois", depois.any { "📋 *Confira seu pedido*" in it })
        for (fala in depois) assertFalse(fala, "camarão" in fala || "última vez" in fala || "último pedido, " in fala)
    }

    /** Os pedidos do João, um aberto e um recusado no Pix, estavam com o Lucas por engano. Quando voltam, a conversa do Lucas não sabe mais deles. */
    @Test
    fun `orders that went back to their owner are out of the conversation that erased`() = runBlocking<Unit> {
        seedCasaDaPraca()
        seedClient(otherChat, "c-joao", "João"); pedidoNoBanco("p-joao", 8, "c-joao", otherChat, "João"); pedidoNoBanco("p-recusado", 9, "c-joao", otherChat, "João")
        assertTrue(OrderStore(db).moveStatus("p-recusado", OrderStatus.CANCELLED, now) is StatusChangeResult.Moved)
        joaoPassaParaOLucas()
        assertEquals(SendResult.Sent, say("meu pedido")); val antes = fake.sent.last().second
        assertTrue("sem isto o teste não prova nada: $antes", "#8" in antes && "O pedido #9 foi cancelado.\n${TextosDaCasa.PIX_A_DEVOLVER}" in antes)
        assertEquals(SendResult.Sent, say("manda a chave")); assertEquals("pix@bistrodapraca.exemplo", fake.sent.last().second)
        assertEquals(SendResult.Sent, say("apagar")); assertEquals(SendResult.Sent, say("1"))
        assertEquals("Apagamos seu nome, telefone e endereço do cadastro desta conversa. Se quiser pedir de novo, é só mandar uma mensagem por aqui.", fake.sent.last().second)
        val pedidos = OrderStore(db)
        assertEquals(emptyList<Int>(), pedidos.openOrdersForClient("c-lucas").map { it.orderNumber }); assertNull(pedidos.lastCancelledPixOrder("c-lucas", 0L)); assertNull(pedidos.lastCancelledOrder("c-lucas", 0L))
        assertEquals(listOf(8), pedidos.openOrdersForClient("c-joao").map { it.orderNumber }); assertEquals(9, pedidos.lastCancelledPixOrder("c-joao", 0L)?.orderNumber)
        naoFalaDePedidoNenhum(8, 9)
    }

    @Test
    fun `erasing does not speak of an open order that belongs to somebody else`() = runBlocking<Unit> {
        seedCasaDaPraca()
        seedClient(otherChat, "c-joao", "João"); pedidoNoBanco("p-joao", 8, "c-joao", otherChat, "João")
        joaoPassaParaOLucas()
        assertEquals(SendResult.Sent, say("apagar")); assertEquals(SendResult.Sent, say("1"))
        assertEquals("Apagamos seu nome, telefone e endereço do cadastro desta conversa. Se quiser pedir de novo, é só mandar uma mensagem por aqui.", fake.sent.last().second)
    }

    @Test
    fun `erasing the data survives any command sent in the same burst`() = runBlocking<Unit> {
        seedCasaDaPraca()
        assertEquals(SendResult.Sent, say("Oi")); assertEquals(SendResult.Sent, say("apagar"))
        now += 60_000L
        val lote = batch(event("1", id = "sim", time = now - 300L), event("falar com a casa", id = "depois", time = now))
        processor().process(lote)
        assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith("Apagamos seu nome"))
        assertFalse("ninguém fica esperando a casa por um cadastro apagado", isWaitingForStoreNow(db, chat))
        val saiu = fake.sent.size; now += 3_000L
        processor().process(lote); assertEquals("a mesma rajada não volta", saiu, fake.sent.size)
    }

    @Test
    fun `adding something right after the greeting reaches the house when it is open`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        now += 60_000L
        processor().process(batch(event("boa noite", time = now - 300L), event("esqueci uma coca", time = now)))
        assertTrue("a casa precisa ser avisada", isWaitingForStoreNow(db, chat))
        assertEquals("sem segundo pedido", 1, allOrders().size)
    }

    @Test
    fun `note sent right after the greeting reaches the house even when it is closed`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        RoomCasaRepository(db).fechar(soHoje = false, agora = java.time.Instant.ofEpochMilli(now))
        now += 60_000L
        processor().process(batch(event("boa noite", time = now - 300L), event("pode deixar na portaria", time = now)))
        assertTrue("a casa precisa ser avisada", isWaitingForStoreNow(db, chat))
    }

    @Test
    fun `closed house tells the order goes on and the next balloon still reaches the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        RoomCasaRepository(db).fechar(soHoje = false, agora = java.time.Instant.ofEpochMilli(now))
        assertEquals(SendResult.Sent, say("falta muito?"))
        assertTrue(fake.sent.last().second, fake.sent.last().second.endsWith("Seu pedido continua valendo. Só não estamos recebendo pedido novo agora."))
        now += 60_000L
        processor().process(batch(event("cadê meu pedido?", time = now - 300L), event("pode deixar na portaria", time = now)))
        assertTrue("a casa precisa ser avisada", isWaitingForStoreNow(db, chat))
    }

    @Test
    fun `still waiting after the promised time reaches the house, even with the conversation started over`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        assertNull("no prazo é cortesia", say("estou aguardando"))
        assertFalse(isWaitingForStoreNow(db, chat))
        now = requireNotNull(allOrders().single().order.previsaoAte) + 60_000L
        assertHouseCalled("estou aguardando")
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("Passou da hora prevista."))
        assertEquals(SendResult.Sent, say("0"))
        now += 121 * 60_000L // a sessão vence, e a conversa volta ao começo
        assertHouseCalled("faz duas horas que pedi e nada")
    }

    @Test
    fun `asking for the pix back right after the address is never glued to the address`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart()
        assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
        now += 3_000L
        processor().process(batch(event("Rua das Flores, 120", time = now - 300L), event("cadê meu pix de volta?", time = now)))
        assertTrue("a casa precisa ser avisada", isWaitingForStoreNow(db, chat))
        assertEquals("Rua das Flores, 120", requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido.endereco)
    }

    /** Com a conferência do endereço ainda na fila, "quero cancelar" não pode virar o complemento da rua. */
    @Test
    fun `cancel in other words right after the address is never glued to the address`() = runBlocking<Unit> {
        seedCasaDaPraca()
        for (fala in listOf("quero cancelar", "pode cancelar por favor", "cancela meu pedido")) {
            reachCart(); say("1"); say("1")
            now += 3_000L
            processor().process(batch(event("Rua das Flores, 120"), event(fala)))
            assertTrue("$fala: ${fake.sent.last().second}", fake.sent.last().second.startsWith("Pronto, cancelei: nada foi enviado para a casa."))
            assertTrue(fala, pedido().montagem.carrinho.isEmpty())
        }
    }

    /** O mesmo com o pedido que já está na casa: ela é chamada, e a rua fica como ele escreveu. */
    @Test
    fun `cancelling the previous order right after the address calls the house and keeps the cart`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); say("1"); val naCasa = requireNotNull(db.orders().newestOrderForClient("c-lucas")); val numero = naCasa.orderNumber
        // Quem já recebeu um pedido pode montar outro com este em andamento.
        db.orders().insertOrder(naCasa.copy(id = "o-entregue", orderNumber = numero + 1, status = "DELIVERED", createdAt = now - 5 * 86_400_000L))
        for ((volta, fala) in listOf("cancela o pedido $numero", "cancela o anterior", "quero cancelar o que eu fiz").withIndex()) {
            now += 120_000L; if (volta > 0) for (passo in listOf("0", "1", "cancelar")) say(passo)
            // Ele já tem um endereço guardado: volta do resumo para escrever outro.
            reachCart(); repeat(8) { when (pedido().parte) { Parte.ENDERECO -> Unit; Parte.RESUMO -> say("4"); Parte.CONFERE_ENDERECO -> say("2"); else -> say("1") } }
            assertEquals(Parte.ENDERECO, pedido().parte)
            now += 3_000L
            processor().process(batch(event("Rua das Palmeiras, 45"), event(fala)))
            val resposta = fake.sent.last().second; assertTrue(resposta, resposta.startsWith("Avisei a casa que você quer cancelar o pedido #$numero."))
            assertTrue(resposta, "O pedido que você estava montando está guardado e ainda não foi enviado." in resposta)
            assertTrue(fala, isWaitingForStoreNow(db, chat))
            assertEquals(fala, "Rua das Palmeiras, 45", pedido().endereco); assertTrue(fala, pedido().montagem.carrinho.isNotEmpty())
        }
    }

    /** "Já paguei" logo depois da rua ou da observação fala do Pix do pedido que já está na casa. */
    @Test
    fun `saying the other order was paid is never glued to the address or the note and warns the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); say("1"); val naCasa = requireNotNull(db.orders().newestOrderForClient("c-lucas")); val numero = naCasa.orderNumber
        db.orders().insertOrder(naCasa.copy(id = "o-entregue", orderNumber = numero + 1, status = "DELIVERED", createdAt = now - 5 * 86_400_000L))
        now += 120_000L
        reachCart(); repeat(8) { when (pedido().parte) { Parte.ENDERECO -> Unit; Parte.RESUMO -> say("4"); Parte.CONFERE_ENDERECO -> say("2"); else -> say("1") } }
        assertEquals(Parte.ENDERECO, pedido().parte); avisos.clear()
        fun motivos() = avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().map { it.motivo }
        baloes("Rua das Palmeiras, 45", "já paguei")
        assertEquals("Rua das Palmeiras, 45", pedido().endereco); assertEquals(Parte.CONFERE_ENDERECO, pedido().parte); assertEquals(listOf(AttentionReason.PIX_RECEIPT), motivos())
        var resposta = fake.sent.last().second; assertTrue(resposta, "Avisei a casa para conferir o Pix do pedido #$numero." in resposta && "Confira o endereço" in resposta)
        repeat(4) { if (pedido().parte != Parte.RESUMO) say("1") }; assertEquals(Parte.RESUMO, pedido().parte); say("2"); assertEquals(Parte.OBSERVACAO, pedido().parte); avisos.clear()
        baloes("sem cebola", "pix feito")
        assertEquals("sem cebola", pedido().observacao); assertEquals(listOf(AttentionReason.PIX_RECEIPT), motivos())
        resposta = fake.sent.last().second; assertTrue(resposta, "Avisei a casa para conferir o Pix do pedido #$numero." in resposta && "Observação: sem cebola" in resposta)
        assertFalse(isWaitingForStoreNow(db, chat))
    }

    @Test
    fun `second goodbye does not replace the cancel confirmation`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); now += 60_000L
        processor().process(batch(event("cancela", time = now - 300L), event("não quero mais", time = now)))
        assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith("Pronto, cancelei"))
    }

    // ---- Caça de 23/12: cliente apressado, que manda em pedaços e escreve o número do jeito dele

    private suspend fun baloes(vararg falas: String) {
        now += 60_000L
        processor().process(batch(*falas.mapIndexed { i, fala -> event(fala, time = now - (falas.size - i) * 300L) }.toTypedArray()))
    }
    private suspend fun pedido() = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido

    @Test
    fun `o pedido escrito numa frase volta no resumo, entra na conta e nao chega a casa`() = runBlocking<Unit> {
        seedCasaDaPraca()
        fun somas() = avisos.filterIsInstance<OwnerNotice.Contagem>().map { it.soma }
        val frase = "quero feijoada completa sem cebola"
        for (step in listOf(frase, "1", "1", "1", "Rua das Flores, 120, portão azul", "1", "1")) assertEquals("passo '$step'", SendResult.Sent, say(step))
        val resumo = fake.sent.last().second
        assertTrue(resumo, "Você escreveu no começo: \"$frase\". Se faltou algum recado, como *sem cebola*, mande *2* e escreva só o recado." in resumo)
        assertEquals(SendResult.Sent, say("1"))
        assertEquals("", allOrders().single().order.observacao)
        assertEquals(
            listOf(ContagemDeConversas(conversa = true, comFrase = true), ContagemDeConversas(virouPedido = true, pedidoDeFrase = true)),
            somas(),
        )
        // O diário recebe pelo mesmo caminho dos avisos, depois de gravado.
        context.getSharedPreferences("robot_diary", Context.MODE_PRIVATE).edit().clear().commit()
        avisos.filterIsInstance<OwnerNotice.Contagem>().forEach { OwnerNoticeDelivery.deliver(context, db, it) }
        val linhas = RobotDiary(context).report(null)
        assertTrue("$linhas", "Conversas em que dava para pedir: 1; viraram pedido 1. Com o pedido escrito numa frase: 1; viraram pedido 1" in linhas)
    }

    @Test
    fun `voltar do atendimento sem carrinho nao conta a mesma conversa de novo`() = runBlocking<Unit> {
        seedCasaDaPraca()
        fun conversas() = avisos.filterIsInstance<OwnerNotice.Contagem>().count { it.soma.conversa }
        for (fala in listOf("Oi", "atendente")) assertEquals(SendResult.Sent, say(fala))
        val antes = requireNotNull(RoomOrderSessionStore(db).load(chat))
        assertEquals(OrderStep.HANDOFF, antes.state.step)
        assertTrue(bindings.resume(chat, now + 1_000L))
        val volta = requireNotNull(RoomOrderSessionStore(db).load(chat))
        assertEquals("o prazo de 2 horas não estica", antes.updatedAt, volta.updatedAt)
        assertEquals(OrderStep.START to Pedido(), volta.state.step to volta.state.pedido)
        now += 2_000L
        assertEquals(SendResult.Sent, say("Oi"))
        assertEquals(1, conversas())
    }

    @Test
    fun `alergia sem item no carrinho sobrevive a volta da casa e a conversa nao conta de novo`() = runBlocking<Unit> {
        seedCasaDaPraca()
        fun conversas() = avisos.filterIsInstance<OwnerNotice.Contagem>().count { it.soma.conversa }
        for (fala in listOf("Oi", "1", "sou alérgica a camarão")) assertEquals(SendResult.Sent, say(fala))
        assertEquals("sou alérgica a camarão", pedido().observacao)
        assertTrue(bindings.resume(chat, now + 1_000L))
        val volta = requireNotNull(RoomOrderSessionStore(db).load(chat)).state
        assertEquals(listOf(OrderStep.START, "sou alérgica a camarão", true), listOf(volta.step, volta.pedido.observacao, volta.naConta))
        now += 2_000L
        assertEquals(SendResult.Sent, say("Oi"))
        assertEquals(1, conversas())
        // Do menu ao fim, a casa lê a alergia no pedido.
        for (passo in listOf("1", "1", "1", "1", "Rua das Flores, 120", "1", "1", "1")) assertEquals("passo '$passo'", SendResult.Sent, say(passo))
        assertEquals("sou alérgica a camarão", allOrders().single().order.observacao)
    }

    @Test
    fun `cart survives when the house answers by hand in the middle of the order`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); now += 60_000L
        processor().process(batch(event("oi, aqui é da casa", time = now, own = true)))
        assertTrue("a casa assumiu", requireNotNull(bindings.get(chat)).paused)
        assertTrue(bindings.resume(chat, now + 1_000L))
        assertEquals(SendResult.Sent, say("Oi")); assertEquals(SendResult.Sent, say("1"))
        assertTrue(fake.sent.last().second, "Subtotal: R$ 35,00" in fake.sent.last().second)
    }

    @Test
    fun `numbers written with dot, parenthesis or emoji work in the menu and to come back from the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        for (zero in listOf("0", "0.", "0)", "0\uFE0F\u20E3")) {
            assertEquals(SendResult.Sent, say("Falar com a casa")); assertTrue(isWaitingForStoreNow(db, chat))
            assertEquals(zero, SendResult.Sent, say(zero)); assertFalse("$zero volta ao robô", isWaitingForStoreNow(db, chat))
        }
        for (um in listOf("1.", "1)", "1\uFE0F\u20E3")) {
            assertEquals(SendResult.Sent, say("menu")); assertEquals(SendResult.Sent, say(um))
            assertTrue("$um: ${fake.sent.last().second}", "Feijoada completa" in fake.sent.last().second)
        }
    }

    @Test
    fun `confirming twice in words neither calls the house nor makes two orders`() = runBlocking<Unit> {
        seedCasaDaPraca()
        for ((i, dito) in listOf("sim", "confirmar", "1.").withIndex()) {
            val conversa = "wa:" + "cde"[i].toString().repeat(64)
            seedClient(conversa, "c-$i", "Cliente $i"); reachSummary(conversa, "Cliente $i")
            now += 60_000L
            processor().process(batch(event(dito, time = now - 300L), event(dito, time = now), conversationId = conversa, label = "Cliente $i"))
            assertEquals(dito, i + 1, allOrders().size); assertFalse("$dito chamou a casa", isWaitingForStoreNow(db, conversa))
            assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith("✅ *Recebemos seu pedido"))
            // Depois de a confirmação sair, o "sim" que sobrou também não vira recado.
            say("sim", conversationId = conversa, label = "Cliente $i"); assertFalse("$dito e sim", isWaitingForStoreNow(db, conversa))
        }
        assertTrue(avisos.none { it is OwnerNotice.StoreRequested })
    }

    /** Até a tela da observação de um pedido em dinheiro, que é onde o troco se escreve. */
    private suspend fun naObservacaoEmDinheiro() {
        seedCasaDaPraca()
        reachCart()
        for (input in listOf("1", "1", "Rua das Flores, 120, portão azul", "1", "3", "2")) assertEquals("passo '$input'", SendResult.Sent, say(input))
        assertEquals(Parte.OBSERVACAO to Pagamento.DINHEIRO, pedido().let { it.parte to it.pagamento })
    }

    /** Uma mensagem absurda não para o robô: ele responde a ela, e a conversa seguinte não espera. */
    @Test
    fun `a message full of blank lines is answered at once and the next client is served`() = runBlocking<Unit> {
        naObservacaoEmDinheiro()
        seedClient(otherChat, "c-maria", "Maria")
        val inicio = System.nanoTime()
        assertEquals(SendResult.Sent, say("sem cebola, troco" + "\n".repeat(1_500) + "x"))
        assertEquals(chat, fake.sent.last().first)
        assertEquals(SendResult.Sent, say("Oi", conversationId = otherChat, label = "Maria"))
        val ms = (System.nanoTime() - inicio) / 1_000_000
        assertTrue("levou $ms ms", ms < 2_000)
        assertEquals(otherChat, fake.sent.last().first)
        assertTrue(fake.sent.last().second, "👋 Olá, *Maria*!" in fake.sent.last().second)
    }

    @Test
    fun `the robot reads repeated blank lines as one, and the note keeps every line that says something`() = runBlocking<Unit> {
        naObservacaoEmDinheiro()
        assertEquals(SendResult.Sent, say("sem cebola\n\n \n\n\nbem passada\nsem sal"))
        assertEquals("sem cebola; bem passada; sem sal", pedido().observacao)
        assertEquals(listOf("sem cebola\n\nbem passada\nsem sal"), requireNotNull(RoomOrderSessionStore(db).load(chat)).state.balao?.textos)
    }

    @Test
    fun `question right after the address or the note is answered and not glued to it`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
        baloes("Rua das Flores, 120", "aceita cartão?")
        val pedido = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido
        assertEquals("Rua das Flores, 120", pedido.endereco); assertEquals(Parte.CONFERE_ENDERECO, pedido.parte)
        assertTrue(fake.sent.last().second, "Aceitamos " in fake.sent.last().second)
        assertTrue(fake.sent.last().second, "Confira o endereço" in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1")); assertEquals(Parte.RESUMO, pedido().parte); assertEquals(SendResult.Sent, say("2"))
        assertEquals(Parte.OBSERVACAO, requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido.parte)
        baloes("sem cebola", "aceita pix?")
        val noResumo = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido
        assertEquals("sem cebola", noResumo.observacao); assertEquals(Parte.RESUMO, noResumo.parte)
        assertTrue(fake.sent.last().second, "Aceitamos " in fake.sent.last().second)
    }

    @Test
    fun `piece of the address sent after a question still reaches the courier`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
        baloes("Rua das Flores, 120", "aceita cartão?", "ap 302")
        val pedido = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido
        assertEquals("Rua das Flores, 120, ap 302", pedido.endereco); assertEquals(Parte.CONFERE_ENDERECO, pedido.parte)
        assertTrue(fake.sent.last().second, "ap 302" in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("1")); assertEquals("depois de lida, a próxima resposta é da tela", Parte.PAGAMENTO, pedido().parte)
    }

    @Test
    fun `confirming the address right after a question is never glued to it`() = runBlocking<Unit> {
        seedCasaDaPraca()
        for (resposta in listOf("1", "sim")) {
            reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
            assertEquals(SendResult.Sent, say("Rua das Flores, 120")); assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
            baloes("aceita cartão?", resposta)
            assertEquals("Rua das Flores, 120", pedido().endereco)
            assertTrue(fake.sent.last().second, "Aceitamos " in fake.sent.last().second)
            now += 60_000L; processor().process(batch(event("cancelar", time = now)))
        }
    }

    @Test
    fun `delivery instruction written as a question reaches the courier`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
        baloes("Rua das Flores, 120", "pode deixar na portaria?")
        val pedido = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.pedido
        assertEquals("Rua das Flores, 120, pode deixar na portaria?", pedido.endereco); assertEquals(Parte.CONFERE_ENDERECO, pedido.parte)
    }

    @Test
    fun `address in short pieces is put back together`() = runBlocking<Unit> {
        seedCasaDaPraca()
        for (pedacos in listOf(listOf("Av 7", "120", "portão azul"), listOf("Qd 4", "Lt 8", "Cs 2"))) {
            reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
            baloes(*pedacos.toTypedArray())
            assertEquals(pedacos.joinToString(", "), pedido().endereco); assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
            assertFalse(isWaitingForStoreNow(db, chat))
            assertEquals(SendResult.Sent, say("cancelar"))
        }
    }

    @Test
    fun `numbers alone never mute the robot at the address and a greeting is not part of it`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
        val antes = fake.sent.size
        baloes("38400", "120", "55")
        assertFalse(requireNotNull(bindings.get(chat)).paused); assertEquals(antes + 1, fake.sent.size); assertEquals(Parte.ENDERECO, pedido().parte)
        baloes("oi", "Rua das Flores, 120")
        assertEquals("Rua das Flores, 120", pedido().endereco)
    }

    @Test
    fun `complaint about yesterday is never glued to the address`() = runBlocking<Unit> {
        seedCasaDaPraca()
        for (rua in listOf("Av 7", "Rua das Flores, 120")) {
            reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
            baloes(rua, "meu pedido de ontem veio errado")
            assertTrue("$rua: a casa precisa ser avisada", isWaitingForStoreNow(db, chat))
            assertFalse("${pedido().endereco}", "ontem" in pedido().endereco.orEmpty())
            // De volta ao robô o carrinho ainda está lá; esvazia para a próxima volta.
            assertEquals(SendResult.Sent, say("0")); assertEquals(SendResult.Sent, say("1")); assertEquals(1, pedido().montagem.carrinho.size)
            assertEquals(SendResult.Sent, say("cancelar"))
        }
    }

    @Test
    fun `allergy told by its effect right after the address calls the house and never becomes part of it`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
        baloes("Rua das Flores, 120", "se tiver amendoim ele morre, sério")
        assertTrue(isWaitingForStoreNow(db, chat)); assertEquals("Rua das Flores, 120", pedido().endereco)
        assertEquals("se tiver amendoim ele morre, sério", pedido().observacao)
    }

    @Test
    fun `asking for a person right after the address calls the house and never becomes part of it`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
        baloes("Rua das Flores, 120", "quero falar com um atendente")
        assertTrue(isWaitingForStoreNow(db, chat)); assertEquals("Rua das Flores, 120", pedido().endereco)
    }

    @Test
    fun `several items in separate balloons are one answer`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val nomes = listOf("Carne", "Queijo", "Frango")
        val cardapio = CardapioDaCasa(
            cardapios = listOf(Cardapio(id = "almoco", nome = "Almoço", tipo = TipoCardapio.PRINCIPAL)),
            categorias = listOf(Categoria(id = "esf", cardapioId = "almoco", nome = "Esfirras", variosDeUmaVez = true)),
            itens = nomes.mapIndexed { i, nome -> Item(id = "e$i", categoriaId = "esf", nome = nome, precoCents = 500, ordem = i) },
        )
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, turnos -> cardapio to turnos })
        suspend fun abre() { assertEquals(SendResult.Sent, say("Oi")); assertEquals(SendResult.Sent, say("1")); if (pedido().montagem.tela != com.barberflow.app.cardapio.Tela.VARIOS) assertEquals(SendResult.Sent, say("1")) }
        abre(); baloes("1", "3")
        assertEquals(listOf("e0", "e2"), pedido().montagem.escolhidos)
        baloes("2", "4")
        assertEquals(listOf("e0" to 2, "e2" to 4), pedido().montagem.carrinho.map { it.itemId to it.quantidade })
        // Três quantidades em três balões, com um erro antes: completar a resposta não é errar, e o robô não pode se calar.
        assertEquals(SendResult.Sent, say("cancelar")); abre(); baloes("1 2 3"); assertEquals(SendResult.Sent, say("abacaxi")); baloes("2", "1", "3")
        assertFalse("o robô se calou", requireNotNull(bindings.get(chat)).paused)
        assertEquals(listOf(2, 1, 3), pedido().montagem.carrinho.map { it.quantidade })
        // Depois de respondida inteira, o balão seguinte não desmancha nada.
        assertEquals(SendResult.Sent, say("cancelar")); abre(); baloes("2", "9")
        assertEquals("fora da lista não apaga o que valeu", listOf("e1"), pedido().montagem.escolhidos)
    }

    @Test
    fun `asking for another day in the note is answered instead of accepted in silence`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("2")); assertEquals(Parte.OBSERVACAO, pedido().parte)
        assertEquals(SendResult.Sent, say("entregar amanhã às 19h"))
        assertTrue(fake.sent.last().second, TextosDaCasa.OUTRA_HORA in fake.sent.last().second); assertEquals("", pedido().observacao)
        assertEquals(SendResult.Sent, say("mandar talher")); assertEquals(Parte.RESUMO to "mandar talher", pedido().let { it.parte to it.observacao })
        // A hora no balão seguinte: entra no recado, com o aviso de que ninguém marcou. Outro dia não entra, e o que havia fica.
        assertEquals(SendResult.Sent, say("2")); assertEquals(SendResult.Sent, say("1")); assertEquals("", pedido().observacao); assertEquals(SendResult.Sent, say("2")); baloes("mandar talher", "entregar às 19h")
        assertTrue(fake.sent.last().second, TextosDaCasa.ANOTEI_SEM_HORA in fake.sent.last().second); assertEquals(Parte.RESUMO to "mandar talher, entregar às 19h", pedido().let { it.parte to it.observacao })
        assertEquals(SendResult.Sent, say("entregar na sexta")); assertTrue(fake.sent.last().second, TextosDaCasa.OUTRA_HORA in fake.sent.last().second); assertEquals("mandar talher, entregar às 19h", pedido().observacao)
    }

    @Test
    fun `note sent in two balloons keeps both and the summary still needs an answer`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("2")); baloes("sem cebola", "e manda talher", "1")
        assertEquals(Parte.RESUMO to "sem cebola, e manda talher", pedido().let { it.parte to it.observacao })
        assertTrue("o 1 antes de ler o resumo não confirma", allOrders().isEmpty()); assertFalse(isWaitingForStoreNow(db, chat))
        assertEquals(SendResult.Sent, say("2")); baloes("sem alface", "e entrega mais tarde")
        // O segundo recado soma ao primeiro.
        assertEquals("a hora entra, com o aviso, e não derruba o que ele já disse", "sem cebola, e manda talher; sem alface, e entrega mais tarde", pedido().observacao)
        assertEquals(SendResult.Sent, say("1")); assertEquals(1, allOrders().size)
    }

    /** Saúde: o que o cliente explica com o robô calado, esperando a casa, tem de chegar ao pedido que ele confirma sozinho. */
    @Test
    fun `allergy said while waiting for the house reaches the confirmed order`() = runBlocking<Unit> {
        seedCasaDaPraca()
        say("Oi"); say("1"); say("tem glúten?")
        assertTrue(isWaitingForStoreNow(db, chat)); val respostas = fake.sent.size
        say("é que sou celíaca")
        assertEquals("o robô continua calado", respostas, fake.sent.size); assertTrue(isWaitingForStoreNow(db, chat))
        assertEquals("é que sou celíaca", pedido().observacao)
        // 0 -> menu; 1 -> cardápio; 1 -> feijoada; 1 -> fecha; 1 Centro; rua; 1 está certo; 1 Pix; 1 confirma.
        for (passo in listOf("0", "1", "1", "1", "1", "Rua das Flores, 120", "1", "1", "1")) assertEquals("passo '$passo'", SendResult.Sent, say(passo))
        assertEquals("é que sou celíaca", allOrders().single().order.observacao)
    }

    @Test
    fun `allergy said after the owner took over stays in the cart and a confirmed order does not change`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); now += 3_000L
        processor().process(batch(event("oi, aqui é da casa", time = now, own = true)))
        assertTrue(requireNotNull(bindings.get(chat)).paused)
        say("sou alérgica a camarão")
        assertEquals("sou alérgica a camarão", pedido().observacao)

        seedClient(otherChat, "c-bia", "Bia")
        reachSummary(otherChat, "Bia"); say("1", otherChat, "Bia"); say("falar com a casa", otherChat, "Bia")
        say("sou celíaca", otherChat, "Bia")
        assertEquals("", allOrders().single().order.observacao)
        assertEquals("é sobre o pedido que já está na casa", "", requireNotNull(RoomOrderSessionStore(db).load(otherChat)).state.pedido.observacao)
    }

    /** A pergunta chama a casa; o "sou celíaca" chega com o robô calado, antes de haver pedido, e vai no que ele montar. */
    @Test
    fun `allergy said in the menu while waiting for the house reaches the kitchen`() = runBlocking<Unit> {
        seedCasaDaPraca()
        say("Oi"); say("tem glúten?"); assertTrue(isWaitingForStoreNow(db, chat)); assertEquals("", pedido().observacao)
        say("sou celíaca"); assertEquals("sou celíaca", pedido().observacao); assertTrue(pedido().montagem.carrinho.isEmpty())
        assertFalse("só a alergia não é pedido em montagem", RoomOrderSessionStore.temCarrinhoAberto(db, chat, "c-lucas", now))
        now += 2_000L; say("0")
        for (passo in listOf("1", "1", "1", "1", "Rua das Flores, 120", "1", "1", "1")) assertEquals("passo '$passo'", SendResult.Sent, say(passo))
        assertEquals("sou celíaca", allOrders().single().order.observacao)
    }

    @Test
    fun `allergy completed in the next message while waiting reaches the order note`() = runBlocking<Unit> {
        seedCasaDaPraca()
        say("Oi"); say("1"); say("tenho alergia"); say("a camarão"); say("obrigada")
        assertEquals("tenho alergia a camarão", pedido().observacao)
    }

    @Test
    fun `pick up in a second balloon keeps the first note`() = runBlocking<Unit> {
        seedCasaDaPraca(retiradaAtiva = true)
        reachCart()
        for (passo in listOf("1", "1", "1", "Rua das Flores, 120", "1", "1", "2")) assertEquals("passo '$passo'", SendResult.Sent, say(passo))
        baloes("sem cebola", "vou buscar")
        assertEquals(Recebimento.RETIRADA to "sem cebola", pedido().let { it.recebimento to it.observacao })
    }

    /** O robô diz "avisei a casa" e, na mesma mensagem, sugere o 0. O 0 não pode apagar o que a casa ainda não leu. */
    @Test
    fun `zero after a note keeps the house warned about it`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        fun porLer() = avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().filter { it.motivo == AttentionReason.HUMAN }
        assertHouseCalled("esqueci de falar, é sem cebola"); assertEquals(SendResult.Sent, say("0"))
        assertEquals(1, porLer().single().pedido); assertTrue("vem depois de tirar o aviso de espera", avisos.indexOfLast { it is OwnerNotice.LeftWaiting } < avisos.indexOf(porLer().single()))
        // Os dois balões no mesmo lote: antes, o aviso nem nascia.
        avisos.clear(); baloes("tira o arroz também", "0"); assertEquals(1, porLer().single().pedido); assertTrue(avisos.none { it is OwnerNotice.StoreRequested })
        // O robô não entendeu, o cliente explicou com ele já calado e mandou o 0: também ficou por ler.
        avisos.clear(); assertEquals("o cliente nunca fica sem resposta", SendResult.Sent, say("qwe"))
        assertEquals(TextosDaCasa.recado(1), fake.sent.last().second); assertTrue("e o celular da casa toca", avisos.any { it is OwnerNotice.StoreRequested })
        assertTrue(isWaitingForStoreNow(db, chat)); say("o meu veio sem o refrigerante"); avisos.clear(); say("0"); assertEquals(1, porLer().single().pedido)
        // Alergia avisa mesmo sem pedido; "atendente" sem pedido nenhum é desistência.
        seedClient(otherChat, "c-bia", "Bia"); avisos.clear()
        say("tenho alergia a camarão", otherChat, "Bia"); say("0", otherChat, "Bia"); assertEquals(1, porLer().size)
        avisos.clear(); say("falar com a casa", otherChat, "Bia"); say("0", otherChat, "Bia"); assertTrue(porLer().isEmpty())
    }

    @Test
    fun `allergy warning with another sentence in front is still owed to the house after zero`() = runBlocking<Unit> {
        seedCasaDaPraca()
        seedClient(otherChat, "c-bia", "Bia")
        say("Oi", otherChat, "Bia"); say("1", otherChat, "Bia"); say("tenho alergia a leite, troco pra 100", otherChat, "Bia")
        assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith("O troco não ficou anotado"))
        avisos.clear(); say("0", otherChat, "Bia")
        assertEquals(1, avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().count { it.motivo == AttentionReason.HUMAN })
    }

    /** A dica de como escrever a restrição vem depois do 192: quem passou mal e manda "0" sem pedido nenhum continua devido à casa. */
    @Test
    fun `sickness warning with the writing tip after it is still owed to the house after zero`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val casos = listOf("passei mal com a de ontem, quero meu dinheiro de volta" to true, "quero mais uma marmita, a de ontem me fez mal" to true, "atendente" to false)
        for ((i, caso) in casos.withIndex()) {
            val conversa = "wa:" + "$i".padStart(64, 'c'); seedClient(conversa, "c-$i", "Bia"); val (fala, avisa) = caso
            reachSummary(conversa, "Bia"); if (avisa) say("2", conversa, "Bia"); say(fala, conversa, "Bia")
            val lido = fake.sent.last().second; assertEquals(lido, avisa, lido.startsWith("Não anotei esse recado. ${TextosDaCasa.PASSOU_MAL}")); assertTrue("sem pedido nenhum", allOrders().isEmpty())
            avisos.clear(); say("0", conversa, "Bia")
            // Sem pedido e sem saúde, quem mandou "atendente" e depois "0" desistiu de falar.
            assertEquals(fala, if (avisa) 1 else 0, avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().count { it.motivo == AttentionReason.HUMAN })
        }
    }

    @Test
    fun `location right after the pix receipt photo marks the order for the courier`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); avisos.clear(); now += 60_000L
        assertFalse(allOrders().single().order.hasLocationPin)
        processor().process(batch(event("📷 Foto", time = now - 300L, mediaKind = MediaKind.IMAGE), event("📍 Localização", time = now, mediaKind = MediaKind.LOCATION)))
        assertTrue(allOrders().single().order.hasLocationPin)
        assertTrue("o comprovante continua avisado", avisos.any { it is OwnerNotice.PrecisaOlhar && it.motivo == AttentionReason.PIX_RECEIPT })
    }

    /** O áudio que vinha logo atrás da foto sumia: nem resposta, nem aviso, nem recado aceso no pedido. */
    @Test
    fun `audio right behind the pix receipt photo reaches the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); avisos.clear(); now += 60_000L; val antes = fake.sent.size
        processor().process(batch(event("📷 Foto", time = now - 300L, mediaKind = MediaKind.IMAGE), event("🎤 Mensagem de voz (0:05)", time = now, mediaKind = MediaKind.AUDIO)))
        assertEquals("o cliente lê só a resposta da foto", listOf("Recebi sua imagem e avisei a casa. Quem confere o Pix do pedido #1 é ela."), fake.sent.drop(antes).map { it.second })
        assertEquals(listOf(AttentionReason.PIX_RECEIPT, AttentionReason.MEDIA), avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().map { it.motivo })
        val acesos = pedidosComRecadoSemResposta(allOrders().map { it.order }, db.dao().messagingBindings().first(), db.dao().openOrderHandoffs().first())
        assertEquals("o pedido mostra que falta ouvir", 1, acesos.size)
    }

    /** "Pix" e logo "manda a chave", ou o recado e logo a chave: a tela ainda não saiu, e a chave não entra no papel da cozinha. */
    @Test
    fun `asking for the key in a hurry is answered and never becomes a kitchen note`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); for (input in listOf("1", "1", "Rua das Flores, 120, portão azul", "1")) assertEquals(SendResult.Sent, say(input))
        assertEquals(Parte.PAGAMENTO, pedido().parte)
        baloes("1", "manda a chave")
        assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith("A chave Pix vai na próxima mensagem, assim que você confirmar. Para confirmar, mande 1.\n")); assertEquals(Parte.RESUMO, pedido().parte)
        assertEquals(SendResult.Sent, say("2")); baloes("sem cebola", "manda a chave")
        assertEquals("sem cebola", pedido().observacao); assertTrue(fake.sent.last().second, "Para confirmar, mande 1." in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("1")); assertEquals("sem cebola", allOrders().single().order.observacao)
    }

    @Test
    fun `with a pix order open the key goes alone and the conversation stays where it was`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        assertTrue(fake.sent.last().second, "\npix@bistrodapraca.exemplo\n\nPara copiar só a chave, mande *chave*.\n" in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("chave")); assertEquals("pix@bistrodapraca.exemplo", fake.sent.last().second)
        // O WhatsApp devolve a mensagem do próprio robô: a chave sozinha não pode parecer a casa falando.
        now += 1_000L; processor().process(batch(event("pix@bistrodapraca.exemplo", time = now, own = true)))
        assertFalse("o eco não pausa o robô", requireNotNull(db.dao().messagingBinding(chat)).paused)
        // Quem já recebeu um pedido antes pode ter dois abertos.
        db.orders().insertOrder(com.barberflow.app.testOrderEntity("antigo", 90, clientId = allOrders().single().order.clientId, status = "DELIVERED", createdAt = now - 30L * 86_400_000L).copy(paymentMethod = "CASH"))
        // Pedindo outro, com a chave atrás da escolha: a lista que não saiu volta antes de qualquer número valer.
        assertEquals(SendResult.Sent, say("0")); val antes = fake.sent.size; baloes("1", "manda a chave pix")
        assertEquals(listOf("pix@bistrodapraca.exemplo"), fake.sent.drop(antes).map { it.second })
        assertEquals(SendResult.Sent, say("1")); assertTrue(fake.sent.last().second, "Feijoada completa" in fake.sent.last().second); assertTrue("nada foi escolhido na lista que ele não viu", pedido().montagem.carrinho.isEmpty())
        // A rua do segundo pedido não engole a chave. Ele ainda não escolheu como paga este: a chave só pode ser a do primeiro.
        for (input in listOf("1", "1", "3", "voltar", "2")) say(input)
        assertEquals(fake.sent.last().second, Parte.ENDERECO, pedido().parte); assertEquals(null, pedido().pagamento)
        baloes("Rua das Flores, 120, portão azul", "chave"); assertEquals("pix@bistrodapraca.exemplo", fake.sent.last().second); assertFalse("chave" in pedido().endereco.orEmpty())
        assertEquals("a casa não foi chamada por causa da chave", emptyList<OwnerNotice>(), avisos.filter { it is OwnerNotice.StoreRequested || it is OwnerNotice.PrecisaOlhar })
    }

    /** O segundo pedido, no Pix, com o primeiro ainda aberto: a chave só vem com ele gravado. E a tela que não saiu não se perde. */
    @Test
    fun `with another pix order open the key of the new one only comes after confirming`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        db.orders().insertOrder(com.barberflow.app.testOrderEntity("antigo", 90, clientId = allOrders().single().order.clientId, status = "DELIVERED", createdAt = now - 30L * 86_400_000L).copy(paymentMethod = "CASH"))
        for (input in listOf("0", "1", "1", "1", "3")) say(input)
        assertEquals(fake.sent.last().second, Parte.PAGAMENTO, pedido().parte)
        baloes("1", "chave")
        val resposta = fake.sent.last().second
        assertTrue(resposta, resposta.startsWith("A chave deste pedido novo vai na próxima mensagem, assim que você confirmar. Para a chave do pedido #1, mande 0 e depois *chave*.\n")); assertFalse(resposta, "pix@" in resposta); assertEquals(Parte.RESUMO, pedido().parte)
        // "0" e logo "chave": o menu que não saiu vai com ela, e o "1" continua o pedido guardado.
        baloes("0", "chave"); val noMenu = fake.sent.last().second
        assertTrue(noMenu, noMenu.startsWith("💳 *Chave Pix do pedido #1:*\n\npix@bistrodapraca.exemplo\n\nO pedido que você estava montando ainda não foi enviado.\n\n")); assertTrue(noMenu, "\n*1*  🍽️ Fazer pedido\n" in noMenu)
        // A resposta que estava na fila com o menu não se perde atrás da chave.
        baloes("aceita cartão?", "chave"); val asDuas = fake.sent.last().second; assertTrue(asDuas, asDuas.startsWith("💳 Aceitamos ")); assertTrue(asDuas, "\n💳 *Chave Pix do pedido #1:*\n\npix@bistrodapraca.exemplo\n" in asDuas)
        assertEquals(SendResult.Sent, say("1")); assertTrue(fake.sent.last().second, "Feijoada completa" in fake.sent.last().second); assertEquals(1, pedido().montagem.carrinho.size)
        assertEquals(SendResult.Sent, say("1")); assertEquals(fake.sent.last().second, Parte.RESUMO, pedido().parte)
        assertEquals(SendResult.Sent, say("1")); assertTrue(fake.sent.last().second, "\npix@bistrodapraca.exemplo\n" in fake.sent.last().second); assertEquals(3, allOrders().size)
    }

    /** A casa trocou de chave depois do primeiro pedido: a confirmação dele traz a antiga, e mandar o cliente para lá faria ele pagar na conta errada. */
    @Test
    fun `after the store changes the key the open order gets the new one and never points to the old message`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); assertTrue("pix@bistrodapraca.exemplo" in fake.sent.last().second)
        db.orders().insertOrder(com.barberflow.app.testOrderEntity("antigo", 90, clientId = allOrders().single().order.clientId, status = "DELIVERED", createdAt = now - 30L * 86_400_000L).copy(paymentMethod = "CASH"))
        val loja = com.barberflow.app.adega.data.RoomStoreRepository(db); loja.saveSettings(loja.settings().copy(pixKey = "nova@bistrodapraca.exemplo"))
        for (input in listOf("0", "1", "1", "1", "3", "1")) say(input)
        assertEquals(fake.sent.last().second, Parte.RESUMO, pedido().parte)
        assertEquals(SendResult.Sent, say("chave")); val noResumo = fake.sent.last().second
        assertTrue(noResumo, "Para a chave do pedido #1, mande 0 e depois *chave*." in noResumo); assertFalse(noResumo, "bistrodapraca.exemplo" in noResumo); assertFalse(noResumo, "mensagem de confirmação" in noResumo)
        assertEquals(SendResult.Sent, say("0")); assertEquals(SendResult.Sent, say("chave")); val noMenu = fake.sent.last().second
        assertTrue(noMenu, noMenu.startsWith("💳 *Chave Pix do pedido #1:*\n\nnova@bistrodapraca.exemplo\n")); assertFalse(noMenu, "pix@" in noMenu)
        assertEquals("o carrinho continua guardado", 1, pedido().montagem.carrinho.size); assertEquals(Pagamento.PIX, pedido().pagamento)
    }

    /** O #1 recusado e o #50 aberto, os dois no Pix, e um terceiro por confirmar: o dinheiro do #1 não se perde na fila nem no "sim" do resumo. */
    @Test
    fun `refused pix with another pix open survives the key and the yes of the summary`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); val primeiro = allOrders().single().order.id
        db.orders().insertOrder(com.barberflow.app.testOrderEntity("antigo", 90, clientId = allOrders().single().order.clientId, status = "DELIVERED", createdAt = now - 30L * 86_400_000L).copy(paymentMethod = "CASH"))
        now += 60_000L; db.orders().insertOrder(requireNotNull(db.orders().newestOrderForClient("c-lucas")).copy(id = "o50", orderNumber = 50, createdAt = now))
        assertTrue(OrderStore(db).moveStatus(primeiro, OrderStatus.CANCELLED, now) is StatusChangeResult.Moved)
        val convite = "O pedido #1 foi cancelado.\nSe você já fez o Pix, responda aqui para a casa devolver o valor."
        // A situação ainda não saiu quando ele pede a chave: ela vai no fim, e o aviso do dinheiro dele vai em cima.
        baloes("cadê meu pedido?", "manda a chave"); assertEquals("$convite\n\npix@bistrodapraca.exemplo", fake.sent.last().second)
        assertEquals(SendResult.Sent, say("chave")); assertEquals("a chave sozinha, para copiar", "pix@bistrodapraca.exemplo", fake.sent.last().second)
        val naoFoi = "O pedido que você estava montando está guardado e ainda não foi enviado."
        assertHouseCalled("sim"); assertFalse(fake.sent.last().second, naoFoi in fake.sent.last().second)
        for (input in listOf("0", "1", "1", "1", "3", "1")) say(input)
        assertEquals(fake.sent.last().second, Parte.RESUMO, pedido().parte); val antes = allOrders().size
        assertEquals(SendResult.Sent, say("meu pedido")); assertTrue(fake.sent.last().second, convite in fake.sent.last().second)
        assertHouseCalled("sim"); assertEquals("o sim não grava o pedido novo", antes, allOrders().size); assertEquals(1, pedido().montagem.carrinho.size)
        assertTrue(fake.sent.last().second, naoFoi in fake.sent.last().second)
        // De volta ao resumo, sem convite na tela, o "sim" é do pedido.
        for (input in listOf("0", "1", "1")) assertEquals(SendResult.Sent, say(input))
        assertEquals(fake.sent.last().second, Parte.RESUMO, pedido().parte); assertEquals(antes, allOrders().size)
        assertEquals(SendResult.Sent, say("sim")); assertEquals(fake.sent.last().second, antes + 1, allOrders().size)
    }

    /** Já escolheu Pix, e falta a rua: "manda a chave" logo atrás da rua não é pedaço dela, e a chave não sai antes do "1". */
    private suspend fun mandaARuaEPedeAChave(rua: String) {
        while (pedido().parte != Parte.ENDERECO) { assertEquals(fake.sent.last().second, true, pedido().parte in setOf(Parte.RECEBER, Parte.BAIRRO)); say("1") }
        assertEquals(Pagamento.PIX, pedido().pagamento)
        baloes(rua, "manda a chave"); val resposta = fake.sent.last().second
        assertEquals(resposta, rua, pedido().endereco); assertEquals(resposta, Parte.CONFERE_ENDERECO, pedido().parte)
        assertFalse(resposta, "pix@" in resposta); assertTrue(resposta, "assim que você confirmar" in resposta.lines().first()); assertTrue(resposta, rua in resposta)
        assertEquals(SendResult.Sent, say("1")); assertEquals(fake.sent.last().second, Parte.RESUMO, pedido().parte)
    }

    @Test
    fun `key asked right behind the new street does not enter the address nor leave before confirming`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        for (input in listOf("4", "1")) assertEquals(SendResult.Sent, say(input))
        mandaARuaEPedeAChave("Rua das Palmeiras, 45")
    }

    @Test
    fun `key asked behind the street of an order like the last one does not leave before confirming`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); assertEquals(1, allOrders().size)
        db.orders().insertOrder(com.barberflow.app.testOrderEntity("antigo", 90, clientId = allOrders().single().order.clientId, status = "DELIVERED", createdAt = now - 30L * 86_400_000L).copy(paymentMethod = "CASH"))
        // "Igual à última vez, em outro endereço": o Pix vem junto da resposta dele.
        for (input in listOf("0", "1", "1", "1", "2")) say(input)
        mandaARuaEPedeAChave("Rua dos Lírios, 8")
    }

    /** Primeiro pedido, pagamento ainda por escolher: a frase que só pede a chave não entra no endereço, antes nem depois da rua. */
    @Test
    fun `asking for the key never joins the street even before choosing how to pay`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); for (input in listOf("1", "1")) say(input)
        assertEquals(Parte.ENDERECO, pedido().parte); assertEquals(null, pedido().pagamento)
        suspend fun deNovo() { assertEquals(SendResult.Sent, say("2")); assertEquals(fake.sent.last().second, Parte.ENDERECO, pedido().parte) }
        baloes("Rua das Palmeiras, 45", "manda a chave", "ap 302"); val resposta = fake.sent.last().second
        assertEquals(resposta, "Rua das Palmeiras, 45, ap 302", pedido().endereco); assertTrue(resposta, "Se você pagar no Pix, a chave vai assim que você confirmar o pedido." in resposta)
        deNovo(); baloes("qual a chave pix?", "Rua das Flores, 120"); assertEquals(fake.sent.last().second, "Rua das Flores, 120", pedido().endereco)
        for ((rua, resto) in listOf("Rua das Chaves, 10" to "ap 3", "Rua das Flores, 120" to "portão da chave quebrada", "Rua das Flores, 120" to "deixa a chave com o porteiro", "casa 10" to "Rua das Chaves")) {
            deNovo(); baloes(rua, resto); assertEquals("continua no endereço", "$rua, $resto", pedido().endereco)
        }
    }

    /** A foto do erro do banco, e logo a queixa: a resposta da foto ainda não saiu, e a queixa sumia. */
    @Test
    fun `complaint about the key right behind the photo is not swallowed`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        suspend fun fotoE(fala: String, tipo: MediaKind = MediaKind.TEXT) { now += 60_000L; processor().process(batch(event("📷 Foto", time = now - 300L, mediaKind = MediaKind.IMAGE), event(fala, time = now, mediaKind = tipo))) }
        fotoE("chave"); assertEquals("pix@bistrodapraca.exemplo", fake.sent.last().second)
        for ((fala, tipo) in listOf("a chave tá dando erro" to MediaKind.TEXT, "📷 a chave tá dando erro" to MediaKind.IMAGE_WITH_CAPTION)) {
            avisos.clear(); fotoE(fala, tipo)
            assertEquals("$tipo", OrderStep.HANDOFF, requireNotNull(RoomOrderSessionStore(db).load(chat)).state.step); assertTrue("$tipo", avisos.any { it is OwnerNotice.StoreRequested })
            assertEquals(SendResult.Sent, say("0"))
        }
    }

    /** Foto com a casa já chamada e o pedido na rua: era "áudio ou foto", sem falar do Pix. */
    @Test
    fun `pix photo while waiting warns about the pix even with the order on its way`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); val pedido = allOrders().single().order
        val store = OrderStore(db); for (status in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY)) assertTrue(store.moveStatus(pedido.id, status, now) is StatusChangeResult.Moved)
        assertEquals(SendResult.Sent, say("falar com a casa")); avisos.clear(); say("📷 Foto", mediaKind = MediaKind.IMAGE)
        assertEquals(listOf(AttentionReason.PIX_RECEIPT), avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().map { it.motivo })
    }

    /** Escolheu dinheiro e escreveu "metade no pix": a foto na espera, e o "já paguei" colado à rua do segundo pedido, são do Pix dele. */
    @Test
    fun `an order in cash with a part on pix is a pix order for the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); say("1"); val naCasa = requireNotNull(db.orders().newestOrderForClient("c-lucas"))
        db.orders().updateOrder(naCasa.copy(paymentMethod = "CASH", observacao = "metade no pix e metade em dinheiro"))
        // Cliente novo não abre o segundo pedido: ele já recebeu um, dias atrás.
        db.orders().insertOrder(naCasa.copy(id = "o-entregue", orderNumber = naCasa.orderNumber + 1, status = "DELIVERED", createdAt = now - 5 * 86_400_000L))
        fun motivos() = avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().map { it.motivo }
        now += 120_000L; reachCart(); repeat(8) { when (pedido().parte) { Parte.ENDERECO -> Unit; Parte.RESUMO -> say("4"); Parte.CONFERE_ENDERECO -> say("2"); else -> say("1") } }
        assertEquals(Parte.ENDERECO, pedido().parte); avisos.clear(); baloes("Rua das Palmeiras, 45", "já paguei")
        assertEquals("Rua das Palmeiras, 45", pedido().endereco); assertEquals(listOf(AttentionReason.PIX_RECEIPT), motivos())
        assertEquals(SendResult.Sent, say("falar com a casa")); avisos.clear(); say("📷 Foto", mediaKind = MediaKind.IMAGE)
        assertEquals(listOf(AttentionReason.PIX_RECEIPT), motivos())
    }

    /** O segundo balão chega com a resposta do primeiro ainda na fila: atrás do menu, da situação, do aviso de fechada e do comprovante. */
    @Test
    fun `second balloon about the open order always reaches the house`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); now += 120_000L
        val casa = RoomCasaRepository(db)
        val recados = listOf("o número é 120", "120", "o 120", "apto 32", "põe mais uma coca", "minha mãe vai receber", "talher", "preciso de troco pra 100", "mudei, entrega no meu trabalho", "é no fundo", "quero pequena", "leva a maquininha", "tira a cebola", "tô aqui")
        val outra = listOf("1", "2", "obrigado", "ok", "boa tarde")
        val foto = MediaKind.IMAGE
        val antes = listOf("menu" to { event("oi", time = now - 300L) }, "situação" to { event("vai demorar?", time = now - 300L) }, "comprovante" to { event("📷 Foto", time = now - 300L, mediaKind = foto) }, "já paguei" to { event("já paguei", time = now - 300L) })
        val erradas = mutableListOf<String>()
        for (pausa in listOf(false, true)) {
            casa.mudarCasa { it.copy(pausadaAte = if (pausa) RestauranteEntity.ATE_EU_VOLTAR else null) }
            for ((nome, primeiro) in antes) for ((lista, esperado) in listOf(recados to true, (outra + if (nome == "comprovante" || nome == "já paguei") listOf("já paguei", "segue o comprovante", "fiz o pix agora") else emptyList()) to false)) for (fala in lista) {
                now += 15_000L; bindings.resume(chat, now - 5_000L)
                RoomOrderSessionStore(db).save(chat, "c-lucas", OrderConversationState(step = OrderStep.START, orderKey = "k$now"), now)
                avisos.clear()
                processor().process(batch(primeiro(), event(fala, time = now)))
                val chamou = avisos.any { it is OwnerNotice.StoreRequested } && isWaitingForStoreNow(db, chat)
                if (chamou != esperado) erradas += "$fala [atrás de $nome, pausa=$pausa] chamou=$chamou, ${fake.sent.last().second.take(50)}"
                if ((nome == "comprovante" || nome == "já paguei") && avisos.none { it is OwnerNotice.PrecisaOlhar && it.motivo == AttentionReason.PIX_RECEIPT }) erradas += "$fala [pausa=$pausa] sem o aviso do comprovante"
            }
        }
        assertTrue("${erradas.size}:\n" + erradas.joinToString("\n"), erradas.isEmpty())
    }

    /** A casa é avisada do Pix, e o cliente não fica falando sozinho: o menu abre e o "1" seguinte tem resposta. */
    @Test
    fun `payment said with a new order warns about the pix and keeps answering`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); now += 120_000L
        for (primeiro in listOf(null, "oi", "vai demorar?")) {
            now += 180_000L; bindings.resume(chat, now - 5_000L)
            RoomOrderSessionStore(db).save(chat, "c-lucas", OrderConversationState(step = OrderStep.START, orderKey = "k$now"), now)
            avisos.clear()
            val pagou = event("já paguei, quero fazer outro pedido", time = now)
            processor().process(if (primeiro == null) batch(pagou) else batch(event(primeiro, time = now - 300L), pagou))
            assertTrue("$primeiro", avisos.any { it is OwnerNotice.PrecisaOlhar && it.motivo == AttentionReason.PIX_RECEIPT })
            assertFalse("$primeiro", isWaitingForStoreNow(db, chat)); assertTrue(avisos.none { it is OwnerNotice.StoreRequested })
            fake.sent.last().second.let { assertTrue("$primeiro: $it", it.contains("Avisei a casa. Quem confere o Pix é ela.") && it.contains("Fazer pedido")) }
            now += 10_000L; say("1")
            // É o primeiro pedido dele: o "1" explica quando libera o próximo. O que importa aqui é que o robô responde.
            fake.sent.last().second.let { assertTrue("$primeiro: $it", it.contains("Como é o primeiro com a gente")) }; assertFalse(isWaitingForStoreNow(db, chat))
        }
    }

    /** O recado que veio junto da compra chega à casa uma vez só, e a conversa continua. */
    @Test
    fun `note sent with a new order warns the store once and keeps answering`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); now += 120_000L
        fun recados() = avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>()
        for (fala in listOf("é apto 32, quero fazer outro pedido", "o motoboy foi grosso, o mesmo de sempre")) for (primeiro in listOf(null, "oi", "vai demorar?", "o interfone tá quebrado, quero fazer outro pedido")) {
            now += 180_000L; bindings.resume(chat, now - 5_000L)
            RoomOrderSessionStore(db).save(chat, "c-lucas", OrderConversationState(step = OrderStep.START, orderKey = "k$now"), now)
            avisos.clear()
            val recado = event(fala, time = now)
            processor().process(if (primeiro == null) batch(recado) else batch(event(primeiro, time = now - 300L), recado))
            assertEquals("$primeiro + $fala", listOf(AttentionReason.HUMAN to 1), recados().map { it.motivo to it.pedido })
            assertTrue(avisos.none { it is OwnerNotice.StoreRequested }); assertFalse("$primeiro", isWaitingForStoreNow(db, chat))
            // Marcado como espera, o vínculo voltaria mudo numa troca de celular.
            assertTrue(db.dao().messagingBinding(chat)?.attentionReason != AttentionReason.HUMAN.name)
            fake.sent.last().second.let { assertTrue("$primeiro: $it", it.contains("Avisei a casa sobre o pedido #1.")) }
            avisos.clear(); now += 10_000L; say("1")
            fake.sent.last().second.let { assertTrue("$primeiro: $it", it.contains("Como é o primeiro com a gente")) }; assertTrue(avisos.isEmpty())
        }
        // Quem esperava a casa há horas e volta com recado e compra: também um aviso só.
        now += 180_000L; assertEquals(SendResult.Sent, say("falar com a casa")); assertTrue(isWaitingForStoreNow(db, chat))
        now += 60_000L; avisos.clear(); say("0"); assertEquals(1, recados().size)
    }

    @Test
    fun `note right after the pix receipt photo is not swallowed`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); avisos.clear(); now += 60_000L
        processor().process(batch(event("📷 Foto", time = now - 300L, mediaKind = MediaKind.IMAGE), event("tira a cebola, por favor", time = now)))
        assertTrue(isWaitingForStoreNow(db, chat)); assertTrue(avisos.any { it is OwnerNotice.StoreRequested })
        assertTrue("o comprovante continua avisado", avisos.any { it is OwnerNotice.PrecisaOlhar && it.motivo == AttentionReason.PIX_RECEIPT })
    }

    @Test
    fun `second photo with a note right after the pix receipt is not swallowed`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1")); avisos.clear(); now += 60_000L
        processor().process(batch(event("📷 Foto", time = now - 300L, mediaKind = MediaKind.IMAGE), event("📷 tira a cebola, por favor", time = now, mediaKind = MediaKind.IMAGE_WITH_CAPTION)))
        assertTrue(isWaitingForStoreNow(db, chat)); assertTrue(avisos.any { it is OwnerNotice.StoreRequested })
    }

    /** O comprovante e logo um PDF ou um vídeo com a alergia na legenda: a resposta da foto ainda não saiu, e a alergia sumia. Outro assunto espera, como antes. */
    @Test
    fun `document or video with an allergy right after the pix receipt is not swallowed`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary(); assertEquals(SendResult.Sent, say("1"))
        suspend fun fotoE(fala: String, tipo: MediaKind) { avisos.clear(); now += 60_000L; processor().process(batch(event("📷 Foto", time = now - 300L, mediaKind = MediaKind.IMAGE), event(fala, time = now, mediaKind = tipo))) }
        for ((fala, tipo) in listOf("📄 alergia.pdf" to MediaKind.DOCUMENT, "📄 comprovante pix.pdf" to MediaKind.DOCUMENT, "application/pdf" to MediaKind.DOCUMENT, "🎥 tira a cebola, por favor" to MediaKind.OTHER)) { fotoE(fala, tipo); assertFalse(fala, isWaitingForStoreNow(db, chat)) }
        for ((fala, tipo) in listOf("📄 sou alérgica a camarão" to MediaKind.DOCUMENT, "📄 tenho alergia, veja laudo.pdf" to MediaKind.DOCUMENT, "🎥 minha filha comeu e passou mal" to MediaKind.OTHER)) {
            fotoE(fala, tipo); assertTrue(fala, isWaitingForStoreNow(db, chat)); assertTrue(fala, avisos.any { it is OwnerNotice.StoreRequested })
            assertEquals(SendResult.Sent, say("0"))
        }
    }

    /** Com o robô calado, a alergia da legenda entra no pedido guardado. "Segue o comprovante" logo depois não é pedaço dela. */
    @Test
    fun `allergy in a document caption while waiting goes into the saved order`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart(); assertEquals(SendResult.Sent, say("falar com a casa"))
        say("📄 cardapio sem gluten.pdf", mediaKind = MediaKind.DOCUMENT); assertEquals("", pedido().observacao)
        say("📄 sou alérgica a camarão, veja laudo.pdf", mediaKind = MediaKind.DOCUMENT); val anotada = pedido().observacao; assertEquals("sou alérgica a camarão, veja laudo.pdf", anotada)
        say("📄 segue o comprovante", mediaKind = MediaKind.DOCUMENT); say("🎥 Vídeo", mediaKind = MediaKind.OTHER); assertEquals(anotada, pedido().observacao)
    }

    /** Apagou os dados: o nome não pode continuar no aviso da bandeja nem na lista de confirmações que não saíram. */
    @Test
    fun `erasing the data takes the name out of every notice kept on the phone`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val ajustes = com.barberflow.app.messaging.MessagingSettings(context); ajustes.clearDismissedConfirmationWarnings()
        ajustes.recordDismissedConfirmationWarning(com.barberflow.app.messaging.respostaNaoEnviada("Lucas")); ajustes.recordDismissedConfirmationWarning(com.barberflow.app.messaging.respostaNaoEnviada("Bia"))
        val guardado = context.getSharedPreferences("blind_window_notice", Context.MODE_PRIVATE)
        val nomes = org.json.JSONArray().put(org.json.JSONObject().put("id", chat).put("name", "Lucas")).put(org.json.JSONObject().put("id", otherChat).put("name", "Bia"))
        guardado.edit().putLong("window_from", 1L).putString("entries", nomes.toString()).commit()
        assertEquals(SendResult.Sent, say("Oi")); assertEquals(SendResult.Sent, say("apagar meus dados")); assertEquals(SendResult.Sent, say("1"))
        for (aviso in avisos.toList()) com.barberflow.app.messaging.OwnerNoticeDelivery.deliver(context, db, aviso)
        val textos = ajustes.dismissedConfirmationWarnings.map { it.message }
        assertEquals("o aviso fica, sem o nome", 2, textos.size); assertTrue("$textos", textos.none { "Lucas" in it } && textos.any { "Bia" in it })
        val restou = guardado.all.toString(); assertFalse(restou, "Lucas" in restou); assertTrue(restou, "Bia" in restou)
        ajustes.clearDismissedConfirmationWarnings(); guardado.edit().clear().commit()
    }

    @Test
    fun `second choice by name right after the first is not lost`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pronto = com.barberflow.app.adega.conversation.sample.SampleRestaurante.cardapio("marmita")
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ ->
            pronto to (1..7).map { Turno("t$it", pronto.cardapios.first { c -> c.tipo == TipoCardapio.PRINCIPAL }.id, it, 360, 360, 1_800) }
        })
        assertEquals(SendResult.Sent, say("Oi")); assertEquals(SendResult.Sent, say("1"))
        var voltas = 0
        while (pedido().montagem.limite.max < 2 && voltas++ < 6) assertEquals(SendResult.Sent, say("1"))
        val nomes = pedido().montagem.mostrados.take(2).map { t -> val id = t.substringAfter(':'); pronto.lista.first { l -> l.id == pronto.opcoes.first { it.id == id }.opcaoDaCasaId }.nome }
        val etapa = requireNotNull(pedido().montagem.etapaId)
        baloes(nomes[0], nomes[1])
        val m = pedido().montagem
        assertEquals("os dois entraram: $nomes", 2, if (m.etapaId == etapa) m.marcados.size else requireNotNull(m.rascunho).escolhas.porEtapa[etapa]?.size)
    }

    companion object {
        private const val DB_NAME: String = "restaurante-wa.db"
    }

    private val vale = "Sobre vale-refeição, mande *falar com a casa*."

    /** O robô não sabe se a casa aceita vale, e "Aceitamos cartão" soaria como um sim. A pergunta em que a pessoa estava volta junto. */
    @Test
    fun `meal voucher question never gets a yes and keeps the order where it was`() = runBlocking<Unit> {
        seedCasaDaPraca()
        suspend fun conta(fala: String, traz: String) {
            assertEquals(fala, SendResult.Sent, say(fala)); val r = fake.sent.last().second
            assertTrue("$fala: $r", vale in r && traz in r); assertFalse("$fala: $r", "Aceitamos" in r)
        }
        conta("Aceita VR?", "*1*  🍽️ Fazer pedido"); conta("aceita cartão alelo?", "*1*  🍽️ Fazer pedido")
        assertEquals(SendResult.Sent, say("aceita cartão?")); assertTrue(fake.sent.last().second, "Aceitamos Pix, cartão e dinheiro." in fake.sent.last().second && vale !in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("1")); conta("aceita va?", "Feijoada completa")
        assertEquals(SendResult.Sent, say("1")); val carrinho = pedido().montagem.carrinho
        assertEquals(SendResult.Sent, say("1")); conta("passa cartão refeição?", "Centro"); assertEquals(Parte.BAIRRO, pedido().parte)
        assertEquals(SendResult.Sent, say("1")); conta("aceita vale-refeição?", "Rua, número"); assertEquals(Parte.ENDERECO, pedido().parte); assertEquals("não virou a rua", "", pedido().endereco.orEmpty())
        for (fala in listOf("Rua das Flores, 120, portão azul", "1")) assertEquals(SendResult.Sent, say(fala))
        // Na hora de pagar ele responde sem o "?": "cartão alelo" não é a opção Cartão.
        for (fala in listOf("posso pagar no VR?", "cartão alelo", "vale refeição")) { conta(fala, "Pix"); assertEquals(fala, Parte.PAGAMENTO, pedido().parte) }
        assertEquals(SendResult.Sent, say("4")); assertEquals(Parte.TROCO, pedido().parte)
        conta("aceita alelo?", "Troco para quanto"); assertEquals(Parte.TROCO, pedido().parte)
        assertEquals("o carrinho continua igual", carrinho, pedido().montagem.carrinho); assertTrue(allOrders().isEmpty())
        assertNull("a casa não foi chamada", bindings.get(chat)?.attentionReason)
    }

    @Test
    fun `meal voucher question at the summary keeps the summary and after the order still goes to the house`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        for (fala in listOf("aceita vr?", "quero pagar no vr")) {
            assertEquals(SendResult.Sent, say(fala)); val r = fake.sent.last().second
            assertTrue(r, vale in r && "Seu pedido continua como está no resumo." in r && "R$ 40,00" in r); assertFalse(r, "Aceitamos" in r)
        }
        assertEquals(SendResult.Sent, say("1")); assertEquals(1, allOrders().size)
        say("aceita vr?"); val depois = fake.sent.last().second
        assertTrue(depois, "Avisei a casa" in depois); assertFalse(depois, vale in depois)
    }

    private val aindaNao = "Seu pedido ainda não foi enviado. Como passou um tempo, confira e mande *1* de novo."

    /** Quem foi buscar a carteira e voltou logo fecha com um toque só. */
    @Test
    fun `summary read within half an hour closes with one touch`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        assertEquals(SendResult.Sent, say("1", stepMs = 5 * 60_000L)); assertEquals("5 minutos", 1, allOrders().size)
        seedClient(otherChat, "c-maria", "Maria"); reachSummary(otherChat, "Maria")
        assertEquals(SendResult.Sent, say("1", otherChat, "Maria", stepMs = 29 * 60_000L)); assertEquals("29 minutos", 2, allOrders().size)
        assertTrue("$aindaNao não sai no prazo", fake.sent.none { aindaNao in it.second })
    }

    /** O "1" era do "entre 13h e 13h15" lido ao meio-dia: a pessoa lê a previsão de agora antes de o pedido ir para a cozinha. */
    @Test
    fun `old summary comes back with the forecast of now`() = runBlocking<Unit> {
        seedCasaDaPraca()
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { c, turnos -> c to turnos.map { it.copy(entregaDe = 780) } })
        reachSummary()
        val velho = fake.sent.last().second; assertTrue(velho, "Previsão: entre 13h e 13h" in velho)
        assertEquals(SendResult.Sent, say("1", stepMs = 90 * 60_000L)); val novo = fake.sent.last().second
        assertTrue(novo, novo.startsWith(aindaNao) && "Previsão: 30 a 45 min" in novo); assertFalse(novo, "entre 13h" in novo)
        assertTrue(allOrders().isEmpty())
        assertEquals(SendResult.Sent, say("1"))
        val gravado = allOrders().single().order; assertTrue("a previsão gravada é a que ele leu", requireNotNull(gravado.previsaoDe) >= now + 29 * 60_000L)
    }

    @Test
    fun `old summary is shown again and the second 1 saves a single order`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val casos = listOf(Triple(chat, "Lucas", 31L to "1"), Triple(otherChat, "Maria", 90L to "1"), Triple("wa:" + "c".repeat(64), "Rita", 31L to "sim"), Triple("wa:" + "d".repeat(64), "Davi", 45L to "confirmar"))
        casos.forEachIndexed { i, (quem, nome, caso) ->
            val (minutos, confirma) = caso
            if (quem != chat) seedClient(quem, "c-$nome", nome)
            reachSummary(quem, nome)
            val velho = fake.sent.last().second
            assertEquals(SendResult.Sent, say(confirma, quem, nome, stepMs = minutos * 60_000L))
            val novo = fake.sent.last().second
            assertEquals("$minutos min, '$confirma': nada gravado", i, allOrders().size)
            assertTrue(novo, novo.startsWith(aindaNao + "\n"))
            val resumo = novo.removePrefix(aindaNao).trim()
            assertTrue(novo, "R$ 40,00" in resumo && "Feijoada completa" in resumo)
            assertEquals("o resto é o mesmo resumo", velho.trim(), resumo)
            assertEquals(Parte.RESUMO, requireNotNull(RoomOrderSessionStore(db).load(quem)).state.pedido.parte)
            // Os 30 minutos recomeçam no resumo novo.
            assertEquals(SendResult.Sent, say(confirma, quem, nome, stepMs = 29 * 60_000L)); assertEquals(i + 1, allOrders().size)
            assertTrue(fake.sent.last().second, "Recebemos seu pedido" in fake.sent.last().second)
        }
    }

    /** O robô é que atrasou: vale a hora em que o "1" chegou, e não a da vez dele. */
    @Test
    fun `confirmation that arrived in time and was read late still closes the order`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        val chegou = now + 10 * 60_000L
        now += 40 * 60_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("1", id = "parado", time = chegou)), receivedAt = mapOf("parado" to chegou)))
        assertEquals(1, allOrders().size)
    }

    /** O celular matou o robô logo depois do resumo: o "1" de 2 minutos só foi visto aos 40. Quem atrasou foi o robô, e o pedido fecha. */
    @Test
    fun `confirmation sent in time while the robot was down closes the order`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        val resumo = now; val escreveu = resumo + 2 * 60_000L
        now = resumo + 40 * 60_000L
        assertEquals(SendResult.Sent, semRobo(resumo + 60_000L).process(batch(event("1", id = "no-escuro", time = escreveu)), receivedAt = mapOf("no-escuro" to now)))
        assertEquals(1, allOrders().size); assertTrue(fake.sent.none { aindaNao in it.second })
    }

    /** O robô também esteve fora, mas o "1" foi escrito aos 40 minutos: a previsão que ele leu já passou. */
    @Test
    fun `confirmation sent late after the robot was down shows the summary again`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        val resumo = now; now = resumo + 40 * 60_000L
        assertEquals(SendResult.Sent, semRobo(resumo + 60_000L).process(batch(event("1", id = "tarde", time = now)), receivedAt = mapOf("tarde" to now)))
        assertTrue(allOrders().isEmpty()); assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith(aindaNao))
        assertEquals(SendResult.Sent, say("1")); assertEquals(1, allOrders().size)
    }

    /** Hora zerada, no futuro ou anterior ao próprio resumo é relógio torto: vale a hora em que a mensagem chegou. */
    @Test
    fun `crooked clock on the confirmation counts from the arrival`() = runBlocking<Unit> {
        seedCasaDaPraca()
        listOf<(Long, Long) -> Long?>({ _, _ -> 0L }, { _, viu -> viu + 60_000L }, { resumo, _ -> resumo - 60_000L }, { _, _ -> null }).forEachIndexed { i, hora ->
            val quem = "wa:" + "${i + 1}".repeat(64); val nome = listOf("Ana", "Bia", "Caio", "Duda")[i]
            seedClient(quem, "c-$nome", nome); reachSummary(quem, nome)
            val resumo = now; now += 40 * 60_000L
            val r = OrderConversationCoordinator(db, roomOrderTurnRunner(db)) { false }
                .process(InboundTurn("torto-$i", quem, "c-$nome", "1", MediaKind.TEXT, now, chegouEm = now, enviadoEm = hora(resumo, now)), preservePendingPrompt = true)
            assertTrue("caso $i: ${r.reply}", r.reply.orEmpty().startsWith(aindaNao)); assertTrue(allOrders().isEmpty())
        }
    }

    /** O robô ficou fora do ar de [desde] até agora. */
    private fun semRobo(desde: Long): OperationalMessageProcessor { val volta = now; return OperationalMessageProcessor(db = db, adapter = fake, enabled = { true }, now = { now }, blindWindow = { desde to volta }, onOwnerNotice = { avisos += it }) }

    /** "1" atrasado e logo "aceita cartão?": a resposta sai com as duas coisas, senão ele acha que o pedido foi. */
    @Test
    fun `question right after the late confirmation keeps saying the order was not sent`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        val antes = fake.sent.size; now += 35 * 60_000L
        processor().process(batch(event("1", id = "tarde-a", time = now - 300L), event("aceita cartão?", id = "tarde-b", time = now)))
        assertEquals(1, fake.sent.size - antes); val r = fake.sent.last().second
        assertTrue(r, r.startsWith(aindaNao) && "Aceitamos Pix, cartão e dinheiro." in r && "📋 *Confira seu pedido*" in r); assertTrue(allOrders().isEmpty())
        assertEquals(SendResult.Sent, say("1")); assertEquals(1, allOrders().size)
    }

    /** Fora do resumo a frase não acompanha: no menu, o 1 é outra coisa. */
    @Test
    fun `giving up right after the late confirmation does not ask for the 1`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        now += 35 * 60_000L
        processor().process(batch(event("1", id = "desiste-a", time = now - 600L), event("aceita cartão?", id = "desiste-b", time = now - 300L), event("cancelar", id = "desiste-c", time = now)))
        val r = fake.sent.last().second; assertTrue(r, "*1*  Fazer pedido" in r); assertFalse(r, aindaNao in r); assertTrue(allOrders().isEmpty())
    }

    /** "1" e logo "1": o segundo não responde ao resumo novo, que ainda nem saiu. E ninguém recebe a frase duas vezes. */
    @Test
    fun `two confirmations together on an old summary save nothing and send one summary`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        val antes = fake.sent.size
        now += 60 * 60_000L
        processor().process(batch(event("1", id = "dois-a", time = now - 300L), event("sim", id = "dois-b", time = now)))
        assertTrue(allOrders().isEmpty())
        assertEquals(1, fake.sent.size - antes); assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith(aindaNao))
        assertEquals(SendResult.Sent, say("1")); assertEquals(1, allOrders().size)
    }

    /** "Cadê meu pedido?" responde sem mostrar o resumo de novo: ele continua sendo o de uma hora atrás. A figurinha traz o resumo de volta. */
    @Test
    fun `a side message does not hide how old the summary is`() = runBlocking<Unit> {
        seedCasaDaPraca()
        listOf("meu pedido" to MediaKind.TEXT, "figurinha" to MediaKind.STICKER).forEachIndexed { i, (fala, tipo) ->
            val quem = "wa:" + "${i + 1}".repeat(64); val nome = listOf("Ana", "Bia")[i]
            seedClient(quem, "c-$nome", nome); reachSummary(quem, nome)
            assertEquals(SendResult.Sent, say(fala, quem, nome, mediaKind = tipo, stepMs = 20 * 60_000L))
            assertEquals("$fala traz o resumo?", tipo == MediaKind.STICKER, "Feijoada completa" in fake.sent.last().second)
            // 15 minutos depois da figurinha o resumo dela ainda é novo; o de quem perguntou do pedido saiu há 35.
            assertEquals(SendResult.Sent, say("1", quem, nome, stepMs = 15 * 60_000L))
            assertEquals("$fala: ${fake.sent.last().second}", tipo == MediaKind.TEXT, fake.sent.last().second.startsWith(aindaNao))
            assertEquals(fala, i, allOrders().size)
        }
    }

    /** Se a casa desligou o Pix nesse meio-tempo, o "1" da tela seguinte é outra coisa: a frase não pode mandar repeti-lo. */
    @Test
    fun `old summary whose payment is gone goes to the payment question without asking for the 1`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        val store = RoomStoreRepository(db)
        store.saveSettings(store.settings().copy(acceptPix = false))
        assertEquals(SendResult.Sent, say("1", stepMs = 60 * 60_000L))
        assertEquals(Parte.PAGAMENTO, pedido().parte); assertTrue(allOrders().isEmpty())
        assertFalse(fake.sent.last().second, aindaNao in fake.sent.last().second)
    }

    /** O aplicativo morreu entre marcar e mandar o resumo: o "1" repetido não pode gravar um pedido que o cliente não leu. */
    @Test
    fun `summary that may not have arrived is sent again before the order is saved`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        val id = requireNotNull(RoomOrderSessionStore(db).load(chat)?.state?.screenOutboxId)
        db.openHelper.writableDatabase.execSQL("UPDATE outbox SET state = 'UNCERTAIN' WHERE id = ?", arrayOf<Any>(id))
        assertEquals(SendResult.Sent, say("1")); assertTrue("sem certeza do resumo, nada é gravado", allOrders().isEmpty())
        assertEquals(Parte.RESUMO, pedido().parte); assertTrue(fake.sent.last().second, "R$ 40,00" in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("1")); assertEquals(1, allOrders().size)
    }

    /** "Já conferi" tira o aviso da tela da casa, mas não prova que o cliente leu o resumo: o pedido espera ele ir de novo. */
    @Test
    fun `summary the house marked as checked is sent again before the order is saved`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary()
        val id = requireNotNull(RoomOrderSessionStore(db).load(chat)?.state?.screenOutboxId)
        db.openHelper.writableDatabase.execSQL("UPDATE outbox SET state = 'UNCERTAIN' WHERE id = ?", arrayOf<Any>(id))
        db.dao().acknowledgeUncertainOutbox()
        assertEquals(SendResult.Sent, say("1")); assertTrue("sem certeza do resumo, nada é gravado", allOrders().isEmpty())
        assertEquals(Parte.RESUMO, pedido().parte); assertTrue(fake.sent.last().second, "R$ 40,00" in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("1")); assertEquals(1, allOrders().size)
    }

    /** Nas outras perguntas, o que pode ter chegado vale, antes e depois do "Já conferi": repetir a pergunta só confunde. */
    @Test
    fun `question the house marked as checked still takes the answer`() = runBlocking<Unit> {
        seedCasaDaPraca()
        assertEquals(SendResult.Sent, say("Oi")); assertEquals(SendResult.Sent, say("1"))
        val sessoes = RoomOrderSessionStore(db); val guardada = requireNotNull(sessoes.load(chat))
        val ultima = db.dao().outboxForConversation(chat, 1).single()
        sessoes.save(chat, guardada.clientId, guardada.state.copy(screenOutboxId = ultima.id), now)
        db.openHelper.writableDatabase.execSQL("UPDATE outbox SET state = 'UNCERTAIN' WHERE id = ?", arrayOf<Any>(ultima.id))
        db.dao().acknowledgeUncertainOutbox()
        assertEquals(SendResult.Sent, say("1")); assertEquals("a feijoada entrou", 1, pedido().montagem.carrinho.size)
    }

    @Test
    fun `confirming twice with different words does not become a note to the house`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary(); avisos.clear(); val antes = fake.sent.size; now += 3_000L
        processor().process(batch(event("1", time = now - 1_000L), event("confirmar", time = now)))
        assertEquals(1, allOrders().size); assertFalse(isWaitingForStoreNow(db, chat)); assertTrue(avisos.none { it is OwnerNotice.StoreRequested })
        assertEquals("só a confirmação", antes + 1, fake.sent.size)
    }

    @Test
    fun `question sent together with a choice is answered in either order`() = runBlocking<Unit> {
        seedCasaDaPraca(retiradaAtiva = true); assertEquals(SendResult.Sent, say("Oi"))
        baloes("1", "vcs aceitam cartao")
        assertTrue(fake.sent.last().second, "Aceitamos " in fake.sent.last().second); assertTrue(fake.sent.last().second, "Feijoada completa" in fake.sent.last().second)
        assertEquals("a pergunta não escolheu nada", 0, pedido().montagem.carrinho.size)
        assertEquals(SendResult.Sent, say("1")); assertEquals(1, pedido().montagem.carrinho.size)
        baloes("aceita cartão?", "1")
        assertTrue(fake.sent.last().second, "Aceitamos " in fake.sent.last().second); assertEquals(Parte.RECEBER, pedido().parte)
        // Depois de lida, a resposta não volta na mensagem seguinte.
        assertEquals(SendResult.Sent, say("1")); assertFalse(fake.sent.last().second, "Aceitamos " in fake.sent.last().second)
    }

    @Test
    fun `audio followed by a number still says the robot cannot hear`() = runBlocking<Unit> {
        seedCasaDaPraca(retiradaAtiva = true); reachCart(); now += 60_000L
        processor().process(batch(event("🎤 Mensagem de voz (0:05)", mediaKind = MediaKind.AUDIO, time = now - 300L), event("1", time = now)))
        assertTrue(fake.sent.last().second, fake.sent.last().second.startsWith(TextosDaCasa.MIDIA)); assertEquals(Parte.RECEBER, pedido().parte)
    }

    @Test
    fun `back, pick up and thanks are never glued to the street`() = runBlocking<Unit> {
        seedCasaDaPraca(retiradaAtiva = true)
        for (rua in listOf("Av 7", "Rua das Flores, 120")) for ((dito, parte) in listOf("voltar" to Parte.RECEBER, "vou buscar" to Parte.PAGAMENTO)) {
            reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
            assertEquals(Parte.ENDERECO, pedido().parte)
            baloes(rua, dito)
            assertEquals("$rua e $dito", parte, pedido().parte); assertFalse("${pedido().endereco}", dito in pedido().endereco.orEmpty())
            assertEquals(SendResult.Sent, say("cancelar"))
        }
        reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
        baloes("Rua das Flores, 120", "obrigada")
        assertEquals("Rua das Flores, 120", pedido().endereco); assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
        assertEquals(SendResult.Sent, say("cancelar"))
        reachCart(); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1")); assertEquals(SendResult.Sent, say("1"))
        baloes("Av 7", "obrigada"); assertEquals(Parte.ENDERECO, pedido().parte); assertNull(pedido().endereco)
        assertEquals(SendResult.Sent, say("obrigada")); assertEquals("sozinha também não é a rua", Parte.ENDERECO, pedido().parte); assertNull(pedido().endereco)
    }

    @Test
    fun `question at the summary and then cancel never says both things`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary(); baloes("aceita cartão?", "cancelar")
        val fala = fake.sent.last().second
        assertTrue(fala, "Aceitamos " in fala); assertTrue(fala, "nada foi enviado para a casa" in fala); assertFalse(fala, "continua como está" in fala)
    }

    @Test
    fun `cancel followed by a number still says what happened to the order`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachCart(); baloes("cancelar", "1")
        assertTrue(fake.sent.last().second, "nada foi enviado para a casa" in fake.sent.last().second); assertTrue(fake.sent.last().second, "Feijoada completa" in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("cancelar")); assertEquals(SendResult.Sent, say("apagar"))
        val antes = fake.sent.size; baloes("2", "2")
        assertEquals("uma resposta só", antes + 1, fake.sent.size); assertTrue(fake.sent.last().second, fake.sent.last().second.contains(TextosDaCasa.NAO_APAGUEI))
        assertEquals("o segundo 2 não pediu para repetir", OrderStep.MAIN_MENU, requireNotNull(RoomOrderSessionStore(db).load(chat)).state.step)
    }

    /** §4.3 do desenho: onde cabem vários números, o robô espera de 5 a 6 segundos; nas outras perguntas, não. */
    @Test
    fun `only answers that may come in several balloons wait longer`() = runBlocking<Unit> {
        seedCasaDaPraca()
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { c, t ->
            c.copy(categorias = c.categorias.map { it.copy(variosDeUmaVez = true) }, itens = c.itens + Item("suco", "pratos", "Suco", precoCents = 800L)) to t
        })
        val esperas = mutableListOf<Boolean>()
        val pausa = object : com.barberflow.app.messaging.ReplyPacing {
            override suspend fun beforeSend() = beforeSend(false)
            override suspend fun beforeSend(podeContinuar: Boolean) { esperas += podeContinuar }
        }
        for (texto in listOf("Oi", "1", "1")) {
            now += 3_000L
            assertEquals(SendResult.Sent, OperationalMessageProcessor(db = db, adapter = fake, enabled = { true }, now = { now }, replyPacing = pausa).process(batch(event(texto, time = now))))
        }
        assertEquals(listOf(false, false, true), esperas)
    }

    @Test
    fun `order note after confirmation stays lit after zero and clears when the house replies`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        val pedido = allOrders().single().order
        suspend fun aceso(): Set<String> = pedidosComRecadoSemResposta(
            orders = allOrders().map { it.order },
            bindings = db.dao().messagingBindings().first(),
            handoffRows = db.dao().openOrderHandoffs().first(),
        )
        assertTrue("pedido recém-gravado ainda não tem recado", aceso().isEmpty())

        assertEquals(SendResult.Sent, say("esqueci, sem cebola"))
        assertEquals("recado depois do pedido acende o aviso", setOf(pedido.id), aceso())

        // "0" limpa attentionReason, mas a casa ainda não leu o recado: o aviso precisa seguir aceso.
        assertEquals(SendResult.Sent, say("0"))
        assertNull(db.dao().messagingBinding(chat)?.attentionReason)
        assertEquals("o 0 do cliente não apaga o recado", setOf(pedido.id), aceso())

        // A casa respondeu no WhatsApp: pausedAt passa a ser >= hora do handoff e apaga o aviso.
        now += 3_000L
        processor().process(batch(event("Pode deixar, tiro a cebola!", time = now, own = true)))
        assertTrue("resposta da casa apaga o aviso", aceso().isEmpty())
    }

    @Test
    fun `pix receipt image after confirmation never creates a handoff or lights the order note`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("Foto", mediaKind = MediaKind.IMAGE))
        assertEquals(AttentionReason.PIX_RECEIPT.name, db.dao().messagingBinding(chat)?.attentionReason)
        assertTrue("comprovante de Pix não gera linha handoff:", db.dao().openOrderHandoffs().first().isEmpty())
        val acesos = pedidosComRecadoSemResposta(
            orders = allOrders().map { it.order },
            bindings = db.dao().messagingBindings().first(),
            handoffRows = db.dao().openOrderHandoffs().first(),
        )
        assertTrue("comprovante de Pix tem aviso próprio e não acende recado", acesos.isEmpty())
    }

    /** "Sem cebola" dito por áudio: o robô não entende, e a casa mandava o pedido sem a mudança. */
    @Test
    fun `audio depois do pedido acende o recado ate a casa responder`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        suspend fun acesos() = pedidosComRecadoSemResposta(allOrders().map { it.order }, db.dao().messagingBindings().first(), db.dao().openOrderHandoffs().first())
        say("Áudio", mediaKind = MediaKind.AUDIO)
        assertEquals(1, acesos().size)
        // Logo depois vem o comprovante do Pix, e o áudio continua por ouvir.
        now += 3_000L
        say("Foto", mediaKind = MediaKind.IMAGE)
        assertTrue("o Pix tem aviso próprio", avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().any { it.motivo == AttentionReason.PIX_RECEIPT })
        assertEquals(1, acesos().size)
        now += 3_000L
        processor().process(batch(event("Ouvi, vai sem cebola!", time = now, own = true)))
        assertTrue(acesos().isEmpty())
    }

    /** Depois da entrega (até 4h) sem montar pedido: cortesia, figurinha e elogio curto ficam sem resposta; em 4h01 ou com pedido novo volta ao normal. */
    @Test
    fun `thanks, sticker and short praise stay silent for 3h59 after delivery and wake up at 4h01`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        val id = allOrders().single().order.id
        for (passo in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) {
            assertTrue("$passo", OrderStore(db).moveStatus(id, passo, now) is StatusChangeResult.Moved)
        }
        val entregueEm = now

        // Consulta a situação (passo MAIN_MENU, carrinho vazio) e agradece / reage / elogia.
        assertEquals(SendResult.Sent, say("meu pedido"))
        val antesSilencio = fake.sent.size
        for (fala in listOf("obrigado", "👍", "👍🏽", "❤️", "chegou, tava uma delicia", "chegou quentinha 😋", "obrigada, boa noite!", "obrigado pela comida", "muito bom", "adorei")) {
            assertNull("deveria calar em MAIN_MENU: $fala", say(fala))
        }
        assertNull("figurinha depois da entrega cala", say("💟 Figurinha", mediaKind = MediaKind.STICKER))
        assertEquals("nenhuma resposta enviada", antesSilencio, fake.sent.size)
        assertFalse("não chama a casa", isWaitingForStoreNow(db, chat))
        assertEquals("não conta erro", 0, requireNotNull(bindings.get(chat)).invalidStreak)

        // Dentro das 4h, "oi", "quero pedir" e número continuam funcionando normalmente.
        assertEquals(SendResult.Sent, say("oi"))
        assertTrue(fake.sent.last().second, "*1*  🍽️ Fazer pedido" in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("quero pedir"))
        assertTrue(fake.sent.last().second, "Feijoada completa" in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(1, pedido().montagem.carrinho.size)
        assertEquals(SendResult.Sent, say("cancelar"))

        // 3h59 depois da entrega (sessão vencida -> START): cortesia, figurinha e elogio continuam calados.
        now = entregueEm + 3 * 3_600_000L + 59 * 60_000L
        val antes3h59 = fake.sent.size
        assertNull("3h59: obrigado", say("obrigado", stepMs = 0L))
        assertNull("3h59: emoji", say("👍", stepMs = 1_000L))
        assertNull("3h59: figurinha", say("💟 Figurinha", mediaKind = MediaKind.STICKER, stepMs = 1_000L))
        assertNull("3h59: elogio", say("chegou certinho", stepMs = 1_000L))
        assertEquals(antes3h59, fake.sent.size)
        assertFalse(isWaitingForStoreNow(db, chat))

        // 4h01 depois da entrega: o agradecimento volta a abrir o menu.
        now = entregueEm + 4 * 3_600_000L + 60_000L
        assertEquals(SendResult.Sent, say("obrigado", stepMs = 0L))
        assertTrue(fake.sent.last().second, "*1*  🍽️ Fazer pedido" in fake.sent.last().second)
    }

    /** Reclamação vence sempre depois da entrega, e frase com "não", interrogação ou número não é silenciada como elogio. */
    @Test
    fun `complaints after delivery always reach the house and never get silenced as praise`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        val id = allOrders().single().order.id
        for (passo in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) {
            assertTrue("$passo", OrderStore(db).moveStatus(id, passo, now) is StatusChangeResult.Moved)
        }
        now += 30 * 60_000L

        for (queixa in listOf("chegou frio", "chegou errado", "faltou o refrigerante")) {
            assertHouseCalled(queixa)
            assertEquals(SendResult.Sent, say("0"))
            assertFalse(isWaitingForStoreNow(db, chat))
        }
        // Contraexemplos de elogio: "nao", "?" e número nunca ficam calados.
        // "Entregue" marcado por engano, emoji de quem não gostou e pedido novo ("quentinha" é também o nome do prato) também têm resposta.
        val precisamDeResposta = listOf(
            "nao tava bom", "chegou certinho?", "chegou 1", "estou aguardando", "aguardando", "nada bom", "😡", "👎", "chegou 👎", "uma quentinha", "boa noite pessoal",
            "uma quentinha, obrigada", "boa noite, quentinha, obrigada", "ok, uma quentinha", "ok, e o pedido", "valeu, e a entrega", "quentinha, valeu", "chegou :/",
        )
        for (naoElogio in precisamDeResposta) {
            assertEquals("não pode calar: $naoElogio", SendResult.Sent, say(naoElogio))
            assertEquals(SendResult.Sent, say("0"))
        }
    }

    /** Figurinha com carrinho cheio e "obrigado" com outro pedido aberto mantêm o comportamento de antes. */
    @Test
    fun `sticker with full cart and thanks with another open order keep previous behavior`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        assertEquals(SendResult.Sent, say("1"))
        val primeiroId = allOrders().single().order.id
        for (passo in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) {
            assertTrue("$passo", OrderStore(db).moveStatus(primeiroId, passo, now) is StatusChangeResult.Moved)
        }
        now += 30 * 60_000L

        // Montando pedido novo (carrinho cheio em PEDIDO e depois em MAIN_MENU): figurinha continua respondendo.
        reachCart()
        assertEquals(SendResult.Sent, say("💟 Figurinha", mediaKind = MediaKind.STICKER))
        assertTrue(fake.sent.last().second, TextosDaCasa.FIGURINHA in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("0"))
        assertEquals(SendResult.Sent, say("💟 Figurinha", mediaKind = MediaKind.STICKER))
        assertTrue(fake.sent.last().second, TextosDaCasa.FIGURINHA in fake.sent.last().second)

        // Fecha o pedido #2 (outro pedido aberto) e confirma: "obrigado" em MAIN_MENU e START continua sem resposta.
        assertEquals(SendResult.Sent, say("1"))
        repeat(8) {
            if (allOrders().size == 2) return@repeat
            val parte = pedido().parte
            assertEquals(SendResult.Sent, say(if (parte == Parte.ENDERECO) "Rua das Flores, 120" else "1"))
        }
        assertEquals(2, allOrders().size)
        assertEquals(SendResult.Sent, say("meu pedido"))
        assertNull("obrigado no menu com outro pedido aberto segue calado", say("obrigado"))
        now += 125 * 60_000L // sessão vence -> START, pedido #2 ainda aberto (< 12h)
        assertNull("obrigado em START com outro pedido aberto segue calado", say("obrigado", stepMs = 0L))
    }

    /** Casa fechada responde dúvida sem prazo junto do aviso de fechada uma vez, cala o segundo aviso e respeita MAX_DUVIDAS. */
    @Test
    fun `closed house answers question without eta alongside closed notice once and stops at max doubts`() = runBlocking<Unit> {
        seedCasaDaPraca(retiradaAtiva = true)
        RoomCasaRepository(db).fechar(soHoje = false, agora = java.time.Instant.ofEpochMilli(now))

        // Cliente cadastrado: 1ª dúvida traz resposta (sem prazo) + aviso de fechada.
        assertEquals(SendResult.Sent, say("vocês entregam no Centro?"))
        val primeira = fake.sent.last().second
        assertTrue(primeira, "Entregamos em Centro (R$ 5,00)." in primeira)
        assertTrue(primeira, "🕐 Estamos fechados agora." in primeira)
        assertFalse("sem prazo com a casa fechada: $primeira", "Leva de" in primeira || "min." in primeira)

        // 2ª dúvida: só a resposta, sem repetir aviso de fechada nem prazo de retirada.
        assertEquals(SendResult.Sent, say("onde fica?"))
        val segunda = fake.sent.last().second
        assertTrue(segunda, "Ficamos em Rua Central, 10." in segunda && "Dá para retirar na casa." in segunda)
        assertFalse(segunda, "🕐 Estamos fechados agora." in segunda || "min." in segunda)

        // Contraexemplo: saudação simples depois do aviso já enviado continua calada.
        assertNull("aviso de fechada não repete em saudação", say("oi"))

        // 3ª, 4ª e 5ª dúvidas respondem só a dúvida; 6ª bate no teto MAX_DUVIDAS e cala.
        for (pergunta in listOf("aceitam cartão?", "aceitam pix?", "qual a taxa?")) {
            assertEquals(pergunta, SendResult.Sent, say(pergunta))
            assertFalse(fake.sent.last().second, "🕐 Estamos fechados agora." in fake.sent.last().second)
        }
        assertNull("6ª dúvida passa do teto e silencia", say("aceitam dinheiro?"))

        // Cliente novo com casa fechada: 1ª dúvida traz resposta + aviso de fechada + pedido do nome; 2ª não repete o aviso.
        val nova = "wa:" + "d".repeat(64)
        assertEquals(SendResult.Sent, say("vocês entregam no Centro?", conversationId = nova, label = "Camila"))
        val novaPrimeira = fake.sent.last().second
        assertTrue(novaPrimeira, "Entregamos em Centro (R$ 5,00)." in novaPrimeira)
        assertTrue(novaPrimeira, "🕐 Estamos fechados agora." in novaPrimeira)
        assertTrue(novaPrimeira, novaPrimeira.endsWith("*Qual é o seu nome?*"))
        assertFalse(novaPrimeira, "Leva de" in novaPrimeira)

        assertEquals(SendResult.Sent, say("aceitam cartão?", conversationId = nova, label = "Camila"))
        val novaSegunda = fake.sent.last().second
        assertTrue(novaSegunda, "Aceitamos Pix, cartão e dinheiro." in novaSegunda)
        assertTrue(novaSegunda, novaSegunda.endsWith("*Qual é o seu nome?*"))
        assertFalse("não repete aviso de fechada na 2ª pergunta: $novaSegunda", "🕐 Estamos fechados agora." in novaSegunda)
    }

    /** "Que horas abre?" com a casa em pausa: o aviso já diz, e a linha do horário não sai duas vezes. */
    @Test
    fun `asking the hours while closed gets the closed notice only once`() = runBlocking<Unit> {
        seedCasaDaPraca()
        RoomCasaRepository(db).fechar(soHoje = false, agora = java.time.Instant.ofEpochMilli(now))
        assertEquals(SendResult.Sent, say("estão abertos? entregam no Centro?"))
        val resposta = fake.sent.last().second
        assertTrue(resposta, "Entregamos em Centro (R$ 5,00)." in resposta && "🕐 Estamos fechados agora." in resposta)
        assertFalse(resposta, "Agora não estamos recebendo pedidos." in resposta)
        assertEquals(resposta, resposta.lines().filter { it.isNotBlank() }.distinct(), resposta.lines().filter { it.isNotBlank() })
    }

    /** No menu, vaga de emprego e nota fiscal chamam a casa; perguntas de comida e "trabalham com cartão" seguem normais. */
    @Test
    fun `job and invoice messages at the menu call the house while food questions stay normal`() = runBlocking<Unit> {
        seedCasaDaPraca()
        assertEquals(SendResult.Sent, say("Oi"))
        assertHouseCalled("tem vaga de emprego?")
        val nova = "wa:" + "e".repeat(64)
        assertEquals(SendResult.Sent, say("Boa tarde, vocês têm vaga de motoboy?", conversationId = nova, label = "Rafa"))
        assertTrue("primeira mensagem de número novo já chega à casa", isWaitingForStoreNow(db, nova))
        assertFalse(fake.sent.last().second, "Feijoada completa" in fake.sent.last().second)

        assertEquals(SendResult.Sent, say("0"))
        assertHouseCalled("preciso de nota fiscal")

        // Contraexemplos: "tem vaga pra estacionar?", "tem feijoada?" e "vocês trabalham com cartão?" não chamam a casa.
        assertEquals(SendResult.Sent, say("0"))
        assertEquals(SendResult.Sent, say("tem vaga pra estacionar?"))
        assertFalse(isWaitingForStoreNow(db, chat))

        assertEquals(SendResult.Sent, say("0"))
        assertEquals(SendResult.Sent, say("tem feijoada?"))
        assertTrue(fake.sent.last().second, "Feijoada completa" in fake.sent.last().second)
        assertFalse(isWaitingForStoreNow(db, chat))

        assertEquals(SendResult.Sent, say("0"))
        assertEquals(SendResult.Sent, say("vocês trabalham com cartão?"))
        assertTrue(fake.sent.last().second, "Aceitamos " in fake.sent.last().second)
        assertFalse(isWaitingForStoreNow(db, chat))
    }

    /** Mensagem automática comprida ou com mais de 6 linhas citando "entrega" não puxa dúvida; pergunta de gente em várias linhas puxa. */
    @Test
    fun `long automated message mentioning delivery does not trigger faq while a person writing in several lines does`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val comprida = "Olá! Seja bem-vindo ao atendimento automático da Empresa Exemplo. Nosso atendimento funciona de segunda a sábado das 8h às 18h. Para saber sobre entrega, digite 1."
        assertTrue("precisa passar de 160 caracteres", comprida.length > 160)
        assertEquals(SendResult.Sent, say(comprida))
        assertFalse("mensagem comprida não puxa resposta de entrega", "Entregamos em" in fake.sent.last().second)

        val seteLinhas = "Menu\n\n*1*  Segunda via\n*2*  Planos\n*3*  Entrega\n*4*  Taxas\n*5*  Suporte\n*6*  Sair"
        assertEquals(SendResult.Sent, say(seteLinhas))
        assertFalse("7 linhas não puxam resposta de entrega", "Entregamos em" in fake.sent.last().second)

        // Contraexemplo: gente escreve em várias linhas e pula linha. Linha em branco não conta.
        assertEquals(SendResult.Sent, say("Olá!\n\nTudo bem?\n\nVocês entregam no Centro?\n\nObrigada"))
        assertTrue("pergunta de gente é respondida", "Entregamos em Centro" in fake.sent.last().second)
    }

    /** No endereço, pergunta comprida ou em muitas linhas não pode virar a rua. */
    @Test
    fun `a long question at the address step is answered and never saved as the street`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart()
        for (input in listOf("1", "1")) assertEquals(SendResult.Sent, say(input))
        assertEquals(Parte.ENDERECO, pedido().parte)
        assertEquals(SendResult.Sent, say("Oi\n\nMoça\n\nUma dúvida\n\nAntes de fechar\n\nEu queria saber\n\nSe puder\n\nVocês aceitam cartão?"))
        assertTrue(fake.sent.last().second, "Aceitamos " in fake.sent.last().second)
        assertEquals(Parte.ENDERECO, pedido().parte)
    }

    /** Casa fechada: vaga e nota fiscal chegam à casa do mesmo jeito. */
    @Test
    fun `job and invoice messages reach the house even while closed`() = runBlocking<Unit> {
        seedCasaDaPraca()
        RoomCasaRepository(db).fechar(soHoje = false, agora = java.time.Instant.ofEpochMilli(now))
        assertHouseCalled("preciso de nota fiscal")
    }

    /** Endereço digitado com emoji 📍 (já tratado como TEXT pelo parser) grava o texto inteiro com emoji e sem pino falso. */
    @Test
    fun `typed address with location emoji records full street and keeps hasLocationPin false`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachCart()
        for (input in listOf("1", "1", "📍 Rua das Flores, 120", "1", "1", "1")) {
            assertEquals("passo '$input'", SendResult.Sent, say(input))
        }
        val order = allOrders().single().order
        assertEquals("📍 Rua das Flores, 120", order.deliveryAddress)
        assertFalse(order.hasLocationPin)
    }

    /** Pino depois de confirmar com dois pedidos abertos marca só o mais novo; em pedido entregue ou retirada não marca. */
    @Test
    fun `location pin after confirming marks only newest open delivery order and never pickup or delivered`() = runBlocking<Unit> {
        seedCasaDaPraca(retiradaAtiva = true)
        val store = OrderStore(db)
        // Torna cliente conhecido com um pedido já entregue, para poder ter dois pedidos abertos ao mesmo tempo.
        reachCart()
        for (input in listOf("1", "1", "1", "Rua A, 10", "1", "1", "1")) assertEquals(SendResult.Sent, say(input))
        val entregue = allOrders().single().order
        assertTrue(store.moveStatus(entregue.id, OrderStatus.ACCEPTED, now + 1_000L) is StatusChangeResult.Moved)
        assertTrue(store.moveStatus(entregue.id, OrderStatus.OUT_FOR_DELIVERY, now + 2_000L) is StatusChangeResult.Moved)
        assertTrue(store.moveStatus(entregue.id, OrderStatus.DELIVERED, now + 3_000L) is StatusChangeResult.Moved)

        // Dois pedidos de entrega abertos (#2 mais antigo, #3 mais novo): pino marca só o mais novo (#3, o citado na resposta).
        assertEquals(SendResult.Sent, say("0"))
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("1"))
        // 1 Fechar -> Igual? -> 1 Sim -> Resumo -> 1 Confirmar
        for (input in listOf("1", "1", "1")) assertEquals("p2 '$input'", SendResult.Sent, say(input))
        val p2 = allOrders().first { it.order.orderNumber == 2 }.order
        assertFalse(p2.hasLocationPin)

        assertEquals(SendResult.Sent, say("0"))
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("1"))
        for (input in listOf("1", "1", "1")) assertEquals("p3 '$input'", SendResult.Sent, say(input))
        val p3 = allOrders().first { it.order.orderNumber == 3 }.order
        assertFalse(p3.hasLocationPin)

        assertEquals(SendResult.Sent, say("📍 Localização", mediaKind = MediaKind.LOCATION))
        assertTrue(fake.sent.last().second, "#3" in fake.sent.last().second)
        assertFalse("o mais antigo não pode ser marcado", requireNotNull(store.order(p2.id)).order.hasLocationPin)
        assertTrue("o mais novo citado na resposta recebe o pino", requireNotNull(store.order(p3.id)).order.hasLocationPin)

        // Contraexemplo 1: pedido mais novo de RETIRADA não marca hasLocationPin.
        assertEquals(SendResult.Sent, say("0"))
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("1"))
        // 1 Fechar -> Igual? -> 2 Mudar entrega (mantém Pix) -> 2 Retirar no local -> Resumo -> 1 Confirmar
        for (input in listOf("1", "2", "2", "1")) assertEquals("ret '$input'", SendResult.Sent, say(input))
        val retirada = allOrders().first { it.order.orderNumber == 4 }.order
        assertEquals(Recebimento.RETIRADA, retirada.recebimento)
        assertEquals(SendResult.Sent, say("📍 Localização", mediaKind = MediaKind.LOCATION))
        assertFalse(requireNotNull(store.order(retirada.id)).order.hasLocationPin)

        // Contraexemplo 2: pedido de entrega já entregue não é marcado quando o cliente manda pino depois.
        seedClient(otherChat, "c-ana", "Ana")
        reachCart(conversationId = otherChat, label = "Ana")
        for (input in listOf("1", "1", "1", "Rua B, 20", "1", "1", "1")) {
            assertEquals("ana '$input'", SendResult.Sent, say(input, conversationId = otherChat, label = "Ana"))
        }
        val entregueAna = allOrders().first { it.order.clientId == "c-ana" }.order
        assertTrue(store.moveStatus(entregueAna.id, OrderStatus.ACCEPTED, now + 1_000L) is StatusChangeResult.Moved)
        assertTrue(store.moveStatus(entregueAna.id, OrderStatus.OUT_FOR_DELIVERY, now + 2_000L) is StatusChangeResult.Moved)
        assertTrue(store.moveStatus(entregueAna.id, OrderStatus.DELIVERED, now + 3_000L) is StatusChangeResult.Moved)
        assertEquals(SendResult.Sent, say("📍 Localização", conversationId = otherChat, label = "Ana", mediaKind = MediaKind.LOCATION))
        assertFalse(requireNotNull(store.order(entregueAna.id)).order.hasLocationPin)
    }

    /** Pino no resumo volta a CONFERE_ENDERECO e um "1" velho no mesmo lote não confirma o endereço sozinho. */
    @Test
    fun `location pin at summary returns to address confirmation and stale 1 in same batch never confirms`() = runBlocking<Unit> {
        seedCasaDaPraca()
        reachSummary()
        val pedidosAntes = allOrders().size
        now += 3_000L
        val loc = event("📍 Localização", id = "stale-loc", time = now - 300L, mediaKind = MediaKind.LOCATION)
        val staleOne = event("1", id = "stale-one", time = now)
        assertEquals(SendResult.Sent, processor().process(batch(loc, staleOne)))

        assertEquals("o 1 velho não pode confirmar o endereço nem gravar pedido", Parte.CONFERE_ENDERECO, pedido().parte)
        assertTrue(pedido().temLocalizacao)
        assertEquals(pedidosAntes, allOrders().size)
        assertTrue(fake.sent.last().second, "Confira o endereço" in fake.sent.last().second)

        // Depois de lida a pergunta, "1" confirma o endereço e volta ao resumo mantendo o pagamento escolhido.
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(Parte.RESUMO, pedido().parte)
        assertTrue(pedido().temLocalizacao)
    }

    /** Dois balões de endereço: exatos 200 caracteres são aceitos e 201 são recusados sem guardar pedaço cortado (nos dois caminhos). */
    @Test
    fun `two-balloon address accepts exact 200 chars and refuses 201 without keeping truncated text`() = runBlocking<Unit> {
        seedCasaDaPraca()

        // Caminho 1 (2-bis): primeiro balão aceito vai para CONFERE_ENDERECO, segundo chega na fila.
        reachCart()
        for (input in listOf("1", "1")) assertEquals(SendResult.Sent, say(input))
        assertEquals(Parte.ENDERECO, pedido().parte)
        val rua100 = "Rua " + "a".repeat(96)
        val comp98 = "b".repeat(98) // 100 + ", " (2) + 98 = 200 exatos
        baloes(rua100, comp98)
        assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
        assertEquals(MAX_TEXTO, pedido().endereco?.length)
        assertEquals("$rua100, $comp98", pedido().endereco)
        assertEquals(SendResult.Sent, say("cancelar"))

        reachCart()
        for (input in listOf("1", "1")) assertEquals(SendResult.Sent, say(input))
        val comp99 = "b".repeat(99) // 100 + ", " (2) + 99 = 201 (passa de 200)
        baloes(rua100, comp99)
        assertEquals(Parte.ENDERECO, pedido().parte)
        assertNull("não pode manter o pedaço cortado guardado", pedido().endereco)
        assertTrue(fake.sent.last().second, "Ficou longo demais. Escreva em até 200 letras." in fake.sent.last().second)
        assertEquals(SendResult.Sent, say("cancelar"))

        // Caminho 2 (2-ter): primeiro balão curto fica em balao (Parte.ENDERECO), segundo completa na fila.
        reachCart()
        for (input in listOf("1", "1")) assertEquals(SendResult.Sent, say(input))
        val curto = "Av 7" // 4 chars
        val resto194 = "c".repeat(194) // 4 + ", " (2) + 194 = 200 exatos
        baloes(curto, resto194)
        assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
        assertEquals(MAX_TEXTO, pedido().endereco?.length)
        assertEquals(SendResult.Sent, say("cancelar"))

        reachCart()
        for (input in listOf("1", "1")) assertEquals(SendResult.Sent, say(input))
        val resto195 = "c".repeat(195) // 4 + ", " (2) + 195 = 201
        baloes(curto, resto195)
        assertEquals(Parte.ENDERECO, pedido().parte)
        assertNull("não pode manter o pedaço cortado guardado", pedido().endereco)
        assertTrue(fake.sent.last().second, "Ficou longo demais. Escreva em até 200 letras." in fake.sent.last().second)
    }

    /**
     * Item 1: pergunta repetida igual com a original já enviada (SENT) mantém o screenOutboxId da original,
     * então resposta após 2 s da original avança mesmo com a cópia pendente e cancela a cópia.
     * Contraexemplos: CONFERE_ENDERECO, RESUMO, Tela.IDADE e tela mudada (opção acabou) continuam segurando.
     */
    @Test
    fun `fast answer after original question advances while copy is pending and strict steps still wait`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val unavailable = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String) = SendResult.Unavailable("Notificação indisponível")
        }

        // Bairro: "1" 1 s depois repete (cópia fica PENDING, mas original SENT continua como screenOutboxId).
        reachCart()
        assertEquals(SendResult.Sent, say("1")) // Fechar -> Parte.BAIRRO
        assertEquals(Parte.BAIRRO, pedido().parte)
        val bairroOrigId = requireNotNull(RoomOrderSessionStore(db).load(chat)?.state?.screenOutboxId)
        assertEquals("SENT", db.dao().outboxMessage(bairroOrigId)?.state)
        val sentAntes = fake.sent.size

        now += 1_000L
        val copiaBairroEv = event("1", id = "fast-bairro-1s", time = now)
        assertTrue(processor(adapter = unavailable).process(batch(copiaBairroEv)) is SendResult.Unavailable)
        assertEquals(Parte.BAIRRO, pedido().parte)
        assertEquals("original já enviada continua valendo", bairroOrigId, RoomOrderSessionStore(db).load(chat)?.state?.screenOutboxId)
        assertEquals("PENDING", db.dao().outboxMessage("reply:fast-bairro-1s")?.state)

        // "1" 3 s depois da original (com a cópia ainda PENDING): avança para ENDERECO e cancela a cópia.
        now += 2_000L
        val avancaBairroEv = event("1", id = "fast-bairro-3s", time = now)
        assertEquals(SendResult.Sent, processor().process(batch(avancaBairroEv)))
        assertEquals("avançou para o endereço", Parte.ENDERECO, pedido().parte)
        assertEquals("cópia antiga cancelada", "CANCELLED", db.dao().outboxMessage("reply:fast-bairro-1s")?.state)
        assertEquals("só saiu a pergunta nova, nunca a cópia antiga", sentAntes + 1, fake.sent.size)
        assertFalse("não reenviou a lista de bairros", "Qual é o seu bairro?" in fake.sent.last().second)

        // Contraexemplo 1: CONFERE_ENDERECO não avança com a cópia pendente.
        assertEquals(SendResult.Sent, say("Rua das Acácias, 45"))
        assertEquals(Parte.CONFERE_ENDERECO, pedido().parte)
        val confOrigId = requireNotNull(RoomOrderSessionStore(db).load(chat)?.state?.screenOutboxId)
        now += 1_000L
        assertTrue(processor(adapter = unavailable).process(batch(event("1", id = "fast-conf-1s", time = now))) is SendResult.Unavailable)
        assertEquals("reply:fast-conf-1s", RoomOrderSessionStore(db).load(chat)?.state?.screenOutboxId)
        assertTrue(confOrigId != "reply:fast-conf-1s")
        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("1", id = "fast-conf-3s", time = now))))
        assertEquals("CONFERE_ENDERECO não pode avançar com cópia pendente", Parte.CONFERE_ENDERECO, pedido().parte)
        assertEquals("SENT", db.dao().outboxMessage("reply:fast-conf-1s")?.state)

        // Contraexemplo 2: RESUMO não confirma com a cópia pendente.
        assertEquals(SendResult.Sent, say("1")) // Confere -> Pagamento
        assertEquals(SendResult.Sent, say("1")) // Pix -> Resumo
        assertEquals(Parte.RESUMO, pedido().parte)
        now += 1_000L
        assertTrue(processor(adapter = unavailable).process(batch(event("1", id = "fast-res-1s", time = now))) is SendResult.Unavailable)
        assertEquals("reply:fast-res-1s", RoomOrderSessionStore(db).load(chat)?.state?.screenOutboxId)
        assertTrue(allOrders().isEmpty())
        now += 2_000L
        assertEquals(SendResult.Sent, processor().process(batch(event("1", id = "fast-res-3s", time = now))))
        assertEquals("RESUMO não pode gravar pedido com cópia pendente", Parte.RESUMO, pedido().parte)
        assertTrue(allOrders().isEmpty())

        // Contraexemplo 3: Tela.IDADE não responde com a cópia pendente.
        assertEquals(
            ResultadoDaMudanca.Gravada,
            RoomCasaRepository(db).mudar { c, t ->
                c.copy(itens = listOf(Item(id = "cerveja", categoriaId = "pratos", nome = "Cerveja lata", precoCents = 600L, alcool = true))) to t
            },
        )
        seedClient(otherChat, "c-pedro", "Pedro")
        assertEquals(SendResult.Sent, say("Oi", otherChat, "Pedro"))
        assertEquals(SendResult.Sent, say("1", otherChat, "Pedro"))
        assertEquals(SendResult.Sent, say("1", otherChat, "Pedro"))
        assertEquals(com.barberflow.app.cardapio.Tela.IDADE, RoomOrderSessionStore(db).load(otherChat)?.state?.pedido?.montagem?.tela)
        now += 1_000L
        assertTrue(
            processor(adapter = unavailable).process(
                batch(event("1", id = "fast-idade-1s", time = now), conversationId = otherChat, label = "Pedro"),
            ) is SendResult.Unavailable,
        )
        assertEquals("reply:fast-idade-1s", RoomOrderSessionStore(db).load(otherChat)?.state?.screenOutboxId)
        now += 2_000L
        assertEquals(
            SendResult.Sent,
            processor().process(batch(event("1", id = "fast-idade-3s", time = now), conversationId = otherChat, label = "Pedro")),
        )
        assertNull("IDADE não pode ser respondida com cópia pendente", RoomOrderSessionStore(db).load(otherChat)?.state?.pedido?.montagem?.maiorDeIdade)
        assertEquals(com.barberflow.app.cardapio.Tela.IDADE, RoomOrderSessionStore(db).load(otherChat)?.state?.pedido?.montagem?.tela)

        // Contraexemplo 4: tela mudada (opção acabou entre a original e a repetição) não avança com a cópia pendente.
        assertEquals(
            ResultadoDaMudanca.Gravada,
            RoomCasaRepository(db).mudar { c, t ->
                c.copy(
                    itens = listOf(
                        Item(id = "feijoada", categoriaId = "pratos", nome = "Feijoada completa", precoCents = 3_500L, ordem = 0),
                        Item(id = "parmegiana", categoriaId = "pratos", nome = "Parmegiana de frango", precoCents = 3_200L, ordem = 1),
                    ),
                ) to t
            },
        )
        val chatMudou = "wa:" + "c".repeat(64)
        seedClient(chatMudou, "c-paula", "Paula")
        assertEquals(SendResult.Sent, say("Oi", chatMudou, "Paula"))
        assertEquals(SendResult.Sent, say("1", chatMudou, "Paula"))
        // Item 1 acaba antes da repetição: a opção 1 passa a ser outro prato.
        assertEquals(
            ResultadoDaMudanca.Gravada,
            RoomCasaRepository(db).mudar { c, t ->
                c.copy(itens = c.itens.map { if (it.id == "feijoada") it.copy(ativo = false) else it }) to t
            },
        )
        now += 1_000L
        assertTrue(
            processor(adapter = unavailable).process(
                batch(event("1", id = "fast-mudou-1s", time = now), conversationId = chatMudou, label = "Paula"),
            ) is SendResult.Unavailable,
        )
        assertEquals("lista refeita passa a ser o screenOutboxId", "reply:fast-mudou-1s", RoomOrderSessionStore(db).load(chatMudou)?.state?.screenOutboxId)
        now += 2_000L
        assertEquals(
            SendResult.Sent,
            processor().process(batch(event("1", id = "fast-mudou-3s", time = now), conversationId = chatMudou, label = "Paula")),
        )
        assertTrue("não pode escolher o prato novo antes da lista refeita sair", RoomOrderSessionStore(db).load(chatMudou)?.state?.pedido?.montagem?.carrinho?.isEmpty() == true)
        assertEquals("SENT", db.dao().outboxMessage("reply:fast-mudou-1s")?.state)
    }

    /**
     * Item 2: três erros, "0", dois erros -> o segundo recebe DESISTI (não silêncio), a dona é avisada uma vez,
     * a mensagem seguinte fica em silêncio, outro "0" volta ao robô e reentrega do mesmo lote não duplica.
     * Contraexemplo: resposta certa no último erro segue normal.
     */
    @Test
    fun `second error after returning with zero sends DESISTI instead of silence and valid answer still proceeds`() = runBlocking<Unit> {
        seedCasaDaPraca()
        assertEquals(SendResult.Sent, say("Oi"))
        for (erro in listOf("77", "78", "79")) assertEquals(erro, SendResult.Sent, say(erro))
        assertEquals(TextosDaCasa.DESISTI, fake.sent.last().second)
        assertTrue(isWaitingForStoreNow(db, chat))

        // Volta com "0": streak vai para LOOP_BREAKER_LIMIT - 2 (= 1) e invalidCount para 0.
        assertEquals(SendResult.Sent, say("0"))
        assertFalse(isWaitingForStoreNow(db, chat))
        assertEquals(1, requireNotNull(bindings.get(chat)).invalidStreak)

        // Dois erros: no segundo, recebe DESISTI pelo caminho de HANDOFF (nunca silêncio).
        avisos.clear()
        assertEquals(SendResult.Sent, say("88"))
        assertFalse(isWaitingForStoreNow(db, chat))
        now += 3_000L
        val segundoErro = event("89", id = "ultimo-erro-desisti", time = now)
        assertEquals("segundo erro deve enviar DESISTI", SendResult.Sent, processor().process(batch(segundoErro)))
        assertEquals(TextosDaCasa.DESISTI, fake.sent.last().second)
        assertTrue(isWaitingForStoreNow(db, chat))
        assertFalse("não pode pausar calado", requireNotNull(bindings.get(chat)).paused)
        assertEquals("streak não zera ao desistir", 2, requireNotNull(bindings.get(chat)).invalidStreak)
        assertEquals("dona avisada uma única vez", 1, avisos.filterIsInstance<OwnerNotice.StoreRequested>().size)
        assertTrue("sem pausa silenciosa de LOOP", avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().none { it.motivo == AttentionReason.LOOP })

        // Reprocessar o mesmo lote não manda outra resposta nem outro aviso.
        val enviadasAntes = fake.sent.size
        assertNull(processor().process(batch(segundoErro)))
        assertEquals(enviadasAntes, fake.sent.size)
        assertEquals(1, avisos.filterIsInstance<OwnerNotice.StoreRequested>().size)

        // Mensagem seguinte fica em silêncio e outro "0" traz o robô de volta.
        assertNull(say("tem alguém aí?"))
        assertEquals(enviadasAntes, fake.sent.size)
        assertEquals(SendResult.Sent, say("0"))
        assertFalse(isWaitingForStoreNow(db, chat))
        assertTrue(fake.sent.last().second, "*1*  🍽️ Fazer pedido" in fake.sent.last().second)

        // Contraexemplo: três erros, "0", um erro e uma resposta certa (no último erro) -> segue normal e zera streak.
        seedClient(otherChat, "c-bruno", "Bruno")
        assertEquals(SendResult.Sent, say("Oi", otherChat, "Bruno"))
        for (erro in listOf("77", "78", "79")) assertEquals(erro, SendResult.Sent, say(erro, otherChat, "Bruno"))
        assertEquals(SendResult.Sent, say("0", otherChat, "Bruno"))
        assertEquals(SendResult.Sent, say("88", otherChat, "Bruno"))
        assertEquals(2, requireNotNull(bindings.get(otherChat)).invalidStreak)
        assertEquals(SendResult.Sent, say("1", otherChat, "Bruno"))
        assertFalse(isWaitingForStoreNow(db, otherChat))
        assertTrue(fake.sent.last().second, "Feijoada completa" in fake.sent.last().second)
        assertEquals(0, requireNotNull(bindings.get(otherChat)).invalidStreak)
    }

    /**
     * Item 4: retirada no Pix e entrega em dinheiro abertos -> comprovante e localização no mesmo lote marcam a entrega.
     * Contraexemplos: só retirada aberta (nada marcado) e um só de entrega aberto (marcado como hoje).
     */
    @Test
    fun `pix receipt and location in same batch mark open delivery order when receipt order is pickup`() = runBlocking<Unit> {
        seedCasaDaPraca(retiradaAtiva = true)
        val store = OrderStore(db)

        // Torna Lucas cliente conhecido (1 pedido entregue) para poder ter dois pedidos abertos.
        reachCart()
        for (input in listOf("1", "1", "1", "Rua das Palmeiras, 30", "1", "3", "1")) {
            assertEquals("p1 '$input'", SendResult.Sent, say(input))
        }
        val primeiro = allOrders().single().order
        assertTrue(store.moveStatus(primeiro.id, OrderStatus.ACCEPTED, now + 1_000L) is StatusChangeResult.Moved)
        assertTrue(store.moveStatus(primeiro.id, OrderStatus.OUT_FOR_DELIVERY, now + 2_000L) is StatusChangeResult.Moved)
        assertTrue(store.moveStatus(primeiro.id, OrderStatus.DELIVERED, now + 3_000L) is StatusChangeResult.Moved)

        // Pedido #2 aberto: ENTREGA em dinheiro (igual ao habitual do #1).
        assertEquals(SendResult.Sent, say("0"))
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("1"))
        for (input in listOf("1", "1", "1")) assertEquals("p2 '$input'", SendResult.Sent, say(input))
        val entregaDinheiro = allOrders().first { it.order.orderNumber == 2 }.order
        assertEquals(Recebimento.ENTREGA, entregaDinheiro.recebimento)
        assertEquals(com.barberflow.app.adega.domain.PaymentMethod.CASH, entregaDinheiro.paymentMethod)
        assertFalse(entregaDinheiro.hasLocationPin)

        // Pedido #3 aberto: RETIRADA no Pix (muda entrega para retirada e pagamento para Pix).
        assertEquals(SendResult.Sent, say("0"))
        assertEquals(SendResult.Sent, say("1"))
        assertEquals(SendResult.Sent, say("1"))
        for (input in listOf("1", "2", "2", "4", "2", "1", "1")) assertEquals("p3 '$input'", SendResult.Sent, say(input))
        val retiradaPix = allOrders().first { it.order.orderNumber == 3 }.order
        assertEquals(Recebimento.RETIRADA, retiradaPix.recebimento)
        assertEquals(com.barberflow.app.adega.domain.PaymentMethod.PIX, retiradaPix.paymentMethod)
        assertFalse(retiradaPix.hasLocationPin)

        // Comprovante Pix + localização no mesmo lote: marca a entrega aberta mais nova (#2), nunca a retirada (#3).
        avisos.clear()
        now += 60_000L
        processor().process(
            batch(
                event("📷 Foto", id = "pino2-pix", time = now - 300L, mediaKind = MediaKind.IMAGE),
                event("📍 Localização", id = "pino2-loc", time = now, mediaKind = MediaKind.LOCATION),
            ),
        )
        assertTrue("entrega aberta deve receber o pino", requireNotNull(store.order(entregaDinheiro.id)).order.hasLocationPin)
        assertFalse("retirada nunca recebe pino", requireNotNull(store.order(retiradaPix.id)).order.hasLocationPin)
        assertTrue("comprovante Pix continua avisado", avisos.any { it is OwnerNotice.PrecisaOlhar && it.motivo == AttentionReason.PIX_RECEIPT })

        // Contraexemplo 1: só retirada no Pix aberta -> nada marcado.
        seedClient(otherChat, "c-carla", "Carla")
        reachCart(otherChat, "Carla")
        for (input in listOf("1", "2", "1", "1")) assertEquals("carla '$input'", SendResult.Sent, say(input, otherChat, "Carla"))
        val soRetirada = allOrders().first { it.order.clientId == "c-carla" }.order
        assertEquals(Recebimento.RETIRADA, soRetirada.recebimento)
        now += 60_000L
        processor().process(
            batch(
                event("📷 Foto", id = "carla-pix", time = now - 300L, mediaKind = MediaKind.IMAGE),
                event("📍 Localização", id = "carla-loc", time = now, mediaKind = MediaKind.LOCATION),
                conversationId = otherChat,
                label = "Carla",
            ),
        )
        assertFalse("só retirada aberta não marca pino", requireNotNull(store.order(soRetirada.id)).order.hasLocationPin)

        // Contraexemplo 2: um só pedido de entrega no Pix aberto -> marca ele como hoje.
        val terceira = "wa:" + "f".repeat(64)
        seedClient(terceira, "c-diego", "Diego")
        reachCart(terceira, "Diego")
        for (input in listOf("1", "1", "1", "Rua das Laranjeiras, 88", "1", "1", "1")) {
            assertEquals("diego '$input'", SendResult.Sent, say(input, terceira, "Diego"))
        }
        val soEntrega = allOrders().first { it.order.clientId == "c-diego" }.order
        assertEquals(Recebimento.ENTREGA, soEntrega.recebimento)
        now += 60_000L
        processor().process(
            batch(
                event("📷 Foto", id = "diego-pix", time = now - 300L, mediaKind = MediaKind.IMAGE),
                event("📍 Localização", id = "diego-loc", time = now, mediaKind = MediaKind.LOCATION),
                conversationId = terceira,
                label = "Diego",
            ),
        )
        assertTrue("um só pedido de entrega continua marcado", requireNotNull(store.order(soEntrega.id)).order.hasLocationPin)
    }

    /** Casa fechada, "oi" e logo "tô com intoxicação": a casa é chamada, e o "0" depois não apaga o recado que ela pode não ter lido. */
    @Test
    fun `being sick right after the greeting calls the house open or closed`() = runBlocking<Unit> {
        var n = 0
        suspend fun doisBaloes(id: String, segundo: String) {
            now += 3_000L; avisos.clear(); n++
            processor().process(batch(event("oi", id = "$n-a", time = now - 300L), event(segundo, id = "$n-b", time = now), conversationId = id, label = "Contato"))
            assertEquals("$n $segundo", TextosDaCasa.PASSOU_MAL, fake.sent.last().second); assertEquals(1, avisos.filterIsInstance<OwnerNotice.StoreRequested>().size)
        }
        seedAdegaCatalogNoBanco(); doisBaloes(chat, "tô com intoxicação")
        say("0"); assertTrue(avisos.filterIsInstance<OwnerNotice.PrecisaOlhar>().any { it.motivo == AttentionReason.HUMAN })
        seedClient(otherChat, "c-maria", "Maria"); seedCasaDaPraca(); doisBaloes(otherChat, "vomitei")
        doisBaloes("wa:" + "c".repeat(64), "quebrei o dente")
    }

    private suspend fun entregueHa(minutos: Long) {
        val feito = allOrders().single().order
        for (passo in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) assertTrue("$passo", OrderStore(db).moveStatus(feito.id, passo, now) is StatusChangeResult.Moved)
        now += minutos * 60_000L
    }

    /** O segundo balão decide como decidiria sozinho, também com o pedido já entregue ou cancelado: atrás do "oi", ele sumia no menu. */
    @Test
    fun `second balloon about a delivered or cancelled order reaches the house`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary(); say("1"); entregueHa(10); var n = 0; val erros = mutableListOf<String>()
        suspend fun oiE(fala: String): Boolean {
            now += 5_000L; avisos.clear(); n++
            processor().process(batch(event("oi", id = "dois-$n-a", time = now - 300L), event(fala, id = "dois-$n-b", time = now)))
            val chamou = avisos.any { it is OwnerNotice.StoreRequested }; if (chamou != isWaitingForStoreNow(db, chat)) erros += "$fala: avisou=$chamou e a espera não concorda"
            if (chamou) say("0"); return chamou
        }
        suspend fun confere(quando: String, casa: Boolean, vararg falas: String) { for (fala in falas) if (oiE(fala) != casa) erros += "$quando, $fala: a casa ${if (casa) "não " else ""}foi chamada | ${fake.sent.last().second.take(120)}" }
        confere("entregue há 10 min", true, "não mandaram o talher", "o rapaz deixou no vizinho", "ele levou meu troco")
        confere("entregue há 10 min", false, "quero uma marmita", "aceita cartão?", "obrigada")
        now += 5 * 3_600_000L; confere("entregue há 5 h", false, "não mandaram o talher"); if ("*1*  Fazer pedido" !in fake.sent.last().second) erros += "sem o menu: ${fake.sent.last().second.take(200)}"
        // Quem já pediu ouve "igual à última vez?", e o caminho até o resumo é mais curto.
        reachCart(); repeat(4) { if (pedido().parte != Parte.RESUMO) say("1") }; assertEquals(Parte.RESUMO, pedido().parte); say("1")
        assertEquals(2, allOrders().size); val outro = allOrders().maxBy { it.order.orderNumber }.order
        assertTrue(OrderStore(db).moveStatus(outro.id, OrderStatus.CANCELLED, now) is StatusChangeResult.Moved); now += 60_000L
        confere("cancelado há 1 min", true, "por que cancelaram meu pedido"); now += 3 * 3_600_000L; confere("cancelado há 3 h", false, "o rapaz deixou no vizinho")
        assertEquals(emptyList<String>(), erros)
    }

    /** "Sem cebola" e logo "já paguei": o segundo não completa o recado, a rua nem a resposta, e quem cancela não some atrás da pergunta. */
    @Test
    fun `paying and cancelling in the second balloon never disappear nor go to the kitchen`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val ateARua = listOf("Oi", "1", "1", "1", "1"); val ateAConferencia = ateARua + "Rua das Flores, 120"; val erros = mutableListOf<String>(); var n = 0
        for (fala in listOf("já paguei", "cancela porque já paguei", "o pedido 12 veio errado", "cancela tudo por favor, mudei de ideia")) for ((onde, passos, primeiro) in listOf(
            Triple("endereço", ateARua, "Rua das Flores, 120"), Triple("pagamento", ateAConferencia, "1"), Triple("resumo", ateAConferencia + "1", "1"), Triple("observação", ateAConferencia + "1" + "1" + "2", "sem cebola"),
        )) {
            val id = "wa:" + (++n).toString().padStart(64, 'e'); seedClient(id, "p-$n", "Lia")
            for (p in passos) say(p, conversationId = id, label = "Lia")
            avisos.clear(); now += 3_000L; val saiu = fake.sent.size
            processor().process(batch(event(primeiro, id = "p$n-a", time = now - 300L), event(fala, id = "p$n-b", time = now), conversationId = id, label = "Lia"))
            val pedido = requireNotNull(RoomOrderSessionStore(db).load(id)).state.pedido; val casa = isWaitingForStoreNow(db, id); val lido = fake.sent.drop(saiu).joinToString("|") { it.second }
            val sozinha = fala.startsWith("cancela porque") || "12" in fala
            if ((sozinha && !casa) || fala in pedido.observacao || fala in pedido.endereco.orEmpty() || lido.isEmpty()) erros += "$onde, $fala: casa=$casa obs=${pedido.observacao} rua=${pedido.endereco} | ${lido.take(200)}"
        }
        assertEquals(emptyList<String>(), erros)
    }

    /** O segundo balão chega com a pergunta ainda na fila: quem passou mal nunca some, com ou sem dia, e o recado do primeiro fica no pedido, junto do que ele contou. */
    @Test
    fun `being sick in the second balloon calls the house while the question is still in the queue`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val ateAConferencia = listOf("Oi", "1", "1", "1", "1", "Rua das Flores, 120"); val erros = mutableListOf<String>(); var n = 0
        for (grave in listOf("a marmita de ontem me fez mal, amanhã passo aí", "a marmita de ontem me fez mal", "passei muito mal", "passei muito mal, amanhã vou no médico", "a feijoada me deu dor de barriga, manda 1 canja"))
            for ((onde, passos, primeiro) in listOf(
                Triple("pagamento", ateAConferencia, "1"), Triple("resumo", ateAConferencia + "1", "1"),
                Triple("pergunta da observação", ateAConferencia + "1" + "1", "2"), Triple("observação", ateAConferencia + "1" + "1" + "2", "sem cebola"),
            )) {
                n++; val id = "wa:" + n.toString().padStart(64, '0'); seedClient(id, "c-$n", "Bia"); now += 60_000L
                for (p in passos) assertEquals("$onde: passo '$p'", SendResult.Sent, say(p, id, "Bia"))
                avisos.clear(); now += 3_000L
                processor().process(batch(event(primeiro, id = "$n-a", time = now - 300L), event(grave, id = "$n-b", time = now), conversationId = id, label = "Bia"))
                val pedido = requireNotNull(RoomOrderSessionStore(db).load(id)).state.pedido
                val certo = fake.sent.last().second.endsWith(TextosDaCasa.PASSOU_MAL) && isWaitingForStoreNow(db, id) && avisos.count { it is OwnerNotice.StoreRequested } == 1 &&
                    pedido.montagem.carrinho.size == 1 && pedido.observacao == (if (primeiro == "sem cebola") "sem cebola; $grave" else grave)
                if (!certo) erros += "$onde, $grave: ${fake.sent.last().second.take(60)} | espera=${isWaitingForStoreNow(db, id)} | recado=${pedido.observacao}"
            }
        assertEquals(emptyList<String>(), erros)
    }

    // ---- "Repetir o último"

    /** Um pedido já entregue, e o cliente volta três dias depois. */
    private suspend fun jaPediuFeijoada() {
        reachSummary(); assertEquals(SendResult.Sent, say("1")); val feito = allOrders().single().order
        for (passo in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) assertTrue("$passo", OrderStore(db).moveStatus(feito.id, passo, now) is StatusChangeResult.Moved)
        now += 3 * 86_400_000L
    }
    private val semSinal = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String) = SendResult.Unavailable("Notificação indisponível")
    }
    private val comAComida = "🔁 *Igual à última vez?*\n\n*1x Feijoada completa*\n\n📍 Entregar: Rua das Flores, 120, portão azul, Centro · R$ 5,00\n💳 Pagar: Pix\n\n*1*  Sim\n*2*  Mudar entrega\n*3*  Mudar pagamento\n*4*  Mudar o pedido\n\n*0*  Menu principal"

    @Test
    fun `repeating from a menu of one hour ago says the food and the question sent again still does`() = runBlocking<Unit> {
        seedCasaDaPraca(); jaPediuFeijoada()
        assertEquals(SendResult.Sent, say("oi")); assertEquals(SendResult.Sent, say("2", stepMs = 3_600_000L)); assertEquals(comAComida, fake.sent.last().second)
        // A pergunta não saiu: vai a mesma quando ele escreve de novo, e refeita se a fila foi cancelada. O "1" que não a leu não vale.
        for (some in listOf(false, true)) {
            assertEquals(SendResult.Sent, say("0")); now += 3_000L
            assertTrue(processor(adapter = semSinal).process(batch(event("2", time = now))) is SendResult.Unavailable)
            if (some) db.dao().cancelPendingOutbox(chat)
            assertEquals(SendResult.Sent, say("1")); assertEquals("cancelada: $some", comAComida, fake.sent.last().second); assertEquals(Parte.IGUAL, pedido().parte)
        }
        assertEquals(SendResult.Sent, say("1")); assertEquals(Parte.RESUMO, pedido().parte)
    }

    private val menuDoLucas = "*1*  🍽️ Fazer pedido\n*2*  🔁 Repetir o último\n*3*  📦 Meu pedido\n*4*  💬 Falar com a casa\n*5*  Apagar meus dados"
    /** O menu embaixo de um cancelamento ou de um Pix a devolver: o mesmo, sem emoji. */
    private val menuSerio = Estilo.semEmoji(menuDoLucas)
    private val aindaNada = "Ainda não anotei nada. Escolha pelo número daqui:"
    private suspend fun passo() = requireNotNull(RoomOrderSessionStore(db).load(chat)).state.step
    private suspend fun nadaRepetido(onde: String) { assertEquals(onde, OrderStep.MAIN_MENU, passo()); assertTrue(onde, pedido().montagem.carrinho.isEmpty()) }

    /** "Oi" e logo "2" pode ser o prato 2 do status da casa: sem o menu na tela dele, o número não repete nada. */
    @Test
    fun `the number two sent together with the greeting brings the menu and repeats nothing`() = runBlocking<Unit> {
        seedCasaDaPraca(); jaPediuFeijoada()
        for (dois in listOf("2", "a 2", "quero a 2", "opção 2", "2️⃣")) {
            var antes = fake.sent.size; baloes("oi", dois); assertEquals(dois, antes + 1, fake.sent.size)
            assertEquals(dois, "$aindaNada\n\n$menuDoLucas", fake.sent.last().second); nadaRepetido(dois)
            // Insistiu antes de ler: continua sendo um menu só.
            antes = fake.sent.size; baloes("oi", dois, dois); assertEquals(antes + 1, fake.sent.size); assertEquals("$aindaNada\n\n$menuDoLucas", fake.sent.last().second); nadaRepetido(dois)
        }
        // A frase era só daquele menu: quem segue escrevendo não a lê em cima da lista nem do pedido repetido.
        for (depois in listOf("1", "repetir o último")) { baloes("oi", "2", depois); assertEquals(depois, OrderStep.PEDIDO, passo()); assertFalse(depois, aindaNada in fake.sent.last().second); assertEquals(SendResult.Sent, say("cancelar")) }
        assertEquals(SendResult.Sent, say("oi")); assertEquals(SendResult.Sent, say("2")); assertEquals("com o menu lido, repete", comAComida, fake.sent.last().second)
    }

    /** O que conta é a hora em que o "2" chegou, e não a vez dele na fila. */
    @Test
    fun `the number two only repeats when it arrived two seconds after the menu went out`() = runBlocking<Unit> {
        seedCasaDaPraca(); jaPediuFeijoada()
        suspend fun chega(depoisDoMenu: Long, lidoEm: Long, id: String): SendResult? {
            assertEquals(SendResult.Sent, say("oi")); val chegou = now + depoisDoMenu; now += lidoEm
            return processor().process(batch(event("2", id = id, time = chegou)), receivedAt = mapOf(id to chegou))
        }
        // Chegou antes e foi lido depois: o menu que ele recebeu já é a resposta. Outro igual seria repetição.
        val fila = object : MessagingAdapter { override suspend fun send(conversationId: String, body: String): SendResult { now += 9_000L; return fake.send(conversationId, body) } }
        now += 3_000L; val chegou = now + 5_000L; assertEquals(SendResult.Sent, processor(adapter = fila).process(batch(event("oi", time = now)))); val antes = fake.sent.size
        now += 1_000L; assertNull(processor().process(batch(event("2", id = "antes", time = chegou)), receivedAt = mapOf("antes" to chegou)))
        assertEquals(antes, fake.sent.size); assertEquals("👋 Olá, *Lucas*!\n\n$menuDoLucas", fake.sent.last().second); nadaRepetido("antes"); assertEquals("foi lido, e não ignorado", 1, db.dao().inboundEventCount("antes"))
        assertEquals("e o próximo vale", SendResult.Sent, say("2")); assertEquals(comAComida, fake.sent.last().second)
        for ((depois, lido) in listOf(500L to 500L, 1_000L to 1_000L, 1_999L to 9_000L)) {
            assertEquals(SendResult.Sent, say("cancelar")); assertEquals("$depois", SendResult.Sent, chega(depois, lido, "cedo-$depois"))
            assertEquals("$depois", "$aindaNada\n\n$menuDoLucas", fake.sent.last().second); nadaRepetido("$depois")
        }
        for (depois in listOf(2_000L, 10_000L)) {
            assertEquals(SendResult.Sent, chega(depois, depois, "lido-$depois")); assertEquals("$depois", comAComida, fake.sent.last().second)
            assertEquals(SendResult.Sent, say("cancelar"))
        }
    }

    /** O relógio do celular estava adiantado quando o menu saiu, e foi acertado: o "2" não pode ficar sem resposta até a hora chegar. */
    @Test
    fun `a clock that went back never leaves the number two without an answer`() = runBlocking<Unit> {
        seedCasaDaPraca(); jaPediuFeijoada()
        assertEquals(SendResult.Sent, say("oi")); now -= 1_800_000L
        assertEquals(SendResult.Sent, say("2")); assertEquals("$aindaNada\n\n$menuDoLucas", fake.sent.last().second)
        assertEquals(SendResult.Sent, say("2")); assertEquals(comAComida, fake.sent.last().second)
    }

    /** O menu ainda não saiu, e o "2" veio noutra leva: sai aquele menu, como está, e um só. */
    @Test
    fun `a menu already waiting to go out goes out as it is`() = runBlocking<Unit> {
        seedCasaDaPraca(); jaPediuFeijoada()
        suspend fun presoNaFila(fala: String) { now += 3_000L; assertTrue(processor(adapter = semSinal).process(batch(event(fala, time = now))) is SendResult.Unavailable) }
        presoNaFila("oi"); var antes = fake.sent.size
        assertEquals(SendResult.Sent, say("2")); assertEquals(antes + 1, fake.sent.size); assertEquals("👋 Olá, *Lucas*!\n\n$menuDoLucas", fake.sent.last().second); nadaRepetido("na fila")
        assertTrue("não sobrou outro", db.dao().pendingOutboxForConversation(chat).isEmpty())
        assertEquals(SendResult.Sent, say("2")); assertEquals(comAComida, fake.sent.last().second)
        // O aviso que ia em cima do menu não se perde, nem com outra mensagem atrás.
        presoNaFila("cancelar"); val preso = db.dao().pendingOutboxForConversation(chat).single().body; assertTrue(preso, "nada foi enviado para a casa" in preso)
        presoNaFila("2"); assertEquals(preso, db.dao().pendingOutboxForConversation(chat).single().body); nadaRepetido("com aviso")
        antes = fake.sent.size; assertEquals(SendResult.Sent, say("1")); assertEquals(antes + 1, fake.sent.size)
        assertTrue(fake.sent.last().second, "nada foi enviado para a casa" in fake.sent.last().second && "Feijoada completa" in fake.sent.last().second)
        baloes("cancelar", "2"); val juntos = fake.sent.last().second; assertTrue(juntos, juntos.startsWith("Pronto, cancelei: nada foi enviado para a casa.\n\n$aindaNada\n\n")); nadaRepetido("juntos")
        // Menu que foi cancelado sem sair: ele nunca o leu.
        presoNaFila("oi"); db.dao().cancelPendingOutbox(chat)
        assertEquals(SendResult.Sent, say("2")); assertEquals("$aindaNada\n\n$menuDoLucas", fake.sent.last().second); nadaRepetido("cancelado")
    }

    @Test
    fun `written requests and the other numbers right after the greeting stay as they were`() = runBlocking<Unit> {
        seedCasaDaPraca(); jaPediuFeijoada()
        for (escrito in listOf("repetir o último", "o de sempre", "o mesmo de sempre")) { baloes("oi", escrito); assertEquals(escrito, comAComida, fake.sent.last().second); assertEquals(SendResult.Sent, say("0")) }
        baloes("oi", "1"); assertEquals(OrderStep.PEDIDO, passo()); assertTrue(fake.sent.last().second, "Feijoada completa" in fake.sent.last().second); assertEquals(SendResult.Sent, say("0"))
        baloes("oi", "3"); assertFalse(fake.sent.last().second, aindaNada in fake.sent.last().second); assertEquals(OrderStep.MAIN_MENU, passo())
        baloes("oi", "5"); assertEquals(OrderStep.LGPD_CONFIRM, passo()); assertEquals(SendResult.Sent, say("2"))
        baloes("oi", "4"); assertEquals(OrderStep.HANDOFF, passo())
        val antes = fake.sent.size; say("2"); assertEquals("quem espera a casa não volta ao menu pelo 2", OrderStep.HANDOFF, passo()); assertFalse(fake.sent.drop(antes).any { menuSerio in Estilo.semEmoji(it.second) })
    }

    /** "Ainda não anotei nada" em cima de "os itens que você escolheu estão guardados" se contradiz. */
    @Test
    fun `an early number two with items kept does not say that nothing was noted`() = runBlocking<Unit> {
        seedCasaDaPraca(); jaPediuFeijoada(); reachCart()
        val guardados = "Escolha pelo número daqui:\n\nOs itens que você escolheu estão guardados: mande 1 para continuar.\n\n$menuDoLucas"
        baloes("0", "2"); assertEquals(guardados, fake.sent.last().second); assertEquals(OrderStep.MAIN_MENU, passo()); assertEquals(1, pedido().montagem.carrinho.size)
        // Continua podendo dar lugar ao que ele escreve logo atrás.
        baloes("0", "2", "repetir o último"); assertEquals(comAComida, fake.sent.last().second)
    }

    /** Quem é conhecido pode abrir outro com um em preparo: a situação do pedido em cima de "não anotei nada" assustaria. */
    @Test
    fun `an early number two with an order at the house does not say that nothing was noted`() = runBlocking<Unit> {
        seedCasaDaPraca(); jaPediuFeijoada()
        for (fala in listOf("oi", "2", "1", "1")) assertEquals(fala, SendResult.Sent, say(fala)); assertEquals(2, allOrders().size)
        val soEscolha = "Escolha pelo número daqui:\n\n$menuDoLucas"
        baloes("oi", "2"); assertEquals(soEscolha, fake.sent.last().second); nadaRepetido("oi")
        baloes("3", "2"); val fala = fake.sent.last().second; assertTrue(fala, "#2" in fala.substringBefore(soEscolha)); assertTrue(fala, fala.endsWith("\n\n$soEscolha")); assertFalse(fala, "Ainda não anotei" in fala); nadaRepetido("3")
        assertEquals("ninguém repetiu nada", 2, allOrders().size)
    }

    /** Pedido na casa e Pix a devolver: o "2" cedo não os cala, e a resposta ao convite continua chegando à casa. */
    @Test
    fun `an early number two does not take the turn of an open order or of a pix to give back`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary(); assertEquals(SendResult.Sent, say("1")); val primeiro = allOrders().single().order
        // Primeiro pedido ainda aberto: o limite responde, como antes.
        baloes("oi", "2"); assertTrue(fake.sent.last().second, "Seu pedido #1 ainda está em andamento." in fake.sent.last().second); assertFalse(aindaNada in fake.sent.last().second)
        assertTrue(OrderStore(db).moveStatus(primeiro.id, OrderStatus.CANCELLED, now) is StatusChangeResult.Moved)
        val convite = "O pedido #1 foi cancelado.\nSe você já fez o Pix, responda aqui para a casa devolver o valor."
        // Junto, na fila e um segundo depois do convite: o "2" não o apaga da fila nem da conversa.
        baloes("3", "2"); assertEquals("$convite\n\n$aindaNada\n\n$menuSerio", fake.sent.last().second); assertHouseCalled("sim")
        now += 60_000L; assertEquals(SendResult.Sent, say("0")); now += 3_000L
        assertTrue(processor(adapter = semSinal).process(batch(event("3", time = now))) is SendResult.Unavailable)
        assertEquals(SendResult.Sent, say("2")); assertEquals("$convite\n\n$menuSerio", fake.sent.last().second); assertHouseCalled("sim")
        now += 60_000L; assertEquals(SendResult.Sent, say("0")); assertEquals(SendResult.Sent, say("3")); assertEquals(SendResult.Sent, say("2", stepMs = 1_000L))
        assertEquals("$aindaNada\n\n$menuDoLucas", fake.sent.last().second); assertHouseCalled("sim")
    }

    // ---- O cancelado que ele não sabe (P61): o recado da recusa só sai se a casa tocar em enviar

    private val devolve = "Se você já fez o Pix, responda aqui para a casa devolver o valor."
    /** A casa cancelou há [haMinutos], e ninguém sabe se o recado dela saiu. */
    private suspend fun cancelado(numero: Int = 14, forma: String = "CASH", haMinutos: Int = 20, observacao: String = "", motivo: String = "Acabou um item") = db.orders().insertOrder(
        com.barberflow.app.testOrderEntity("c$numero", numero, clientId = "c-lucas", status = "CANCELLED", createdAt = now - (haMinutos + 10) * 60_000L)
            .copy(conversationId = chat, customerNameSnapshot = "Lucas", paymentMethod = forma, observacao = observacao, cancelReason = motivo, cancelledAt = now - haMinutos * 60_000L),
    )
    private suspend fun ultima(fala: String): String { now += 60_000L; assertEquals(fala, SendResult.Sent, say(fala)); return fake.sent.last().second }
    private suspend fun calado(fala: String) { now += 60_000L; val antes = fake.sent.size; say(fala); assertEquals("$fala não pede resposta", antes, fake.sent.size) }

    @Test
    fun `the first hello after a refusal tells the cancellation once above the menu`() = runBlocking<Unit> {
        seedCasaDaPraca(); cancelado()
        assertEquals("O pedido #14 foi cancelado.\n\n$menuSerio", ultima("oi"))
        assertEquals("👋 Olá, *Lucas*!\n\n$menuDoLucas", ultima("oi"))
        // Cancelado a pedido dele: conta do mesmo jeito, sem o motivo.
        cancelado(15, motivo = "O cliente pediu"); assertEquals("O pedido #15 foi cancelado.\n\n$menuSerio", ultima("oi"))
    }

    /** O "oi" ganharia a notícia, mas a compra cobrada logo atrás chama a casa: a notícia sai na próxima resposta. */
    @Test
    fun `hello and the refused order asked back in one batch call the house and the news waits`() = runBlocking<Unit> {
        seedCasaDaPraca(); cancelado(haMinutos = 10); baloes("oi", "quero minhas 2 marmitas")
        assertTrue(isWaitingForStoreNow(db, chat)); val chamado = fake.sent.last().second; assertFalse(chamado, "foi cancelado" in chamado)
        assertEquals("O pedido #14 foi cancelado.\n\n$menuSerio", ultima("0")); assertFalse("cancelado" in ultima("oi"))
    }

    @Test
    fun `hello and a new order in one batch open the list with the news once`() = runBlocking<Unit> {
        seedCasaDaPraca(); cancelado(haMinutos = 10); val antes = fake.sent.size; baloes("oi", "quero uma marmita")
        assertEquals(OrderStep.PEDIDO, passo()); val saiu = fake.sent.drop(antes).joinToString("\n") { it.second }
        assertEquals(saiu, 2, saiu.split("O pedido #14 foi cancelado.").size); assertFalse("cancelado" in ultima("1"))
        // Já contado, não se conta de novo: a resposta do "cadê?" que está na fila é a única que diz, e não some atrás da compra.
        ultima("cancelar"); val la = fake.sent.size; baloes("cadê meu pedido?", "quero uma marmita")
        val conta = fake.sent.drop(la).joinToString("\n") { it.second }; assertTrue(conta, "O pedido #14 foi cancelado." in conta)
    }

    /** Com o cancelado no Pix, a lista leva a notícia e o convite da devolução, uma vez, e o convite vale. */
    @Test
    fun `hello and a new order in one batch carry the refused pix and its refund once`() = runBlocking<Unit> {
        seedCasaDaPraca(); cancelado(forma = "PIX", haMinutos = 10); val antes = fake.sent.size; baloes("oi", "quero uma marmita")
        val saiu = fake.sent.drop(antes).joinToString("\n") { it.second }; assertTrue(saiu, saiu.startsWith("O pedido #14 foi cancelado.\n$devolve\n\n")); assertEquals(OrderStep.PEDIDO, passo())
        assertEquals(saiu, 2, saiu.split("foi cancelado").size); assertEquals(saiu, 2, saiu.split(devolve).size)
        assertHouseCalled("sim"); assertFalse(fake.sent.last().second, "foi cancelado" in fake.sent.last().second); assertFalse("cancelado" in ultima("0"))
    }

    /** "Tô esperando, passei mal": o 192 sai limpo, e o cancelamento só na resposta seguinte. */
    @Test
    fun `being sick while waiting for a refused order reads only the emergency number first`() = runBlocking<Unit> {
        for ((i, fala) in listOf("tô esperando, passei mal", "tô esperando, sou alérgica a camarão").withIndex()) {
            if (i == 0) seedCasaDaPraca(); cancelado(14 + i, haMinutos = 10); now += 60_000L
            assertHouseCalled(fala); assertEquals(if (i == 0) TextosDaCasa.PASSOU_MAL else TextosDaCasa.ALERGIA, fake.sent.last().second)
            val depois = ultima("0"); assertTrue(depois, depois.startsWith("O pedido #${14 + i} foi cancelado.\n\n"))
        }
    }

    @Test
    fun `the refused pix also offers the money back and the answer reaches the house`() = runBlocking<Unit> {
        seedCasaDaPraca(); var numero = 13
        // Quem escolheu dinheiro e pôs parte no Pix também pode ter dinheiro a receber.
        for ((forma, observacao) in listOf("PIX" to "", "CASH" to "metade no pix e metade em dinheiro")) for (resposta in listOf("sim", "já paguei")) {
            numero++; cancelado(numero, forma, observacao = observacao)
            assertEquals("O pedido #$numero foi cancelado.\n$devolve\n\n$menuSerio", ultima("oi"))
            assertHouseCalled(resposta); assertTrue(fake.sent.last().second, "#$numero." in fake.sent.last().second); assertTrue(pedido().montagem.carrinho.isEmpty())
            assertFalse("cancelado" in ultima("0"))
        }
    }

    @Test
    fun `cash is news for four hours and pix for one day`() = runBlocking<Unit> {
        seedCasaDaPraca()
        for ((i, caso) in listOf(Triple("CASH", 235, true), Triple("CASH", 300, false), Triple("CARD", 300, false), Triple("PIX", 300, true), Triple("PIX", 23 * 60, true), Triple("PIX", 25 * 60, false)).withIndex()) {
            val (forma, haMinutos, conta) = caso; cancelado(14 + i, forma, haMinutos); val fala = ultima("oi")
            assertEquals("$caso: $fala", conta, "O pedido #${14 + i} foi cancelado." in fala)
        }
    }

    @Test
    fun `the news goes above the list and the list still works`() = runBlocking<Unit> {
        seedCasaDaPraca(); cancelado(); val lista = ultima("quero uma feijoada")
        assertTrue(lista, lista.startsWith("O pedido #14 foi cancelado.\n\n") && "Feijoada completa" in lista); assertFalse(lista, "Olá" in lista)
        assertEquals(OrderStep.PEDIDO, passo()); assertFalse(ultima("1"), "cancelado" in fake.sent.last().second); assertEquals(1, pedido().montagem.carrinho.size)
        // No meio de outro pedido, em cima da próxima tela, e o carrinho fica.
        cancelado(15); val tela = ultima("1"); assertTrue(tela, tela.startsWith("O pedido #15 foi cancelado.\n\n")); assertEquals(1, pedido().montagem.carrinho.size)
    }

    @Test
    fun `asking for the order already tells it and a reply that did not go out does not count`() = runBlocking<Unit> {
        seedCasaDaPraca(); cancelado()
        assertTrue("O pedido #14 foi cancelado." in ultima("cadê meu pedido?")); assertFalse("cancelado" in ultima("oi"))
        cancelado(15); now += 60_000L
        assertTrue(processor(adapter = semSinal).process(batch(event("oi", time = now))) is SendResult.Unavailable)
        assertEquals("O pedido #15 foi cancelado.\n\n$menuSerio", ultima("oi")); assertFalse("cancelado" in ultima("oi"))
        // Dois balões: a situação que não chegou a sair e o menu contam uma vez só.
        cancelado(16); baloes("cadê meu pedido?", "oi"); val junto = fake.sent.last().second; assertEquals(junto, 2, junto.split("O pedido #16 foi cancelado.").size)
    }

    @Test
    fun `thanks stay unanswered and whoever still waits is told`() = runBlocking<Unit> {
        seedCasaDaPraca(); cancelado()
        for (fala in listOf("Obrigada", "ok")) calado(fala)
        assertEquals("O pedido #14 foi cancelado.\n\n$menuSerio", ultima("oi"))
        for ((i, fala) in listOf("Aguardo", "tô esperando", "ok, aguardo", "estou no aguardo", "vou aguardar").withIndex()) {
            cancelado(20 + i); assertEquals(fala, "O pedido #${20 + i} foi cancelado.\n\n$menuSerio", ultima(fala))
        }
    }

    @Test
    fun `the closed house that already said so still tells the cancellation`() = runBlocking<Unit> {
        seedCasaDaPraca(); RoomCasaRepository(db).fechar(soHoje = false, agora = java.time.Instant.ofEpochMilli(now))
        assertTrue(ultima("oi").startsWith("🕐 Estamos fechados agora.")); now += 10 * 60_000L; cancelado(haMinutos = 5)
        assertEquals("O pedido #14 foi cancelado.", ultima("oi")); calado("oi")
        // Sem aviso ainda, os dois vão juntos.
        now += 26 * 3_600_000L; cancelado(15); val fala = ultima("oi"); assertTrue(fala, fala.startsWith("O pedido #15 foi cancelado.\n\nEstamos fechados agora."))
    }

    @Test
    fun `whoever has another order open reads that it goes on`() = runBlocking<Unit> {
        seedCasaDaPraca(); cancelado(); pedidoNoBanco("aberto", 15, "c-lucas", chat, "Lucas")
        assertEquals("O pedido #14 foi cancelado. O pedido #15 continua com a casa.\n\n$menuSerio", ultima("oi"))
        cancelado(16, "PIX"); assertTrue(OrderStore(db).moveStatus("aberto", OrderStatus.OUT_FOR_DELIVERY, now) is StatusChangeResult.Moved)
        assertEquals("O pedido #16 foi cancelado. O pedido #15 continua valendo.\n$devolve\n\n$menuSerio", ultima("oi"))
    }

    @Test
    fun `calling the house or confirming leaves the news for the next answer`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary(); cancelado()
        val recebido = ultima("1"); assertFalse(recebido, "cancelado" in recebido); val novo = allOrders().map { it.order }.single { it.status == OrderStatus.NEW }.orderNumber
        assertHouseCalled("falar com a casa"); assertFalse(fake.sent.last().second, "cancelado" in fake.sent.last().second)
        val fala = ultima("0"); assertTrue(fala, fala.startsWith("O pedido #14 foi cancelado. O pedido #$novo continua com a casa.\n\n"))
    }

    @Test
    fun `erased data tells nothing about the refused order`() = runBlocking<Unit> {
        seedCasaDaPraca(); cancelado(forma = "PIX")
        val pergunta = ultima("apagar"); assertTrue(pergunta, pergunta.startsWith("*Apagar seus dados?*"))
        assertTrue(ultima("1").startsWith("Apagamos seu nome")); naoFalaDePedidoNenhum(14)
    }

    /** Restrição e divisão na mesma frase, dita no carrinho: quem entrega não lê o total nem R$ 0,00. */
    @Test
    fun `a split said along with a restriction reaches the courier as split in cash`() = divididoAteOEntregador("Dinheiro, sem troco", "sem cebola, a minha no pix e a da Maria em dinheiro")
    @Test
    fun `a split said along with a restriction reaches the courier as split on pix`() = divididoAteOEntregador("Pix", "sem cebola, 20 no pix e o resto na entrega")
    private fun divididoAteOEntregador(forma: String, recado: String) = runBlocking<Unit> {
        seedCasaDaPraca(); reachCart(); say(recado); assertEquals("$recado (pagamento: a casa confere)", pedido().observacao)
        for (input in listOf("1", "1", "Rua das Flores, 120, portão azul", "1")) say(input)
        assertEquals(Parte.PAGAMENTO, pedido().parte); val opcao = fake.sent.last().second.lines().map(Estilo::semEnfeite).first { it.endsWith(forma) }.substringBefore(' '); say(opcao); assertEquals(Parte.RESUMO, pedido().parte); say("1")
        val texto = OrderMessages.courierText(allOrders().single(), withEmojis = false, zone = com.barberflow.app.adega.conversation.sample.SampleRestaurante.FUSO)
        assertTrue("$forma: $texto", "PAGAMENTO DIVIDIDO. Confirme com a casa quanto cobrar." in texto); assertFalse(texto, "R$ 0,00" in texto)
    }

    /** O pedido da firma: ela aprende a dividir, a chave sai sem o total como valor, e a alergia dita junto não faz conta de troco. */
    @Test
    fun `split payment is taught, kept whole and never charged in full on pix`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachCart()
        for (input in listOf("1", "1", "Rua das Flores, 120, portão azul", "1")) say(input)
        assertEquals(Parte.PAGAMENTO, pedido().parte)
        say("posso pagar metade no pix e metade em dinheiro?"); assertTrue(fake.sent.last().second, "Para dividir, escolha *Pix* aqui: a chave vai depois de confirmar. No resumo, mande *2* e escreva quem paga como." in fake.sent.last().second)
        say("1"); say("2"); say("pode ser metade no pix e metade em dinheiro?"); assertEquals("pode ser metade no pix e metade em dinheiro?", pedido().observacao)
        say("2"); say("1"); assertEquals("", pedido().observacao); say("2"); say("metade no pix e metade em dinheiro, troco pra 50")
        assertTrue(fake.sent.last().second, "💳 Pagamento dividido, como está na observação.\n🕐 Previsão: 30 a 45 min\nObservação: metade no pix e metade em dinheiro, troco pra 50" in fake.sent.last().second)
        say("1"); val recebido = fake.sent.last().second; val o = allOrders().single().order
        assertEquals("metade no pix e metade em dinheiro, troco pra 50", o.observacao); assertEquals(null, o.cashChangeForCents)
        assertTrue(recebido, "Pagamento dividido: mande no Pix só a parte combinada. Total do pedido: " in recebido)
        say("qual o valor do pix?"); val valor = fake.sent.last().second; assertTrue(valor, "*Pix do pedido #1*" in valor && "Pagamento dividido: mande no Pix só a parte combinada." in valor)
    }

    @Test
    fun `allergy said with a split payment is kept whole without a change warning`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachCart()
        for (input in listOf("1", "1", "Rua das Flores, 120, portão azul", "1")) say(input)
        val dinheiro = fake.sent.last().second.lines().map(Estilo::semEnfeite).first { it.endsWith("Dinheiro, sem troco") }.substringBefore(' '); say(dinheiro); assertEquals(Parte.RESUMO, pedido().parte)
        val fala = "tenho alergia a leite, 2 no pix e 2 em dinheiro, troco pra 100"; say(fala)
        assertEquals("$fala (pagamento: a casa confere)", pedido().observacao); assertEquals(null, pedido().trocoCents); assertFalse(fake.sent.last().second, "troco não ficou" in fake.sent.last().second)
    }

    /** Escolheu dinheiro e pôs parte no Pix: a chave vem ao confirmar, sem o total. */
    @Test
    fun `cash order with a part on pix gets the key when it is confirmed`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachCart()
        for (input in listOf("1", "1", "Rua das Flores, 120, portão azul", "1")) say(input)
        val dinheiro = fake.sent.last().second.lines().map(Estilo::semEnfeite).first { it.endsWith("Dinheiro, sem troco") }.substringBefore(' '); say(dinheiro); assertEquals(Parte.RESUMO, pedido().parte)
        val fala = "2 no pix e 2 em dinheiro"; say("2"); say(fala); assertEquals(fala, pedido().observacao); assertEquals(Parte.RESUMO, pedido().parte)
        say("1"); val recebido = fake.sent.last().second; val o = allOrders().single().order
        assertEquals(fala, o.observacao); assertEquals(PaymentMethod.CASH, o.paymentMethod)
        assertTrue(recebido, "\n💳 *Chave Pix*\n\npix@bistrodapraca.exemplo\n" in recebido); assertFalse(recebido, "R$" in recebido)
    }

    /** Dois balões que juntos não cabem: o primeiro já foi lido como guardado, e continua. */
    @Test
    fun `second balloon that does not fit keeps the first one`() = runBlocking<Unit> {
        seedCasaDaPraca(); reachSummary(); say("2"); val um = "Ana frango, ".repeat(20).trimEnd(',', ' '); val dois = "Bia peixe, ".repeat(20).trimEnd(',', ' ')
        baloes(um, dois); assertEquals(um, pedido().observacao); assertEquals(Parte.OBSERVACAO, pedido().parte)
        assertTrue(fake.sent.last().second, "Esse pedaço não coube. O que você já escreveu continua guardado, e cabem mais ${400 - um.length - 2} letras." in fake.sent.last().second)
        say("Bia peixe"); assertEquals("$um; Bia peixe", pedido().observacao); assertEquals(Parte.RESUMO, pedido().parte)
    }
}
