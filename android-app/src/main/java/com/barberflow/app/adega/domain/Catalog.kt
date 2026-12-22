package com.barberflow.app.adega.domain

import java.text.Collator
import java.util.Locale

/**
 * Temperatura de uma linha do cardápio. `NONE` só existe para produto sem temperatura (gelo, carvão:
 * [Product.temperatureApplies] = false), que usa o preço e o estoque "natural" da variação (D4).
 * A ordem das constantes é a ordem de exibição: gelada antes de natural.
 */
enum class Temperature { COLD, NATURAL, NONE }

data class Category(
    val id: String,
    val name: String,
    val sortOrder: Int = 0,
    val active: Boolean = true,
) {
    init {
        require(id.isNotBlank()) { "id vazio" }
        require(name.isNotBlank() && name.length <= 60) { "nome da categoria inválido" }
    }
}

/**
 * Produto comum ou combo (combo = produto de preço fixo com uma variação só). `inStock = false` é o
 * "em falta" do produto inteiro; `active = false` arquiva sem apagar pedidos antigos.
 */
data class Product(
    val id: String,
    val categoryId: String,
    val name: String,
    val description: String = "",
    val isCombo: Boolean = false,
    val isAlcoholic: Boolean = false,
    val temperatureApplies: Boolean = true,
    val inStock: Boolean = true,
    val active: Boolean = true,
    val sortOrder: Int = 0,
) {
    init {
        require(id.isNotBlank() && categoryId.isNotBlank()) { "id vazio" }
        require(name.isNotBlank() && name.length <= 80) { "nome do produto inválido" }
        require(description.length <= 240) { "descrição longa demais" }
    }
}

/**
 * Embalagem de um produto (lata, fardo c/ 12, caixa c/ 24, "Combo"). D4: preço e "em falta" próprios
 * por temperatura. Preço `null` = não vende naquela temperatura. Produto sem temperatura usa só
 * [naturalPriceCents]/[naturalInStock] (o preço gelado é ignorado).
 * Casco: [depositPriceCents] é cobrado por unidade quando o cliente NÃO tem casco para trocar.
 */
data class ProductVariant(
    val id: String,
    val productId: String,
    val label: String,
    val naturalPriceCents: Long?,
    val coldPriceCents: Long?,
    val naturalInStock: Boolean = true,
    val coldInStock: Boolean = true,
    val hasReturnableDeposit: Boolean = false,
    val depositPriceCents: Long = 0L,
    val active: Boolean = true,
    val sortOrder: Int = 0,
    /** "Estoque acabando": quantas unidades desta embalagem ainda há; `null` = contagem desligada (vende sem limite). */
    val stockCount: Int? = null,
    /** Quando a dona digitou [stockCount] pela última vez (epoch ms); decide se um cancelamento devolve unidades. */
    val stockSetAt: Long? = null,
) {
    init {
        require(id.isNotBlank() && productId.isNotBlank()) { "id vazio" }
        require(stockCount == null || stockCount in 0..MAX_STOCK_COUNT) { "estoque inválido" }
        require(label.isNotBlank() && label.length <= 60) { "embalagem inválida" }
        require(naturalPriceCents != null || coldPriceCents != null) { "variação sem nenhum preço" }
        require(naturalPriceCents == null || Cents.isValid(naturalPriceCents)) { "preço natural inválido" }
        require(coldPriceCents == null || Cents.isValid(coldPriceCents)) { "preço gelado inválido" }
        require(Cents.isValid(depositPriceCents)) { "preço do casco inválido" }
        require(hasReturnableDeposit || depositPriceCents == 0L) { "preço de casco sem casco" }
    }

    /** A contagem está ligada e chegou a zero: o robô não vende esta embalagem. */
    val isSoldOut: Boolean get() = stockCount == 0

    companion object {
        const val MAX_STOCK_COUNT = 99_999
    }
}

/** Uma linha vendável do cardápio: produto × embalagem × temperatura, com o preço vigente. */
data class MenuOffer(
    val category: Category,
    val product: Product,
    val variant: ProductVariant,
    val temperature: Temperature,
    val unitPriceCents: Long,
) {
    /** Casco por unidade desta linha (0 quando a embalagem não tem casco). */
    val depositUnitCents: Long get() = if (variant.hasReturnableDeposit) variant.depositPriceCents else 0L
}

