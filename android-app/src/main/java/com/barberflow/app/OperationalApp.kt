package com.barberflow.app

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.ActivationUiAttemptState
import com.barberflow.app.activation.ActivationView
import com.barberflow.app.activation.licenseEnded
import com.barberflow.app.ajustes.AjustePagina
import com.barberflow.app.ajustes.AjustesScreen
import com.barberflow.app.ajustes.LocalTemRascunho
import com.barberflow.app.ajustes.rememberSaidaDosAjustes
import com.barberflow.app.adega.ui.PedidosScreen
import com.barberflow.app.adega.ui.lembrarOQueFaltaNaCasa
import com.barberflow.app.data.*
import com.barberflow.app.instalacao.BateriaScreen
import com.barberflow.app.instalacao.EtapaInstalacao
import com.barberflow.app.instalacao.GuiaPrimaryStepButton
import com.barberflow.app.instalacao.RoboGuiaScreen
import com.barberflow.app.instalacao.rememberEtapasPendentes
import com.barberflow.app.instalacao.rememberRoboGuiaActionState
import com.barberflow.app.lojapronta.CopiaEscolhida
import com.barberflow.app.lojapronta.LojaProntaException
import com.barberflow.app.lojapronta.TrocaDaCopia
import com.barberflow.app.lojapronta.casaVazia
import com.barberflow.app.lojapronta.mandarLojaPronta
import com.barberflow.app.mensagens.chavePixParaLer
import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.messaging.PedidoEsperando
import com.barberflow.app.screens.ClientesScreen
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.CopiaActions
import com.barberflow.app.screens.InstalacaoItemScreen
import com.barberflow.app.screens.InstalacaoScreen
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.FeedbackBanner
import com.barberflow.app.ui.FeedbackKind
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.LocalFeedbackBottomReserve
import com.barberflow.app.ui.LocalPeCoberto
import com.barberflow.app.ui.feedbackAutoDismissMs
import com.barberflow.app.ui.feedbackErrorMessage
import com.barberflow.app.ui.finishDespiteRotation
import com.barberflow.app.ui.operationalExecute
import com.barberflow.app.ui.parseFeedbackKind
import com.barberflow.app.ui.rememberFilePickerGuard
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.AppShell
import com.barberflow.app.ui.shell.AjusteItem
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.ui.shell.contarPedidosNovosApos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.*
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

internal const val EXPORT_COMPLETE_MESSAGE =
    "Dados exportados no arquivo escolhido."
internal const val EXPORT_LIMIT_WARNING_MESSAGE =
    "Todos os dados foram exportados. Este arquivo excede 25 MB ou 60 mil registros e não pode ser restaurado nesta versão. Guarde-o para consulta ou migração assistida."
internal const val EXPORT_ERROR_MESSAGE =
    "Exportação não concluída. Seus dados locais permanecem disponíveis."
internal const val EXPORT_OUT_OF_MEMORY_MESSAGE =
    "Faltou memória no celular para fazer a cópia. Feche outros apps e tente novamente. Seus dados locais permanecem disponíveis."
internal const val RESTORE_COMPLETE_MESSAGE =
    "Dados restaurados. O robô está desligado: ligue de novo em “Ligar o robô”. Respostas antigas não serão reenviadas."
internal const val RESTORE_PREFERENCES_CLEANUP_NOTICE =
    "Dados restaurados. A automação permanece pausada, mas não foi possível limpar suas preferências. Confira o consentimento em Ajustes › Não está respondendo? antes de reativar."
/** A ativação não vai na cópia: num aparelho que não está ativo, a mensagem já diz o que falta antes de ligar o robô. */
internal fun restoreFeedback(message: String, view: ActivationView?): String =
    if (view == null || view.automationAllowed) {
        message
    } else {
        "$message ${view.licenseEnded?.sentence ?: "Ative este aparelho antes de ligar o robô."}"
    }

/** A cópia traz a chave do dia em que foi feita: se a casa trocou de conta depois, o próximo cliente pagaria na antiga. */
internal fun avisoDaChaveRestaurada(pixKey: String?): String? =
    pixKey?.trim()?.takeIf { it.isNotEmpty() }?.let { "A chave Pix voltou a ser ${chavePixParaLer(it)}. Confira em Ajustes, Formas de pagamento, se ainda é a sua." }

internal const val ERASE_COMPLETE_MESSAGE =
    "Dados excluídos. Automação pausada e consentimento removido."
internal const val ERASE_PREFERENCES_CLEANUP_NOTICE =
    "Dados excluídos. A automação permanece pausada, mas não foi possível limpar suas preferências. Confira o consentimento em Ajustes › Não está respondendo? antes de reativar."
internal const val CONVERSATIONS_RETRY_MIN_MS = 600L

@Volatile
internal var operationalNowEpochMs: () -> Long = System::currentTimeMillis

internal fun exportBackupFailureMessage(error: Throwable): String = when (error) {
    is OutOfMemoryError -> EXPORT_OUT_OF_MEMORY_MESSAGE
    else -> EXPORT_ERROR_MESSAGE
}

/** Mensagem e tipo do aviso após salvar a cópia: completa, parcial (com data do corte) ou acima do limite. */
internal fun exportBackupFeedback(
    summary: LocalDataTransfer.ExportSummary,
    zone: ZoneId = ZoneId.of("America/Sao_Paulo"),
): Pair<String, FeedbackKind> = when {
    !summary.supportsRestore -> EXPORT_LIMIT_WARNING_MESSAGE to FeedbackKind.WARNING
    summary.ordersFromEpochMs != null -> {
        val primeiro = Instant.ofEpochMilli(summary.ordersFromEpochMs).atZone(zone).toLocalDate()
        // O corte caiu no meio de um dia: esse dia não foi inteiro, e a promessa começa no seguinte.
        val cortado = summary.lastLeftOutEpochMs?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        val date = if (cortado == primeiro) primeiro.plusDays(1) else primeiro
        val formatted = "${date.dayOfMonth.toString().padStart(2, '0')}/" +
            "${date.monthValue.toString().padStart(2, '0')}/" +
            date.year.toString().padStart(4, '0')
        "Cópia salva com os pedidos desde $formatted. Dos mais antigos, foram só os últimos de cada cliente: restaurar aqui apaga o resto." to FeedbackKind.WARNING
    }
    else -> EXPORT_COMPLETE_MESSAGE to FeedbackKind.SUCCESS
}

/**
 * Envolve a criação e a coleta de um [Flow] do banco com [Flow.catch], preservando sempre
 * [CancellationException] e erros fatais fora de [Exception].
 */
internal fun <T> safeDatabaseFlow(
    create: () -> Flow<T>,
    onFailure: () -> Unit = {},
): Flow<T> = flow {
    emitAll(create())
}.catch { error ->
    if (error is CancellationException) throw error
    if (error !is Exception) throw error
    onFailure()
}

internal fun <T> distinctSafeDatabaseFlow(
    create: () -> Flow<T>,
    onFailure: () -> Unit = {},
): Flow<T> = safeDatabaseFlow(
    create = { create().distinctUntilChanged() },
    onFailure = onFailure,
)

internal enum class OpenRequestChannel {
    UPDATES,
    ACTIVATION,
    ROBO_GUIA,
    BATERIA,
    TAB,
}

