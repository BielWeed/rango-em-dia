package com.barberflow.app.adega.conversation.sample

import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import java.time.ZoneId

/** Conjunto completo de loja, bairros e cardápio de exemplo para testes e tela "Testar o robô". */
data class SampleStore(
    val settings: StoreSettings,
    val hours: List<StoreHours>,
    val neighborhoods: List<Neighborhood>,
    val categories: List<Category>,
    val products: List<Product>,
    val variants: List<ProductVariant>,
) {
    /** Cria um [InMemoryAdega] já populado com todos os dados desta loja de exemplo. */
    fun toInMemory(
        nextOrderNumber: Int = 1,
        zone: ZoneId = ZoneId.of("America/Sao_Paulo"),
    ): InMemoryAdega = InMemoryAdega(nextOrderNumber = nextOrderNumber, zone = zone).apply {
        seed(this@SampleStore)
    }
}

/**
 * Catálogo fictício da "Adega do Zé", idêntico aos exemplos do roteiro §3 (`docs/adega/roteiro-conversa.md`).
 * Usado nos testes de transcrição e na tela "Testar o robô" do app.
 */
object SampleCatalog {
    const val CAT_CERVEJAS_ID = "cat-cervejas"
    const val CAT_DESTILADOS_ID = "cat-destilados"
    const val CAT_REFRIS_ID = "cat-refris"
    const val CAT_GELO_ID = "cat-gelo"
    const val CAT_PETISCOS_ID = "cat-petiscos"

    const val PROD_HEINEKEN_ID = "p-heineken"
    const val PROD_BRAHMA_ID = "p-brahma"
    const val PROD_SKOL_LITRAO_ID = "p-skol-litrao"
    const val PROD_HEINEKEN_LN_ID = "p-heineken-ln"
    const val PROD_COMBO_GIN_ID = "p-combo-gin"
    const val PROD_AGUA_TONICA_ID = "p-agua-tonica"
    const val PROD_GELO_FILTRADO_ID = "p-gelo-filtrado"
    const val PROD_GELO_COCO_ID = "p-gelo-coco"
    const val PROD_CARVAO_ID = "p-carvao"
    const val PROD_AMENDOIM_ID = "p-amendoim"

    const val VAR_HEINEKEN_FARDO_ID = "v-heineken-fardo"
    const val VAR_BRAHMA_FARDO_ID = "v-brahma-fardo"
    const val VAR_SKOL_1L_ID = "v-skol-1l"
    const val VAR_HEINEKEN_LN_ID = "v-heineken-ln"
    const val VAR_COMBO_GIN_ID = "v-combo-gin"
    const val VAR_AGUA_TONICA_15L_ID = "v-agua-tonica-15l"
    const val VAR_GELO_5KG_ID = "v-gelo-5kg"
    const val VAR_GELO_COCO_1KG_ID = "v-gelo-coco-1kg"
    const val VAR_CARVAO_3KG_ID = "v-carvao-3kg"
    const val VAR_AMENDOIM_200G_ID = "v-amendoim-200g"

    const val NB_CENTRO_ID = "nb-centro"
    const val NB_VILA_NOVA_ID = "nb-vila-nova"
    const val NB_JARDIM_AMERICA_ID = "nb-jardim-america"
    const val NB_SAO_JOSE_ID = "nb-sao-jose"

