package com.barberflow.app.adega.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.room.withTransaction
import com.barberflow.app.adega.data.CasaParaTestar
import com.barberflow.app.adega.data.Guardado
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.data.isStoreRegistered
import com.barberflow.app.adega.data.toDomain
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.temParteNoPix
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.conversation.ConversationStyles
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.diaDaCasa
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.adega.conversation.sample.TestarRoboDialog
import com.barberflow.app.restaurante.ui.ComoOClienteEscolhe
import com.barberflow.app.restaurante.ui.nomeDoJeito
import com.barberflow.app.safeDatabaseFlow
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.finishDespiteRotation
import com.barberflow.app.ui.runInsideOverlay
import com.barberflow.app.ui.updateScreenAfterSave
import com.barberflow.app.ui.shell.ScreenColumn
import com.barberflow.app.ui.shell.TabHeader
import com.barberflow.app.ui.theme.BarberColors
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private val PT_BR: Locale = Locale.forLanguageTag("pt-BR")
private val UNCHECKED_TRACK_COLOR = Color(0xFFD6D0C6)
private const val SEM_ENTREGA_NEM_RETIRADA_NOTICE =
    "Sem entrega e sem retirada, o robô não fecha pedido."
private const val RETIRADA_SEM_ENDERECO_NOTICE =
    "Coloque o endereço da casa para quem vai retirar."

private const val SEM_PAGAMENTO_NOTICE =
    "Sem nenhuma forma de pagamento, o robô não fecha pedido."

private fun StoreSettings.recebe() = PaymentMethod.entries.any { accepts(it) }

/** O que o dono precisa saber depois de salvar a chave. Fica na tela até ele fechar. */
internal fun ressalvaDoPix(antes: StoreSettings, depois: StoreSettings, noPix: List<Int>): String? {
    val numeros = noPix.sorted().map { "#$it" }
    // Ninguém lê vinte números num aviso: passou de cinco, os outros estão na tela Pedidos.
    val quais = if (numeros.size > MAX_PEDIDOS_NO_AVISO) numeros.take(MAX_PEDIDOS_NO_AVISO) + "mais ${numeros.size - MAX_PEDIDOS_NO_AVISO}" else numeros
    val receberam = when {
        antes.pixKey.isBlank() || antes.pixKey == depois.pixKey || quais.isEmpty() -> null
        quais.size == 1 -> "O pedido ${quais.single()} recebeu a chave"
        else -> "Os pedidos ${quais.dropLast(1).joinToString(", ")} e ${quais.last()} receberam a chave"
    }
    if (depois.pixKey.isBlank()) return receberam?.let { "Chave Pix removida. $it que você tirou." }
    val antiga = receberam?.let { "$it antiga. Se ela não vale mais, avise ${if (quais.size == 1) "o cliente" else "os clientes"}." }
    val titular = "Falta o nome do titular: sem ele o cliente vê o nome da casa.".takeIf { depois.pixHolderName.isBlank() }
    return listOfNotNull(antiga, titular).ifEmpty { null }?.joinToString(" ", prefix = "Pix salvo. ")
}

private const val MAX_PEDIDOS_NO_AVISO = 5

/** Pedidos abertos no Pix, os das últimas horas: o que ficou esquecido aberto ontem não é mais de ninguém que ainda vá pagar. */
private suspend fun pedidosNoPix(db: AppDatabase): List<Int> =
    OpenOrderPolicy.countingOpenOrders(db.orders().openOrdersFlow().first().map { it.toDomain() }, pedidosNowEpochMs()).filter { it.temParteNoPix }.map { it.orderNumber }

private enum class AdegaSheet {
    NEIGHBORHOODS,
    MIN_ORDER,
    DELIVERY_TIME,
    PICKUP_TIME,
    HOUSE_ADDRESS,
    KITCHEN_PHONE,
    PIX,
    ALCOHOL,
    STORE_NAME,
}

private data class LoadedStoreSettings(
    val loaded: Boolean,
    val entity: StoreSettingsEntity?,
)

