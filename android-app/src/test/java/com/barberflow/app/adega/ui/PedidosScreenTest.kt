package com.barberflow.app.adega.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomLojaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.hora
import com.barberflow.app.cardapio.montar
import com.barberflow.app.cardapio.recebendo
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.messaging.ManualNotifyEcho
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.messaging.OrderNotice
import com.barberflow.app.messaging.OrderNoticeKind
import com.barberflow.app.messaging.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.licensing.DeviceCode
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import com.barberflow.app.data.MessagingBindingEntity
import java.time.Duration
import org.robolectric.shadows.ShadowSystemClock
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp")
class PedidosScreenTest : ShellHarness() {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val fixedNow: Long = ZonedDateTime.of(
        LocalDate.of(2026, 12, 17),
        LocalTime.of(21, 40),
        zone,
    ).toInstant().toEpochMilli()
    private val twoMinutesBeforeNow: Long = fixedNow - 120_000L

    private val chatAna = "wa:" + "a".repeat(64)
    private val chatMarcos = "wa:" + "b".repeat(64)

    private val catBeer = Category("cat-cerveja", "Cervejas", sortOrder = 1)
    private val catIce = Category("cat-gelo", "Gelo", sortOrder = 2)
    private val heineken = Product(
        id = "p-hnk",
        categoryId = catBeer.id,
        name = "Heineken 350 ml",
        isAlcoholic = true,
        temperatureApplies = true,
    )
    private val fardo = ProductVariant(
        id = "v-fardo",
        productId = heineken.id,
        label = "fardo c/ 12",
        naturalPriceCents = 5900L,
        coldPriceCents = 6990L,
    )
    private val gelo = Product(
        id = "p-gelo",
        categoryId = catIce.id,
        name = "Gelo 5 kg",
        isAlcoholic = false,
        temperatureApplies = false,
    )
    private val geloPack = ProductVariant(
        id = "v-gelo",
        productId = gelo.id,
        label = "5 kg",
        naturalPriceCents = 1400L,
        coldPriceCents = null,
    )
    private val jardimAmerica = Neighborhood(
        id = "b-jardim",
        name = "Jardim América",
        deliveryFeeCents = 600L,
        sortOrder = 1,
    )

