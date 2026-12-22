package com.barberflow.app.adega.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.room.withTransaction
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductSuggestion
import com.barberflow.app.adega.domain.ProductSuggestions
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.SuggestionKind
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.runInsideOverlay
import com.barberflow.app.ui.theme.BarberColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

private const val PRODUCT_NAME_MAX_LENGTH = 80
private const val VARIANT_LABEL_MAX_LENGTH = 60
private const val INVALID_PRICE_MESSAGE = "Preço inválido. Ex.: 6,50"
// Revisão Opus T4: preço 0 faria o robô dar a bebida (ou o casco) de graça.
private const val ZERO_PRICE_MESSAGE = "O preço precisa ser maior que zero."
private const val MISSING_DEPOSIT_MESSAGE = "Informe o preço do casco."
private const val VARIANT_ERRORS_NOTICE = "Confira as embalagens marcadas em vermelho."
private const val MISSING_STOCK_COUNT_MESSAGE = "Diga quantas ainda tem."
private const val STOCK_HELP_TEXT =
    "Cada pedido do robô desconta na hora. No zero ele para de vender esta embalagem."
private const val COPY_NAME_SUFFIX = " (cópia)"
private const val VARIANT_DRAFT_FIELD_COUNT = 13
// Contagem nunca é negativa, então -1 representa "sem leitura" no estado salvo da folha.
private const val STOCK_SEEN_NONE = -1
private const val STOCK_COUNT_MAX_DIGITS = 6
private val STOCK_COUNT_DIGITS = Regex("^[0-9]+$")

internal data class PackagingPreset(
    val chipLabel: String,
    val fillValue: String,
)

internal val PACKAGING_PRESETS: List<PackagingPreset> = listOf(
    PackagingPreset("Unidade", "Unidade"),
    PackagingPreset("Lata", "Lata"),
    PackagingPreset("Long neck", "Long neck"),
    PackagingPreset("Garrafa", "Garrafa"),
    PackagingPreset("Fardo 6", "Fardo com 6"),
    PackagingPreset("Fardo 12", "Fardo com 12"),
    PackagingPreset("Fardo 15", "Fardo com 15"),
    PackagingPreset("Caixa 24", "Caixa com 24"),
)

internal fun copiedProductName(originalName: String): String {
    val trimmed = originalName.trim()
    val maxBase = PRODUCT_NAME_MAX_LENGTH - COPY_NAME_SUFFIX.length
    val base = if (trimmed.length <= maxBase) trimmed else trimmed.take(maxBase).trimEnd()
    return "$base$COPY_NAME_SUFFIX"
}

internal fun parseStockCountInput(raw: String): Int? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || !STOCK_COUNT_DIGITS.matches(trimmed)) return null
    return trimmed.toIntOrNull()?.takeIf { it in 0..ProductVariant.MAX_STOCK_COUNT }
}

private fun formatMaxStockCount(): String {
    val digits = ProductVariant.MAX_STOCK_COUNT.toString()
    if (digits.length <= 3) return digits
    return buildString(digits.length + digits.length / 3) {
        val firstGroup = digits.length % 3
        if (firstGroup > 0) {
            append(digits, 0, firstGroup)
            append('.')
        }
        var index = firstGroup
        while (index < digits.length) {
            if (index > firstGroup) append('.')
            append(digits, index, index + 3)
            index += 3
        }
    }
}

private fun invalidStockCountMessage(): String =
    "Informe um número entre 0 e ${formatMaxStockCount()}."

internal data class ProductVariantDraft(
    val id: String,
    val isExisting: Boolean,
    val label: String = "",
    val naturalPrice: String = "",
    val coldPrice: String = "",
    val naturalInStock: Boolean = true,
    val coldInStock: Boolean = true,
    val hasReturnableDeposit: Boolean = false,
    val depositPrice: String = "",
    val sortOrder: Int = 0,
    val trackStock: Boolean = false,
    val stockCountText: String = "",
    /**
     * Contagem que a folha LEU ao abrir (null = desligada ou embalagem nova). Congelada: o catálogo muda ao vivo quando
     * o robô vende com a folha aberta, e é esta leitura que diz ao repositório "o número enviado é o que eu vi".
     */
    val stockCountSeen: Int? = null,
)

private data class VariantFieldErrors(
    val labelError: String? = null,
    val naturalPriceError: String? = null,
    val coldPriceError: String? = null,
    val depositPriceError: String? = null,
    val stockCountError: String? = null,
    val rowError: String? = null,
) {
    val hasAny: Boolean
        get() = labelError != null ||
            naturalPriceError != null ||
            coldPriceError != null ||
            depositPriceError != null ||
            stockCountError != null ||
            rowError != null
}

private data class ProductFormValidation(
    val nameError: String? = null,
    val categoryError: String? = null,
    val variantsError: String? = null,
    val variantErrors: Map<String, VariantFieldErrors> = emptyMap(),
    val parsedProduct: Product? = null,
    val parsedVariants: List<ProductVariant> = emptyList(),
) {
    val isValid: Boolean
        get() = nameError == null &&
            categoryError == null &&
            variantsError == null &&
            variantErrors.isEmpty() &&
            parsedProduct != null &&
            parsedVariants.isNotEmpty()
}

private val ProductVariantDraftListSaver: Saver<List<ProductVariantDraft>, ArrayList<Any>> = Saver(
    save = { list ->
        ArrayList<Any>(list.size * VARIANT_DRAFT_FIELD_COUNT).apply {
            for (item in list) {
                add(item.id)
                add(item.isExisting)
                add(item.label)
                add(item.naturalPrice)
                add(item.coldPrice)
                add(item.naturalInStock)
                add(item.coldInStock)
                add(item.hasReturnableDeposit)
                add(item.depositPrice)
                add(item.sortOrder)
                add(item.trackStock)
                add(item.stockCountText)
                add(item.stockCountSeen ?: STOCK_SEEN_NONE)
            }
        }
    },
    restore = { flat ->
        flat.chunked(VARIANT_DRAFT_FIELD_COUNT).mapNotNull { chunk ->
            if (chunk.size != VARIANT_DRAFT_FIELD_COUNT) return@mapNotNull null
            ProductVariantDraft(
                id = chunk[0] as? String ?: return@mapNotNull null,
                isExisting = chunk[1] as? Boolean ?: false,
                label = chunk[2] as? String ?: "",
                naturalPrice = chunk[3] as? String ?: "",
                coldPrice = chunk[4] as? String ?: "",
                naturalInStock = chunk[5] as? Boolean ?: true,
                coldInStock = chunk[6] as? Boolean ?: true,
                hasReturnableDeposit = chunk[7] as? Boolean ?: false,
                depositPrice = chunk[8] as? String ?: "",
                sortOrder = chunk[9] as? Int ?: 0,
                trackStock = chunk[10] as? Boolean ?: false,
                stockCountText = chunk[11] as? String ?: "",
                stockCountSeen = (chunk[12] as? Int)?.takeIf { it != STOCK_SEEN_NONE },
            )
        }
    },
)

