package com.barberflow.app.adega.ui

import com.barberflow.app.adega.conversation.PedidoCodec
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.OrdersTodaySummary
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.adega.domain.formasDivididas
import com.barberflow.app.adega.domain.horaDoEncerramento
import com.barberflow.app.adega.domain.summarizeOrders
import com.barberflow.app.adega.domain.TaxasDeEntrega
import com.barberflow.app.adega.domain.taxasDeEntrega
import com.barberflow.app.adega.domain.temParteNoPix
import com.barberflow.app.clientesconversas.formatDiaMesCurto
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.cardapio.ParteDoPreparo
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.detalheDaLinha
import com.barberflow.app.cardapio.hora
import com.barberflow.app.cardapio.preparoDaLinha
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.data.HandoffRow
import com.barberflow.app.data.MessagingBindingEntity
import java.time.Instant
import java.time.ZoneId

private const val MILLIS_PER_MINUTE = 60_000L
private const val DEFAULT_CUSTOMER_NAME = "Cliente"
internal const val ORDER_MESSAGE_NOTICE = "O cliente mandou outra mensagem. Leia no WhatsApp."

/**
 * Recado do cliente (`handoff:`) mais novo que o pedido e ainda sem resposta da casa.
 * Não usa `attentionReason`, porque o "0" do cliente limpa esse campo sem a casa ter lido o recado.
 */
internal fun pedidoTemRecadoSemResposta(
    createdAt: Long,
    status: OrderStatus,
    ultimoHandoffEm: Long?,
    pausedAt: Long,
    automationSince: Long,
): Boolean =
    // Vale também quando o pedido já saiu para entrega, para a casa ver recados de portaria ou endereço na rua.
    status.isOpen &&
        ultimoHandoffEm != null &&
        ultimoHandoffEm > createdAt &&
        pausedAt < ultimoHandoffEm &&
        automationSince < ultimoHandoffEm

/** Maior hora de `handoff:` por conversa entre as linhas da fila (ignora `wait:`, comprovante e outras chaves). */
internal fun ultimosHandoffsPorConversa(rows: List<HandoffRow>): Map<String, Long> = buildMap {
    for (row in rows) {
        val at = HumanWaiting.handoffTime(row.conversationId, row.deduplicationKey) ?: continue
        val prev = get(row.conversationId)
        if (prev == null || at > prev) put(row.conversationId, at)
    }
}

/**
 * Recado mais novo da conversa. Áudio e foto não chamam a casa por `handoff:`, só marcam a conversa, e muito cliente manda a mudança
 * por áudio. O comprovante de Pix tem aviso próprio e fica de fora.
 */
internal fun ultimoRecadoEm(binding: MessagingBindingEntity, handoffs: Map<String, Long>): Long? = listOfNotNull(
    handoffs[binding.conversationId],
    binding.attentionAt?.takeIf { binding.attentionReason == AttentionReason.MEDIA.name },
).maxOrNull()

/** Ids dos pedidos com recado sem resposta, seguindo a ligação exata pedido ↔ conversa (`order.conversationId`). */
internal fun pedidosComRecadoSemResposta(
    orders: List<Order>,
    bindings: List<MessagingBindingEntity>,
    handoffRows: List<HandoffRow>,
): Set<String> {
    val handoffs = ultimosHandoffsPorConversa(handoffRows)
    val byConversation = bindings.associateBy { it.conversationId }
    return orders.asSequence()
        .filter { o ->
            val b = o.conversationId?.let(byConversation::get) ?: return@filter false
            pedidoTemRecadoSemResposta(o.createdAt, o.status, ultimoRecadoEm(b, handoffs), b.pausedAt, b.automationSince)
        }
        .mapTo(HashSet()) { it.id }
}

internal enum class OrderBadge(val text: String) {
    PICKUP("RETIRADA NA CASA"),
    NEW_CUSTOMER("CLIENTE NOVO"),
    CHECK_ID("CONFERIR DOCUMENTO"),
    BOTTLE_EXCHANGE("TROCAR CASCO"),
    PIX_CHECK("PIX — CONFERIR NO BANCO"),
    LOCATION("LOCALIZAÇÃO NA CONVERSA"),
    /** O mesmo cliente já tinha outro pedido em andamento quando este chegou; o texto leva o número: [orderBadgeText]. */
    OTHER_OPEN_ORDER("OUTRO PEDIDO ABERTO"),
}