internal data class OpenRequestTrackerState(
    val nextOrder: Int = 0,
    val seenUpdates: Int = 0,
    val orderUpdates: Int = 0,
    val seenActivation: Int = 0,
    val orderActivation: Int = 0,
    val seenRoboGuia: Int = 0,
    val orderRoboGuia: Int = 0,
    val seenBateria: Int = 0,
    val orderBateria: Int = 0,
    val seenTab: Int = 0,
    val orderTab: Int = 0,
) {
    fun observe(
        openUpdatesRequest: Int,
        openActivationRequest: Int,
        openRoboGuiaRequest: Int,
        openBateriaRequest: Int,
        openTabRequest: Int,
    ): OpenRequestTrackerState {
        val newlySeen = buildList {
            if (openUpdatesRequest > seenUpdates) add(OpenRequestChannel.UPDATES to openUpdatesRequest)
            if (openActivationRequest > seenActivation) add(OpenRequestChannel.ACTIVATION to openActivationRequest)
            if (openRoboGuiaRequest > seenRoboGuia) add(OpenRequestChannel.ROBO_GUIA to openRoboGuiaRequest)
            if (openBateriaRequest > seenBateria) add(OpenRequestChannel.BATERIA to openBateriaRequest)
            if (openTabRequest > seenTab) add(OpenRequestChannel.TAB to openTabRequest)
        }.sortedBy { it.second }
        if (newlySeen.isEmpty()) return this
        var next = nextOrder
        var sUpdates = seenUpdates
        var oUpdates = orderUpdates
        var sActivation = seenActivation
        var oActivation = orderActivation
        var sRoboGuia = seenRoboGuia
        var oRoboGuia = orderRoboGuia
        var sBateria = seenBateria
        var oBateria = orderBateria
        var sTab = seenTab
        var oTab = orderTab
        for ((channel, value) in newlySeen) {
            next += 1
            when (channel) {
                OpenRequestChannel.UPDATES -> {
                    sUpdates = value
                    oUpdates = next
                }
                OpenRequestChannel.ACTIVATION -> {
                    sActivation = value
                    oActivation = next
                }
                OpenRequestChannel.ROBO_GUIA -> {
                    sRoboGuia = value
                    oRoboGuia = next
                }
                OpenRequestChannel.BATERIA -> {
                    sBateria = value
                    oBateria = next
                }
                OpenRequestChannel.TAB -> {
                    sTab = value
                    oTab = next
                }
            }
        }
        return OpenRequestTrackerState(
            nextOrder = next,
            seenUpdates = sUpdates,
            orderUpdates = oUpdates,
            seenActivation = sActivation,
            orderActivation = oActivation,
            seenRoboGuia = sRoboGuia,
            orderRoboGuia = oRoboGuia,
            seenBateria = sBateria,
            orderBateria = oBateria,
            seenTab = sTab,
            orderTab = oTab,
        )
    }

    fun latestPendingDestination(
        openUpdatesRequest: Int,
        handledOpenUpdatesRequest: Int,
        openActivationRequest: Int,
        handledOpenActivationRequest: Int,
        openRoboGuiaRequest: Int,
        handledOpenRoboGuiaRequest: Int,
        openBateriaRequest: Int,
        handledOpenBateriaRequest: Int,
        openTabRequest: Int,
        handledOpenTabRequest: Int,
        openTab: MainTab?,
    ): Destination? {
        var winningOrder = Int.MIN_VALUE
        var winningDestination: Destination? = null
        fun consider(order: Int, destination: Destination) {
            if (order >= winningOrder) {
                winningOrder = order
                winningDestination = destination
            }
        }
        if (openUpdatesRequest > handledOpenUpdatesRequest) {
            consider(orderUpdates, Destination.InstalacaoItem(InstallItem.ATUALIZACOES))
        }
        if (openActivationRequest > handledOpenActivationRequest) {
            consider(orderActivation, Destination.InstalacaoItem(InstallItem.ATIVACAO))
        }
        if (openRoboGuiaRequest > handledOpenRoboGuiaRequest) {
            consider(orderRoboGuia, Destination.RoboGuia)
        }
        if (openBateriaRequest > handledOpenBateriaRequest) {
            consider(orderBateria, Destination.Bateria)
        }
        if (openTabRequest > handledOpenTabRequest && openTab != null) {
            consider(orderTab, Destination.Tab(openTab))
        }
        return winningDestination
    }

    fun encode(): IntArray = intArrayOf(
        nextOrder,
        seenUpdates,
        orderUpdates,
        seenActivation,
        orderActivation,
        seenRoboGuia,
        orderRoboGuia,
        seenBateria,
        orderBateria,
        seenTab,
        orderTab,
    )

    companion object {
        fun decode(raw: IntArray?): OpenRequestTrackerState {
            if (raw == null || raw.size != 11) return OpenRequestTrackerState()
            return OpenRequestTrackerState(
                nextOrder = raw[0],
                seenUpdates = raw[1],
                orderUpdates = raw[2],
                seenActivation = raw[3],
                orderActivation = raw[4],
                seenRoboGuia = raw[5],
                orderRoboGuia = raw[6],
                seenBateria = raw[7],
                orderBateria = raw[8],
                seenTab = raw[9],
                orderTab = raw[10],
            )
        }

        val Saver: Saver<OpenRequestTrackerState, IntArray> = Saver(
            save = { it.encode() },
            restore = { decode(it) },
        )
    }
}

internal class OperationalDataFlows(
    val clients: () -> Flow<List<ClientEntity>>,
    val messagingBindings: () -> Flow<List<MessagingBindingEntity>>,
    val settings: () -> Flow<BotSettingsEntity?>,
    /** Sessões das conversas do robô (para o cartão "Esperando atendimento" da tela Clientes). */
    val conversations: () -> Flow<List<ConversationSessionEntity>> = { flowOf(emptyList()) },
) {
    companion object {
        fun from(db: AppDatabase): OperationalDataFlows = OperationalDataFlows(
            clients = { db.dao().clients() },
            messagingBindings = { db.dao().messagingBindings() },
            settings = { db.dao().settings() },
            conversations = { db.dao().conversations() },
        )
    }
}

private data class LoadedBotSettings(
    val loaded: Boolean,
    val entity: BotSettingsEntity?,
)

/**
 * Dono do banco e das ações que gravam (exportar, restaurar, apagar, `execute`, aviso de resultado).
 * Onde o usuário está vem de [AppNavigationState] (sobrevive à rotação); cada tela recebe o banco, os dados já
 * lidos ([AppData]) e as ações do host ([ScreenHost]). O host não rola: cada tela rola por conta própria.
 * Mensagens do WhatsApp exigem consentimento explícito e ativação do aparelho.
 */
@Composable
fun OperationalApp(
    db: AppDatabase,
    initialState: AppNavigationState? = null,
    openUpdatesRequest: Int = 0,
    openActivationRequest: Int = 0,
    openTabRequest: Int = 0,
    openTab: MainTab? = null,
    openRoboGuiaRequest: Int = 0,
    openBateriaRequest: Int = 0,
    onInitialStateConsumed: () -> Unit = {},
) {
    val defaultFlows = remember(db) { OperationalDataFlows.from(db) }
    OperationalAppContent(
        db = db,
        initialState = initialState,
        dataFlows = defaultFlows,
        openUpdatesRequest = openUpdatesRequest,
        openActivationRequest = openActivationRequest,
        openTabRequest = openTabRequest,
        openTab = openTab,
        openRoboGuiaRequest = openRoboGuiaRequest,
        openBateriaRequest = openBateriaRequest,
        onInitialStateConsumed = onInitialStateConsumed,
    )
}

@Composable
internal fun OperationalApp(
    db: AppDatabase,
    initialState: AppNavigationState? = null,
    dataFlows: OperationalDataFlows,
    openUpdatesRequest: Int = 0,
    openActivationRequest: Int = 0,
    openTabRequest: Int = 0,
    openTab: MainTab? = null,
    openRoboGuiaRequest: Int = 0,
    openBateriaRequest: Int = 0,
    onInitialStateConsumed: () -> Unit = {},
) {
    OperationalAppContent(
        db = db,
        initialState = initialState,
        dataFlows = dataFlows,
        openUpdatesRequest = openUpdatesRequest,
        openActivationRequest = openActivationRequest,
        openTabRequest = openTabRequest,
        openTab = openTab,
        openRoboGuiaRequest = openRoboGuiaRequest,
        openBateriaRequest = openBateriaRequest,
        onInitialStateConsumed = onInitialStateConsumed,
    )
}

