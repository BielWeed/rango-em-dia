package com.barberflow.app.adega.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.barberflow.app.BuildConfig
import com.barberflow.app.activation.TRIAL_EXPIRED_MESSAGE
import com.barberflow.app.activation.paidBannerText
import com.barberflow.app.activation.paidExpiredMessage
import com.barberflow.app.activation.shareDeviceCode
import com.barberflow.app.activation.trialBannerText
import com.barberflow.app.adega.data.DEFAULT_STORE_ZONE
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.StoreAvailability
import com.barberflow.app.adega.domain.StoreClosedReason
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.StoreStatus
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.instalacao.ALERTS_OFF_TEXT
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.messaging.rememberEnableAlerts
import com.barberflow.app.messaging.rememberRobotStatus
import com.barberflow.app.safeDatabaseFlow
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.TabHeader
import com.barberflow.app.ui.theme.BarberColors
import com.barberflow.app.update.UPDATE_BANNER_TITLE
import com.barberflow.app.update.rememberAvailableUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

private const val CLOCK_REFRESH_MS = 30_000L
private val DarkCardDivider = Color(0xFF34373C)
private val SoftPinkBg = Color(0xFFF9E5E9)
private val SoftWarningBg = Color(0xFFFFF4D6)
private val SoftWarningText = Color(0xFF8A5A00)
private val PaymentChipBg = Color(0xFFF2EFEA)
private val ClosedChipBg = Color(0xFFFBE9EC)

internal const val ORDER_ALREADY_CHANGED_MESSAGE = "Este pedido já mudou. Veja a lista."
internal const val REJECT_CANCEL_REASON = "Recusado pela loja"

@Volatile
internal var pedidosNowEpochMs: () -> Long = System::currentTimeMillis

internal fun statusMovedMessage(orderNumber: Int, to: OrderStatus): String = when (to) {
    OrderStatus.ACCEPTED -> "Pedido #$orderNumber aceito."
    OrderStatus.OUT_FOR_DELIVERY -> "Pedido #$orderNumber saiu para entrega."
    OrderStatus.DELIVERED -> "Pedido #$orderNumber entregue."
    OrderStatus.CANCELLED -> "Pedido #$orderNumber cancelado."
    OrderStatus.NEW -> ""
}

private fun adegaGreetingFor(time: LocalTime): String = when (time.hour) {
    in 5..11 -> "Bom dia"
    in 12..17 -> "Boa tarde"
    else -> "Boa noite"
}