/**
 * Retrato do cardápio inteiro (ativos e inativos). É a única porta para decidir se uma linha é
 * vendável: categoria ativa, produto ativo e em estoque, variação ativa, do mesmo produto e com
 * contagem disponível (não esgotada), temperatura válida para o produto, preço existente e
 * temperatura em estoque.
 */
data class CatalogSnapshot(
    val categories: List<Category>,
    val products: List<Product>,
    val variants: List<ProductVariant>,
) {
    private val categoryById = categories.associateBy { it.id }
    private val productById = products.associateBy { it.id }
    private val variantById = variants.associateBy { it.id }

    fun category(id: String): Category? = categoryById[id]
    fun product(id: String): Product? = productById[id]
    fun variant(id: String): ProductVariant? = variantById[id]

    /**
     * A linha vendável agora, ou `null` se qualquer peça faltar, estiver inativa, em falta ou esgotada
     * (contagem de "Estoque acabando" em zero: some nas duas temperaturas, como o "em falta").
     */
    fun offer(productId: String, variantId: String, temperature: Temperature): MenuOffer? =
        resolveOffer(productId, variantId, temperature, includeSoldOut = false)

    /**
     * Igual a [offer], mas ainda devolve a linha de uma embalagem esgotada. Só serve para quem precisa distinguir
     * "esgotou" (contagem em zero) de "indisponível" (inativa, em falta): a recusa do pedido. Nunca para o cardápio.
     */
    fun offerIncludingSoldOut(productId: String, variantId: String, temperature: Temperature): MenuOffer? =
        resolveOffer(productId, variantId, temperature, includeSoldOut = true)

    private fun resolveOffer(
        productId: String,
        variantId: String,
        temperature: Temperature,
        includeSoldOut: Boolean,
    ): MenuOffer? {
        val product = productById[productId] ?: return null
        val variant = variantById[variantId] ?: return null
        val category = categoryById[product.categoryId] ?: return null
        if (variant.productId != product.id) return null
        if (!category.active || !product.active || !product.inStock || !variant.active) return null
        if (!includeSoldOut && variant.isSoldOut) return null
        val price = when {
            !product.temperatureApplies ->
                if (temperature == Temperature.NONE && variant.naturalInStock) variant.naturalPriceCents else null
            temperature == Temperature.COLD -> if (variant.coldInStock) variant.coldPriceCents else null
            temperature == Temperature.NATURAL -> if (variant.naturalInStock) variant.naturalPriceCents else null
            else -> null
        } ?: return null
        return MenuOffer(category, product, variant, temperature, price)
    }

    /**
     * Todas as linhas vendáveis, na ordem do cardápio: categoria (sortOrder, nome), produto
     * (sortOrder, nome), embalagem (sortOrder, rótulo), temperatura (gelada, natural).
     * `includeAlcohol = false` esconde produtos alcoólicos (quem respondeu "não tenho 18").
     */
    fun offers(includeAlcohol: Boolean = true): List<MenuOffer> {
        val result = ArrayList<MenuOffer>()
        for (product in products) {
            if (!includeAlcohol && product.isAlcoholic) continue
            for (variant in variants) {
                if (variant.productId != product.id) continue
                val temps = if (product.temperatureApplies) listOf(Temperature.COLD, Temperature.NATURAL) else listOf(Temperature.NONE)
                for (t in temps) offer(product.id, variant.id, t)?.let(result::add)
            }
        }
        // Nome em ordem pt-BR (sem diferenciar maiúscula nem acento): "Água" antes de "Whisky".
        val collator = Collator.getInstance(Locale("pt", "BR")).apply { strength = Collator.SECONDARY }
        val byName = Comparator<String> { a, b -> collator.compare(a, b) }
        return result.sortedWith(
            compareBy<MenuOffer> { it.category.sortOrder }
                .thenBy(byName) { it.category.name }.thenBy { it.category.id }
                .thenBy { it.product.sortOrder }
                .thenBy(byName) { it.product.name }.thenBy { it.product.id }
                .thenBy { it.variant.sortOrder }
                .thenBy(byName) { it.variant.label }.thenBy { it.variant.id }
                .thenBy { it.temperature.ordinal },
        )
    }

    fun offersInCategory(categoryId: String, includeAlcohol: Boolean = true): List<MenuOffer> =
        offers(includeAlcohol).filter { it.category.id == categoryId }

    /** Categorias que têm ao menos uma linha vendável, na ordem do cardápio. */
    fun visibleCategories(includeAlcohol: Boolean = true): List<Category> =
        offers(includeAlcohol).map { it.category }.distinctBy { it.id }
}