// Corpo separado dos pontos de entrada de propósito: sem parâmetros padrão ($default) aqui, o D8 não deixa de
// mover o parâmetro para um registrador baixo neste método grande (>255 registradores), evitando VerifyError em runtime.
@Composable
private fun OperationalAppContent(
    db: AppDatabase,
    initialState: AppNavigationState?,
    dataFlows: OperationalDataFlows,
    openUpdatesRequest: Int,
    openActivationRequest: Int,
    openTabRequest: Int,
    openTab: MainTab?,
    openRoboGuiaRequest: Int,
    openBateriaRequest: Int,
    onInitialStateConsumed: () -> Unit,
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val executionState = rememberOperationalExecutionState()
    // Arquivos guardados de um dano antigo têm dados de clientes e expiram em 30 dias ao abrir o app.
    LaunchedEffect(appContext) {
        withContext(Dispatchers.IO) {
            BancoDanificado.limparExpirados(appContext)
        }
    }
    // Arquivo danificado: a tela própria toma o lugar de tudo, antes de qualquer leitura do banco.
    val dano by remember(appContext) { BancoDanificado.observar(appContext) }.collectAsState()
    dano?.let {
        LaunchedEffect(it, executionState.pendingFeedback) { executionState.clearPendingFeedback() }
        DadosDanificadosTela(db, it)
        return
    }
    val scope = rememberCoroutineScope()
    // Falha ao abrir/ler o banco não pode fechar o app: mostra a tela de recuperação e tenta de novo sob pedido.
    var dbReadFailed by remember(db, dataFlows) { mutableStateOf(false) }
    var dbRetry by remember(db, dataFlows) { mutableIntStateOf(0) }
    val onDbFailure: () -> Unit = { dbReadFailed = true }
    val clientsOrNull: List<ClientEntity>? by remember(dataFlows, dbRetry) { distinctSafeDatabaseFlow(dataFlows.clients, onDbFailure) }.collectAsState(initial = null)
    val messagingBindingsOrNull: List<MessagingBindingEntity>? by remember(dataFlows, dbRetry) { distinctSafeDatabaseFlow(dataFlows.messagingBindings, onDbFailure) }.collectAsState(initial = null)
    // Leitura OPCIONAL (só alimenta o cartão "Esperando atendimento"): se a tabela das conversas falhar, o cartão some e o
    // app segue, em vez de virar a tela cheia de "Não deu para abrir seus dados". Só esta leitura falha em silêncio de propósito,
    // mas Clientes avisa: o estado de cada conversa vem dela, e a lista sem ele não seria confiável.
    // Não zera no retry: o collectAsState guarda a última lista até o novo fluxo emitir, então limpar antes piscaria estado velho.
    var conversationsFailed by remember(db, dataFlows) { mutableStateOf(false) }
    // "Tentando…": número da tentativa pedida no botão, a última que respondeu (bem ou mal) e a última que já ficou o tempo
    // mínimo na tela. Sem o mínimo, uma falha imediata voltaria no mesmo quadro e o botão pareceria morto.
    var retrySeq by remember(db, dataFlows) { mutableIntStateOf(0) }
    var retryAnswered by remember(db, dataFlows) { mutableIntStateOf(0) }
    var retryShown by remember(db, dataFlows) { mutableIntStateOf(0) }
    fun isRetryingConversations(): Boolean = minOf(retryAnswered, retryShown) < retrySeq
    LaunchedEffect(db, dataFlows, retrySeq) {
        val seq = retrySeq
        withContext(Dispatchers.Main.immediate) { delay(CONVERSATIONS_RETRY_MIN_MS) }
        retryShown = seq
    }
    val conversationsOrNull: List<ConversationSessionEntity>? by remember(dataFlows, dbRetry) {
        val seq = retrySeq
        safeDatabaseFlow(
            create = { dataFlows.conversations().distinctUntilChanged().onEach { conversationsFailed = false; retryAnswered = seq } },
            onFailure = { conversationsFailed = true; retryAnswered = seq },
        )
    }.collectAsState(initial = null)
    val botSettingsState: LoadedBotSettings by remember(dataFlows, dbRetry) {
        safeDatabaseFlow(
            { dataFlows.settings().distinctUntilChanged().map { entity -> LoadedBotSettings(loaded = true, entity = entity) } },
            onDbFailure,
        )
    }.collectAsState(initial = LoadedBotSettings(loaded = false, entity = null))
    val botSettings: BotSettingsEntity? = botSettingsState.entity
    val storeZoneLoaded = botSettingsState.loaded
    var nav by rememberSaveable(stateSaver = AppNavigationState.Saver) {
        mutableStateOf(initialState ?: AppNavigationState.Initial)
    }
    LaunchedEffect(initialState) {
        if (initialState != null) onInitialStateConsumed()
    }
    var handledOpenUpdatesRequest by rememberSaveable { mutableIntStateOf(0) }
    var handledOpenActivationRequest by rememberSaveable { mutableIntStateOf(0) }
    var handledOpenRoboGuiaRequest by rememberSaveable { mutableIntStateOf(0) }
    var handledOpenBateriaRequest by rememberSaveable { mutableIntStateOf(0) }
    var handledOpenTabRequest by rememberSaveable { mutableIntStateOf(0) }
    var openRequestTracker by rememberSaveable(stateSaver = OpenRequestTrackerState.Saver) {
        mutableStateOf(OpenRequestTrackerState())
    }
    var dismissClientesOverlaysSeq by rememberSaveable { mutableIntStateOf(0) }
    // Se a notificação chegou durante uma gravação, preserva o aviso de erro/atenção que nascer dela ao navegar.
    var deferredNotificationFeedbackSeq by rememberSaveable { mutableIntStateOf(-1) }
    // Hora em que a aba Pedidos esteve na tela pela última vez. Guardada no aparelho: o pedido pode chegar com o app fechado.
    val vistos = remember(appContext) { appContext.getSharedPreferences("pedidos_vistos", Context.MODE_PRIVATE) }
    var pedidosVistoEm by remember { mutableLongStateOf(operationalNowEpochMs().let { agora -> minOf(vistos.getLong("em", agora), agora) }) }
    // Primeira abertura já em outra aba, por notificação: sem gravar o começo, girar a tela recomeçaria de "agora" e apagaria a faixa.
    LaunchedEffect(vistos) { if (!vistos.contains("em")) vistos.edit().putLong("em", pedidosVistoEm).apply() }
    fun marcarPedidosVistos() {
        if (nav.destination != Destination.Tab(MainTab.PEDIDOS)) return
        pedidosVistoEm = operationalNowEpochMs()
        vistos.edit().putLong("em", pedidosVistoEm).apply()
    }
    if (dbReadFailed) {
        DatabaseReadErrorScreen(onRetry = { dbReadFailed = false; dbRetry += 1 })
        return
    }
    val clients = clientsOrNull.orEmpty()
    val messagingBindings = messagingBindingsOrNull.orEmpty()
    val zone = remember(botSettings?.timezone) { runCatching { ZoneId.of(botSettings?.timezone ?: "America/Sao_Paulo") }.getOrDefault(ZoneId.of("America/Sao_Paulo")) }
    var feedback by rememberSaveable { mutableStateOf("") }
    var feedbackKindName by rememberSaveable { mutableStateOf(FeedbackKind.SUCCESS.name) }
    var feedbackSeq by rememberSaveable { mutableIntStateOf(0) }
    val feedbackKind = parseFeedbackKind(feedbackKindName)
    val showFeedback: (String, FeedbackKind) -> Unit = { message, kind ->
        feedback = message
        feedbackKindName = if (message.isNotEmpty()) kind.name else FeedbackKind.SUCCESS.name
        if (message.isNotEmpty()) feedbackSeq += 1
    }
    val clearFeedback = {
        feedback = ""
        feedbackKindName = FeedbackKind.SUCCESS.name
    }
    LaunchedEffect(feedback, feedbackKind, feedbackSeq) {
        if (feedback.isNotEmpty()) {
            val expectedSeq = feedbackSeq
            val dismissMs = feedbackAutoDismissMs(feedbackKind)
            if (dismissMs != null) {
                withContext(Dispatchers.Main.immediate) { delay(dismissMs) }
                if (feedbackSeq == expectedSeq) {
                    clearFeedback()
                }
            }
        }
    }
    // A cópia restaurada na tela de dados danificados: o app só aparece agora, e é aqui que o dono confere a chave.
    LaunchedEffect(appContext, db) { ChaveRestaurada.aviso(appContext, db)?.let { showFeedback(it, FeedbackKind.WARNING) } }
    val busy = executionState.busy
    // Em texto (e não Uri) para sobreviver à rotação enquanto o diálogo de restaurar está aberto.
    var restoreUriText by rememberSaveable { mutableStateOf<String?>(null) }
    val executeInFlight = executionState.inFlight
    val compositionTelaId = remember { Any() }
    val currentShowFeedback by rememberUpdatedState(showFeedback)
    val hostLifecycleOwner = LocalLifecycleOwner.current
    var hostStarted by remember(hostLifecycleOwner) {
        mutableStateOf(hostLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    fun hasPendingOpenRequest(): Boolean =
        openUpdatesRequest > handledOpenUpdatesRequest ||
            openActivationRequest > handledOpenActivationRequest ||
            openRoboGuiaRequest > handledOpenRoboGuiaRequest ||
            openBateriaRequest > handledOpenBateriaRequest ||
            openTabRequest > handledOpenTabRequest
    DisposableEffect(executionState, compositionTelaId, hostLifecycleOwner) {
        val attach = {
            executionState.attach(compositionTelaId) { message, kind ->
                currentShowFeedback(message, kind)
            }
        }
        if (hostLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            hostStarted = true
            attach()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    hostStarted = true
                    attach()
                }
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                    hostStarted = false
                    executionState.detach(compositionTelaId)
                }
                else -> Unit
            }
        }
        hostLifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            hostStarted = false
            hostLifecycleOwner.lifecycle.removeObserver(observer)
            executionState.detach(compositionTelaId)
        }
    }
    LaunchedEffect(executionState, executionState.pendingFeedback, hostStarted) {
        if (!hostStarted) return@LaunchedEffect
        executionState.consumePendingFeedback()?.let { (message, kind) ->
            if (hasPendingOpenRequest() && deferredNotificationFeedbackSeq < 0) {
                deferredNotificationFeedbackSeq = feedbackSeq
            }
            currentShowFeedback(message, kind)
        }
    }
    val avisoPosDanoVersao by AvisoLimpezaPosDano.versao.collectAsState()
    // Reconcilia limpeza pendente de Restaurar/Apagar da tela Cópia interrompida por SIGKILL.
    LaunchedEffect(appContext, db) {
        withContextExactVm(Dispatchers.IO) {
            try {
                reconciliarLimpezaPendenteCopia(appContext, db)
                avisarTrocaInterrompida(appContext, db)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("OperationalApp", "reconciliarLimpezaPendenteCopia falhou: ${error.javaClass.simpleName.ifBlank { "Exception" }}")
            }
        }
    }
    // Se a tela de dano liberou o app (ou a reconciliação da Cópia deixou aviso pendente), mostra o aviso aqui.
    LaunchedEffect(appContext, hostStarted, avisoPosDanoVersao) {
        if (!hostStarted) return@LaunchedEffect
        val notice = withContext(Dispatchers.IO) { AvisoLimpezaPosDano.ler(appContext) }
        if (notice != null) {
            if (hasPendingOpenRequest() && deferredNotificationFeedbackSeq < 0) {
                deferredNotificationFeedbackSeq = feedbackSeq
            }
            currentShowFeedback(notice, FeedbackKind.WARNING)
            withContext(NonCancellable + Dispatchers.IO) { AvisoLimpezaPosDano.limpar(appContext) }
        }
    }
    // A folha recriada pode assumir o erro ou o aviso interno depois de ele já ter saído aqui, atrás dela.
    LaunchedEffect(executionState.claimedFailure, executionState.claimedNotice) {
        if (feedback.isNotEmpty() && (feedback == executionState.claimedFailure || feedback == executionState.claimedNotice)) {
            clearFeedback()
        }
    }
    val currentNav by rememberUpdatedState(nav)
    LaunchedEffect(nav.destination) {
        if (!isOnCopiaScreen(nav) && restoreUriText != null) {
            restoreUriText = null
        }
    }
    val filePickerGuard = rememberFilePickerGuard()
    val copiaEscolhida = remember(appContext, db) { CopiaEscolhida(appContext, db) }
    var troca by remember { mutableStateOf<TrocaDaCopia?>(null) }
    // Só depois de escolher onde guardar o de hoje; em texto para sobreviver ao app morto com o seletor aberto.
    var guardarHojeEmText by rememberSaveable { mutableStateOf<String?>(null) }
    // À parte de restoreUriText: um aviso que mude de tela logo depois da escolha não pode deixar o arquivo do de hoje vazio e calado.
    var trocarPorText by rememberSaveable { mutableStateOf<String?>(null) }
    var trocandoPelaCopia by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(restoreUriText) {
        troca = null
        val escolhida = restoreUriText
        if (escolhida == null) {
            trocandoPelaCopia = false
            copiaEscolhida.apagar()
            return@LaunchedEffect
        }
        try {
            troca = copiaEscolhida.preparar(Uri.parse(escolhida), zone)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            restoreUriText = null
            showFeedback(feedbackErrorMessage(error), FeedbackKind.ERROR)
        }
    }
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        try {
            val isBusy = executionState.busy || executionState.inFlight.get()
            restoreUriText = if (isOnCopiaScreen(currentNav) && !isBusy) uri?.toString() else null
        } finally {
            filePickerGuard.release()
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        try {
            if (trocandoPelaCopia) {
                // Desistiu de guardar o de hoje: nada se apaga e a tela da troca continua aberta.
                trocandoPelaCopia = false
                val escolhida = restoreUriText
                if (uri != null) {
                    if (escolhida == null || executionState.busy) {
                        showFeedback(HOJE_NAO_GUARDADO, FeedbackKind.ERROR)
                    } else {
                        trocarPorText = escolhida
                        guardarHojeEmText = uri.toString()
                    }
                }
            } else if (uri != null && isOnCopiaScreen(currentNav)) {
                if (executionState.busy) {
                    showFeedback(EXPORT_ERROR_MESSAGE, FeedbackKind.ERROR)
                } else {
                    launchExportBackup(
                        scope = scope,
                        executionState = executionState,
                        compositionTelaId = compositionTelaId,
                        zone = zone,
                        onBusyOverlap = { showFeedback(EXPORT_ERROR_MESSAGE, FeedbackKind.ERROR) },
                        exportAction = { onWriteCommitted ->
                            exportBackupToUri(
                                context = appContext,
                                db = db,
                                uri = uri,
                                onWriteCommitted = onWriteCommitted,
                            )
                        },
                    )
                }
            }
        } finally {
            filePickerGuard.release()
        }
    }
    val executar = operationalExecute(
        scope = scope,
        onBusyChange = executionState::onBusyChange,
        onFeedback = { message, kind -> executionState.deliverFeedback(compositionTelaId, message, kind) },
        inFlight = executeInFlight,
    )
    // Quem aceita ou recusa um pedido já viu o aviso, mesmo por dentro de uma folha.
    // A resposta solta os pedidos que o limite de toques calou: a conta é refeita aqui, porque quem aceita pode ir direto para o WhatsApp.
    val execute: (suspend () -> String) -> Unit = { acao ->
        OrderAlerts(context).calar()
        executar { try { acao() } finally { finishDespiteRotation { PedidoEsperando.agendar(context, db) } } }
    }
    // Trocar de lugar limpa o aviso da tela anterior (como a troca de aba sempre fez).
    val go: (AppNavigationState) -> Unit = { next ->
        // Enquanto Pedidos está aberta tudo conta como visto; a marca fixa no instante em que ela sai da tela.
        marcarPedidosVistos()
        if (!isOnCopiaScreen(next)) {
            restoreUriText = null
        }
        nav = next
        clearFeedback()
    }
    // Aplicativo saindo da tela com Pedidos aberta: o que chegar daqui em diante ninguém viu.
    DisposableEffect(hostLifecycleOwner) {
        val aoPausar = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) marcarPedidosVistos() }
        hostLifecycleOwner.lifecycle.addObserver(aoPausar)
        onDispose { hostLifecycleOwner.lifecycle.removeObserver(aoPausar) }
    }
    // Aberto por uma notificação, o app volta direto em outra tela: passar por Pedidos no caminho não é ter visto os pedidos.
    val abrirPeloAviso: (AppNavigationState) -> Unit = { next ->
        nav = next
        clearFeedback()
    }
    fun applyNotificationNavigation(target: AppNavigationState) {
        restoreUriText = null
        if (target.destination == Destination.Tab(MainTab.CLIENTES)) {
            dismissClientesOverlaysSeq += 1
        }
        val keepErrorFeedback = deferredNotificationFeedbackSeq >= 0 &&
            feedbackSeq > deferredNotificationFeedbackSeq &&
            feedback.isNotEmpty() &&
            feedbackKind != FeedbackKind.SUCCESS
        if (!hasPendingOpenRequest()) {
            deferredNotificationFeedbackSeq = -1
        }
        if (keepErrorFeedback) {
            nav = target
        } else {
            abrirPeloAviso(target)
        }
    }
    val saidaDosAjustes = rememberSaidaDosAjustes()
    val destination = nav.destination
    val roboGuiaActionState = rememberRoboGuiaActionState()
    val activationBusy = destination == Destination.InstalacaoItem(InstallItem.ATIVACAO) &&
        ActivationUiAttemptState.isInFlight
    val roboGuiaBusy = destination == Destination.RoboGuia &&
        roboGuiaActionState.isBusy
    val waitingForNotification = busy ||
        executionState.pendingFeedback != null ||
        activationBusy ||
        (isOnCopiaScreen(nav) && filePickerGuard.isInFlight) ||
        roboGuiaBusy
    LaunchedEffect(
        openUpdatesRequest,
        openActivationRequest,
        openRoboGuiaRequest,
        openBateriaRequest,
        openTabRequest,
        openTab,
        waitingForNotification,
    ) {
        val updatedTracker = openRequestTracker.observe(
            openUpdatesRequest = openUpdatesRequest,
            openActivationRequest = openActivationRequest,
            openRoboGuiaRequest = openRoboGuiaRequest,
            openBateriaRequest = openBateriaRequest,
            openTabRequest = openTabRequest,
        )
        if (updatedTracker != openRequestTracker) {
            openRequestTracker = updatedTracker
        }
        if (!hasPendingOpenRequest()) return@LaunchedEffect
        if (waitingForNotification) {
            if (deferredNotificationFeedbackSeq < 0) deferredNotificationFeedbackSeq = feedbackSeq
            return@LaunchedEffect
        }
        val target = updatedTracker.latestPendingDestination(
            openUpdatesRequest = openUpdatesRequest,
            handledOpenUpdatesRequest = handledOpenUpdatesRequest,
            openActivationRequest = openActivationRequest,
            handledOpenActivationRequest = handledOpenActivationRequest,
            openRoboGuiaRequest = openRoboGuiaRequest,
            handledOpenRoboGuiaRequest = handledOpenRoboGuiaRequest,
            openBateriaRequest = openBateriaRequest,
            handledOpenBateriaRequest = handledOpenBateriaRequest,
            openTabRequest = openTabRequest,
            handledOpenTabRequest = handledOpenTabRequest,
            openTab = openTab,
        )
        if (openUpdatesRequest > handledOpenUpdatesRequest) handledOpenUpdatesRequest = openUpdatesRequest
        if (openActivationRequest > handledOpenActivationRequest) handledOpenActivationRequest = openActivationRequest
        if (openRoboGuiaRequest > handledOpenRoboGuiaRequest) handledOpenRoboGuiaRequest = openRoboGuiaRequest
        if (openBateriaRequest > handledOpenBateriaRequest) handledOpenBateriaRequest = openBateriaRequest
        if (openTabRequest > handledOpenTabRequest) handledOpenTabRequest = openTabRequest
        if (target != null) {
            val para = nav.navigate(target)
            if (saidaDosAjustes.pergunta(nav.destination, para)) deferredNotificationFeedbackSeq = -1 else applyNotificationNavigation(para)
        } else if (!hasPendingOpenRequest()) {
            deferredNotificationFeedbackSeq = -1
        }
    }
    val navigate: (Destination) -> Unit = { go(nav.navigate(it)) }
    val openEtapaInstalacao: (EtapaInstalacao) -> Unit = { etapa ->
        navigate(
            when (etapa) {
                EtapaInstalacao.ATIVACAO -> Destination.InstalacaoItem(InstallItem.ATIVACAO)
                EtapaInstalacao.ROBO -> Destination.RoboGuia
                EtapaInstalacao.BATERIA -> Destination.Bateria
            },
        )
    }
    val data = AppData(
        clients = clients,
        messagingBindings = messagingBindings,
        botSettings = botSettings,
        zone = zone,
        clientsLoaded = clientsOrNull != null,
        messagingBindingsLoaded = messagingBindingsOrNull != null,
        conversations = conversationsOrNull.orEmpty(),
        conversationsLoaded = conversationsOrNull != null,
        conversationsFailed = conversationsFailed,
        conversationsRetrying = isRetryingConversations(),
        botSettingsLoaded = botSettingsState.loaded,
    )
    val host = ScreenHost(
        busy = busy, execute = execute, navigate = navigate,
        openClientesComVoce = { go(nav.openClientesComVoce()) },
        openHorarios = { go(nav.openHorarios()) },
    )
    /** [hojeEm]: onde guardar o que está no celular ANTES da troca; `null` só em celular vazio. Falhou a guarda, nada se apaga. */
    fun trocarPelaCopia(escolhida: Uri, hojeEm: Uri?) {
        // Antes de fechar a tela: fechá-la apaga a cópia que não está reservada.
        if (!executionState.inFlight.get()) copiaEscolhida.reservar(escolhida)
        restoreUriText = null
        // Girar a tela no meio não interrompe a troca nem engole o que ela tem a dizer (a chave Pix que voltou, a limpeza que faltou).
        execute {
            finishDespiteRotation {
                // A cópia é lida antes de gravar: a pessoa pode guardar o de hoje por cima do próprio arquivo escolhido.
                val completion = copiaEscolhida.usar(escolhida) { abrirCopia ->
                    guardarHojeETrocar(appContext, db, hojeEm, abrirCopia, copiaEm = escolhida)
                }
                executionState.markCommitted()
                // Só para o texto: falhar aqui nunca transforma a restauração concluída em erro.
                val ativacao = try {
                    ActivationRuntime.get(appContext).also { it.initialize() }.view()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                val chave = try {
                    avisoDaChaveRestaurada(db.store().settings()?.pixKey)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                fun texto(message: String) = listOfNotNull(restoreFeedback(message, ativacao), chave).joinToString(" ")
                when (completion) {
                    // Com chave para conferir, o aviso não some sozinho.
                    RestoreCompletion.COMPLETE -> texto(RESTORE_COMPLETE_MESSAGE).also { if (chave != null) throw FeedbackNotice(it) }
                    RestoreCompletion.PREFERENCES_CLEANUP_PENDING -> throw FeedbackNotice(texto(RESTORE_PREFERENCES_CLEANUP_NOTICE))
                }
            }
        }
    }
    LaunchedEffect(guardarHojeEmText) {
        val destino = guardarHojeEmText ?: return@LaunchedEffect
        val escolhida = trocarPorText ?: return@LaunchedEffect
        guardarHojeEmText = null
        trocarPorText = null
        trocarPelaCopia(Uri.parse(escolhida), Uri.parse(destino))
    }
    val copia = CopiaActions(
        restoreUri = restoreUriText?.let { android.net.Uri.parse(it) },
        onExport = {
            if (!busy) {
                filePickerGuard.launch(
                    onFailure = { showFeedback(EXPORT_ERROR_MESSAGE, FeedbackKind.ERROR) },
                ) {
                    export.launch("rango-em-dia-dados.json")
                }
            }
        },
        onPickBackup = {
            if (!busy) {
                filePickerGuard.launch(
                    onFailure = { showFeedback("Não foi possível abrir os arquivos deste celular. Tente de novo.", FeedbackKind.ERROR) },
                ) {
                    pickBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                }
            }
        },
        onRestoreDismiss = {
            restoreUriText = null
        },
        isFilePickerInFlight = filePickerGuard::isInFlight,
        onRestoreConfirm = { escolhida ->
            if (!busy) {
                if (troca?.celularVazio == true) {
                    trocarPelaCopia(escolhida, null)
                } else {
                    trocandoPelaCopia = true
                    filePickerGuard.launch(
                        onFailure = {
                            trocandoPelaCopia = false
                            showFeedback(EXPORT_ERROR_MESSAGE, FeedbackKind.ERROR)
                        },
                    ) {
                        export.launch(NOME_DA_COPIA_DE_HOJE)
                    }
                }
            }
        },
        troca = troca,
        onMandarLoja = { comPix ->
            execute {
                try {
                    mandarLojaPronta(appContext, db, comPix)
                } catch (recusa: LojaProntaException) {
                    throw FeedbackNotice(recusa.message.orEmpty())
                }
                ""
            }
        },
        chavePix = {
            try {
                db.store().settings()?.pixKey?.trim()?.takeIf { it.isNotEmpty() }?.let(::chavePixParaLer)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        },
        onEraseConfirmed = {
            execute {
                val completion = eraseAllLocalDataFromCopia(appContext, db)
                // Já apagou: marca antes de qualquer espera, para o giro não tratar como "cancelado antes de gravar".
                executionState.markCommitted()
                when (completion) {
                    RestoreCompletion.COMPLETE -> ERASE_COMPLETE_MESSAGE
                    RestoreCompletion.PREFERENCES_CLEANUP_PENDING -> throw FeedbackNotice(ERASE_PREFERENCES_CLEANUP_NOTICE)
                }
            }
        },
    )
    // Cada aba guarda o próprio estado (filtro, rolagem, folhas) quando o usuário sai para outra tela e volta.
    val tabStates = rememberSaveableStateHolder()
    // Operação crítica da Instalação em andamento: o voltar (Android e seta) não descarta o painel no meio da gravação.
    val backBlocked = isBackBlocked(busy, destination, roboGuiaBusy) ||
        (isOnCopiaScreen(nav) && copia.isFilePickerInFlight()) ||
        activationBusy
    fun backFrom(expected: Destination) {
        val liveActivationBusy = nav.destination == Destination.InstalacaoItem(InstallItem.ATIVACAO) &&
            ActivationUiAttemptState.isInFlight
        val liveRoboGuiaBusy = nav.destination == Destination.RoboGuia &&
            roboGuiaActionState.isBusy
        val currentBlocked = isBackBlocked(busy, nav.destination, liveRoboGuiaBusy) ||
            (isOnCopiaScreen(nav) && copia.isFilePickerInFlight()) ||
            liveActivationBusy
        if (!currentBlocked) {
            backTargetFrom(nav, expected)?.let(go)
        }
    }
    val pedidosNovos by remember(db) { db.orders().observeWaitingCount().distinctUntilChanged().catch { emit(0) } }.collectAsState(0)
    val pedidosAbertos by remember(db) { db.orders().openOrdersFlow().distinctUntilChanged().catch { emit(emptyList()) } }.collectAsState(emptyList())
    val pedidosChegaram = remember(pedidosAbertos, pedidosVistoEm) { contarPedidosNovosApos(pedidosAbertos, pedidosVistoEm) }
    // A tela aberta pode ocupar o pé (a faixa Desfazer de Clientes): o aviso geral sobe esse tanto em vez de cobri-la.
    val feedbackBottomReserve = remember { mutableStateOf(0.dp) }
    val peCoberto = remember { mutableIntStateOf(0) }
    CompositionLocalProvider(
        LocalOperationalExecutionState provides executionState,
        LocalStoreZoneLoaded provides storeZoneLoaded,
        LocalFeedbackBottomReserve provides feedbackBottomReserve,
        LocalPeCoberto provides peCoberto,
        LocalTemRascunho provides saidaDosAjustes.temRascunho,
    ) {
        saidaDosAjustes.Pergunta { applyNotificationNavigation(it) }
        AppShell(
            state = nav,
            onStateChange = { para -> if (!saidaDosAjustes.pergunta(nav.destination, para)) go(para) },
            backBlocked = backBlocked,
            pedidosNovos = pedidosNovos,
            pedidosChegaram = pedidosChegaram,
        ) {
            if (busy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            liveRegion = LiveRegionMode.Polite
                            contentDescription = "Em andamento…"
                        },
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (destination) {
                    is Destination.Tab -> tabStates.SaveableStateProvider("tab-${destination.tab.name}") { when (destination.tab) {
                        MainTab.CLIENTES -> ClientesScreen(
                            db, data, host,
                            abrirComVoce = nav.clientesComVoce,
                            // Direto em `nav` (não por `go`): atender o pedido não é navegar e não pode apagar o aviso na tela.
                            onComVoceAtendido = { nav = nav.consumeClientesComVoce() },
                            // 02d: relê tudo; a falha das conversas só sai depois da primeira leitura boa da nova tentativa.
                            onTentarDeNovo = {
                                if (!isRetryingConversations()) {
                                    retrySeq += 1
                                    dbRetry += 1
                                }
                            },
                            dismissOverlaysSeq = dismissClientesOverlaysSeq,
                        )
                        MainTab.PEDIDOS -> PedidosScreen(db, data, host)
                        MainTab.CARDAPIO -> com.barberflow.app.restaurante.ui.CardapioDaCasaFluxo(
                            db, host,
                            abrirHorarios = nav.horarios,
                            onHorariosAtendido = { nav = nav.consumeHorarios() },
                        )
                        MainTab.ADEGA -> AjustesScreen(db, data, host)
                    } }
                    is Destination.Ajuste -> key(destination.item) {
                        AjustePagina(
                            item = destination.item, db = db, data = data, host = host,
                            aoVoltar = { backFrom(destination) },
                            // Direto em `nav` (não por `go`): o aviso da gravação ainda vai aparecer.
                            aoFechar = { backTargetFrom(nav, destination)?.let { nav = it } },
                            aoApagar = copia.onEraseConfirmed,
                        )
                    }
                    Destination.Bateria -> {
                        val etapasPendentes = rememberEtapasPendentes(db)
                        BateriaScreen(
                            onBack = { backFrom(Destination.Bateria) },
                            etapasPendentes = etapasPendentes,
                            onProximo = openEtapaInstalacao,
                        )
                    }
                    Destination.RoboGuia -> {
                        val etapasPendentes = rememberEtapasPendentes(db)
                        RoboGuiaScreen(
                            db = db,
                            onBack = { backFrom(Destination.RoboGuia) },
                            onCadastrarLoja = { navigate(Destination.Ajuste(AjusteItem.NOME)) },
                            etapasPendentes = etapasPendentes,
                            onProximo = openEtapaInstalacao,
                            faltaNaCasa = lembrarOQueFaltaNaCasa(db),
                            onResolverFalta = { navigate(it.onde) },
                            zone = zone,
                        )
                    }
                    Destination.Instalacao -> InstalacaoScreen(db, data, host, onBack = { backFrom(Destination.Instalacao) }, onOpen = { navigate(Destination.InstalacaoItem(it)) })
                    is Destination.InstalacaoItem -> {
                        val etapasPendentes = if (destination.item == InstallItem.ATIVACAO) rememberEtapasPendentes(db) else emptyList()
                        InstalacaoItemScreen(
                            item = destination.item, db = db, data = data, host = host, copia = copia,
                            onBack = { backFrom(destination) },
                            etapasPendentes = etapasPendentes, onProximoEtapa = openEtapaInstalacao,
                            backBlocked = backBlocked,
                        )
                    }
                }
                if (feedback.isNotEmpty()) {
                    DisposableEffect(Unit) { onDispose { peCoberto.intValue = 0 } }
                    FeedbackBanner(
                        message = feedback,
                        kind = feedbackKind,
                        onDismiss = clearFeedback,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .onSizeChanged { peCoberto.intValue = it.height }
                            .imePadding()
                            .padding(start = 24.dp, end = 24.dp, bottom = 16.dp + feedbackBottomReserve.value),
                    )
                }
            }
        }
    }
}

@Composable
private fun DatabaseReadErrorScreen(onRetry: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(40.dp),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            ) {
                Text(
                    text = "Não deu para abrir seus dados",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "Nada foi apagado. Feche outros apps e tente de novo. Se continuar, reinicie o celular.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(8.dp))
            GuiaPrimaryStepButton(
                label = "Tentar novamente",
                onClick = onRetry,
            )
        }
    }
}

