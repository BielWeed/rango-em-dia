package com.barberflow.app.adega.ui

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.formasDivididas
import com.barberflow.app.adega.domain.podeVoltarParaAFila
import com.barberflow.app.conversas.BlockConfirmationDialog
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.HandoffRow
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.StoreRequestAlerts
import com.barberflow.app.messaging.recordUnsentConfirmationWarning
import com.barberflow.app.safeDatabaseFlow
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.FolhaSemVoltarProprio
import com.barberflow.app.ui.VoltarDaFolha
import com.barberflow.app.ui.finishDespiteRotation
import com.barberflow.app.ui.rememberFechamentoDaFolha
import com.barberflow.app.ui.runInsideOverlay
import com.barberflow.app.ui.updateScreenAfterSave
import com.barberflow.app.ui.theme.BarberColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId

private val SheetItemsBoxColor = Color(0xFFF5F2EC)
private val SheetOchreText = Color(0xFF9A5B00)
private val SheetWarningBg = Color(0xFFFFF4D6)
private val SheetWarningBorder = Color(0xFFEED38B)
private val SheetWarningText = Color(0xFF7A4900)
private val SheetSoftPinkBg = Color(0xFFF9E5E9)
private val SheetSoftPinkDisabledBg = Color(0xFFF4ECEE)
private val SheetSoftPinkDisabledText = Color(0xFFA78890)

/**
 * Localiza a conversa EXATA do pedido (`order.conversationId`) em `messaging_bindings`.
 * Pedido sem conversa (feito à mão) devolve `null` e o botão não aparece; conversa que sumiu também
 * devolve `null`, e o botão avisa a dona em vez de bloquear outro número. Conversa já bloqueada
 * volta para a folha mostrar "Número bloqueado".
 */
internal fun resolveOrderConversationBinding(
    order: Order,
    bindings: List<MessagingBindingEntity>,
): MessagingBindingEntity? {
    // Só a conversa EXATA do pedido: bloquear outro número do mesmo cliente (o 2º celular dele) é
    // pior que não bloquear — a dona perderia um cliente sem saber.
    val orderConversationId = order.conversationId ?: return null
    return bindings.firstOrNull { it.conversationId == orderConversationId }
}

/** O WhatsApp nem sempre entrega o número de quem não está nos contatos. */
internal const val CLIENTE_SEM_NUMERO = "Não tenho o número deste cliente. Abra a conversa dele no WhatsApp."

/** Aviso quando a conversa do pedido não está mais entre as conversas do aparelho. */
internal const val ORDER_CONVERSATION_NOT_FOUND = "Não achei a conversa deste pedido. Bloqueie pelo WhatsApp."

