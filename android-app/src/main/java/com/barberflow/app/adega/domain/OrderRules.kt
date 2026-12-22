package com.barberflow.app.adega.domain

data class OrderRuleInput(
    val draft: OrderDraft,
    val catalog: CatalogSnapshot,
    val settings: StoreSettings,
    val storeStatus: StoreStatus,
    val neighborhood: Neighborhood?,
    val customer: CustomerProfile?,
    val isNewCustomer: Boolean,
    /**
     * Pedidos do cliente que NÃO estão fechados, como o banco os devolve (sem filtro de idade). Quem decide quais contam
     * para o limite é [OpenOrderPolicy] (aberto há menos de 12 h), com o relógio de [now]: a regra mora num lugar só.
     */
    val openOrders: List<Order>,
    /** Hora da gravação (epoch ms): o relógio do limite de 12 h. */
    val now: Long,
)

data class PricedLine(
    val offer: MenuOffer,
    val quantity: Int,
    val lineTotalCents: Long,
    val depositLineTotalCents: Long,
)

data class OrderQuote(
    val lines: List<PricedLine>,
    val subtotalCents: Long,
    val depositTotalCents: Long,
    val deliveryFeeCents: Long,
    val totalCents: Long,
    val containsAlcohol: Boolean,
    val needsBottleExchange: Boolean,
)

sealed interface PricingOutcome {
    data class Priced(
        val lines: List<PricedLine>,
        val neighborhood: Neighborhood,
        val subtotalCents: Long,
        val depositTotalCents: Long,
        val deliveryFeeCents: Long,
        val totalCents: Long,
        val containsAlcohol: Boolean,
        val needsBottleExchange: Boolean,
        val pixPrepayRequired: Boolean,
    ) : PricingOutcome

    data class Rejected(val reason: OrderRejection) : PricingOutcome
}

/**
 * Regras puras de aceite e precificação de um pedido. Nunca lança exceção por entrada inválida:
 * avalia as checagens na ordem contratada e devolve a primeira recusa.
 */
object OrderRules {
    const val MAX_LINES = 30
    const val MAX_KEY_CHARS = 64
    const val MAX_TEXT_CHARS = 240