private const val EXPORT_COPY_BUFFER_BYTES = 16 * 1024
internal const val HOJE_NAO_GUARDADO = "Não deu para guardar o que está hoje no celular, então nada foi apagado. Tente de novo."
internal const val PEDIDOS_ANTIGOS_NAO_CABEM =
    "Nada foi apagado. O de hoje foi guardado no arquivo, mas os pedidos mais antigos não couberam nele. Para trocar mesmo assim, abra Aplicativo e ajuda, toque em “Apagar dados do aplicativo” e depois em “Voltar para uma cópia”. Os pedidos que não couberam serão perdidos."
internal const val HOJE_GRANDE_DEMAIS =
    "Nada foi apagado. O de hoje foi guardado no arquivo, mas ficou grande demais para abrir de novo no aplicativo. Para trocar mesmo assim, abra Aplicativo e ajuda, toque em “Apagar dados do aplicativo” e depois em “Voltar para uma cópia”. O de hoje não volta mais para o aplicativo."
internal const val HOJE_SEM_MEMORIA = "Faltou memória no celular, então nada foi apagado. Feche outros aplicativos e tente de novo."
internal const val DESTINO_E_A_COPIA = "Esse arquivo é a própria cópia. Guarde o de hoje com outro nome. Nada foi apagado."
private const val NOME_DA_COPIA_DE_HOJE = "rango-em-dia-antes-da-troca.json"
private const val EXPORT_TEMP_PREFIX = "barber-flow-export-"
private const val EXPORT_TEMP_SUFFIX = ".json.tmp"
internal const val EXPORT_TEMP_MAX_AGE_MS = 60L * 60L * 1_000L
internal const val FUTURE_EXPORT_TEMP_TOLERANCE_MS = 5L * 60L * 1_000L

