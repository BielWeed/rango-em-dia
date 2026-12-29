package com.barberflow.app.adega.data

import androidx.room.withTransaction
import com.barberflow.app.adega.domain.CANCELADO_AINDA_EH_ASSUNTO_MS
import com.barberflow.app.adega.domain.CANCELADO_AINDA_EH_NOTICIA_MS
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.DiaDeVenda
import com.barberflow.app.adega.domain.GavetaDePedidos
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.canceladoDesde
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderRejection
import com.barberflow.app.adega.domain.OrderRepository
import com.barberflow.app.adega.domain.OrderRuleInput
import com.barberflow.app.adega.domain.OrderRules
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.PricingOutcome
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.ResultadoDaGravacao
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.StoreAvailability
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.UltimoPedido
import com.barberflow.app.adega.domain.comoUltimo
import com.barberflow.app.adega.domain.diaDeVenda
import com.barberflow.app.adega.domain.gravarPedido
import com.barberflow.app.adega.domain.podeVoltarParaAFila
import com.barberflow.app.adega.domain.temParteNoPix
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.adega.ui.OrderMessages
import com.barberflow.app.clientes.phonesMatchForComparison
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.messaging.safeTake
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * [onOrderCancelled] (opcional) é chamado com o id do pedido DEPOIS que a transação do cancelamento gravou, e só quando
 * este movimento cancelou de verdade (nunca em toque duplo, em cancelamento recusado ou em pedido que não existe).
 * Uma falha do gancho nunca desfaz nem derruba o cancelamento. Quem chama `moveStatus` de dentro de outra transação
 * recebe o gancho antes dela gravar: hoje ninguém faz isso.
 */
