package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.InMemoryAdega
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.OrderRejection
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.Temperature
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * O simulador em memória tem de imitar o banco de verdade no "Estoque acabando": desconta na confirmação, soma gelada e
 * natural da mesma embalagem, recusa sem gravar nada e só devolve no cancelamento quando o pedido é posterior à
 * última contagem digitada. Se isto divergir do banco, os testes de conversa passam e o app real falha.
 */
class InMemoryAdegaStockTest {
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private var clock = 1_797_500_000_000L

    private val fardoId = SampleCatalog.VAR_HEINEKEN_FARDO_ID
    private val geloId = SampleCatalog.VAR_GELO_5KG_ID

    private fun newAdega(): InMemoryAdega {
        val adega = InMemoryAdega(zone = zone, clock = { clock })
        adega.seed(SampleCatalog.adegaDoZe())
        adega.addCustomer(
            clientId = "c-1",
            name = "Maria Teste",
            nameConfirmed = true,
            age18ConfirmedAt = clock - 60_000L,
            lgpdNoticeShownAt = clock - 60_000L,
            createdAt = clock - 120_000L,
        )
        return adega
    }

    private suspend fun InMemoryAdega.variant(id: String): ProductVariant = requireNotNull(snapshot().variant(id))

    /** Liga a contagem como a dona faria no app: o carimbo `stockSetAt` nasce do relógio. */
    private suspend fun InMemoryAdega.count(id: String, stock: Int?) {
        assertTrue(saveVariant(variant(id).copy(stockCount = stock)))
    }

    private fun fardo(temperature: Temperature, quantity: Int) = OrderDraftItem(
        productId = SampleCatalog.PROD_HEINEKEN_ID,
        variantId = fardoId,
        temperature = temperature,
        quantity = quantity,
        expectedUnitPriceCents = if (temperature == Temperature.COLD) 6490L else 5990L,
    )

    private fun gelo(quantity: Int) = OrderDraftItem(
        productId = SampleCatalog.PROD_GELO_FILTRADO_ID,
        variantId = geloId,
        temperature = Temperature.NONE,
        quantity = quantity,
        expectedUnitPriceCents = 2200L,
    )

    private fun draft(key: String, vararg items: OrderDraftItem) = OrderDraft(
        orderKey = key,
        clientId = "c-1",
        conversationId = null,
        items = items.toList(),
        customerBringsDeposit = null,
        neighborhoodId = SampleCatalog.NB_CENTRO_ID,
        deliveryAddress = "Rua das Flores, 123",
        paymentMethod = PaymentMethod.PIX,
        expectedTotalCents = items.sumOf { it.expectedUnitPriceCents * it.quantity } + 500L,
    )

    @Test
    fun `createOrder discounts the count without touching stockSetAt and leaves variants without count alone`() = runBlocking {
        val adega = newAdega()
        adega.count(fardoId, 5)
        val stamped = adega.variant(fardoId).stockSetAt
        assertEquals(clock, stamped)

        val created = adega.createOrder(draft("k-1", fardo(Temperature.COLD, 2), gelo(3)), now = clock + 1_000L)
        assertTrue(created is CreateOrderResult.Created)

        val after = adega.variant(fardoId)
        assertEquals(3, after.stockCount)
        assertEquals(stamped, after.stockSetAt)
        assertNull("gelo nunca teve contagem ligada", adega.variant(geloId).stockCount)
    }

