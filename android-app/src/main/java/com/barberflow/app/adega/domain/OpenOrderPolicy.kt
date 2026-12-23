package com.barberflow.app.adega.domain

/**
 * Limite de pedidos em andamento por cliente. Regra aprovada pelo dono em 18/12/2026 (por voz: "Aprovo"):
 *
 * 1. "Cliente conhecido" = já teve pelo menos 1 pedido ENTREGUE; "número novo" = nenhum entregue. É o MESMO critério da
 *    etiqueta "CLIENTE NOVO" (`deliveredCountForClient == 0`); quem decide isso é quem chama, esta classe recebe o resultado.
 * 2. Pedido "em andamento" para o limite = status aberto (`NEW`, `ACCEPTED`, `OUT_FOR_DELIVERY`) E criado há MENOS de
 *    12 horas. Aberto há 12 h ou mais foi esquecido de marcar "Entregue" e deixa de contar (12 h exatas já não contam).
 * 3. Número novo: no máximo [NEW_CUSTOMER_OPEN_ORDER_LIMIT] pedido em andamento. Cliente conhecido: sem limite.
 *
 * O número de pedidos que o campo antigo `StoreSettings.maxOpenOrdersPerClient` guarda NÃO manda mais nada: ele segue
 * gravado (lojas existentes e cópias de segurança antigas continuam restaurando, sem migração de banco), mas esta
 * constante é quem vale.
 *
 * Tudo aqui é puro: o relógio entra por parâmetro (`now`), nunca é lido.
 */
object OpenOrderPolicy {
    /** Quantos pedidos em andamento um número novo pode ter. */
    const val NEW_CUSTOMER_OPEN_ORDER_LIMIT: Int = 1

    /** Pedido aberto há esta janela ou mais deixa de contar. */
    const val OPEN_ORDER_WINDOW_MS: Long = 12L * 60L * 60L * 1000L

    /**
     * Conta para o limite: pedido aberto e criado há MENOS de [OPEN_ORDER_WINDOW_MS] em relação a [now]. Relógio do
     * aparelho atrasado (pedido "do futuro") conta como recente: é o lado conservador para quem tem limite.
     */
    fun counts(order: Order, now: Long): Boolean =
        order.status.isOpen && now - order.createdAt < OPEN_ORDER_WINDOW_MS

    /** Os pedidos que contam, do mais recente para o mais antigo (empate de horário: maior número primeiro). */
    fun countingOpenOrders(orders: List<Order>, now: Long): List<Order> =
        orders.filter { counts(it, now) }
            .sortedWith(compareByDescending<Order> { it.createdAt }.thenByDescending { it.orderNumber })

    /** O pedido que vale citar ao cliente (o mais recente que conta), ou null se nenhum conta. */
    fun latestCounting(orders: List<Order>, now: Long): Order? = countingOpenOrders(orders, now).firstOrNull()

    /** true se [isNewCustomer] e já há [countingOpen] pedidos que contam, a partir do limite do número novo. */
    fun blocksNewOrder(isNewCustomer: Boolean, countingOpen: Int): Boolean =
        isNewCustomer && countingOpen >= NEW_CUSTOMER_OPEN_ORDER_LIMIT

    /**
     * Para a etiqueta "OUTRO PEDIDO ABERTO" da dona, sem coluna nova: entre os outros pedidos do MESMO cliente
     * ([clientOrders], qualquer status), o mais recente que NO MOMENTO da criação de [order] estava em andamento pela
     * definição acima. "Estava aberto naquele momento" sai das datas gravadas: foi criado antes de [order] (há menos de
     * 12 h) e ainda não tinha sido entregue nem cancelado. Devolve null se não havia nenhum.
     */
    fun otherOpenAtCreation(order: Order, clientOrders: List<Order>): Order? {
        val at = order.createdAt
        return clientOrders
            .filter { other ->
                other.id != order.id &&
                    (other.createdAt < at || (other.createdAt == at && other.orderNumber < order.orderNumber)) &&
                    at - other.createdAt < OPEN_ORDER_WINDOW_MS &&
                    wasOpenAt(other, at)
            }
            .maxWithOrNull(compareBy<Order> { it.createdAt }.thenBy { it.orderNumber })
    }

    /**
     * Para cada pedido aberto da fila, o número de outro pedido aberto do MESMO cliente feito a menos de 12 h dele (o mais recente).
     * Vale para os dois lados: quem abre qualquer um deles vê que dá para mandar junto. Sem `clientId` (pedido encerrado de cliente apagado) não liga.
     */
    fun outrosAbertos(orders: List<Order>): Map<String, Int> = buildMap {
        for (doCliente in orders.filter { it.status.isOpen && it.clientId != null }.groupBy { it.clientId }.values) {
            for (order in doCliente) {
                doCliente.filter { it.id != order.id && kotlin.math.abs(it.createdAt - order.createdAt) < OPEN_ORDER_WINDOW_MS }
                    .maxWithOrNull(compareBy<Order> { it.createdAt }.thenBy { it.orderNumber })
                    ?.let { put(order.id, it.orderNumber) }
            }
        }
    }

    private fun wasOpenAt(order: Order, at: Long): Boolean {
        val closedAt = when (order.status) {
            OrderStatus.DELIVERED -> order.deliveredAt
            OrderStatus.CANCELLED -> order.cancelledAt
            else -> return true
        } ?: order.createdAt
        return closedAt > at
    }
}