/**
 * Aba Pedidos (`01-pedidos.png`): cabeçalho com data/saudação, chips do robô e da loja,
 * cartão escuro do caixa do dia (virando às 06:00), fila de pedidos abertos e opção "Ver todos"
 * para exibir os encerrados do dia de caixa. Assinatura congelada.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun PedidosScreen(db: AppDatabase, data: AppData, host: ScreenHost) {
    val context = LocalContext.current
    val orderStore = remember(db) { OrderStore(db) }
    val storeRepo = remember(db) { RoomStoreRepository(db) }
    val robotStatus by rememberRobotStatus(db)
    val availableUpdate by rememberAvailableUpdate()
    val enableAlerts = rememberEnableAlerts()
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowEpochMs by remember { mutableLongStateOf(pedidosNowEpochMs()) }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                nowEpochMs = pedidosNowEpochMs()
                delay(CLOCK_REFRESH_MS)
            }
        }
    }

    val zone = ZoneId.systemDefault()
    val businessDate = CashierDay.businessDate(nowEpochMs, zone)
    // Falha de leitura nunca vira "sem pedidos": mostra aviso com "Tentar de novo" (revisão Opus T3, I1).
    var readRetry by remember(orderStore) { mutableIntStateOf(0) }
    var readFailed by remember(orderStore, readRetry) { mutableStateOf(false) }
    val onReadFailure: () -> Unit = { readFailed = true }
    val ordersFlow = remember(orderStore, businessDate, zone, readRetry) {
        val fromEpochMs = ordersBoardFrom(nowEpochMs, zone)
        safeDatabaseFlow(
            {
                combine(
                    orderStore.observeOpenOrders(),
                    orderStore.observeOrdersSince(fromEpochMs),
                ) { openOrders, todayOrders ->
                    (openOrders + todayOrders).distinctBy { it.id }
                }
            },
            onReadFailure,
        )
    }
    val ordersOrNull: List<Order>? by ordersFlow.collectAsState(initial = null)
    val orders = ordersOrNull.orEmpty()
    val ordersReady = !readFailed && ordersOrNull != null

    val storeSettings by remember(storeRepo, readRetry) {
        safeDatabaseFlow({ storeRepo.observeSettings() }, onReadFailure)
    }.collectAsState(initial = StoreSettings())

    val storeHours by remember(storeRepo, readRetry) {
        safeDatabaseFlow({ storeRepo.observeHours() }, onReadFailure)
    }.collectAsState(initial = emptyList())

    val storeStatus = remember(storeSettings, storeHours, nowEpochMs, zone) {
        StoreAvailability.evaluate(
            settings = storeSettings,
            hours = storeHours,
            now = Instant.ofEpochMilli(nowEpochMs),
            zone = zone,
        )
    }

    val board = remember(orders, nowEpochMs, zone) {
        buildOrdersBoard(
            rawOrders = orders.map { OrderWithItems(it, emptyList()) },
            nowEpochMs = nowEpochMs,
            zone = zone,
        )
    }

    val zonedNow = remember(nowEpochMs, zone) { Instant.ofEpochMilli(nowEpochMs).atZone(zone) }
    val dateHeader = remember(zonedNow.toLocalDate()) { formatTodayDateHeader(zonedNow.toLocalDate()) }
    val greeting = remember(zonedNow.hour) { adegaGreetingFor(zonedNow.toLocalTime()) }

    var showClosedToday by rememberSaveable { mutableStateOf(false) }
    var selectedOrderId by rememberSaveable { mutableStateOf<String?>(null) }
    var rejectCandidateId by rememberSaveable { mutableStateOf<String?>(null) }
    var rejectCandidateNumber by rememberSaveable { mutableIntStateOf(0) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            TabHeader(
                overline = dateHeader,
                title = greeting,
                onOpenInstalacao = host::openInstalacao,
            )
        }

        item(key = "status-chips") {
            StatusChipsRow(
                robotStatus = robotStatus,
                storeStatus = storeStatus,
                busy = host.busy,
                onRobotClick = { host.navigate(Destination.RoboGuia) },
                onStoreClick = {
                    val nextOpen = !storeSettings.isOpen
                    host.execute {
                        storeRepo.setOpen(nextOpen)
                        if (nextOpen) "Loja aberta." else "Loja fechada."
                    }
                },
            )
        }

        // Aparelho ainda não ativado (ou teste/plano vencido): atalho direto para Ativação ou envio do código.
        buildActivationBanner(robotStatus, data.zone)?.let { banner ->
            item(key = "activation-banner") {
                PedidosActionBanner(
                    text = banner.text,
                    actionLabel = banner.actionLabel,
                    onClick = {
                        val code = robotStatus?.deviceCode
                        // Sem aplicativo para enviar, cai na tela de Ativação, que tem o botão Copiar.
                        if (banner.sharesDeviceCode && code != null && shareDeviceCode(context, code)) Unit
                        else host.navigate(Destination.InstalacaoItem(InstallItem.ATIVACAO))
                    },
                )
            }
        }

        // Teste grátis em andamento: faixa fixa com o dia em que termina (destaque faltando 2 dias ou menos).
        buildTrialBanner(robotStatus, data.zone)?.let { banner ->
            item(key = "trial-banner") {
                PedidosActionBanner(
                    text = banner.text,
                    actionLabel = banner.actionLabel,
                    highlighted = banner.highlighted,
                    onClick = { host.navigate(Destination.InstalacaoItem(InstallItem.ATIVACAO)) },
                )
            }
        }

        // O robô responde, mas se parar a dona não fica sabendo: um toque religa os avisos (mesma frase do Funcionamento).
        buildAlertsOffLine(robotStatus)?.let { line ->
            item(key = "alerts-off") {
                Column {
                    Text(
                        text = line.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = enableAlerts, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(text = line.actionLabel, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        if (availableUpdate != null) {
            item(key = "update-available") {
                PedidosActionBanner(
                    text = UPDATE_BANNER_TITLE,
                    actionLabel = "Ver",
                    onClick = { host.navigate(Destination.InstalacaoItem(InstallItem.ATUALIZACOES)) },
                )
            }
        }

        // Caixa só aparece com leitura boa: R$ 0 durante falha/carregamento pareceria dinheiro real.
        if (ordersReady) {
            item(key = "cashier") {
                CashierDarkCard(model = board.cashier)
            }
        }

        item(key = "queue-header") {
            OrdersSectionHeader(
                newCount = board.newCount,
                showClosedToday = showClosedToday,
                onToggleClosedToday = { showClosedToday = !showClosedToday },
            )
        }

        if (readFailed) {
            item(key = "read-error") {
                OrdersReadErrorCard(
                    onRetry = {
                        readFailed = false
                        readRetry += 1
                    },
                )
            }
        } else if (ordersOrNull == null) {
            // Carregando: nada a mostrar ainda (não confundir com "nenhum pedido").
        } else if (board.queue.isEmpty()) {
            item(key = "empty-queue") {
                EmptyOrdersCard()
            }
        } else {
            items(
                items = board.queue,
                key = { it.order.id },
                contentType = { it.order.status.name },
            ) { entry ->
                val order = entry.order
                OrderCardItem(
                    order = order,
                    orderStore = orderStore,
                    nowEpochMs = nowEpochMs,
                    zone = zone,
                    busy = host.busy,
                    onOpenSheet = { selectedOrderId = order.id },
                    onAccept = {
                        host.execute {
                            when (
                                val result = orderStore.moveStatus(
                                    orderId = order.id,
                                    to = OrderStatus.ACCEPTED,
                                    now = pedidosNowEpochMs(),
                                    cancelReason = null,
                                )
                            ) {
                                is StatusChangeResult.Moved ->
                                    statusMovedMessage(result.order.orderNumber, OrderStatus.ACCEPTED)
                                is StatusChangeResult.Unchanged -> ""
                                StatusChangeResult.NotFound,
                                is StatusChangeResult.NotAllowed ->
                                    throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
                            }
                        }
                    },
                    onReject = {
                        rejectCandidateId = order.id
                        rejectCandidateNumber = order.orderNumber
                    },
                    onNotifyCustomer = {
                        host.execute {
                            val full = orderStore.order(order.id)
                                ?: throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
                            val withEmojis = readOrderMessagesUseEmojis(db)
                            val result = notifyCustomerDetailed(
                                context = context,
                                db = db,
                                order = full,
                                withEmojis = withEmojis,
                            )
                            when {
                                result.outcome == NotifyOutcome.WHATSAPP_MISSING ->
                                    throw FeedbackNotice(WHATSAPP_BUSINESS_MISSING_MESSAGE)
                                result.echoRecordFailed ->
                                    throw FeedbackNotice(ECHO_RECORD_FAILED_WARNING)
                                else -> ""
                            }
                        }
                    },
                )
            }
        }

        if (showClosedToday && ordersReady) {
            item(key = "closed-header") {
                Text(
                    text = "Encerrados hoje · ${board.closedToday.size}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .semantics { heading() },
                )
            }
            if (board.closedToday.isEmpty()) {
                item(key = "empty-closed") {
                    Text(
                        text = "Nenhum pedido encerrado hoje.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(
                    items = board.closedToday,
                    key = { "closed-${it.order.id}" },
                    contentType = { it.order.status.name },
                ) { entry ->
                    val order = entry.order
                    OrderCardItem(
                        order = order,
                        orderStore = orderStore,
                        nowEpochMs = nowEpochMs,
                        zone = zone,
                        busy = host.busy,
                        onOpenSheet = { selectedOrderId = order.id },
                        onAccept = {},
                        onReject = {},
                        onNotifyCustomer = {},
                    )
                }
            }
        }
    }

    selectedOrderId?.let { orderId ->
        val liveOrder = remember(orders, orderId) { orders.find { it.id == orderId } }
        OrderDetailSheet(
            db = db,
            host = host,
            orderId = orderId,
            liveOrder = liveOrder,
            nowEpochMs = nowEpochMs,
            zone = zone,
            onDismiss = { selectedOrderId = null },
        )
    }

    rejectCandidateId?.let { candidateId ->
        AlertDialog(
            onDismissRequest = { if (!host.busy) rejectCandidateId = null },
            title = { Text("Recusar o pedido #$rejectCandidateNumber?") },
            text = { Text("O cliente não é avisado sozinho.") },
            confirmButton = {
                TextButton(
                    enabled = !host.busy,
                    onClick = {
                        rejectCandidateId = null
                        host.execute {
                            when (
                                val result = orderStore.moveStatus(
                                    orderId = candidateId,
                                    to = OrderStatus.CANCELLED,
                                    now = pedidosNowEpochMs(),
                                    cancelReason = REJECT_CANCEL_REASON,
                                )
                            ) {
                                is StatusChangeResult.Moved ->
                                    statusMovedMessage(result.order.orderNumber, OrderStatus.CANCELLED)
                                is StatusChangeResult.Unchanged -> ""
                                StatusChangeResult.NotFound,
                                is StatusChangeResult.NotAllowed ->
                                    throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Recusar pedido")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !host.busy,
                    onClick = { rejectCandidateId = null },
                ) {
                    Text("Voltar")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusChipsRow(
    robotStatus: RobotStatus?,
    storeStatus: StoreStatus,
    busy: Boolean,
    onRobotClick: () -> Unit,
    onStoreClick: () -> Unit,
) {
    val robotActive = robotStatus?.isActive == true
    val robotLabel = if (robotActive) "Robô atendendo" else "Robô parado"
    val robotDotColor = if (robotActive) BarberColors.Ok else MaterialTheme.colorScheme.primary

    val (storeLabel, storeBg, storeDot, storeTextColor) = when {
        storeStatus.open -> Quad(
            "Loja aberta",
            MaterialTheme.colorScheme.tertiaryContainer,
            BarberColors.OkText,
            BarberColors.OkText,
        )
        storeStatus.closedReason == StoreClosedReason.OUTSIDE_HOURS -> Quad(
            "Fora do horário",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else -> Quad(
            "Loja fechada",
            ClosedChipBg,
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primary,
        )
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            onClick = onRobotClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.heightIn(min = 44.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(robotDotColor),
                )
                Text(
                    text = robotLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Surface(
            onClick = onStoreClick,
            enabled = !busy,
            shape = CircleShape,
            color = storeBg,
            modifier = Modifier.heightIn(min = 44.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(storeDot),
                )
                Text(
                    text = storeLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = storeTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Aviso "ative o aparelho" da tela de Pedidos: quando o Android suporta o robô mas o aparelho ainda não foi ativado. */
