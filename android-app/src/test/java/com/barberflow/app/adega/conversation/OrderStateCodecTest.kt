package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderStateCodecTest {
    private val heinekenCold = CartLine(
        productId = "p-hnk",
        variantId = "v-fardo",
        temperature = Temperature.COLD,
        quantity = 1,
        unitPriceCents = 6490L,
        productName = "Heineken",
        variantLabel = "350 ml (fardo c/ 12)",
        isAlcoholic = true,
        hasReturnableDeposit = false,
        depositUnitCents = 0L,
    )

    private val litrao = CartLine(
        productId = "p-skol",
        variantId = "v-litrao",
        temperature = Temperature.COLD,
        quantity = 3,
        unitPriceCents = 1090L,
        productName = "Skol Litrão",
        variantLabel = "1 L",
        isAlcoholic = true,
        hasReturnableDeposit = true,
        depositUnitCents = 500L,
    )

    private val gelo = CartLine(
        productId = "p-gelo",
        variantId = "v-gelo-5",
        temperature = Temperature.NONE,
        quantity = 1,
        unitPriceCents = 2200L,
        productName = "Gelo filtrado",
        variantLabel = "5 kg",
        isAlcoholic = false,
        hasReturnableDeposit = false,
        depositUnitCents = 0L,
    )

    @Test
    fun `round trip keeps every field`() {
        val original = OrderConversationState(
            step = OrderStep.REVIEW,
            orderKey = "order-key-123",
            cart = listOf(litrao.copy(priceUpdated = true), gelo),
            menu = listOf("cat:cervejas", "offer:p-skol|v-litrao|COLD", "more"),
            page = 2,
            categoryId = "cat-cervejas",
            minorThisSession = true,
            customerBringsDeposit = false,
            neighborhoodId = "nb-centro",
            address = "Localização na conversa — Casa 48, portão azul",
            hasLocationPin = true,
            addressLocked = true,
            paymentMethod = PaymentMethod.CASH,
            cashChangeForCents = 10000L,
            reviewedTotalCents = 7470L,
            invalidCount = 2,
            mediaCount = 1,
            softErrorCount = 1,
            firstContact = true,
            handoffOutboxId = "reply:ev-9",
            addressPromptOutboxId = "reply:ev-7",
            reviewOutboxId = "reply:ev-8",
            priceUpdatePending = true,
            closedNoticeUntil = 1_797_556_200_000L,
            closedNoticeOutboxId = "reply:ev-10",
            selectedProductId = "p-skol",
            selectedVariantId = "v-litrao",
            selectedTemperature = Temperature.COLD,
            version = 1,
        )

        var generatorCalled = false
        val encoded = OrderStateCodec.encode(original)
        val decoded = OrderStateCodec.decode(encoded) {
            generatorCalled = true
            "unused-key"
        }

        assertFalse(generatorCalled)
        assertEquals(original, decoded)
        assertEquals(5470L, decoded.subtotalCents)
        assertEquals(1500L, decoded.depositCents)
        assertEquals(3, decoded.bottleQuantity)
        assertTrue(decoded.containsAlcohol)

        val minimal = OrderConversationState(orderKey = "order-min")
        assertEquals(minimal, OrderStateCodec.decode(OrderStateCodec.encode(minimal)) { "unused" })
    }

    @Test
    fun `state saved before the closed notice existed decodes without a notice window`() {
        val legacy = JSONObject(OrderStateCodec.encode(OrderConversationState(orderKey = "k-legacy")))
        assertFalse(legacy.has("closedNoticeUntil"))
        assertFalse(legacy.has("closedNoticeOutboxId"))
        val decoded = OrderStateCodec.decode(legacy.toString()) { "unused" }
        assertNull(decoded.closedNoticeUntil)
        assertNull(decoded.closedNoticeOutboxId)

        // Estado gravado pela versão anterior (só a janela, sem o id do aviso): lê como "não entregue".
        val windowOnly = JSONObject(OrderStateCodec.encode(OrderConversationState(orderKey = "k-window")))
            .put("closedNoticeUntil", 1_797_556_200_000L)
        val windowDecoded = OrderStateCodec.decode(windowOnly.toString()) { "unused" }
        assertEquals(1_797_556_200_000L, windowDecoded.closedNoticeUntil)
        assertNull(windowDecoded.closedNoticeOutboxId)
    }

    @Test
    fun `rebuilt menu outbox id travels inside the state json and old json without it decodes as none`() {
        val rebuilt = OrderConversationState(
            step = OrderStep.PRODUCT,
            orderKey = "k-rebuilt",
            menu = listOf("offer:p-a|v-a|COLD", "more"),
            categoryId = "cat-a",
            screenOutboxId = "reply:ev-9",
        )
        val json = JSONObject(OrderStateCodec.encode(rebuilt))
        assertEquals("reply:ev-9", json.getString("screenOutboxId"))
        assertEquals(rebuilt, OrderStateCodec.decode(json.toString()) { "unused" })

        // Sem lista refeita o campo nem é gravado, e estado de antes do campo lê como "nenhuma lista refeita pendente".
        val plain = JSONObject(OrderStateCodec.encode(OrderConversationState(orderKey = "k-plain")))
        assertFalse(plain.has("screenOutboxId"))
        assertNull(OrderStateCodec.decode(plain.toString()) { "unused" }.screenOutboxId)
        // O campo se chamava "rebuiltOutboxId" até a 0.4.4: conversa em andamento na atualização segue segurando.
        plain.put("rebuiltOutboxId", "reply:ev-8")
        assertEquals("reply:ev-8", OrderStateCodec.decode(plain.toString()) { "unused" }.screenOutboxId)
        assertEquals(OrderConversationState.CURRENT_VERSION, OrderStateCodec.decode(json.toString()) { "unused" }.version)
    }

    @Test
    fun `staged selection fields round trip and legacy state without them decodes cleanly keeping version 1`() {
        assertEquals(1, OrderConversationState.CURRENT_VERSION)

        val variantState = OrderConversationState(
            step = OrderStep.VARIANT,
            orderKey = "k-var",
            categoryId = "cat-cervejas",
            selectedProductId = "p-hnk",
            menu = listOf("var:v-un", "var:v-fardo"),
        )
        assertEquals(variantState, OrderStateCodec.decode(OrderStateCodec.encode(variantState)) { "unused" })

        val tempState = OrderConversationState(
            step = OrderStep.TEMPERATURE,
            orderKey = "k-temp",
            categoryId = "cat-cervejas",
            selectedProductId = "p-hnk",
            selectedVariantId = "v-fardo",
            menu = listOf("temp:COLD", "temp:NATURAL"),
        )
        assertEquals(tempState, OrderStateCodec.decode(OrderStateCodec.encode(tempState)) { "unused" })

        val qtyState = OrderConversationState(
            step = OrderStep.QUANTITY,
            orderKey = "k-qty",
            categoryId = "cat-cervejas",
            selectedProductId = "p-hnk",
            selectedVariantId = "v-fardo",
            selectedTemperature = Temperature.COLD,
        )
        assertEquals(qtyState, OrderStateCodec.decode(OrderStateCodec.encode(qtyState)) { "unused" })

        // Estado gravado antes das etapas novas: versão 1, sem selected*, com menu antigo `offer:...` e carrinho vivo.
        val legacyJson = """
            {
              "version": 1,
              "step": "PRODUCT",
              "orderKey": "k-old-cart",
              "categoryId": "cat-cervejas",
              "menu": ["offer:p-hnk|v-fardo|COLD", "offer:p-hnk|v-fardo|NATURAL"],
              "page": 0,
              "cart": [
                {
                  "productId": "p-gelo",
                  "variantId": "v-gelo-5",
                  "temperature": "NONE",
                  "quantity": 2,
                  "unitPriceCents": 2200,
                  "productName": "Gelo filtrado",
                  "variantLabel": "5 kg",
                  "isAlcoholic": false,
                  "hasReturnableDeposit": false,
                  "depositUnitCents": 0
                }
              ]
            }
        """.trimIndent()
        var fallbackUsed = false
        val decoded = OrderStateCodec.decode(legacyJson) {
            fallbackUsed = true
            "fresh"
        }
        assertFalse(fallbackUsed)
        assertEquals(OrderStep.PRODUCT, decoded.step)
        assertEquals("k-old-cart", decoded.orderKey)
        assertEquals(listOf("offer:p-hnk|v-fardo|COLD", "offer:p-hnk|v-fardo|NATURAL"), decoded.menu)
        assertEquals(1, decoded.cart.size)
        assertEquals(2, decoded.cart.single().quantity)
        assertNull(decoded.selectedProductId)
        assertNull(decoded.selectedVariantId)
        assertNull(decoded.selectedTemperature)
    }

    @Test
    fun `broken previous balloon is dropped and the order stays`() {
        val pedido = com.barberflow.app.cardapio.Pedido(parte = com.barberflow.app.cardapio.Parte.ENDERECO, bairroId = "centro")
        val state = OrderConversationState(step = OrderStep.PEDIDO, orderKey = "k-balao", pedido = pedido, balao = BalaoAnterior(pedido, listOf("Av 7"), 1))
        assertEquals(state, OrderStateCodec.decode(OrderStateCodec.encode(state)) { "unused" })
        for (estraga in listOf<(JSONObject) -> Unit>({ it.remove("pedido") }, { it.put("pedido", JSONObject().put("parte", "NAO_EXISTE")) }, { it.remove("textos") }, { it.put("erros", "x") })) {
            val json = JSONObject(OrderStateCodec.encode(state)).also { estraga(it.getJSONObject("balao")) }
            assertEquals(state.copy(balao = null), OrderStateCodec.decode(json.toString()) { "unused" })
        }
    }

    @Test
    fun `broken json starts fresh`() {
        val zeroQuantityJson = JSONObject(
            OrderStateCodec.encode(OrderConversationState(orderKey = "k-valid", cart = listOf(heinekenCold))),
        ).apply {
            getJSONArray("cart").getJSONObject(0).put("quantity", 0)
        }.toString()

        val badPaymentJson = JSONObject(
            OrderStateCodec.encode(OrderConversationState(orderKey = "k-pay", paymentMethod = PaymentMethod.PIX)),
        ).put("paymentMethod", "CRYPTO").toString()

        val tooManyLinesJson = JSONObject(
            OrderStateCodec.encode(OrderConversationState(orderKey = "k-many", cart = listOf(gelo))),
        ).apply {
            val line = getJSONArray("cart").getJSONObject(0)
            val oversized = JSONArray()
            repeat(31) { oversized.put(JSONObject(line.toString())) }
            put("cart", oversized)
        }.toString()

        val cases = listOf<String?>(
            "{",
            null,
            "",
            "   ",
            "[]",
            """{"version":99}""",
            """{"version":1,"step":"NAO_EXISTE","orderKey":"k1"}""",
            zeroQuantityJson,
            badPaymentJson,
            tooManyLinesJson,
        )

        cases.forEachIndexed { index, raw ->
            val expectedKey = "fresh-$index"
            val decoded = OrderStateCodec.decode(raw) { expectedKey }
            assertEquals(OrderConversationState(orderKey = expectedKey), decoded)
        }
    }

    @Test
    fun `cart line label formats temperature`() {
        assertEquals("Heineken 350 ml (fardo c/ 12) · gelada", heinekenCold.label)
        assertEquals("Heineken 350 ml (fardo c/ 12)", heinekenCold.labelWithoutTemperature)

        val natural = heinekenCold.copy(temperature = Temperature.NATURAL, unitPriceCents = 5990L)
        assertEquals("Heineken 350 ml (fardo c/ 12) · natural", natural.label)
        assertEquals("Heineken 350 ml (fardo c/ 12)", natural.labelWithoutTemperature)

        assertEquals("Gelo filtrado 5 kg", gelo.label)
        assertEquals("Gelo filtrado 5 kg", gelo.labelWithoutTemperature)
        assertEquals(6490L, heinekenCold.lineTotalCents)
        assertEquals(3270L, litrao.lineTotalCents)
    }

    @Test
    fun `deposit counted only without bottle`() {
        val withoutBottle = OrderConversationState(
            orderKey = "k-dep-1",
            cart = listOf(litrao, gelo),
            customerBringsDeposit = false,
        )
        assertEquals(1500L, withoutBottle.depositCents)
        assertEquals(3, withoutBottle.bottleQuantity)
        assertEquals(5470L, withoutBottle.subtotalCents)

        val withBottle = withoutBottle.copy(customerBringsDeposit = true)
        assertEquals(0L, withBottle.depositCents)
        assertEquals(3, withBottle.bottleQuantity)

        val unanswered = withoutBottle.copy(customerBringsDeposit = null)
        assertEquals(0L, unanswered.depositCents)
        assertEquals(3, unanswered.bottleQuantity)
    }

    @Test
    fun `free text steps`() {
        val expected = setOf(
            OrderStep.ASK_NAME,
            OrderStep.QUANTITY,
            OrderStep.ADDRESS_TEXT,
            OrderStep.ADDRESS_LOCATION_COMPLEMENT,
            OrderStep.CHANGE,
            OrderStep.PEDIDO,
        )
        val actual = OrderStep.entries.filter { it.acceptsFreeText }.toSet()
        assertEquals(expected, actual)
    }

    @Test
    fun `cart line and state enforce bounds`() {
        assertThrows(IllegalArgumentException::class.java) { heinekenCold.copy(quantity = 0) }
        assertThrows(IllegalArgumentException::class.java) { heinekenCold.copy(quantity = 1000) }
        assertThrows(IllegalArgumentException::class.java) { heinekenCold.copy(unitPriceCents = -1L) }
        assertThrows(IllegalArgumentException::class.java) { heinekenCold.copy(unitPriceCents = Cents.MAX + 1L) }
        assertThrows(IllegalArgumentException::class.java) {
            heinekenCold.copy(hasReturnableDeposit = false, depositUnitCents = 500L)
        }

        val thirtyLines = OrderConversationState(orderKey = "k-30", cart = List(30) { gelo })
        assertEquals(30, thirtyLines.cart.size)
        assertFalse(thirtyLines.containsAlcohol)

        assertThrows(IllegalArgumentException::class.java) {
            OrderConversationState(orderKey = "k-31", cart = List(31) { gelo })
        }
        assertThrows(IllegalArgumentException::class.java) {
            OrderConversationState(orderKey = "k-rev-neg", reviewedTotalCents = -1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OrderConversationState(orderKey = "k-rev-max", reviewedTotalCents = Cents.MAX + 1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OrderConversationState(orderKey = "k-soft-neg", softErrorCount = -1)
        }
    }

    @Test
    fun `state without reviewed total decodes`() {
        val withReviewed = OrderConversationState(
            step = OrderStep.REVIEW,
            orderKey = "legacy-order-key",
            cart = listOf(heinekenCold),
            neighborhoodId = "nb-centro",
            address = "Rua das Flores, 120",
            paymentMethod = PaymentMethod.PIX,
            reviewedTotalCents = 6990L,
            softErrorCount = 1,
            addressPromptOutboxId = "reply:addr-legacy",
            priceUpdatePending = true,
        )
        val legacyJson = JSONObject(OrderStateCodec.encode(withReviewed)).apply {
            remove("reviewedTotalCents")
            remove("softErrorCount")
            remove("addressPromptOutboxId")
            remove("priceUpdatePending")
            getJSONArray("cart").getJSONObject(0).remove("priceUpdated")
        }.toString()

        var generatorCalled = false
        val decoded = OrderStateCodec.decode(legacyJson) {
            generatorCalled = true
            "unused-key"
        }

        assertFalse(generatorCalled)
        assertEquals(OrderStep.REVIEW, decoded.step)
        assertEquals("legacy-order-key", decoded.orderKey)
        assertEquals(listOf(heinekenCold), decoded.cart)
        assertFalse(decoded.cart.single().priceUpdated)
        assertEquals("nb-centro", decoded.neighborhoodId)
        assertEquals("Rua das Flores, 120", decoded.address)
        assertEquals(PaymentMethod.PIX, decoded.paymentMethod)
        assertNull(decoded.reviewedTotalCents)
        assertEquals(0, decoded.softErrorCount)
        assertNull(decoded.addressPromptOutboxId)
        assertFalse(decoded.priceUpdatePending)
    }
}
