package com.barberflow.app.adega.domain

import com.barberflow.app.cardapio.Recebimento

/**
 * Fila do pedido: novo → aceito → saiu → entregue; cancelar vale até antes de entregar.
 * Entregue e cancelado são finais. Só o entregue por engano volta, no mesmo dia da casa, por `OrderStore.voltarParaAFila`.
 */
enum class OrderStatus {
    NEW, ACCEPTED, OUT_FOR_DELIVERY, DELIVERED, CANCELLED;

    /** Pedido "em andamento": conta no limite por cliente e responde ao STATUS. */
    val isOpen: Boolean get() = this == NEW || this == ACCEPTED || this == OUT_FOR_DELIVERY

    /** Entra no caixa do dia (§7-bis): só aceitos, saídos e entregues. NEW pode ser trote ou Pix não conferido. */
    val countsInCashier: Boolean get() = this == ACCEPTED || this == OUT_FOR_DELIVERY || this == DELIVERED

    fun canMoveTo(next: OrderStatus): Boolean = when (this) {
        NEW -> next == ACCEPTED || next == CANCELLED
        ACCEPTED -> next == OUT_FOR_DELIVERY || next == CANCELLED
        OUT_FOR_DELIVERY -> next == DELIVERED || next == CANCELLED
        DELIVERED, CANCELLED -> false
    }
}

/**
 * Pedido gravado. Tudo que é valor ou nome fica CONGELADO no instante da confirmação (D5): mudar o
 * cardápio, a taxa ou o cadastro depois não mexe no pedido. Depois do APAGAR (LGPD) os campos de
 * pessoa ficam vazios e [clientId] nulo, mas os valores continuam (o caixa do dia não muda).
 * [id] é a `orderKey` da conversa (idempotência).
 */
data class Order(
    val id: String,
    val orderNumber: Int,
    val clientId: String?,
    val conversationId: String?,
    val status: OrderStatus,
    val subtotalCents: Long,
    val depositTotalCents: Long,
    val deliveryFeeCents: Long,
    val totalCents: Long,
    val paymentMethod: PaymentMethod,
    val cashChangeForCents: Long?,
    val pixPrepayRequired: Boolean,
    val neighborhoodId: String?,
    val neighborhoodName: String,
    val deliveryAddress: String,
    val deliveryReference: String,
    val hasLocationPin: Boolean,
    val customerNameSnapshot: String,
    val customerPhoneSnapshot: String,
    val isNewCustomer: Boolean,
    val containsAlcohol: Boolean,
    val age18ConfirmedAt: Long?,
    val needsBottleExchange: Boolean,
    val estimatedDeliveryLabel: String,
    val createdAt: Long,
    val acceptedAt: Long? = null,
    val dispatchedAt: Long? = null,
    val deliveredAt: Long? = null,
    val cancelledAt: Long? = null,
    val cancelReason: String? = null,
    val recebimento: Recebimento = Recebimento.ENTREGA,
    val observacao: String = "",
    /** Previsão dita ao cliente, em hora do relógio. `null` nos pedidos antigos. */
    val previsaoDe: Long? = null,
    val previsaoAte: Long? = null,
) {
    init {
        require(id.isNotBlank() && orderNumber >= 1) { "pedido sem identidade" }
        require(listOf(subtotalCents, depositTotalCents, deliveryFeeCents, totalCents).all(Cents::isValid)) { "valor inválido" }
        require(totalCents == Cents.sum(listOf(subtotalCents, depositTotalCents, deliveryFeeCents))) { "total não fecha" }
        require(cashChangeForCents == null || (paymentMethod == PaymentMethod.CASH && cashChangeForCents > totalCents)) { "troco inválido" }
        require(createdAt >= 0L) { "data inválida" }
    }

    /** Quanto o entregador leva de troco (null = sem troco). */
    val changeDueCents: Long? get() = cashChangeForCents?.let { it - totalCents }
}

/**
 * Item congelado. `lineTotalCents = unitPriceCents × quantity`; o casco por unidade fica registrado
 * mesmo quando o cliente traz casco, mas só é cobrado ([depositLineTotalCents] > 0) quando
 * [customerBringsDeposit] == false.
 */
data class OrderItem(
    val id: String,
    val orderId: String,
    val productId: String?,
    val variantId: String?,
    val productNameSnapshot: String,
    val variantLabelSnapshot: String,
    val temperature: Temperature,
    val quantity: Int,
    val unitPriceCents: Long,
    val lineTotalCents: Long,
    val isAlcoholicSnapshot: Boolean,
    val hasReturnableDepositSnapshot: Boolean,
    val customerBringsDeposit: Boolean?,
    val depositUnitCentsSnapshot: Long,
    val depositLineTotalCents: Long,
    /** A linha do restaurante como o cliente escolheu, para a cozinha e para "Repetir o último". `null` nos itens antigos. */
    val detailsJson: String? = null,
) {
    init {
        require(id.isNotBlank() && orderId.isNotBlank()) { "item sem identidade" }
        require(quantity >= 1) { "quantidade inválida" }
        require(Cents.isValid(unitPriceCents) && Cents.isValid(depositUnitCentsSnapshot)) { "valor inválido" }
        require(lineTotalCents == Cents.times(unitPriceCents, quantity)) { "linha não fecha" }
        val expectedDeposit = if (hasReturnableDepositSnapshot && customerBringsDeposit == false)
            Cents.times(depositUnitCentsSnapshot, quantity) else 0L
        require(depositLineTotalCents == expectedDeposit) { "casco não fecha" }
    }
}

