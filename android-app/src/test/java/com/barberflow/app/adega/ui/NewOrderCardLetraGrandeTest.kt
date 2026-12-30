package com.barberflow.app.adega.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomStoreRepository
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
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Cartão de pedido novo (`NewOrderCard` na `PedidosScreen`) em 320 dp com letra grande:
 * em 2x empilha "Aceitar" acima de "Recusar", inteiros dentro da raiz, >= 44 dp e acionáveis;
 * em 1,3x põe o total acima e os dois botões dividindo a largura.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
class NewOrderCardLetraGrandeTest : ShellHarness() {
    private val zone: ZoneId = ZoneId.systemDefault()
    private val fixedNow: Long = ZonedDateTime.of(
        LocalDate.of(2026, 12, 17),
        LocalTime.of(21, 40),
        zone,
    ).toInstant().toEpochMilli()
    private val twoMinutesBeforeNow: Long = fixedNow - 120_000L
    private val chatAna = "wa:" + "a".repeat(64)

    private val catBeer = Category("cat-cerveja", "Cervejas", sortOrder = 1)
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
        assertTrue(catalogRepo.saveProduct(heineken))
        assertTrue(catalogRepo.saveVariant(fardo))
        storeRepo.saveNeighborhood(jardimAmerica)
        // Sem mandar para a cozinha ao aceitar: o botão é o "Aceitar" curto, ao lado do "Recusar".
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
    }

    @After
    fun resetClock() {
        pedidosNowEpochMs = System::currentTimeMillis
    }

    private suspend fun createAnaOrder(): OrderWithItems {
        val draft = OrderDraft(
            orderKey = "ord-ana-1",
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
            ),
            customerBringsDeposit = null,
            neighborhoodId = jardimAmerica.id,
            deliveryAddress = "Rua das Flores, 120",
            deliveryReference = "portão azul",
            hasLocationPin = false,
            paymentMethod = PaymentMethod.CASH,
            cashChangeForCents = 10_000L,
            expectedTotalCents = 7590L,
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

    private fun ShellTestActivity.clickableOrNull(label: String): SemanticsNode? =
        roots(this).first().walk().firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
        }

    private fun ShellTestActivity.scrollUntilButtonsWhole(vararg labels: String) {
        val rootBounds = roots(this).first().boundsInRoot
        var tries = 0
        while (tries++ < 60) {
            val allWhole = labels.all { label ->
                val node = clickableOrNull(label) ?: return@all false
                val b = node.boundsInRoot
                b.width > 0f && b.height > 0f &&
                    b.width >= node.size.width - 1f && b.height >= node.size.height - 1f &&
                    b.top >= rootBounds.top - 0.5f && b.bottom <= rootBounds.bottom + 0.5f
            }
            if (allWhole) return
            // Com letra grande o cartão nasce abaixo da dobra, e o pedido chega do banco em outra thread: rola e espera, sem desistir.
            roots(this).first().walk().firstOrNull {
                it.config.contains(SemanticsProperties.VerticalScrollAxisRange) &&
                    it.config.contains(SemanticsActions.ScrollBy)
            }?.let { it.config[SemanticsActions.ScrollBy].action?.invoke(0f, 160f) }
            Thread.sleep(25)
            repeat(3) { settle() }
        }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun ShellTestActivity.unmergedRoot(): SemanticsNode =
        requireNotNull(findRoot(window.decorView)?.semanticsOwner?.unmergedRootSemanticsNode) { "Compose não montou" }

    private fun ShellTestActivity.unmergedText(expected: String): SemanticsNode =
        unmergedRoot().walk().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text == expected
        } ?: error("nenhum texto '$expected'; textos=${texts(this)}")

    private fun ShellTestActivity.unmergedTextInside(expected: String, inside: Rect): SemanticsNode =
        unmergedRoot().walk().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text == expected &&
                node.boundsInRoot.center.let { it.x in inside.left..inside.right && it.y in inside.top..inside.bottom }
        } ?: error("nenhum texto '$expected' dentro de $inside; textos=${texts(this)}")

    private fun assertTextNotClipped(node: SemanticsNode, where: String) {
        val results = mutableListOf<TextLayoutResult>()
        val ok = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results) == true
        assertTrue("$where: esperava TextLayoutResult", ok && results.isNotEmpty())
        val layout = results.first()
        // didOverflowWidth não serve aqui: a semântica remonta o parágrafo com a largura disponível, e não com a do texto, e acusa
        // corte em todo texto mais estreito que o espaço. Corte de verdade é a caixa ficar menor que o texto inteiro numa linha.
        val needed = layout.multiParagraph.maxIntrinsicWidth
        assertTrue(
            "$where: '${layout.layoutInput.text.text}' cortado (caixa=${layout.size}, textoInteiro=$needed, altura=${layout.didOverflowHeight})",
            needed <= layout.size.width + 1f && !layout.didOverflowHeight &&
                (0 until layout.lineCount).none { layout.isLineEllipsized(it) },
        )
    }

    private fun ShellTestActivity.assertButtonWholeInRoot(node: SemanticsNode, label: String) {
        val rootBounds = roots(this).first().boundsInRoot
        val density = resources.displayMetrics.density
        val b = node.boundsInRoot
        assertTrue("$label precisa ter largura e altura visíveis; bounds=$b", b.width > 0f && b.height > 0f)
        assertTrue(
            "$label saiu da raiz ($rootBounds): bounds=$b",
            b.left >= rootBounds.left - 0.5f &&
                b.right <= rootBounds.right + 0.5f &&
                b.top >= rootBounds.top - 0.5f &&
                b.bottom <= rootBounds.bottom + 0.5f,
        )
        assertTrue(
            "$label foi cortado: visível=${b.width}x${b.height}, medido=${node.size.width}x${node.size.height}",
            b.width >= node.size.width - 1f && b.height >= node.size.height - 1f,
        )
        assertTrue(
            "$label precisa de toque >= 44 dp; veio ${node.size.width / density}x${node.size.height / density} dp",
            node.size.height / density >= 44f && node.size.width / density >= 44f,
        )
        assertTrue(
            "$label precisa de altura visível >= 44 dp; veio ${b.height / density} dp",
            b.height / density >= 44f,
        )
    }

    private fun openAtScale(scale: Float): Pair<OrderWithItems, ShellTestActivity> {
        val created = runBlocking { createAnaOrder() }
        ShellTestActivity.fontScale = scale
        val activity = launch(null)
        activity.scrollUntilButtonsWhole("Aceitar", "Recusar")
        // Espera os itens do pedido (carregados em IO) para medir o cartão já completo.
        activity.shows("1× Heineken 350 ml", "R$ 75,90")
        activity.scrollUntilButtonsWhole("Aceitar", "Recusar")
        return created to activity
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    /** Em tela estreita "PEDIDOS HOJE" quase cabe numa linha: ao quebrar em duas, a altura da fileira contava uma só e cortava o número. */
    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h1200dp-xhdpi")
    fun `number of orders of the day is whole on a narrow phone`() {
        try {
            for (letra in listOf(1f, 1.15f)) {
                ShellTestActivity.fontScale = letra
                val activity = if (letra == 1f) launch(null) else relaunch(null)
                activity.shows("PEDIDOS HOJE", "VENDIDO")
                val numero = requireNotNull(findRoot(activity.window.decorView)).semanticsOwner.unmergedRootSemanticsNode.walk()
                    .filter { no -> no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "0" } }.minOf { it.size.height }
                val linha = 26f * letra * activity.resources.displayMetrics.density
                assertTrue("letra $letra: número cortado, $numero px de $linha", numero >= linha - 1f)
            }
        } finally {
            ShellTestActivity.fontScale = null
        }
    }

    @Test
    fun `on 320dp at fontScale 2f aceitar stacks above recusar, both are whole and at least 44dp, and aceitar accepts order`() {
        val (created, activity) = openAtScale(2f)

        val total = activity.unmergedText("R$ 75,90")
        val aceitar = requireNotNull(activity.clickableOrNull("Aceitar")) { "botão Aceitar ausente" }
        val recusar = requireNotNull(activity.clickableOrNull("Recusar")) { "botão Recusar ausente" }

        activity.assertButtonWholeInRoot(aceitar, "Aceitar")
        activity.assertButtonWholeInRoot(recusar, "Recusar")
        assertTextNotClipped(activity.unmergedTextInside("Aceitar", aceitar.boundsInRoot), "Aceitar 2x")
        assertTextNotClipped(activity.unmergedTextInside("Recusar", recusar.boundsInRoot), "Recusar 2x")

        assertTrue(
            "total deve ficar acima de Aceitar: total=${total.boundsInRoot}, aceitar=${aceitar.boundsInRoot}",
            aceitar.boundsInRoot.top >= total.boundsInRoot.bottom - 1f,
        )
        assertTrue(
            "em 320 dp a 2x Aceitar deve ficar acima de Recusar: aceitar=${aceitar.boundsInRoot}, recusar=${recusar.boundsInRoot}",
            recusar.boundsInRoot.top >= aceitar.boundsInRoot.bottom - 1f,
        )

        activity.click("Aceitar")
        val updated = awaitDb({ OrderStore(db).order(created.order.id) }) {
            it?.order?.status == OrderStatus.ACCEPTED
        }
        assertEquals(OrderStatus.ACCEPTED, updated?.order?.status)
    }

    @Test
    fun `on 320dp at fontScale 2f recusar opens rejection confirmation`() {
        val (_, activity) = openAtScale(2f)

        val recusar = requireNotNull(activity.clickableOrNull("Recusar")) { "botão Recusar ausente" }
        activity.assertButtonWholeInRoot(recusar, "Recusar")

        activity.click("Recusar")
        activity.shows("Recusar o pedido #1?", "Ao escolher, o pedido é cancelado na hora", "Acabou um item", "Sem avisar o cliente", "Voltar")
    }

    @Test
    fun `on 320dp at fontScale 1_3f total stays on top and buttons share width side by side`() {
        val (_, activity) = openAtScale(1.3f)

        val total = activity.unmergedText("R$ 75,90")
        val recusar = requireNotNull(activity.clickableOrNull("Recusar")) { "botão Recusar ausente" }
        val aceitar = requireNotNull(activity.clickableOrNull("Aceitar")) { "botão Aceitar ausente" }

        activity.assertButtonWholeInRoot(recusar, "Recusar")
        activity.assertButtonWholeInRoot(aceitar, "Aceitar")
        assertTextNotClipped(activity.unmergedTextInside("Recusar", recusar.boundsInRoot), "Recusar 1.3x")
        assertTextNotClipped(activity.unmergedTextInside("Aceitar", aceitar.boundsInRoot), "Aceitar 1.3x")

        assertTrue(
            "total deve ficar acima dos botões: total=${total.boundsInRoot}, recusar=${recusar.boundsInRoot}",
            recusar.boundsInRoot.top >= total.boundsInRoot.bottom - 1f,
        )
        assertTrue(
            "em 1,3x os botões ficam lado a lado: recusar=${recusar.boundsInRoot}, aceitar=${aceitar.boundsInRoot}",
            aceitar.boundsInRoot.left >= recusar.boundsInRoot.right - 1f,
        )
        assertEquals("botões dividem a largura igualmente", recusar.boundsInRoot.width, aceitar.boundsInRoot.width, 2f)
    }
}