    @Test
    fun `cold and natural of the same variant add up against the count and a refusal writes nothing`() = runBlocking {
        val adega = newAdega()
        adega.count(fardoId, 3)
        adega.count(geloId, 9)
        val savedAddressBefore = adega.profile("c-1")?.savedAddress

        val refused = adega.createOrder(
            draft("k-over", fardo(Temperature.COLD, 2), fardo(Temperature.NATURAL, 2), gelo(1)),
            now = clock + 1_000L,
        )
        assertEquals(
            CreateOrderResult.Rejected(
                OrderRejection.StockShortage(
                    productId = SampleCatalog.PROD_HEINEKEN_ID,
                    variantId = fardoId,
                    requested = 4,
                    available = 3,
                ),
            ),
            refused,
        )
        // Nada gravado: nem pedido, nem desconto (nem do gelo, que estava ok), nem endereço, nem número de pedido gasto.
        assertTrue(adega.allOrders().isEmpty())
        assertEquals(3, adega.variant(fardoId).stockCount)
        assertEquals(9, adega.variant(geloId).stockCount)
        assertEquals(savedAddressBefore, adega.profile("c-1")?.savedAddress)

        // 2 geladas + 1 natural = exatamente os 3 que restam: grava e zera; o pedido seguinte recebe disponível = 0.
        val exact = adega.createOrder(
            draft("k-exact", fardo(Temperature.COLD, 2), fardo(Temperature.NATURAL, 1)),
            now = clock + 2_000L,
        ) as CreateOrderResult.Created
        assertEquals("o número do pedido não foi gasto pela recusa", 1, exact.order.order.orderNumber)
        assertEquals(0, adega.variant(fardoId).stockCount)

        // 13 h depois: o pedido acima já não conta como "em andamento" (número novo tem limite de 1), então a recusa é só de estoque.
        val soldOut = adega.createOrder(draft("k-zero", fardo(Temperature.COLD, 1)), now = clock + 13L * 60L * 60_000L)
        assertEquals(
            CreateOrderResult.Rejected(
                OrderRejection.StockShortage(SampleCatalog.PROD_HEINEKEN_ID, fardoId, requested = 1, available = 0),
            ),
            soldOut,
        )
    }

    @Test
    fun `retrying a confirmed order returns AlreadyCreated and does not discount twice`() = runBlocking {
        val adega = newAdega()
        adega.count(fardoId, 2)
        val d = draft("k-idem", fardo(Temperature.COLD, 2))

        val created = adega.createOrder(d, now = clock + 1_000L) as CreateOrderResult.Created
        assertEquals(0, adega.variant(fardoId).stockCount)

        assertEquals(CreateOrderResult.AlreadyCreated(created.order), adega.createOrder(d, now = clock + 2_000L))
        assertEquals(0, adega.variant(fardoId).stockCount)
    }

    @Test
    fun `cancelling returns units only when the order is strictly newer than the last typed count`() = runBlocking {
        val adega = newAdega()
        val tSet = clock
        adega.count(fardoId, 10)

        // Pedido depois da contagem: cancelar devolve, sem mexer no carimbo.
        val after = adega.createOrder(draft("k-after", fardo(Temperature.COLD, 3)), now = tSet + 1_000L) as CreateOrderResult.Created
        assertEquals(7, adega.variant(fardoId).stockCount)
        assertTrue(adega.moveStatus(after.order.order.id, OrderStatus.CANCELLED, tSet + 2_000L) is StatusChangeResult.Moved)
        assertEquals(10, adega.variant(fardoId).stockCount)
        assertEquals(tSet, adega.variant(fardoId).stockSetAt)

        // Cancelar de novo não devolve outra vez.
        assertTrue(adega.moveStatus(after.order.order.id, OrderStatus.CANCELLED, tSet + 3_000L) is StatusChangeResult.Unchanged)
        assertEquals(10, adega.variant(fardoId).stockCount)

        // Fronteira exata createdAt == stockSetAt: não devolve (não há como saber se a contagem já o considerava).
        val sameInstant = adega.createOrder(draft("k-eq", fardo(Temperature.COLD, 1)), now = tSet) as CreateOrderResult.Created
        assertEquals(9, adega.variant(fardoId).stockCount)
        adega.moveStatus(sameInstant.order.order.id, OrderStatus.CANCELLED, tSet + 4_000L)
        assertEquals(9, adega.variant(fardoId).stockCount)

        // A dona recontou DEPOIS do pedido: o número digitado já inclui aquela venda, então cancelar não devolve.
        val beforeRecount = adega.createOrder(draft("k-old", fardo(Temperature.COLD, 1)), now = tSet + 5_000L) as CreateOrderResult.Created
        clock = tSet + 6_000L
        adega.count(fardoId, 20)
        adega.moveStatus(beforeRecount.order.order.id, OrderStatus.CANCELLED, tSet + 7_000L)
        assertEquals(20, adega.variant(fardoId).stockCount)
    }