private val exportTempsInUse = HashSet<File>()

/** As cópias que ficaram pela metade quando o app morreu levam clientes. A que está sendo escrita agora fica. */
internal fun apagarSobrasDeExportacao(cacheDir: File) = synchronized(exportTempsInUse) {
    cacheDir.listFiles().orEmpty()
        .filter { it.isFile && it.name.startsWith(EXPORT_TEMP_PREFIX) && it.name.endsWith(EXPORT_TEMP_SUFFIX) && it !in exportTempsInUse }
        .forEach { it.delete() }
}

internal fun purgeStaleExportTempFiles(
    cacheDir: File,
    nowMs: Long = System.currentTimeMillis(),
    maxAgeMs: Long = EXPORT_TEMP_MAX_AGE_MS,
    futureToleranceMs: Long = FUTURE_EXPORT_TEMP_TOLERANCE_MS,
) {
    val entries = runCatching { cacheDir.listFiles() }.getOrNull() ?: return
    for (entry in entries) {
        val isExportTemp = runCatching {
            entry.isFile &&
                entry.name.startsWith(EXPORT_TEMP_PREFIX) &&
                entry.name.endsWith(EXPORT_TEMP_SUFFIX)
        }.getOrDefault(false)
        if (!isExportTemp) continue
        val lastModified = runCatching { entry.lastModified() }.getOrDefault(0L)
        if (lastModified <= 0L) continue
        val tooOld = nowMs > lastModified && nowMs - lastModified > maxAgeMs
        val tooFarInFuture = lastModified > nowMs && lastModified - nowMs > futureToleranceMs
        if (tooOld || tooFarInFuture) {
            runCatching { entry.delete() }
        }
    }
}

