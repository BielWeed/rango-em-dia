package com.barberflow.app.adega.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.shell.TabHeader
import com.barberflow.app.ui.theme.BarberColors
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

private val CARDAPIO_LOCALE: Locale = Locale.forLanguageTag("pt-BR")
private val CARDAPIO_COMBINING_MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")
private val CARDAPIO_HORIZONTAL_PADDING = 24.dp
private val CARDAPIO_CARD_CORNER_RADIUS = 16.dp
private val CARDAPIO_CARD_SHAPE_SINGLE = RoundedCornerShape(CARDAPIO_CARD_CORNER_RADIUS)
private val CARDAPIO_CARD_SHAPE_TOP = RoundedCornerShape(
    topStart = CARDAPIO_CARD_CORNER_RADIUS,
    topEnd = CARDAPIO_CARD_CORNER_RADIUS,
)
private val CARDAPIO_CARD_SHAPE_BOTTOM = RoundedCornerShape(
    bottomStart = CARDAPIO_CARD_CORNER_RADIUS,
    bottomEnd = CARDAPIO_CARD_CORNER_RADIUS,
)
private val OutOfStockRowBackground = Color(0xFFF6F2EC)
private val SwitchOffTrackColor = Color(0xFFD9D3C9)
private const val OUT_OF_STOCK_LINE = "EM FALTA — o robô não oferece"
private const val SEARCH_PLACEHOLDER = "Buscar bebida, gelo, combo…"

@Composable
internal fun cardapioSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = BarberColors.Ok,
    checkedBorderColor = BarberColors.Ok,
    uncheckedThumbColor = Color.White,
    uncheckedTrackColor = SwitchOffTrackColor,
    uncheckedBorderColor = SwitchOffTrackColor,
)

internal fun normalizeCardapioSearch(value: String): String {
    val decomposed = Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
    return CARDAPIO_COMBINING_MARKS.replace(decomposed, "").lowercase(CARDAPIO_LOCALE)
}

internal fun cardapioOverline(activeProductsCount: Int, outOfStockCount: Int): String {
    val word = if (activeProductsCount == 1) "produto" else "produtos"
    return "$activeProductsCount $word · $outOfStockCount em falta"
}

private fun sortCategoriesForDisplay(categories: List<Category>): List<Category> {
    if (categories.size <= 1) return categories
    val collator = Collator.getInstance(CARDAPIO_LOCALE).apply {
        strength = Collator.SECONDARY
        decomposition = Collator.CANONICAL_DECOMPOSITION
    }
    val byName = Comparator<String> { a, b -> collator.compare(a.trim(), b.trim()) }
    return categories.sortedWith(
        compareByDescending<Category> { it.active }
            .thenBy { it.sortOrder }
            .thenBy(byName) { it.name }
            .thenBy { it.id },
    )
}

private fun sortProductsForDisplay(products: List<Product>): List<Product> {
    if (products.size <= 1) return products
    val collator = Collator.getInstance(CARDAPIO_LOCALE).apply {
        strength = Collator.SECONDARY
        decomposition = Collator.CANONICAL_DECOMPOSITION
    }
    val byName = Comparator<String> { a, b -> collator.compare(a.trim(), b.trim()) }
    return products.sortedWith(
        compareBy<Product> { it.sortOrder }
            .thenBy(byName) { it.name }
            .thenBy { it.id },
    )
}

internal fun filterCardapioProducts(
    products: List<Product>,
    selectedCategoryId: String?,
    query: String,
): List<Product> {
    val active = products.filter { it.active }
    val normalizedQuery = normalizeCardapioSearch(query)
    val filtered = if (normalizedQuery.isNotEmpty()) {
        active.filter { normalizeCardapioSearch(it.name).contains(normalizedQuery) }
    } else if (selectedCategoryId != null) {
        active.filter { it.categoryId == selectedCategoryId }
    } else {
        active
    }
    return sortProductsForDisplay(filtered)
}