internal enum class OrderAction {
    ACCEPT,
    REJECT,
    DISPATCH,
    DELIVER,
    CANCEL,
    NOTIFY_CUSTOMER,
    SEND_TO_COURIER,
    SEND_TO_KITCHEN,
}

internal val Order.isPickup: Boolean get() = recebimento == Recebimento.RETIRADA

internal data class OrderCardModel(
    val orderId: String,
    val header: String,
    val statusLabel: String,
    val customerName: String,
    val itemLines: List<String>,
    val addressLine: String,
    val paymentChip: String,
    val badges: List<OrderBadge>,
    /** Número do outro pedido que estava em andamento do mesmo cliente quando este chegou (null = nenhum). */
    val otherOpenOrderNumber: Int? = null,
    val totalText: String,
    val actions: List<OrderAction>,
    /** O que o cliente escreveu ("cortar em 12"). Vai em destaque: é o que mais se perde na correria. */
    val note: String? = null,
    /** "Prometido até 12:25" até sair; na rua, só depois da hora: "Prometido até 12h25. Já chegou?". */
    val promise: String? = null,
    val late: Boolean = false,
    /** Cada "SEM ..." do pedido; quando há mais de um item, leva a quantidade e o nome dele na frente ("1× Yakisoba: SEM camarão"). */
    val trocas: List<String> = emptyList(),
) {
    /** Texto da etiqueta; "OUTRO PEDIDO ABERTO" leva o número do outro pedido ("OUTRO PEDIDO ABERTO: #12"). */
    fun badgeText(badge: OrderBadge): String =
        if (badge == OrderBadge.OTHER_OPEN_ORDER && otherOpenOrderNumber != null) {
            "${badge.text}: #$otherOpenOrderNumber"
        } else {
            badge.text
        }
}

internal enum class StepState { DONE, CURRENT, TODO }

internal data class OrderSheetModel(
    val card: OrderCardModel,
    val steps: List<Pair<String, StepState>>,
    val lines: List<Pair<String, String>>,
    /** O que vai em cada item, na ordem das primeiras [lines]. Vazio nos itens sem escolha. */
    val details: List<List<ParteDoPreparo>>,
    val totalText: String,
    val addressBlock: String,
    val paymentLine: String,
    val documentWarning: String?,
    /** Enquanto dá para mandar ao entregador: tocar no botão leva a casa para o WhatsApp, e um aviso que só nascesse depois ninguém leria. */
    val locationReminder: String?,
    val primaryAction: OrderAction?,
)

internal data class CashierCardModel(
    val orderCount: Int,
    val totalText: String,
    val breakdown: String,
)

internal data class OrdersBoard(
    val cashier: CashierCardModel,
    val newCount: Int,
    val queue: List<OrderWithItems>,
    val closedToday: List<OrderWithItems>,
    /** Aceitos em outro dia da casa, há mais de 12 h, que ninguém marcou como entregues. */
    val forgotten: List<Order> = emptyList(),
    /** "17 entregas · R$ 85 de taxa" do dia da casa. */
    val taxas: String? = null,
)