internal fun launchExportBackup(
    scope: kotlinx.coroutines.CoroutineScope,
    executionState: OperationalExecutionState,
    compositionTelaId: Any,
    zone: ZoneId,
    onBusyOverlap: () -> Unit,
    exportAction: suspend (onWriteCommitted: (LocalDataTransfer.ExportSummary) -> Unit) -> LocalDataTransfer.ExportSummary,
) {
    val executeInFlight = executionState.inFlight
    if (!executeInFlight.compareAndSet(false, true)) {
        onBusyOverlap()
        return
    }
    executionState.onBusyChange(true)
    val completedSummary = AtomicReference<LocalDataTransfer.ExportSummary?>(null)
    val delivered = AtomicBoolean(false)
    fun deliverResult(summary: LocalDataTransfer.ExportSummary) {
        if (delivered.compareAndSet(false, true)) {
            val (message, kind) = exportBackupFeedback(summary, zone)
            executionState.deliverFeedback(compositionTelaId, message, kind)
        }
    }
    fun deliverFailure(error: Throwable) {
        if (delivered.compareAndSet(false, true)) {
            executionState.deliverFeedback(compositionTelaId, exportBackupFailureMessage(error), FeedbackKind.ERROR)
        }
    }
    val job = try {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val summary = exportAction { committedSummary ->
                    completedSummary.set(committedSummary)
                    executionState.markCommitted()
                }
                deliverResult(summary)
            } catch (cancelled: CancellationException) {
                // Girar a tela cancela a retomada mesmo com o arquivo já gravado: entrega sucesso ou aviso de limite.
                completedSummary.get()?.let(::deliverResult)
                throw cancelled
            } catch (oom: OutOfMemoryError) {
                deliverFailure(oom)
            } catch (error: Exception) {
                deliverFailure(error)
            } finally {
                if (executeInFlight.compareAndSet(true, false)) {
                    executionState.onBusyChange(false)
                }
            }
        }
    } catch (failure: Throwable) {
        if (executeInFlight.compareAndSet(true, false)) {
            executionState.onBusyChange(false)
        }
        throw failure
    }
    job.invokeOnCompletion {
        if (executeInFlight.compareAndSet(true, false)) {
            executionState.onBusyChange(false)
        }
    }
}