internal enum class StockBadgeTone { LOW, SOLD_OUT }

internal data class CardapioStockBadge(
    val text: String,
    val tone: StockBadgeTone,
)

private fun isVariantManuallyOutOfStock(product: Product, variant: ProductVariant): Boolean {
    if (!product.temperatureApplies) {
        return !variant.naturalInStock
    }
    val naturalAvailable = variant.naturalPriceCents != null && variant.naturalInStock
    val coldAvailable = variant.coldPriceCents != null && variant.coldInStock
    return !naturalAvailable && !coldAvailable
}

/**
 * Selos de contagem de estoque na linha do produto do Cardápio:
 * - "Em falta" do produto inteiro vence e não mostra selos de contagem;
 * - embalagem sem contagem (`stockCount == null`) não mostra selo;
 * - embalagem marcada manualmente em falta vence a contagem na exibição;
 * - `0` (esgotado) mostra "Esgotado" em vermelho; `1` mostra "Resta 1"; `N > 1` mostra "Restam N".
 * Quando o produto tem mais de uma embalagem ativa, inclui o nome da embalagem no selo.
 */
internal fun productStockBadges(
    product: Product,
    variants: List<ProductVariant>,
): List<CardapioStockBadge> {
    if (!product.inStock) return emptyList()
    val active = variants
        .filter { it.productId == product.id && it.active }
        .sortedBy { it.sortOrder }
    val includeVariantLabel = active.size > 1
    return active.mapNotNull { variant ->
        val count = variant.stockCount ?: return@mapNotNull null
        val prefix = if (includeVariantLabel) "${variant.label.trim()} · " else ""
        when {
            isVariantManuallyOutOfStock(product, variant) -> CardapioStockBadge(
                text = "${prefix}Em falta",
                tone = StockBadgeTone.SOLD_OUT,
            )
            variant.isSoldOut || count <= 0 -> CardapioStockBadge(
                text = "${prefix}Esgotado",
                tone = StockBadgeTone.SOLD_OUT,
            )
            count == 1 -> CardapioStockBadge(
                text = "${prefix}Resta 1",
                tone = StockBadgeTone.LOW,
            )
            else -> CardapioStockBadge(
                text = "${prefix}Restam $count",
                tone = StockBadgeTone.LOW,
            )
        }
    }
}