internal fun orderCardModel(
    order: OrderWithItems,
    nowEpochMs: Long,
    zone: ZoneId,
    otherOpenOrderNumber: Int? = null,
): OrderCardModel {
    val o = order.order
    val timeText = diaSeForOutro(o.createdAt, nowEpochMs, zone) + formatClockTime(o.createdAt, zone)
    val elapsedMinutes = if (nowEpochMs >= o.createdAt) {
        (nowEpochMs - o.createdAt) / MILLIS_PER_MINUTE
    } else {
        -1L
    }
    val header = if (elapsedMinutes in 1L..59L) {
        "#${o.orderNumber} · $timeText · há $elapsedMinutes min"
    } else {
        "#${o.orderNumber} · $timeText"
    }

    val statusLabel = when (o.status) {
        OrderStatus.NEW -> "NOVO"
        OrderStatus.ACCEPTED -> "EM PREPARO"
        OrderStatus.OUT_FOR_DELIVERY -> if (o.isPickup) "PRONTO PARA RETIRAR" else "SAIU PARA ENTREGA"
        OrderStatus.DELIVERED -> if (o.isPickup) "RETIRADO" else "ENTREGUE"
        OrderStatus.CANCELLED -> "CANCELADO"
    }

    val customerName = o.customerNameSnapshot.trim().ifEmpty { DEFAULT_CUSTOMER_NAME }
    val itemLines = order.items.map(::formatCardItemLine)

    val addressWithReference = listOf(o.deliveryAddress.trim(), o.deliveryReference.trim())
        .filter { it.isNotEmpty() }
        .joinToString(" — ")
    val addressLine = listOf(o.neighborhoodName.trim(), addressWithReference)
        .filter { it.isNotEmpty() }
        .joinToString(" · ")

    val divididas = o.formasDivididas
    val paymentChip = if (divididas.isNotEmpty()) "Pagamento dividido" else when (o.paymentMethod) {
        PaymentMethod.PIX -> "Pix"
        PaymentMethod.CARD -> "Cartão"
        PaymentMethod.CASH -> {
            val changeFor = o.cashChangeForCents
            if (changeFor != null) {
                "Dinheiro · troco p/ ${AdegaMoney.formatShort(changeFor)}"
            } else {
                "Dinheiro"
            }
        }
    }

    val badges = buildList {
        if (o.isPickup) add(OrderBadge.PICKUP)
        if (o.isNewCustomer) add(OrderBadge.NEW_CUSTOMER)
        if (o.containsAlcohol) add(OrderBadge.CHECK_ID)
        if (o.needsBottleExchange) add(OrderBadge.BOTTLE_EXCHANGE)
        if (o.temParteNoPix) add(OrderBadge.PIX_CHECK)
        if (o.hasLocationPin) add(OrderBadge.LOCATION)
        if (otherOpenOrderNumber != null) add(OrderBadge.OTHER_OPEN_ORDER)
    }

    val actions = when (o.status) {
        OrderStatus.NEW -> listOf(OrderAction.REJECT, OrderAction.ACCEPT)
        OrderStatus.ACCEPTED -> listOfNotNull(OrderAction.DISPATCH, OrderAction.SEND_TO_KITCHEN, OrderAction.SEND_TO_COURIER.takeUnless { o.isPickup }, OrderAction.CANCEL)
        OrderStatus.OUT_FOR_DELIVERY -> listOfNotNull(
            OrderAction.DELIVER,
            OrderAction.NOTIFY_CUSTOMER,
            OrderAction.SEND_TO_COURIER.takeUnless { o.isPickup },
            OrderAction.CANCEL,
        )
        OrderStatus.DELIVERED, OrderStatus.CANCELLED -> emptyList()
    }

    val until = o.previsaoAte?.takeIf { o.status == OrderStatus.NEW || o.status == OrderStatus.ACCEPTED }
    val late = until != null && nowEpochMs > until
    // O entregador já saiu: não é atraso da cozinha, é a casa lembrar de conferir e tocar em "Entregue".
    val jaChegou = o.previsaoAte?.takeIf { o.status == OrderStatus.OUT_FOR_DELIVERY && !o.isPickup && nowEpochMs > it }
        ?.let { "Prometido até ${hora(Instant.ofEpochMilli(it), zone)}. Já chegou?" }

    val trocas = order.items.flatMap { item ->
        trocasEscritas(item).map { if (order.items.size > 1) "${item.quantity}× ${nomeEscrito(item)}: $it" else it }
    }

    return OrderCardModel(
        orderId = o.id,
        header = header,
        statusLabel = statusLabel,
        customerName = customerName,
        itemLines = itemLines,
        addressLine = addressLine,
        paymentChip = paymentChip,
        badges = badges,
        otherOpenOrderNumber = otherOpenOrderNumber,
        totalText = AdegaMoney.format(o.totalCents),
        actions = actions,
        note = o.observacao.trim().ifEmpty { null },
        promise = until?.let {
            // Pedido feito às 8h para as 11h: sem o começo da faixa, a cozinha acharia que é para agora.
            val from = o.previsaoDe?.takeIf { de -> de < it && !late }
            (if (late) "ATRASADO: prometido " else "Prometido ") + (if (from == null) "até " else "entre ${formatClockTime(from, zone)} e ") + formatClockTime(it, zone)
        } ?: jaChegou,
        late = late,
        trocas = trocas,
    )
}