internal suspend fun exportBackupToUri(
    context: Context,
    db: AppDatabase,
    uri: Uri,
    exportToStream: suspend (OutputStream) -> LocalDataTransfer.ExportSummary = { output ->
        LocalDataTransfer(db).exportToStream(output, context.applicationContext ?: context)
    },
    openOutputStream: (ContentResolver, Uri) -> OutputStream? = { resolver, target ->
        resolver.openOutputStream(target, "wt")
    },
    deleteDocument: (ContentResolver, Uri) -> Boolean = { resolver, target ->
        DocumentsContract.deleteDocument(resolver, target)
    },
    now: () -> Long = System::currentTimeMillis,
    onWriteCommitted: (LocalDataTransfer.ExportSummary) -> Unit = {},
): LocalDataTransfer.ExportSummary {
    val appContext = context.applicationContext ?: context
    val resolver = appContext.contentResolver
    val outcome = AtomicReference<Result<LocalDataTransfer.ExportSummary>?>(null)
    try {
        withContextExactVm(Dispatchers.IO + NonCancellable) {
            // Export to a temporary file in cacheDir first (streaming, without buffering the full backup in RAM)
            // so a database read failure never truncates or deletes an existing backup chosen for replacement.
            // Only after staging completes do we open the destination with "wt" and copy the file; only a
            // destination already truncated is deleted if copying fails.
            val cacheDir = appContext.cacheDir
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }
            purgeStaleExportTempFiles(cacheDir, nowMs = now())
            val tempFile = synchronized(exportTempsInUse) {
                File.createTempFile(EXPORT_TEMP_PREFIX, EXPORT_TEMP_SUFFIX, cacheDir).also { exportTempsInUse += it }
            }
            var opened = false
            try {
                val summary = FileOutputStream(tempFile).use { stagedOutput ->
                    exportToStream(stagedOutput)
                }
                val stream = openOutputStream(resolver, uri) ?: error("Destination unavailable")
                opened = true
                stream.use { destination ->
                    FileInputStream(tempFile).use { stagedInput ->
                        stagedInput.copyTo(destination, bufferSize = EXPORT_COPY_BUFFER_BYTES)
                    }
                    destination.flush()
                }
                opened = false
                outcome.set(Result.success(summary))
                onWriteCommitted(summary)
            } catch (error: OutOfMemoryError) {
                if (opened) runCatching { deleteDocument(resolver, uri) }
                outcome.set(Result.failure(error))
                throw error
            } catch (error: Exception) {
                if (opened) runCatching { deleteDocument(resolver, uri) }
                outcome.set(Result.failure(error))
                throw error
            } finally {
                runCatching { tempFile.delete() }
                synchronized(exportTempsInUse) { exportTempsInUse -= tempFile }
            }
        }
    } catch (cancelled: CancellationException) {
        if (outcome.get() == null) throw cancelled
    }
    return outcome.get()!!.getOrThrow()
}

internal suspend fun restoreBackupFromCopia(
    context: Context,
    db: AppDatabase,
    uri: Uri,
    openInputStream: (ContentResolver, Uri) -> InputStream? = { resolver, target -> resolver.openInputStream(target) },
    /** A loja veio de outra pessoa: o robô só liga depois de conferir horário, taxas e Pix. A loja pronta exige sempre. */
    exigirConferencia: Boolean = false,
    /** Última checagem, com o robô já pausado e antes de tocar no banco: lançar aqui não muda nada. */
    antesDeTrocar: suspend () -> Unit = {},
): RestoreCompletion {
    val appContext = context.applicationContext ?: context
    val messaging = com.barberflow.app.messaging.MessagingSettings(appContext)
    val transfer = LocalDataTransfer(db, context = appContext)
    val sentinelaCodigo = CopiaLimpezaPendente.SENTINELA_RESTORE
    var robotPrefsCleared = false
    // Read and validate once in streaming: an invalid or newer-version file pauses nothing and changes nothing.
    return restoreBackupFromUri(
        context = appContext,
        db = db,
        uri = uri,
        openInputStream = openInputStream,
        validateStream = { transfer.validateBackupStream(it) },
        maintenancePause = MaintenancePause(messaging),
        restoreValidated = { validated ->
            antesDeTrocar()
            transfer.restoreValidated(
                validated = validated,
                exigirConferencia = exigirConferencia || validated.lojaPronta,
                beforeTransactionCommit = {
                    CopiaLimpezaPendente.gravarSentinela(
                        db = db,
                        codigo = sentinelaCodigo,
                    )
                },
            )
        },
        clearPreferences = {
            // O robô vai ficar desligado: o aviso de parada, o modo "robô ligado" e o vigia saem junto.
            com.barberflow.app.messaging.clearLocalDataAndStopRobotExtras(appContext) { messaging.clearLocalData() }
            robotPrefsCleared = true
        },
        afterPreferencesAttempt = { completion ->
            CopiaLimpezaPendente.registrarPendenciaAposTentativa(
                context = appContext,
                db = db,
                codigo = sentinelaCodigo,
                completion = completion,
                robotPrefsCleared = robotPrefsCleared,
            )
        },
    )
}

/**
 * "Guardar o de hoje e trocar". O de hoje é guardado já com o robô parado e a manutenção fechada, no mesmo passo da troca: um pedido que
 * chegasse entre guardar e trocar sumiria sem estar em arquivo nenhum. Não guardou: nada se apaga e o robô volta como estava.
 * [hojeEm] só é `null` em celular vazio.
 */
internal suspend fun guardarHojeETrocar(
    context: Context,
    db: AppDatabase,
    hojeEm: Uri?,
    abrirCopia: () -> InputStream,
    /** De onde veio a cópia escolhida. */
    copiaEm: Uri? = null,
    guardar: suspend (Uri) -> LocalDataTransfer.ExportSummary = { destino -> exportBackupToUri(context = context, db = db, uri = destino) },
): RestoreCompletion = restoreBackupFromCopia(
    context = context,
    db = db,
    uri = Uri.EMPTY,
    openInputStream = { _, _ -> abrirCopia() },
    antesDeTrocar = {
        if (hojeEm == null) {
            check(casaVazia(context, db)) { "o celular deixou de estar vazio" }
        } else {
            // Guardar por cima da cópia escolhida a destruiria, e se a troca falhasse depois ela não existiria mais.
            // O endereço vale mesmo quando o destino não se deixa ler; o conteúdo pega o mesmo arquivo com outro endereço.
            val eACopia = hojeEm == copiaEm || withContext(Dispatchers.IO) { mesmoConteudo(context, hojeEm, abrirCopia) }
            if (eACopia) throw FeedbackNotice(DESTINO_E_A_COPIA)
            val guardada = try {
                guardar(hojeEm)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: OutOfMemoryError) {
                // Ainda não se tocou no banco: como aviso, o robô volta. Como erro da máquina virtual, ele ficaria parado.
                throw FeedbackNotice(HOJE_SEM_MEMORIA)
            } catch (_: Exception) {
                throw FeedbackNotice(HOJE_NAO_GUARDADO)
            }
            // Casa muito grande: a cópia deixa de fora os pedidos mais velhos, e a troca os apagaria sem estarem em arquivo nenhum.
            if (guardada.ordersFromEpochMs != null) throw FeedbackNotice(PEDIDOS_ANTIGOS_NAO_CABEM)
            if (!guardada.supportsRestore) throw FeedbackNotice(HOJE_GRANDE_DEMAIS)
        }
    },
)

/** O mesmo arquivo pode chegar com dois endereços. Arquivo novo, vazio ou ilegível não é a cópia. */
private fun mesmoConteudo(context: Context, destino: Uri, abrirCopia: () -> InputStream): Boolean {
    try {
        val entrada = context.contentResolver.openInputStream(destino) ?: return false
        entrada.buffered().use { a ->
            abrirCopia().buffered().use { b ->
                while (true) {
                    val lido = a.read()
                    if (lido != b.read()) return false
                    if (lido < 0) return true
                }
            }
        }
    } catch (_: OutOfMemoryError) {
        throw FeedbackNotice(HOJE_SEM_MEMORIA)
    } catch (_: Exception) {
        return false
    }
}

internal const val TROCA_INTERROMPIDA =
    "O aplicativo fechou antes de terminar, e os dados continuam como estavam. O robô está desligado: ligue de novo em “Ligar o robô”."

/**
 * O app morreu com o robô já parado para trocar ou apagar os dados, antes de gravar: a casa ficou inteira, mas o robô continuaria desligado
 * sem ninguém saber. Conta uma vez. Ligar de novo é da dona. Depois da troca gravada quem cuida é a limpeza pendente, que roda antes.
 */