internal data class ActivationBannerModel(
    val text: String,
    val actionLabel: String,
    /** O toque abre o "Enviar pelo WhatsApp" do código do aparelho (teste vencido) em vez de só abrir a Ativação. */
    val sharesDeviceCode: Boolean = false,
)

/** Faixa de plano com prazo ATIVO na tela de Pedidos (teste sempre; plano pago só nos últimos 5 dias, em destaque). */
internal data class TrialBannerModel(val text: String, val actionLabel: String, val highlighted: Boolean)

internal fun buildTrialBanner(status: RobotStatus?, zone: ZoneId): TrialBannerModel? {
    if (status == null) return null
    val trialEnd = status.trialEndsAt
    if (trialEnd != null && !status.trialExpired) {
        return TrialBannerModel(
            text = trialBannerText(trialEnd, zone),
            actionLabel = "Ver",
            highlighted = status.trialEndingSoon,
        )
    }
    val paidEnd = status.paidEndsAt
    if (paidEnd != null && status.paidEndingSoon && !status.paidExpired) {
        return TrialBannerModel(
            text = paidBannerText(paidEnd, zone),
            actionLabel = "Ver",
            highlighted = true,
        )
    }
    return null
}

internal fun buildActivationBanner(
    status: RobotStatus?,
    zone: ZoneId = DEFAULT_STORE_ZONE,
    // Versão Play (app só de consumo): o banner não abre o "Enviar pelo WhatsApp"; leva à tela de Ativação.
    playDistribution: Boolean = BuildConfig.PLAY_DISTRIBUTION,
): ActivationBannerModel? =
    if (status != null && status.androidSupported && !status.licensed) {
        when {
            status.trialExpired -> {
                // Teste vencido: nada foi apagado, só o robô parou. O botão é o que já existe, de enviar o código do aparelho.
                val canShare = status.deviceCode != null && !playDistribution
                ActivationBannerModel(
                    text = TRIAL_EXPIRED_MESSAGE,
                    actionLabel = if (canShare) "Enviar meu código" else "Ativar",
                    sharesDeviceCode = canShare,
                )
            }
            status.paidExpired -> {
                // Plano pago vencido: mesma estrutura do fim do teste, com o dia em que terminou no fuso do negócio.
                val canShare = status.deviceCode != null && !playDistribution
                ActivationBannerModel(
                    text = paidExpiredMessage(status.paidEndsAt, zone),
                    actionLabel = if (canShare) "Enviar meu código" else "Ativar",
                    sharesDeviceCode = canShare,
                )
            }
            else -> ActivationBannerModel(
                text = "Ative o aparelho para o robô responder",
                actionLabel = "Ativar",
            )
        }
    } else {
        null
    }