    @Test
    fun `cancelling skips a variant whose count was turned off or never stamped and caps at the maximum`() = runBlocking {
        val adega = newAdega()
        val tSet = clock
        adega.count(fardoId, 5)
        val order = adega.createOrder(draft("k-off", fardo(Temperature.COLD, 2)), now = tSet + 1_000L) as CreateOrderResult.Created

        // Contagem desligada antes do cancelamento: continua desligada, sem carimbo.
        clock = tSet + 2_000L
        adega.count(fardoId, null)
        adega.moveStatus(order.order.order.id, OrderStatus.CANCELLED, tSet + 3_000L)
        assertNull(adega.variant(fardoId).stockCount)
        assertNull(adega.variant(fardoId).stockSetAt)

        // Contagem que veio de fora sem carimbo (ex.: carga direta): não há como saber, então não devolve.
        val unstamped = adega.variant(fardoId).copy(stockCount = 8, stockSetAt = null)
        adega.seed(SampleCatalog.adegaDoZe().copy(variants = SampleCatalog.adegaDoZe().variants.map { if (it.id == fardoId) unstamped else it }))
        val o2 = adega.createOrder(draft("k-unstamped", fardo(Temperature.COLD, 2)), now = tSet + 4_000L) as CreateOrderResult.Created
        assertEquals(6, adega.variant(fardoId).stockCount)
        adega.moveStatus(o2.order.order.id, OrderStatus.CANCELLED, tSet + 5_000L)
        assertEquals(6, adega.variant(fardoId).stockCount)

        // Teto: a devolução nunca passa de MAX_STOCK_COUNT. Reposição parcial SEM novo carimbo (carga direta com o
        // mesmo stockSetAt) deixa 4 abaixo do teto; devolver 10 não pode estourar.
        clock = tSet + 6_000L
        adega.count(fardoId, ProductVariant.MAX_STOCK_COUNT)
        val stamp = adega.variant(fardoId).stockSetAt
        val big = adega.createOrder(draft("k-cap", fardo(Temperature.COLD, 10)), now = tSet + 7_000L) as CreateOrderResult.Created
        val nearTop = adega.variant(fardoId).copy(stockCount = ProductVariant.MAX_STOCK_COUNT - 4, stockSetAt = stamp)
        adega.seed(SampleCatalog.adegaDoZe().let { sample -> sample.copy(variants = sample.variants.map { if (it.id == fardoId) nearTop else it }) })
        adega.moveStatus(big.order.order.id, OrderStatus.CANCELLED, tSet + 9_000L)
        assertEquals(ProductVariant.MAX_STOCK_COUNT, adega.variant(fardoId).stockCount)
    }

    @Test
    fun `stockSetAt changes only when the count changes and turning the count off clears it`() = runBlocking {
        val adega = newAdega()
        assertNull(adega.variant(fardoId).stockSetAt)

        val tOn = clock + 1_000L
        clock = tOn
        adega.count(fardoId, 10)
        assertEquals(tOn, adega.variant(fardoId).stockSetAt)

        // Editar o preço sem mexer na contagem preserva o carimbo.
        clock = tOn + 5_000L
        assertTrue(adega.saveVariant(adega.variant(fardoId).copy(coldPriceCents = 6990L)))
        assertEquals(10, adega.variant(fardoId).stockCount)
        assertEquals(tOn, adega.variant(fardoId).stockSetAt)

        // Digitar o MESMO número de novo também não renova o carimbo (a contagem não mudou).
        clock = tOn + 6_000L
        adega.count(fardoId, 10)
        assertEquals(tOn, adega.variant(fardoId).stockSetAt)

        // Contagem nova renova.
        clock = tOn + 10_000L
        adega.count(fardoId, 25)
        assertEquals(tOn + 10_000L, adega.variant(fardoId).stockSetAt)

        // Desligar zera os dois.
        clock = tOn + 20_000L
        adega.count(fardoId, null)
        assertNull(adega.variant(fardoId).stockCount)
        assertNull(adega.variant(fardoId).stockSetAt)
    }
}