/**
 * Folha do pedido (`06-pedido-aberto.png`): etapas, itens + entrega + casco + total, endereço,
 * pagamento, aviso de documento, ação principal, "Mandar ao entregador", "Avisar cliente" (aceito
 * ou saiu), "Bloquear número" e "Cancelar pedido" com confirmação.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OrderDetailSheet(
    db: AppDatabase,
    host: ScreenHost,
    orderId: String,
    liveOrder: Order?,
    nowEpochMs: Long,
    zone: ZoneId,
    mandarAoAceitar: Boolean,
    onDismiss: () -> Unit,
    outroAberto: Int? = null,
    temRecadoInicial: Boolean = false,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val messagingSettings = remember(appContext) { MessagingSettings(appContext) }
    val executionState = LocalOperationalExecutionState.current
    val executionFailureSeq = executionState?.failureSeq ?: 0
    val executionCommitSeq = executionState?.commitSeq ?: 0
    val orderStore = remember(db) { OrderStore(db) }
    var loadedOrder by remember(orderId) { mutableStateOf<OrderWithItems?>(null) }
    var loadCompleted by remember(orderId) { mutableStateOf(false) }
    var reloadTick by remember(orderId) { mutableIntStateOf(0) }
    var sheetNotice by rememberSaveable(orderId) { mutableStateOf<String?>(null) }
    var sheetNoticeIsWarning by rememberSaveable(orderId) { mutableStateOf(false) }
    // Contador só na memória: ao girar o celular o aviso antigo volta (rememberSaveable), mas
    // não puxa a rolagem. Cada ação nova incrementa e faz a folha rolar até o aviso.
    var sheetNoticeSeq by remember(orderId) { mutableIntStateOf(0) }
    var noticePlaced by remember(orderId) { mutableStateOf(false) }
    var noticeTop by remember(orderId) { mutableIntStateOf(0) }
    var noticeHeight by remember(orderId) { mutableIntStateOf(0) }
    var confirmCancel by rememberSaveable(orderId) { mutableStateOf(false) }
    var confirmBlock by rememberSaveable(orderId) { mutableStateOf(false) }
    var trocandoPagamento by rememberSaveable(orderId) { mutableStateOf(false) }
    var mudouEm by remember(orderId) { mutableStateOf<Long?>(null) }
    // Ação iniciada nesta folha: após giro, fecha ou traz o aviso/erro para dentro da folha recriada.
    var acaoEmCurso by rememberSaveable(orderId) { mutableStateOf<String?>(null) }
    var acaoFechaFolha by rememberSaveable(orderId) { mutableStateOf(false) }
    var acaoAlvoStatus by rememberSaveable(orderId) { mutableStateOf<String?>(null) }
    var falhaSeqAoIniciar by rememberSaveable(orderId) { mutableIntStateOf(0) }
    var commitSeqAoIniciar by rememberSaveable(orderId) { mutableIntStateOf(0) }
    val allBindingsOrNull: List<MessagingBindingEntity>? by remember(db) {
        safeDatabaseFlow({ db.dao().messagingBindings() })
    }.collectAsState(initial = null)
    val handoffRowsOrNull: List<HandoffRow>? by remember(db) {
        safeDatabaseFlow({ db.dao().openOrderHandoffs() })
    }.collectAsState(initial = null)
    val allBindings = allBindingsOrNull.orEmpty()
    val handoffRows = handoffRowsOrNull.orEmpty()

    LaunchedEffect(orderId, liveOrder, reloadTick) {
        val fetched = withContext(Dispatchers.IO) {
            try {
                orderStore.order(orderId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        loadedOrder = fetched
        loadCompleted = true
    }

    val currentOrder = remember(loadedOrder, liveOrder) {
        loadedOrder ?: liveOrder?.let { OrderWithItems(it, emptyList()) }
    }

    if (currentOrder == null) {
        if (loadCompleted) {
            LaunchedEffect(orderId) { onDismiss() }
        }
        return
    }

    val order = currentOrder.order
    val orderBinding = remember(order, allBindings) {
        resolveOrderConversationBinding(order, allBindings)
    }
    val temRecado = remember(order, orderBinding, allBindingsOrNull, handoffRowsOrNull, temRecadoInicial) {
        val bindings = allBindingsOrNull
        val handoffs = handoffRowsOrNull
        if (bindings == null || handoffs == null) return@remember temRecadoInicial
        val binding = orderBinding ?: return@remember false
        pedidoTemRecadoSemResposta(order.createdAt, order.status, ultimoRecadoEm(binding, ultimosHandoffsPorConversa(handoffs)), binding.pausedAt, binding.automationSince)
    }
    LaunchedEffect(order.status) {
        if (!order.status.isOpen) {
            confirmCancel = false
        }
        if (order.status != OrderStatus.DELIVERED) trocandoPagamento = false
    }
    LaunchedEffect(orderBinding?.conversationId, orderBinding?.blocked) {
        if (orderBinding == null || orderBinding.blocked) {
            confirmBlock = false
        }
    }

    val sheet = remember(currentOrder, nowEpochMs, zone, outroAberto) {
        orderSheetModel(currentOrder, nowEpochMs, zone, outroAberto)
    }
    val primaryActionSpec = when (sheet.primaryAction) {
        OrderAction.ACCEPT -> Triple(rotuloDeAceitar(mandarAoAceitar), OrderStatus.ACCEPTED, false)
        OrderAction.DISPATCH -> Triple(if (order.isPickup) "Pronto para retirar" else "Saiu para entrega", OrderStatus.OUT_FOR_DELIVERY, false)
        OrderAction.DELIVER -> Triple(if (order.isPickup) "Retirado" else "Entregue", OrderStatus.DELIVERED, true)
        else -> null
    }
    val temRodape = primaryActionSpec != null
    // Com o botão principal sempre à vista, recado, Pix e +18 acompanham o botão (ou sobem ao topo do corpo) para impedir erro sem rolar.
    val avisoPix = sheet.paymentLine.takeIf { temRodape && (order.paymentMethod == PaymentMethod.PIX || order.formasDivididas.isNotEmpty()) }
    val avisoDocumento = sheet.documentWarning.takeIf { temRodape }
    val temAvisosCriticos = temRodape && (temRecado || avisoPix != null || avisoDocumento != null)
    var alturaAvisosPx by remember(orderId) { mutableIntStateOf(0) }
    var alturaBotaoPx by remember(orderId) { mutableIntStateOf(0) }
    LaunchedEffect(temAvisosCriticos) {
        if (!temAvisosCriticos) alturaAvisosPx = 0
    }
    val busyNow by rememberUpdatedState(host.busy)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> target != SheetValue.Hidden || !busyNow },
    )

    fun clearNotice() {
        sheetNotice = null
        sheetNoticeIsWarning = false
    }

    fun showNotice(message: String, isWarning: Boolean) {
        if (message.isBlank()) {
            clearNotice()
            return
        }
        sheetNotice = message
        sheetNoticeIsWarning = isWarning
        sheetNoticeSeq += 1
    }

    fun clearPendingAction() {
        acaoEmCurso = null
        acaoFechaFolha = false
        acaoAlvoStatus = null
    }

    fun startPendingAction(acao: String, closeOnSuccess: Boolean, targetStatus: OrderStatus? = null) {
        falhaSeqAoIniciar = executionState?.failureSeq ?: 0
        commitSeqAoIniciar = executionState?.commitSeq ?: 0
        acaoEmCurso = acao
        acaoFechaFolha = closeOnSuccess
        acaoAlvoStatus = targetStatus?.name
    }

    LaunchedEffect(executionState, host.busy, acaoEmCurso, falhaSeqAoIniciar, executionFailureSeq) {
        if (executionState == null || acaoEmCurso == null || host.busy) return@LaunchedEffect
        if (executionFailureSeq < falhaSeqAoIniciar) {
            falhaSeqAoIniciar = executionFailureSeq
        } else if (executionFailureSeq != falhaSeqAoIniciar) {
            clearPendingAction()
            executionState.claimFailure()?.let { showNotice(it, isWarning = true) }
        }
    }
    LaunchedEffect(
        executionState,
        host.busy,
        acaoEmCurso,
        acaoFechaFolha,
        acaoAlvoStatus,
        order.status,
        orderBinding?.blocked,
        falhaSeqAoIniciar,
        executionFailureSeq,
        commitSeqAoIniciar,
        executionCommitSeq,
    ) {
        val acao = acaoEmCurso ?: return@LaunchedEffect
        if (executionState == null || host.busy || executionFailureSeq != falhaSeqAoIniciar) return@LaunchedEffect
        if (executionCommitSeq < commitSeqAoIniciar) {
            commitSeqAoIniciar = executionCommitSeq
        }
        val concluidaNoHost = executionCommitSeq != commitSeqAoIniciar
        val concluidaNoBanco = when (acao) {
            "move" -> acaoAlvoStatus != null && order.status.name == acaoAlvoStatus
            "block" -> orderBinding?.blocked == true
            else -> false
        }
        if (concluidaNoHost || concluidaNoBanco) {
            val fechar = acaoFechaFolha
            clearPendingAction()
            if (fechar) {
                clearNotice()
                onDismiss()
            } else {
                reloadTick += 1
                executionState.claimNotice()?.let { showNotice(it, isWarning = false) }
            }
        }
    }

    fun runOrderTransition(
        target: OrderStatus,
        closeOnSuccess: Boolean,
        successMessage: (Order) -> String,
        afterUpdate: (suspend () -> Unit)? = null,
        // "move" termina quando o pedido chega a [target]; o que não muda a etapa usa outro nome, senão pareceria feito antes de gravar.
        acao: String = "move",
        change: suspend () -> StatusChangeResult,
    ) {
        clearNotice()
        startPendingAction(acao = acao, closeOnSuccess = closeOnSuccess, targetStatus = target)
        host.execute {
            runInsideOverlay(
                onError = { message ->
                    clearPendingAction()
                    showNotice(message, isWarning = true)
                },
            ) {
                val result = finishDespiteRotation(change)
                when (result) {
                    is StatusChangeResult.Moved -> {
                        executionState?.markCommitted()
                        val successText = successMessage(result.order)
                        if (closeOnSuccess) {
                            updateScreenAfterSave {
                                clearPendingAction()
                                clearNotice()
                                onDismiss()
                            }
                            successText
                        } else {
                            val atualizou = updateScreenAfterSave {
                                clearPendingAction()
                                mudouEm = SystemClock.elapsedRealtime()
                                loadedOrder = currentOrder.copy(order = result.order)
                                reloadTick += 1
                                showNotice(successText, isWarning = false)
                            }
                            afterUpdate?.invoke()
                            if (atualizou) "" else successText
                        }
                    }

                    is StatusChangeResult.Unchanged -> {
                        executionState?.markCommitted()
                        if (closeOnSuccess) {
                            updateScreenAfterSave {
                                clearPendingAction()
                                clearNotice()
                                onDismiss()
                            }
                        } else {
                            updateScreenAfterSave {
                                clearPendingAction()
                                loadedOrder = currentOrder.copy(order = result.order)
                                reloadTick += 1
                                clearNotice()
                            }
                        }
                        ""
                    }

                    StatusChangeResult.NotFound,
                    is StatusChangeResult.NotAllowed -> {
                        updateScreenAfterSave { reloadTick += 1 }
                        throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
                    }
                }
            }
        }
    }

    fun moveOrderFromSheet(target: OrderStatus, closeOnSuccess: Boolean, cancelReason: String? = null) {
        runOrderTransition(
            target = target,
            closeOnSuccess = closeOnSuccess,
            successMessage = { statusMovedMessage(it.orderNumber, target, it.isPickup) },
            afterUpdate = if (target == OrderStatus.ACCEPTED && mandarAoAceitar) {
                // A cozinha recebe mesmo que a tela gire logo depois do toque.
                { finishDespiteRotation { mandarParaCozinha(context, db, orderStore, orderId, zone) } }
            } else {
                null
            },
            change = { orderStore.moveStatus(orderId, target, pedidosNowEpochMs(), cancelReason) },
        )
    }

    fun avisarCliente(abre: suspend (OrderWithItems) -> NotifyCustomerResult) {
        clearNotice()
        startPendingAction(acao = "notify", closeOnSuccess = false)
        host.execute {
            runInsideOverlay(
                onError = { message ->
                    clearPendingAction()
                    showNotice(message, isWarning = true)
                },
            ) {
                val full = orderStore.order(orderId) ?: throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
                val result = abre(full)
                when {
                    result.outcome == NotifyOutcome.WHATSAPP_MISSING -> throw FeedbackNotice(WHATSAPP_BUSINESS_MISSING_MESSAGE)
                    result.echoRecordFailed -> throw FeedbackNotice(ECHO_RECORD_FAILED_WARNING)
                    else -> {
                        updateScreenAfterSave { clearPendingAction() }
                        ""
                    }
                }
            }
        }
    }

    val fechamento = rememberFechamentoDaFolha(
        sheetState = sheetState,
        podeFechar = !host.busy,
        onFechar = { if (!busyNow) onDismiss() },
    )
    ModalBottomSheet(
        onDismissRequest = fechamento.aoDispensar,
        sheetState = sheetState,
        properties = FolhaSemVoltarProprio,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outlineVariant) },
    ) {
        VoltarDaFolha(fechamento)
        val scrollState = rememberScrollState()
        LaunchedEffect(orderId, sheetNoticeSeq, noticePlaced) {
            if (sheetNoticeSeq > 0 && noticePlaced && !sheetNotice.isNullOrBlank()) {
                scrollState.rolarAteMostrar { noticeTop to noticeHeight }
            }
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                // A folha é outra janela: encostar nela (corpo ou rodapé) também cala o toque do pedido que acabou de chegar.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) OrderAlerts(context).calar() } }
                .navigationBarsPadding()
                .imePadding(),
        ) {
            val density = LocalDensity.current
            // Avisos e botão têm a mesma largura no rodapé e no topo do corpo, então as medidas não mudam ao subir os avisos (sem laço).
            val rodapeExtraPx = with(density) { (1.dp + 20.dp + 8.dp).roundToPx() }
            val minBotaoPx = with(density) { 52.dp.roundToPx() }
            val avisosNoTopo = temAvisosCriticos &&
                constraints.hasBoundedHeight &&
                alturaAvisosPx > 0 &&
                alturaBotaoPx.coerceAtLeast(minBotaoPx) + alturaAvisosPx + rodapeExtraPx > constraints.maxHeight / 2

            // Recado que chega com a folha rolada entra no topo, fora da vista: volta para ele.
            LaunchedEffect(orderId, temRecado, avisosNoTopo) { if (temRecado && avisosNoTopo) scrollState.animateScrollTo(0) }

            // Aviso da ação dentro da própria folha (nunca escondido atrás do scrim).
            val avisoDaAcao: @Composable () -> Unit = {
                sheetNotice?.takeIf { it.isNotBlank() }?.let { message ->
                    DisposableEffect(orderId) { onDispose { noticePlaced = false } }
                    AvisoDaAcao(
                        message = message,
                        isWarning = sheetNoticeIsWarning,
                        modifier = Modifier.onPlaced { coordinates ->
                            if (coordinates.size.height > 0) {
                                noticeTop = coordinates.positionInParent().y.toInt()
                                noticeHeight = coordinates.size.height
                                noticePlaced = true
                            }
                        },
                    )
                }
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(scrollState)
                        .padding(horizontal = 24.dp)
                        .padding(bottom = if (temRodape) 16.dp else 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Cabeçalho vinho ("#24 · 21:38 · CLIENTE NOVO") + nome grande negrito.
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val baseHeader = sheet.card.header.substringBefore(" · há ")
                        val overlineText = buildString {
                            append(baseHeader)
                            append(if (order.isPickup) " · RETIRADA" else " · ENTREGA")
                            if (order.status == OrderStatus.CANCELLED) {
                                append(" · CANCELADO")
                            } else if (order.isNewCustomer) {
                                append(" · CLIENTE NOVO")
                            }
                        }
                        Text(
                            text = overlineText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                letterSpacing = 0.6.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = if (order.status == OrderStatus.CANCELLED) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                        Text(
                            text = sheet.card.customerName,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                    }

                    // Quando avisos + botão tomam mais da metade da folha, os avisos sobem para cá e nunca somem abaixo da dobra.
                    // A mensagem da ação vem logo antes: rolar até ela não pode tirar o aviso do Pix da vista.
                    if (avisosNoTopo) avisoDaAcao()
                    if (temAvisosCriticos && avisosNoTopo) {
                        AvisosCriticosDoPedido(
                            temRecado = temRecado,
                            avisoPix = avisoPix,
                            avisoDocumento = avisoDocumento,
                            modifier = Modifier.onSizeChanged { if (it.height > 0 && alturaAvisosPx != it.height) alturaAvisosPx = it.height },
                        )
                    }

                    // Quatro pílulas de etapa lado a lado (quebram em FlowRow com fonte muito grande).
                    OrderStepsStrip(steps = sheet.steps)

            if (order.status == OrderStatus.CANCELLED) {
                val reason = order.cancelReason?.trim().orEmpty()
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (reason.isNotEmpty()) "Pedido cancelado · $reason" else "Pedido cancelado",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
                if (recadoDaRecusaDeNovo(order, nowEpochMs) != null) {
                    Text(
                        text = RECADO_DA_RECUSA_POR_ENVIAR,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    BotaoAvisarCliente(habilitado = !host.busy, modifier = Modifier.fillMaxWidth()) {
                        avisarCliente { full ->
                            val recado = recadoDaRecusaDeNovo(full.order, pedidosNowEpochMs()) ?: throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
                            notifyCustomerDetailed(context, db, full, recado, recusa = true)
                        }
                    }
                }
            }

            // Caixa cinza clara arredondada com itens, entrega, casco (se houver) e total.
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SheetItemsBoxColor,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val itemCount = currentOrder.items.size
                    sheet.lines.forEachIndexed { index, (label, amount) ->
                        val isItemLine = index < itemCount
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (isItemLine) FontWeight.SemiBold else FontWeight.Normal),
                                    color = if (isItemLine) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                sheet.details.getOrNull(index).orEmpty().forEach { parte ->
                                    if (parte.troca) {
                                        Surface(shape = RoundedCornerShape(8.dp), color = SheetWarningBg, modifier = Modifier.padding(vertical = 2.dp)) {
                                            Text(
                                                text = parte.texto,
                                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                                color = SheetWarningText,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            )
                                        }
                                    } else {
                                        Text(parte.texto, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                            Text(
                                text = amount,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isItemLine) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 2.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    AoLadoOuEmbaixo(
                        principal = {
                            Text(
                                text = "Total",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(end = 12.dp),
                            )
                        },
                        lateral = {
                            Text(
                                text = sheet.totalText,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        vaoEmbaixo = 2.dp,
                    )
                }
            }

            sheet.card.note?.let { CustomerNote(it) }
            sheet.card.promise?.let { OrderPromise(it, sheet.card.late) }

            // Endereço em linhas (rua + referência / bairro / localização na conversa).
            if (sheet.addressBlock.isNotBlank()) {
                val addressLines = sheet.addressBlock.split('\n').filter { it.isNotBlank() }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    addressLines.forEachIndexed { index, line ->
                        Text(
                            text = line,
                            style = if (index == 0) {
                                MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                            } else {
                                MaterialTheme.typography.bodySmall
                            },
                            color = if (index == 0) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }

            // Linha de pagamento ocre (no Pix com rodapé, já aparece como aviso perto do botão ou no topo).
            if (avisoPix == null) {
                Text(
                    text = sheet.paymentLine,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = SheetOchreText,
                )
            }

            if (order.status == OrderStatus.DELIVERED) {
                OutlinedButton(
                    onClick = {
                        clearNotice()
                        trocandoPagamento = true
                    },
                    enabled = !host.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) {
                    Text("Pagou de outro jeito", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            }

            if (order.needsBottleExchange) {
                Text(
                    text = "Trocar casco na entrega.",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = SheetOchreText,
                )
            }

            // Caixas amarelas do corpo: outro pedido do mesmo cliente e, sem rodapé, o documento (+18).
            listOfNotNull(
                outroAberto?.let { "Este cliente tem outro pedido aberto: #$it." },
                sheet.documentWarning.takeIf { !temRodape },
            ).forEach { warning ->
                AvisoAmareloDaFolha(warning)
            }

            if (!avisosNoTopo) avisoDaAcao()

            if (order.podeVoltarParaAFila(nowEpochMs, zone)) {
                // O botão "Entregue" volta a ocupar este mesmo lugar; a trava de 800 ms impede encerrar de novo por pressa.
                OutlinedButton(
                    onClick = {
                        if (!toqueRepetido(SystemClock.elapsedRealtime(), mudouEm)) {
                            runOrderTransition(
                                target = OrderStatus.OUT_FOR_DELIVERY,
                                closeOnSuccess = false,
                                successMessage = { "Pedido #${it.orderNumber} voltou para a fila." },
                                change = { orderStore.voltarParaAFila(orderId, pedidosNowEpochMs()) },
                            )
                        }
                    },
                    enabled = !host.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) {
                    Text("Voltar para a fila", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            }

            if (order.status == OrderStatus.ACCEPTED) {
                OutlinedButton(
                    onClick = {
                        clearNotice()
                        startPendingAction(acao = "kitchen", closeOnSuccess = false)
                        host.execute {
                            runInsideOverlay(
                                onError = { message ->
                                    clearPendingAction()
                                    showNotice(message, isWarning = true)
                                },
                            ) {
                                mandarParaCozinha(context, db, orderStore, orderId, zone)
                                withContext(Dispatchers.Main.immediate) { clearPendingAction() }
                                ""
                            }
                        }
                    },
                    enabled = !host.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                ) {
                    Text("Mandar para a cozinha", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            }

            // Botões secundários: lado a lado na letra comum; a partir de 1,5x ficam um embaixo do outro com a largura toda.
            // "Avisar cliente" em preparo diz que foi aceito e a previsão; depois, que saiu ou está pronto.
            val showSecondaryActions =
                order.status == OrderStatus.ACCEPTED || order.status == OrderStatus.OUT_FOR_DELIVERY
            if (showSecondaryActions) {
                sheet.locationReminder?.let { AvisoAmareloDaFolha(it) }
                val botaoEntregador: @Composable (Modifier) -> Unit = { mod ->
                    OutlinedButton(
                        onClick = {
                            clearNotice()
                            startPendingAction(acao = "share", closeOnSuccess = false)
                            host.execute {
                                runInsideOverlay(
                                    onError = { message ->
                                        clearPendingAction()
                                        showNotice(message, isWarning = true)
                                    },
                                ) {
                                    val full = orderStore.order(orderId)
                                        ?: throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
                                    val withEmojis = readOrderMessagesUseEmojis(db)
                                    val text = OrderMessages.courierText(
                                        order = full.copy(order = comTelefoneDeAgora(db, full.order)),
                                        withEmojis = withEmojis,
                                        zone = zone,
                                        clienteApagado = isClientErased(db, full.order.clientId),
                                    )
                                    withContext(Dispatchers.Main.immediate) {
                                        clearPendingAction()
                                        shareWithCourier(context, text)
                                    }
                                    ""
                                }
                            }
                        },
                        enabled = !host.busy,
                        modifier = mod.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "Mandar ao entregador",
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                val aoAvisarCliente: () -> Unit = {
                    avisarCliente { full -> notifyCustomerDetailed(context = context, db = db, order = full, withEmojis = readOrderMessagesUseEmojis(db)) }
                }
                if (density.fontScale >= 1.5f) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (!order.isPickup) botaoEntregador(Modifier.fillMaxWidth())
                        BotaoAvisarCliente(habilitado = !host.busy, modifier = Modifier.fillMaxWidth(), onClick = aoAvisarCliente)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (!order.isPickup) botaoEntregador(Modifier.weight(1f))
                        BotaoAvisarCliente(habilitado = !host.busy, modifier = Modifier.weight(1f), onClick = aoAvisarCliente)
                    }
                }
            }

            if (order.status.isOpen) {
                OutlinedButton(
                    onClick = {
                        clearNotice()
                        host.execute {
                            runInsideOverlay(
                                onError = { message -> showNotice(message, isWarning = true) },
                            ) {
                                if (!abrirConversaDoCliente(context, db, order)) throw FeedbackNotice(CLIENTE_SEM_NUMERO)
                                ""
                            }
                        }
                    },
                    enabled = !host.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) {
                    Text("Falar com o cliente", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            }

            if (order.conversationId != null) {
                if (orderBinding?.blocked == true) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Número bloqueado",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            if (orderBinding == null) {
                                showNotice(ORDER_CONVERSATION_NOT_FOUND, isWarning = true)
                            } else {
                                confirmBlock = true
                            }
                        },
                        enabled = !host.busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Text(
                            text = "Bloquear número",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            if (order.status.isOpen) {
                TextButton(
                    onClick = { confirmCancel = true },
                    enabled = !host.busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Text(
                        text = "Cancelar pedido",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            } else {
                TextButton(
                    onClick = { if (!busyNow) onDismiss() },
                    enabled = !host.busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("Fechar", style = MaterialTheme.typography.labelLarge)
                }
            }

            Spacer(Modifier.height(4.dp))
                }

                // Rodapé fixo da etapa: só aparece quando há botão principal (entregue e cancelado ficam sem rodapé).
                primaryActionSpec?.let { (label, targetStatus, closeOnSuccess) ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (temAvisosCriticos && !avisosNoTopo) {
                                    AvisosCriticosDoPedido(
                                        temRecado = temRecado,
                                        avisoPix = avisoPix,
                                        avisoDocumento = avisoDocumento,
                                        modifier = Modifier.onSizeChanged { if (it.height > 0 && alturaAvisosPx != it.height) alturaAvisosPx = it.height },
                                    )
                                }
                                Button(
                                    onClick = { if (!toqueRepetido(SystemClock.elapsedRealtime(), mudouEm)) moveOrderFromSheet(target = targetStatus, closeOnSuccess = closeOnSuccess) },
                                    enabled = !host.busy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .onSizeChanged { if (it.height > 0 && alturaBotaoPx != it.height) alturaBotaoPx = it.height },
                                    shape = RoundedCornerShape(16.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmCancel) {
        DialogoDaRecusa(
            titulo = "Cancelar o pedido #${order.orderNumber}?",
            pickup = order.isPickup,
            habilitado = !host.busy,
            onEscolher = { motivo ->
                if (confirmCancel && !host.busy) {
                    confirmCancel = false
                    clearNotice()
                    startPendingAction(acao = "move", closeOnSuccess = true, targetStatus = OrderStatus.CANCELLED)
                    host.execute {
                        // Depois de cancelado a folha fecha: o que falhar daí em diante aparece na aba, não numa folha que não existe mais.
                        var fechou = false
                        var depoisDeFechar: FeedbackNotice? = null
                        val feito = runInsideOverlay(
                            onError = { message ->
                                clearPendingAction()
                                showNotice(message, isWarning = true)
                            },
                        ) {
                            try {
                                finishDespiteRotation {
                                    cancelarPedido(context, db, orderId, motivo, semMotivo = null) {
                                        fechou = true
                                        executionState?.markCommitted()
                                        updateScreenAfterSave {
                                            clearPendingAction()
                                            onDismiss()
                                        }
                                    }
                                }
                            } catch (notice: FeedbackNotice) {
                                if (!fechou) throw notice
                                depoisDeFechar = notice
                                ""
                            }
                        }
                        depoisDeFechar?.let { throw it }
                        feito
                    }
                }
            },
            onVoltar = { confirmCancel = false },
        )
    }

    if (trocandoPagamento && order.status == OrderStatus.DELIVERED) {
        DialogoOpcoesCasa(
            titulo = "Como o cliente pagou?",
            descricao = "No pedido está: ${nomeDoPagamento(order.paymentMethod)}.",
            opcoes = listOf(PaymentMethod.PIX, PaymentMethod.CARD, PaymentMethod.CASH).map { forma ->
                OpcaoDialogoCasa(nomeDoPagamento(forma), preenchido = forma == order.paymentMethod) {
                    // Zera antes de gravar: o segundo toque no mesmo quadro não dispara outra gravação.
                    if (trocandoPagamento && !host.busy) {
                        trocandoPagamento = false
                        if (forma != order.paymentMethod) runOrderTransition(
                            target = OrderStatus.DELIVERED,
                            closeOnSuccess = false,
                            successMessage = { "Pronto: ficou em ${nomeDoPagamento(it.paymentMethod)}. O total do dia não muda." },
                            acao = "pagamento",
                            change = { orderStore.trocarPagamento(orderId, forma) },
                        )
                    }
                }
            },
            habilitado = !host.busy,
            onCancelar = { trocandoPagamento = false },
        )
    }

    if (confirmBlock && orderBinding != null && !orderBinding.blocked) {
        val conversationIdToBlock = orderBinding.conversationId
        BlockConfirmationDialog(
            name = sheet.card.customerName,
            busy = host.busy,
            onConfirm = {
                confirmBlock = false
                clearNotice()
                startPendingAction(acao = "block", closeOnSuccess = false)
                host.execute {
                    runInsideOverlay(
                        onError = { message ->
                            clearPendingAction()
                            showNotice(message, isWarning = true)
                        },
                    ) {
                        val blocked = finishDespiteRotation {
                            ConversationBindings(
                                db,
                                onLeftWaiting = { StoreRequestAlerts(context).ownerReturned(it) },
                                onLabelBlockedConfirmations = { clientId, confirmations ->
                                    recordUnsentConfirmationWarning(db, messagingSettings, clientId, confirmations)
                                },
                            ).block(conversationIdToBlock)
                        }
                        if (!blocked) {
                            throw FeedbackNotice(ORDER_CONVERSATION_NOT_FOUND)
                        }
                        executionState?.markCommitted()
                        val aviso = "Conversa bloqueada. Para desbloquear, abra Clientes › Bloqueados."
                        val atualizou = updateScreenAfterSave {
                            clearPendingAction()
                            showNotice(aviso, isWarning = false)
                        }
                        if (atualizou) "" else aviso
                    }
                }
            },
            onDismiss = { if (!busyNow) confirmBlock = false },
        )
    }
}

@Composable
private fun AvisoDaAcao(message: String, isWarning: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isWarning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = if (isWarning) LiveRegionMode.Assertive else LiveRegionMode.Polite },
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = if (isWarning) MaterialTheme.colorScheme.onErrorContainer else BarberColors.OkText,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun AvisosCriticosDoPedido(
    temRecado: Boolean,
    avisoPix: String?,
    avisoDocumento: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (temRecado) OrderMessageNotice()
        avisoPix?.let { AvisoAmareloDaFolha(it, verticalPadding = 8.dp) }
        avisoDocumento?.let { AvisoAmareloDaFolha(it, verticalPadding = 8.dp) }
    }
}

@Composable
private fun AvisoAmareloDaFolha(
    texto: String,
    verticalPadding: Dp = 10.dp,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SheetWarningBg,
        border = BorderStroke(1.dp, SheetWarningBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = texto,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = SheetWarningText,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = verticalPadding),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrderStepsStrip(steps: List<Pair<String, StepState>>) {
    val largeFont = LocalDensity.current.fontScale > 1.3f
    if (largeFont) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            steps.forEach { (label, state) ->
                OrderStepPill(label = label, state = state)
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            steps.forEach { (label, state) ->
                OrderStepPill(
                    label = label,
                    state = state,
                    // Largura pelo tamanho da palavra: partes iguais cortavam "Em preparo" em celular comum.
                    modifier = Modifier.weight(label.length + 4f),
                )
            }
        }
    }
}

@Composable
private fun OrderStepPill(
    label: String,
    state: StepState,
    modifier: Modifier = Modifier,
) {
    val (bgColor, textColor, text) = when (state) {
        StepState.DONE -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            BarberColors.OkText,
            "✓ $label",
        )
        StepState.CURRENT -> Triple(
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.onPrimary,
            label,
        )
        StepState.TODO -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            label,
        )
    }
    Surface(
        shape = CircleShape,
        color = bgColor,
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                letterSpacing = 0.sp,
                fontWeight = if (state == StepState.CURRENT) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = textColor,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun BotaoAvisarCliente(habilitado: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = habilitado,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = SheetSoftPinkBg,
            contentColor = MaterialTheme.colorScheme.primary,
            disabledContainerColor = SheetSoftPinkDisabledBg,
            disabledContentColor = SheetSoftPinkDisabledText,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Text(
            text = "Avisar cliente",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            textAlign = TextAlign.Center,
        )
    }
}