private val StringListSaver: Saver<List<String>, ArrayList<String>> = Saver(
    save = { ArrayList(it) },
    restore = { it.toList() },
)

private fun newVariantDraft(sortOrder: Int, defaultLabel: String = ""): ProductVariantDraft =
    ProductVariantDraft(
        id = UUID.randomUUID().toString(),
        isExisting = false,
        label = defaultLabel,
        sortOrder = sortOrder,
    )

internal fun ProductVariant.toDraft(): ProductVariantDraft = ProductVariantDraft(
    id = id,
    isExisting = true,
    label = label,
    naturalPrice = naturalPriceCents?.let(AdegaMoney::inputText).orEmpty(),
    coldPrice = coldPriceCents?.let(AdegaMoney::inputText).orEmpty(),
    naturalInStock = naturalInStock,
    coldInStock = coldInStock,
    hasReturnableDeposit = hasReturnableDeposit,
    depositPrice = if (hasReturnableDeposit && depositPriceCents > 0L) AdegaMoney.inputText(depositPriceCents) else "",
    sortOrder = sortOrder,
    trackStock = stockCount != null,
    stockCountText = stockCount?.toString().orEmpty(),
    stockCountSeen = stockCount,
)

private fun ProductVariant.toCopiedDraft(temperatureApplies: Boolean): ProductVariantDraft = ProductVariantDraft(
    id = UUID.randomUUID().toString(),
    isExisting = false,
    label = label,
    naturalPrice = naturalPriceCents?.let(AdegaMoney::inputText).orEmpty(),
    coldPrice = if (temperatureApplies) coldPriceCents?.let(AdegaMoney::inputText).orEmpty() else "",
    naturalInStock = true,
    coldInStock = true,
    hasReturnableDeposit = hasReturnableDeposit,
    depositPrice = if (hasReturnableDeposit && depositPriceCents > 0L) AdegaMoney.inputText(depositPriceCents) else "",
    sortOrder = sortOrder,
    trackStock = false,
    stockCountText = "",
)

private fun validateProductEditForm(
    productId: String,
    existing: Product?,
    copyFrom: Product?,
    defaultSortOrder: Int,
    rawName: String,
    categoryId: String,
    categories: List<Category>,
    isAlcoholic: Boolean,
    isCombo: Boolean,
    temperatureApplies: Boolean,
    drafts: List<ProductVariantDraft>,
): ProductFormValidation {
    val trimmedName = rawName.trim()
    val nameError = when {
        trimmedName.isEmpty() -> "Informe o nome do produto."
        trimmedName.length > PRODUCT_NAME_MAX_LENGTH ->
            "Nome do produto deve ter até $PRODUCT_NAME_MAX_LENGTH caracteres."
        else -> null
    }
    val categoryError = when {
        categories.isEmpty() -> "Crie uma categoria antes de cadastrar produtos."
        categories.none { it.id == categoryId } -> "Escolha uma categoria."
        else -> null
    }
    val variantsError = if (drafts.isEmpty()) {
        "Adicione pelo menos uma embalagem com preço."
    } else {
        null
    }

    val fieldErrors = LinkedHashMap<String, VariantFieldErrors>()
    val builtVariants = ArrayList<ProductVariant>(drafts.size)

    drafts.forEachIndexed { index, draft ->
        val trimmedLabel = draft.label.trim()
        val labelError = when {
            trimmedLabel.isEmpty() -> "Informe a embalagem. Ex.: Lata"
            trimmedLabel.length > VARIANT_LABEL_MAX_LENGTH ->
                "Nome da embalagem deve ter até $VARIANT_LABEL_MAX_LENGTH caracteres."
            else -> null
        }

        val rawNatural = draft.naturalPrice.trim()
        var naturalPriceError: String? = null
        val naturalCents: Long? = if (rawNatural.isEmpty()) {
            null
        } else {
            val parsed = AdegaMoney.parseBrlCents(rawNatural)
            if (parsed == null) {
                naturalPriceError = INVALID_PRICE_MESSAGE
            } else if (parsed == 0L) {
                naturalPriceError = ZERO_PRICE_MESSAGE
            }
            parsed
        }

        var coldPriceError: String? = null
        val coldCents: Long? = if (!temperatureApplies) {
            // Sem temperatura o domínio usa Temperature.NONE (preço natural); gelada sempre vira null.
            null
        } else {
            val rawCold = draft.coldPrice.trim()
            if (rawCold.isEmpty()) {
                null
            } else {
                val parsed = AdegaMoney.parseBrlCents(rawCold)
                if (parsed == null) {
                    coldPriceError = INVALID_PRICE_MESSAGE
                } else if (parsed == 0L) {
                    coldPriceError = ZERO_PRICE_MESSAGE
                }
                parsed
            }
        }

        var rowError: String? = null
        if (naturalPriceError == null && coldPriceError == null) {
            if (!temperatureApplies && naturalCents == null) {
                naturalPriceError = "Informe o preço."
            } else if (temperatureApplies && naturalCents == null && coldCents == null) {
                rowError = "Informe pelo menos um preço (natural ou gelada)."
            }
        }

        var depositPriceError: String? = null
        val depositCents: Long = if (!draft.hasReturnableDeposit) {
            0L
        } else {
            val rawDeposit = draft.depositPrice.trim()
            if (rawDeposit.isEmpty()) {
                depositPriceError = MISSING_DEPOSIT_MESSAGE
                0L
            } else {
                val parsed = AdegaMoney.parseBrlCents(rawDeposit)
                if (parsed == null) {
                    depositPriceError = INVALID_PRICE_MESSAGE
                    0L
                } else if (parsed == 0L) {
                    depositPriceError = ZERO_PRICE_MESSAGE
                    0L
                } else {
                    parsed
                }
            }
        }

        var stockCountError: String? = null
        val stockCount: Int? = if (!draft.trackStock) {
            null
        } else {
            val rawStock = draft.stockCountText.trim()
            if (rawStock.isEmpty()) {
                stockCountError = MISSING_STOCK_COUNT_MESSAGE
                null
            } else {
                val parsed = parseStockCountInput(rawStock)
                if (parsed == null) {
                    stockCountError = invalidStockCountMessage()
                }
                parsed
            }
        }

        val errors = VariantFieldErrors(
            labelError = labelError,
            naturalPriceError = naturalPriceError,
            coldPriceError = coldPriceError,
            depositPriceError = depositPriceError,
            stockCountError = stockCountError,
            rowError = rowError,
        )
        if (errors.hasAny) {
            fieldErrors[draft.id] = errors
        } else {
            builtVariants.add(
                ProductVariant(
                    id = draft.id,
                    productId = productId,
                    label = trimmedLabel,
                    naturalPriceCents = naturalCents,
                    coldPriceCents = if (temperatureApplies) coldCents else null,
                    naturalInStock = draft.naturalInStock,
                    coldInStock = if (temperatureApplies) draft.coldInStock else true,
                    hasReturnableDeposit = draft.hasReturnableDeposit,
                    depositPriceCents = if (draft.hasReturnableDeposit) depositCents else 0L,
                    active = true,
                    sortOrder = index,
                    stockCount = stockCount,
                ),
            )
        }
    }

    if (nameError != null || categoryError != null || variantsError != null || fieldErrors.isNotEmpty()) {
        return ProductFormValidation(
            nameError = nameError,
            categoryError = categoryError,
            variantsError = variantsError,
            variantErrors = fieldErrors,
        )
    }

    val product = Product(
        id = productId,
        categoryId = categoryId,
        name = trimmedName,
        description = existing?.description ?: copyFrom?.description.orEmpty(),
        isCombo = isCombo,
        isAlcoholic = isAlcoholic,
        temperatureApplies = temperatureApplies,
        inStock = existing?.inStock ?: true,
        active = true,
        sortOrder = existing?.sortOrder ?: defaultSortOrder,
    )
    return ProductFormValidation(
        parsedProduct = product,
        parsedVariants = builtVariants,
    )
}