internal suspend fun avisarTrocaInterrompida(context: Context, db: AppDatabase) {
    // Dentro da trava: uma troca em andamento agora tem a mesma marca.
    DataMaintenanceLock.withProcessingIfIdle {
        val messaging = com.barberflow.app.messaging.MessagingSettings(context)
        val chaves = db.dao().chavesDeEventos(CopiaLimpezaPendente.PREFIXO_SENTINELA, CopiaLimpezaPendente.limitePrefixo())
        if (messaging.hasMaintenancePauseMarker && !CopiaLimpezaPendente.hasKnownSentinel(chaves)) {
            // Continua pausado; só a marca sai, para o aviso não se repetir.
            messaging.paused = true
            if (!casaVazia(context, db)) AvisoLimpezaPosDano.guardar(context, TROCA_INTERROMPIDA)
        }
    }
}

internal suspend fun eraseAllLocalDataFromCopia(
    context: Context,
    db: AppDatabase,
): RestoreCompletion {
    val appContext = context.applicationContext ?: context
    val messaging = com.barberflow.app.messaging.MessagingSettings(appContext)
    val maintenancePause = MaintenancePause(messaging)
    var robotPrefsCleared = false
    return eraseAllLocalData(
        pauseBeforeWrite = maintenancePause::pause,
        undoPauseOnFailure = maintenancePause::undo,
        erase = {
            LocalDataTransfer(db).erase(
                context = appContext,
                beforeTransactionCommit = {
                    CopiaLimpezaPendente.gravarSentinela(
                        db = db,
                        codigo = CopiaLimpezaPendente.SENTINELA_ERASE,
                    )
                },
            )
        },
        clearPreferences = {
            com.barberflow.app.messaging.clearLocalDataAndStopRobotExtras(appContext) { messaging.clearLocalData() }
            robotPrefsCleared = true
        },
        afterPreferencesAttempt = { completion ->
            CopiaLimpezaPendente.registrarPendenciaAposTentativa(
                context = appContext,
                db = db,
                codigo = CopiaLimpezaPendente.SENTINELA_ERASE,
                completion = completion,
                robotPrefsCleared = robotPrefsCleared,
            )
        },
        afterErase = {
            if (BancoDanificado.observar(appContext).value == null) {
                initializeStoreTimezoneIfEmpty(db)
            }
        },
    )
}

internal suspend fun restoreBackupFromUri(
    context: Context,
    db: AppDatabase,
    uri: Uri,
    openInputStream: (ContentResolver, Uri) -> InputStream? = { resolver, target ->
        resolver.openInputStream(target)
    },
    validateStream: (InputStream) -> LocalDataTransfer.ValidatedBackup = { input ->
        LocalDataTransfer(db, context = context.applicationContext ?: context).validateBackupStream(input)
    },
    maintenancePause: MaintenancePause = MaintenancePause(
        com.barberflow.app.messaging.MessagingSettings(context.applicationContext ?: context),
    ),
    pauseBeforeWrite: () -> Unit = maintenancePause::pause,
    undoPauseOnFailure: () -> Unit = maintenancePause::undo,
    restoreValidated: suspend (LocalDataTransfer.ValidatedBackup) -> RestoreCompletion = { validated ->
        LocalDataTransfer(db, context = context.applicationContext ?: context).restoreValidated(validated)
    },
    clearPreferences: () -> Unit = {
        com.barberflow.app.messaging.MessagingSettings(context.applicationContext ?: context).clearLocalData()
    },
    afterPreferencesAttempt: suspend (RestoreCompletion) -> Unit = {},
): RestoreCompletion {
    val appContext = context.applicationContext ?: context
    val resolver = appContext.contentResolver
    // A dona já confirmou: girar o celular enquanto o arquivo ainda é lido também não interrompe calado.
    return finishDespiteRotation {
        val completion = validateAndRestoreWithCompletion(
            prepare = {
                try {
                    val input = try {
                        openInputStream(resolver, uri)
                    } catch (e: BackupValidationException) {
                        throw e
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        throw BackupValidationException(BackupValidationError.READ_FAILED, cause = e)
                    } ?: throw BackupValidationException(BackupValidationError.READ_FAILED)
                    input.use { validateStream(it) }
                } catch (e: BackupValidationException) {
                    throw e
                } catch (oom: OutOfMemoryError) {
                    throw BackupValidationException(BackupValidationError.OUT_OF_MEMORY, cause = oom)
                } catch (e: java.io.IOException) {
                    throw BackupValidationException(BackupValidationError.READ_FAILED, cause = e)
                } catch (e: SecurityException) {
                    throw BackupValidationException(BackupValidationError.READ_FAILED, cause = e)
                }
            },
            pauseBeforeWrite = {
                try {
                    pauseBeforeWrite()
                } catch (oom: OutOfMemoryError) {
                    throw BackupValidationException(BackupValidationError.OUT_OF_MEMORY, cause = oom)
                }
            },
            restore = restoreValidated,
            clearPreferences = clearPreferences,
            undoPauseOnFailure = undoPauseOnFailure,
            afterPreferencesAttempt = { result ->
                try {
                    afterPreferencesAttempt(result)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (vm: VirtualMachineError) {
                    throw vm
                } catch (_: Throwable) {
                    // O banco já foi restaurado e a limpeza já foi tentada; falha no pós-passo nunca altera o resultado.
                }
            },
        )
        completion
    }
}

/**
 * A pausa do robô durante restaurar/apagar: guarda como o robô estava ANTES de pausar, para devolver se a troca dos dados
 * falhar e o banco voltar atrás (a mensagem "Nada foi alterado" tem de ser verdade também para o robô).
 */
internal class MaintenancePause(private val messaging: com.barberflow.app.messaging.MessagingSettings) {
    private var undoPause: (() -> Unit)? = null

    fun pause() {
        undoPause = messaging.pauseForMaintenance()
    }

    fun undo() {
        undoPause?.invoke()
        undoPause = null
    }
}

internal suspend fun eraseAllLocalData(
    pauseBeforeWrite: () -> Unit,
    erase: suspend () -> RestoreCompletion,
    clearPreferences: () -> Unit,
    undoPauseOnFailure: () -> Unit = {},
    afterErase: suspend () -> Unit = {},
    afterPreferencesAttempt: suspend (RestoreCompletion) -> Unit = {},
): RestoreCompletion {
    coroutineContext.ensureActive()
    return finishDespiteRotation {
        val completion = DataMaintenanceLock.withMaintenance {
            // A pausa roda DENTRO do desfazer: se ela falhar, o banco continua intocado e a memória do robô não pode ser zerada.
            val eraseCompletion = undoPauseIfItFailed(undoPauseOnFailure) { pauseBeforeWrite(); erase() }
            val cleanupCompletion = try {
                clearPreferences()
                RestoreCompletion.COMPLETE
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // The database deletion has already committed. Never claim rollback here: any failure (an Error that is not
                // out of memory, like NoClassDefFoundError, included) is cleanup pending, never a crash.
                RestoreCompletion.PREFERENCES_CLEANUP_PENDING
            }
            val finalCompletion = if (eraseCompletion == RestoreCompletion.PREFERENCES_CLEANUP_PENDING ||
                cleanupCompletion == RestoreCompletion.PREFERENCES_CLEANUP_PENDING
            ) {
                RestoreCompletion.PREFERENCES_CLEANUP_PENDING
            } else {
                RestoreCompletion.COMPLETE
            }
            try {
                afterPreferencesAttempt(finalCompletion)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (vm: VirtualMachineError) {
                throw vm
            } catch (_: Throwable) {
                // O banco já foi apagado e a limpeza já foi tentada; falha no pós-passo nunca altera o resultado.
            }
            finalCompletion
        }
        // Fora da trava de manutenção (a adoção exige estar livre), mas ainda sob finishDespiteRotation para o giro não cancelar a volta nem esconder o sucesso.
        try {
            afterErase()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("OperationalApp", "afterErase falhou: ${error.javaClass.simpleName}")
        }
        completion
    }
}

internal fun isOnCopiaScreen(nav: AppNavigationState): Boolean =
    nav.destination == Destination.InstalacaoItem(InstallItem.COPIA)

internal fun isBackBlocked(
    busy: Boolean,
    destination: Destination,
    roboGuiaBusy: Boolean = false,
): Boolean =
    (destination == Destination.RoboGuia && roboGuiaBusy) || (
        busy && (
            destination == Destination.Instalacao ||
                destination == Destination.InstalacaoItem(InstallItem.COPIA) ||
                destination == Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO) ||
                destination == Destination.InstalacaoItem(InstallItem.HORA) ||
                destination is Destination.Ajuste ||
                destination == Destination.Tab(MainTab.CLIENTES)
            )
        )

internal fun backTargetFrom(current: AppNavigationState, expected: Destination): AppNavigationState? =
    if (current.destination == expected) current.onBack() else null
