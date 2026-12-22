package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Texto que o cliente lê: rodapé da lista de bairros, a linha "Outro bairro" e o pedido de endereço completo. */
class CityFeeFormatterTest {
    private val withEmojis = OrderReplyFormatter(withEmojis = true)
    private val plain = OrderReplyFormatter(withEmojis = false)

    private val listed = listOf(
        NeighborhoodLine("Centro", 500L),
        NeighborhoodLine("Vila Nova", 700L),
    )
    private val city = NeighborhoodLine("Outro bairro", 800L, isCityFallback = true)

    @Test
    fun `footer without a city fee tells the customer to call the store`() {
        val text = withEmojis.format(OrderReply.ChooseNeighborhood(listed))
        assertEquals(
            "*Qual é o seu bairro?* 📍\n\n" +
                "1️⃣ Centro — taxa R$ 5,00\n" +
                "2️⃣ Vila Nova — taxa R$ 7,00\n\n" +
                "Responda com o *número* do bairro. Se o seu bairro não estiver na lista, " +
                "mande *0* e depois *4* para falar com a gente.\n" +
                "0️⃣ Menu principal",
            text,
        )
        assertTrue(plain.format(OrderReply.ChooseNeighborhood(listed)).endsWith("mande *0* e depois *4* para falar com a gente.\n0️⃣ Menu principal"))
    }

    @Test
    fun `footer after a location pin keeps the variant without the store line`() {
        val text = withEmojis.options(OrderReply.ChooseNeighborhood(listed, afterLocation = true))
        assertTrue(text.endsWith("Responda com o *número* do bairro.\n0️⃣ Menu principal"))
        assertFalse(text.contains("loja"))
    }

    @Test
    fun `Outro bairro is the last numbered line with the city fee`() {
        val text = withEmojis.format(OrderReply.ChooseNeighborhood(listed + city, hasCityOption = true))
        assertEquals(
            "*Qual é o seu bairro?* 📍\n\n" +
                "1️⃣ Centro — taxa R$ 5,00\n" +
                "2️⃣ Vila Nova — taxa R$ 7,00\n" +
                "3️⃣ Outro bairro — taxa R$ 8,00\n\n" +
                "Responda com o *número* do bairro. Se o seu bairro não estiver na lista, " +
                "procure *Outro bairro* no fim da lista.\n" +
                "0️⃣ Menu principal",
            text,
        )
    }

    @Test
    fun `free city delivery is shown as R 0,00`() {
        val text = plain.options(OrderReply.ChooseNeighborhood(listed + city.copy(deliveryFeeCents = 0L), hasCityOption = true))
        assertTrue(text.contains("3️⃣ Outro bairro — taxa R$ 0,00"))
    }

    @Test
    fun `earlier page points to Outro bairro at the end and numbers the paging after it`() {
        val first = plain.options(OrderReply.ChooseNeighborhood(listed, hasMore = true, hasCityOption = true))
        assertTrue(first.contains("3️⃣ Ver mais"))
        assertTrue(first.contains("procure *Outro bairro* no fim da lista"))
        assertFalse(first.contains("Outro bairro —"))

        val last = plain.options(OrderReply.ChooseNeighborhood(listed + city, hasPrevious = true, hasCityOption = true))
        assertTrue(last.contains("3️⃣ Outro bairro — taxa R$ 8,00\n\n4️⃣ Anteriores"))
    }

    @Test
    fun `after a location pin the list still shows Outro bairro but not the text footer line`() {
        val text = plain.options(OrderReply.ChooseNeighborhood(listed + city, afterLocation = true, hasCityOption = true))
        assertTrue(text.contains("3️⃣ Outro bairro — taxa R$ 8,00"))
        assertTrue(text.endsWith("Responda com o *número* do bairro.\n0️⃣ Menu principal"))
    }

    @Test
    fun `address request for Outro bairro asks for the neighborhood too`() {
        val text = withEmojis.format(OrderReply.AskAddressText("Outro bairro", askNeighborhood = true))
        assertEquals(
            "*Endereço de entrega* 📍\n\n" +
                "Informe *rua, número, bairro e ponto de referência* (ex.: Rua das Flores, 120, Centro, portão azul).\n\n" +
                "Se preferir, pode mandar sua *localização* por aqui.\n" +
                "0️⃣ Menu principal",
            text,
        )
        assertEquals(
            "*Endereço de entrega*\n\n" +
                "Informe *rua, número, bairro e ponto de referência* (ex.: Rua das Flores, 120, Centro, portão azul).\n\n" +
                "Se preferir, pode mandar sua *localização* por aqui.\n" +
                "0️⃣ Menu principal",
            plain.format(OrderReply.AskAddressText("Outro bairro", askNeighborhood = true)),
        )
    }

    @Test
    fun `address request for a listed neighborhood is unchanged`() {
        val text = withEmojis.format(OrderReply.AskAddressText("Centro"))
        assertTrue(text.startsWith("*Endereço em Centro* 📍"))
        assertTrue(text.contains("Informe *rua, número e ponto de referência*"))
    }

    @Test
    fun `summary shows the city fee in the total`() {
        val line = CartLine(
            productId = "p-gelo",
            variantId = "v-gelo-5kg",
            temperature = Temperature.NONE,
            quantity = 1,
            unitPriceCents = 2200L,
            productName = "Gelo filtrado",
            variantLabel = "5 kg",
        )
        val review = OrderReply.Review(
            cart = listOf(line),
            neighborhood = "Outro bairro",
            deliveryFeeCents = 900L,
            addressDisplay = "Rua das Palmeiras, 123, Centro — Outro bairro",
            paymentMethod = PaymentMethod.PIX,
            eta = "30 a 45 min",
        )
        val text = plain.format(review)
        assertTrue(text.contains("*Entrega (Outro bairro):* R$ 9,00"))
        assertTrue(text.contains("*Total:* R$ 31,00"))
    }
}