/** Diz para quem manda: só "mandar" soava como avisar o cliente. */
internal fun rotuloDeAceitar(mandaParaCozinha: Boolean): String = if (mandaParaCozinha) "Aceitar e mandar para a cozinha" else "Aceitar"

/**
 * O botão grande da folha troca de "Saiu para entrega" para "Entregue" no mesmo lugar, em milissegundos: o segundo toque da pressa
 * encerraria o pedido por engano.
 */
internal fun toqueRepetido(agora: Long, mudouEm: Long?): Boolean = mudouEm != null && agora - mudouEm in 0 until 800

/** "Foi entregue" · "Foram retirados" · "Já saíram", conforme o que está esquecido em aberto. */
internal fun textoDosEsquecidos(pedidos: List<Order>): String = when {
    pedidos.all { it.isPickup } -> if (pedidos.size == 1) "Foi retirado" else "Foram retirados"
    pedidos.none { it.isPickup } -> if (pedidos.size == 1) "Foi entregue" else "Foram entregues"
    else -> "Já saíram"
}

internal fun orderSheetModel(order: OrderWithItems, nowEpochMs: Long, zone: ZoneId, otherOpenOrderNumber: Int? = null): OrderSheetModel {
    val o = order.order
    val card = orderCardModel(order, nowEpochMs, zone, otherOpenOrderNumber)

    val sent = if (o.isPickup) "Pronto" else "Saiu"
    val done = if (o.isPickup) "Retirado" else "Entregue"
    val steps = when (o.status) {
        OrderStatus.NEW -> listOf(
            "Novo" to StepState.CURRENT,
            "Em preparo" to StepState.TODO,
            sent to StepState.TODO,
            done to StepState.TODO,
        )
        OrderStatus.ACCEPTED -> listOf(
            "Novo" to StepState.DONE,
            "Em preparo" to StepState.CURRENT,
            sent to StepState.TODO,
            done to StepState.TODO,
        )
        OrderStatus.OUT_FOR_DELIVERY -> listOf(
            "Novo" to StepState.DONE,
            "Em preparo" to StepState.DONE,
            sent to StepState.CURRENT,
            done to StepState.TODO,
        )
        OrderStatus.DELIVERED -> listOf(
            "Novo" to StepState.DONE,
            "Em preparo" to StepState.DONE,
            sent to StepState.DONE,
            done to StepState.DONE,
        )
        OrderStatus.CANCELLED -> listOf(
            "Novo" to StepState.TODO,
            "Em preparo" to StepState.TODO,
            sent to StepState.TODO,
            done to StepState.TODO,
        )
    }

    val details = order.items.map { item -> PedidoCodec.decodeLinha(item.detailsJson)?.let(::preparoDaLinha).orEmpty() }
    val lines = buildList {
        order.items.forEachIndexed { i, item ->
            val label = if (details[i].isEmpty()) formatCardItemLine(item) else "${item.quantity}× ${nomeEscrito(item)}"
            add(label to AdegaMoney.format(item.lineTotalCents))
        }
        val neighborhood = o.neighborhoodName.trim()
        val deliveryLabel = if (neighborhood.isNotEmpty()) "Entrega $neighborhood" else "Entrega"
        if (!o.isPickup) add(deliveryLabel to AdegaMoney.format(o.deliveryFeeCents))
        if (o.depositTotalCents > 0L) {
            val chargedBottles = order.items
                .filter { it.depositLineTotalCents > 0L }
                .sumOf { it.quantity }
            val depositLabel = if (chargedBottles > 0) "Casco ($chargedBottles)" else "Casco"
            add(depositLabel to AdegaMoney.format(o.depositTotalCents))
        }
    }

    val addressBlock = buildList {
        if (o.isPickup) add("O cliente vem buscar")
        val streetAndRef = listOf(o.deliveryAddress.trim(), o.deliveryReference.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" — ")
        if (streetAndRef.isNotEmpty()) add(streetAndRef)
        val hood = o.neighborhoodName.trim()
        if (hood.isNotEmpty()) add(hood)
        if (o.hasLocationPin) add("Localização na conversa")
    }.joinToString("\n")

    val divididas = o.formasDivididas
    val noPix = if (o.isPickup) "Pix — CONFERIR NO BANCO ANTES DE ENTREGAR" else "Pix — CONFERIR NO BANCO ANTES DE SAIR"
    val noCartao = if (o.isPickup) "Cartão na maquininha" else "Cartão na maquininha (levar maquininha)"
    val paymentLine = if (!o.status.isOpen) pagamentoEncerrado(o)
    else if (divididas.isNotEmpty()) listOfNotNull(DIVIDIDO_PARA_A_CASA, noPix.takeIf { PaymentMethod.PIX in divididas }, noCartao.takeIf { PaymentMethod.CARD in divididas }).joinToString("\n")
    else when (o.paymentMethod) {
        PaymentMethod.PIX -> noPix
        PaymentMethod.CARD -> noCartao
        PaymentMethod.CASH -> {
            val changeDue = o.changeDueCents
            if (changeDue != null) {
                (if (o.isPickup) "Dinheiro · separar troco de " else "Dinheiro · levar troco de ") + AdegaMoney.format(changeDue)
            } else {
                "Dinheiro (sem troco)"
            }
        }
    }

    val documentWarning = if (o.containsAlcohol) {
        "CONFERIR DOCUMENTO com foto na ${if (o.isPickup) "retirada" else "entrega"}: tem bebida alcoólica."
    } else {
        null
    }

    val locationReminder = "O cliente mandou a localização. Encaminhe também ao entregador: ela está na conversa dele."
        .takeIf { o.hasLocationPin && OrderAction.SEND_TO_COURIER in card.actions }

    val primaryAction = when (o.status) {
        OrderStatus.NEW -> OrderAction.ACCEPT
        OrderStatus.ACCEPTED -> OrderAction.DISPATCH
        OrderStatus.OUT_FOR_DELIVERY -> OrderAction.DELIVER
        OrderStatus.DELIVERED, OrderStatus.CANCELLED -> null
    }

    return OrderSheetModel(
        card = card,
        steps = steps,
        lines = lines,
        details = details,
        totalText = AdegaMoney.format(o.totalCents),
        addressBlock = addressBlock,
        paymentLine = paymentLine,
        documentWarning = documentWarning,
        locationReminder = locationReminder,
        primaryAction = primaryAction,
    )
}

