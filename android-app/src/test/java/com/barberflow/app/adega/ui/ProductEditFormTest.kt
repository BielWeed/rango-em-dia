package com.barberflow.app.adega.ui

import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Testes unitários dos atalhos de embalagem, cópia de nome, entrada de estoque e selos no Cardápio. */
class ProductEditFormTest {

    @Test
    fun `packaging presets map short labels to full packaging names`() {
        assertEquals(
            listOf(
                "Unidade" to "Unidade",
                "Lata" to "Lata",
                "Long neck" to "Long neck",
                "Garrafa" to "Garrafa",
                "Fardo 6" to "Fardo com 6",
                "Fardo 12" to "Fardo com 12",
                "Fardo 15" to "Fardo com 15",
                "Caixa 24" to "Caixa com 24",
            ),
            PACKAGING_PRESETS.map { it.chipLabel to it.fillValue },
        )
    }

    @Test
    fun `copiedProductName appends copia suffix and respects 80 char limit`() {
        assertEquals("Heineken 350 ml (cópia)", copiedProductName("Heineken 350 ml"))
        assertEquals("Heineken 350 ml (cópia)", copiedProductName("  Heineken 350 ml  "))

        val longName = "A".repeat(80)
        val copied = copiedProductName(longName)
        assertTrue("nome copiado deve caber em 80 caracteres; veio ${copied.length}", copied.length <= 80)
        assertTrue(copied.endsWith(" (cópia)"))
    }

    @Test
    fun `parseStockCountInput accepts zero to max and refuses invalid values`() {
        assertEquals(0, parseStockCountInput("0"))
        assertEquals(3, parseStockCountInput("3"))
        assertEquals(12, parseStockCountInput(" 12 "))
        assertEquals(ProductVariant.MAX_STOCK_COUNT, parseStockCountInput(ProductVariant.MAX_STOCK_COUNT.toString()))

        assertNull(parseStockCountInput(""))
        assertNull(parseStockCountInput("   "))
        assertNull(parseStockCountInput("-1"))
        assertNull(parseStockCountInput("+3"))
        assertNull(parseStockCountInput("1.5"))
        assertNull(parseStockCountInput("abc"))
        assertNull(parseStockCountInput((ProductVariant.MAX_STOCK_COUNT + 1).toString()))
    }

    @Test
    fun `productStockBadges shows Restam N, Resta 1, Esgotado, and Em falta wins`() {
        val product = Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = true)
        val untracked = ProductVariant("v-none", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L)
        assertTrue(productStockBadges(product, listOf(untracked)).isEmpty())

        val low = untracked.copy(id = "v-low", stockCount = 3)
        assertEquals(
            listOf(CardapioStockBadge("Restam 3", StockBadgeTone.LOW)),
            productStockBadges(product, listOf(low)),
        )

        val one = untracked.copy(id = "v-one", stockCount = 1)
        assertEquals(
            listOf(CardapioStockBadge("Resta 1", StockBadgeTone.LOW)),
            productStockBadges(product, listOf(one)),
        )

        val zero = untracked.copy(id = "v-zero", stockCount = 0)
        assertEquals(
            listOf(CardapioStockBadge("Esgotado", StockBadgeTone.SOLD_OUT)),
            productStockBadges(product, listOf(zero)),
        )

        // Produto em falta vence na exibição e oculta selos de contagem.
        assertTrue(productStockBadges(product.copy(inStock = false), listOf(low)).isEmpty())
        assertTrue(productStockBadges(product.copy(inStock = false), listOf(zero)).isEmpty())

        // Embalagem marcada manualmente em falta vence a contagem.
        val manualOutOfStock = low.copy(naturalInStock = false, coldInStock = false)
        assertEquals(
            listOf(CardapioStockBadge("Em falta", StockBadgeTone.SOLD_OUT)),
            productStockBadges(product, listOf(manualOutOfStock)),
        )

        // Múltiplas embalagens ativas identificam qual embalagem tem contagem; inativa é ignorada.
        val multiLata = untracked.copy(id = "v-m1", label = "Lata", sortOrder = 0, stockCount = 3)
        val multiFardo = untracked.copy(id = "v-m2", label = "Fardo com 12", sortOrder = 1, stockCount = 0)
        val multiCaixa = untracked.copy(id = "v-m3", label = "Caixa com 24", sortOrder = 2, stockCount = null)
        val inactive = untracked.copy(id = "v-old", label = "Antiga", sortOrder = 3, active = false, stockCount = 0)
        assertEquals(
            listOf(
                CardapioStockBadge("Lata · Restam 3", StockBadgeTone.LOW),
                CardapioStockBadge("Fardo com 12 · Esgotado", StockBadgeTone.SOLD_OUT),
            ),
            productStockBadges(product, listOf(multiCaixa, inactive, multiFardo, multiLata)),
        )
    }

    @Test
    fun `draft remembers the stock count the sheet read when it opened`() {
        val tracked = ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L, stockCount = 4).toDraft()
        assertTrue(tracked.trackStock)
        assertEquals("4", tracked.stockCountText)
        assertEquals(4, tracked.stockCountSeen)

        val untracked = ProductVariant("v2", "p1", "Fardo com 12", naturalPriceCents = 6490L, coldPriceCents = null).toDraft()
        assertTrue(!untracked.trackStock)
        assertNull(untracked.stockCountSeen)
    }
}