private data class LoadedPreferences(
    val loaded: Boolean,
    val value: ConversationPreferencesEntity?,
)

private data class TesteRoboAberto(
    val casa: CasaParaTestar?,
)

internal fun resumoDosHorarios(guardado: Guardado?, casa: RestauranteEntity, dia: LocalDate): String {
    val pronto = when (guardado) {
        null -> return ""
        Guardado.Nenhum -> return "Monte o cardápio primeiro"
        Guardado.Estragado -> return "O cardápio não abriu"
        is Guardado.Pronto -> guardado
    }
    val principais = pronto.cardapio.cardapios.filter { it.ativo && it.tipo == TipoCardapio.PRINCIPAL }
    // Fechamento com data guarda o último dia fechado (inclusive): no dia seguinte já não vale.
    val casaFechada = casa.casaAgora().fechada?.valeAte(dia) == true
    return when {
        casaFechada || (principais.isNotEmpty() && principais.all { it.fechado?.valeEm(dia) == true }) -> "Fechada por você"
        principais.any { c -> pronto.turnos.none { it.cardapioId == c.id } } -> "Falta colocar"
        else -> "Ver e mudar"
    }
}

private const val RELER_A_HORA_MS = 30_000L

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun AdegaScreen(db: AppDatabase, data: AppData, host: ScreenHost) {
    val executionState = LocalOperationalExecutionState.current
    val repo = remember(db) { RoomStoreRepository(db) }
    val casaRepo = remember(db) { RoomCasaRepository(db) }
    val scope = rememberCoroutineScope()
    val abrindoTeste = remember { AtomicBoolean(false) }
    var readRetry by remember(db) { mutableIntStateOf(0) }
    var readFailed by remember(db, readRetry) { mutableStateOf(false) }
    val onReadFailure: () -> Unit = { readFailed = true }
    // "Testar o robô" (Fase 3) mora em Instalação › Mensagens, que a adega esconde; aqui fica ao alcance do dono.
    var testeRoboAberto by remember { mutableStateOf<TesteRoboAberto?>(null) }
    // A tela pode ficar aberta na virada das 6h: relê a hora, senão "Fechada por você" passaria do dia.
    val dono = LocalLifecycleOwner.current
    var agora by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(dono) {
        dono.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                agora = Instant.now()
                delay(RELER_A_HORA_MS)
            }
        }
    }

    val storeSettingsState: LoadedStoreSettings by remember(db, readRetry) {
        safeDatabaseFlow(
            {
                db.store().settingsFlow().map { entity ->
                    LoadedStoreSettings(loaded = true, entity = entity)
                }
            },
            onReadFailure,
        )
    }.collectAsState(initial = LoadedStoreSettings(loaded = false, entity = null))
    val settingsOrNull: StoreSettings? = if (storeSettingsState.loaded) {
        storeSettingsState.entity?.toDomain() ?: StoreSettings()
    } else {
        null
    }
    val casaOrNull: RestauranteEntity? by remember(casaRepo, readRetry) {
        safeDatabaseFlow({ casaRepo.observarCasa() }, onReadFailure)
    }.collectAsState(initial = null)
    val cardapioOrNull: Guardado? by remember(casaRepo, readRetry) {
        safeDatabaseFlow({ casaRepo.observarCardapio() }, onReadFailure)
    }.collectAsState(initial = null)
    val neighborhoodsOrNull: List<Neighborhood>? by remember(repo, readRetry) {
        safeDatabaseFlow({ repo.observeNeighborhoods() }, onReadFailure)
    }.collectAsState(initial = null)
    val prefsState: LoadedPreferences by remember(db, readRetry) {
        safeDatabaseFlow(
            {
                db.dao().conversationPreferencesFlow().map { entity ->
                    LoadedPreferences(loaded = true, value = entity)
                }
            },
            onReadFailure,
        )
    }.collectAsState(initial = LoadedPreferences(loaded = false, value = null))

    var escolhendoOJeito by rememberSaveable { mutableStateOf(false) }

    var activeSheetName by rememberSaveable { mutableStateOf<String?>(null) }
    var pixActivateOnSave by rememberSaveable { mutableStateOf(false) }
    var retiradaActivateOnSave by rememberSaveable { mutableStateOf(false) }
    val activeSheet = activeSheetName?.let { name ->
        AdegaSheet.entries.firstOrNull { it.name == name }
    }
    val closeSheet: () -> Unit = {
        activeSheetName = null
        pixActivateOnSave = false
        retiradaActivateOnSave = false
    }

    fun saveSettingsDirect(
        successMessage: String,
        update: (StoreSettings) -> StoreSettings,
    ) {
        host.execute {
            // Girar no meio não perde a gravação nem o aviso dela.
            val aviso = finishDespiteRotation {
                val current = repo.settings()
                val candidate = update(current)
                val guarded = applyPixGuard(current, candidate)
                repo.saveSettings(guarded.settings)
                guarded.notice ?: SEM_PAGAMENTO_NOTICE.takeIf { current.recebe() && !guarded.settings.recebe() }
            }
            aviso?.let { throw FeedbackNotice(it) }
            successMessage
        }
    }

    fun salvarDaFolha(
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        avisar: suspend (antes: StoreSettings, depois: StoreSettings) -> String?,
        update: (StoreSettings) -> StoreSettings,
    ) {
        host.execute {
            var pixNotice: String? = null
            val result = runInsideOverlay(onError = onError) {
                val aviso = finishDespiteRotation {
                    val current = repo.settings()
                    val candidate = update(current)
                    val guarded = applyPixGuard(current, candidate)
                    val ressalva = avisar(current, guarded.settings)
                    repo.saveSettings(guarded.settings)
                    val desligou = guarded.notice ?: SEM_PAGAMENTO_NOTICE.takeIf { current.recebe() && !guarded.settings.recebe() }
                    listOfNotNull(ressalva, desligou).ifEmpty { null }?.joinToString(" ")
                }
                executionState?.markCommitted()
                pixNotice = aviso
                updateScreenAfterSave { onSuccess() }
                successMessage
            }
            pixNotice?.let { throw FeedbackNotice(it) }
            result
        }
    }

    val saveSettingsFromSheet: (
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        update: (StoreSettings) -> StoreSettings,
    ) -> Unit = { successMessage, onError, onSuccess, update -> salvarDaFolha(successMessage, onError, onSuccess, { _, _ -> null }, update) }

    val saveCasaFromSheet: (
        successMessage: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit,
        update: (RestauranteEntity) -> RestauranteEntity,
    ) -> Unit = { successMessage, onError, onSuccess, update ->
        host.execute {
            var aviso: String? = null
            val result = runInsideOverlay(onError = onError) {
                finishDespiteRotation {
                    casaRepo.mudarCasa { atual ->
                        update(atual).also { nova ->
                            aviso = RETIRADA_SEM_ENDERECO_NOTICE.takeIf { nova.retiradaAtiva && nova.enderecoDaCasa.isBlank() && atual.enderecoDaCasa.isNotBlank() }
                        }
                    }
                }
                executionState?.markCommitted()
                updateScreenAfterSave { onSuccess() }
                successMessage
            }
            aviso?.let { throw FeedbackNotice(it) }
            result
        }
    }

    fun saveEmojisEnabled(enabled: Boolean) {
        host.execute {
            finishDespiteRotation {
                db.withTransaction {
                    val current = db.dao().conversationPreferences() ?: ConversationPreferencesEntity()
                    db.dao().saveConversationPreferences(
                        current.copy(
                            stylePresetId = if (enabled) ConversationStyles.PADRAO else ConversationStyles.ENXUTO,
                        ),
                    )
                }
            }
            if (enabled) "Mensagens com emojis." else "Mensagens sem emojis."
        }
    }

    val overline = settingsOrNull?.storeName
        ?.trim()
        .orEmpty()
        .ifEmpty { "Sua casa" }
        .uppercase(PT_BR)

    ScreenColumn {
        TabHeader(
            overline = overline,
            title = "Sua casa",
            onOpenInstalacao = host::openInstalacao,
        )

        if (readFailed) {
            SettingsCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Não foi possível carregar as configurações da casa.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    OutlinedButton(
                        onClick = {
                            readFailed = false
                            readRetry += 1
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Tentar novamente")
                    }
                }
            }
        } else {
            val settings = settingsOrNull
            val casa = casaOrNull
            val neighborhoods = neighborhoodsOrNull
            if (settings != null && casa != null && neighborhoods != null && prefsState.loaded) {
                val enabled = !host.busy
                val minOrderText = if (settings.minOrderCents == 0L) {
                    "Sem mínimo"
                } else {
                    AdegaMoney.formatShort(settings.minOrderCents)
                }
                val pixAccepted = settings.accepts(PaymentMethod.PIX)
                val storeNameText = settings.storeName.trim().ifEmpty { "Não informado" }
                val houseAddressText = casa.enderecoDaCasa.trim().ifEmpty { "Não informado" }
                val emojisEnabled = ConversationStyles.usesDecorativeEmojis(
                    prefsState.value?.stylePresetId ?: ConversationStyles.PADRAO,
                )

                if (!isStoreRegistered(storeSettingsState.entity)) {
                    UnregisteredStoreBanner(onClick = { activeSheetName = AdegaSheet.STORE_NAME.name })
                }

                SectionLabel("Aberto e fechado")
                SettingsCard {
                    SettingsValueRow(
                        title = "Horários de atendimento",
                        value = resumoDosHorarios(cardapioOrNull, casa, diaDaCasa(agora, data.zone)),
                        enabled = enabled,
                        onClick = host.openHorarios,
                    )
                }

                SectionLabel("Entrega e retirada")
                SettingsCard {
                    SettingsSwitchRow(
                        title = "Fazer entrega",
                        checked = casa.entregaAtiva,
                        enabled = enabled,
                        onCheckedChange = { checked ->
                            host.execute {
                                var semNenhum = false
                                finishDespiteRotation {
                                    casaRepo.mudarCasa { current ->
                                        val next = current.copy(entregaAtiva = checked)
                                        semNenhum = !next.entregaAtiva && !next.retiradaAtiva
                                        next
                                    }
                                }
                                if (semNenhum) throw FeedbackNotice(SEM_ENTREGA_NEM_RETIRADA_NOTICE)
                                if (checked) "Entrega ativada." else "Entrega desativada."
                            }
                        },
                    )
                    RowDivider()
                    SettingsValueRow(
                        title = "Bairros e taxas",
                        value = neighborhoodsLabel(neighborhoods, storeSettingsState.entity?.cityDeliveryFeeCents),
                        enabled = enabled,
                        onClick = { activeSheetName = AdegaSheet.NEIGHBORHOODS.name },
                    )
                    RowDivider()
                    SettingsValueRow(
                        title = "Pedido mínimo",
                        value = minOrderText,
                        enabled = enabled,
                        onClick = { activeSheetName = AdegaSheet.MIN_ORDER.name },
                    )
                    RowDivider()
                    SettingsValueRow(
                        title = "Tempo de entrega",
                        value = deliveryTimeLabel(settings),
                        enabled = enabled,
                        onClick = { activeSheetName = AdegaSheet.DELIVERY_TIME.name },
                    )
                    RowDivider()
                    SettingsSwitchRow(
                        title = "Retirada na casa",
                        checked = casa.retiradaAtiva,
                        enabled = enabled,
                        onCheckedChange = { checked ->
                            if (checked) {
                                if (casa.enderecoDaCasa.isBlank()) {
                                    retiradaActivateOnSave = true
                                    activeSheetName = AdegaSheet.HOUSE_ADDRESS.name
                                } else {
                                    host.execute {
                                        var saved = false
                                        finishDespiteRotation {
                                            casaRepo.mudarCasa { current ->
                                                if (current.enderecoDaCasa.isBlank()) {
                                                    current
                                                } else {
                                                    saved = true
                                                    current.copy(retiradaAtiva = true)
                                                }
                                            }
                                        }
                                        if (!saved) {
                                            // Nada foi gravado: se a tela girou, a retirada continua desligada e o toque se repete.
                                            updateScreenAfterSave {
                                                retiradaActivateOnSave = true
                                                activeSheetName = AdegaSheet.HOUSE_ADDRESS.name
                                            }
                                            ""
                                        } else {
                                            "Retirada na casa ativada."
                                        }
                                    }
                                }
                            } else {
                                host.execute {
                                    var aviso: String? = null
                                    finishDespiteRotation {
                                        casaRepo.mudarCasa { current ->
                                            val next = current.copy(retiradaAtiva = false)
                                            aviso = SEM_ENTREGA_NEM_RETIRADA_NOTICE.takeIf { !next.entregaAtiva && !next.retiradaAtiva }
                                            next
                                        }
                                    }
                                    aviso?.let { throw FeedbackNotice(it) }
                                    "Retirada na casa desativada."
                                }
                            }
                        },
                    )
                    RowDivider()
                    SettingsValueRow(
                        title = "Tempo de retirada",
                        value = pickupTimeLabel(casa.retiradaMinMinutes, casa.retiradaMaxMinutes),
                        enabled = enabled,
                        onClick = { activeSheetName = AdegaSheet.PICKUP_TIME.name },
                    )
                    RowDivider()
                    SettingsValueRow(
                        title = "Endereço da casa",
                        value = houseAddressText,
                        enabled = enabled,
                        onClick = {
                            retiradaActivateOnSave = false
                            activeSheetName = AdegaSheet.HOUSE_ADDRESS.name
                        },
                    )
                }

                SectionLabel("Pagamento")
                SettingsCard {
                    PixRow(
                        checked = pixAccepted,
                        enabled = enabled,
                        onOpenSheet = {
                            pixActivateOnSave = false
                            activeSheetName = AdegaSheet.PIX.name
                        },
                        onToggle = { turnOn ->
                            if (turnOn) {
                                if (settings.pixKey.isBlank()) {
                                    pixActivateOnSave = true
                                    activeSheetName = AdegaSheet.PIX.name
                                } else {
                                    host.execute {
                                        val (saved, notice) = finishDespiteRotation {
                                            val current = repo.settings()
                                            if (current.pixKey.isBlank()) {
                                                false to null
                                            } else {
                                                val guarded = applyPixGuard(current, current.copy(acceptPix = true))
                                                repo.saveSettings(guarded.settings)
                                                true to guarded.notice
                                            }
                                        }
                                        if (!saved) {
                                            // Nada foi gravado: se a tela girou, a chave continua desligada e o toque se repete.
                                            updateScreenAfterSave {
                                                pixActivateOnSave = true
                                                activeSheetName = AdegaSheet.PIX.name
                                            }
                                            ""
                                        } else {
                                            notice?.let { throw FeedbackNotice(it) }
                                            "Pix ativado."
                                        }
                                    }
                                }
                            } else {
                                saveSettingsDirect("Pix desativado.") { it.copy(acceptPix = false) }
                            }
                        },
                    )
                    RowDivider()
                    SettingsSwitchRow(
                        title = "Cartão na maquininha",
                        checked = settings.acceptCardOnDelivery,
                        enabled = enabled,
                        onCheckedChange = { checked ->
                            saveSettingsDirect("Pagamento atualizado.") {
                                it.copy(acceptCardOnDelivery = checked)
                            }
                        },
                    )
                    RowDivider()
                    SettingsSwitchRow(
                        title = "Dinheiro",
                        checked = settings.acceptCash,
                        enabled = enabled,
                        onCheckedChange = { checked ->
                            saveSettingsDirect("Pagamento atualizado.") {
                                it.copy(acceptCash = checked)
                            }
                        },
                    )
                }

                SectionLabel("Bebida alcoólica")
                SettingsCard {
                    SettingsValueRow(
                        title = "Parar álcool a partir de",
                        value = alcoholLabel(settings),
                        enabled = enabled,
                        onClick = { activeSheetName = AdegaSheet.ALCOHOL.name },
                    )
                }

                SectionLabel("Casa e mensagens")
                SettingsCard {
                    SettingsValueRow(
                        title = "Nome da casa",
                        value = storeNameText,
                        enabled = enabled,
                        onClick = { activeSheetName = AdegaSheet.STORE_NAME.name },
                    )
                    RowDivider()
                    SettingsSwitchRow(
                        title = "Emojis nas mensagens",
                        checked = emojisEnabled,
                        enabled = enabled,
                        ajuda = "Vale para a conversa do robô, os avisos que você manda ao cliente e o recado do entregador. Assunto sério sai sempre sem emoji.",
                        onCheckedChange = { checked -> saveEmojisEnabled(checked) },
                    )
                    RowDivider()
                    SettingsValueRow(
                        title = "Como o cliente escolhe",
                        value = nomeDoJeito(casa.umPorVez),
                        enabled = enabled,
                        onClick = { escolhendoOJeito = true },
                    )
                    RowDivider()
                    SettingsSwitchRow(
                        title = "Mandar para a cozinha ao aceitar",
                        checked = casa.mandarParaCozinha,
                        enabled = enabled,
                        ajuda = "Se a cozinha responder pelo WhatsApp, bloqueie o contato dela em Clientes. Senão o robô atende.",
                        onCheckedChange = { checked ->
                            host.execute {
                                finishDespiteRotation { casaRepo.mudarCasa { it.copy(mandarParaCozinha = checked) } }
                                if (checked) "Ao aceitar, o WhatsApp abre com o pedido escrito para a cozinha." else "Aceitar não abre mais o WhatsApp."
                            }
                        },
                    )
                    if (casa.mandarParaCozinha) {
                        RowDivider()
                        SettingsValueRow(
                            title = "WhatsApp da cozinha",
                            value = casa.telefoneDaCozinha.ifBlank { "Escolher a cada pedido" },
                            enabled = enabled,
                            onClick = { activeSheetName = AdegaSheet.KITCHEN_PHONE.name },
                        )
                    }
                    RowDivider()
                    SettingsValueRow(
                        title = "Testar o robô",
                        value = "Conversa de mentira",
                        enabled = true,
                        onClick = {
                            if (testeRoboAberto == null && abrindoTeste.compareAndSet(false, true)) {
                                scope.launch {
                                    try {
                                        val foto = try {
                                            withContext(Dispatchers.IO) {
                                                casaRepo.paraTestar(agora = Instant.now())
                                            }
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            null
                                        }
                                        testeRoboAberto = TesteRoboAberto(foto)
                                    } finally {
                                        abrindoTeste.set(false)
                                    }
                                }
                            }
                        },
                    )
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    val umPorVez = casaOrNull?.umPorVez
    if (escolhendoOJeito && umPorVez != null) {
        ComoOClienteEscolhe(
            umPorVez = umPorVez,
            ocupado = host.busy,
            onEscolher = { novo ->
                escolhendoOJeito = false
                if (novo != umPorVez) {
                    host.execute {
                        finishDespiteRotation { casaRepo.mudarCasa { it.copy(umPorVez = novo) } }
                        if (novo) "O cliente escolhe um número por vez." else "O cliente manda os números juntos."
                    }
                }
            },
            onFechar = { escolhendoOJeito = false },
        )
    }

    testeRoboAberto?.let { aberto ->
        TestarRoboDialog(
            casa = aberto.casa,
            onDismiss = { testeRoboAberto = null },
        )
    }

    val settings = settingsOrNull
    val casa = casaOrNull
    val neighborhoods = neighborhoodsOrNull
    if (settings != null && casa != null && neighborhoods != null) {
        when (activeSheet) {
            AdegaSheet.NEIGHBORHOODS -> AdegaNeighborhoodsSheet(
                neighborhoods = neighborhoods,
                busy = host.busy,
                onSaveNeighborhood = { neighborhood, onError, onSaved ->
                    host.execute {
                        runInsideOverlay(onError = onError) {
                            finishDespiteRotation { repo.saveNeighborhood(neighborhood) }
                            executionState?.markCommitted()
                            updateScreenAfterSave { onSaved() }
                            ""
                        }
                    }
                },
                settings = settings,
                onSaveSettings = saveSettingsFromSheet,
                onDismiss = closeSheet,
            )
            AdegaSheet.MIN_ORDER -> AdegaMinOrderSheet(
                settings = settings,
                busy = host.busy,
                onSaveSettings = saveSettingsFromSheet,
                onDismiss = closeSheet,
            )
            AdegaSheet.DELIVERY_TIME -> AdegaDeliveryTimeSheet(
                settings = settings,
                busy = host.busy,
                onSaveSettings = saveSettingsFromSheet,
                onDismiss = closeSheet,
            )
            AdegaSheet.PICKUP_TIME -> AdegaPickupTimeSheet(
                minMinutes = casa.retiradaMinMinutes,
                maxMinutes = casa.retiradaMaxMinutes,
                busy = host.busy,
                onSaveCasa = saveCasaFromSheet,
                onDismiss = closeSheet,
            )
            AdegaSheet.HOUSE_ADDRESS -> AdegaHouseAddressSheet(
                address = casa.enderecoDaCasa,
                activateOnSave = retiradaActivateOnSave,
                busy = host.busy,
                onSaveCasa = saveCasaFromSheet,
                onDismiss = closeSheet,
            )
            AdegaSheet.KITCHEN_PHONE -> AdegaKitchenPhoneSheet(
                telefone = casa.telefoneDaCozinha,
                busy = host.busy,
                onSaveCasa = saveCasaFromSheet,
                onDismiss = closeSheet,
            )
            AdegaSheet.PIX -> AdegaPixSheet(
                settings = settings,
                activateOnSave = pixActivateOnSave,
                busy = host.busy,
                onSaveSettings = { mensagem, onError, onSuccess, update ->
                    salvarDaFolha(mensagem, onError, onSuccess, { antes, depois -> ressalvaDoPix(antes, depois, pedidosNoPix(db)) }, update)
                },
                onDismiss = closeSheet,
            )
            AdegaSheet.ALCOHOL -> AdegaAlcoholCutoffSheet(
                settings = settings,
                busy = host.busy,
                onSaveSettings = saveSettingsFromSheet,
                onDismiss = closeSheet,
            )
            AdegaSheet.STORE_NAME -> AdegaStoreNameSheet(
                settings = settings,
                busy = host.busy,
                onSaveSettings = saveSettingsFromSheet,
                onDismiss = closeSheet,
            )
            null -> Unit
        }
    }
}

@Composable
private fun UnregisteredStoreBanner(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = UNREGISTERED_STORE_WARNING,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun greenSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = BarberColors.Ok,
    checkedBorderColor = BarberColors.Ok,
    uncheckedThumbColor = Color.White,
    uncheckedTrackColor = UNCHECKED_TRACK_COLOR,
    uncheckedBorderColor = UNCHECKED_TRACK_COLOR,
)

@Composable
private fun SectionLabel(title: String) {
    Text(
        text = title.uppercase(PT_BR),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(top = 8.dp)
            .semantics { heading() },
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.surfaceVariant,
    )
}

@Composable
private fun SettingsValueRow(
    title: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val stack = LocalDensity.current.fontScale > 1.5f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (stack) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(max = 175.dp),
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PixRow(
    checked: Boolean,
    enabled: Boolean,
    onOpenSheet: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 56.dp)
                .clickable(enabled = enabled, role = Role.Button, onClick = onOpenSheet)
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Pix com a chave da casa",
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Box(
            modifier = Modifier.padding(end = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Switch(
                checked = checked,
                onCheckedChange = onToggle,
                enabled = enabled,
                colors = greenSwitchColors(),
                modifier = Modifier.semantics {
                    contentDescription = "Ativar Pix com a chave da casa"
                },
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    ajuda: String? = null,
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                color = MaterialTheme.colorScheme.onSurface,
            )
            ajuda?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = greenSwitchColors(),
        )
    }
}