internal fun nomeDoPagamento(forma: PaymentMethod): String = when (forma) {
    PaymentMethod.PIX -> "Pix"
    PaymentMethod.CARD -> "Cartão"
    PaymentMethod.CASH -> "Dinheiro"
}

/** A folha é de quem combina com o cliente: aqui a observação ajuda. O entregador lê [OrderMessages.PAGAMENTO_DIVIDIDO]. */
private const val DIVIDIDO_PARA_A_CASA = "PAGAMENTO DIVIDIDO, veja a observação."

/** Encerrado, não há mais o que conferir, levar nem separar: fica como foi pago, ou o Pix a devolver. */
private fun pagamentoEncerrado(o: Order): String = o.formasDivididas.let { divididas ->
    when {
        divididas.isEmpty() -> pagamentoUnicoEncerrado(o)
        o.status == OrderStatus.CANCELLED && PaymentMethod.PIX in divididas -> "Pagamento dividido. Veja no banco: se caiu alguma parte no Pix, devolva pelo próprio Pix recebido."
        // A forma é a que entrou na soma do dia, e a casa pode corrigi-la.
        else -> "${nomeDoPagamento(o.paymentMethod)} (dividido, veja a observação)"
    }
}

private fun pagamentoUnicoEncerrado(o: Order): String = when (o.paymentMethod) {
    PaymentMethod.PIX -> if (o.status == OrderStatus.CANCELLED) "Pix. Veja no banco: se caiu, devolva ${AdegaMoney.format(o.totalCents)} pelo próprio Pix recebido." else "Pix"
    PaymentMethod.CARD -> if (o.status == OrderStatus.CANCELLED) "Cartão" else "Cartão na maquininha"
    PaymentMethod.CASH -> "Dinheiro" + (o.changeDueCents?.takeIf { o.status == OrderStatus.DELIVERED }?.let { " · troco de ${AdegaMoney.format(it)}" } ?: "")
}