/** Pedido cancelado nas últimas 24 h ainda é assunto: o Pix pode ter de voltar para o cliente. */
const val CANCELADO_AINDA_EH_ASSUNTO_MS: Long = 24 * 3_600_000L

/** Por quanto tempo o cancelamento ainda é notícia para quem escreve sem perguntar dele. Com Pix pode haver dinheiro a devolver, e vale um dia. */
const val CANCELADO_AINDA_EH_NOTICIA_MS: Long = 4 * 3_600_000L

fun Order.canceladoDesde(since: Long): Boolean = status == OrderStatus.CANCELLED && (cancelledAt ?: 0L) >= since

data class OrderWithItems(val order: Order, val items: List<OrderItem>)

/** Uma linha do carrinho como o cliente viu na revisão. */
data class OrderDraftItem(
    val productId: String,
    val variantId: String,
    val temperature: Temperature,
    val quantity: Int,
    val expectedUnitPriceCents: Long,
)

/**
 * O que a conversa manda gravar quando o cliente responde "1 Confirmar pedido". Não valida no
 * construtor: quem valida é a regra do pedido, que devolve [OrderRejection] em vez de lançar.
 * Nome, telefone e 18+ NÃO vêm daqui: saem do cadastro do cliente na hora de gravar.
 * [customerBringsDeposit] = resposta única do casco (null quando nenhum item tem casco).
 * [cashChangeForCents] = "troco para quanto" (só dinheiro; null = sem troco).
 * [expectedTotalCents] = o total mostrado na revisão; se o total recalculado for outro, recusa.
 */
data class OrderDraft(
    val orderKey: String,
    val clientId: String,
    val conversationId: String?,
    val items: List<OrderDraftItem>,
    val customerBringsDeposit: Boolean?,
    val neighborhoodId: String,
    val deliveryAddress: String,
    val deliveryReference: String = "",
    val hasLocationPin: Boolean = false,
    val paymentMethod: PaymentMethod,
    val cashChangeForCents: Long? = null,
    val expectedTotalCents: Long,
)

/** Por que o pedido não foi gravado. A conversa traduz cada um numa mensagem (Fase 3). */
sealed interface OrderRejection {
    /** Cliente inexistente ou já apagado (LGPD). */
    data object UnknownClient : OrderRejection
    /** Campo estrutural ruim: chave vazia, endereço vazio ou longo demais, troco em não-dinheiro. */
    data class InvalidDraft(val field: String) : OrderRejection
    data object EmptyCart : OrderRejection
    data class TooManyLines(val lines: Int, val max: Int) : OrderRejection
    data class StoreClosed(val reason: StoreClosedReason) : OrderRejection
    /**
     * Número novo que já tem [open] pedido(s) em andamento (limite [max]). [orderNumber] = o mais recente deles, para a
     * conversa dizer "Seu pedido *#12* ainda está em andamento".
     */
    data class TooManyOpenOrders(val open: Int, val max: Int, val orderNumber: Int? = null) : OrderRejection
    data class NeighborhoodUnavailable(val neighborhoodId: String) : OrderRejection
    data class InvalidQuantity(val productId: String, val variantId: String, val quantity: Int, val max: Int) : OrderRejection
    data class ItemUnavailable(val productId: String, val variantId: String, val temperature: Temperature) : OrderRejection
    /**
     * "Estoque acabando": a embalagem tem contagem ligada e restam menos unidades do que o carrinho pede
     * (outro cliente confirmou antes). [available] pode ser 0.
     */
    data class StockShortage(
        val productId: String,
        val variantId: String,
        val requested: Int,
        val available: Int,
    ) : OrderRejection
    data class PriceChanged(
        val productId: String,
        val variantId: String,
        val temperature: Temperature,
        val expectedUnitPriceCents: Long,
        val currentUnitPriceCents: Long,
    ) : OrderRejection
    data object AgeNotConfirmed : OrderRejection
    data object AlcoholCutoff : OrderRejection
    data object DepositAnswerMissing : OrderRejection
    data object AmountOverflow : OrderRejection
    data class BelowMinimum(val subtotalCents: Long, val minimumCents: Long) : OrderRejection
    data class PaymentNotAccepted(val method: PaymentMethod) : OrderRejection
    /** Loja com "número novo paga Pix antes" ligado e cliente novo escolheu outra forma. */
    data object PixPrepayRequired : OrderRejection
    /** "Troco para" menor ou igual ao total. */
    data class InsufficientCash(val totalCents: Long, val cashChangeForCents: Long) : OrderRejection
    /** Taxa, casco ou outro valor mudou: o total recalculado não é o que o cliente viu. */
    data class TotalChanged(val expectedTotalCents: Long, val currentTotalCents: Long) : OrderRejection
    /** A mesma `orderKey` já gravou um pedido diferente (outro cliente ou outro carrinho). */
    data object OrderKeyConflict : OrderRejection
}

sealed interface CreateOrderResult {
    data class Created(val order: OrderWithItems) : CreateOrderResult
    /** Repetição da mesma confirmação (mesma chave, mesmo cliente, mesmo carrinho): devolve o já gravado. */
    data class AlreadyCreated(val order: OrderWithItems) : CreateOrderResult
    data class Rejected(val reason: OrderRejection) : CreateOrderResult
}

sealed interface StatusChangeResult {
    data class Moved(val order: Order) : StatusChangeResult
    /** Já estava no status pedido (toque duplo): nada muda. */
    data class Unchanged(val order: Order) : StatusChangeResult
    data object NotFound : StatusChangeResult
    data class NotAllowed(val from: OrderStatus, val to: OrderStatus) : StatusChangeResult
}
