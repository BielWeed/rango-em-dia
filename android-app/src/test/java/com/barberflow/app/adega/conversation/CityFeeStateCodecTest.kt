package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** O "Outro bairro" viaja no estado da conversa só como o id reservado e o token "city": sem campo novo. */
class CityFeeStateCodecTest {
    @Test
    fun `state at Outro bairro survives the save and load of the conversation`() {
        val original = OrderConversationState(
            step = OrderStep.NEIGHBORHOOD,
            orderKey = "k-city",
            menu = listOf("nb:nb-centro", "city", "prev"),
            page = 1,
            neighborhoodId = CITY_NEIGHBORHOOD_ID,
            address = "Rua das Palmeiras, 123, Centro",
        )
        val decoded = OrderStateCodec.decode(OrderStateCodec.encode(original)) { "unused" }
        assertEquals(original, decoded)
    }

    @Test
    fun `conversation saved before the city fee existed decodes the same as always`() {
        val legacy = JSONObject(
            OrderStateCodec.encode(OrderConversationState(step = OrderStep.NEIGHBORHOOD, orderKey = "k-old", menu = listOf("nb:nb-centro"))),
        )
        assertFalse(legacy.has("cityFee"))
        val decoded = OrderStateCodec.decode(legacy.toString()) { "unused" }
        assertEquals(OrderStep.NEIGHBORHOOD, decoded.step)
        assertEquals(listOf("nb:nb-centro"), decoded.menu)
        assertEquals(null, decoded.neighborhoodId)
    }
}