/**
 * Início da janela de leitura da aba Pedidos: início do dia de caixa (06:00). Os abertos de dias
 * anteriores chegam por `OrderStore.observeOpenOrders()`, sem janela.
 */
internal fun ordersBoardFrom(nowEpochMs: Long, zone: ZoneId): Long {
    val businessDate = CashierDay.businessDate(nowEpochMs, zone)
    return CashierDay.window(businessDate, zone).fromEpochMs
}

/**
 * Monta o quadro da aba Pedidos:
 * - caixa calculado exclusivamente via [summarizeOrders] no dia comercial de [nowEpochMs];
 * - `queue`: todos os pedidos em aberto (mesmo os da véspera), ordenados por NEW, ACCEPTED,
 *   OUT_FOR_DELIVERY e, dentro de cada etapa, mais antigos primeiro;
 * - `closedToday`: entregues e cancelados encerrados no dia comercial atual, mais novos primeiro.
 */
internal fun buildOrdersBoard(rawOrders: List<OrderWithItems>, nowEpochMs: Long, zone: ZoneId): OrdersBoard {
    // A tela junta "abertos" e "do dia": o mesmo pedido pode vir duas vezes e não pode somar duas vezes no caixa.
    val orders = rawOrders.distinctBy { it.order.id }
    val businessDate = CashierDay.businessDate(nowEpochMs, zone)
    val window = CashierDay.window(businessDate, zone)
    val summary = summarizeOrders(orders.map { it.order }, businessDate, zone)

    val cashier = cashierCardModel(summary)

    val queue = orders
        .filter { it.order.status.isOpen }
        .sortedWith(
            compareBy<OrderWithItems>(
                { queueRank(it.order.status) },
                { it.order.createdAt },
                { it.order.orderNumber },
                { it.order.id },
            ),
        )

    val closedToday = orders
        .filter { !it.order.status.isOpen && it.order.horaDoEncerramento() in window.fromEpochMs until window.untilEpochMs }
        .sortedWith(
            compareByDescending<OrderWithItems> { it.order.createdAt }
                .thenByDescending { it.order.orderNumber }
                .thenBy { it.order.id },
        )

    return OrdersBoard(
        cashier = cashier,
        newCount = queue.count { it.order.status == OrderStatus.NEW },
        queue = queue,
        closedToday = closedToday,
        taxas = textoDasTaxas(taxasDeEntrega(orders.map { it.order }, businessDate, zone)),
        forgotten = queue.map { it.order }.filter {
            it.status != OrderStatus.NEW && it.createdAt < window.fromEpochMs && !OpenOrderPolicy.counts(it, nowEpochMs)
        },
    )
}

/** `null` = nenhuma entrega (dia só de retirada). */
internal fun textoDasTaxas(taxas: TaxasDeEntrega): String? {
    if (taxas.entregas == 0) return null
    val quantas = if (taxas.entregas == 1) "1 entrega" else "${taxas.entregas} entregas"
    return if (taxas.totalCents == 0L) "$quantas, sem taxa cobrada" else "$quantas · ${AdegaMoney.formatShort(taxas.totalCents)} de taxa"
}