/** Aba Cardápio (tela 02): busca sem acento, chips de categoria, em falta num toque e edição em folha. */
@Composable
internal fun CardapioScreen(db: AppDatabase, host: ScreenHost) {
    val repo = remember(db) { RoomCatalogRepository(db) }
    val snapshotOrNull by remember(repo) { repo.observeCatalog() }.collectAsState(initial = null)
    val catalogLoaded = snapshotOrNull != null
    val snapshot = snapshotOrNull ?: CatalogSnapshot(emptyList(), emptyList(), emptyList())

    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategoryId by rememberSaveable { mutableStateOf<String?>(null) }

    var productSheetOpen by rememberSaveable { mutableStateOf(false) }
    var editingProductId by rememberSaveable { mutableStateOf<String?>(null) }
    var copySourceProductId by rememberSaveable { mutableStateOf<String?>(null) }
    var productSheetSession by rememberSaveable { mutableIntStateOf(0) }

    var categorySheetOpen by rememberSaveable { mutableStateOf(false) }
    var editingCategoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var categorySheetSession by rememberSaveable { mutableIntStateOf(0) }

    val sortedCategories = remember(snapshot.categories) {
        sortCategoriesForDisplay(snapshot.categories)
    }
    // As categorias chegam do banco depois do primeiro desenho; sem isto a fileira ficava presa no
    // "+ Categoria" (único item no começo) e escondia "Mais pedidos" (foto da Tarefa 6).
    val categoryChipsState = rememberLazyListState()
    val hasCategories = sortedCategories.isNotEmpty()
    LaunchedEffect(hasCategories) {
        if (hasCategories) categoryChipsState.scrollToItem(0)
    }
    val effectiveCategoryId = remember(sortedCategories, selectedCategoryId) {
        val current = selectedCategoryId
        if (current != null && sortedCategories.any { it.id == current }) {
            current
        } else {
            sortedCategories.firstOrNull { it.active }?.id ?: sortedCategories.firstOrNull()?.id
        }
    }
    val selectedCategory = remember(sortedCategories, effectiveCategoryId) {
        effectiveCategoryId?.let { id -> sortedCategories.find { it.id == id } }
    }

    val activeProducts = remember(snapshot.products) {
        snapshot.products.filter { it.active }
    }
    val outOfStockCount = remember(activeProducts) {
        activeProducts.count { !it.inStock }
    }
    val displayedProducts = remember(snapshot.products, effectiveCategoryId, query) {
        filterCardapioProducts(snapshot.products, effectiveCategoryId, query)
    }
    val variantsByProduct = remember(snapshot.variants) {
        snapshot.variants.groupBy { it.productId }
    }

    val editingProduct = editingProductId?.let { id -> snapshot.product(id) }
    LaunchedEffect(catalogLoaded, productSheetOpen, editingProductId, editingProduct) {
        if (catalogLoaded && productSheetOpen && editingProductId != null && editingProduct == null) {
            productSheetOpen = false
            editingProductId = null
            copySourceProductId = null
        }
    }

    val copySourceProduct = copySourceProductId?.let { id -> snapshot.product(id) }
    LaunchedEffect(catalogLoaded, productSheetOpen, copySourceProductId, copySourceProduct) {
        if (catalogLoaded && productSheetOpen && copySourceProductId != null && copySourceProduct == null) {
            productSheetOpen = false
            editingProductId = null
            copySourceProductId = null
        }
    }

    val editingCategory = editingCategoryId?.let { id -> snapshot.category(id) }
    LaunchedEffect(catalogLoaded, categorySheetOpen, editingCategoryId, editingCategory) {
        if (catalogLoaded && categorySheetOpen && editingCategoryId != null && editingCategory == null) {
            categorySheetOpen = false
            editingCategoryId = null
        }
    }

    val cardBorderColor = MaterialTheme.colorScheme.outlineVariant
    val normalRowBackground = MaterialTheme.colorScheme.surface

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
        ) {
            item(key = "header") {
                Box(Modifier.padding(horizontal = CARDAPIO_HORIZONTAL_PADDING)) {
                    TabHeader(
                        overline = cardapioOverline(activeProducts.size, outOfStockCount),
                        title = "Cardápio",
                        onOpenInstalacao = host::openInstalacao,
                    )
                }
            }

            item(key = "search") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CARDAPIO_HORIZONTAL_PADDING)
                        .padding(top = 12.dp),
                ) {
                    CardapioSearchBar(
                        query = query,
                        onQueryChange = { query = it },
                    )
                }
            }

            item(key = "categories") {
                LazyRow(
                    state = categoryChipsState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    contentPadding = PaddingValues(horizontal = CARDAPIO_HORIZONTAL_PADDING),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(sortedCategories, key = { it.id }) { category ->
                        val isSelected = query.isBlank() && category.id == effectiveCategoryId
                        val label = if (category.active) category.name else "${category.name} (oculta)"
                        CategoryFilterChip(
                            label = label,
                            isSelected = isSelected,
                            muted = !category.active,
                            onClick = {
                                selectedCategoryId = category.id
                                if (query.isNotEmpty()) query = ""
                            },
                        )
                    }
                    item(key = "add-category") {
                        AddCategoryChip(
                            enabled = !host.busy,
                            onClick = {
                                editingCategoryId = null
                                categorySheetSession += 1
                                categorySheetOpen = true
                            },
                        )
                    }
                }
            }

            if (query.isBlank() && selectedCategory != null && !selectedCategory.active) {
                item(key = "hidden-category-banner") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CARDAPIO_HORIZONTAL_PADDING)
                            .padding(top = 12.dp),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = "Esta categoria está oculta no robô.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            if (sortedCategories.isEmpty() && activeProducts.isEmpty()) {
                item(key = "empty-categories") {
                    EmptyCardapioCard(
                        title = "Seu cardápio está vazio",
                        detail = "Crie a primeira categoria (ex.: Cervejas, Destilados) para cadastrar os produtos.",
                        actionLabel = "Criar categoria",
                        onAction = {
                            editingCategoryId = null
                            categorySheetSession += 1
                            categorySheetOpen = true
                        },
                        modifier = Modifier
                            .padding(horizontal = CARDAPIO_HORIZONTAL_PADDING)
                            .padding(top = 16.dp),
                    )
                }
            } else if (displayedProducts.isEmpty() && query.isNotBlank()) {
                item(key = "empty-search") {
                    EmptyCardapioCard(
                        title = "Nenhum produto encontrado",
                        detail = "Tente buscar por outro nome ou limpe a busca.",
                        actionLabel = "Limpar busca",
                        onAction = { query = "" },
                        modifier = Modifier
                            .padding(horizontal = CARDAPIO_HORIZONTAL_PADDING)
                            .padding(top = 16.dp),
                    )
                }
            } else if (displayedProducts.isEmpty()) {
                item(key = "empty-category-products") {
                    EmptyCardapioCard(
                        title = "Nenhum produto nesta categoria",
                        detail = "Toque em + Produto para adicionar o primeiro item.",
                        modifier = Modifier
                            .padding(horizontal = CARDAPIO_HORIZONTAL_PADDING)
                            .padding(top = 16.dp),
                    )
                }
            } else {
                itemsIndexed(
                    items = displayedProducts,
                    key = { _, product -> product.id },
                    contentType = { _, _ -> "product" },
                ) { index, product ->
                    val isFirst = index == 0
                    val isLast = index == displayedProducts.lastIndex
                    val productVariants = variantsByProduct[product.id].orEmpty()
                    val priceLine = remember(product, productVariants) {
                        productPriceLine(product, productVariants)
                    }
                    val subtitle = remember(product, productVariants) {
                        productSubtitle(product, productVariants)
                    }
                    val stockBadges = remember(product, productVariants) {
                        productStockBadges(product, productVariants)
                    }
                    val rowBackground = if (product.inStock) normalRowBackground else OutOfStockRowBackground

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CARDAPIO_HORIZONTAL_PADDING)
                            .then(if (isFirst) Modifier.padding(top = 16.dp) else Modifier)
                            .groupedCardapioCardItem(
                                isFirst = isFirst,
                                isLast = isLast,
                                backgroundColor = rowBackground,
                                borderColor = cardBorderColor,
                            ),
                    ) {
                        if (!isFirst) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = cardBorderColor,
                            )
                        }
                        CardapioProductRow(
                            product = product,
                            priceLine = priceLine,
                            subtitle = subtitle,
                            stockBadges = stockBadges,
                            busy = host.busy,
                            onEdit = {
                                editingProductId = product.id
                                copySourceProductId = null
                                productSheetSession += 1
                                productSheetOpen = true
                            },
                            onToggleInStock = { newInStock ->
                                host.execute {
                                    val ok = repo.setProductInStock(product.id, newInStock)
                                    if (!ok) throw FeedbackNotice("Produto não encontrado.")
                                    if (newInStock) {
                                        "${product.name} voltou para o cardápio."
                                    } else {
                                        "${product.name} marcado em falta."
                                    }
                                }
                            },
                        )
                    }
                }
            }

            if (query.isBlank() && selectedCategory != null) {
                item(key = "edit-category-footer") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CARDAPIO_HORIZONTAL_PADDING)
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.Start,
                    ) {
                        TextButton(
                            onClick = {
                                editingCategoryId = selectedCategory.id
                                categorySheetSession += 1
                                categorySheetOpen = true
                            },
                            enabled = !host.busy,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = "Editar categoria",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                editingProductId = null
                copySourceProductId = null
                productSheetSession += 1
                productSheetOpen = true
            },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = CARDAPIO_HORIZONTAL_PADDING, bottom = 16.dp)
                .heightIn(min = 56.dp),
        ) {
            Text(
                text = "+ Produto",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }

    if (
        productSheetOpen &&
        (editingProductId == null || editingProduct != null) &&
        (copySourceProductId == null || copySourceProduct != null)
    ) {
        val nextProductOrder = remember(snapshot.products) {
            (snapshot.products.maxOfOrNull { it.sortOrder } ?: 0) + 1
        }
        val variantsForEditing = remember(editingProduct, snapshot.variants) {
            editingProduct?.let { prod -> snapshot.variants.filter { it.productId == prod.id } }.orEmpty()
        }
        val variantsForCopy = remember(copySourceProduct, snapshot.variants) {
            copySourceProduct?.let { prod -> snapshot.variants.filter { it.productId == prod.id } }.orEmpty()
        }
        ProductEditSheet(
            db = db,
            host = host,
            categories = sortedCategories,
            existing = editingProduct,
            existingVariants = variantsForEditing,
            initialCategoryId = effectiveCategoryId,
            defaultSortOrder = nextProductOrder,
            sessionKey = productSheetSession,
            onDismiss = {
                productSheetOpen = false
                editingProductId = null
                copySourceProductId = null
            },
            onSaved = { savedCategoryId ->
                productSheetOpen = false
                editingProductId = null
                copySourceProductId = null
                if (query.isBlank()) {
                    selectedCategoryId = savedCategoryId
                }
            },
            onArchived = {
                productSheetOpen = false
                editingProductId = null
                copySourceProductId = null
            },
            copyFrom = copySourceProduct,
            copyFromVariants = variantsForCopy,
            onCopyProduct = {
                val sourceId = editingProductId
                if (sourceId != null) {
                    copySourceProductId = sourceId
                    editingProductId = null
                    productSheetSession += 1
                    productSheetOpen = true
                }
            },
        )
    }

    if (categorySheetOpen && (editingCategoryId == null || editingCategory != null)) {
        val nextCategoryOrder = remember(snapshot.categories) {
            (snapshot.categories.maxOfOrNull { it.sortOrder } ?: 0) + 1
        }
        CategoryEditSheet(
            db = db,
            host = host,
            existing = editingCategory,
            defaultSortOrder = nextCategoryOrder,
            sessionKey = categorySheetSession,
            onDismiss = {
                categorySheetOpen = false
                editingCategoryId = null
            },
            onSaved = { savedCategoryId ->
                categorySheetOpen = false
                editingCategoryId = null
                selectedCategoryId = savedCategoryId
                query = ""
            },
        )
    }
}

