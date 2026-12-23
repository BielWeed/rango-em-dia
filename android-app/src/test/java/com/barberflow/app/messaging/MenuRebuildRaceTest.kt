package com.barberflow.app.messaging

import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.Temperature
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
import java.util.Locale

/**
 * Porte do teste da corrida do menu do Barber Flow (2137f5b, 37f2bae) para a adega, no processador de verdade: o número
 * digitado da lista que está NA TELA, com a lista refeita ainda na fila, nunca cai num item que o cliente não viu (nem
 * muda a taxa do bairro). Só dados fictícios.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MenuRebuildRaceTest : OwnerNoticeHarness() {
    private var t: Long = clock + 60_000L

    private fun proc(
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { true },
    ) = OperationalMessageProcessor(
        db = db,
        adapter = fake,
        enabled = { true },
        now = { t },
        replyPacing = pacing,
        snapshotCurrent = snapshotCurrent,
        conversationEngine = orderEngine(),
        onOwnerNotice = { notice ->
            delivered++
            OwnerNoticeDelivery.deliver(context, db, notice)
        },
    )

    private fun sent(): List<String> = fake.sent.map { it.second }

    private suspend fun clientSays(id: String, body: String) {
        t += 5_000L
        proc().process(batch(chat, event(id, body, t)))
    }

    /** Dois balões no mesmo lote (rajada): o segundo chega antes do envio da resposta do primeiro. */
    private suspend fun clientBursts(firstId: String, first: String, secondId: String, second: String) {
        t += 5_000L
        proc().process(batch(chat, event(firstId, first, t - 1), event(secondId, second, t)))
    }

    private suspend fun state() = requireNotNull(RoomOrderSessionStore(db).load(chat)).state

    private suspend fun toProductList() {
        clientSays("p1", "oi")
        clientSays("p2", "1")
        clientSays("p3", "1")
        assertEquals(OrderStep.PRODUCT, state().step)
        // Pedido em etapas: uma linha por produto (Heineken, Brahma, Skol Litrão, Heineken Long Neck).
        assertTrue(sent().last(), sent().last().contains("1️⃣ Heineken — a partir de R$ 59,90"))
        assertTrue(sent().last(), sent().last().contains("2️⃣ Brahma"))
        assertTrue(sent().last(), sent().last().contains("3️⃣ Skol Litrão"))
    }

    /** Da lista de produtos até o CART, escolhendo o 1º produto, a 1ª temperatura e 1 unidade (Heineken gelada, 1x). */
    private suspend fun fromProductListToCart(prefix: String) {
        clientSays("${prefix}1", "1")
        assertEquals(OrderStep.TEMPERATURE, state().step)
        clientSays("${prefix}2", "1")
        assertEquals(OrderStep.QUANTITY, state().step)
        clientSays("${prefix}3", "1")
        assertEquals(OrderStep.CART, state().step)
    }

    @Test
    fun `deactivated product - the number typed from the list on screen is never silently remapped`() = runBlocking<Unit> {
        toProductList()
        val before = sent().size
        assertTrue(RoomCatalogRepository(db).setProductInStock("p-heineken", false))

        clientBursts("d1", "abc", "d2", "3")

        // O 3 da tela velha é a Skol Litrão; na lista nova o 3 seria a Heineken Long Neck, que o cliente não viu.
        assertTrue("o 3 da tela velha (Skol) não escolhe nada", state().cart.isEmpty())
        assertNull("nem deixa um produto pendente de escolha", state().selectedProductId)
        assertEquals(OrderStep.PRODUCT, state().step)
        assertEquals("uma resposta só", before + 1, sent().size)
        val shown = sent().last()
        assertFalse(shown, shown.contains("Heineken —"))
        assertTrue(shown, shown.contains("1️⃣ Brahma"))
        assertTrue(shown, shown.contains("2️⃣ Skol Litrão"))
        assertNull("a fila não guarda nada", db.dao().pendingOutboxForConversation(chat).firstOrNull())

        clientSays("d3", "2")
        // A Skol só tem uma embalagem e uma temperatura: vai direto para a quantidade, ainda sem entrar no carrinho.
        assertEquals("depois de ver a lista nova, o 2 é a Skol", "p-skol-litrao", state().selectedProductId)
        assertEquals(OrderStep.QUANTITY, state().step)
        assertTrue(state().cart.isEmpty())
        clientSays("d4", "1")
        assertEquals(listOf("p-skol-litrao"), state().cart.map { it.productId })
    }

    @Test
    fun `product added later - the number typed from the list on screen keeps the item the client saw`() = runBlocking<Unit> {
        toProductList()
        val catalog = RoomCatalogRepository(db)
        // Produto novo no INÍCIO da lista: o 3 da lista nova seria a Brahma, mas o 3 da tela é a Skol Litrão.
        assertTrue(
            catalog.saveProduct(
                Product(
                    id = "p-novo",
                    categoryId = SampleCatalog.CAT_CERVEJAS_ID,
                    name = "Amstel",
                    temperatureApplies = false,
                    sortOrder = 0,
                ),
            ),
        )
        assertTrue(
            catalog.saveVariant(
                ProductVariant(id = "v-novo", productId = "p-novo", label = "un", naturalPriceCents = 900L, coldPriceCents = null, sortOrder = 1),
            ),
        )

        clientBursts("n1", "abc", "n2", "3")

        assertEquals("o 3 da tela é a Skol", "p-skol-litrao", state().selectedProductId)
        assertEquals(OrderStep.QUANTITY, state().step)
        assertTrue(state().cart.isEmpty())
        clientSays("n3", "1")
        assertEquals(listOf("p-skol-litrao"), state().cart.map { it.productId })
    }

    @Test
    fun `deactivated neighborhood - the number typed from the list on screen never picks another fee`() = runBlocking<Unit> {
        toProductList()
        fromProductListToCart("bq")
        clientSays("b1", "1")
        assertEquals(OrderStep.NEIGHBORHOOD, state().step)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Centro"))
        val before = sent().size
        val centro = SampleCatalog.adegaDoZe().neighborhoods.first { it.id == "nb-centro" }
        RoomStoreRepository(db).saveNeighborhood(centro.copy(active = false))

        clientBursts("b3", "abc", "b4", "2")

        assertNull("o 2 da tela velha (Vila Nova) não escolhe bairro nenhum", state().neighborhoodId)
        assertEquals(OrderStep.NEIGHBORHOOD, state().step)
        assertEquals("uma resposta só", before + 1, sent().size)
        assertFalse(sent().last(), sent().last().contains("Centro"))
        assertTrue(sent().last(), sent().last().contains("1️⃣ Vila Nova"))

        clientSays("b5", "2")
        assertEquals("o 2 da lista nova é Jardim América", "nb-jardim-america", state().neighborhoodId)
    }

    private suspend fun seedElevenCategories() {
        val catalog = RoomCatalogRepository(db)
        SampleCatalog.adegaDoZe().categories.forEach { catalog.saveCategory(it.copy(active = false)) }
        for (i in 1..11) {
            val code = "%02d".format(Locale.ROOT, i)
            catalog.saveCategory(Category("cat-$code", "Categoria $code", sortOrder = i, active = true))
            assertTrue(
                catalog.saveProduct(
                    Product(
                        id = "p-cat-$code",
                        categoryId = "cat-$code",
                        name = "Item $code",
                        temperatureApplies = false,
                        sortOrder = 1,
                    ),
                ),
            )
            assertTrue(
                catalog.saveVariant(
                    ProductVariant(
                        id = "v-cat-$code",
                        productId = "p-cat-$code",
                        label = "un",
                        naturalPriceCents = 3500L,
                        coldPriceCents = null,
                        sortOrder = 1,
                    ),
                ),
            )
        }
    }

    @Test
    fun `categories pagination - burst 10 then 1 does not select page 2 item until page 2 is sent`() = runBlocking<Unit> {
        seedElevenCategories()
        clientSays("cp1", "oi")
        clientSays("cp2", "1")
        assertTrue(sent().last(), sent().last().contains("1️⃣ Categoria 01"))
        assertTrue(sent().last(), sent().last().contains("🔟 Ver mais"))
        assertFalse(sent().last(), sent().last().contains("Categoria 10"))

        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evMore = event("cp3", "10", t - 1)
        val evPick = event("cp4", "1", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evMore, evPick)),
        )
        assertEquals(OrderStep.CATEGORY, state().step)
        assertEquals(1, state().page)
        assertNull("enquanto a página 2 está PENDING, 1 não escolhe cat-10", state().categoryId)
        assertEquals("PENDING", db.dao().outboxMessage("reply:cp3")?.state)
        assertEquals(before, sent().size)

        assertEquals(SendResult.Sent, proc().process(batch(chat, evMore, evPick)))
        assertEquals(OrderStep.CATEGORY, state().step)
        assertNull("o 1 do burst não selecionou cat-10", state().categoryId)
        assertEquals("SENT", db.dao().outboxMessage("reply:cp3")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Categoria 10"))
        assertTrue(sent().last(), sent().last().contains("3️⃣ Anteriores"))

        clientSays("cp5", "1")
        val afterSent = state()
        assertEquals(OrderStep.PRODUCT, afterSent.step)
        assertEquals("depois de SENT, 1 seleciona o primeiro item da página 2", "cat-10", afterSent.categoryId)
    }

    @Test
    fun `categories pagination - burst previous then 1 does not select page 1 item until page 1 is sent`() = runBlocking<Unit> {
        seedElevenCategories()
        clientSays("cb1", "oi")
        clientSays("cb2", "1")
        clientSays("cb3", "10")
        assertTrue(sent().last(), sent().last().contains("1️⃣ Categoria 10"))
        assertTrue(sent().last(), sent().last().contains("3️⃣ Anteriores"))

        val before = sent().size
        clientBursts("cb4", "3", "cb5", "1")
        assertEquals(OrderStep.CATEGORY, state().step)
        assertEquals(0, state().page)
        assertNull("o 1 do burst não escolhe cat-01 antes de a página 1 sair", state().categoryId)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Categoria 01"))
        assertEquals("SENT", db.dao().outboxMessage("reply:cb4")?.state)

        clientSays("cb6", "1")
        assertEquals(OrderStep.PRODUCT, state().step)
        assertEquals("cat-01", state().categoryId)
    }

    @Test
    fun `products pagination - burst more or previous then 1 does not select unseen page item until sent`() = runBlocking<Unit> {
        val catalog = RoomCatalogRepository(db)
        SampleCatalog.adegaDoZe().products
            .filter { it.categoryId == SampleCatalog.CAT_CERVEJAS_ID }
            .forEach { assertTrue(catalog.saveProduct(it.copy(active = false))) }
        for (i in 1..11) {
            val code = "%02d".format(Locale.ROOT, i)
            assertTrue(
                catalog.saveProduct(
                    Product(
                        id = "prod-$code",
                        categoryId = SampleCatalog.CAT_CERVEJAS_ID,
                        name = "Produto $code",
                        temperatureApplies = false,
                        sortOrder = i,
                    ),
                ),
            )
            assertTrue(
                catalog.saveVariant(
                    ProductVariant(
                        id = "var-$code",
                        productId = "prod-$code",
                        label = "un",
                        naturalPriceCents = 3500L,
                        coldPriceCents = null,
                        sortOrder = 1,
                    ),
                ),
            )
        }
        clientSays("pp1", "oi")
        clientSays("pp2", "1")
        clientSays("pp3", "1")
        assertEquals(OrderStep.PRODUCT, state().step)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Produto 01"))
        assertTrue(sent().last(), sent().last().contains("🔟 Ver mais"))

        val beforeMore = sent().size
        clientBursts("pp4", "10", "pp5", "1")
        assertEquals(OrderStep.PRODUCT, state().step)
        assertEquals(1, state().page)
        assertTrue("o 1 do burst não escolhe prod-10", state().cart.isEmpty())
        assertNull("nem deixa prod-10 pendente de quantidade", state().selectedProductId)
        assertEquals(beforeMore + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Produto 10"))
        assertTrue(sent().last(), sent().last().contains("3️⃣ Anteriores"))

        val beforePrev = sent().size
        clientBursts("pp6", "3", "pp7", "1")
        assertEquals(OrderStep.PRODUCT, state().step)
        assertEquals(0, state().page)
        assertTrue("o 1 do burst não escolhe prod-01", state().cart.isEmpty())
        assertNull("nem deixa prod-01 pendente de quantidade", state().selectedProductId)
        assertEquals(beforePrev + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Produto 01"))

        clientSays("pp8", "10")
        clientSays("pp9", "1")
        val picked = state()
        // Uma embalagem e uma temperatura: o produto escolhido vai direto para a pergunta da quantidade.
        assertEquals(OrderStep.QUANTITY, picked.step)
        assertEquals("prod-10", picked.selectedProductId)
        assertTrue(picked.cart.isEmpty())
        clientSays("pp10", "1")
        assertEquals(OrderStep.CART, state().step)
        assertEquals(listOf("prod-10"), state().cart.map { it.productId })
    }

    @Test
    fun `neighborhoods pagination - burst more or previous then 1 does not select unseen page item until sent`() = runBlocking<Unit> {
        val store = RoomStoreRepository(db)
        SampleCatalog.adegaDoZe().neighborhoods.forEach { store.saveNeighborhood(it.copy(active = false)) }
        for (i in 1..11) {
            val code = "%02d".format(Locale.ROOT, i)
            store.saveNeighborhood(
                Neighborhood(
                    id = "nb-$code",
                    name = "Bairro $code",
                    deliveryFeeCents = 100L * i,
                    sortOrder = i,
                    active = true,
                ),
            )
        }
        toProductList()
        fromProductListToCart("nq")
        clientSays("np1", "1")
        assertEquals(OrderStep.NEIGHBORHOOD, state().step)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Bairro 01"))
        assertTrue(sent().last(), sent().last().contains("🔟 Ver mais"))

        val beforeMore = sent().size
        clientBursts("np3", "10", "np4", "1")
        assertEquals(OrderStep.NEIGHBORHOOD, state().step)
        assertEquals(1, state().page)
        assertNull("o 1 do burst não escolhe nb-10", state().neighborhoodId)
        assertEquals(beforeMore + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Bairro 10"))
        assertTrue(sent().last(), sent().last().contains("3️⃣ Anteriores"))

        val beforePrev = sent().size
        clientBursts("np5", "3", "np6", "1")
        assertEquals(OrderStep.NEIGHBORHOOD, state().step)
        assertEquals(0, state().page)
        assertNull("o 1 do burst não escolhe nb-01", state().neighborhoodId)
        assertEquals(beforePrev + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Bairro 01"))

        clientSays("np7", "10")
        clientSays("np8", "1")
        val picked = state()
        assertEquals(OrderStep.ADDRESS_TEXT, picked.step)
        assertEquals("nb-10", picked.neighborhoodId)
    }

    @Test
    fun `cart categories pagination - burst more or previous then 4 does not select unseen page category until sent`() = runBlocking<Unit> {
        seedElevenCategories()
        clientSays("cc1", "oi")
        clientSays("cc2", "1")
        clientSays("cc3", "1")
        clientSays("cc4", "1")
        assertEquals(OrderStep.QUANTITY, state().step)
        clientSays("cc4b", "1")
        assertEquals(OrderStep.CART, state().step)
        assertTrue(sent().last(), sent().last().contains("4️⃣ Categoria 01"))
        assertTrue(sent().last(), sent().last().contains("🔟 Ver mais"))

        val beforeMore = sent().size
        clientBursts("cc5", "10", "cc6", "4")
        assertEquals(OrderStep.CART, state().step)
        assertEquals(1, state().page)
        assertNull("o 4 do burst não abre cat-07 antes de a página 2 sair", state().categoryId)
        assertEquals(beforeMore + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("4️⃣ Categoria 07"))
        assertTrue(sent().last(), sent().last().contains("9️⃣ Anteriores"))

        val beforePrev = sent().size
        clientBursts("cc7", "9", "cc8", "4")
        assertEquals(OrderStep.CART, state().step)
        assertEquals(0, state().page)
        assertNull("o 4 do burst não abre cat-01 antes de a página 1 sair", state().categoryId)
        assertEquals(beforePrev + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("4️⃣ Categoria 01"))

        val beforeTextMore = sent().size
        clientBursts("cc9", "ver mais", "cc10", "4")
        assertEquals(OrderStep.CART, state().step)
        assertEquals(1, state().page)
        assertNull("o 4 do burst após texto 'ver mais' não abre cat-07", state().categoryId)
        assertEquals(beforeTextMore + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("4️⃣ Categoria 07"))

        clientSays("cc11", "4")
        val picked = state()
        assertEquals(OrderStep.PRODUCT, picked.step)
        assertEquals("cat-07", picked.categoryId)
    }

    // ---------- K4, bordas: o que a paginação NÃO pode quebrar ----------

    @Test
    fun `categories pagination - if page 2 never reaches the client the next number reprints it instead of choosing an unseen item, and nothing stays stuck`() = runBlocking<Unit> {
        seedElevenCategories()
        clientSays("pn1", "oi")
        clientSays("pn2", "1")

        var snapshotValid = true
        t += 5_000L
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, event("pn3", "10", t))),
        )
        assertEquals(1, state().page)
        assertEquals("PENDING", db.dao().outboxMessage("reply:pn3")?.state)
        assertEquals("a página 2 é a tela que ainda não saiu", "reply:pn3", state().screenOutboxId)
        // A notificação sumiu e a resposta nunca vai sair: a linha é cancelada.
        db.dao().cancelOutboxById("reply:pn3")

        val before = sent().size
        clientSays("pn4", "1")
        assertEquals(OrderStep.CATEGORY, state().step)
        assertEquals(1, state().page)
        assertNull("o 1 não escolhe cat-10, que o cliente nunca viu", state().categoryId)
        assertEquals("a lista é reenviada em vez de o número ficar mudo", before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Categoria 10"))

        clientSays("pn5", "1")
        assertEquals("depois de ver a lista, o 1 escolhe", OrderStep.PRODUCT, state().step)
        assertEquals("cat-10", state().categoryId)
        assertEquals("a tela do passo agora é a que acabou de sair", "reply:pn5", state().screenOutboxId)
    }

    @Test
    fun `categories pagination - on the last page the old Ver mais slot is invalid, marks nothing and the next valid number still selects`() = runBlocking<Unit> {
        seedElevenCategories()
        clientSays("lp1", "oi")
        clientSays("lp2", "1")
        clientSays("lp3", "10")
        assertEquals(1, state().page)
        assertEquals("a página 2 já saiu: a marca de lista refeita só aponta para uma linha enviada", "SENT", db.dao().outboxMessage(requireNotNull(state().screenOutboxId))?.state)

        val before = sent().size
        clientSays("lp4", "10")
        assertEquals(OrderStep.CATEGORY, state().step)
        assertEquals(1, state().page)
        assertNull(state().categoryId)
        assertEquals("o 10 não existe na última página: a lista é repetida", before + 1, sent().size)
        assertEquals("um número inválido numa lista que não mudou não troca a tela", "reply:lp3", state().screenOutboxId)

        clientSays("lp5", "1")
        assertEquals("o número seguinte NÃO é engolido", OrderStep.PRODUCT, state().step)
        assertEquals("cat-10", state().categoryId)
    }

    @Test
    fun `voltar - returns to the first categories page without leaving a held number behind`() = runBlocking<Unit> {
        seedElevenCategories()
        clientSays("vb1", "oi")
        clientSays("vb2", "1")
        clientSays("vb3", "1")
        assertEquals(OrderStep.PRODUCT, state().step)

        clientSays("vb4", "voltar")
        assertEquals(OrderStep.CATEGORY, state().step)
        assertEquals(0, state().page)
        assertEquals("voltar não deixa número preso: a tela do passo saiu", "SENT", db.dao().outboxMessage(requireNotNull(state().screenOutboxId))?.state)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Categoria 01"))

        clientSays("vb5", "1")
        assertEquals(OrderStep.PRODUCT, state().step)
        assertEquals("cat-01", state().categoryId)
    }

    private suspend fun toPaymentStep(prefix: String) {
        toProductList()
        fromProductListToCart(prefix)
        clientSays("${prefix}n1", "1")
        clientSays("${prefix}n2", "1")
        clientSays("${prefix}a1", "Rua das Flores, 120")
        assertEquals(OrderStep.PAYMENT, state().step)
    }

    private suspend fun toReviewStep(prefix: String) {
        toPaymentStep(prefix)
        clientSays("${prefix}r1", "1")
        assertEquals(OrderStep.REVIEW, state().step)
    }

    @Test
    fun `burst payment choice then 1 never places order before review is sent`() = runBlocking<Unit> {
        toPaymentStep("pr")

        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evPay = event("pr-pay", "1", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evPay)),
        )
        assertEquals(OrderStep.REVIEW, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:pr-pay")?.state)
        assertEquals(before, sent().size)

        t += 500L
        val evConfirm = event("pr-confirm", "1", t)
        snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evPay, evConfirm)),
        )
        assertTrue("nenhum pedido gravado antes do resumo sair", allOrders().isEmpty())
        assertEquals(OrderStep.REVIEW, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:pr-pay")?.state)
        assertNull(db.dao().outboxMessage("reply:pr-confirm"))
        assertEquals(before, sent().size)

        assertEquals(SendResult.Sent, proc().process(batch(chat, evPay, evConfirm)))
        assertTrue("ainda nenhum pedido gravado", allOrders().isEmpty())
        assertEquals(OrderStep.REVIEW, state().step)
        assertEquals("SENT", db.dao().outboxMessage("reply:pr-pay")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("Confira seu pedido"))

        clientSays("pr-after", "1")
        assertEquals(OrderStep.COMPLETE, state().step)
        assertEquals(1, allOrders().size)
    }

    @Test
    fun `burst 1 after unsent apagar confirmation never erases the client`() = runBlocking<Unit> {
        clientSays("ap1", "oi")
        assertEquals(OrderStep.MAIN_MENU, state().step)

        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evApagar = event("ap2", "APAGAR", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evApagar)),
        )
        assertEquals(OrderStep.LGPD_CONFIRM, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:ap2")?.state)
        assertNull(db.dao().client("client")?.anonymizedAt)
        assertEquals(before, sent().size)

        t += 500L
        val evConfirm = event("ap3", "1", t)
        snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evApagar, evConfirm)),
        )
        assertNull("rajada antes da pergunta sair não pode apagar dados", db.dao().client("client")?.anonymizedAt)
        assertEquals(OrderStep.LGPD_CONFIRM, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:ap2")?.state)
        assertNull(db.dao().outboxMessage("reply:ap3"))
        assertEquals(before, sent().size)

        assertEquals(SendResult.Sent, proc().process(batch(chat, evApagar, evConfirm)))
        assertNull(db.dao().client("client")?.anonymizedAt)
        assertEquals(OrderStep.LGPD_CONFIRM, state().step)
        assertEquals("SENT", db.dao().outboxMessage("reply:ap2")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("Apagar seus dados?"))

        clientSays("ap4", "1")
        assertNotNull(db.dao().client("client")?.anonymizedAt)
        assertTrue(sent().last(), sent().last().contains("Seus dados foram apagados"))
    }

    @Test
    fun `burst after open-order-limit refusal keeps the refusal`() = runBlocking<Unit> {
        val created = OrderStore(db).createOrder(
            draft = OrderDraft(
                orderKey = "lim-open-1",
                clientId = "client",
                conversationId = chat,
                items = listOf(
                    OrderDraftItem(
                        productId = SampleCatalog.PROD_HEINEKEN_ID,
                        variantId = SampleCatalog.VAR_HEINEKEN_FARDO_ID,
                        temperature = Temperature.COLD,
                        quantity = 1,
                        expectedUnitPriceCents = 6490L,
                    ),
                ),
                customerBringsDeposit = null,
                neighborhoodId = SampleCatalog.NB_CENTRO_ID,
                deliveryAddress = "Rua das Flores, 120",
                paymentMethod = PaymentMethod.PIX,
                expectedTotalCents = 6490L + 500L,
            ),
            now = clock,
        )
        assertTrue(created is CreateOrderResult.Created)

        clientSays("ol1", "oi")
        assertEquals(OrderStep.MAIN_MENU, state().step)

        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evOne = event("ol2", "1", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evOne)),
        )
        assertEquals(OrderStep.MAIN_MENU, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:ol2")?.state)
        assertEquals(before, sent().size)

        t += 500L
        val evExtra = event("ol3", "quero pedir", t)
        snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evOne, evExtra)),
        )
        assertEquals(OrderStep.MAIN_MENU, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:ol2")?.state)
        assertNull(db.dao().outboxMessage("reply:ol3"))
        assertEquals(before, sent().size)

        assertEquals(SendResult.Sent, proc().process(batch(chat, evOne, evExtra)))
        assertEquals("SENT", db.dao().outboxMessage("reply:ol2")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("ainda está em andamento"))
        assertFalse(sent().last(), sent().last().contains("Escolha uma categoria"))

        clientSays("ol4", "0")
        assertEquals(OrderStep.MAIN_MENU, state().step)
        assertTrue(sent().last(), sent().last().contains("1️⃣ *Fazer pedido*"))
    }

    @Test
    fun `burst after closed-store notice in START keeps the pending notice instead of replacing it`() = runBlocking<Unit> {
        // Aviso de loja fechada (termina em START) mantido durante rajada em pacing. Aqui o cliente veria o mesmo texto de
        // qualquer jeito (o motor repetia o aviso); o que muda é que a linha pendente não é cancelada e refeita.
        RoomStoreRepository(db).setOpen(false)
        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evClosed = event("st1", "oi", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evClosed)),
        )
        assertEquals(OrderStep.START, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:st1")?.state)

        t += 500L
        val evExtra = event("st2", "quero cerveja", t)
        snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evClosed, evExtra)),
        )
        assertEquals(OrderStep.START, state().step)
        assertEquals("PENDING", db.dao().outboxMessage("reply:st1")?.state)
        assertNull(db.dao().outboxMessage("reply:st2"))
        assertEquals(before, sent().size)

        assertEquals(SendResult.Sent, proc().process(batch(chat, evClosed, evExtra)))
        assertEquals("SENT", db.dao().outboxMessage("reply:st1")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("No momento estamos fechados"))
    }

    @Test
    fun `thanks right after the erase confirmation never replaces Seus dados foram apagados with the name question`() = runBlocking<Unit> {
        // APAGAR (LGPD) confirmado com "1" e um "obrigado" no mesmo lote: o cliente PRECISA ler que os dados foram apagados.
        // Depois do apagar a conversa volta ao START com o cadastro vazio; sem a trava, o "obrigado" reabria o cadastro
        // e a pergunta do nome cancelava a confirmação do apagamento antes de ela sair.
        t += 5_000L
        assertEquals(SendResult.Sent, proc().process(batch(otherChat, event("st3", "APAGAR", t))))
        val beforeErase = sent().size
        t += 5_000L
        assertEquals(
            SendResult.Sent,
            proc().process(batch(otherChat, event("st4", "1", t - 1), event("st5", "obrigado", t))),
        )
        assertEquals(beforeErase + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("Seus dados foram apagados"))
        assertFalse(sent().last(), sent().last().contains("qual é o seu *nome*"))
        assertEquals("SENT", db.dao().outboxMessage("reply:st4")?.state)
        assertNull("o 'obrigado' do mesmo lote não gera resposta própria", db.dao().outboxMessage("reply:st5"))
        assertNotNull(db.dao().client("client2")?.anonymizedAt)

        // Controle: depois que a confirmação do apagamento SAIU, o próximo "oi" volta a abrir o cadastro normalmente.
        t += 5_000L
        assertEquals(SendResult.Sent, proc().process(batch(otherChat, event("st6", "oi", t))))
        assertTrue(sent().last(), sent().last().contains("qual é o seu *nome*"))
    }

    @Test
    fun `burst 3 after alter items on review never removes from the reopened cart`() = runBlocking<Unit> {
        toReviewStep("ai")

        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evAlter = event("ai-2", "2", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evAlter)),
        )
        assertEquals(OrderStep.CART, state().step)
        assertEquals(1, state().cart.size)
        assertEquals("PENDING", db.dao().outboxMessage("reply:ai-2")?.state)
        assertEquals(before, sent().size)

        t += 500L
        val evRemove = event("ai-3", "3", t)
        snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evAlter, evRemove)),
        )
        assertEquals(OrderStep.CART, state().step)
        assertEquals("3 em rajada não pode remover item do carrinho reaberto ainda não visto", 1, state().cart.size)
        assertEquals("PENDING", db.dao().outboxMessage("reply:ai-2")?.state)
        assertNull(db.dao().outboxMessage("reply:ai-3"))
        assertEquals(before, sent().size)

        assertEquals(SendResult.Sent, proc().process(batch(chat, evAlter, evRemove)))
        assertEquals(OrderStep.CART, state().step)
        assertEquals(1, state().cart.size)
        assertEquals("SENT", db.dao().outboxMessage("reply:ai-2")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("3️⃣ *Tirar último item*"))

        clientSays("ai-4", "2")
        assertEquals(OrderStep.QUANTITY, state().step)
    }

    @Test
    fun `burst 2 after alter address on review never picks from the reopened neighborhood list`() = runBlocking<Unit> {
        toReviewStep("aa")

        val before = sent().size
        var snapshotValid = true
        t += 5_000L
        val evAlter = event("aa-3", "3", t)
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evAlter)),
        )
        assertEquals(OrderStep.NEIGHBORHOOD, state().step)
        assertNull(state().neighborhoodId)
        assertEquals("PENDING", db.dao().outboxMessage("reply:aa-3")?.state)
        assertEquals(before, sent().size)

        t += 500L
        val evPick = event("aa-2", "2", t)
        snapshotValid = true
        assertNull(
            proc(
                pacing = ReplyPacing { snapshotValid = false },
                snapshotCurrent = { snapshotValid },
            ).process(batch(chat, evAlter, evPick)),
        )
        assertEquals(OrderStep.NEIGHBORHOOD, state().step)
        assertNull("2 em rajada não pode escolher da lista de bairros reaberta ainda não vista", state().neighborhoodId)
        assertEquals("PENDING", db.dao().outboxMessage("reply:aa-3")?.state)
        assertNull(db.dao().outboxMessage("reply:aa-2"))
        assertEquals(before, sent().size)

        assertEquals(SendResult.Sent, proc().process(batch(chat, evAlter, evPick)))
        assertEquals(OrderStep.NEIGHBORHOOD, state().step)
        assertNull("após envio da lista reaberta, neighborhoodId segue nulo", state().neighborhoodId)
        assertEquals("SENT", db.dao().outboxMessage("reply:aa-3")?.state)
        assertEquals(before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Centro"))
        assertTrue(sent().last(), sent().last().contains("2️⃣ Vila Nova"))

        clientSays("aa-4", "2")
        assertEquals(OrderStep.ADDRESS_TEXT, state().step)
        assertEquals("nb-vila-nova", state().neighborhoodId)
    }

    @Test
    fun `cold sold out while the client chooses - quantity in the same burst never buys natural before the notice is read`() = runBlocking<Unit> {
        toProductList()
        clientSays("cf1", "1")
        assertEquals(OrderStep.TEMPERATURE, state().step)
        val before = sent().size
        val repo = RoomCatalogRepository(db)
        SampleCatalog.adegaDoZe().variants.filter { it.productId == "p-heineken" }.forEach {
            assertTrue(repo.setVariantInStock(it.id, Temperature.COLD, false))
        }

        // "1" = Gelada, "6" = seis unidades, no mesmo lote.
        clientBursts("cf2", "1", "cf3", "6")

        assertEquals(OrderStep.QUANTITY, state().step)
        assertTrue("não compra natural sem o cliente ter lido o aviso", state().cart.isEmpty())
        assertEquals("uma resposta só", before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("Agora só temos *natural*"))

        clientSays("cf4", "6")
        assertEquals("depois do aviso, a quantidade vale", listOf(6), state().cart.map { it.quantity })
        assertEquals(listOf(Temperature.NATURAL), state().cart.map { it.temperature })
    }

    @Test
    fun `neighborhood paused during payment - number in the same burst never picks another neighborhood and fee`() = runBlocking<Unit> {
        toPaymentStep("np")
        assertEquals("nb-centro", state().neighborhoodId)
        val before = sent().size
        val centro = SampleCatalog.adegaDoZe().neighborhoods.first { it.id == "nb-centro" }
        RoomStoreRepository(db).saveNeighborhood(centro.copy(active = false))

        // "1" = Pix, "1" = Confirmar: o cliente ainda não viu a lista de bairros refeita.
        clientBursts("npb1", "1", "npb2", "1")

        assertEquals(OrderStep.NEIGHBORHOOD, state().step)
        assertNull("nenhum bairro é escolhido sozinho", state().neighborhoodId)
        assertEquals("uma resposta só", before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("1️⃣ Vila Nova"))

        clientSays("npb3", "1")
        assertEquals("depois de ver a lista, o 1 é Vila Nova", "nb-vila-nova", state().neighborhoodId)
    }

    @Test
    fun `item sold out during payment - number in the same burst never hides the removed item notice`() = runBlocking<Unit> {
        toPaymentStep("ri")
        val before = sent().size
        assertTrue(RoomCatalogRepository(db).setProductInStock("p-heineken", false))

        clientBursts("rib1", "1", "rib2", "1")

        assertEquals(OrderStep.CATEGORY, state().step)
        assertTrue(state().cart.isEmpty())
        assertEquals("uma resposta só", before + 1, sent().size)
        assertTrue("o cliente lê qual item saiu: ${sent().last()}", sent().last().contains("Heineken"))

        clientSays("rib3", "1")
        assertEquals("depois do aviso, o 1 abre a categoria", OrderStep.PRODUCT, state().step)
    }

    @Test
    fun `cart already has every unit - quantity in the same burst never closes the cart before the notice is read`() = runBlocking<Unit> {
        toProductList()
        fromProductListToCart("eu")
        val repo = RoomCatalogRepository(db)
        SampleCatalog.adegaDoZe().variants.filter { it.productId == "p-heineken" }.forEach {
            assertTrue(repo.saveVariant(it.copy(stockCount = 1)))
        }
        clientSays("eu4", "4")
        assertEquals(OrderStep.PRODUCT, state().step)
        clientSays("eu5", "1")
        assertEquals(OrderStep.TEMPERATURE, state().step)
        val before = sent().size

        // "1" = Gelada, "1" = uma unidade: o carrinho já tem a única que existe.
        clientBursts("eu6", "1", "eu7", "1")

        assertEquals("o 1 da quantidade não vira Fechar pedido", OrderStep.CART, state().step)
        assertEquals("uma resposta só", before + 1, sent().size)
        assertTrue(sent().last(), sent().last().contains("todas as unidades disponíveis"))

        clientSays("eu8", "1")
        assertEquals("depois do aviso, o 1 fecha o pedido", OrderStep.NEIGHBORHOOD, state().step)
        assertEquals(listOf(1), state().cart.map { it.quantity })
    }

    @Test
    fun `temperature list left with one option - number in the same burst never becomes the quantity`() = runBlocking<Unit> {
        toProductList()
        clientSays("to1", "1")
        assertEquals(OrderStep.TEMPERATURE, state().step)
        val before = sent().size
        val fardo = SampleCatalog.adegaDoZe().variants.first { it.id == SampleCatalog.VAR_HEINEKEN_FARDO_ID }
        assertTrue(RoomCatalogRepository(db).saveVariant(fardo.copy(naturalInStock = false)))

        // O 2 da tela velha é a natural, que acabou.
        clientBursts("to2", "abc", "to3", "2")

        assertEquals(OrderStep.QUANTITY, state().step)
        assertTrue("o 2 da lista velha não vira 2 geladas", state().cart.isEmpty())
        assertEquals("uma resposta só", before + 1, sent().size)

        clientSays("to4", "3")
        assertEquals("depois da pergunta, o número é a quantidade", listOf(3), state().cart.map { it.quantity })
        assertEquals(listOf(Temperature.COLD), state().cart.map { it.temperature })
    }

    @Test
    fun `nothing changed in the store - numbers typed ahead in the same burst still work`() = runBlocking<Unit> {
        toProductList()
        clientSays("ta1", "1")
        assertEquals(OrderStep.TEMPERATURE, state().step)

        clientBursts("ta2", "1", "ta3", "6")

        assertEquals(OrderStep.CART, state().step)
        assertEquals(listOf(6), state().cart.map { it.quantity })
        assertEquals(listOf(Temperature.COLD), state().cart.map { it.temperature })
    }
}