internal fun cashierCardModel(summary: OrdersTodaySummary): CashierCardModel {
    fun total(como: PaymentMethod) = AdegaMoney.formatShort(summary.byPayment[como]?.totalCents ?: 0L)
    return CashierCardModel(
        orderCount = summary.cashierOrderCount,
        totalText = AdegaMoney.formatShort(summary.cashierTotalCents),
        breakdown = "Pix ${total(PaymentMethod.PIX)} · Cartão ${total(PaymentMethod.CARD)} · Dinheiro ${total(PaymentMethod.CASH)}",
    )
}

/** "ontem, " ou "20 dez, ": pedido de outro dia da casa não pode parecer de agora. A madrugada ainda é o mesmo dia. */
private fun diaSeForOutro(epochMs: Long, nowEpochMs: Long, zone: ZoneId): String {
    val dia = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
    val hoje = Instant.ofEpochMilli(nowEpochMs).atZone(zone).toLocalDate()
    return when {
        CashierDay.businessDate(epochMs, zone) >= CashierDay.businessDate(nowEpochMs, zone) || dia >= hoje -> ""
        dia == hoje.minusDays(1) -> "ontem, "
        else -> "${formatDiaMesCurto(dia)}, "
    }
}

private fun queueRank(status: OrderStatus): Int = when (status) {
    OrderStatus.NEW -> 0
    OrderStatus.ACCEPTED -> 1
    OrderStatus.OUT_FOR_DELIVERY -> 2
    OrderStatus.DELIVERED, OrderStatus.CANCELLED -> 3
}

private fun formatClockTime(epochMs: Long, zone: ZoneId): String {
    val zoned = Instant.ofEpochMilli(epochMs).atZone(zone)
    val hour = zoned.hour.toString().padStart(2, '0')
    val minute = zoned.minute.toString().padStart(2, '0')
    return "$hour:$minute"
}

/** "Carne (Pastéis)": a categoria só vem gravada quando a casa repete o nome noutra categoria. */
internal fun nomeEscrito(item: OrderItem): String =
    item.productNameSnapshot.trim() + PedidoCodec.decodeLinha(item.detailsJson)?.retrato?.categoria?.let { " ($it)" }.orEmpty()

/** As escolhas do item, escritas agora a partir da linha gravada: o pedido antigo sai como o novo. A linha que não abre fica com o texto da época. */
internal fun detalheEscrito(item: OrderItem): String =
    (PedidoCodec.decodeLinha(item.detailsJson)?.let { detalheDaLinha(it).orEmpty() } ?: item.variantLabelSnapshot).trim()

/** Cada "SEM ..." do item, sem repetir. Na pizza dividida diz de qual metade: "1/2 Calabresa SEM cebola". */
private fun trocasEscritas(item: OrderItem): List<String> {
    var metade: String? = null
    return PedidoCodec.decodeLinha(item.detailsJson)?.let(::preparoDaLinha).orEmpty().mapNotNull { parte ->
        if (!parte.troca) { metade = parte.texto.takeIf { it.startsWith("1/") }; return@mapNotNull null }
        if (parte.texto.endsWith(" em tudo")) parte.texto else listOfNotNull(metade, parte.texto).joinToString(" ")
    }.distinct()
}

private fun formatCardItemLine(item: OrderItem): String = buildString {
    val product = item.productNameSnapshot.trim()
    val variant = detalheEscrito(item)
    append(item.quantity)
    append('×')
    append(' ')
    append(nomeEscrito(item))
    if (!isRedundantVariantLabel(product, variant)) {
        append(" · ")
        append(variant)
    }
    temperatureSuffix(item.temperature)?.let { temp ->
        append(" · ")
        append(temp)
    }
}

private fun isRedundantVariantLabel(productName: String, variantLabel: String): Boolean {
    if (variantLabel.isEmpty()) return true
    if (productName.equals(variantLabel, ignoreCase = true)) return true
    if (productName.startsWith("$variantLabel ", ignoreCase = true)) return true
    if (productName.endsWith(" $variantLabel", ignoreCase = true)) return true
    return false
}

private fun temperatureSuffix(temperature: Temperature): String? = when (temperature) {
    Temperature.COLD -> "gelada"
    Temperature.NATURAL -> "natural"
    Temperature.NONE -> null
}