/**
 * ÚNICO ponto de gravação de embalagem da folha. `stockCountSeen` = contagem que a folha LEU ao abrir
 * (congelada em [ProductVariantDraft.stockCountSeen]; null = desligada ou embalagem nova).
 * Na desativação de embalagem removida, passa-se `original.stockCount`.
 */
private suspend fun RoomCatalogRepository.saveVariantSeeing(variant: ProductVariant, stockCountSeen: Int?): Boolean =
    saveVariant(variant, stockCountSeen = stockCountSeen)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProductEditSheet(
    db: AppDatabase,
    host: ScreenHost,
    categories: List<Category>,
    existing: Product?,
    existingVariants: List<ProductVariant>,
    initialCategoryId: String?,
    defaultSortOrder: Int,
    sessionKey: Int,
    onDismiss: () -> Unit,
    onSaved: (categoryId: String) -> Unit,
    onArchived: () -> Unit,
    copyFrom: Product? = null,
    copyFromVariants: List<ProductVariant> = emptyList(),
    onCopyProduct: (() -> Unit)? = null,
) {
    val formKey = "${existing?.id ?: "new"}-$sessionKey"
    val repo = remember(db) { RoomCatalogRepository(db) }
    val targetProductId = rememberSaveable(formKey) { existing?.id ?: UUID.randomUUID().toString() }

    val initialSelectedCategory = remember(existing, copyFrom, initialCategoryId, categories) {
        existing?.categoryId
            ?: copyFrom?.categoryId?.takeIf { id -> categories.any { it.id == id } }
            ?: initialCategoryId?.takeIf { id -> categories.any { it.id == id } }
            ?: categories.firstOrNull { it.active }?.id
            ?: categories.firstOrNull()?.id
            ?: ""
    }

    var name by rememberSaveable(formKey) {
        mutableStateOf(
            existing?.name
                ?: copyFrom?.let { copiedProductName(it.name) }.orEmpty(),
        )
    }
    var categoryId by rememberSaveable(formKey) { mutableStateOf(initialSelectedCategory) }
    // Sugestões de nome: só mexem em categoria/álcool que a dona ainda não escolheu nesta abertura.
    var categoryTouched by rememberSaveable(formKey) { mutableStateOf(false) }
    var alcoholTouched by rememberSaveable(formKey) { mutableStateOf(false) }
    var nameHadFocus by rememberSaveable(formKey) { mutableStateOf(false) }
    // Começa fechada: só digitar nesta abertura abre a lista (editar um produto não pode abrir sozinha).
    var suggestionsDismissed by rememberSaveable(formKey) { mutableStateOf(true) }
    var noticeTick by rememberSaveable(formKey) { mutableStateOf(0) }
    LaunchedEffect(categories, categoryId, initialSelectedCategory) {
        if (categoryId.isEmpty() && initialSelectedCategory.isNotEmpty()) {
            categoryId = initialSelectedCategory
        }
    }
    // Produto novo já nasce com +18 ligado (maioria do estoque de adega); existente e cópia preservam o valor.
    var isAlcoholic by rememberSaveable(formKey) {
        mutableStateOf(existing?.isAlcoholic ?: copyFrom?.isAlcoholic ?: true)
    }
    var isCombo by rememberSaveable(formKey) {
        mutableStateOf(existing?.isCombo ?: copyFrom?.isCombo ?: false)
    }
    var temperatureApplies by rememberSaveable(formKey) {
        mutableStateOf(existing?.temperatureApplies ?: copyFrom?.temperatureApplies ?: true)
    }

    var variants by rememberSaveable(formKey, stateSaver = ProductVariantDraftListSaver) {
        mutableStateOf(
            when {
                existing != null -> {
                    val activeExisting = existingVariants
                        .filter { it.productId == existing.id && it.active }
                        .sortedBy { it.sortOrder }
                        .map { it.toDraft() }
                    activeExisting.ifEmpty { listOf(newVariantDraft(sortOrder = 0)) }
                }
                copyFrom != null -> {
                    val copied = copyFromVariants
                        .filter { it.productId == copyFrom.id && it.active }
                        .sortedBy { it.sortOrder }
                        .map { it.toCopiedDraft(temperatureApplies = copyFrom.temperatureApplies) }
                    copied.ifEmpty { listOf(newVariantDraft(sortOrder = 0)) }
                }
                else -> listOf(newVariantDraft(sortOrder = 0))
            },
        )
    }
    var removedExistingVariantIds by rememberSaveable(formKey, stateSaver = StringListSaver) {
        mutableStateOf(emptyList())
    }

    // Folha de UMA embalagem: edita uma CÓPIA (`work`, vazia = fechada); só "Pronto" devolve ao produto.
    var work by rememberSaveable(formKey, stateSaver = ProductVariantDraftListSaver) {
        mutableStateOf(emptyList<ProductVariantDraft>())
    }
    var workIsNew by rememberSaveable(formKey) { mutableStateOf(false) }
    var workOther by rememberSaveable(formKey) { mutableStateOf(false) }
    fun openVariantSheet(draft: ProductVariantDraft, isNew: Boolean) {
        work = listOf(draft)
        workIsNew = isNew
        workOther = draft.label.isNotBlank() &&
            PACKAGING_PRESETS.none { it.fillValue.equals(draft.label.trim(), ignoreCase = true) }
    }

    var nameError by remember(formKey) { mutableStateOf<String?>(null) }
    var categoryError by remember(formKey) { mutableStateOf<String?>(null) }
    var variantsError by remember(formKey) { mutableStateOf<String?>(null) }
    var variantErrors by remember(formKey) { mutableStateOf<Map<String, VariantFieldErrors>>(emptyMap()) }
    var sheetError by remember(formKey) { mutableStateOf<String?>(null) }
    var confirmArchive by rememberSaveable(formKey) { mutableStateOf(false) }

    val nameSuggestions = remember(name, suggestionsDismissed) {
        if (suggestionsDismissed) emptyList() else ProductSuggestions.suggest(name)
    }
    fun pickSuggestion(suggestion: ProductSuggestion) {
        name = suggestion.name.take(PRODUCT_NAME_MAX_LENGTH)
        suggestionsDismissed = true
        nameError = null
        if (!categoryTouched) {
            // Só categorias ativas: uma "(oculta)" some do cardápio.
            val activeCategories = categories.filter { it.active }
            val bestName = ProductSuggestions.bestCategory(suggestion.kind, activeCategories.map { it.name })
            activeCategories.firstOrNull { it.name == bestName }?.let { categoryId = it.id }
        }
        if (!alcoholTouched) isAlcoholic = suggestion.alcoholic
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(formKey) {
        scrollState.scrollTo(0)
    }

    val busyNow by rememberUpdatedState(host.busy)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> target != SheetValue.Hidden || !busyNow },
    )
    val stackActionButtons = LocalDensity.current.fontScale > 1.3f

    ModalBottomSheet(
        onDismissRequest = { if (!busyNow) onDismiss() },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !host.busy),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = if (existing == null) "Novo produto" else "Editar produto",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )

            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    suggestionsDismissed = false
                    if (nameError != null) nameError = null
                    sheetError = null
                },
                label = { Text("Nome do produto") },
                placeholder = { Text("Ex.: Heineken 350 ml") },
                singleLine = true,
                isError = nameError != null,
                supportingText = nameError?.let { message ->
                    {
                        Text(
                            text = message,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focus ->
                        if (focus.isFocused) {
                            nameHadFocus = true
                        } else if (nameHadFocus) {
                            suggestionsDismissed = true
                        }
                    },
            )

            if (nameSuggestions.isNotEmpty()) {
                NameSuggestionList(
                    suggestions = nameSuggestions,
                    enabled = !host.busy,
                    onPick = ::pickSuggestion,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "CATEGORIA",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (categories.isEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = "Nenhuma categoria cadastrada. Crie uma categoria primeiro.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                } else {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(categories, key = { it.id }) { cat ->
                            val isSelected = cat.id == categoryId
                            val chipLabel = if (cat.active) cat.name else "${cat.name} (oculta)"
                            Surface(
                                onClick = {
                                    categoryId = cat.id
                                    categoryTouched = true
                                    categoryError = null
                                    sheetError = null
                                },
                                enabled = !host.busy,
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
                                        text = chipLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                categoryError?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ProductOptionSwitchRow(
                    title = "Tem álcool (+18)",
                    subtitle = if (existing == null && copyFrom == null) {
                        "Já vem ligado em produto novo"
                    } else {
                        "Mostra alerta para conferir documento na entrega."
                    },
                    checked = isAlcoholic,
                    enabled = !host.busy,
                    onCheckedChange = {
                        isAlcoholic = it
                        alcoholTouched = true
                        sheetError = null
                    },
                )
                ProductOptionSwitchRow(
                    title = "Vende gelada/natural",
                    subtitle = if (temperatureApplies) {
                        "Você pode informar preço natural, gelada ou os dois."
                    } else {
                        "Sem escolha de temperatura (ex.: gelo, carvão, combo)."
                    },
                    checked = temperatureApplies,
                    enabled = !host.busy,
                    onCheckedChange = { checked ->
                        temperatureApplies = checked
                        variantErrors = variantErrors.mapValues { (_, err) ->
                            err.copy(coldPriceError = null, rowError = null)
                        }.filterValues { it.hasAny }
                        sheetError = null
                    },
                )
                ProductOptionSwitchRow(
                    title = "Combo",
                    subtitle = "Mostra como preço fechado no cardápio.",
                    checked = isCombo,
                    enabled = !host.busy,
                    onCheckedChange = { checked ->
                        isCombo = checked
                        if (checked && variants.size == 1 && variants.first().label.isBlank()) {
                            variants = listOf(variants.first().copy(label = "Combo"))
                        }
                        sheetError = null
                    },
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "EMBALAGENS E PREÇOS",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { heading() },
                )
                if (temperatureApplies) {
                    Text(
                        text = "Deixe em branco a temperatura que você não vende.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = "Toque numa embalagem para mudar preço, falta ou estoque.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                VariantSummaryTable(
                    variants = variants,
                    temperatureApplies = temperatureApplies,
                    variantErrors = variantErrors,
                    productInStock = existing?.inStock ?: true,
                    enabled = !host.busy,
                    onOpen = { draft -> openVariantSheet(draft, isNew = false) },
                )

                variantsError?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }

                TextButton(
                    onClick = {
                        variantsError = null
                        sheetError = null
                        openVariantSheet(newVariantDraft(sortOrder = variants.size), isNew = true)
                    },
                    enabled = !host.busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "+ Adicionar embalagem",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            sheetError?.takeIf { it.isNotBlank() }?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
            }

            val onSaveClick: () -> Unit = {
                sheetError = null
                val validation = try {
                    validateProductEditForm(
                        productId = targetProductId,
                        existing = existing,
                        copyFrom = copyFrom,
                        defaultSortOrder = defaultSortOrder,
                        rawName = name,
                        categoryId = categoryId,
                        categories = categories,
                        isAlcoholic = isAlcoholic,
                        isCombo = isCombo,
                        temperatureApplies = temperatureApplies,
                        drafts = variants,
                    )
                } catch (error: IllegalArgumentException) {
                    sheetError = error.message?.takeIf { it.isNotBlank() }
                        ?: "Confira os dados do produto e das embalagens."
                    null
                }

                if (validation != null) {
                    nameError = validation.nameError
                    categoryError = validation.categoryError
                    variantsError = validation.variantsError
                    variantErrors = validation.variantErrors
                    if (validation.variantErrors.isNotEmpty()) {
                        // A tela do produto só mostra a linha; este aviso (liveRegion) diz ao leitor de tela que há erro.
                        // O caractere invisível alterna a cada Salvar: texto igual não seria anunciado de novo.
                        noticeTick += 1
                        sheetError = VARIANT_ERRORS_NOTICE + if (noticeTick % 2 == 0) "\u200B" else ""
                    }
                    if (validation.isValid) {
                        val productToSave = validation.parsedProduct
                        val variantsToSave = validation.parsedVariants
                        if (productToSave != null) {
                            val removedIds = removedExistingVariantIds.toSet()
                            val existingVariantsById = existingVariants.associateBy { it.id }
                            val stockSeenById = variants.associate { it.id to it.stockCountSeen }

                            host.execute {
                                runInsideOverlay(onError = { sheetError = it }) {
                                    db.withTransaction {
                                        val latestProduct = if (existing != null) {
                                            repo.snapshot().product(productToSave.id)
                                        } else {
                                            null
                                        }
                                        val finalProduct = if (latestProduct != null) {
                                            productToSave.copy(
                                                inStock = latestProduct.inStock,
                                                description = latestProduct.description,
                                                sortOrder = latestProduct.sortOrder,
                                            )
                                        } else {
                                            productToSave
                                        }
                                        if (!repo.saveProduct(finalProduct)) {
                                            throw FeedbackNotice("Categoria não encontrada.")
                                        }
                                        for (variant in variantsToSave) {
                                            if (!repo.saveVariantSeeing(variant, stockSeenById[variant.id])) {
                                                throw FeedbackNotice("Não foi possível salvar a embalagem ${variant.label}.")
                                            }
                                        }
                                        for (removedId in removedIds) {
                                            val original = existingVariantsById[removedId] ?: continue
                                            if (original.active) {
                                                repo.saveVariantSeeing(original.copy(active = false), original.stockCount)
                                            }
                                        }
                                    }
                                    withContext(Dispatchers.Main) {
                                        onSaved(productToSave.categoryId)
                                    }
                                    "Produto salvo."
                                }
                            }
                        }
                    }
                }
            }

            if (existing != null && onCopyProduct != null) {
                if (stackActionButtons) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            enabled = !host.busy,
                            onClick = onCopyProduct,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                        ) {
                            Text(
                                text = "Copiar produto",
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Button(
                            enabled = !host.busy,
                            onClick = onSaveClick,
                            shape = MaterialTheme.shapes.medium,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                        ) {
                            Text(
                                text = "Salvar produto",
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            enabled = !host.busy,
                            onClick = onCopyProduct,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp),
                        ) {
                            Text(
                                text = "Copiar produto",
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Button(
                            enabled = !host.busy,
                            onClick = onSaveClick,
                            shape = MaterialTheme.shapes.medium,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp),
                        ) {
                            Text(
                                text = "Salvar produto",
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else {
                Button(
                    enabled = !host.busy,
                    onClick = onSaveClick,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                ) {
                    Text(
                        text = "Salvar produto",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }

            if (existing != null) {
                TextButton(
                    enabled = !host.busy,
                    onClick = {
                        sheetError = null
                        confirmArchive = true
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Tirar do cardápio",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            TextButton(
                enabled = !host.busy,
                onClick = { if (!busyNow) onDismiss() },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Cancelar", style = MaterialTheme.typography.labelLarge)
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    work.firstOrNull()?.let { workDraft ->
        val workIndex = variants.indexOfFirst { it.id == workDraft.id }.takeIf { it >= 0 } ?: variants.size
        val workErrors = variantErrors[workDraft.id] ?: VariantFieldErrors()
        VariantSheet(
            index = workIndex,
            draft = workDraft,
            otherMode = workOther,
            isNew = workIsNew,
            canRemove = variants.size > 1,
            temperatureApplies = temperatureApplies,
            errors = workErrors,
            enabled = !host.busy,
            onOtherModeChange = { workOther = it },
            onChange = { updated, clearErrors ->
                work = listOf(updated)
                if (clearErrors != null) {
                    val nextErr = clearErrors(workErrors)
                    variantErrors = if (nextErr.hasAny) {
                        variantErrors + (workDraft.id to nextErr)
                    } else {
                        variantErrors - workDraft.id
                    }
                }
            },
            onDone = {
                variants = if (workIsNew) {
                    variants + workDraft.copy(sortOrder = variants.size)
                } else {
                    variants.map { if (it.id == workDraft.id) workDraft else it }
                }
                work = emptyList()
                variantsError = null
                sheetError = null
            },
            onRemove = {
                if (workDraft.isExisting && workDraft.id !in removedExistingVariantIds) {
                    removedExistingVariantIds = removedExistingVariantIds + workDraft.id
                }
                variants = variants.filterNot { it.id == workDraft.id }
                variantErrors = variantErrors - workDraft.id
                work = emptyList()
                variantsError = null
                sheetError = null
            },
            onDismiss = { work = emptyList() },
        )
    }

    if (confirmArchive && existing != null) {
        AlertDialog(
            onDismissRequest = { if (!host.busy) confirmArchive = false },
            title = { Text("Tirar do cardápio?") },
            text = {
                Text("${existing.name} deixa de aparecer no cardápio e no robô. Pedidos antigos continuam salvos.")
            },
            confirmButton = {
                TextButton(
                    enabled = !host.busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        confirmArchive = false
                        val targetId = existing.id
                        val targetName = existing.name
                        host.execute {
                            runInsideOverlay(onError = { sheetError = it }) {
                                val latest = repo.snapshot().product(targetId) ?: existing
                                if (!repo.saveProduct(latest.copy(active = false))) {
                                    throw FeedbackNotice("Não foi possível atualizar o produto.")
                                }
                                withContext(Dispatchers.Main) {
                                    onArchived()
                                }
                                "$targetName tirado do cardápio."
                            }
                        }
                    },
                ) {
                    Text("Confirmar")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !host.busy,
                    onClick = { confirmArchive = false },
                ) {
                    Text("Voltar")
                }
            },
        )
    }
}

private fun suggestionKindLabel(kind: SuggestionKind): String = when (kind) {
    SuggestionKind.CERVEJA_LATA -> "Cerveja em lata"
    SuggestionKind.CERVEJA_LONG_NECK -> "Long neck"
    SuggestionKind.CERVEJA_GARRAFA -> "Cerveja em garrafa"
    SuggestionKind.CHOPP -> "Chopp"
    SuggestionKind.VODKA -> "Vodka"
    SuggestionKind.CACHACA -> "Cachaça"
    SuggestionKind.WHISKY -> "Whisky"
    SuggestionKind.GIN -> "Gin"
    SuggestionKind.RUM -> "Rum"
    SuggestionKind.TEQUILA -> "Tequila"
    SuggestionKind.CONHAQUE -> "Conhaque"
    SuggestionKind.LICOR -> "Licor"
    SuggestionKind.APERITIVO -> "Aperitivo"
    SuggestionKind.VINHO -> "Vinho"
    SuggestionKind.ESPUMANTE -> "Espumante"
    SuggestionKind.ICE_E_DRINKS_PRONTOS -> "Ice e drinks prontos"
    SuggestionKind.ENERGETICO -> "Energético"
    SuggestionKind.REFRIGERANTE -> "Refrigerante"
    SuggestionKind.SUCO -> "Suco e chá"
    SuggestionKind.AGUA -> "Água"
    SuggestionKind.ISOTONICO -> "Isotônico"
    SuggestionKind.GELO -> "Gelo"
    SuggestionKind.CARVAO -> "Carvão"
    SuggestionKind.PETISCO -> "Petisco"
    SuggestionKind.DESCARTAVEL -> "Descartáveis"
    SuggestionKind.OUTROS -> "Outros"
}

/** Lista logo abaixo do nome: tocar preenche nome, categoria e álcool (nunca o preço). */
@Composable
private fun NameSuggestionList(
    suggestions: List<ProductSuggestion>,
    enabled: Boolean,
    onPick: (ProductSuggestion) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = if (suggestions.size == 1) "1 sugestão" else "${suggestions.size} sugestões"
                },
        ) {
            suggestions.forEachIndexed { index, suggestion ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(enabled = enabled, role = Role.Button) { onPick(suggestion) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = suggestion.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${suggestionKindLabel(suggestion.kind)} · " +
                            if (suggestion.alcoholic) "tem álcool" else "sem álcool",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (index < suggestions.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
            }
        }
    }
}

@Composable
private fun ProductOptionSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = null,
            colors = cardapioSwitchColors(),
        )
    }
}

private fun variantDraftWarnings(
    draft: ProductVariantDraft,
    temperatureApplies: Boolean,
    productInStock: Boolean,
): List<Pair<String, Boolean>> {
    // (texto, vermelho?) — "Restam N" é vinho; falta e esgotado são vermelhos. Mesmas regras do cardápio.
    // "Em falta" do produto vence tudo: o robô nem oferece, então a contagem não importa.
    if (!productInStock) return listOf("Em falta" to true)
    val out = ArrayList<Pair<String, Boolean>>(2)
    val naturalSold = AdegaMoney.parseBrlCents(draft.naturalPrice.trim()) != null
    val coldSold = temperatureApplies && AdegaMoney.parseBrlCents(draft.coldPrice.trim()) != null
    if (naturalSold || coldSold) {
        val naturalAvailable = naturalSold && draft.naturalInStock
        val coldAvailable = coldSold && draft.coldInStock
        when {
            !naturalAvailable && !coldAvailable -> out += "Em falta" to true
            coldSold && !coldAvailable -> out += "Gelada em falta" to true
            naturalSold && !naturalAvailable && temperatureApplies -> out += "Natural em falta" to true
        }
    }
    // Embalagem em falta (nenhuma temperatura disponível) vence a contagem, como no cardápio.
    val fullyOut = out.firstOrNull()?.first == "Em falta"
    if (draft.trackStock && !fullyOut) {
        val count = parseStockCountInput(draft.stockCountText)
        when {
            count == null -> Unit
            count == 0 -> out += "Esgotado" to true
            else -> out += "Restam $count" to false
        }
    }
    return out
}

/** O que falta, em palavras, para a linha da tabela (a mensagem exata fica dentro da folha). */
private fun variantErrorSummary(errors: VariantFieldErrors): String = when {
    errors.labelError != null -> "Falta escolher a embalagem"
    errors.naturalPriceError == INVALID_PRICE_MESSAGE ||
        errors.naturalPriceError == ZERO_PRICE_MESSAGE ||
        errors.coldPriceError == INVALID_PRICE_MESSAGE ||
        errors.coldPriceError == ZERO_PRICE_MESSAGE -> "Confira o preço"
    errors.naturalPriceError != null || errors.coldPriceError != null || errors.rowError != null -> "Falta o preço"
    errors.depositPriceError == MISSING_DEPOSIT_MESSAGE -> "Falta o preço do casco"
    errors.depositPriceError != null -> "Confira o preço do casco"
    errors.stockCountError == MISSING_STOCK_COUNT_MESSAGE -> "Diga quantas ainda tem"
    else -> "Confira a quantidade"
}

/** Descrição única da linha para o leitor de tela: diz qual preço é qual. */
internal fun variantRowDescription(
    draft: ProductVariantDraft,
    temperatureApplies: Boolean,
    warnings: List<String>,
    errorSummary: String?,
): String = buildString {
    append(draft.label.trim().ifEmpty { "Nova embalagem" }).append(". ")
    fun price(kind: String, raw: String) {
        val cents = AdegaMoney.parseBrlCents(raw.trim())
        append(if (cents != null) "$kind ${AdegaMoney.format(cents)}. " else "não vende ${kind.lowercase()}. ")
    }
    if (temperatureApplies) {
        price("Natural", draft.naturalPrice)
        price("Gelada", draft.coldPrice)
    } else {
        val cents = AdegaMoney.parseBrlCents(draft.naturalPrice.trim())
        append(if (cents != null) "Preço ${AdegaMoney.format(cents)}. " else "sem preço. ")
    }
    if (errorSummary != null) append(errorSummary).append(". ")
    warnings.forEach { append(it).append(". ") }
    append("Toque para editar")
}

private fun draftPriceText(cents: String): String {
    val parsed = AdegaMoney.parseBrlCents(cents.trim()) ?: return "—"
    return AdegaMoney.format(parsed)
}

/** Tabela da tela do produto: UMA linha por embalagem (nome | Natural | Gelada | ›). Tocar abre a folha dela. */
@Composable
private fun VariantSummaryTable(
    variants: List<ProductVariantDraft>,
    temperatureApplies: Boolean,
    variantErrors: Map<String, VariantFieldErrors>,
    productInStock: Boolean,
    enabled: Boolean,
    onOpen: (ProductVariantDraft) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (temperatureApplies) "Natural" else "Preço",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(PRICE_COLUMN_WIDTH),
                )
                if (temperatureApplies) {
                    Text(
                        text = "Gelada",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(PRICE_COLUMN_WIDTH),
                    )
                }
                Spacer(Modifier.width(CHEVRON_WIDTH))
            }
            variants.forEachIndexed { index, draft ->
                val errors = variantErrors[draft.id]
                val warnings = variantDraftWarnings(draft, temperatureApplies, productInStock)
                val errorSummary = errors?.takeIf { it.hasAny }?.let(::variantErrorSummary)
                val rowDescription = variantRowDescription(draft, temperatureApplies, warnings.map { it.first }, errorSummary)
                val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable(enabled = enabled, role = Role.Button) { onOpen(draft) }
                        .semantics { contentDescription = rowDescription }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = draft.label.trim().ifEmpty { "Nova embalagem" },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (errorSummary != null) {
                            Text(
                                text = errorSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else if (warnings.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                warnings.forEach { (text, red) ->
                                    Text(
                                        text = text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (red) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = draftPriceText(draft.naturalPrice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (draft.naturalInStock) MaterialTheme.colorScheme.onSurface else dim,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(PRICE_COLUMN_WIDTH),
                    )
                    if (temperatureApplies) {
                        Text(
                            text = draftPriceText(draft.coldPrice),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (draft.coldInStock) MaterialTheme.colorScheme.onSurface else dim,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(PRICE_COLUMN_WIDTH),
                        )
                    }
                    Text(
                        text = "›",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        // Enfeite: o leitor de tela já ouve "Toque para editar" na descrição da linha.
                        modifier = Modifier.width(CHEVRON_WIDTH).clearAndSetSemantics { },
                    )
                }
                if (index < variants.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
            }
        }
    }
}

private val PRICE_COLUMN_WIDTH = 76.dp
private val CHEVRON_WIDTH = 20.dp

/** Linha "Natural/Gelada | preço | Tem agora" da folha. `Tem agora` desligado = em falta. */
@Composable
private fun PriceAvailabilityRow(
    title: String,
    priceDescription: String,
    availableDescription: String,
    price: String,
    error: String?,
    available: Boolean,
    enabled: Boolean,
    imeAction: ImeAction,
    onPriceChange: (String) -> Unit,
    onAvailableChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(72.dp).heightIn(min = 56.dp).wrapContentHeight(Alignment.CenterVertically),
        )
        OutlinedTextField(
            value = price,
            onValueChange = onPriceChange,
            prefix = { Text("R$ ") },
            placeholder = { Text("0,00") },
            singleLine = true,
            enabled = enabled,
            isError = error != null,
            supportingText = error?.let { message ->
                {
                    Text(
                        text = message,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = imeAction),
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = priceDescription },
        )
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 56.dp, minHeight = 56.dp)
                .toggleable(
                    value = available,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onAvailableChange,
                )
                .semantics { contentDescription = availableDescription },
            contentAlignment = Alignment.Center,
        ) {
            Switch(
                checked = available,
                enabled = enabled,
                onCheckedChange = null,
                colors = cardapioSwitchColors(),
            )
        }
    }
}

/**
 * Folha de UMA embalagem. Trabalha numa CÓPIA ([draft]); só "Pronto" devolve a cópia ao produto, e fechar descarta.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun VariantSheet(
    index: Int,
    draft: ProductVariantDraft,
    otherMode: Boolean,
    isNew: Boolean,
    canRemove: Boolean,
    temperatureApplies: Boolean,
    errors: VariantFieldErrors,
    enabled: Boolean,
    onOtherModeChange: (Boolean) -> Unit,
    onChange: (ProductVariantDraft, ((VariantFieldErrors) -> VariantFieldErrors)?) -> Unit,
    onDone: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = draft.label.trim().ifEmpty { "Nova embalagem" },
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )

            Text(
                text = "QUAL EMBALAGEM?",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PACKAGING_PRESETS.forEach { preset ->
                    val isSelected = !otherMode && draft.label.trim().equals(preset.fillValue, ignoreCase = true)
                    PackagingChip(
                        text = preset.chipLabel,
                        selected = isSelected,
                        enabled = enabled,
                        onClick = {
                            onOtherModeChange(false)
                            onChange(draft.copy(label = preset.fillValue)) { it.copy(labelError = null) }
                        },
                    )
                }
                PackagingChip(
                    text = "Outra…",
                    selected = otherMode,
                    enabled = enabled,
                    onClick = { onOtherModeChange(true) },
                )
            }
            if (otherMode) {
                OutlinedTextField(
                    value = draft.label,
                    onValueChange = { value -> onChange(draft.copy(label = value)) { it.copy(labelError = null) } },
                    label = { Text("Embalagem") },
                    placeholder = { Text("Ex.: Garrafa 2 L") },
                    singleLine = true,
                    enabled = enabled,
                    isError = errors.labelError != null,
                    supportingText = errors.labelError?.let { message ->
                        {
                            Text(
                                text = message,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Nome da embalagem ${index + 1}" },
                )
            } else if (errors.labelError != null) {
                Text(
                    text = "Escolha a embalagem.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(82.dp))
                Text(
                    text = "Preço",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "Tem agora",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (temperatureApplies) {
                PriceAvailabilityRow(
                    title = "Natural",
                    priceDescription = "Preço natural da embalagem ${index + 1}",
                    availableDescription = "Natural tem agora da embalagem ${index + 1}",
                    price = draft.naturalPrice,
                    error = errors.naturalPriceError,
                    available = draft.naturalInStock,
                    enabled = enabled,
                    imeAction = ImeAction.Next,
                    onPriceChange = { value ->
                        onChange(draft.copy(naturalPrice = value)) { it.copy(naturalPriceError = null, rowError = null) }
                    },
                    onAvailableChange = { on -> onChange(draft.copy(naturalInStock = on), null) },
                )
                PriceAvailabilityRow(
                    title = "Gelada",
                    priceDescription = "Preço gelada da embalagem ${index + 1}",
                    availableDescription = "Gelada tem agora da embalagem ${index + 1}",
                    price = draft.coldPrice,
                    error = errors.coldPriceError,
                    available = draft.coldInStock,
                    enabled = enabled,
                    imeAction = ImeAction.Done,
                    onPriceChange = { value ->
                        onChange(draft.copy(coldPrice = value)) { it.copy(coldPriceError = null, rowError = null) }
                    },
                    onAvailableChange = { on -> onChange(draft.copy(coldInStock = on), null) },
                )
                Text(
                    text = "Deixe o preço vazio se não vende essa temperatura.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                PriceAvailabilityRow(
                    title = "Preço",
                    priceDescription = "Preço da embalagem ${index + 1}",
                    availableDescription = "Tem agora da embalagem ${index + 1}",
                    price = draft.naturalPrice,
                    error = errors.naturalPriceError,
                    available = draft.naturalInStock,
                    enabled = enabled,
                    imeAction = ImeAction.Done,
                    onPriceChange = { value ->
                        onChange(draft.copy(naturalPrice = value)) { it.copy(naturalPriceError = null, rowError = null) }
                    },
                    onAvailableChange = { on -> onChange(draft.copy(naturalInStock = on), null) },
                )
            }
            errors.rowError?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            VariantStockSection(
                index = index,
                trackStock = draft.trackStock,
                stockCountText = draft.stockCountText,
                error = errors.stockCountError,
                enabled = enabled,
                onTrackStockChange = { track ->
                    // Ligar começa vazio para obrigar a dona a informar quantas ainda tem.
                    onChange(draft.copy(trackStock = track, stockCountText = "")) { it.copy(stockCountError = null) }
                },
                onCountTextChange = { text ->
                    onChange(draft.copy(stockCountText = text)) { it.copy(stockCountError = null) }
                },
            )

            ProductOptionSwitchRow(
                title = "Retornável (casco)",
                subtitle = "Cobra o casco se o cliente não devolver",
                checked = draft.hasReturnableDeposit,
                enabled = enabled,
                onCheckedChange = { hasDeposit ->
                    onChange(
                        draft.copy(
                            hasReturnableDeposit = hasDeposit,
                            depositPrice = if (hasDeposit) draft.depositPrice else "",
                        ),
                    ) { it.copy(depositPriceError = null) }
                },
            )
            if (draft.hasReturnableDeposit) {
                OutlinedTextField(
                    value = draft.depositPrice,
                    onValueChange = { value ->
                        onChange(draft.copy(depositPrice = value)) { it.copy(depositPriceError = null) }
                    },
                    label = { Text("Preço do casco") },
                    prefix = { Text("R$ ") },
                    placeholder = { Text("8,00") },
                    singleLine = true,
                    enabled = enabled,
                    isError = errors.depositPriceError != null,
                    supportingText = errors.depositPriceError?.let { message ->
                        {
                            Text(
                                text = message,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Preço do casco da embalagem ${index + 1}" },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (canRemove && !isNew) {
                    TextButton(
                        onClick = onRemove,
                        enabled = enabled,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Remover embalagem", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Button(
                    onClick = onDone,
                    enabled = enabled,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.heightIn(min = 52.dp),
                ) {
                    Text("Pronto", style = MaterialTheme.typography.titleMedium)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PackagingChip(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = if (selected) BarberColors.ChipSelected else MaterialTheme.colorScheme.surface,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .heightIn(min = 44.dp)
            .semantics { this.selected = selected },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * "Estoque acabando" de UMA embalagem: switch + contador (−, número, +). Sem conhecer o card, para o layout novo
 * poder reaproveitar. O estado vive no [ProductVariantDraft] (`trackStock`, `stockCountText`, `stockCountSeen`).
 */
@Composable
internal fun VariantStockSection(
    index: Int,
    trackStock: Boolean,
    stockCountText: String,
    error: String?,
    enabled: Boolean,
    onTrackStockChange: (Boolean) -> Unit,
    onCountTextChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(
                    value = trackStock,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onTrackStockChange,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Estoque acabando",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Avise quantas ainda tem",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = trackStock,
                enabled = enabled,
                onCheckedChange = null,
                colors = cardapioSwitchColors(),
            )
        }
        if (trackStock) {
            VariantStockCounterSection(
                index = index,
                stockCountText = stockCountText,
                error = error,
                enabled = enabled,
                onValueChange = onCountTextChange,
            )
        }
    }
}

@Composable
private fun VariantStockCounterSection(
    index: Int,
    stockCountText: String,
    error: String?,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    val trimmed = stockCountText.trim()
    val parsedCurrent = parseStockCountInput(stockCountText)
    val canDecrement = enabled && parsedCurrent != null && parsedCurrent > 0
    val canIncrement = enabled && (
        trimmed.isEmpty() || (parsedCurrent != null && parsedCurrent < ProductVariant.MAX_STOCK_COUNT)
    )
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val fieldBorderColor = when {
        error != null -> MaterialTheme.colorScheme.error
        focused -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Quantas ainda tem?",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StockStepperButton(
                    symbol = "−",
                    contentDescription = "Diminuir estoque da embalagem ${index + 1}",
                    enabled = canDecrement,
                    onClick = {
                        val next = ((parsedCurrent ?: 0) - 1).coerceAtLeast(0)
                        onValueChange(next.toString())
                    },
                )

                BasicTextField(
                    value = stockCountText,
                    // Só dígitos: o teclado numérico não impede colar letra, e o teto tem 5 dígitos.
                    onValueChange = { typed -> onValueChange(typed.filter(Char::isDigit).take(STOCK_COUNT_MAX_DIGITS)) },
                    enabled = enabled,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 24.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    interactionSource = interactionSource,
                    modifier = Modifier
                        .weight(1f)
                        .semantics {
                            contentDescription = "Quantas ainda tem da embalagem ${index + 1}"
                        },
                    decorationBox = { innerTextField ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(if (focused) 1.5.dp else 1.dp, fieldBorderColor),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (stockCountText.isEmpty()) {
                                    Text(
                                        text = "—",
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontSize = 24.sp,
                                            lineHeight = 30.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                        maxLines = 1,
                                    )
                                }
                                innerTextField()
                            }
                        }
                    },
                )

                StockStepperButton(
                    symbol = "+",
                    contentDescription = "Aumentar estoque da embalagem ${index + 1}",
                    enabled = canIncrement,
                    onClick = {
                        val next = ((parsedCurrent ?: 0) + 1).coerceAtMost(ProductVariant.MAX_STOCK_COUNT)
                        onValueChange(next.toString())
                    },
                )
            }

            error?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
            }

            Text(
                text = STOCK_HELP_TEXT,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StockStepperButton(
    symbol: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = if (enabled) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            1.dp,
            if (enabled) {
                MaterialTheme.colorScheme.outlineVariant
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            },
        ),
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .semantics { this.contentDescription = contentDescription },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = symbol,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                },
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