    fun price(input: OrderRuleInput): PricingOutcome {
        val draft = input.draft
        val settings = input.settings

        val customer = input.customer
        // Recusa clientId em branco também, de forma conservadora.
        if (customer == null || draft.clientId.isBlank() || customer.clientId != draft.clientId || customer.anonymizedAt != null) {
            return PricingOutcome.Rejected(OrderRejection.UnknownClient)
        }

        // Recusa chave composta só de espaços para respeitar Order.id.isNotBlank().
        if (draft.orderKey.isBlank() || draft.orderKey.length > MAX_KEY_CHARS) {
            return PricingOutcome.Rejected(OrderRejection.InvalidDraft("orderKey"))
        }

        // Comprimento medido no texto bruto (mais conservador que após trim).
        if (draft.deliveryAddress.trim().isEmpty() || draft.deliveryAddress.length > MAX_TEXT_CHARS) {
            return PricingOutcome.Rejected(OrderRejection.InvalidDraft("deliveryAddress"))
        }

        if (draft.deliveryReference.length > MAX_TEXT_CHARS) {
            return PricingOutcome.Rejected(OrderRejection.InvalidDraft("deliveryReference"))
        }

        val cashChange = draft.cashChangeForCents
        if (cashChange != null && (draft.paymentMethod != PaymentMethod.CASH || cashChange < 0L)) {
            return PricingOutcome.Rejected(OrderRejection.InvalidDraft("cashChangeForCents"))
        }

        if (draft.items.isEmpty()) {
            return PricingOutcome.Rejected(OrderRejection.EmptyCart)
        }

        if (draft.items.size > MAX_LINES) {
            return PricingOutcome.Rejected(OrderRejection.TooManyLines(draft.items.size, MAX_LINES))
        }

        if (!input.storeStatus.open) {
            // Fallback conservador se StoreStatus vier fechado com closedReason nulo.
            val reason = input.storeStatus.closedReason ?: StoreClosedReason.MANUALLY_CLOSED
            return PricingOutcome.Rejected(OrderRejection.StoreClosed(reason))
        }

        // Rede de segurança do limite (o aviso de verdade vem no menu da conversa): número novo = 1 pedido em
        // andamento; cliente conhecido = sem limite; aberto há 12 h ou mais não conta. `maxOpenOrdersPerClient` é legado.
        val countingOpen = OpenOrderPolicy.countingOpenOrders(input.openOrders, input.now)
        if (OpenOrderPolicy.blocksNewOrder(input.isNewCustomer, countingOpen.size)) {
            return PricingOutcome.Rejected(
                OrderRejection.TooManyOpenOrders(
                    open = countingOpen.size,
                    max = OpenOrderPolicy.NEW_CUSTOMER_OPEN_ORDER_LIMIT,
                    orderNumber = countingOpen.first().orderNumber,
                ),
            )
        }

        val neighborhood = input.neighborhood
        if (neighborhood == null || !neighborhood.active || neighborhood.id != draft.neighborhoodId) {
            return PricingOutcome.Rejected(OrderRejection.NeighborhoodUnavailable(draft.neighborhoodId))
        }

        // "Estoque acabando": gelada e natural da MESMA embalagem dividem a mesma contagem, então o pedido é somado por
        // embalagem (Long: as quantidades ainda não foram validadas). Contagem desligada (null) nunca recusa nada.
        val requestedByVariant = HashMap<String, Long>()
        for (item in draft.items) {
            requestedByVariant.merge(item.variantId, item.quantity.toLong(), Long::plus)
        }

        val resolved = ArrayList<ResolvedLine>(draft.items.size)
        for (item in draft.items) {
            if (item.quantity !in 1..settings.maxUnitsPerItem) {
                return PricingOutcome.Rejected(
                    OrderRejection.InvalidQuantity(
                        productId = item.productId,
                        variantId = item.variantId,
                        quantity = item.quantity,
                        max = settings.maxUnitsPerItem,
                    ),
                )
            }
            val requested = requestedByVariant.getValue(item.variantId).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val offer = input.catalog.offer(item.productId, item.variantId, item.temperature)
                ?: return PricingOutcome.Rejected(
                    // Esgotada pela contagem (e só por ela): quem vendeu a última foi outro pedido, não é "em falta".
                    if (input.catalog.offerIncludingSoldOut(item.productId, item.variantId, item.temperature) != null) {
                        OrderRejection.StockShortage(
                            productId = item.productId,
                            variantId = item.variantId,
                            requested = requested,
                            available = 0,
                        )
                    } else {
                        OrderRejection.ItemUnavailable(
                            productId = item.productId,
                            variantId = item.variantId,
                            temperature = item.temperature,
                        )
                    },
                )
            val counted = offer.variant.stockCount
            if (counted != null && requested > counted) {
                return PricingOutcome.Rejected(
                    OrderRejection.StockShortage(
                        productId = item.productId,
                        variantId = item.variantId,
                        requested = requested,
                        available = counted,
                    ),
                )
            }
            if (item.expectedUnitPriceCents != offer.unitPriceCents) {
                return PricingOutcome.Rejected(
                    OrderRejection.PriceChanged(
                        productId = item.productId,
                        variantId = item.variantId,
                        temperature = item.temperature,
                        expectedUnitPriceCents = item.expectedUnitPriceCents,
                        currentUnitPriceCents = offer.unitPriceCents,
                    ),
                )
            }
            resolved.add(ResolvedLine(offer = offer, quantity = item.quantity))
        }

        val containsAlcohol = resolved.any { it.offer.product.isAlcoholic }
        if (containsAlcohol && customer.age18ConfirmedAt == null) {
            return PricingOutcome.Rejected(OrderRejection.AgeNotConfirmed)
        }

        if (containsAlcohol && !input.storeStatus.alcoholAllowed) {
            return PricingOutcome.Rejected(OrderRejection.AlcoholCutoff)
        }

        val hasDepositLine = resolved.any { it.offer.variant.hasReturnableDeposit }
        if (hasDepositLine && draft.customerBringsDeposit == null) {
            return PricingOutcome.Rejected(OrderRejection.DepositAnswerMissing)
        }

        val totals = quote(
            lines = resolved.map { it.offer to it.quantity },
            customerBringsDeposit = draft.customerBringsDeposit,
            deliveryFeeCents = neighborhood.deliveryFeeCents,
        )
        // Troco acima do teto também é valor fora do pedido: mesma recusa de estouro.
        if (totals == null || (cashChange != null && !Cents.isValid(cashChange))) {
            return PricingOutcome.Rejected(OrderRejection.AmountOverflow)
        }

        if (totals.subtotalCents < settings.minOrderCents) {
            return PricingOutcome.Rejected(
                OrderRejection.BelowMinimum(totals.subtotalCents, settings.minOrderCents),
            )
        }

        if (!settings.accepts(draft.paymentMethod)) {
            return PricingOutcome.Rejected(OrderRejection.PaymentNotAccepted(draft.paymentMethod))
        }

        val pixPrepayRequired = settings.newNumberPixFirst && input.isNewCustomer
        if (pixPrepayRequired && draft.paymentMethod != PaymentMethod.PIX) {
            return PricingOutcome.Rejected(OrderRejection.PixPrepayRequired)
        }

        if (cashChange != null && cashChange <= totals.totalCents) {
            return PricingOutcome.Rejected(OrderRejection.InsufficientCash(totals.totalCents, cashChange))
        }

        if (draft.expectedTotalCents != totals.totalCents) {
            return PricingOutcome.Rejected(OrderRejection.TotalChanged(draft.expectedTotalCents, totals.totalCents))
        }

        return PricingOutcome.Priced(
            lines = totals.lines,
            neighborhood = neighborhood,
            subtotalCents = totals.subtotalCents,
            depositTotalCents = totals.depositTotalCents,
            deliveryFeeCents = totals.deliveryFeeCents,
            totalCents = totals.totalCents,
            containsAlcohol = containsAlcohol,
            needsBottleExchange = totals.needsBottleExchange,
            pixPrepayRequired = pixPrepayRequired,
        )
    }