@Composable
private fun PedidosActionBanner(
    text: String,
    actionLabel: String,
    onClick: () -> Unit,
    /** Em destaque (teste grátis terminando): mesma paleta de "atenção" do resto do app. */
    highlighted: Boolean = false,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = if (highlighted) BarberColors.WaitingCard else MaterialTheme.colorScheme.primaryContainer,
        border = if (highlighted) BorderStroke(1.5.dp, BarberColors.WaitingBorder) else null,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            // Cor sozinha não basta para quem não a enxerga: o leitor de tela também diz que está em destaque.
            .semantics { if (highlighted) stateDescription = "Em destaque" },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (highlighted) BarberColors.WaitingDot else MaterialTheme.colorScheme.primary),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = if (highlighted) BarberColors.WaitingTitle else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (highlighted) BarberColors.WaitingTitle else MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

/** Linha "avisos desligados" da tela de Pedidos: só com o robô atendendo e os avisos do celular desligados. */
internal data class AlertsOffLine(val text: String, val actionLabel: String)

internal fun buildAlertsOffLine(status: RobotStatus?): AlertsOffLine? =
    if (status != null && status.isActive && !status.alertsEnabled) AlertsOffLine(ALERTS_OFF_TEXT, "Ligar avisos") else null

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun CashierDarkCard(model: CashierCardModel) {
    val totalStyle = if (model.totalText.length >= 10) {
        MaterialTheme.typography.headlineSmall
    } else {
        MaterialTheme.typography.displayMedium
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = BarberColors.DarkCard,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.9f)
                        .semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "PEDIDOS HOJE",
                        style = MaterialTheme.typography.labelSmall,
                        color = BarberColors.DarkCardLabel,
                    )
                    Text(
                        text = model.orderCount.toString(),
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontSize = 38.sp,
                            lineHeight = 42.sp,
                        ),
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Box(
                    modifier = Modifier
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(DarkCardDivider),
                )

                Column(
                    modifier = Modifier
                        .weight(1.2f)
                        .semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "VENDIDO",
                        style = MaterialTheme.typography.labelSmall,
                        color = BarberColors.DarkCardLabel,
                    )
                    Text(
                        text = model.totalText,
                        style = totalStyle,
                        color = Color.White,
                        maxLines = 2,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(DarkCardDivider),
            )

            Text(
                text = model.breakdown,
                style = MaterialTheme.typography.bodySmall,
                color = BarberColors.DarkCardLabel,
            )
        }
    }
}

