package com.barberflow.app.adega.domain

import com.barberflow.app.cardapio.Recebimento
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Virada do caixa da adega às 06:00 locais (§7-bis): pedidos da madrugada (00:00–05:59) ainda
 * pertencem ao dia comercial da véspera.
 */
object CashierDay {
    const val TURNOVER_HOUR = 6

    fun businessDate(atEpochMs: Long, zone: ZoneId): LocalDate {
        val zoned = Instant.ofEpochMilli(atEpochMs).atZone(zone)
        return if (zoned.hour < TURNOVER_HOUR) zoned.toLocalDate().minusDays(1) else zoned.toLocalDate()
    }

    fun window(date: LocalDate, zone: ZoneId): CashierWindow {
        val from = date.atTime(TURNOVER_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
        val until = date.plusDays(1).atTime(TURNOVER_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
        return CashierWindow(fromEpochMs = from, untilEpochMs = until)
    }
}

/** Janela semiaberta `[fromEpochMs, untilEpochMs)` de um dia comercial. */
data class CashierWindow(
    val fromEpochMs: Long,
    val untilEpochMs: Long,
)

/** Pedido das 5h55 aceito às 6h05 é venda do dia novo: na virada ele ainda não estava em caixa nenhum. */
internal fun Order.horaDoCaixa(): Long = if (status.countsInCashier) maxOf(createdAt, acceptedAt ?: createdAt) else createdAt

/** Quando o pedido foi encerrado. Sem a data (pedido antigo), vale a hora em que foi feito. */
internal fun Order.horaDoEncerramento(): Long = maxOf(createdAt, deliveredAt ?: createdAt, cancelledAt ?: createdAt)

/**
 * Só pedido entregue no dia da casa (virando às 6h) e com cliente ainda vinculado pode voltar para a fila:
 * depois da virada o caixa daquele dia já fechou, e sem `clientId` os dados do cliente foram apagados.
 */
internal fun Order.podeVoltarParaAFila(nowEpochMs: Long, zone: ZoneId): Boolean {
    if (status != OrderStatus.DELIVERED || clientId == null) return false
    val window = CashierDay.window(CashierDay.businessDate(nowEpochMs, zone), zone)
    return horaDoEncerramento() in window.fromEpochMs until window.untilEpochMs
}

data class PaymentTotals(
    val count: Int,
    val totalCents: Long,
)

data class OrdersTodaySummary(
    val businessDate: LocalDate,
    val cashierOrderCount: Int,
    val cashierTotalCents: Long,
    val byPayment: Map<PaymentMethod, PaymentTotals>,
    val newOrderCount: Int,
    val cancelledCount: Int,
)

/** Um dia da casa que já passou: o total e, com a mesma régua, os pedidos dele (os cancelados aparecem, sem somar). */
data class DiaDeVenda(val dia: LocalDate, val resumo: OrdersTodaySummary, val pedidos: List<Order>)

internal fun diaDeVenda(orders: List<Order>, dia: LocalDate, zone: ZoneId): DiaDeVenda {
    val janela = CashierDay.window(dia, zone)
    return DiaDeVenda(
        dia = dia,
        resumo = summarizeOrders(orders, dia, zone),
        pedidos = orders
            .filter { (it.status.countsInCashier || it.status == OrderStatus.CANCELLED) && it.horaDoCaixa() in janela.fromEpochMs until janela.untilEpochMs }
            .sortedWith(compareByDescending<Order> { it.createdAt }.thenByDescending { it.orderNumber }),
    )
}

data class TaxasDeEntrega(val entregas: Int, val totalCents: Long)

/** As entregas do dia da casa e a taxa cobrada nelas, com a mesma régua de [summarizeOrders]. Retirada não conta. */
fun taxasDeEntrega(orders: List<Order>, businessDate: LocalDate, zone: ZoneId): TaxasDeEntrega {
    val window = CashierDay.window(businessDate, zone)
    val entregas = orders.filter { it.status.countsInCashier && it.recebimento == Recebimento.ENTREGA && it.horaDoCaixa() in window.fromEpochMs until window.untilEpochMs }
    return TaxasDeEntrega(entregas.size, Cents.sum(entregas.map { it.deliveryFeeCents }))
}

/**
 * Resumo puro do dia comercial: considera somente pedidos cuja [horaDoCaixa] cai dentro da janela
 * `[06:00, próximo dia 06:00)` em [zone]. Somente status `countsInCashier` (`ACCEPTED`,
 * `OUT_FOR_DELIVERY`, `DELIVERED`) entram em `cashierOrderCount`, `cashierTotalCents` e
 * `byPayment` (sempre contendo todas as formas de pagamento, inclusive com zero).
 */
fun summarizeOrders(
    orders: List<Order>,
    businessDate: LocalDate,
    zone: ZoneId,
): OrdersTodaySummary {
    val window = CashierDay.window(businessDate, zone)
    var cashierOrderCount = 0
    var cashierTotalCents = 0L
    var newOrderCount = 0
    var cancelledCount = 0
    val countsByPayment = mutableMapOf<PaymentMethod, Int>()
    val totalsByPayment = mutableMapOf<PaymentMethod, Long>()

    for (order in orders) {
        val hora = order.horaDoCaixa()
        if (hora < window.fromEpochMs || hora >= window.untilEpochMs) continue
        if (order.status.countsInCashier) {
            cashierOrderCount++
            cashierTotalCents = Cents.plus(cashierTotalCents, order.totalCents)
            val method = order.paymentMethod
            countsByPayment[method] = (countsByPayment[method] ?: 0) + 1
            totalsByPayment[method] = Cents.plus(totalsByPayment[method] ?: 0L, order.totalCents)
        } else {
            when (order.status) {
                OrderStatus.NEW -> newOrderCount++
                OrderStatus.CANCELLED -> cancelledCount++
                OrderStatus.ACCEPTED,
                OrderStatus.OUT_FOR_DELIVERY,
                OrderStatus.DELIVERED -> Unit
            }
        }
    }

    val byPayment = PaymentMethod.entries.associateWith { method ->
        PaymentTotals(
            count = countsByPayment[method] ?: 0,
            totalCents = totalsByPayment[method] ?: 0L,
        )
    }

    return OrdersTodaySummary(
        businessDate = businessDate,
        cashierOrderCount = cashierOrderCount,
        cashierTotalCents = cashierTotalCents,
        byPayment = byPayment,
        newOrderCount = newOrderCount,
        cancelledCount = cancelledCount,
    )
}
