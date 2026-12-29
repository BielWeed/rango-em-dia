package com.barberflow.app.adega.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.adega.domain.DUPLICATE_NEIGHBORHOOD_MESSAGE
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.hasActiveNeighborhoodWithSameName
import com.barberflow.app.mensagens.describePixKey
import com.barberflow.app.mensagens.erroDaChavePix
import com.barberflow.app.mensagens.normalizePixKey
import com.barberflow.app.messaging.safeTake
import com.barberflow.app.ui.FolhaSemVoltarProprio
import com.barberflow.app.ui.VoltarDaFolha
import com.barberflow.app.ui.rememberFechamentoDaFolha
import com.barberflow.app.ui.topoLivreDaFolha
import com.barberflow.app.ui.theme.BarberColors
import java.util.UUID

private const val INVALID_MONEY_MESSAGE = "Valor inválido. Ex.: 7,00"
private const val CITY_FEE_EXPLANATION =
    "Cobrada de quem mora fora dos bairros da lista. Deixe em branco para atender só os bairros da lista."
private val UNCHECKED_SWITCH_TRACK = Color(0xFFD6D0C6)

private data class WeekdayOption(
    val dayOfWeek: Int,
    val fullName: String,
    val shortLabel: String,
)

private val WEEKDAY_OPTIONS = listOf(
    WeekdayOption(1, "Segunda", "Seg"),
    WeekdayOption(2, "Terça", "Ter"),
    WeekdayOption(3, "Quarta", "Qua"),
    WeekdayOption(4, "Quinta", "Qui"),
    WeekdayOption(5, "Sexta", "Sex"),
    WeekdayOption(6, "Sábado", "Sáb"),
    WeekdayOption(7, "Domingo", "Dom"),
)

private fun weekdayLabel(dayOfWeek: Int): String =
    WEEKDAY_OPTIONS.firstOrNull { it.dayOfWeek == dayOfWeek }?.fullName ?: "Dia $dayOfWeek"

private class SheetSaveTracker(
    private val onArm: (String) -> Unit,
    private val onClear: () -> Unit,
) {
    fun arm(action: String = "save") = onArm(action)
    fun clear() = onClear()
}

/**
 * Acompanha uma gravação disparada por uma folha da aba Adega: após giro, fecha/conclui a folha quando
 * o banco gravou ou traz o erro/aviso interno para dentro da folha recriada.
 */
@Composable
private fun rememberSheetSaveTracker(
    busy: Boolean,
    onCommitted: (action: String, claimedNotice: String?) -> Unit,
    onFailed: (action: String, message: String) -> Unit,
    claimNoticeOnCommit: (action: String) -> Boolean = { false },
): SheetSaveTracker {
    val executionState = LocalOperationalExecutionState.current
    val executionFailureSeq = executionState?.failureSeq ?: 0
    val executionCommitSeq = executionState?.commitSeq ?: 0
    var pendingAction by rememberSaveable { mutableStateOf<String?>(null) }
    var failureSeqAtStart by rememberSaveable { mutableIntStateOf(0) }
    var commitSeqAtStart by rememberSaveable { mutableIntStateOf(0) }

    val currentOnCommitted by rememberUpdatedState(onCommitted)
    val currentOnFailed by rememberUpdatedState(onFailed)
    val currentClaimNotice by rememberUpdatedState(claimNoticeOnCommit)

    LaunchedEffect(executionState, busy, pendingAction, failureSeqAtStart, executionFailureSeq) {
        val action = pendingAction ?: return@LaunchedEffect
        if (executionState == null || busy) return@LaunchedEffect
        if (executionFailureSeq < failureSeqAtStart) {
            failureSeqAtStart = executionFailureSeq
        } else if (executionFailureSeq != failureSeqAtStart) {
            pendingAction = null
            executionState.claimFailure()?.let { currentOnFailed(action, it) }
        }
    }
    LaunchedEffect(executionState, busy, pendingAction, failureSeqAtStart, executionFailureSeq, commitSeqAtStart, executionCommitSeq) {
        val action = pendingAction ?: return@LaunchedEffect
        if (executionState == null || busy || executionFailureSeq != failureSeqAtStart) return@LaunchedEffect
        if (executionCommitSeq < commitSeqAtStart) {
            commitSeqAtStart = executionCommitSeq
        }
        if (executionCommitSeq != commitSeqAtStart) {
            pendingAction = null
            val notice = if (currentClaimNotice(action)) executionState.claimNotice() else null
            currentOnCommitted(action, notice)
        }
    }

    return remember(executionState) {
        SheetSaveTracker(
            onArm = { action ->
                failureSeqAtStart = executionState?.failureSeq ?: 0
                commitSeqAtStart = executionState?.commitSeq ?: 0
                pendingAction = action
            },
            onClear = { pendingAction = null },
        )
    }
}

@Composable
private fun sheetSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = BarberColors.Ok,
    checkedBorderColor = BarberColors.Ok,
    uncheckedThumbColor = Color.White,
    uncheckedTrackColor = UNCHECKED_SWITCH_TRACK,
    uncheckedBorderColor = UNCHECKED_SWITCH_TRACK,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsModalSheet(
    title: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    /** Formulário interno aberto: o voltar do celular retorna à lista em vez de fechar a folha. */
    passoAnterior: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val busyNow by rememberUpdatedState(busy)
    val executionState = LocalOperationalExecutionState.current
    val currentExecutionState by rememberUpdatedState(executionState)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> target != SheetValue.Hidden || !busyNow },
    )
    val fechamento = rememberFechamentoDaFolha(
        sheetState = sheetState,
        podeFechar = !busy,
        onFechar = { if (!busyNow) onDismiss() },
        podeFecharAoVivo = { !busyNow && currentExecutionState?.busy != true },
    )
    ModalBottomSheet(
        onDismissRequest = fechamento.aoDispensar,
        modifier = Modifier.topoLivreDaFolha(),
        sheetState = sheetState,
        properties = FolhaSemVoltarProprio,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        VoltarDaFolha(fechamento, passoAnterior = passoAnterior)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            content()
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SheetPrimaryButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        enabled = enabled,
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
    ) {
        Text(text = label, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SheetSecondaryButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(
        enabled = enabled,
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) {
        Text(text = label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun SheetErrorText(message: String?) {
    val text = message?.takeIf { it.isNotBlank() } ?: return
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
    )
}

@Composable
private fun SheetSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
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
            ),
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
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = sheetSwitchColors(),
        )
    }
}