    fun adegaDoZe(): SampleStore {
        val settings = StoreSettings(
            storeName = "Adega do Zé",
            isOpen = true,
            useSchedule = false,
            alcoholCutoffEnabled = false,
            minOrderCents = 3000L,
            estimatedDeliveryMinMinutes = 30,
            estimatedDeliveryMaxMinutes = 45,
            acceptPix = true,
            acceptCardOnDelivery = true,
            acceptCash = true,
            pixKey = "12.345.678/0001-90",
            pixHolderName = "Adega do Zé Ltda",
            newNumberPixFirst = false,
            maxOpenOrdersPerClient = 2,
            maxUnitsPerItem = 50,
        )

        val categories = listOf(
            Category(CAT_CERVEJAS_ID, "Cervejas", sortOrder = 1),
            Category(CAT_DESTILADOS_ID, "Destilados e Combos", sortOrder = 2),
            Category(CAT_REFRIS_ID, "Refrigerantes e Águas", sortOrder = 3),
            Category(CAT_GELO_ID, "Gelo e Carvão", sortOrder = 4),
            Category(CAT_PETISCOS_ID, "Petiscos", sortOrder = 5),
        )

        val products = listOf(
            Product(
                id = PROD_HEINEKEN_ID,
                categoryId = CAT_CERVEJAS_ID,
                name = "Heineken",
                isAlcoholic = true,
                temperatureApplies = true,
                sortOrder = 1,
            ),
            Product(
                id = PROD_BRAHMA_ID,
                categoryId = CAT_CERVEJAS_ID,
                name = "Brahma",
                isAlcoholic = true,
                temperatureApplies = true,
                sortOrder = 2,
            ),
            Product(
                id = PROD_SKOL_LITRAO_ID,
                categoryId = CAT_CERVEJAS_ID,
                name = "Skol Litrão",
                isAlcoholic = true,
                temperatureApplies = true,
                sortOrder = 3,
            ),
            Product(
                id = PROD_HEINEKEN_LN_ID,
                categoryId = CAT_CERVEJAS_ID,
                name = "Heineken Long Neck",
                isAlcoholic = true,
                temperatureApplies = true,
                sortOrder = 4,
            ),
            Product(
                id = PROD_COMBO_GIN_ID,
                categoryId = CAT_DESTILADOS_ID,
                name = "Combo Gin + Energético",
                isCombo = true,
                isAlcoholic = true,
                temperatureApplies = false,
                sortOrder = 1,
            ),
            Product(
                id = PROD_AGUA_TONICA_ID,
                categoryId = CAT_REFRIS_ID,
                name = "Água tônica",
                isAlcoholic = false,
                temperatureApplies = true,
                sortOrder = 1,
            ),
            Product(
                id = PROD_GELO_FILTRADO_ID,
                categoryId = CAT_GELO_ID,
                name = "Gelo filtrado",
                isAlcoholic = false,
                temperatureApplies = false,
                sortOrder = 1,
            ),
            Product(
                id = PROD_GELO_COCO_ID,
                categoryId = CAT_GELO_ID,
                name = "Gelo de coco",
                isAlcoholic = false,
                temperatureApplies = false,
                sortOrder = 2,
            ),
            Product(
                id = PROD_CARVAO_ID,
                categoryId = CAT_GELO_ID,
                name = "Carvão",
                isAlcoholic = false,
                temperatureApplies = false,
                sortOrder = 3,
            ),
            Product(
                id = PROD_AMENDOIM_ID,
                categoryId = CAT_PETISCOS_ID,
                name = "Amendoim",
                isAlcoholic = false,
                temperatureApplies = false,
                sortOrder = 1,
            ),
        )

        val variants = listOf(
            ProductVariant(
                id = VAR_HEINEKEN_FARDO_ID,
                productId = PROD_HEINEKEN_ID,
                label = "350 ml (fardo c/ 12)",
                naturalPriceCents = 5990L,
                coldPriceCents = 6490L,
                sortOrder = 1,
            ),
            ProductVariant(
                id = VAR_BRAHMA_FARDO_ID,
                productId = PROD_BRAHMA_ID,
                label = "350 ml (fardo c/ 12)",
                naturalPriceCents = null,
                coldPriceCents = 4490L,
                sortOrder = 1,
            ),
            ProductVariant(
                id = VAR_SKOL_1L_ID,
                productId = PROD_SKOL_LITRAO_ID,
                label = "1 L",
                naturalPriceCents = null,
                coldPriceCents = 1090L,
                hasReturnableDeposit = true,
                depositPriceCents = 500L,
                sortOrder = 1,
            ),
            ProductVariant(
                id = VAR_HEINEKEN_LN_ID,
                productId = PROD_HEINEKEN_LN_ID,
                label = "330 ml (un)",
                naturalPriceCents = null,
                coldPriceCents = 750L,
                sortOrder = 1,
            ),
            ProductVariant(
                id = VAR_COMBO_GIN_ID,
                productId = PROD_COMBO_GIN_ID,
                label = "2 L + Gelo de Coco",
                naturalPriceCents = 8990L,
                coldPriceCents = null,
                sortOrder = 1,
            ),
            ProductVariant(
                id = VAR_AGUA_TONICA_15L_ID,
                productId = PROD_AGUA_TONICA_ID,
                label = "1,5 L",
                naturalPriceCents = null,
                coldPriceCents = 900L,
                sortOrder = 1,
            ),
            ProductVariant(
                id = VAR_GELO_5KG_ID,
                productId = PROD_GELO_FILTRADO_ID,
                label = "5 kg",
                naturalPriceCents = 2200L,
                coldPriceCents = null,
                sortOrder = 1,
            ),
            ProductVariant(
                id = VAR_GELO_COCO_1KG_ID,
                productId = PROD_GELO_COCO_ID,
                label = "1 kg",
                naturalPriceCents = 1200L,
                coldPriceCents = null,
                sortOrder = 1,
            ),
            ProductVariant(
                id = VAR_CARVAO_3KG_ID,
                productId = PROD_CARVAO_ID,
                label = "3 kg",
                naturalPriceCents = 1800L,
                coldPriceCents = null,
                sortOrder = 1,
            ),
            ProductVariant(
                id = VAR_AMENDOIM_200G_ID,
                productId = PROD_AMENDOIM_ID,
                label = "200 g",
                naturalPriceCents = 800L,
                coldPriceCents = null,
                sortOrder = 1,
            ),
        )

        val neighborhoods = listOf(
            Neighborhood(NB_CENTRO_ID, "Centro", 500L, sortOrder = 1),
            Neighborhood(NB_VILA_NOVA_ID, "Vila Nova", 700L, sortOrder = 2),
            Neighborhood(NB_JARDIM_AMERICA_ID, "Jardim América", 600L, sortOrder = 3),
            Neighborhood(NB_SAO_JOSE_ID, "São José", 800L, sortOrder = 4),
        )

        return SampleStore(
            settings = settings,
            hours = emptyList(),
            neighborhoods = neighborhoods,
            categories = categories,
            products = products,
            variants = variants,
        )
    }
}