    @Before
    fun seedAdega() = runBlocking<Unit> {
        pedidosNowEpochMs = { fixedNow }

        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = zone.id))

        val catalogRepo = RoomCatalogRepository(db)
        val storeRepo = RoomStoreRepository(db)
        catalogRepo.saveCategory(catBeer)
        catalogRepo.saveCategory(catIce)
        assertTrue(catalogRepo.saveProduct(heineken))
        assertTrue(catalogRepo.saveVariant(fardo))
        assertTrue(catalogRepo.saveProduct(gelo))
        assertTrue(catalogRepo.saveVariant(geloPack))
        storeRepo.saveNeighborhood(jardimAmerica)
        RoomCasaRepository(db).mudarCasa { it.copy(mandarParaCozinha = false) }
        storeRepo.saveSettings(
            StoreSettings(
                storeName = "Adega Teste",
                isOpen = true,
                minOrderCents = 0L,
                pixKey = "adega@teste.com",
                pixHolderName = "Adega Teste",
                maxOpenOrdersPerClient = 10,
            ),
        )
        var seq = 0
        val seededMenu = RoomCasaRepository(db).mudar { _, _ ->
            val cardapio = montar(setOf("pizza")) { "r${++seq}" }
            val principalId = cardapio.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }.id
            val turnos = (1..7).map { dia ->
                Turno("tp-$dia", principalId, diaIso = dia, aceitaDe = 1080, entregaDe = 1110, aceitaAte = 1380)
            }
            // Sem um produto com preço a tela diz, com razão, que não há nada à venda.
            val daPizza = cardapio.categorias.first { it.cardapioId == principalId && it.ativa }.id
            cardapio.copy(itens = cardapio.itens + Item("calabresa", daPizza, "Calabresa", precoCents = 4_500L)) to turnos
        }
        assertEquals(ResultadoDaMudanca.Gravada, seededMenu)

        db.dao().saveClient(
            ClientEntity(
                id = "cli-ana",
                name = "Ana Paula",
                phone = "34999990000",
                nameConfirmed = true,
                age18ConfirmedAt = fixedNow - 600_000L,
                lgpdNoticeShownAt = fixedNow - 600_000L,
                createdAt = fixedNow - 600_000L,
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-marcos",
                name = "Marcos Silva",
                phone = "34988880000",
                nameConfirmed = true,
                age18ConfirmedAt = fixedNow - 600_000L,
                lgpdNoticeShownAt = fixedNow - 600_000L,
                createdAt = fixedNow - 600_000L,
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-sem-tel",
                name = "Cliente removido",
                phone = "",
                nameConfirmed = false,
                age18ConfirmedAt = fixedNow - 600_000L,
                lgpdNoticeShownAt = fixedNow - 600_000L,
                createdAt = fixedNow - 600_000L,
            ),
        )
    }

    @After
    fun resetClock() {
        pedidosNowEpochMs = System::currentTimeMillis
    }

    private suspend fun createAnaCashOrder(orderKey: String = "ord-ana-1", em: Long = twoMinutesBeforeNow): OrderWithItems {
        val draft = OrderDraft(
            orderKey = orderKey,
            clientId = "cli-ana",
            conversationId = chatAna,
            items = listOf(
                OrderDraftItem(
                    productId = heineken.id,
                    variantId = fardo.id,
                    temperature = Temperature.COLD,
                    quantity = 1,
                    expectedUnitPriceCents = 6990L,
                ),
                OrderDraftItem(
                    productId = gelo.id,
                    variantId = geloPack.id,
                    temperature = Temperature.NONE,
                    quantity = 1,
                    expectedUnitPriceCents = 1400L,
                ),
            ),
            customerBringsDeposit = null,
            neighborhoodId = jardimAmerica.id,
            deliveryAddress = "Rua das Flores, 120",
            deliveryReference = "portão azul",
            hasLocationPin = false,
            paymentMethod = PaymentMethod.CASH,
            cashChangeForCents = 10_000L,
            expectedTotalCents = 8990L,
        )
        val result = OrderStore(db).createOrder(draft, em)
        assertTrue("esperava pedido criado, veio $result", result is CreateOrderResult.Created)
        return (result as CreateOrderResult.Created).order
    }

    private suspend fun createMarcosPixOrder(orderKey: String = "ord-marcos-2", em: Long = twoMinutesBeforeNow + 1_000L): OrderWithItems {
        val draft = OrderDraft(
            orderKey = orderKey,
            clientId = "cli-marcos",
            conversationId = chatMarcos,
            items = listOf(
                OrderDraftItem(
                    productId = heineken.id,
                    variantId = fardo.id,
                    temperature = Temperature.NATURAL,
                    quantity = 1,
                    expectedUnitPriceCents = 5900L,
                ),
            ),
            customerBringsDeposit = null,
            neighborhoodId = jardimAmerica.id,
            deliveryAddress = "Av. Brasil, 400",
            deliveryReference = "",
            hasLocationPin = false,
            paymentMethod = PaymentMethod.PIX,
            cashChangeForCents = null,
            expectedTotalCents = 6500L,
        )
        val result = OrderStore(db).createOrder(draft, em)
        assertTrue("esperava pedido criado, veio $result", result is CreateOrderResult.Created)
        return (result as CreateOrderResult.Created).order
    }

    private suspend fun createOrderWithoutPhoneOrConversation(orderKey: String = "ord-lgpd-1"): OrderWithItems {
        val draft = OrderDraft(
            orderKey = orderKey,
            clientId = "cli-sem-tel",
            conversationId = null,
            items = listOf(
                OrderDraftItem(
                    productId = gelo.id,
                    variantId = geloPack.id,
                    temperature = Temperature.NONE,
                    quantity = 1,
                    expectedUnitPriceCents = 1400L,
                ),
            ),
            customerBringsDeposit = null,
            neighborhoodId = jardimAmerica.id,
            deliveryAddress = "Rua Sem Telefone, 10",
            deliveryReference = "",
            hasLocationPin = false,
            paymentMethod = PaymentMethod.PIX,
            cashChangeForCents = null,
            expectedTotalCents = 2000L,
        )
        val result = OrderStore(db).createOrder(draft, twoMinutesBeforeNow)
        assertTrue("esperava pedido criado, veio $result", result is CreateOrderResult.Created)
        return (result as CreateOrderResult.Created).order
    }

    private fun <T> awaitDb(read: suspend () -> T, predicate: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!predicate(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    private fun ShellTestActivity.awaitStartedActivity(): Intent {
        var started = shadowOf(this).nextStartedActivity
        var tries = 0
        while (started == null && tries++ < 40) {
            Thread.sleep(25)
            settle()
            started = shadowOf(this).nextStartedActivity
        }
        assertNotNull("esperava abrir uma Activity após o toque", started)
        return started!!
    }

    /** O botão já está na tela e aceita toque. */
    private fun ShellTestActivity.temBotao(label: String): Boolean = roots(this).flatMap { it.walk().toList() }.any { node ->
        node.config.contains(SemanticsActions.OnClick) && !node.config.contains(SemanticsProperties.Disabled) &&
            node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
    }

    private fun ShellTestActivity.isButtonDisabled(label: String): Boolean {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum botão '$label' na tela; tem: ${texts(this)}")
        return node.config.contains(SemanticsProperties.Disabled)
    }

    @Test
    fun `shows cashier and new order card`() {
        runBlocking {
            createAnaCashOrder()
            val marcos = createMarcosPixOrder()
            val moved = OrderStore(db).moveStatus(marcos.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L)
            assertTrue(moved is StatusChangeResult.Moved)
        }

        val activity = launch(null)
        activity.shows(
            "QUINTA, 17 DE DEZEMBRO",
            "Boa noite",
            "Casa aberta",
            "Pizzas valendo até 23h",
            "Entrega 30 a 45 min",
            "Pausar",
            "PEDIDOS HOJE",
            "VENDIDO",
            "R$ 65",
            "Novos · 1",
            "#1",
            "CLIENTE NOVO",
            "Ana Paula",
            "1× Heineken 350 ml · fardo c/ 12 · gelada",
            "1× Gelo 5 kg",
            "CONFERIR DOCUMENTO",
            "Dinheiro · troco p/ R$ 100",
            "R$ 89,90",
            "Recusar",
            "Aceitar",
        )
    }

    @Test
    fun `activation banner shows above the first order card without pushing its buttons out of the viewport`() {
        runBlocking { createAnaCashOrder() }

        // A casca de teste não tem licença: o banner "Ative o aparelho" aparece junto com a fila.
        val activity = launch(null)
        activity.shows(
            "Ative o aparelho para o robô responder",
            "Ativar",
            "#1",
            "Ana Paula",
            "Dinheiro · troco p/ R$ 100",
            "R$ 89,90",
            "Recusar",
            "Aceitar",
        )

        val windowHeight = activity.window.decorView.height
        assertTrue("a janela de teste precisa ter altura medida", windowHeight > 0)
        for (label in listOf("Ativar", "Recusar", "Aceitar")) {
            val button = roots(activity).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
                node.config.contains(SemanticsActions.OnClick) &&
                    node.walk().any { child ->
                        child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                    }
            } ?: error("nenhum botão '$label' na tela; tem: ${texts(activity)}")
            val bounds = button.boundsInWindow
            assertTrue("'$label' começa dentro da janela (top=${bounds.top})", bounds.top >= 0f)
            assertTrue(
                "'$label' cabe na janela de $windowHeight px (bottom=${bounds.bottom}): o banner empurrou o cartão para fora",
                bounds.bottom <= windowHeight.toFloat(),
            )
        }
    }

    @Test
    fun `read failure shows retry instead of empty queue`() {
        val created = runBlocking { createAnaCashOrder() }
        db.openHelper.writableDatabase.execSQL("UPDATE orders SET status = 'QUEBRADO' WHERE id = ?", arrayOf<Any>(created.order.id))

        val activity = launch(null)
        activity.shows(ORDERS_READ_FAILED_MESSAGE, "Tentar de novo")
        activity.doesNotShow("Nenhum pedido em andamento")

        db.openHelper.writableDatabase.execSQL("UPDATE orders SET status = 'NEW' WHERE id = ?", arrayOf<Any>(created.order.id))
        activity.click("Tentar de novo")
        activity.shows("Ana Paula", "Aceitar")
        activity.doesNotShow(ORDERS_READ_FAILED_MESSAGE)
    }

    @Test
    fun `accept moves order to accepted`() {
        val created = runBlocking { createAnaCashOrder() }

        val activity = launch(null)
        activity.shows("#1", "Ana Paula", "Aceitar")

        activity.click("Aceitar")

        val updated = awaitDb({ OrderStore(db).order(created.order.id) }) {
            it?.order?.status == OrderStatus.ACCEPTED
        }
        assertEquals(OrderStatus.ACCEPTED, updated?.order?.status)
        activity.shows("Pedido #1 aceito. Para avisar o cliente, toque no pedido.", "EM PREPARO")
    }

    @Test
    fun `second hurried tap on accept never accepts the next order in the queue`() {
        val (ana, marcos) = runBlocking { createAnaCashOrder() to createMarcosPixOrder() }
        val activity = launch(null)
        activity.shows("Ana Paula", "Marcos Silva", "Aceitar")
        suspend fun aceitos() = listOf(ana, marcos).count { OrderStore(db).order(it.order.id)?.order?.status == OrderStatus.ACCEPTED }

        activity.click("Aceitar")
        awaitDb({ aceitos() }) { it == 1 }
        activity.shows("EM PREPARO", "Aceitar")
        activity.click("Aceitar")
        settle()
        assertEquals("o toque da pressa não vale para outro pedido", 1, runBlocking { aceitos() })

        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        activity.click("Aceitar")
        assertEquals(2, awaitDb({ aceitos() }) { it == 2 })
    }

    @Test
    fun `order that lands under the finger is not accepted before anyone reads it`() {
        runBlocking {
            val ana = createAnaCashOrder()
            assertTrue(OrderStore(db).moveStatus(ana.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L) is StatusChangeResult.Moved)
        }
        val activity = launch(null)
        activity.shows("Ana Paula", "EM PREPARO")

        val marcos = runBlocking { createMarcosPixOrder() }
        fun estado() = runBlocking { OrderStore(db).order(marcos.order.id)?.order?.status }
        activity.shows("Marcos Silva", "Aceitar")
        activity.click("Aceitar")
        settle()
        assertEquals("o cartão acabou de aparecer", OrderStatus.NEW, estado())

        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        activity.click("Aceitar")
        assertEquals(OrderStatus.ACCEPTED, awaitDb({ estado() }) { it == OrderStatus.ACCEPTED })
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun lugar(activity: ShellTestActivity, texto: String) =
        requireNotNull(findRoot(activity.window.decorView)).semanticsOwner.unmergedRootSemanticsNode.walk()
            .first { no -> no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == texto } }.boundsInRoot

    /** Embaixo da lista, cada pedido que chegava empurrava o quadro para mais longe. */
    private fun oQuadroFicaNoLugar(letra: Float) {
        ShellTestActivity.fontScale = letra
        try {
            val activity = launch(null)
            activity.shows("PEDIDOS HOJE", "VENDIDO", "Novos · 0")
            val antes = lugar(activity, "PEDIDOS HOJE").top
            for (n in 1..12) {
                runBlocking { db.orders().insertOrder(testOrderEntity("ord-$n", n, status = "NEW", createdAt = twoMinutesBeforeNow + n * 1_000L)) }
                activity.shows("Novos · $n")
                assertEquals("com $n pedidos", antes, lugar(activity, "PEDIDOS HOJE").top, 0.5f)
            }
            assertTrue("acima dos pedidos", lugar(activity, "VENDIDO").bottom < lugar(activity, "Novos · 12").top)
        } finally {
            ShellTestActivity.fontScale = null
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h740dp")
    fun `sales strip stays in place while orders arrive on a small phone`() = oQuadroFicaNoLugar(1f)

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h740dp")
    fun `sales strip stays in place while orders arrive with large font`() = oQuadroFicaNoLugar(1.3f)

    @Test
    fun `touching the sales strip shows and hides how it was paid`() {
        val activity = launch(null)
        val pago = "Pix R$ 0 · Cartão R$ 0 · Dinheiro R$ 0"
        activity.shows("VENDIDO"); activity.doesNotShow(pago)
        activity.click("VENDIDO"); activity.shows(pago)
        activity.click("VENDIDO"); settle(); activity.doesNotShow(pago)
    }

    @Test
    fun `sales numbers stack with large font so no digit is cut`() {
        fun altura(activity: ShellTestActivity, texto: String) = lugar(activity, texto)
        val normal = launch(null)
        normal.shows("PEDIDOS HOJE", "VENDIDO")
        assertEquals(altura(normal, "PEDIDOS HOJE").top, altura(normal, "VENDIDO").top, 2f)
        try {
            ShellTestActivity.fontScale = 1.5f
            val grande = relaunch(null)
            grande.shows("PEDIDOS HOJE", "VENDIDO")
            assertTrue(altura(grande, "VENDIDO").top >= altura(grande, "PEDIDOS HOJE").bottom - 1f)
        } finally {
            ShellTestActivity.fontScale = null
        }
    }

    @Test
    fun `double tap accept is silent`() {
        val created = runBlocking { createAnaCashOrder() }

        val activity = launch(null)
        activity.shows("#1", "Ana Paula", "Aceitar")

        // Simula segundo toque / outro aparelho movendo o pedido antes do clique chegar ao repositório.
        runBlocking {
            val moved = OrderStore(db).moveStatus(created.order.id, OrderStatus.ACCEPTED, fixedNow - 1_000L)
            assertTrue(moved is StatusChangeResult.Moved)
        }

        activity.click("Aceitar")
        activity.shows("EM PREPARO")
        // Espera o host.execute (IO) terminar antes de afirmar o silêncio (revisão Opus T3, M2).
        repeat(10) {
            Thread.sleep(30)
            settle()
        }

        val stored = runBlocking { OrderStore(db).order(created.order.id) }
        assertEquals(OrderStatus.ACCEPTED, stored?.order?.status)
        activity.doesNotShow(
            ORDER_ALREADY_CHANGED_MESSAGE,
            "Pedido #1 aceito. Para avisar o cliente, toque no pedido.",
            "Não foi possível salvar. Seus dados anteriores foram preservados.",
        )
    }

    @Test
    fun `accept and send opens the share with the kitchen text once the order is accepted`() {
        runBlocking { RoomCasaRepository(db).mudarCasa { it.copy(mandarParaCozinha = true) } }
        val created = runBlocking { createAnaCashOrder() }
        val activity = launch(null)
        activity.shows("Recusar", "Aceitar e mandar para a cozinha", "R$ 89,90")
        activity.click("Aceitar e mandar para a cozinha")
        val escolher = activity.awaitStartedActivity()
        assertEquals("Mandar para a cozinha", escolher.getStringExtra(Intent.EXTRA_TITLE))
        @Suppress("DEPRECATION")
        assertEquals(OrderMessages.kitchenText(created, zone), escolher.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(OrderStatus.ACCEPTED, runBlocking { OrderStore(db).order(created.order.id) }?.order?.status)
        activity.shows("EM PREPARO")

        // Com o telefone da cozinha guardado, abre direto a conversa dela, e não a do cliente.
        runBlocking { RoomCasaRepository(db).mudarCasa { it.copy(telefoneDaCozinha = "34 98888-0000") } }
        val outro = runBlocking { createMarcosPixOrder() }
        activity.shows("Marcos"); activity.click("Marcos Silva"); activity.shows("Cancelar pedido")
        activity.click("Aceitar e mandar para a cozinha")
        val direto = activity.awaitStartedActivity()
        assertEquals(WHATSAPP_BUSINESS_PACKAGE, direto.`package`)
        assertTrue(direto.dataString, direto.dataString!!.startsWith("https://wa.me/5534988880000?text="))
        assertEquals(OrderStatus.ACCEPTED, runBlocking { OrderStore(db).order(outro.order.id) }?.order?.status)

        // Cancelado depois de mandado: a cozinha não fica sabendo pelo app. O aviso espera a casa voltar do WhatsApp.
        val deVolta = relaunch(null)
        deVolta.shows("Ana Paula"); deVolta.click("Ana Paula"); deVolta.shows("Cancelar pedido"); deVolta.click("Cancelar pedido")
        deVolta.shows("Acabou um item"); deVolta.click("Acabou um item")
        assertTrue("foi cancelado." in deVolta.awaitStartedActivity().dataString.orEmpty().let(Uri::decode))
        deVolta.shows("Pedido #1 cancelado. Avise a cozinha.")
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(3 * com.barberflow.app.ui.FEEDBACK_SUCCESS_DURATION_MS))
        deVolta.shows("Pedido #1 cancelado. Avise a cozinha.")
    }

    @Test
    fun `order in the kitchen still shows the payment and what to check`() {
        runBlocking { createMarcosPixOrder() }
        val activity = launch(null)
        activity.shows("Aceitar"); activity.click("Aceitar")
        activity.shows("EM PREPARO", "Pix", "PIX — CONFERIR NO BANCO")
    }

    @Test
    fun `forgotten orders of another day are closed after a confirmation`() {
        val created = runBlocking { createAnaCashOrder() }
        assertTrue(runBlocking { OrderStore(db).moveStatus(created.order.id, OrderStatus.ACCEPTED, fixedNow) } is StatusChangeResult.Moved)
        db.openHelper.writableDatabase.execSQL("UPDATE orders SET createdAt = createdAt - 172800000 WHERE id = ?", arrayOf<Any>(created.order.id))
        val activity = launch(null)
        activity.shows("1 pedido de outro dia continua aberto.", "Foi entregue")
        activity.click("Foi entregue")
        activity.shows("O pedido #1 foi entregue?", "A venda já está no dia em que você aceitou. Se algum não saiu, cancele no próprio pedido.")
        assertEquals("um toque sozinho não vende nada", OrderStatus.ACCEPTED, runBlocking { OrderStore(db).order(created.order.id) }?.order?.status)
        activity.click("Sim, foi entregue")
        assertEquals(OrderStatus.DELIVERED, awaitDb({ OrderStore(db).order(created.order.id) }, { it?.order?.status == OrderStatus.DELIVERED })?.order?.status)
        activity.shows("Pedido antigo encerrado."); activity.doesNotShow("continua aberto")
    }

    /** Fechou à noite e abriu no outro dia: o total e o pedido de ontem continuam ao alcance de um toque. */
    @Test
    @Config(qualifiers = "w360dp-h1400dp")
    fun `last sales day shows its total and opens its orders`() {
        val ontem = fixedNow - 86_400_000L
        val criado = runBlocking { createAnaCashOrder(em = ontem) }
        runBlocking { for (passo in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) OrderStore(db).moveStatus(criado.order.id, passo, ontem + 60_000L) }

        val activity = launch(null)
        activity.shows("Nenhum pedido em andamento", "Ontem, quarta 16", "1 pedido · R$ 89,90", "Ver")
        activity.click("Ver")
        activity.shows("Quarta, 16 de dezembro", "Pix R$ 0 · Cartão R$ 0 · Dinheiro R$ 89,90", "1 entrega · R$ 6 de taxa", "Das 6h de quarta às 6h de quinta.", "Ana Paula", "Fechar")
        activity.click("Ana Paula")
        activity.shows("Rua das Flores, 120")
        activity.doesNotShow("Voltar para a fila")
    }

    @Test
    @Config(qualifiers = "w360dp-h1400dp")
    fun `first day of use has no last sales day`() {
        val activity = launch(null)
        activity.shows("Nenhum pedido em andamento")
        activity.doesNotShow("Ver")
    }

    @Test
    fun `reject asks confirmation and cancels with reason`() {
        val created = runBlocking { createAnaCashOrder() }

        val activity = launch(null)
        activity.shows("#1", "Recusar")

        activity.click("Recusar")
        activity.shows("Recusar o pedido #1?", "Acabou um item", "Cozinha cheia", "Não entregamos nesse endereço", "Outro motivo", "Sem avisar o cliente", "Voltar")
        activity.shows("Ao escolher, o pedido é cancelado na hora e não volta. Se escolher um motivo, o WhatsApp abre com o recado pronto.")

        // Enquanto não confirmar no diálogo, o pedido permanece NEW no banco.
        assertEquals(OrderStatus.NEW, runBlocking { OrderStore(db).order(created.order.id)?.order?.status })

        activity.click("Sem avisar o cliente")

        val cancelled = awaitDb({ OrderStore(db).order(created.order.id) }) {
            it?.order?.status == OrderStatus.CANCELLED
        }
        assertEquals(OrderStatus.CANCELLED, cancelled?.order?.status)
        assertEquals(REJECT_CANCEL_REASON, cancelled?.order?.cancelReason)
        assertEquals("Recusado pela casa", cancelled?.order?.cancelReason)
        activity.shows("Pedido #1 cancelado.")
        assertTrue("sem avisar não guarda recado nenhum", runBlocking { db.dao().outboxMessages().none { it.state == ManualNotifyEcho.STATE } })
    }

    @Test
    fun `reject with a reason cancels and opens whatsapp with the message ready`() {
        val created = runBlocking { createAnaCashOrder() }
        val activity = launch(null)
        activity.shows("#1", "Recusar"); activity.click("Recusar")
        activity.shows("Acabou um item"); activity.click("Acabou um item")

        val started = activity.awaitStartedActivity()
        val texto = requireNotNull(Uri.parse(started.dataString).getQueryParameter("text"))
        assertEquals("*Seu pedido #1 foi cancelado.*\n\n" + MotivoDaRecusa.ACABOU.frase, texto)
        assertTrue(started.dataString!!.startsWith("https://wa.me/5534999990000"))
        val pedido = runBlocking { OrderStore(db).order(created.order.id) }!!.order
        assertEquals(OrderStatus.CANCELLED, pedido.status); assertEquals("Acabou um item", pedido.cancelReason)
        // O robô sabe que esse texto é da casa e continua atendendo a conversa.
        assertEquals(listOf(texto), runBlocking { db.dao().outboxMessages().filter { it.state == ManualNotifyEcho.STATE }.map { it.body } })
    }

    @Test
    fun `the refusal message only promises a refund on pix and skips the address reason on pickup`() {
        val pix = runBlocking { createAnaCashOrder() }.order.copy(paymentMethod = PaymentMethod.PIX, cashChangeForCents = null)
        assertTrue(recadoDaRecusa(pix, MotivoDaRecusa.CHEIA).endsWith("Se você já fez o Pix, responda aqui para a casa devolver o valor."))
        assertFalse("Pix" in recadoDaRecusa(pix.copy(paymentMethod = PaymentMethod.CASH), MotivoDaRecusa.CHEIA))
        for (retirada in listOf(true, false)) assertTrue("quem pediu o cancelamento não lê desculpa", "como você pediu" in MotivoDaRecusa.para(retirada).single { it == MotivoDaRecusa.CLIENTE }.frase)
        assertFalse(MotivoDaRecusa.LONGE in MotivoDaRecusa.para(pickup = true)); assertTrue(MotivoDaRecusa.LONGE in MotivoDaRecusa.para(pickup = false))
    }

    @Test
    fun `notify customer records echo and opens whatsapp business`() {
        val created = runBlocking {
            val order = createAnaCashOrder()
            val store = OrderStore(db)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L) is StatusChangeResult.Moved)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.OUT_FOR_DELIVERY, fixedNow - 30_000L) is StatusChangeResult.Moved)
            requireNotNull(store.order(order.order.id))
        }

        val activity = launch(null)
        activity.shows("SAIU PARA ENTREGA", "Ana Paula", "Avisar cliente no WhatsApp")

        activity.click("Avisar cliente no WhatsApp")

        val started = activity.awaitStartedActivity()
        val expectedBody = OrderMessages.customerDispatchText(created, withEmojis = true)

        val manualRows = awaitDb({ db.dao().outboxMessages().filter { it.state == ManualNotifyEcho.STATE } }) {
            it.isNotEmpty()
        }
        assertEquals(1, manualRows.size)
        assertEquals(chatAna, manualRows.single().conversationId)
        assertEquals(expectedBody, manualRows.single().body)

        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(WHATSAPP_BUSINESS_PACKAGE, started.`package`)
        val dataUrl = requireNotNull(started.dataString)
        assertTrue("esperava wa.me com 5534999990000; veio $dataUrl", dataUrl.startsWith("https://wa.me/5534999990000"))
        assertEquals(expectedBody, Uri.parse(dataUrl).getQueryParameter("text"))
    }

    @Test
    fun `notify for order without client keeps no text and uses no number`() {
        val created = runBlocking {
            val order = createAnaCashOrder("ord-sem-cliente")
            val store = OrderStore(db)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L) is StatusChangeResult.Moved)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.OUT_FOR_DELIVERY, fixedNow - 30_000L) is StatusChangeResult.Moved)
            // Revisão Opus T3, M3: pedido cuja ficha de cliente sumiu (clientId nulo) é tratado como apagado.
            db.openHelper.writableDatabase.execSQL("UPDATE orders SET clientId = NULL WHERE id = ?", arrayOf<Any>(order.order.id))
            requireNotNull(store.order(order.order.id))
        }
        assertEquals(null, created.order.clientId)
        assertTrue(created.order.conversationId != null)

        val startedIntents = mutableListOf<Intent>()
        val recordingContext = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) {
                startedIntents += intent
            }
        }
        val outcome = runBlocking { notifyCustomer(recordingContext, db, created, withEmojis = true) }

        assertEquals(NotifyOutcome.OPENED_SHARE, outcome)
        val manualRows = runBlocking { db.dao().outboxMessages().filter { it.state == ManualNotifyEcho.STATE } }
        assertTrue("pedido sem cliente não pode ter texto guardado; veio $manualRows", manualRows.isEmpty())
        val started = startedIntents.single()
        assertEquals(Intent.ACTION_SEND, started.action)
        assertEquals(null, started.dataString)
    }

    @Test
    fun `notify for erased client keeps no text and uses no number`() {
        val created = runBlocking {
            val order = createAnaCashOrder()
            val store = OrderStore(db)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L) is StatusChangeResult.Moved)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.OUT_FOR_DELIVERY, fixedNow - 30_000L) is StatusChangeResult.Moved)
            // A cliente pediu APAGAR com o pedido ainda em entrega: o pedido segue com conversa e telefone.
            val clientId = requireNotNull(order.order.clientId)
            val client = requireNotNull(db.dao().client(clientId))
            db.dao().saveClient(client.copy(anonymizedAt = fixedNow - 10_000L))
            requireNotNull(store.order(order.order.id))
        }
        assertTrue(created.order.conversationId != null)

        val startedIntents = mutableListOf<Intent>()
        val recordingContext = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) {
                startedIntents += intent
            }
        }
        val outcome = runBlocking { notifyCustomer(recordingContext, db, created, withEmojis = true) }

        assertEquals(NotifyOutcome.OPENED_SHARE, outcome)
        val manualRows = runBlocking { db.dao().outboxMessages().filter { it.state == ManualNotifyEcho.STATE } }
        assertTrue("cliente apagada não pode ter texto guardado; veio $manualRows", manualRows.isEmpty())
        val started = startedIntents.single()
        assertEquals(Intent.ACTION_SEND, started.action)
        assertTrue("não pode usar o número de quem pediu para apagar", started.dataString == null)
    }

    @Test
    fun `notify without phone and conversation shares without echo`() {
        val created = runBlocking {
            val order = createOrderWithoutPhoneOrConversation()
            val store = OrderStore(db)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L) is StatusChangeResult.Moved)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.OUT_FOR_DELIVERY, fixedNow - 30_000L) is StatusChangeResult.Moved)
            requireNotNull(store.order(order.order.id))
        }

        val activity = launch(null)
        activity.shows("SAIU PARA ENTREGA", "Cliente removido", "Avisar cliente no WhatsApp")

        activity.click("Avisar cliente no WhatsApp")

        val started = activity.awaitStartedActivity()
        val expectedBody = OrderMessages.customerDispatchText(created, withEmojis = true)

        val manualRows = runBlocking { db.dao().outboxMessages().filter { it.state == ManualNotifyEcho.STATE } }
        assertTrue("sem conversa não deve gravar eco MANUAL_NOTIFY; veio $manualRows", manualRows.isEmpty())

        assertEquals(Intent.ACTION_SEND, started.action)
        assertEquals("text/plain", started.type)
        assertEquals(WHATSAPP_BUSINESS_PACKAGE, started.`package`)
        assertEquals(expectedBody, started.getStringExtra(Intent.EXTRA_TEXT))

        // Sem WhatsApp Business instalado (ActivityNotFoundException), notifyCustomer devolve WHATSAPP_MISSING.
        val missingWhatsAppContext = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) {
                throw ActivityNotFoundException("WhatsApp Business ausente")
            }
        }
        val missingOutcome = runBlocking {
            notifyCustomer(missingWhatsAppContext, db, created, withEmojis = true)
        }
        assertEquals(NotifyOutcome.WHATSAPP_MISSING, missingOutcome)
    }

    @Test
    fun `restaurant order shows note, swap and pickup from card to retirado`() {
        val created = runBlocking { createAnaCashOrder() }
        db.openHelper.writableDatabase.execSQL(
            "UPDATE orders SET recebimento = 'RETIRADA', observacao = 'cortar em 12', deliveryFeeCents = 0, totalCents = subtotalCents, neighborhoodName = '', deliveryAddress = '', deliveryReference = '' WHERE id = ?",
            arrayOf<Any>(created.order.id),
        )
        val activity = launch(null)
        activity.shows("RETIRADA NA CASA", "Observação do cliente", "cortar em 12", "Aceitar")
        activity.click("Ana Paula")
        activity.shows("O cliente vem buscar", "Dinheiro · separar troco de R$ 16,10", "Retirado")
        activity.click("Aceitar")
        awaitDb({ OrderStore(db).order(created.order.id) }, { it?.order?.status == OrderStatus.ACCEPTED })
        activity.shows("Mandar para a cozinha", "Pronto para retirar")
        activity.doesNotShow("Mandar ao entregador", "Saiu para entrega")
        val relogio = shadowOf(android.os.Looper.getMainLooper())
        relogio.idleFor(java.time.Duration.ofSeconds(1))
        activity.click("Pronto para retirar")
        awaitDb({ OrderStore(db).order(created.order.id) }, { it?.order?.status == OrderStatus.OUT_FOR_DELIVERY })
        // O segundo toque da pressa cai em "Retirado", no mesmo lugar: não vale. O relógio anda pouco de propósito.
        var voltas = 0
        while (!activity.temBotao("Retirado") && voltas++ < 200) { Thread.sleep(10); relogio.idleFor(java.time.Duration.ofMillis(1)) }
        assertTrue("o botão mudou de etapa", activity.temBotao("Retirado"))
        activity.click("Retirado")
        activity.shows("Pedido #1 pronto para retirar.")
        assertEquals("o toque repetido não encerra o pedido", OrderStatus.OUT_FOR_DELIVERY, runBlocking { OrderStore(db).order(created.order.id) }?.order?.status)
        relogio.idleFor(java.time.Duration.ofSeconds(1))
        activity.click("Retirado")
        assertEquals(OrderStatus.DELIVERED, awaitDb({ OrderStore(db).order(created.order.id) }, { it?.order?.status == OrderStatus.DELIVERED })?.order?.status)
    }

    @Test
    fun `hurried second tap never closes the order`() {
        assertTrue(toqueRepetido(agora = 1_300, mudouEm = 1_000)); assertFalse(toqueRepetido(agora = 1_800, mudouEm = 1_000))
        assertFalse("folha recém-aberta", toqueRepetido(agora = 1_000, mudouEm = null))
    }

    @Test
    // Tela alta: a faixa do que falta na casa empurra "Em preparo" para fora da lista, que só monta o que cabe.
    @Config(sdk = [34], qualifiers = "w360dp-h1600dp")
    fun `accepted order leaves the tray and still says the client has another one open`() {
        val (primeiro, segundo) = runBlocking {
            // Só quem já recebeu um pedido pode ter dois abertos.
            val antigo = createAnaCashOrder("ord-0", twoMinutesBeforeNow - 120_000L).order.id
            for (passo in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) assertTrue(OrderStore(db).moveStatus(antigo, passo, twoMinutesBeforeNow - 90_000L) is StatusChangeResult.Moved)
            createAnaCashOrder("ord-1", twoMinutesBeforeNow - 60_000L) to createAnaCashOrder("ord-2")
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        for (o in listOf(primeiro, segundo)) assertTrue(OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CREATED, o.order.id, o.order.orderNumber, "Ana", 2_200L, "Centro")))
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        fun naBandeja() = manager.activeNotifications.mapNotNull { it.tag }.toSet()
        val activity = launch(null)
        activity.shows("#2", "#3")
        assertEquals(setOf("novo:${primeiro.order.id}", "novo:${segundo.order.id}"), naBandeja())

        runBlocking { assertTrue(OrderStore(db).moveStatus(segundo.order.id, OrderStatus.ACCEPTED, fixedNow) is StatusChangeResult.Moved) }
        activity.shows("EM PREPARO", "OUTRO PEDIDO ABERTO: #2", "OUTRO PEDIDO ABERTO: #3")
        assertEquals("só o que ainda espera", setOf("novo:${primeiro.order.id}"), naBandeja())
        runBlocking { OrderStore(db).moveStatus(primeiro.order.id, OrderStatus.CANCELLED, fixedNow) }
        var voltas = 0
        while (texts(activity).any { "OUTRO PEDIDO ABERTO" in it } && voltas++ < 40) { Thread.sleep(25); settle() }
        activity.doesNotShow("OUTRO PEDIDO ABERTO: #2")
    }

    @Test
    fun `forgotten pickups are not called delivered`() {
        val entrega = runBlocking { createAnaCashOrder() }.order; val retirada = entrega.copy(id = "r", recebimento = com.barberflow.app.cardapio.Recebimento.RETIRADA)
        assertEquals("Foram retirados", textoDosEsquecidos(listOf(retirada, retirada))); assertEquals("Foi retirado", textoDosEsquecidos(listOf(retirada)))
        assertEquals("Foram entregues", textoDosEsquecidos(listOf(entrega, entrega))); assertEquals("Já saíram", textoDosEsquecidos(listOf(entrega, retirada)))
    }

    @Test
    fun `delivered button in sheet moves dispatched order to delivered`() {
        val created = runBlocking {
            val order = createAnaCashOrder()
            val store = OrderStore(db)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L) is StatusChangeResult.Moved)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.OUT_FOR_DELIVERY, fixedNow - 30_000L) is StatusChangeResult.Moved)
            requireNotNull(store.order(order.order.id))
        }

        val activity = launch(null)
        activity.shows("SAIU PARA ENTREGA", "Ana Paula")
        activity.click("Ana Paula")
        activity.shows("Entregue", "Mandar ao entregador", "Avisar cliente")

        // Diretor da Fase 4, achado C: o botão "Entregue" não tinha prova nenhuma.
        activity.click("Entregue")
        val stored = awaitDb({ OrderStore(db).order(created.order.id) }, { it?.order?.status == OrderStatus.DELIVERED })
        assertEquals(OrderStatus.DELIVERED, stored?.order?.status)
    }

    @Test
    fun `order detail sheet tells the client it was accepted, shares with courier and cancels with confirmation`() {
        val created = runBlocking {
            val order = createAnaCashOrder()
            val store = OrderStore(db)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L) is StatusChangeResult.Moved)
            requireNotNull(store.order(order.order.id))
        }

        val activity = launch(null)
        activity.shows("EM PREPARO", "Ana Paula")

        activity.click("Ana Paula")
        activity.shows(
            "✓ Novo",
            "Em preparo",
            "Saiu",
            "Entregue",
            "Dinheiro · levar troco de R$ 10,10",
            "CONFERIR DOCUMENTO com foto na entrega: tem bebida alcoólica.",
            "Saiu para entrega",
            "Mandar ao entregador",
            "Avisar cliente",
            "Cancelar pedido",
        )
        activity.click("Avisar cliente")
        val aceito = activity.awaitStartedActivity()
        assertEquals(OrderMessages.customerAcceptedText(created, zone, fixedNow), requireNotNull(aceito.data).getQueryParameter("text"))

        activity.click("Mandar ao entregador")
        val chooserIntent = activity.awaitStartedActivity()
        assertEquals(Intent.ACTION_CHOOSER, chooserIntent.action)
        assertEquals("Mandar ao entregador", chooserIntent.getStringExtra(Intent.EXTRA_TITLE))
        @Suppress("DEPRECATION")
        val innerIntent = chooserIntent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(innerIntent)
        assertEquals(Intent.ACTION_SEND, innerIntent!!.action)
        assertEquals("text/plain", innerIntent.type)
        assertNull("compartilhamento com entregador não deve fixar pacote", innerIntent.`package`)
        assertEquals(
            OrderMessages.courierText(created, withEmojis = true, zone = zone),
            innerIntent.getStringExtra(Intent.EXTRA_TEXT),
        )

        activity.click("Mandar para a cozinha")
        val cozinha = activity.awaitStartedActivity()
        assertEquals("Mandar para a cozinha", cozinha.getStringExtra(Intent.EXTRA_TITLE))
        @Suppress("DEPRECATION")
        assertEquals(OrderMessages.kitchenText(created, zone), cozinha.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getStringExtra(Intent.EXTRA_TEXT))

        activity.click("Falar com o cliente")
        val conversa = activity.awaitStartedActivity()
        assertEquals("https://wa.me/5534999990000", conversa.dataString); assertEquals(WHATSAPP_BUSINESS_PACKAGE, conversa.`package`)
        // A casa corrigiu o telefone no cadastro depois do pedido: sem número na conversa, é ele que vai ao cliente e ao entregador.
        runBlocking { db.dao().saveClient(db.dao().client(created.order.clientId!!)!!.copy(phone = "(34) 98888-7777")) }
        activity.click("Falar com o cliente")
        assertEquals("https://wa.me/5534988887777", activity.awaitStartedActivity().dataString)
        activity.click("Mandar ao entregador")
        @Suppress("DEPRECATION")
        val paraAMotoDoCadastro = activity.awaitStartedActivity().getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(paraAMotoDoCadastro, "98888-7777" in paraAMotoDoCadastro && "99999-0000" !in paraAMotoDoCadastro)
        // Pediu de outro número: o aviso e o texto do entregador usam a conversa do pedido, não o cadastro.
        runBlocking {
            db.dao().saveMessagingBinding(MessagingBindingEntity(chatAna, "Ana Zap", "cli-ana", paused = false, lastSeenAt = fixedNow, detectedPhone = "5534977776666"))
        }
        activity.click("Falar com o cliente")
        assertEquals("https://wa.me/5534977776666", activity.awaitStartedActivity().dataString)
        activity.click("Mandar ao entregador")
        @Suppress("DEPRECATION")
        val paraAMoto = activity.awaitStartedActivity().getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(paraAMoto, "97777-6666" in paraAMoto && "98888-7777" !in paraAMoto)

        activity.click("Saiu para entrega")
        val dispatched = awaitDb({ OrderStore(db).order(created.order.id) }) {
            it?.order?.status == OrderStatus.OUT_FOR_DELIVERY
        }
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, dispatched?.order?.status)
        activity.shows("Pedido #1 saiu para entrega.", "✓ Em preparo")
        var waitTries = 0
        while (activity.isButtonDisabled("Avisar cliente") && waitTries++ < 40) {
            Thread.sleep(25)
            settle()
        }
        assertFalse("Avisar cliente deve habilitar após Saiu", activity.isButtonDisabled("Avisar cliente"))

        activity.click("Cancelar pedido")
        activity.shows("Cancelar o pedido #1?", "Acabou um item", "Sem avisar o cliente")
        activity.click("Sem avisar o cliente")

        val cancelled = awaitDb({ OrderStore(db).order(created.order.id) }) {
            it?.order?.status == OrderStatus.CANCELLED
        }
        assertEquals(OrderStatus.CANCELLED, cancelled?.order?.status)
        activity.shows("Pedido #1 cancelado. Avise o entregador.")
    }

    @Test
    fun `closing only today stops RoomLojaRepository from receiving and opening restores it`() {
        val lojaRepo = RoomLojaRepository(db)
        assertTrue(runBlocking { lojaRepo.loja("cli-ana", fixedNow).recebendo })

        val activity = launch(null)
        activity.shows("Casa aberta", "Pizzas valendo até 23h", "Entrega 30 a 45 min", "Pausar")

        activity.click("Casa aberta")
        activity.shows("Fechar a casa?", "Só hoje, até as 6h", "Até eu abrir", "Cancelar")
        activity.click("Só hoje, até as 6h")

        val closed = awaitDb({ lojaRepo.loja("cli-ana", fixedNow).recebendo }) { !it }
        assertFalse(closed)
        assertEquals("2026-12-17", runBlocking { db.restaurante().casa()?.fechadaPelaCasa })
        activity.shows("Casa fechada", "Fechada só hoje, volta às 6h", "Abrir a casa")
        activity.doesNotShow("Pausar")

        // Reabrir dentro do horário devolve "Casa aberta." e o robô volta a receber.
        activity.click("Abrir a casa")
        val reopened = awaitDb({ lojaRepo.loja("cli-ana", fixedNow).recebendo }) { it }
        assertTrue(reopened)
        activity.shows("Casa aberta.", "Casa aberta", "Pizzas valendo até 23h")

        // Reabrir fora do horário libera a casa e avisa que abre no próximo horário.
        val morningNow = ZonedDateTime.of(
            LocalDate.of(2026, 12, 17),
            LocalTime.of(8, 0),
            zone,
        ).toInstant().toEpochMilli()
        pedidosNowEpochMs = { morningNow }
        runBlocking { RoomCasaRepository(db).fechar(soHoje = false, agora = java.time.Instant.ofEpochMilli(morningNow)) }
        val morning = relaunch(null)
        morning.shows("Casa fechada", "Fechada até você abrir")
        morning.click("Casa fechada")
        val cleared = awaitDb({ db.restaurante().casa()?.fechadaPelaCasa }) { it == null }
        assertNull(cleared)
        morning.shows("Casa liberada. Abre no próximo horário.", "Fora do horário", "Pizzas abrem hoje às 18h")
    }

    @Test
    fun `pausing 30 minutes stops RoomLojaRepository and voltar a receber restores it`() {
        val lojaRepo = RoomLojaRepository(db)
        assertTrue(runBlocking { lojaRepo.loja("cli-ana", fixedNow).recebendo })

        val activity = launch(null)
        activity.shows("Casa aberta", "Pausar")

        activity.click("Pausar")
        activity.shows("30 minutos", "1 hora", "Até eu voltar", "Cancelar")
        activity.click("30 minutos")

        val paused = awaitDb({ lojaRepo.loja("cli-ana", fixedNow).recebendo }) { !it }
        assertFalse(paused)
        val expectedUntil = fixedNow + 30L * 60_000L
        assertEquals(expectedUntil, runBlocking { db.restaurante().casa()?.pausadaAte })
        assertTrue(
            "ao fim dos 30 minutos a loja já volta a receber",
            runBlocking { lojaRepo.loja("cli-ana", expectedUntil).recebendo },
        )
        activity.shows("Pedidos pausados", "Pausado até 22h10", "Voltar a receber")
        activity.doesNotShow("Pausar")

        // A etiqueta oferece voltar antes de fechar (incluindo escolher o dia da volta).
        activity.click("Pedidos pausados")
        activity.shows("O robô não está recebendo pedidos.", "Fechar só hoje, até as 6h", "Fechar até eu abrir", "Escolher o dia da volta", "Cancelar")
        activity.doesNotShow("Fechar a casa?")
        activity.click("Cancelar")

        activity.click("Voltar a receber")
        val resumed = awaitDb({ lojaRepo.loja("cli-ana", fixedNow).recebendo }) { it }
        assertTrue(resumed)
        assertNull(runBlocking { db.restaurante().casa()?.pausadaAte })
        activity.shows("Casa aberta", "Pizzas valendo até 23h", "Pausar")
    }

    @Test
    fun `extra minutes change what the robot promises until the shift ends`() {
        val lojaRepo = RoomLojaRepository(db)
        val normal = runBlocking { lojaRepo.loja("cli-ana", fixedNow) }
        val activity = launch(null)
        activity.shows("+15 min", "+30 min"); activity.doesNotShow("Tirar os")

        activity.click("+15 min")
        awaitDb({ db.restaurante().casa()?.atrasoMinutes }) { it == 15 }
        activity.shows("Pedidos novos com 15 min a mais até o fim deste horário.", "Tirar os 15 min a mais"); activity.doesNotShow("Quem já pediu")
        runBlocking { createAnaCashOrder() }; activity.shows("Ana Paula")
        activity.click("+30 min")
        awaitDb({ db.restaurante().casa()?.atrasoMinutes }) { it == 45 }
        activity.shows("Pedidos novos com 45 min a mais até o fim deste horário. Quem já pediu continua com a hora que recebeu.")
        val apertada = runBlocking { lojaRepo.loja("cli-ana", fixedNow) }
        assertEquals(normal.entrega?.comAtraso(45), apertada.entrega); assertEquals(normal.retirada?.comAtraso(45), apertada.retirada)
        val fim = runBlocking { db.restaurante().casa()?.atrasoAte }!!
        assertEquals("no fim do turno o prazo volta sozinho", normal.entrega, runBlocking { lojaRepo.loja("cli-ana", fim) }.entrega)

        activity.shows("Tirar os 45 min a mais"); activity.click("Tirar os 45 min a mais")
        awaitDb({ db.restaurante().casa()?.atrasoMinutes }) { it == 0 }
        assertEquals(normal.entrega, runBlocking { lojaRepo.loja("cli-ana", fixedNow) }.entrega)
    }

    @Test
    fun `pause that ends with its window open closes the window instead of offering to close the house`() {
        runBlocking { RoomCasaRepository(db).pausar(java.time.Instant.ofEpochMilli(fixedNow + 30L * 60_000L)) }
        val activity = launch(null)
        activity.shows("Pedidos pausados")
        activity.click("Pedidos pausados")
        activity.shows("Fechar até eu abrir")

        runBlocking { RoomCasaRepository(db).voltarDaPausa() }
        activity.shows("Casa aberta")
        activity.doesNotShow("Fechar até eu abrir", "Fechar a casa?", "Só hoje, até as 6h")
        activity.click("Casa aberta")
        activity.shows("Fechar a casa?", "Só hoje, até as 6h")
    }

    @Test
    fun `repeated tap on pause and close options writes only once`() {
        val sqlDb = db.openHelper.writableDatabase
        sqlDb.execSQL("CREATE TABLE _write_log (n INTEGER)")
        sqlDb.execSQL("CREATE TRIGGER _count_rest_ins AFTER INSERT ON restaurante BEGIN INSERT INTO _write_log VALUES (1); END")
        sqlDb.execSQL("CREATE TRIGGER _count_rest_upd AFTER UPDATE ON restaurante BEGIN INSERT INTO _write_log VALUES (1); END")
        fun countWrites(): Int = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM _write_log").use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }

        val activity = launch(null)
        activity.shows("Pausar")
        activity.click("Pausar")
        activity.shows("30 minutos")

        val pauseOption = roots(activity).asReversed().flatMap { it.walk().toList() }.first { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "30 minutos" } }
        }
        val pauseAction = pauseOption.config[SemanticsActions.OnClick].action!!
        pauseAction.invoke()
        runCatching { pauseAction.invoke() }
        settle()

        awaitDb({ db.restaurante().casa()?.pausadaAte }) { it != null }
        repeat(10) {
            Thread.sleep(25)
            settle()
        }
        assertEquals("toque repetido em pausar só pode gravar uma vez", 1, countWrites())

        sqlDb.execSQL("DELETE FROM _write_log")
        activity.shows("Pedidos pausados")
        activity.click("Pedidos pausados")
        activity.shows("O robô não está recebendo pedidos.", "Fechar até eu abrir")
        val closeOption = roots(activity).asReversed().flatMap { it.walk().toList() }.first { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Fechar até eu abrir" } }
        }
        val closeAction = closeOption.config[SemanticsActions.OnClick].action!!
        closeAction.invoke()
        runCatching { closeAction.invoke() }
        settle()

        awaitDb({ db.restaurante().casa()?.fechadaPelaCasa }) { it == RestauranteEntity.SEMPRE }
        repeat(10) {
            Thread.sleep(25)
            settle()
        }
        assertEquals("toque repetido em fechar só pode gravar uma vez", 1, countWrites())
    }

    @Test
    fun `write failure shows error and keeps stored house state on screen`() {
        val sqlDb = db.openHelper.writableDatabase
        sqlDb.execSQL("CREATE TRIGGER _fail_rest_upd BEFORE UPDATE ON restaurante BEGIN SELECT RAISE(ABORT, 'falha'); END")

        val activity = launch(null)
        activity.shows("Casa aberta", "Pizzas valendo até 23h")
        activity.click("Casa aberta")
        activity.click("Só hoje, até as 6h")

        activity.shows(
            "Não foi possível salvar. Seus dados anteriores foram preservados.",
            "Casa aberta",
            "Pizzas valendo até 23h",
        )
        assertTrue(runBlocking { RoomLojaRepository(db).loja("cli-ana", fixedNow).recebendo })
    }

    @Test
    fun `without menu or corrupted menu chip does nothing`() {
        runBlocking { db.restaurante().salvar(RestauranteEntity(cardapioJson = null)) }
        val empty = launch(null)
        empty.shows("Sem cardápio", "Monte o cardápio para o robô vender")
        assertTrue("chip Sem cardápio deve ficar desabilitado", empty.isButtonDisabled("Sem cardápio"))
        empty.doesNotShow("Pausar")

        runBlocking { db.restaurante().salvar(RestauranteEntity(cardapioJson = "{estragado")) }
        val broken = relaunch(null)
        broken.shows("Cardápio com problema", "O cardápio não abriu. Veja a aba Cardápio.")
        assertTrue("chip Cardápio com problema deve ficar desabilitado", broken.isButtonDisabled("Cardápio com problema"))
        broken.doesNotShow("Pausar")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h1600dp")
    fun `order action buttons meet 48dp height and stack above 1_5 font scale`() {
        runBlocking {
            createAnaCashOrder()
            val marcos = createMarcosPixOrder()
            val store = OrderStore(db)
            assertTrue(store.moveStatus(marcos.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L) is StatusChangeResult.Moved)
            assertTrue(store.moveStatus(marcos.order.id, OrderStatus.OUT_FOR_DELIVERY, fixedNow - 30_000L) is StatusChangeResult.Moved)
        }

        fun buttonNode(activity: ShellTestActivity, label: String) =
            roots(activity).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
                node.config.contains(SemanticsActions.OnClick) &&
                    node.walk().any { child ->
                        child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                    }
            } ?: error("nenhum botão '$label' na tela; tem: ${texts(activity)}")

        fun heightDp(activity: ShellTestActivity, label: String): Float =
            buttonNode(activity, label).boundsInRoot.height / activity.resources.displayMetrics.density

        val normal = launch(null)
        normal.shows("Recusar", "Aceitar", "Avisar cliente no WhatsApp")
        for (label in listOf("Recusar", "Aceitar", "Avisar cliente no WhatsApp")) {
            val h = heightDp(normal, label)
            assertTrue("'$label' precisa de no mínimo 48 dp; veio $h", h >= 47.5f)
        }
        val recusarNormal = buttonNode(normal, "Recusar")
        val aceitarNormal = buttonNode(normal, "Aceitar")
        assertEquals(
            "em escala normal Recusar e Aceitar ficam na mesma linha",
            recusarNormal.boundsInRoot.top,
            aceitarNormal.boundsInRoot.top,
            2f,
        )

        try {
            ShellTestActivity.fontScale = 1.6f
            val grande = relaunch(null)
            grande.shows("Recusar", "Aceitar", "Avisar cliente no WhatsApp")
            for (label in listOf("Recusar", "Aceitar", "Avisar cliente no WhatsApp")) {
                val h = heightDp(grande, label)
                assertTrue("'$label' com letra grande precisa de no mínimo 48 dp; veio $h", h >= 47.5f)
            }
            val aceitarGrande = buttonNode(grande, "Aceitar")
            val recusarGrande = buttonNode(grande, "Recusar")
            assertTrue(
                "acima de 1,5x Recusar empilha abaixo de Aceitar",
                recusarGrande.boundsInRoot.top >= aceitarGrande.boundsInRoot.bottom - 1f,
            )
        } finally {
            ShellTestActivity.fontScale = null
        }
    }

    @Test
    fun `house in Manaus with device in Sao Paulo keeps badge, cashier, card time, sheet, courier text and robot in agreement`() {
        val previousTimeZone = TimeZone.getDefault()
        val manaus = ZoneId.of("America/Manaus")
        // Quinta 17/12/2026 às 22:30 em Manaus (= 23:30 em São Paulo). A casa aceita até 23h: aberta em Manaus, fechada em SP.
        val nowAt2230Manaus = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(22, 30), manaus).toInstant().toEpochMilli()
        val anaCreatedAt2215Manaus = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(22, 15), manaus).toInstant().toEpochMilli()
        // 05:30 em Manaus (= 06:30 em SP): antes da virada das 06:00 em Manaus (ontem), mas depois das 06:00 em SP (hoje).
        val marcosCreatedAt0530Manaus = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(5, 30), manaus).toInstant().toEpochMilli()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"))
            pedidosNowEpochMs = { nowAt2230Manaus }

            val createdAna = runBlocking {
                db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = manaus.id))
                val store = OrderStore(db)
                val ana = createAnaCashOrder(em = anaCreatedAt2215Manaus)
                assertTrue(store.moveStatus(ana.order.id, OrderStatus.ACCEPTED, anaCreatedAt2215Manaus + 60_000L) is StatusChangeResult.Moved)
                val marcos = createMarcosPixOrder(em = marcosCreatedAt0530Manaus)
                assertTrue(store.moveStatus(marcos.order.id, OrderStatus.ACCEPTED, marcosCreatedAt0530Manaus + 60_000L) is StatusChangeResult.Moved)
                assertTrue(store.moveStatus(marcos.order.id, OrderStatus.OUT_FOR_DELIVERY, marcosCreatedAt0530Manaus + 120_000L) is StatusChangeResult.Moved)
                assertTrue(store.moveStatus(marcos.order.id, OrderStatus.DELIVERED, marcosCreatedAt0530Manaus + 180_000L) is StatusChangeResult.Moved)
                requireNotNull(store.order(ana.order.id))
            }

            // Efeito no robô: 22:30 em Manaus ainda é horário da casa.
            assertTrue(runBlocking { RoomLojaRepository(db).loja("cli-ana", nowAt2230Manaus).recebendo })

            // Efeito na tela Pedidos: selo, caixa "hoje" (só Ana R$ 89,90; Marcos 05:30 Manaus é de ontem) e hora do cartão (22:15).
            val activity = launch(null)
            activity.shows(
                "Casa aberta",
                "R$ 89,90",
                "Pix R$ 0 · Cartão R$ 0 · Dinheiro R$ 89,90",
                "#1 · 22:15 · EM PREPARO",
                "Ana Paula",
            )
            activity.doesNotShow("Fora do horário", "#1 · 23:15 · EM PREPARO", "R$ 154,90")

            // Folha do pedido e texto ao entregador também usam o fuso de Manaus (22:15, não 23:15 de SP).
            activity.click("Ana Paula")
            activity.shows("#1 · 22:15 · ENTREGA", "Mandar ao entregador")
            assertTrue(
                "folha do pedido não pode mostrar hora de SP (23:15); tem: ${texts(activity)}",
                texts(activity).none { it.contains("23:15") },
            )
            activity.click("Mandar ao entregador")
            val chooser = activity.awaitStartedActivity()
            @Suppress("DEPRECATION")
            val inner = requireNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
            val courierBody = requireNotNull(inner.getStringExtra(Intent.EXTRA_TEXT))
            assertEquals(OrderMessages.courierText(createdAna, withEmojis = true, zone = manaus), courierBody)
            assertTrue("texto ao entregador deve trazer hora de Manaus (22:15); veio: $courierBody", courierBody.contains("(pedido às 22:15)"))
            assertFalse("texto ao entregador não pode trazer hora de SP (23:15)", courierBody.contains("23:15"))
        } finally {
            TimeZone.setDefault(previousTimeZone)
        }
    }

    @Test
    fun `house in Sao Paulo with device in Manaus keeps badge, card time and robot in agreement`() {
        val previousTimeZone = TimeZone.getDefault()
        val saoPaulo = ZoneId.of("America/Sao_Paulo")
        // Quinta 17/12/2026 às 23:30 em São Paulo (= 22:30 em Manaus). A casa aceita até 23h: fechada em SP, aberta em Manaus.
        val nowAt2330Sp = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(23, 30), saoPaulo).toInstant().toEpochMilli()
        val anaCreatedAt2315Sp = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(23, 15), saoPaulo).toInstant().toEpochMilli()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Manaus"))
            pedidosNowEpochMs = { nowAt2330Sp }

            runBlocking {
                db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = saoPaulo.id))
                val ana = createAnaCashOrder(em = anaCreatedAt2315Sp)
                assertTrue(OrderStore(db).moveStatus(ana.order.id, OrderStatus.ACCEPTED, anaCreatedAt2315Sp + 60_000L) is StatusChangeResult.Moved)
            }

            // Efeito no robô: 23:30 em São Paulo já passou do horário da casa.
            assertFalse(runBlocking { RoomLojaRepository(db).loja("cli-ana", nowAt2330Sp).recebendo })

            // Efeito na tela Pedidos: concorda com o robô ("Fora do horário") e mostra 23:15 (SP), não 22:15 (Manaus).
            val activity = launch(null)
            activity.shows("Fora do horário", "#1 · 23:15 · EM PREPARO", "Ana Paula")
            activity.doesNotShow("Casa aberta")
            assertTrue(
                "tela não pode mostrar hora de Manaus (22:15); tem: ${texts(activity)}",
                texts(activity).none { it.contains("22:15") },
            )
        } finally {
            TimeZone.setDefault(previousTimeZone)
        }
    }

    @Test
    fun `new order with client message shows notice on card and sheet and accept keeps working`() {
        val created = runBlocking {
            val order = createAnaCashOrder()
            db.dao().saveMessagingBinding(MessagingBindingEntity(chatAna, "Ana Paula", "cli-ana", paused = false, lastSeenAt = fixedNow))
            db.dao().enqueue(
                OutboxEntity(
                    id = "reply:ev-recado-1",
                    conversationId = chatAna,
                    body = "Já avisei a casa.",
                    deduplicationKey = HumanWaiting.handoffKey(chatAna, twoMinutesBeforeNow + 10_000L, "ev-recado-1"),
                    state = "SENT",
                ),
            )
            order
        }

        val activity = launch(null)
        activity.shows("#1", "Ana Paula", ORDER_MESSAGE_NOTICE, "Recusar", "Aceitar")

        // O aviso não trava nem altera o botão Aceitar; já em preparo, continua visível no cartão e na folha.
        activity.click("Aceitar")
        val accepted = awaitDb({ OrderStore(db).order(created.order.id) }) { it?.order?.status == OrderStatus.ACCEPTED }
        assertEquals(OrderStatus.ACCEPTED, accepted?.order?.status)
        activity.shows("EM PREPARO", ORDER_MESSAGE_NOTICE)

        activity.click("Ana Paula")
        activity.shows("Saiu para entrega")
        // Confere na raiz do topo (a folha aberta), para não confundir com o texto do cartão atrás dela.
        var naFolha = false
        var voltas = 0
        while (!naFolha && voltas++ < 40) {
            naFolha = roots(activity).last().walk()
                .any { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { t -> t.text == ORDER_MESSAGE_NOTICE } }
            if (!naFolha) { Thread.sleep(25); settle() }
        }
        assertTrue("esperava '$ORDER_MESSAGE_NOTICE' na folha do pedido", naFolha)
    }

    @Test
    fun `dispatched order with client message shows notice on card and sheet while order without message and delivered stay silent`() {
        val marcos = runBlocking {
            createAnaCashOrder()
            val marcosOrder = createMarcosPixOrder()
            val store = OrderStore(db)
            assertTrue(store.moveStatus(marcosOrder.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L) is StatusChangeResult.Moved)
            assertTrue(store.moveStatus(marcosOrder.order.id, OrderStatus.OUT_FOR_DELIVERY, fixedNow - 30_000L) is StatusChangeResult.Moved)
            db.dao().saveMessagingBinding(MessagingBindingEntity(chatAna, "Ana Paula", "cli-ana", paused = false, lastSeenAt = fixedNow))
            db.dao().saveMessagingBinding(MessagingBindingEntity(chatMarcos, "Marcos Silva", "cli-marcos", paused = false, lastSeenAt = fixedNow))
            // Handoff posterior ao pedido do Marcos, que já saiu para entrega: deve acender no cartão e na folha.
            db.dao().enqueue(
                OutboxEntity(
                    id = "reply:ev-recado-saiu",
                    conversationId = chatMarcos,
                    body = "Já avisei a casa.",
                    deduplicationKey = HumanWaiting.handoffKey(chatMarcos, fixedNow - 10_000L, "ev-recado-saiu"),
                    state = "SENT",
                ),
            )
            marcosOrder
        }

        val activity = launch(null)
        activity.shows("Ana Paula", "Marcos Silva", "SAIU PARA ENTREGA", ORDER_MESSAGE_NOTICE)

        activity.click("Marcos Silva")
        activity.shows("Entregue")
        var naFolha = false
        var voltas = 0
        while (!naFolha && voltas++ < 40) {
            naFolha = roots(activity).last().walk()
                .any { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { t -> t.text == ORDER_MESSAGE_NOTICE } }
            if (!naFolha) { Thread.sleep(25); settle() }
        }
        assertTrue("esperava '$ORDER_MESSAGE_NOTICE' na folha do pedido na rua", naFolha)

        // Contraexemplo: ao marcar como entregue, o recado apaga na hora.
        activity.click("Entregue")
        val delivered = awaitDb({ OrderStore(db).order(marcos.order.id) }) { it?.order?.status == OrderStatus.DELIVERED }
        assertEquals(OrderStatus.DELIVERED, delivered?.order?.status)
        repeat(4) { Thread.sleep(25); settle() }
        activity.doesNotShow(ORDER_MESSAGE_NOTICE)
    }

    @Test
    fun `erased client still omits phone in courier text even when conversation had detected phone`() {
        val created = runBlocking {
            val order = createAnaCashOrder()
            // O botão do entregador só existe depois de aceitar.
            assertTrue(OrderStore(db).moveStatus(order.order.id, OrderStatus.ACCEPTED, fixedNow) is StatusChangeResult.Moved)
            db.dao().saveMessagingBinding(MessagingBindingEntity(chatAna, "Ana Zap", "cli-ana", paused = false, lastSeenAt = fixedNow, detectedPhone = "5534977776666"))
            db.dao().saveClient(db.dao().client(order.order.clientId!!)!!.copy(anonymizedAt = fixedNow))
            order
        }
        val activity = launch(null)
        activity.click("Ana Paula")
        activity.click("Mandar ao entregador")
        @Suppress("DEPRECATION")
        val paraAMoto = activity.awaitStartedActivity().getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getStringExtra(Intent.EXTRA_TEXT)!!
        assertFalse("cliente apagado não expõe telefone ao entregador: $paraAMoto", "97777-6666" in paraAMoto)
        assertTrue(paraAMoto, "\n*Telefone:* não temos. Se precisar, ligue para a casa.\n" in paraAMoto)
        assertTrue(paraAMoto, "#${created.order.orderNumber}" in paraAMoto)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h1600dp")
    fun `delivered order of today returns to queue from sheet, keeps total and blocks immediate retap on entregue`() {
        val created = runBlocking {
            val order = createAnaCashOrder()
            val store = OrderStore(db)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L) is StatusChangeResult.Moved)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.OUT_FOR_DELIVERY, fixedNow - 30_000L) is StatusChangeResult.Moved)
            assertTrue(store.moveStatus(order.order.id, OrderStatus.DELIVERED, fixedNow - 10_000L) is StatusChangeResult.Moved)
            order
        }

        val activity = launch(null)
        activity.shows("VENDIDO", "R$ 89,90", "Ver todos")
        activity.click("Ver todos")
        activity.shows("Encerrados hoje · 1", "Hoje: 1 entrega · R$ 6 de taxa", "ENTREGUE", "Ana Paula")
        activity.click("Ana Paula")
        activity.shows("Voltar para a fila", "Fechar")

        val relogio = shadowOf(android.os.Looper.getMainLooper())
        relogio.idleFor(Duration.ofSeconds(1))
        activity.click("Voltar para a fila")

        // O botão "Entregue" volta a ocupar o mesmo lugar: um toque imediato não pode encerrar de novo.
        var voltas = 0
        while (!activity.temBotao("Entregue") && voltas++ < 200) {
            Thread.sleep(10)
            relogio.idleFor(Duration.ofMillis(1))
        }
        assertTrue("o botão Entregue precisa voltar na folha", activity.temBotao("Entregue"))
        activity.click("Entregue")
        assertEquals(
            "a trava de 800 ms precisa valer também depois de voltar",
            OrderStatus.OUT_FOR_DELIVERY,
            runBlocking { OrderStore(db).order(created.order.id) }?.order?.status,
        )

        activity.shows(
            "Pedido #1 voltou para a fila.",
            "SAIU PARA ENTREGA",
            "R$ 89,90",
            "Entregue",
            "Mandar ao entregador",
            "Avisar cliente",
            "Cancelar pedido",
        )
        activity.doesNotShow("Voltar para a fila")

        // Passados os 800 ms, entregar de novo funciona normalmente.
        relogio.idleFor(Duration.ofSeconds(1))
        activity.click("Entregue")
        val redelivered = awaitDb({ OrderStore(db).order(created.order.id) }) {
            it?.order?.status == OrderStatus.DELIVERED
        }
        assertEquals(OrderStatus.DELIVERED, redelivered?.order?.status)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h1600dp")
    fun `pickup order returns to pronto para retirar and cancelled order never shows return button`() {
        val (pickup, cancelled) = runBlocking {
            val ana = createAnaCashOrder()
            db.openHelper.writableDatabase.execSQL(
                "UPDATE orders SET recebimento = 'RETIRADA', deliveryFeeCents = 0, totalCents = subtotalCents, neighborhoodName = '', deliveryAddress = '', deliveryReference = '' WHERE id = ?",
                arrayOf<Any>(ana.order.id),
            )
            val store = OrderStore(db)
            assertTrue(store.moveStatus(ana.order.id, OrderStatus.ACCEPTED, fixedNow - 60_000L) is StatusChangeResult.Moved)
            assertTrue(store.moveStatus(ana.order.id, OrderStatus.OUT_FOR_DELIVERY, fixedNow - 30_000L) is StatusChangeResult.Moved)
            assertTrue(store.moveStatus(ana.order.id, OrderStatus.DELIVERED, fixedNow - 10_000L) is StatusChangeResult.Moved)

            val marcos = createMarcosPixOrder()
            assertTrue(store.moveStatus(marcos.order.id, OrderStatus.CANCELLED, fixedNow - 5_000L, "Acabou um item") is StatusChangeResult.Moved)
            ana to marcos
        }

        val activity = launch(null)
        activity.shows("Ver todos")
        activity.click("Ver todos")
        activity.shows("Encerrados hoje · 2", "Marcos Silva", "Ana Paula")
        // Uma retirada e um cancelado: não houve entrega a somar.
        activity.doesNotShow("de taxa"); activity.doesNotShow("sem taxa")

        // Pedido cancelado não mostra "Voltar para a fila".
        activity.click("Marcos Silva")
        activity.shows("Pedido cancelado · Acabou um item", "Fechar")
        activity.doesNotShow("Voltar para a fila")
        activity.click("Fechar")

        // Retirada entregue hoje volta para "PRONTO PARA RETIRAR" com o botão "Retirado".
        activity.click("Ana Paula")
        activity.shows("Voltar para a fila")
        activity.click("Voltar para a fila")

        val reopened = awaitDb({ OrderStore(db).order(pickup.order.id) }) {
            it?.order?.status == OrderStatus.OUT_FOR_DELIVERY
        }
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, reopened?.order?.status)
        assertEquals(OrderStatus.CANCELLED, runBlocking { OrderStore(db).order(cancelled.order.id) }?.order?.status)
        activity.shows(
            "Pedido #1 voltou para a fila.",
            "PRONTO PARA RETIRAR",
            "Retirado",
            "Avisar cliente",
            "Cancelar pedido",
        )
        activity.doesNotShow("Voltar para a fila", "Mandar ao entregador")
        assertTrue(texts(activity).none { "SAIU PARA ENTREGA" in it })
    }

    @Test
    fun `hourly limit pause shows Robo volta as in house timezone and disappears once past`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keysDir = File(context.cacheDir, "pedidos-hourly-${System.nanoTime()}").apply { mkdirs() }
        try {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            val keys = TestKeys(keysDir)
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            val actController = ActivationRuntime.newController(context, keys.verifier)
            runBlocking<Unit> {
                actController.initialize()
                assertEquals(ActivationResult.ACTIVATED, actController.activate(keys.issuer().issue(deviceId)))
                db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Manaus"))
            }
            ActivationRuntime.setForTest(actController)
            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            shadowOf(context.packageManager).installPackage(
                PackageInfo().apply {
                    packageName = WHATSAPP_BUSINESS_PACKAGE
                    applicationInfo = ApplicationInfo().apply {
                        packageName = WHATSAPP_BUSINESS_PACKAGE
                        enabled = true
                    }
                },
            )
            val settings = MessagingSettings(context).apply {
                operationalEnabled = true
                setListenerConnected(true)
                paused = false
                pauseForGlobalHourlyLimit()
            }
            val resumeAt = requireNotNull(settings.hourlyLimitResumeAt())
            val manaus = ZoneId.of("America/Manaus")
            val expectedChip = "Robô volta às ${hora(Instant.ofEpochMilli(resumeAt), manaus)}"
            pedidosNowEpochMs = { System.currentTimeMillis() }

            val activity = launch(null)
            activity.shows(expectedChip)
            activity.doesNotShow("Robô parado")

            // Passada a hora, o chip de volta some sozinho.
            pedidosNowEpochMs = { resumeAt + 1_000L }
            val after = relaunch(null)
            after.doesNotShow(expectedChip)
        } finally {
            ActivationRuntime.resetForTest()
            MessagingSettings(context).setListenerConnected(false)
            keysDir.deleteRecursively()
        }
    }

    @Test
    fun `closed principal menus show Cardapio fechado, reopen single menu directly, open Horarios for two, and keep Fora do horario when another opens`() {
        val casaRepo = RoomCasaRepository(db)

        // 1) Um cardápio principal fechado até abrir (com acompanhante também fechado) -> "Abrir Pizzas" reabre SÓ Pizzas.
        var seqUm = 0
        runBlocking<Unit> {
            val res = casaRepo.mudar { _, _ ->
                val comBebidas = montar(setOf("pizza", "bebidas")) { "u${++seqUm}" }
                val pizzas = comBebidas.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }
                val catP = comBebidas.categorias.first { it.cardapioId == pizzas.id && it.ativa }.id
                val turnos = (1..7).map { dia ->
                    Turno("tu-$dia", pizzas.id, diaIso = dia, aceitaDe = 1080, entregaDe = 1110, aceitaAte = 1380)
                }
                comBebidas.copy(
                    cardapios = comBebidas.cardapios.map { it.copy(fechado = Acabou(null)) },
                    itens = comBebidas.itens + Item("it-u", catP, "Calabresa", precoCents = 4_500L),
                ) to turnos
            }
            assertEquals(ResultadoDaMudanca.Gravada, res)
        }
        val oneClosed = launch(null)
        oneClosed.shows("Cardápio fechado", "Você fechou Pizzas até abrir", "Abrir Pizzas")
        oneClosed.doesNotShow("Fora do horário")

        oneClosed.click("Abrir Pizzas")
        oneClosed.shows("Aberto de novo: Pizzas.", "Casa aberta", "Pizzas valendo até 23h")
        val depoisDeAbrirUm = runBlocking { (casaRepo.cardapio() as com.barberflow.app.adega.data.Guardado.Pronto).cardapio.cardapios }
        assertNull("Pizzas reabriu", depoisDeAbrirUm.first { it.tipo == TipoCardapio.PRINCIPAL }.fechado)
        assertNotNull("acompanhante fechado não foi reaberto junto", depoisDeAbrirUm.first { it.tipo == TipoCardapio.ACOMPANHANTE }.fechado)

        // 2) Um cardápio fechado só hoje -> tocar na etiqueta "Cardápio fechado" também reabre direto.
        runBlocking<Unit> {
            val res = casaRepo.mudar { atual, turnos ->
                atual.copy(cardapios = atual.cardapios.map { it.copy(fechado = Acabou(LocalDate.of(2026, 12, 17))) }) to turnos
            }
            assertEquals(ResultadoDaMudanca.Gravada, res)
        }
        val oneToday = relaunch(null)
        oneToday.shows("Cardápio fechado", "Você fechou Pizzas só hoje, volta às 6h", "Abrir Pizzas")
        oneToday.click("Cardápio fechado")
        oneToday.shows("Aberto de novo: Pizzas.", "Casa aberta")

        // 3) Dois cardápios principais fechados -> "Você fechou todos os cardápios", "Escolher qual abrir" leva a Horários.
        var seq = 0
        runBlocking<Unit> {
            val res = casaRepo.mudar { _, _ ->
                val dois = montar(setOf("marmita", "pizza")) { "d${++seq}" }
                val marmitas = dois.cardapios.first { it.nome.contains("Marmita", ignoreCase = true) }
                val pizzas = dois.cardapios.first { it.nome.contains("Pizza", ignoreCase = true) }
                val catM = dois.categorias.first { it.cardapioId == marmitas.id && it.ativa }.id
                val catP = dois.categorias.first { it.cardapioId == pizzas.id && it.ativa }.id
                val turnos = (1..7).flatMap { dia ->
                    listOf(
                        Turno("tm-$dia", marmitas.id, diaIso = dia, aceitaDe = 600, entregaDe = 660, aceitaAte = 840),
                        Turno("tp-$dia", pizzas.id, diaIso = dia, aceitaDe = 1080, entregaDe = 1110, aceitaAte = 1380),
                    )
                }
                dois.copy(
                    cardapios = dois.cardapios.map { it.copy(fechado = Acabou(null)) },
                    itens = dois.itens +
                        Item("it-m", catM, "Marmita P", precoCents = 2_200L) +
                        Item("it-p", catP, "Calabresa", precoCents = 4_500L),
                ) to turnos
            }
            assertEquals(ResultadoDaMudanca.Gravada, res)
        }
        val twoClosed = relaunch(null)
        twoClosed.shows("Cardápio fechado", "Você fechou todos os cardápios", "Escolher qual abrir")
        twoClosed.click("Escolher qual abrir")
        twoClosed.shows("Salvar horários", "Fechado por você")

        // 4) Contraexemplo: Marmitas fechado e Pizzas abrindo às 18h (agora = 12h) -> fica igual a hoje (Fora do horário).
        val noon = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(12, 0), zone).toInstant().toEpochMilli()
        pedidosNowEpochMs = { noon }
        runBlocking<Unit> {
            val res = casaRepo.mudar { atual, turnos ->
                atual.copy(
                    cardapios = atual.cardapios.map { c ->
                        if (c.nome.contains("Pizza", ignoreCase = true)) c.copy(fechado = null) else c.copy(fechado = Acabou(null))
                    },
                ) to turnos
            }
            assertEquals(ResultadoDaMudanca.Gravada, res)
        }
        val oneOpenLater = relaunch(null)
        oneOpenLater.shows("Fora do horário", "Pizzas abrem hoje às 18h")
        oneOpenLater.doesNotShow("Cardápio fechado", "Escolher qual abrir", "Você fechou")
    }

    @Test
    fun `closing with return day from pedidos saves last closed day shows notice and updates card`() {
        val vespera22h = ZonedDateTime.of(
            LocalDate.of(2026, 12, 24),
            LocalTime.of(22, 0),
            zone,
        ).toInstant().toEpochMilli()
        pedidosNowEpochMs = { vespera22h }

        // Turnos de segunda a sábado (domingo sem horário) para conferir que domingo é pulado na lista.
        runBlocking {
            val res = RoomCasaRepository(db).mudar { atual, turnos ->
                atual to turnos.filter { it.diaIso != 7 }
            }
            assertEquals(ResultadoDaMudanca.Gravada, res)
        }

        val activity = launch(null)
        activity.shows("Casa aberta")
        activity.click("Casa aberta")
        activity.shows("Fechar a casa?", "Só hoje, até as 6h", "Até eu abrir", "Escolher o dia da volta", "Cancelar")

        activity.click("Escolher o dia da volta")
        activity.shows("Quando a casa volta?", "sábado, 26/12", "segunda, 28/12", "Cancelar")
        activity.doesNotShow("quinta, 24/12", "sexta, 25/12", "domingo, 27/12")

        activity.click("sábado, 26/12")
        val fechada = awaitDb({ db.restaurante().casa()?.fechadaPelaCasa }) { it == "2026-12-25" }
        assertEquals("2026-12-25", fechada)
        activity.shows("Casa fechada. Volta sábado, 26/12.", "Casa fechada", "Fechada, volta sábado, 26/12", "Abrir a casa")
        activity.doesNotShow("Quando a casa volta?")

        activity.click("Abrir a casa")
        val aberta = awaitDb({ db.restaurante().casa()?.fechadaPelaCasa }) { it == null }
        assertNull(aberta)
        activity.shows("Casa aberta.")
    }
}