    /**
     * A ÚNICA fórmula do total do pedido (telas PAYMENT, CHANGE e REVIEW da conversa e a gravação):
     * subtotal = Σ preço × quantidade; casco = Σ casco × quantidade só quando o cliente NÃO tem casco
     * ([customerBringsDeposit] == false); total = subtotal + casco + taxa. Devolve null em estouro
     * (ArithmeticException ou qualquer valor acima de [Cents.MAX]) ou quantidade < 1.
     */
    fun quote(lines: List<Pair<MenuOffer, Int>>, customerBringsDeposit: Boolean?, deliveryFeeCents: Long): OrderQuote? {
        if (!Cents.isValid(deliveryFeeCents) || lines.any { it.second < 1 }) return null
        return try {
            val priced = lines.map { (offer, quantity) ->
                val lineTotal = Cents.times(offer.unitPriceCents, quantity)
                val depositLine = if (offer.variant.hasReturnableDeposit && customerBringsDeposit == false) {
                    Cents.times(offer.depositUnitCents, quantity)
                } else {
                    0L
                }
                PricedLine(offer, quantity, lineTotal, depositLine)
            }
            val subtotal = Cents.sum(priced.map { it.lineTotalCents })
            val deposit = Cents.sum(priced.map { it.depositLineTotalCents })
            val total = Cents.sum(listOf(subtotal, deposit, deliveryFeeCents))
            val values = priced.flatMap { listOf(it.lineTotalCents, it.depositLineTotalCents) } + listOf(subtotal, deposit, total)
            if (!values.all(Cents::isValid)) return null
            val hasDeposit = priced.any { it.offer.variant.hasReturnableDeposit }
            OrderQuote(
                lines = priced,
                subtotalCents = subtotal,
                depositTotalCents = deposit,
                deliveryFeeCents = deliveryFeeCents,
                totalCents = total,
                containsAlcohol = priced.any { it.offer.product.isAlcoholic },
                needsBottleExchange = hasDeposit && customerBringsDeposit == true,
            )
        } catch (_: ArithmeticException) {
            null
        }
    }

    private data class ResolvedLine(
        val offer: MenuOffer,
        val quantity: Int,
    )

}