@Composable
private fun CardapioSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = SEARCH_PLACEHOLDER },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurface,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        interactionSource = interactionSource,
        decorationBox = { innerTextField ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(start = 16.dp, end = if (query.isNotEmpty()) 4.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = SEARCH_PLACEHOLDER,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Limpar busca",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun CategoryFilterChip(
    label: String,
    isSelected: Boolean,
    muted: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (isSelected) BarberColors.ChipSelected else MaterialTheme.colorScheme.surface,
        border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics { selected = isSelected },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = when {
                    isSelected -> Color.White
                    muted -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun AddCategoryChip(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "+ Categoria",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardapioProductRow(
    product: Product,
    priceLine: String,
    subtitle: String,
    stockBadges: List<CardapioStockBadge>,
    busy: Boolean,
    onEdit: () -> Unit,
    onToggleInStock: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(enabled = !busy, role = Role.Button, onClick = onEdit)
                .padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = product.name,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = if (product.inStock) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (priceLine.isNotEmpty()) {
                Text(
                    text = priceLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (product.inStock) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!product.inStock) {
                Text(
                    text = OUT_OF_STOCK_LINE,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.2.sp,
                    ),
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (stockBadges.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        stockBadges.forEach { badge ->
                            CardapioStockBadgePill(badge = badge)
                        }
                    }
                }
            }
        }
        Box(
            modifier = Modifier.padding(end = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Switch(
                checked = product.inStock,
                enabled = !busy,
                onCheckedChange = onToggleInStock,
                modifier = Modifier.semantics {
                    contentDescription = "Estoque de ${product.name}"
                },
                colors = cardapioSwitchColors(),
            )
        }
    }
}

@Composable
private fun CardapioStockBadgePill(badge: CardapioStockBadge) {
    val isSoldOut = badge.tone == StockBadgeTone.SOLD_OUT
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (isSoldOut) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            BarberColors.WaitingCard
        },
    ) {
        Text(
            text = badge.text,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
            ),
            color = if (isSoldOut) {
                MaterialTheme.colorScheme.error
            } else {
                BarberColors.WaitingTitle
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun EmptyCardapioCard(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (actionLabel != null && onAction != null) {
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private fun Modifier.groupedCardapioCardItem(
    isFirst: Boolean,
    isLast: Boolean,
    backgroundColor: Color,
    borderColor: Color,
    borderWidth: Dp = 1.dp,
): Modifier {
    val shape = when {
        isFirst && isLast -> CARDAPIO_CARD_SHAPE_SINGLE
        isFirst -> CARDAPIO_CARD_SHAPE_TOP
        isLast -> CARDAPIO_CARD_SHAPE_BOTTOM
        else -> RectangleShape
    }
    return this
        .clip(shape)
        .background(backgroundColor, shape)
        .drawWithCache {
            val stroke = borderWidth.toPx()
            val half = stroke / 2f
            val w = size.width
            val h = size.height
            val maxR = minOf(CARDAPIO_CARD_CORNER_RADIUS.toPx(), w / 2f, h / 2f)
            val r = (maxR - half).coerceAtLeast(0f)
            val path = when {
                w <= stroke || h <= 0f -> null
                isFirst && isLast -> null
                isFirst -> Path().apply {
                    moveTo(half, h)
                    lineTo(half, half + r)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(half, half, half + 2f * r, half + 2f * r),
                            startAngleDegrees = 180f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - half - r, half)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(w - half - 2f * r, half, w - half, half + 2f * r),
                            startAngleDegrees = 270f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - half, h)
                }
                isLast -> Path().apply {
                    moveTo(half, 0f)
                    lineTo(half, h - half - r)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(half, h - half - 2f * r, half + 2f * r, h - half),
                            startAngleDegrees = 180f,
                            sweepAngleDegrees = -90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - half - r, h - half)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(w - half - 2f * r, h - half - 2f * r, w - half, h - half),
                            startAngleDegrees = 90f,
                            sweepAngleDegrees = -90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - half, 0f)
                }
                else -> null
            }
            val strokeStyle = Stroke(width = stroke)
            onDrawWithContent {
                drawContent()
                if (w <= stroke || h <= 0f) return@onDrawWithContent
                when {
                    isFirst && isLast -> {
                        drawRoundRect(
                            color = borderColor,
                            topLeft = Offset(half, half),
                            size = Size(w - stroke, (h - stroke).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius(r, r),
                            style = strokeStyle,
                        )
                    }
                    path != null -> {
                        drawPath(path = path, color = borderColor, style = strokeStyle)
                    }
                    else -> {
                        drawLine(
                            color = borderColor,
                            start = Offset(half, 0f),
                            end = Offset(half, h),
                            strokeWidth = stroke,
                        )
                        drawLine(
                            color = borderColor,
                            start = Offset(w - half, 0f),
                            end = Offset(w - half, h),
                            strokeWidth = stroke,
                        )
                    }
                }
            }
        }
}