@Composable
internal fun AdegaNeighborhoodsSheet(
    neighborhoods: List<Neighborhood>,
    busy: Boolean,
    onSaveNeighborhood: (
        neighborhood: Neighborhood,
        onError: (String) -> Unit,
        onSaved: () -> Unit,
    ) -> Unit,
    settings: StoreSettings,
    onSaveSettings: (
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        update: (StoreSettings) -> StoreSettings,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    // "Taxa para o resto da cidade": em branco = só os bairros da lista; 0,00 = entrega grátis para o resto.
    var cityFeeText by rememberSaveable {
        mutableStateOf(settings.cityDeliveryFeeCents?.let { AdegaMoney.inputText(it) }.orEmpty())
    }
    var cityFeeError by rememberSaveable { mutableStateOf<String?>(null) }
    var cityFeeSaved by rememberSaveable { mutableStateOf<String?>(null) }
    var citySheetError by rememberSaveable { mutableStateOf<String?>(null) }
    var editingOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingSortOrder by rememberSaveable { mutableIntStateOf(0) }
    var nameText by rememberSaveable { mutableStateOf("") }
    var feeText by rememberSaveable { mutableStateOf("0,00") }
    var active by rememberSaveable { mutableStateOf(true) }
    var nameError by rememberSaveable { mutableStateOf<String?>(null) }
    var feeError by rememberSaveable { mutableStateOf<String?>(null) }
    var sheetError by rememberSaveable { mutableStateOf<String?>(null) }
    val tracker = rememberSheetSaveTracker(
        busy = busy,
        onCommitted = { action, _ ->
            when (action) {
                "neighborhood" -> {
                    editingOpen = false
                    editingId = null
                    sheetError = null
                }
                // Girou no meio da gravação: a folha continua aberta e precisa dizer que gravou.
                "cityFee" -> cityFeeSaved =
                    if (cityFeeText.isBlank()) "Taxa do resto da cidade removida." else "Taxa do resto da cidade salva."
            }
        },
        onFailed = { action, message ->
            if (action == "cityFee") citySheetError = message else sheetError = message
        },
    )

    val sheetTitle = when {
        !editingOpen -> "Bairros e taxas"
        editingId == null -> "Novo bairro"
        else -> "Editar bairro"
    }

    val voltarParaBairros = {
        tracker.clear()
        editingOpen = false
        editingId = null
        nameError = null
        feeError = null
        sheetError = null
    }

    SettingsModalSheet(
        title = sheetTitle,
        busy = busy,
        onDismiss = onDismiss,
        passoAnterior = if (editingOpen) voltarParaBairros else null,
    ) {
        if (!editingOpen) {
            Text(
                text = "Defina a taxa de cada bairro.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                enabled = !busy,
                onClick = {
                    editingId = null
                    editingSortOrder = (neighborhoods.maxOfOrNull { it.sortOrder } ?: 0) + 1
                    nameText = ""
                    feeText = "0,00"
                    active = true
                    nameError = null
                    feeError = null
                    sheetError = null
                    editingOpen = true
                },
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(text = "+ Bairro", style = MaterialTheme.typography.labelLarge)
            }

            if (neighborhoods.isEmpty()) {
                Text(
                    text = "Nenhum bairro cadastrado ainda.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        neighborhoods.forEachIndexed { index, item ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                )
                            }
                            val feeLabel = if (item.deliveryFeeCents == 0L) {
                                "Grátis"
                            } else {
                                AdegaMoney.format(item.deliveryFeeCents)
                            }
                            val subtitle = if (item.active) feeLabel else "Não atendido · $feeLabel"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clickable(enabled = !busy, role = Role.Button) {
                                        editingId = item.id
                                        editingSortOrder = item.sortOrder
                                        nameText = item.name
                                        feeText = AdegaMoney.inputText(item.deliveryFeeCents)
                                        active = item.active
                                        nameError = null
                                        feeError = null
                                        sheetError = null
                                        editingOpen = true
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (item.active) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = cityFeeText,
                onValueChange = {
                    tracker.clear()
                    cityFeeText = it
                    cityFeeSaved = null
                    cityFeeError = null
                    citySheetError = null
                },
                label = { Text("Taxa para o resto da cidade") },
                prefix = { Text("R$ ") },
                placeholder = { Text("Em branco = só os bairros da lista") },
                singleLine = true,
                enabled = !busy,
                isError = cityFeeError != null,
                supportingText = {
                    Text(
                        text = cityFeeError ?: cityFeeSaved ?: CITY_FEE_EXPLANATION,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            SheetErrorText(citySheetError)

            OutlinedButton(
                enabled = !busy,
                onClick = {
                    val trimmed = cityFeeText.trim()
                    // Em branco tira a taxa (null); "0,00" é entrega grátis (0) e não se confunde com o em branco.
                    val parsed = if (trimmed.isEmpty()) null else AdegaMoney.parseBrlCents(trimmed)
                    if (trimmed.isNotEmpty() && parsed == null) {
                        cityFeeError = INVALID_MONEY_MESSAGE
                        citySheetError = null
                    } else {
                        cityFeeError = null
                        citySheetError = null
                        val salvo = if (parsed == null) "Taxa do resto da cidade removida." else "Taxa do resto da cidade salva."
                        tracker.arm("cityFee")
                        onSaveSettings(
                            salvo,
                            {
                                tracker.clear()
                                citySheetError = it
                            },
                            {
                                tracker.clear()
                                cityFeeSaved = salvo // a folha fica aberta e cobre o aviso de fora
                            },
                        ) { current -> current.copy(cityDeliveryFeeCents = parsed) }
                    }
                },
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(text = "Salvar taxa", style = MaterialTheme.typography.labelLarge)
            }

            SheetSecondaryButton(label = "Fechar", enabled = !busy, onClick = onDismiss)
        } else {
            OutlinedTextField(
                value = nameText,
                onValueChange = {
                    tracker.clear()
                    nameText = it
                    nameError = null
                    sheetError = null
                },
                label = { Text("Nome do bairro") },
                placeholder = { Text("Ex.: Jardim América") },
                singleLine = true,
                enabled = !busy,
                isError = nameError != null,
                supportingText = nameError?.let { msg ->
                    {
                        Text(
                            text = msg,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = feeText,
                onValueChange = {
                    tracker.clear()
                    feeText = it
                    feeError = null
                    sheetError = null
                },
                label = { Text("Taxa de entrega") },
                prefix = { Text("R$ ") },
                placeholder = { Text("7,00") },
                singleLine = true,
                enabled = !busy,
                isError = feeError != null,
                supportingText = feeError?.let { msg ->
                    {
                        Text(
                            text = msg,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            SheetSwitchRow(
                title = "Atende este bairro",
                subtitle = if (active) {
                    "O robô oferece entrega para este bairro."
                } else {
                    "Pausado: o robô não oferece este bairro."
                },
                checked = active,
                enabled = !busy,
                onCheckedChange = {
                    active = it
                    nameError = null
                    sheetError = null
                },
            )

            SheetErrorText(sheetError)

            SheetPrimaryButton(
                label = "Salvar",
                enabled = !busy,
                onClick = {
                    val trimmedName = nameText.trim()
                    val parsedFee = AdegaMoney.parseBrlCents(feeText)
                    val nextNameError = when {
                        trimmedName.isEmpty() -> "Informe o nome do bairro."
                        trimmedName.length > 60 -> "Use no máximo 60 caracteres."
                        active && hasActiveNeighborhoodWithSameName(neighborhoods, trimmedName, excludeId = editingId) -> DUPLICATE_NEIGHBORHOOD_MESSAGE
                        else -> null
                    }
                    val nextFeeError = if (parsedFee == null) INVALID_MONEY_MESSAGE else null
                    nameError = nextNameError
                    feeError = nextFeeError
                    sheetError = null
                    if (nextNameError == null && nextFeeError == null && parsedFee != null) {
                        val neighborhood = try {
                            Neighborhood(
                                id = editingId ?: UUID.randomUUID().toString(),
                                name = trimmedName,
                                deliveryFeeCents = parsedFee,
                                sortOrder = editingSortOrder,
                                active = active,
                            )
                        } catch (_: IllegalArgumentException) {
                            sheetError = "Confira o nome e a taxa do bairro."
                            null
                        }
                        if (neighborhood != null) {
                            tracker.arm("neighborhood")
                            onSaveNeighborhood(
                                neighborhood,
                                {
                                    tracker.clear()
                                    sheetError = it
                                },
                                {
                                    tracker.clear()
                                    editingOpen = false
                                    editingId = null
                                    sheetError = null
                                },
                            )
                        }
                    }
                },
            )

            SheetSecondaryButton(
                label = "Voltar",
                enabled = !busy,
                onClick = voltarParaBairros,
            )
        }
    }
}

@Composable
internal fun AdegaMinOrderSheet(
    settings: StoreSettings,
    busy: Boolean,
    onSaveSettings: (
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        update: (StoreSettings) -> StoreSettings,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var amountText by rememberSaveable {
        mutableStateOf(AdegaMoney.inputText(settings.minOrderCents))
    }
    var amountError by rememberSaveable { mutableStateOf<String?>(null) }
    var sheetError by rememberSaveable { mutableStateOf<String?>(null) }
    val tracker = rememberSheetSaveTracker(
        busy = busy,
        onCommitted = { _, _ -> onDismiss() },
        onFailed = { _, message -> sheetError = message },
    )

    SettingsModalSheet(title = "Pedido mínimo", busy = busy, onDismiss = onDismiss) {
        Text(
            text = "Valor mínimo dos itens para entregar. Quem retira na casa não tem mínimo. Use 0,00 para não exigir.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = amountText,
            onValueChange = {
                tracker.clear()
                amountText = it
                amountError = null
                sheetError = null
            },
            label = { Text("Valor mínimo") },
            prefix = { Text("R$ ") },
            placeholder = { Text("30,00") },
            singleLine = true,
            enabled = !busy,
            isError = amountError != null,
            supportingText = amountError?.let { msg ->
                {
                    Text(
                        text = msg,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        SheetErrorText(sheetError)

        SheetPrimaryButton(
            label = "Salvar",
            enabled = !busy,
            onClick = {
                val parsed = AdegaMoney.parseBrlCents(amountText)
                if (parsed == null) {
                    amountError = INVALID_MONEY_MESSAGE
                    sheetError = null
                } else {
                    amountError = null
                    sheetError = null
                    tracker.arm()
                    onSaveSettings(
                        "Pedido mínimo salvo.",
                        {
                            tracker.clear()
                            sheetError = it
                        },
                        {
                            tracker.clear()
                            onDismiss()
                        },
                    ) { current -> current.copy(minOrderCents = parsed) }
                }
            },
        )

        SheetSecondaryButton(label = "Cancelar", enabled = !busy, onClick = onDismiss)
    }
}

@Composable
internal fun AdegaDeliveryTimeSheet(
    settings: StoreSettings,
    busy: Boolean,
    onSaveSettings: (
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        update: (StoreSettings) -> StoreSettings,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var minText by rememberSaveable { mutableStateOf(settings.estimatedDeliveryMinMinutes.toString()) }
    var maxText by rememberSaveable { mutableStateOf(settings.estimatedDeliveryMaxMinutes.toString()) }
    var minError by rememberSaveable { mutableStateOf<String?>(null) }
    var maxError by rememberSaveable { mutableStateOf<String?>(null) }
    var sheetError by rememberSaveable { mutableStateOf<String?>(null) }
    val tracker = rememberSheetSaveTracker(
        busy = busy,
        onCommitted = { _, _ -> onDismiss() },
        onFailed = { _, message -> sheetError = message },
    )

    SettingsModalSheet(title = "Tempo de entrega", busy = busy, onDismiss = onDismiss) {
        Text(
            text = "Prazo médio informado ao cliente em minutos (entre 1 e 600).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = minText,
            onValueChange = {
                tracker.clear()
                minText = it
                minError = null
                sheetError = null
            },
            label = { Text("Mínimo (minutos)") },
            placeholder = { Text("30") },
            singleLine = true,
            enabled = !busy,
            isError = minError != null,
            supportingText = minError?.let { msg ->
                {
                    Text(
                        text = msg,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = maxText,
            onValueChange = {
                tracker.clear()
                maxText = it
                maxError = null
                sheetError = null
            },
            label = { Text("Máximo (minutos)") },
            placeholder = { Text("45") },
            singleLine = true,
            enabled = !busy,
            isError = maxError != null,
            supportingText = maxError?.let { msg ->
                {
                    Text(
                        text = msg,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        SheetErrorText(sheetError)

        SheetPrimaryButton(
            label = "Salvar",
            enabled = !busy,
            onClick = {
                val min = minText.trim().toIntOrNull()
                val max = maxText.trim().toIntOrNull()
                val nextMinError = if (min == null || min !in 1..600) {
                    "Informe um número entre 1 e 600."
                } else {
                    null
                }
                val nextMaxError = when {
                    max == null || max !in 1..600 -> "Informe um número entre 1 e 600."
                    min != null && max < min -> "O máximo precisa ser maior ou igual ao mínimo."
                    else -> null
                }
                minError = nextMinError
                maxError = nextMaxError
                sheetError = null
                if (nextMinError == null && nextMaxError == null && min != null && max != null) {
                    tracker.arm()
                    onSaveSettings(
                        "Tempo de entrega salvo.",
                        {
                            tracker.clear()
                            sheetError = it
                        },
                        {
                            tracker.clear()
                            onDismiss()
                        },
                    ) { current ->
                        current.copy(
                            estimatedDeliveryMinMinutes = min,
                            estimatedDeliveryMaxMinutes = max,
                        )
                    }
                }
            },
        )

        SheetSecondaryButton(label = "Cancelar", enabled = !busy, onClick = onDismiss)
    }
}

@Composable
internal fun AdegaPixSheet(
    settings: StoreSettings,
    activateOnSave: Boolean,
    busy: Boolean,
    onSaveSettings: (
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        update: (StoreSettings) -> StoreSettings,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var keyText by rememberSaveable { mutableStateOf(settings.pixKey) }
    var holderText by rememberSaveable { mutableStateOf(settings.pixHolderName) }
    var keyError by rememberSaveable { mutableStateOf<String?>(null) }
    var holderError by rememberSaveable { mutableStateOf<String?>(null) }
    var sheetError by rememberSaveable { mutableStateOf<String?>(null) }
    val tracker = rememberSheetSaveTracker(
        busy = busy,
        onCommitted = { _, _ -> onDismiss() },
        onFailed = { _, message -> sheetError = message },
    )

    val trimmedPreview = keyText.trim()
    val resolvedPreview: String? = when {
        keyText.any { it == '\n' || it == '\r' } -> null
        trimmedPreview.isEmpty() -> null
        trimmedPreview == settings.pixKey && settings.pixKey.isNotEmpty() -> trimmedPreview
        else -> normalizePixKey(trimmedPreview)
    }

    SettingsModalSheet(title = "Pix com a chave da casa", busy = busy, onDismiss = onDismiss) {
        Text(
            text = "O robô envia esta chave quando o cliente escolhe Pix. Deixe vazio para remover.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = keyText,
            onValueChange = {
                tracker.clear()
                keyText = it
                keyError = null
                sheetError = null
            },
            label = { Text("Chave Pix") },
            placeholder = { Text("CPF, CNPJ, celular, e-mail ou aleatória") },
            singleLine = true,
            enabled = !busy,
            isError = keyError != null,
            supportingText = {
                val msg = keyError
                if (msg != null) {
                    Text(
                        text = msg,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                } else if (resolvedPreview != null) {
                    Text("${describePixKey(resolvedPreview)}: $resolvedPreview")
                } else {
                    Text("Digite o CPF com pontos, o CNPJ, o celular com DDD entre parênteses, o e-mail ou a chave aleatória.")
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = holderText,
            onValueChange = {
                tracker.clear()
                holderText = it
                holderError = null
                sheetError = null
            },
            label = { Text("Nome do titular") },
            placeholder = { Text("Ex.: José da Silva") },
            singleLine = true,
            enabled = !busy,
            isError = holderError != null,
            supportingText = {
                val msg = holderError
                if (msg != null) Text(text = msg, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                else Text("O nome que aparece no banco quando o cliente paga.")
            },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        SheetErrorText(sheetError)

        SheetPrimaryButton(
            label = "Salvar",
            enabled = !busy,
            onClick = {
                val trimmedKey = keyText.trim()
                val trimmedHolder = holderText.trim()
                val nextHolderError = when {
                    holderText.any { it == '\n' || it == '\r' } -> "O nome do titular não pode ter quebra de linha."
                    trimmedHolder.length > 60 -> "Use no máximo 60 caracteres."
                    else -> null
                }
                val normalizedKey: String? = when {
                    keyText.any { it == '\n' || it == '\r' } -> null
                    trimmedKey.isEmpty() -> ""
                    trimmedKey == settings.pixKey && settings.pixKey.isNotEmpty() -> trimmedKey
                    else -> normalizePixKey(trimmedKey)
                }
                val nextKeyError = if (normalizedKey == null) erroDaChavePix(trimmedKey) else null
                keyError = nextKeyError
                holderError = nextHolderError
                sheetError = null

                if (nextKeyError == null && nextHolderError == null && normalizedKey != null) {
                    val successMessage = if (normalizedKey.isEmpty()) "Chave Pix removida." else "Pix salvo."
                    tracker.arm()
                    onSaveSettings(
                        successMessage,
                        {
                            tracker.clear()
                            sheetError = it
                        },
                        {
                            tracker.clear()
                            onDismiss()
                        },
                    ) { current ->
                        val nextAcceptPix = when {
                            normalizedKey.isEmpty() -> false
                            activateOnSave || current.pixKey.isBlank() -> true
                            else -> current.acceptPix
                        }
                        current.copy(
                            acceptPix = nextAcceptPix,
                            pixKey = normalizedKey,
                            pixHolderName = trimmedHolder,
                        )
                    }
                }
            },
        )

        SheetSecondaryButton(label = "Cancelar", enabled = !busy, onClick = onDismiss)
    }
}

@Composable
internal fun AdegaStoreHoursSheet(
    settings: StoreSettings,
    hours: List<StoreHours>,
    busy: Boolean,
    onToggleUseSchedule: (
        useSchedule: Boolean,
        onError: (String) -> Unit,
        onNotice: (String) -> Unit,
    ) -> Unit,
    onSaveShift: (
        shift: StoreHours,
        onError: (String) -> Unit,
        onSaved: () -> Unit,
    ) -> Unit,
    onDeleteShift: (
        id: String,
        onError: (String) -> Unit,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var editingOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedDay by rememberSaveable { mutableIntStateOf(1) }
    var openMinute by rememberSaveable { mutableStateOf<Int?>(null) }
    var closeMinute by rememberSaveable { mutableStateOf<Int?>(null) }
    var activeTile by rememberSaveable { mutableIntStateOf(0) }
    var sheetError by rememberSaveable { mutableStateOf<String?>(null) }
    var sheetNotice by rememberSaveable { mutableStateOf<String?>(null) }
    val tracker = rememberSheetSaveTracker(
        busy = busy,
        claimNoticeOnCommit = { it == "toggle" },
        onCommitted = { action, claimedNotice ->
            when (action) {
                "shift" -> {
                    editingOpen = false
                    editingId = null
                    activeTile = 0
                    sheetError = null
                }
                "toggle" -> if (claimedNotice != null) sheetNotice = claimedNotice
            }
        },
        onFailed = { _, message -> sheetError = message },
    )

    val sheetTitle = when {
        !editingOpen -> "Horário de funcionamento"
        editingId == null -> "Novo turno"
        else -> "Editar turno"
    }

    val voltarParaTurnos = {
        tracker.clear()
        editingOpen = false
        editingId = null
        activeTile = 0
        sheetError = null
    }

    SettingsModalSheet(
        title = sheetTitle,
        busy = busy,
        onDismiss = onDismiss,
        passoAnterior = if (editingOpen) voltarParaTurnos else null,
    ) {
        if (!editingOpen) {
            SheetSwitchRow(
                title = "Seguir horário",
                subtitle = if (settings.useSchedule) {
                    "Fora dos turnos cadastrados o robô avisa que a casa está fechada."
                } else {
                    "Desligado: você abre e fecha a casa manualmente."
                },
                checked = settings.useSchedule,
                enabled = !busy,
                onCheckedChange = { checked ->
                    sheetError = null
                    sheetNotice = null
                    tracker.arm("toggle")
                    onToggleUseSchedule(
                        checked,
                        {
                            tracker.clear()
                            sheetError = it
                        },
                        {
                            tracker.clear()
                            sheetNotice = it
                        },
                    )
                },
            )

            OutlinedButton(
                enabled = !busy,
                onClick = {
                    editingId = null
                    selectedDay = 1
                    openMinute = null
                    closeMinute = null
                    activeTile = 0
                    sheetError = null
                    sheetNotice = null
                    editingOpen = true
                },
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(text = "+ Turno", style = MaterialTheme.typography.labelLarge)
            }

            if (hours.isEmpty()) {
                Text(
                    text = if (settings.useSchedule) NO_SHIFTS_WARNING else "Nenhum turno cadastrado ainda.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (settings.useSchedule) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        hours.forEachIndexed { index, shift ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                )
                            }
                            val rangeText = "${formatClockMinute(shift.openMinute)} às ${formatClockMinute(shift.closeMinute)}" +
                                if (shift.crossesMidnight) " · vira a meia-noite" else ""
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable(enabled = !busy, role = Role.Button) {
                                            editingId = shift.id
                                            selectedDay = shift.dayOfWeek
                                            openMinute = shift.openMinute
                                            closeMinute = shift.closeMinute
                                            activeTile = 0
                                            sheetError = null
                                            sheetNotice = null
                                            editingOpen = true
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = weekdayLabel(shift.dayOfWeek),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = rangeText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        sheetError = null
                                        sheetNotice = null
                                        tracker.arm("delete")
                                        onDeleteShift(shift.id) {
                                            tracker.clear()
                                            sheetError = it
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(
                                        text = "Remover",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            SheetErrorText(sheetError)
            sheetNotice?.takeIf { it.isNotBlank() }?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }

            SheetSecondaryButton(label = "Fechar", enabled = !busy, onClick = onDismiss)
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Dia",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WEEKDAY_OPTIONS.forEach { option ->
                        val selected = selectedDay == option.dayOfWeek
                        // A célula inteira (>= 44dp em celular de 360dp) é o alvo de toque; o círculo visível fica 4dp menor.
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(CircleShape)
                                .semantics { contentDescription = option.fullName }
                                .selectable(
                                    selected = selected,
                                    enabled = !busy,
                                    role = Role.RadioButton,
                                    onClick = {
                                        selectedDay = option.dayOfWeek
                                        sheetError = null
                                    },
                                ),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (selected) BarberColors.ChipSelected else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) BarberColors.ChipSelected else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(2.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = option.shortLabel,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            letterSpacing = 0.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val currentOpen = openMinute
            val currentClose = closeMinute
            val closeHint = if (currentOpen != null && currentClose != null && currentClose < currentOpen) {
                "dia seguinte"
            } else {
                null
            }

            ClockTilePair(
                firstLabel = "ABRE",
                firstMinute = currentOpen,
                secondLabel = "FECHA",
                secondMinute = currentClose,
                secondHint = closeHint,
                activeIndex = activeTile,
                enabled = !busy,
                onSelectTile = { index ->
                    activeTile = index
                    sheetError = null
                },
            )

            ClockPicker(
                title = if (activeTile == 0) "Hora de abrir" else "Hora de fechar",
                selectedMinute = if (activeTile == 0) currentOpen else currentClose,
                enabled = !busy,
                onChange = { nextMinute ->
                    sheetError = null
                    if (activeTile == 0) {
                        // Só avança automaticamente ao definir a hora de abrir de um turno novo ainda sem fechamento.
                        val advanceToClose = editingId == null && openMinute == null && closeMinute == null
                        openMinute = nextMinute
                        if (advanceToClose) {
                            activeTile = 1
                        }
                    } else {
                        closeMinute = nextMinute
                    }
                },
            )

            SheetErrorText(sheetError)

            SheetPrimaryButton(
                label = "Salvar",
                enabled = !busy,
                onClick = {
                    val open = openMinute
                    val close = closeMinute
                    when {
                        open == null || close == null -> {
                            sheetError = "Escolha o horário de abrir e o de fechar."
                        }
                        open == close -> {
                            sheetError = "Abertura e fechamento não podem ser iguais."
                        }
                        else -> {
                            sheetError = null
                            val shift = try {
                                StoreHours(
                                    id = editingId ?: UUID.randomUUID().toString(),
                                    dayOfWeek = selectedDay,
                                    openMinute = open,
                                    closeMinute = close,
                                )
                            } catch (_: IllegalArgumentException) {
                                sheetError = "Confira o dia e os horários do turno."
                                null
                            }
                            if (shift != null) {
                                tracker.arm("shift")
                                onSaveShift(
                                    shift,
                                    {
                                        tracker.clear()
                                        sheetError = it
                                    },
                                    {
                                        tracker.clear()
                                        editingOpen = false
                                        editingId = null
                                        activeTile = 0
                                        sheetError = null
                                    },
                                )
                            }
                        }
                    }
                },
            )

            SheetSecondaryButton(
                label = "Voltar",
                enabled = !busy,
                onClick = voltarParaTurnos,
            )
        }
    }
}

@Composable
internal fun AdegaAlcoholCutoffSheet(
    settings: StoreSettings,
    busy: Boolean,
    onSaveSettings: (
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        update: (StoreSettings) -> StoreSettings,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    // Em StoreSettings, álcool é permitido de alcoholStartMinute até alcoholEndMinute;
    // portanto o corte (parar de vender) começa em alcoholEndMinute e termina em alcoholStartMinute.
    var enabled by rememberSaveable { mutableStateOf(settings.alcoholCutoffEnabled) }
    var stopMinute by rememberSaveable { mutableIntStateOf(settings.alcoholEndMinute) }
    var resumeMinute by rememberSaveable { mutableIntStateOf(settings.alcoholStartMinute) }
    var activeTile by rememberSaveable { mutableIntStateOf(0) }
    var sheetError by rememberSaveable { mutableStateOf<String?>(null) }
    val tracker = rememberSheetSaveTracker(
        busy = busy,
        onCommitted = { _, _ -> onDismiss() },
        onFailed = { _, message -> sheetError = message },
    )

    val pickerEnabled = !busy && enabled
    val resumeHint = if (resumeMinute < stopMinute) "dia seguinte" else null

    SettingsModalSheet(title = "Parar álcool a partir de", busy = busy, onDismiss = onDismiss) {
        SheetSwitchRow(
            title = "Parar venda de álcool neste horário",
            subtitle = "Durante o corte, o robô continua vendendo itens sem álcool.",
            checked = enabled,
            enabled = !busy,
            onCheckedChange = {
                enabled = it
                sheetError = null
            },
        )

        ClockTilePair(
            firstLabel = "PARA ÀS",
            firstMinute = stopMinute,
            secondLabel = "VOLTA ÀS",
            secondMinute = resumeMinute,
            secondHint = resumeHint,
            activeIndex = activeTile,
            enabled = pickerEnabled,
            onSelectTile = { index ->
                activeTile = index
                sheetError = null
            },
        )

        ClockPicker(
            title = if (activeTile == 0) "Hora de parar" else "Hora de voltar",
            selectedMinute = if (activeTile == 0) stopMinute else resumeMinute,
            enabled = pickerEnabled,
            onChange = { nextMinute ->
                sheetError = null
                if (activeTile == 0) {
                    stopMinute = nextMinute
                } else {
                    resumeMinute = nextMinute
                }
            },
        )

        SheetErrorText(sheetError)

        SheetPrimaryButton(
            label = "Salvar",
            enabled = !busy,
            onClick = {
                if (!enabled) {
                    sheetError = null
                    tracker.arm()
                    onSaveSettings(
                        "Corte de álcool salvo.",
                        {
                            tracker.clear()
                            sheetError = it
                        },
                        {
                            tracker.clear()
                            onDismiss()
                        },
                    ) { current ->
                        if (stopMinute != resumeMinute) {
                            current.copy(
                                alcoholCutoffEnabled = false,
                                alcoholStartMinute = resumeMinute,
                                alcoholEndMinute = stopMinute,
                            )
                        } else {
                            current.copy(alcoholCutoffEnabled = false)
                        }
                    }
                } else if (stopMinute == resumeMinute) {
                    sheetError = "Os dois horários não podem ser iguais."
                } else {
                    sheetError = null
                    tracker.arm()
                    onSaveSettings(
                        "Corte de álcool salvo.",
                        {
                            tracker.clear()
                            sheetError = it
                        },
                        {
                            tracker.clear()
                            onDismiss()
                        },
                    ) { current ->
                        current.copy(
                            alcoholCutoffEnabled = true,
                            alcoholStartMinute = resumeMinute,
                            alcoholEndMinute = stopMinute,
                        )
                    }
                }
            },
        )

        SheetSecondaryButton(label = "Cancelar", enabled = !busy, onClick = onDismiss)
    }
}

@Composable
internal fun AdegaStoreNameSheet(
    settings: StoreSettings,
    busy: Boolean,
    onSaveSettings: (
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        update: (StoreSettings) -> StoreSettings,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var nameText by rememberSaveable { mutableStateOf(settings.storeName) }
    var nameError by rememberSaveable { mutableStateOf<String?>(null) }
    var sheetError by rememberSaveable { mutableStateOf<String?>(null) }
    val tracker = rememberSheetSaveTracker(
        busy = busy,
        onCommitted = { _, _ -> onDismiss() },
        onFailed = { _, message -> sheetError = message },
    )

    SettingsModalSheet(title = "Nome da casa", busy = busy, onDismiss = onDismiss) {
        Text(
            text = "Aparece no topo da tela e nas mensagens do robô.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = nameText,
            onValueChange = {
                tracker.clear()
                nameText = it
                nameError = null
                sheetError = null
            },
            label = { Text("Nome da casa") },
            placeholder = { Text("Ex.: Cantina da Vila") },
            singleLine = true,
            enabled = !busy,
            isError = nameError != null,
            supportingText = nameError?.let { msg ->
                {
                    Text(
                        text = msg,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        SheetErrorText(sheetError)

        SheetPrimaryButton(
            label = "Salvar",
            enabled = !busy,
            onClick = {
                val trimmed = nameText.trim()
                if (trimmed.isEmpty()) {
                    nameError = "Coloque o nome da casa. Sem ele o robô não responde."
                    sheetError = null
                } else if (trimmed.length > 60) {
                    nameError = "Use no máximo 60 caracteres."
                    sheetError = null
                } else {
                    nameError = null
                    sheetError = null
                    tracker.arm()
                    onSaveSettings(
                        "Nome da casa salvo.",
                        {
                            tracker.clear()
                            sheetError = it
                        },
                        {
                            tracker.clear()
                            onDismiss()
                        },
                    ) { current -> current.copy(storeName = trimmed) }
                }
            },
        )

        SheetSecondaryButton(label = "Cancelar", enabled = !busy, onClick = onDismiss)
    }
}

@Composable
internal fun AdegaPickupTimeSheet(
    minMinutes: Int,
    maxMinutes: Int,
    busy: Boolean,
    onSaveCasa: (
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        update: (RestauranteEntity) -> RestauranteEntity,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var minText by rememberSaveable { mutableStateOf(minMinutes.toString()) }
    var maxText by rememberSaveable { mutableStateOf(maxMinutes.toString()) }
    var minError by rememberSaveable { mutableStateOf<String?>(null) }
    var maxError by rememberSaveable { mutableStateOf<String?>(null) }
    var sheetError by rememberSaveable { mutableStateOf<String?>(null) }
    val tracker = rememberSheetSaveTracker(
        busy = busy,
        onCommitted = { _, _ -> onDismiss() },
        onFailed = { _, message -> sheetError = message },
    )

    SettingsModalSheet(title = "Tempo de retirada", busy = busy, onDismiss = onDismiss) {
        Text(
            text = "Prazo médio informado ao cliente para retirar na casa em minutos (entre 1 e 600).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = minText,
            onValueChange = {
                tracker.clear()
                minText = it
                minError = null
                sheetError = null
            },
            label = { Text("Mínimo (minutos)") },
            placeholder = { Text("20") },
            singleLine = true,
            enabled = !busy,
            isError = minError != null,
            supportingText = minError?.let { msg ->
                {
                    Text(
                        text = msg,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = maxText,
            onValueChange = {
                tracker.clear()
                maxText = it
                maxError = null
                sheetError = null
            },
            label = { Text("Máximo (minutos)") },
            placeholder = { Text("30") },
            singleLine = true,
            enabled = !busy,
            isError = maxError != null,
            supportingText = maxError?.let { msg ->
                {
                    Text(
                        text = msg,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        SheetErrorText(sheetError)

        SheetPrimaryButton(
            label = "Salvar",
            enabled = !busy,
            onClick = {
                val min = minText.trim().toIntOrNull()
                val max = maxText.trim().toIntOrNull()
                val nextMinError = if (min == null || min !in 1..600) {
                    "Informe um número entre 1 e 600."
                } else {
                    null
                }
                val nextMaxError = when {
                    max == null || max !in 1..600 -> "Informe um número entre 1 e 600."
                    min != null && max < min -> "O máximo precisa ser maior ou igual ao mínimo."
                    else -> null
                }
                minError = nextMinError
                maxError = nextMaxError
                sheetError = null
                if (nextMinError == null && nextMaxError == null && min != null && max != null) {
                    tracker.arm()
                    onSaveCasa(
                        "Tempo de retirada salvo.",
                        {
                            tracker.clear()
                            sheetError = it
                        },
                        {
                            tracker.clear()
                            onDismiss()
                        },
                    ) { current ->
                        current.copy(
                            retiradaMinMinutes = min,
                            retiradaMaxMinutes = max,
                        )
                    }
                }
            },
        )

        SheetSecondaryButton(label = "Cancelar", enabled = !busy, onClick = onDismiss)
    }
}

/** Guardado o telefone, "Aceitar e mandar" abre direto a conversa da cozinha. Em branco, a casa escolhe a cada pedido (grupo, por exemplo). */
@Composable
internal fun AdegaKitchenPhoneSheet(
    telefone: String,
    busy: Boolean,
    onSaveCasa: (
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        update: (RestauranteEntity) -> RestauranteEntity,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var escrito by rememberSaveable { mutableStateOf(telefone) }
    var erro by rememberSaveable { mutableStateOf<String?>(null) }
    val tracker = rememberSheetSaveTracker(
        busy = busy,
        onCommitted = { _, _ -> onDismiss() },
        onFailed = { _, message -> erro = message },
    )

    SettingsModalSheet(title = "WhatsApp da cozinha", busy = busy, onDismiss = onDismiss) {
        Text(
            text = "Ao aceitar, o WhatsApp abre direto na conversa da cozinha. Para mandar a um grupo, deixe em branco e escolha a cada pedido.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = escrito,
            onValueChange = { tracker.clear(); escrito = safeTake(it, 40); erro = null },
            label = { Text("Telefone com DDD") },
            placeholder = { Text("Ex.: 34 99999-0000") },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "O robô não responde este número. Se mesmo assim ele responder à cozinha, bloqueie o contato em Clientes.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SheetErrorText(erro)
        SheetPrimaryButton(
            label = "Salvar",
            enabled = !busy,
            onClick = {
                val novo = escrito.trim()
                if (novo.isNotEmpty() && OrderMessages.waMeDigits(novo) == null) {
                    erro = "Escreva o telefone com DDD, sem o zero na frente."
                } else {
                    erro = null
                    tracker.arm()
                    onSaveCasa(
                        if (novo.isEmpty()) "A casa escolhe para quem mandar a cada pedido." else "WhatsApp da cozinha salvo.",
                        {
                            tracker.clear()
                            erro = it
                        },
                        {
                            tracker.clear()
                            onDismiss()
                        },
                    ) { it.copy(telefoneDaCozinha = novo) }
                }
            },
        )
        SheetSecondaryButton(label = "Cancelar", enabled = !busy, onClick = onDismiss)
    }
}

@Composable
internal fun AdegaHouseAddressSheet(
    address: String,
    activateOnSave: Boolean = false,
    busy: Boolean,
    onSaveCasa: (
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        update: (RestauranteEntity) -> RestauranteEntity,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var addressText by rememberSaveable { mutableStateOf(address) }
    var addressError by rememberSaveable { mutableStateOf<String?>(null) }
    var sheetError by rememberSaveable { mutableStateOf<String?>(null) }
    val tracker = rememberSheetSaveTracker(
        busy = busy,
        onCommitted = { _, _ -> onDismiss() },
        onFailed = { _, message -> sheetError = message },
    )

    SettingsModalSheet(title = "Endereço da casa", busy = busy, onDismiss = onDismiss) {
        Text(
            text = "O robô manda este endereço para quem escolher retirar na casa.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = addressText,
            onValueChange = {
                tracker.clear()
                addressText = it.replace('\r', ' ').replace('\n', ' ')
                addressError = null
                sheetError = null
            },
            label = { Text("Endereço da casa") },
            placeholder = { Text("Ex.: Rua do Mercado, 120, Centro") },
            singleLine = false,
            maxLines = 4,
            enabled = !busy,
            isError = addressError != null,
            supportingText = addressError?.let { msg ->
                {
                    Text(
                        text = msg,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        SheetErrorText(sheetError)

        SheetPrimaryButton(
            label = "Salvar",
            enabled = !busy,
            onClick = {
                val trimmed = addressText.trim()
                if (activateOnSave && trimmed.isEmpty()) {
                    addressError = "Escreva o endereço para ligar a retirada."
                    sheetError = null
                } else if (trimmed.length > 200) {
                    addressError = "Use no máximo 200 caracteres."
                    sheetError = null
                } else {
                    addressError = null
                    sheetError = null
                    tracker.arm()
                    val successMessage = when {
                        activateOnSave -> "Endereço salvo. Retirada na casa ativada."
                        trimmed.isEmpty() -> "Endereço da casa removido."
                        else -> "Endereço da casa salvo."
                    }
                    onSaveCasa(
                        successMessage,
                        {
                            tracker.clear()
                            sheetError = it
                        },
                        {
                            tracker.clear()
                            onDismiss()
                        },
                    ) { current ->
                        current.copy(
                            enderecoDaCasa = trimmed,
                            retiradaAtiva = if (activateOnSave) true else current.retiradaAtiva,
                        )
                    }
                }
            },
        )

        SheetSecondaryButton(label = "Cancelar", enabled = !busy, onClick = onDismiss)
    }
}