class OrderStore(
    private val db: AppDatabase,
    private val onOrderCancelled: ((String) -> Unit)? = null,
) : OrderRepository {
    override suspend fun createOrder(draft: OrderDraft, now: Long): CreateOrderResult = db.withTransaction {
        val ordersDao = db.orders()
        val existing = ordersDao.order(draft.orderKey)
        if (existing != null) {
            val existingOrder = existing.toDomain()
            val existingItems = ordersDao.items(existing.id).map { it.toDomain() }
            return@withTransaction if (matchesExisting(existingOrder, existingItems, draft)) {
                CreateOrderResult.AlreadyCreated(OrderWithItems(existingOrder, existingItems))
            } else {
                CreateOrderResult.Rejected(OrderRejection.OrderKeyConflict)
            }
        }

        val catalogDao = db.catalog()
        val storeDao = db.store()
        val customersDao = db.adegaCustomers()

        val catalog = CatalogSnapshot(
            categories = catalogDao.categories().map { it.toDomain() },
            products = catalogDao.products().map { it.toDomain() },
            variants = catalogDao.variants().map { it.toDomain() },
        )
        val settingsEntity = storeDao.settings()
        val settings = settingsEntity?.toDomain() ?: StoreSettings()
        val hours = storeDao.hours().map { it.toDomain() }
        val zone = resolveStoreTimeZone(db)
        val storeStatus = StoreAvailability.evaluate(settings, hours, Instant.ofEpochMilli(now), zone)
        // "Outro bairro" não é linha da tabela: vem da taxa do resto da cidade que está gravada AGORA. Taxa tirada
        // = sem bairro = NeighborhoodUnavailable; taxa mudada = total diferente = TotalChanged (nada é gravado).
        val neighborhood = if (draft.neighborhoodId == CITY_NEIGHBORHOOD_ID) {
            settings.cityNeighborhood()
        } else {
            storeDao.neighborhood(draft.neighborhoodId)?.toDomain()
        }
        val customer = customersDao.client(draft.clientId)?.toCustomerProfile()
        val isNewCustomer = ordersDao.deliveredCountForClient(draft.clientId) == 0
        // Quem conta para o limite (aberto há menos de 12 h) é decidido por OpenOrderPolicy dentro de OrderRules, na MESMA
        // transação que grava o pedido: duas confirmações seguidas do mesmo número novo não passam as duas.
        val openOrders = ordersDao.openOrdersForClient(draft.clientId).map { it.toDomain() }

        val input = OrderRuleInput(
            draft = draft,
            catalog = catalog,
            settings = settings,
            storeStatus = storeStatus,
            neighborhood = neighborhood,
            customer = customer,
            isNewCustomer = isNewCustomer,
            openOrders = openOrders,
            now = now,
        )
        val priced = when (val outcome = OrderRules.price(input)) {
            is PricingOutcome.Rejected -> return@withTransaction CreateOrderResult.Rejected(outcome.reason)
            is PricingOutcome.Priced -> outcome
        }

        // "Estoque acabando": o desconto é parte do MESMO commit que grava o pedido. Gelada + natural da mesma embalagem
        // somam num desconto só; `stockSetAt` não muda (ele marca quando a dona digitou o número, não a venda).
        // OrderRules já recusou o que passa da contagem lida nesta transação; o UPDATE condicional é a trava de fato
        // (nunca fica negativo) e, se algum não pegar linha, desfaz os anteriores e recusa SEM gravar nada. Não lança:
        // quem chama pode estar dentro de outra transação (o coordenador da conversa) e não pode ser abortado por isso.
        val countedLines = LinkedHashMap<String, Pair<String, Int>>()
        for (line in priced.lines) {
            val variant = line.offer.variant
            if (variant.stockCount == null) continue
            val soFar = countedLines[variant.id]?.second ?: 0
            countedLines[variant.id] = line.offer.product.id to (soFar + line.quantity)
        }
        catalogDao.takeStock(countedLines)?.let { return@withTransaction CreateOrderResult.Rejected(it) }

        val orderNumber = settingsEntity?.nextOrderNumber ?: 1
        if (settingsEntity == null) {
            storeDao.upsertSettings(StoreSettings().toEntity(nextOrderNumber = 2))
        } else {
            storeDao.incrementOrderNumber()
        }

        val profile = requireNotNull(customer)
        val phoneSnapshot = telefoneDoPedido(profile.phone, draft.conversationId)
        val trimmedAddress = draft.deliveryAddress.trim()
        val trimmedReference = draft.deliveryReference.trim()

        val order = Order(
            id = draft.orderKey,
            orderNumber = orderNumber,
            clientId = profile.clientId,
            conversationId = draft.conversationId,
            status = OrderStatus.NEW,
            subtotalCents = priced.subtotalCents,
            depositTotalCents = priced.depositTotalCents,
            deliveryFeeCents = priced.deliveryFeeCents,
            totalCents = priced.totalCents,
            paymentMethod = draft.paymentMethod,
            cashChangeForCents = draft.cashChangeForCents,
            pixPrepayRequired = priced.pixPrepayRequired,
            neighborhoodId = priced.neighborhood.id,
            neighborhoodName = priced.neighborhood.name,
            deliveryAddress = trimmedAddress,
            deliveryReference = trimmedReference,
            hasLocationPin = draft.hasLocationPin,
            customerNameSnapshot = profile.name,
            customerPhoneSnapshot = phoneSnapshot,
            isNewCustomer = isNewCustomer,
            containsAlcohol = priced.containsAlcohol,
            age18ConfirmedAt = profile.age18ConfirmedAt,
            needsBottleExchange = priced.needsBottleExchange,
            estimatedDeliveryLabel = settings.estimatedDeliveryLabel,
            createdAt = now,
        )
        val items = priced.lines.mapIndexed { index, line ->
            val offer = line.offer
            val hasDeposit = offer.variant.hasReturnableDeposit
            OrderItem(
                id = "${draft.orderKey}:$index",
                orderId = draft.orderKey,
                productId = offer.product.id,
                variantId = offer.variant.id,
                productNameSnapshot = offer.product.name,
                variantLabelSnapshot = offer.variant.label,
                temperature = offer.temperature,
                quantity = line.quantity,
                unitPriceCents = offer.unitPriceCents,
                lineTotalCents = line.lineTotalCents,
                isAlcoholicSnapshot = offer.product.isAlcoholic,
                hasReturnableDepositSnapshot = hasDeposit,
                customerBringsDeposit = if (hasDeposit) draft.customerBringsDeposit else null,
                depositUnitCentsSnapshot = offer.depositUnitCents,
                depositLineTotalCents = line.depositLineTotalCents,
            )
        }

        ordersDao.insertOrder(order.toEntity())
        ordersDao.insertItems(items.map { it.toEntity() })
        ordersDao.insertEvent(
            OrderEventEntity(
                id = "created:${draft.orderKey}",
                kind = "ORDER_CREATED",
                orderId = draft.orderKey,
                occurredAt = now,
            ),
        )
        customersDao.rememberDelivery(
            clientId = profile.clientId,
            address = trimmedAddress,
            reference = trimmedReference.ifEmpty { null },
            neighborhoodId = priced.neighborhood.id,
            at = now,
        )

        CreateOrderResult.Created(OrderWithItems(order, items))
    }

    /** O pedido do restaurante. Tudo numa transação só: a conferência usa a [loja] lida aqui dentro, e recusa não grava nada. */
    suspend fun gravarDoRestaurante(
        chave: String, clientId: String, conversationId: String?, pedido: Pedido, agora: Long, loja: suspend () -> LojaNoTurno,
    ): ResultadoDaGravacao = db.withTransaction { Gaveta(conversationId).gravarPedido(chave, clientId, conversationId, pedido, loja(), agora) }

    suspend fun ultimoDoRestaurante(clientId: String): UltimoPedido? = db.withTransaction {
        val ultimo = lastOrderForClient(clientId) ?: return@withTransaction null
        // Bairro cadastrado depois de um pedido em "Outro bairro" pode ser o dele, com outra taxa: o cliente escolhe na lista uma vez.
        val escolheDeNovo = ultimo.order.neighborhoodId == CITY_NEIGHBORHOOD_ID && db.adegaCustomers().client(clientId)?.savedNeighborhoodId != CITY_NEIGHBORHOOD_ID
        ultimo.comoUltimo().let { if (escolheDeNovo) it.copy(habitual = it.habitual?.copy(bairroId = null)) else it }
    }

    /** O telefone que fica no pedido: o do cadastro; vazio, o que a conversa mostrou. */
    private suspend fun telefoneDoPedido(cadastro: String, conversationId: String?): String {
        val detectado = conversationId?.let { db.dao().messagingBinding(it)?.detectedPhone }.orEmpty()
        return when {
            cadastro.isBlank() -> detectado.ifBlank { "" }
            // Cadastro sem DDD não abre a conversa no "Avisar cliente": vale o detectado, se for o MESMO número completo.
            OrderMessages.waMeDigits(cadastro) == null && OrderMessages.waMeDigits(detectado) != null &&
                phonesMatchForComparison(cadastro, detectado) -> detectado
            else -> cadastro
        }
    }

    private inner class Gaveta(private val conversationId: String?) : GavetaDePedidos {
        override suspend fun pedido(id: String): OrderWithItems? = order(id)
        override suspend fun cliente(clientId: String): CustomerProfile? =
            db.adegaCustomers().client(clientId)?.toCustomerProfile()?.let { it.copy(phone = telefoneDoPedido(it.phone, conversationId)) }
        override suspend fun clienteNovo(clientId: String): Boolean = db.orders().deliveredCountForClient(clientId) == 0
        override suspend fun abertos(clientId: String): List<Order> = openOrdersForClient(clientId)
        override suspend fun telefoneDaConversa(conversationId: String): String? = db.dao().messagingBinding(conversationId)?.detectedPhone

        override suspend fun proximoNumero(): Int {
            val ajustes = db.store().settings()
            if (ajustes == null) db.store().upsertSettings(StoreSettings().toEntity(nextOrderNumber = 2)) else db.store().incrementOrderNumber()
            return ajustes?.nextOrderNumber ?: 1
        }

        override suspend fun inserir(pedido: OrderWithItems) {
            val o = pedido.order
            db.orders().insertOrder(o.toEntity())
            db.orders().insertItems(pedido.items.map { it.toEntity() })
            db.orders().insertEvent(OrderEventEntity(id = "created:${o.id}", kind = "ORDER_CREATED", orderId = o.id, occurredAt = o.createdAt))
            val clientId = requireNotNull(o.clientId)
            if (o.recebimento == Recebimento.ENTREGA) {
                db.adegaCustomers().rememberDelivery(clientId = clientId, address = o.deliveryAddress, reference = null, neighborhoodId = o.neighborhoodId, at = o.createdAt)
            } else {
                db.adegaCustomers().lembrarRetirada(clientId, o.createdAt)
            }
        }
    }

    override suspend fun moveStatus(
        orderId: String,
        to: OrderStatus,
        now: Long,
        cancelReason: String?,
    ): StatusChangeResult {
        val result = moveStatusInTransaction(orderId, to, now, cancelReason)
        if (to == OrderStatus.CANCELLED && result is StatusChangeResult.Moved) {
            try {
                onOrderCancelled?.invoke(orderId)
            } catch (_: Exception) {
                // O aviso é um extra: o cancelamento já gravou e continua valendo.
            }
        }
        return result
    }

    /**
     * Desfaz um "Entregue"/"Retirado" marcado por engano numa transação só: volta o pedido para
     * `OUT_FOR_DELIVERY` sem mexer em estoque, cliente nem fila de mensagens, e apaga o evento
     * `ORDER_DELIVERED` para que o próximo encerramento grave a hora nova sem colidir com o id único.
     */
    suspend fun voltarParaAFila(orderId: String, now: Long): StatusChangeResult = db.withTransaction {
        val ordersDao = db.orders()
        val current = ordersDao.order(orderId)?.toDomain()
            ?: return@withTransaction StatusChangeResult.NotFound
        val zone = resolveStoreTimeZone(db)
        if (!current.podeVoltarParaAFila(now, zone)) {
            return@withTransaction StatusChangeResult.NotAllowed(
                from = current.status,
                to = OrderStatus.OUT_FOR_DELIVERY,
            )
        }
        val updated = current.copy(
            status = OrderStatus.OUT_FOR_DELIVERY,
            dispatchedAt = current.dispatchedAt ?: current.deliveredAt,
            deliveredAt = null,
        )
        ordersDao.updateOrder(updated.toEntity())
        ordersDao.deleteEventsForOrderByKind(orderId, "ORDER_DELIVERED")
        StatusChangeResult.Moved(updated)
    }

    /** "Pagou de outro jeito": muda só a forma de pagamento de um pedido já entregue, e apaga o troco combinado. O valor não muda. */
    suspend fun trocarPagamento(orderId: String, forma: PaymentMethod): StatusChangeResult = db.withTransaction {
        val ordersDao = db.orders()
        val current = ordersDao.order(orderId)?.toDomain() ?: return@withTransaction StatusChangeResult.NotFound
        if (current.status != OrderStatus.DELIVERED) return@withTransaction StatusChangeResult.NotAllowed(from = current.status, to = OrderStatus.DELIVERED)
        if (current.paymentMethod == forma) return@withTransaction StatusChangeResult.Unchanged(current)
        check(ordersDao.trocarPagamento(orderId, forma.name) == 1) { "pagamento não trocado" }
        StatusChangeResult.Moved(current.copy(paymentMethod = forma, cashChangeForCents = null))
    }

    private suspend fun moveStatusInTransaction(
        orderId: String,
        to: OrderStatus,
        now: Long,
        cancelReason: String?,
    ): StatusChangeResult = db.withTransaction {
        val ordersDao = db.orders()
        val current = ordersDao.order(orderId)?.toDomain()
            ?: return@withTransaction StatusChangeResult.NotFound
        if (current.status == to) {
            return@withTransaction StatusChangeResult.Unchanged(current)
        }
        if (!current.status.canMoveTo(to)) {
            return@withTransaction StatusChangeResult.NotAllowed(from = current.status, to = to)
        }

        val (stamped, eventKind) = when (to) {
            OrderStatus.ACCEPTED -> current.copy(status = to, acceptedAt = now) to "ORDER_ACCEPTED"
            OrderStatus.OUT_FOR_DELIVERY -> current.copy(status = to, dispatchedAt = now) to "ORDER_DISPATCHED"
            OrderStatus.DELIVERED -> current.copy(status = to, deliveredAt = now) to "ORDER_DELIVERED"
            OrderStatus.CANCELLED -> current.copy(
                status = to,
                cancelledAt = now,
                cancelReason = cancelReason?.trim()?.let { safeTake(it, 240) },
            ) to "ORDER_CANCELLED"
            OrderStatus.NEW -> return@withTransaction StatusChangeResult.NotAllowed(from = current.status, to = to)
        }

        val originalClientId = current.clientId
        if (to == OrderStatus.CANCELLED) {
            if (originalClientId != null) {
                ordersDao.cancelConfirmationsForOrder(originalClientId, orderId)
                val pixKey = db.store().settings()?.pixKey?.trim().orEmpty()
                if (pixKey.isNotEmpty()) {
                    val hasOtherOpenPixOrder = ordersDao.openOrdersForClient(originalClientId)
                        .asSequence()
                        .filter { it.id != orderId }
                        .map { it.toDomain() }
                        .any { OpenOrderPolicy.counts(it, now) && it.temParteNoPix }
                    if (!hasOtherOpenPixOrder) {
                        ordersDao.cancelPendingPixRepliesForClient(originalClientId, pixKey)
                    }
                }
            }
            val qtyByVariant = LinkedHashMap<String, Int>()
            for (item in ordersDao.items(orderId)) {
                val variantId = item.variantId ?: continue
                qtyByVariant[variantId] = (qtyByVariant[variantId] ?: 0) + item.quantity
            }
            if (qtyByVariant.isNotEmpty()) {
                val catalogDao = db.catalog()
                for ((variantId, quantity) in qtyByVariant) {
                    catalogDao.restoreStockOnCancel(
                        id = variantId,
                        quantity = quantity,
                        orderCreatedAt = current.createdAt,
                        maxStock = ProductVariant.MAX_STOCK_COUNT,
                    )
                }
            }
        }

        val shouldAnonymize = !to.isOpen &&
            originalClientId != null &&
            db.adegaCustomers().client(originalClientId)?.anonymizedAt != null
        val updated = if (shouldAnonymize) {
            stamped.copy(
                clientId = null,
                conversationId = null,
                customerNameSnapshot = ANONYMIZED_CLIENT_NAME,
                customerPhoneSnapshot = "",
                deliveryAddress = "",
                deliveryReference = "",
                observacao = "",
                hasLocationPin = false,
            )
        } else {
            stamped
        }

        ordersDao.updateOrder(updated.toEntity())
        if (to == OrderStatus.CANCELLED && updated.clientId != null) db.adegaCustomers().refazerUltimoPedido(updated.clientId)
        ordersDao.insertEvent(
            OrderEventEntity(
                id = "$eventKind:$orderId",
                kind = eventKind,
                orderId = orderId,
                occurredAt = now,
            ),
        )
        StatusChangeResult.Moved(updated)
    }

    override fun observeOrdersSince(fromEpochMs: Long): Flow<List<Order>> =
        db.orders().ordersSinceFlow(fromEpochMs).map { list -> list.map { it.toDomain() } }

    /** O último dia da casa, antes do que começou em [inicioDeHoje], em que houve venda. `null` = ainda não houve nenhum. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observarUltimoDiaDeVenda(inicioDeHoje: Long, zone: ZoneId): Flow<DiaDeVenda?> =
        db.orders().ultimaVendaFlow(inicioDeHoje).map { hora -> hora?.let { CashierDay.businessDate(it, zone) } }.distinctUntilChanged().flatMapLatest { dia ->
            if (dia == null) return@flatMapLatest flowOf(null)
            val janela = CashierDay.window(dia, zone)
            db.orders().pedidosDoDiaFlow(janela.fromEpochMs, janela.untilEpochMs).map { lista -> diaDeVenda(lista.map { it.toDomain() }, dia, zone).takeIf { it.resumo.cashierOrderCount > 0 } }
        }

    /** Todos os pedidos em andamento (NEW/ACCEPTED/OUT_FOR_DELIVERY), sem janela de dia, mais antigos primeiro. */
    fun observeOpenOrders(): Flow<List<Order>> =
        db.orders().openOrdersFlow().map { list -> list.map { it.toDomain() } }

    override suspend fun ordersBetween(fromEpochMs: Long, untilEpochMs: Long): List<Order> =
        db.orders().ordersBetween(fromEpochMs, untilEpochMs).map { it.toDomain() }

    override suspend fun order(orderId: String): OrderWithItems? = db.withTransaction {
        val entity = db.orders().order(orderId) ?: return@withTransaction null
        val items = db.orders().items(entity.id).map { it.toDomain() }
        OrderWithItems(entity.toDomain(), items)
    }

    override suspend fun openOrdersForClient(clientId: String): List<Order> =
        db.orders().openOrdersForClient(clientId).map { it.toDomain() }

    override suspend fun markLocationPin(orderId: String): Boolean =
        db.orders().markLocationPin(orderId) > 0

    /**
     * Número do outro pedido do MESMO cliente que estava em andamento quando [orderId] foi criado (pela regra de
     * [OpenOrderPolicy]: aberto e criado há menos de 12 h), para a etiqueta "OUTRO PEDIDO ABERTO". Calculado na hora de
     * exibir, só com datas já gravadas: nenhuma coluna nova, nenhuma migração. null se não havia, se o pedido não
     * existe ou se o cliente foi apagado (sem `clientId` não dá para ligar os pedidos).
     */
    suspend fun otherOpenOrderNumberAtCreation(orderId: String): Int? = db.withTransaction {
        val entity = db.orders().order(orderId) ?: return@withTransaction null
        val clientId = entity.clientId ?: return@withTransaction null
        val order = entity.toDomain()
        val others = db.orders()
            .otherOrdersForClientBetween(
                clientId = clientId,
                excludeId = orderId,
                from = order.createdAt - OpenOrderPolicy.OPEN_ORDER_WINDOW_MS,
                until = order.createdAt,
            )
            .map { it.toDomain() }
        OpenOrderPolicy.otherOpenAtCreation(order, others)?.orderNumber
    }

    override suspend fun lastOrderIfCancelled(clientId: String, since: Long): Order? =
        db.orders().newestOrderForClient(clientId)?.toDomain()?.takeIf { it.canceladoDesde(since) }

    override suspend fun lastCancelledPixOrder(clientId: String, since: Long): Order? = pixCancelados(clientId, since).firstOrNull()

    /** Os cancelados em que pode ter entrado Pix, também o de pagamento dividido. O cancelado por último vem primeiro. */
    suspend fun pixCancelados(clientId: String, since: Long): List<Order> =
        db.orders().cancelledOrdersForClient(clientId, since).map { it.toDomain() }.filter { it.temParteNoPix }

    /** O texto enviado fica 30 dias na fila de saída (`DatabasePruner`). Só o que saiu mesmo conta: na dúvida, ele lê a notícia de novo. */
    override suspend fun canceladosPorContar(clientId: String, conversationId: String, now: Long): List<Order> {
        val cancelados = db.orders().cancelledOrdersForClient(clientId, now - CANCELADO_AINDA_EH_ASSUNTO_MS).map { it.toDomain() }
            .filter { it.temParteNoPix || it.canceladoDesde(now - CANCELADO_AINDA_EH_NOTICIA_MS) }
        if (cancelados.isEmpty()) return cancelados
        val enviadas = db.dao().outboxForConversation(conversationId, 100).filter { it.state == "SENT" }
        // Reaberto e cancelado outra vez é outra notícia: só vale o que saiu depois do cancelamento de agora.
        return cancelados.filter { o -> enviadas.none { it.createdAt >= (o.cancelledAt ?: 0L) && TextosDaCasa.contaOCancelado(it.body, o.orderNumber) } }
    }

    /** Pedido fica aberto por horas, e não por dias: os criados até um dia antes de [since] bastam. */
    override suspend fun lastCancelledOrder(clientId: String, since: Long): Order? =
        db.orders().otherOrdersForClientBetween(clientId, excludeId = "", from = since - CANCELADO_AINDA_EH_ASSUNTO_MS, until = Long.MAX_VALUE)
            .map { it.toDomain() }.filter { it.canceladoDesde(since) }
            .maxWithOrNull(compareBy<Order> { it.cancelledAt ?: 0L }.thenBy { it.orderNumber })

    override suspend fun lastOrderForClient(clientId: String): OrderWithItems? = db.withTransaction {
        val entity = db.orders().lastNonCancelledOrderForClient(clientId) ?: return@withTransaction null
        val items = db.orders().items(entity.id).map { it.toDomain() }
        OrderWithItems(entity.toDomain(), items)
    }

    private fun matchesExisting(
        existing: Order,
        existingItems: List<OrderItem>,
        draft: OrderDraft,
    ): Boolean {
        if (existing.clientId != draft.clientId || existing.paymentMethod != draft.paymentMethod) {
            return false
        }
        if (existingItems.size != draft.items.size) return false
        return existingItems.indices.all { index ->
            val stored = existingItems[index]
            val line = draft.items[index]
            stored.productId == line.productId &&
                stored.variantId == line.variantId &&
                stored.temperature == line.temperature &&
                stored.quantity == line.quantity
        }
    }
}

/**
 * Desconta cada embalagem contada (`variantId` -> `productId` e quantidade) com UPDATE condicional. Se alguma não
 * tiver o bastante, desfaz as que já descontou e devolve a recusa, sem lançar. Só roda dentro da transação do pedido.
 */
internal suspend fun CatalogDao.takeStock(lines: Map<String, Pair<String, Int>>): OrderRejection.StockShortage? {
    val taken = ArrayList<Pair<String, Int>>(lines.size)
    for ((variantId, productAndQuantity) in lines) {
        val (productId, quantity) = productAndQuantity
        if (decrementStock(variantId, quantity) == 0) {
            for ((takenVariantId, takenQuantity) in taken) {
                revertStockDecrement(takenVariantId, takenQuantity)
            }
            return OrderRejection.StockShortage(
                productId = productId,
                variantId = variantId,
                requested = quantity,
                available = variant(variantId)?.stockCount ?: 0,
            )
        }
        taken.add(variantId to quantity)
    }
    return null
}
