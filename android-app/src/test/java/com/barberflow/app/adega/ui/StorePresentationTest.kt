package com.barberflow.app.adega.ui

import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorePresentationTest {
    @Test
    fun `turning on pix first without key is refused`() {
        val before = StoreSettings(acceptPix = true, pixKey = "", newNumberPixFirst = false)
        val after = before.copy(newNumberPixFirst = true)

        val result = applyPixGuard(before, after)

        assertEquals(before, result.settings)
        assertFalse(result.settings.newNumberPixFirst)
        assertEquals("Para exigir Pix antes, ligue o Pix e cadastre a chave.", result.notice)
    }

    @Test
    fun `removing pix key turns pix first off`() {
        val before = StoreSettings(acceptPix = true, pixKey = "adega@exemplo.com", newNumberPixFirst = true)

        val clearedKey = applyPixGuard(before, before.copy(pixKey = ""))
        assertEquals("", clearedKey.settings.pixKey)
        assertFalse(clearedKey.settings.newNumberPixFirst)
        assertEquals(
            "Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir.",
            clearedKey.notice,
        )

        val disabledPix = applyPixGuard(before, before.copy(acceptPix = false))
        assertFalse(disabledPix.settings.acceptPix)
        assertFalse(disabledPix.settings.newNumberPixFirst)
        assertEquals(
            "Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir.",
            disabledPix.notice,
        )
    }

    @Test
    fun `pix first with key is kept`() {
        val before = StoreSettings(acceptPix = true, pixKey = "adega@exemplo.com", newNumberPixFirst = false)
        val after = before.copy(newNumberPixFirst = true)

        val result = applyPixGuard(before, after)

        assertEquals(after, result.settings)
        assertTrue(result.settings.newNumberPixFirst)
        assertNull(result.notice)
    }

    @Test
    fun `hours label`() {
        val uniform = (1..7).map { day ->
            StoreHours("h-$day", dayOfWeek = day, openMinute = 17 * 60, closeMinute = 2 * 60)
        }
        assertEquals("17h às 2h", hoursLabel(useSchedule = true, hours = uniform))
        assertEquals("Sem horário", hoursLabel(useSchedule = false, hours = uniform))
        assertEquals("Fechada · sem turnos", hoursLabel(useSchedule = true, hours = emptyList()))
        assertEquals("Sem horário", hoursLabel(useSchedule = false, hours = emptyList()))

        val withMinutes = listOf(
            StoreHours("h-1", dayOfWeek = 5, openMinute = 17 * 60 + 30, closeMinute = 2 * 60),
        )
        assertEquals("17h30 às 2h", hoursLabel(useSchedule = true, hours = withMinutes))

        val mixed = listOf(
            StoreHours("h-1", dayOfWeek = 5, openMinute = 17 * 60, closeMinute = 2 * 60),
            StoreHours("h-2", dayOfWeek = 6, openMinute = 15 * 60, closeMinute = 3 * 60),
        )
        assertEquals("2 turnos", hoursLabel(useSchedule = true, hours = mixed))
    }

    @Test
    fun `neighborhoods label`() {
        val eight = listOf(
            Neighborhood("b1", "Centro", 500L),
            Neighborhood("b2", "Jardim América", 600L),
            Neighborhood("b3", "Vila Nova", 700L),
            Neighborhood("b4", "São José", 800L),
            Neighborhood("b5", "Santa Luzia", 900L),
            Neighborhood("b6", "Boa Vista", 1000L),
            Neighborhood("b7", "Industrial", 1100L),
            Neighborhood("b8", "Planalto", 1200L),
            Neighborhood("b9", "Inativo", 5000L, active = false),
        )
        assertEquals("8 bairros · R$ 5 a 12", neighborhoodsLabel(eight))
        assertEquals("1 bairro · R$ 7", neighborhoodsLabel(listOf(Neighborhood("b1", "Vila Nova", 700L))))
        assertEquals("Nenhum bairro", neighborhoodsLabel(emptyList()))
        assertEquals("Nenhum bairro", neighborhoodsLabel(listOf(Neighborhood("b9", "Inativo", 500L, active = false))))
    }

    @Test
    fun `alcohol label off`() {
        assertEquals("Desligado", alcoholLabel(StoreSettings(alcoholCutoffEnabled = false)))
        assertEquals(
            "22h às 8h",
            alcoholLabel(
                StoreSettings(
                    alcoholCutoffEnabled = true,
                    alcoholStartMinute = 8 * 60,
                    alcoholEndMinute = 22 * 60,
                ),
            ),
        )
        assertEquals("30 a 45 min", deliveryTimeLabel(StoreSettings()))
    }

    @Test
    fun `price line matches png`() {
        val heineken = Product("p-hnk", "cat-beer", "Heineken 350 ml", isAlcoholic = true)
        val lata = ProductVariant("v-lata", heineken.id, "Lata", naturalPriceCents = 650L, coldPriceCents = 650L, sortOrder = 1)
        val fardo = ProductVariant("v-fardo", heineken.id, "Fardo 12", naturalPriceCents = 6990L, coldPriceCents = 6990L, sortOrder = 2)
        assertEquals("Lata R$ 6,50 · Fardo 12 R$ 69,90", productPriceLine(heineken, listOf(fardo, lata)))
        assertEquals("Gelada ou natural", productSubtitle(heineken, listOf(lata, fardo)))

        val lataGeladaMaisCara = lata.copy(coldPriceCents = 690L)
        assertEquals(
            "Lata R$ 6,50 (gelada R$ 6,90) · Fardo 12 R$ 69,90",
            productPriceLine(heineken, listOf(lataGeladaMaisCara, fardo)),
        )

        val brahma = Product("p-brahma", "cat-beer", "Brahma Litrão", isAlcoholic = true)
        val litrao = ProductVariant(
            id = "v-litrao",
            productId = brahma.id,
            label = "1 L",
            naturalPriceCents = 999L,
            coldPriceCents = 999L,
            hasReturnableDeposit = true,
            depositPriceCents = 800L,
        )
        assertEquals("R$ 9,99 · sem casco para trocar + R$ 8", productPriceLine(brahma, listOf(litrao)))
        assertEquals("Retornável · gelada ou natural", productSubtitle(brahma, listOf(litrao)))

        val combo = Product("p-combo", "cat-combo", "Combo Gin", isCombo = true, isAlcoholic = true, temperatureApplies = false)
        val comboVar = ProductVariant("v-combo", combo.id, "Combo", naturalPriceCents = 8990L, coldPriceCents = null)
        assertEquals("R$ 89,90 · preço fechado", productPriceLine(combo, listOf(comboVar)))
        assertEquals("Combo", productSubtitle(combo, listOf(comboVar)))

        val whisky = Product("p-whisky", "cat-dest", "Red Label", isAlcoholic = true, temperatureApplies = true)
        val whiskyVar = ProductVariant("v-whisky", whisky.id, "1 L", naturalPriceCents = 11_990L, coldPriceCents = null)
        assertEquals("R$ 119,90", productPriceLine(whisky, listOf(whiskyVar)))
        assertEquals("Só natural", productSubtitle(whisky, listOf(whiskyVar)))

        val gelo = Product("p-gelo", "cat-extra", "Gelo 5 kg", isAlcoholic = false, temperatureApplies = false)
        val geloVar = ProductVariant("v-gelo", gelo.id, "5 kg", naturalPriceCents = 1400L, coldPriceCents = null)
        assertEquals("R$ 14,00", productPriceLine(gelo, listOf(geloVar)))
        assertEquals("", productSubtitle(gelo, listOf(geloVar)))

        // Sem temperatura o pedido cobra só o natural: o preço gelado não aparece nem substitui.
        assertEquals("R$ 14,00", productPriceLine(gelo, listOf(geloVar.copy(coldPriceCents = 1600L))))
        assertEquals("sem preço", productPriceLine(gelo, listOf(geloVar.copy(naturalPriceCents = null, coldPriceCents = 1600L))))
    }
}
