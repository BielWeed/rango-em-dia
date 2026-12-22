package com.barberflow.app.adega.ui

import com.barberflow.app.adega.data.NeighborhoodEntity
import com.barberflow.app.adega.data.ProductEntity
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Resumo na aba Adega e orientação inicial com a "Taxa para o resto da cidade". */
class CityFeePresentationTest {
    private val centro = Neighborhood("b1", "Centro", 500L)
    private val vila = Neighborhood("b2", "Vila Nova", 700L)

    private fun steps(
        neighborhoods: List<NeighborhoodEntity>,
        cityFeeCents: Long?,
    ) = evaluateAdegaOnboarding(
        robot = null,
        products = listOf(ProductEntity(id = "p1", categoryId = "c1", name = "Cerveja", active = true)),
        neighborhoods = neighborhoods,
        storeSettings = StoreSettingsEntity(storeName = "Adega Central", acceptPix = true, pixKey = "adega@central.com", cityDeliveryFeeCents = cityFeeCents),
    ).steps.first { it.id == AdegaOnboardingStepId.NEIGHBORHOODS }

    @Test
    fun `summary line mentions the city fee`() {
        assertEquals("Nenhum bairro", neighborhoodsLabel(emptyList()))
        assertEquals("Nenhum bairro", neighborhoodsLabel(emptyList(), cityFeeCents = null))
        assertEquals("Só o resto da cidade · R$ 9", neighborhoodsLabel(emptyList(), cityFeeCents = 900L))
        assertEquals("Só o resto da cidade · Grátis", neighborhoodsLabel(emptyList(), cityFeeCents = 0L))
        assertEquals("Só o resto da cidade · R$ 9", neighborhoodsLabel(listOf(centro.copy(active = false)), cityFeeCents = 900L))
        assertEquals(
            "2 bairros · R$ 5 a 7 · resto da cidade R$ 9",
            neighborhoodsLabel(listOf(centro, vila), cityFeeCents = 900L),
        )
        assertEquals("2 bairros · R$ 5 a 7", neighborhoodsLabel(listOf(centro, vila), cityFeeCents = null))
    }

    @Test
    fun `store with only the city fee counts as ready to deliver`() {
        val onlyCity = steps(neighborhoods = emptyList(), cityFeeCents = 900L)
        assertTrue(onlyCity.done)

        val freeCity = steps(neighborhoods = emptyList(), cityFeeCents = 0L)
        assertTrue("taxa 0 é entrega grátis, não em branco", freeCity.done)

        val pausedPlusCity = steps(
            neighborhoods = listOf(NeighborhoodEntity("b1", "Centro", 500L, active = false)),
            cityFeeCents = 900L,
        )
        assertTrue(pausedPlusCity.done)
    }

    @Test
    fun `neither neighborhood nor city fee is still pending`() {
        assertFalse(steps(neighborhoods = emptyList(), cityFeeCents = null).done)
        assertFalse(steps(neighborhoods = listOf(NeighborhoodEntity("b1", "Centro", 500L, active = false)), cityFeeCents = null).done)
        assertTrue(steps(neighborhoods = listOf(NeighborhoodEntity("b1", "Centro", 500L)), cityFeeCents = null).done)
    }

    @Test
    fun `city fee outside the money range is refused`() {
        assertThrows(IllegalArgumentException::class.java) { StoreSettings(cityDeliveryFeeCents = -1L) }
        assertThrows(IllegalArgumentException::class.java) { StoreSettings(cityDeliveryFeeCents = com.barberflow.app.adega.domain.Cents.MAX + 1) }
        assertEquals(0L, StoreSettings(cityDeliveryFeeCents = 0L).cityDeliveryFeeCents)
    }
}