@Composable
private fun OrdersSectionHeader(
    newCount: Int,
    showClosedToday: Boolean,
    onToggleClosedToday: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Novos · $newCount",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .widthIn(min = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClick = onToggleClosedToday)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (showClosedToday) "Só em andamento" else "Ver todos",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun OrdersReadErrorCard(onRetry: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = ORDERS_READ_FAILED_MESSAGE,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Tentar de novo")
            }
        }
    }
}

internal const val ORDERS_READ_FAILED_MESSAGE = "Não foi possível carregar os pedidos."

@Composable
private fun EmptyOrdersCard() {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Nenhum pedido em andamento",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Quando chegar um pedido novo no WhatsApp, ele aparece aqui.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OrderCardItem(
    order: Order,
    orderStore: OrderStore,
    nowEpochMs: Long,
    zone: ZoneId,
    busy: Boolean,
    onOpenSheet: () -> Unit,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onNotifyCustomer: () -> Unit,
) {
    var loadedItems by remember(order.id) { mutableStateOf<List<OrderItem>>(emptyList()) }
    // "OUTRO PEDIDO ABERTO": o outro pedido do cliente que estava em andamento quando este chegou. Vem das datas já
    // gravadas (sem coluna nova) e não muda depois da criação; falha de leitura só esconde a etiqueta.
    var otherOpenOrderNumber by remember(order.id) { mutableStateOf<Int?>(null) }
    LaunchedEffect(order.id, order.status) {
        val full = withContext(Dispatchers.IO) {
            try {
                orderStore.order(order.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        if (full != null) {
            loadedItems = full.items
        }
    }
    LaunchedEffect(order.id) {
        otherOpenOrderNumber = withContext(Dispatchers.IO) {
            try {
                orderStore.otherOpenOrderNumberAtCreation(order.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }
    val orderWithItems = remember(order, loadedItems) { OrderWithItems(order, loadedItems) }
    val card = remember(orderWithItems, nowEpochMs, zone, otherOpenOrderNumber) {
        orderCardModel(orderWithItems, nowEpochMs, zone, otherOpenOrderNumber)
    }

    if (order.status == OrderStatus.NEW) {
        NewOrderCard(
            card = card,
            busy = busy,
            onOpenSheet = onOpenSheet,
            onAccept = onAccept,
            onReject = onReject,
        )
    } else {
        CompactOrderCard(
            order = order,
            card = card,
            busy = busy,
            onOpenSheet = onOpenSheet,
            onNotifyCustomer = onNotifyCustomer,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewOrderCard(
    card: OrderCardModel,
    busy: Boolean,
    onOpenSheet: () -> Unit,
    onAccept: () -> Unit,
    onReject: () -> Unit,
) {
    val isNewCustomer = OrderBadge.NEW_CUSTOMER in card.badges
    val detailBadges = card.badges.filter { it != OrderBadge.NEW_CUSTOMER }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Área clicável separada dos botões para não aninhar alvos de toque/semântica.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onOpenSheet)
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = card.header,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isNewCustomer) {
                        SmallPillChip(
                            text = OrderBadge.NEW_CUSTOMER.text,
                            containerColor = SoftPinkBg,
                            contentColor = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Text(
                    text = card.customerName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (card.itemLines.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        card.itemLines.forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                if (card.addressLine.isNotBlank()) {
                    Text(
                        text = card.addressLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    detailBadges.forEach { badge ->
                        val (bg, fg) = when (badge) {
                            OrderBadge.CHECK_ID,
                            OrderBadge.BOTTLE_EXCHANGE,
                            OrderBadge.OTHER_OPEN_ORDER,
                            OrderBadge.PIX_CHECK -> SoftWarningBg to SoftWarningText
                            OrderBadge.LOCATION -> PaymentChipBg to MaterialTheme.colorScheme.onSurfaceVariant
                            OrderBadge.NEW_CUSTOMER -> SoftPinkBg to MaterialTheme.colorScheme.primary
                        }
                        SmallPillChip(text = card.badgeText(badge), containerColor = bg, contentColor = fg)
                    }
                    if (card.paymentChip.isNotBlank()) {
                        SmallPillChip(
                            text = card.paymentChip,
                            containerColor = PaymentChipBg,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = card.totalText,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(Modifier.width(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onReject,
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) {
                        Text(
                            text = "Recusar",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Button(
                        onClick = onAccept,
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) {
                        Text(
                            text = "Aceitar",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactOrderCard(
    order: Order,
    card: OrderCardModel,
    busy: Boolean,
    onOpenSheet: () -> Unit,
    onNotifyCustomer: () -> Unit,
) {
    val showNotifyButton = OrderAction.NOTIFY_CUSTOMER in card.actions
    val headerColor = when (order.status) {
        OrderStatus.ACCEPTED -> MaterialTheme.colorScheme.primary
        OrderStatus.OUT_FOR_DELIVERY -> BarberColors.Ok
        OrderStatus.DELIVERED -> BarberColors.OkText
        OrderStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
        OrderStatus.NEW -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusHeader = "${card.header.substringBefore(" · há ")} · ${card.statusLabel}"
    val compactSummary = remember(card.itemLines, order.needsBottleExchange, card.paymentChip) {
        buildList {
            addAll(card.itemLines)
            if (order.needsBottleExchange) add("troca casco")
            if (card.paymentChip.isNotBlank()) add(card.paymentChip)
        }.joinToString(" · ")
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onOpenSheet)
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = 16.dp,
                        bottom = if (showNotifyButton) 12.dp else 16.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = statusHeader,
                    style = MaterialTheme.typography.labelMedium.copy(
                        letterSpacing = 0.4.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = headerColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = card.customerName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = card.totalText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (compactSummary.isNotBlank()) {
                    Text(
                        text = compactSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (showNotifyButton) {
                Button(
                    onClick = onNotifyCustomer,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SoftPinkBg,
                        contentColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                        .heightIn(min = 46.dp),
                ) {
                    Text(
                        text = "Avisar cliente no WhatsApp",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallPillChip(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 0.4.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
