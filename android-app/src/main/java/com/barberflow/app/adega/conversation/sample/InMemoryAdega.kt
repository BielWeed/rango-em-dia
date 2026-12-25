package com.barberflow.app.adega.conversation.sample

import com.barberflow.app.adega.conversation.OrderConversationState
import com.barberflow.app.adega.conversation.OrderCustomerWrites
import com.barberflow.app.adega.conversation.OrderSessionStore
import com.barberflow.app.adega.conversation.StoredOrderSession
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.CatalogRepository
import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.CustomerRepository
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.adega.domain.Neighborhood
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
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.StoreAvailability
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreRepository
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.adega.domain.neighborhoodBecomesAvailable
import com.barberflow.app.adega.domain.temParteNoPix
import com.barberflow.app.cardapio.Recebimento
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.ZoneId

/**
 * Implementação completa em memória dos repositórios da adega e da sessão de conversa, sem I/O.
 * Usa as mesmas regras reais de domínio ([OrderRules.price] e [StoreAvailability.evaluate]) para
 * testes de transcrição e para a tela "Testar o robô" sem tocar o banco Room do usuário.
 */
class InMemoryAdega(
    nextOrderNumber: Int = 1,
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo"),
    /** Relógio usado para carimbar `stockSetAt` quando a dona digita a contagem (testes injetam um fixo). */
    private val clock: () -> Long = System::currentTimeMillis,
    settings: StoreSettings = StoreSettings(),
) : CatalogRepository,
    StoreRepository,
    OrderRepository,
    CustomerRepository,
    OrderCustomerWrites,
    OrderSessionStore {

    init {
        require(nextOrderNumber >= 1) { "nextOrderNumber inválido: $nextOrderNumber" }
    }

    private var nextNumber: Int = nextOrderNumber
    private val categoriesById = LinkedHashMap<String, Category>()
    private val productsById = LinkedHashMap<String, Product>()
    private val variantsById = LinkedHashMap<String, ProductVariant>()
    private val catalogFlow = MutableStateFlow(CatalogSnapshot(emptyList(), emptyList(), emptyList()))

    private val settingsFlow = MutableStateFlow(settings)
    private val hoursById = LinkedHashMap<String, StoreHours>()
    private val hoursFlow = MutableStateFlow<List<StoreHours>>(emptyList())
    private val neighborhoodsById = LinkedHashMap<String, Neighborhood>()
    private val neighborhoodsFlow = MutableStateFlow<List<Neighborhood>>(emptyList())

    private val ordersById = LinkedHashMap<String, OrderWithItems>()
    private val ordersFlow = MutableStateFlow<List<Order>>(emptyList())

    private val customersById = LinkedHashMap<String, CustomerProfile>()
    private val sessionsByConversation = LinkedHashMap<String, StoredOrderSession>()
    private val detectedPhones = LinkedHashMap<String, String>()
    private val attentionByConversation = LinkedHashMap<String, Pair<AttentionReason, Long>>()
    private val attentionLog = mutableListOf<Pair<String, AttentionReason>>()

    /** Carrega de forma síncrona um [SampleStore] completo neste repositório em memória. */
    fun seed(sample: SampleStore) {
        settingsFlow.value = sample.settings
        hoursById.clear()
        sample.hours.forEach { hoursById[it.id] = it }
        refreshHours()

        neighborhoodsById.clear()
        sample.neighborhoods.forEach { neighborhoodsById[it.id] = it }
        refreshNeighborhoods()

        categoriesById.clear()
        productsById.clear()
        variantsById.clear()
        sample.categories.forEach { categoriesById[it.id] = it }
        sample.products.forEach { productsById[it.id] = it }
        sample.variants.forEach { variantsById[it.id] = it }
        refreshCatalog()
    }

    /** Abre ou fecha a loja manualmente de forma síncrona (atalho para testes e simulador). */
    fun setStoreOpen(open: Boolean) {
        settingsFlow.value = settingsFlow.value.copy(isOpen = open)
    }

    /** Insere ou substitui um cadastro de cliente em memória. */
    fun addCustomer(profile: CustomerProfile): CustomerProfile {
        customersById[profile.clientId] = profile
        return profile
    }

    /** Cria e cadastra um cliente em memória com os campos informados. */
    fun addCustomer(
        clientId: String,
        name: String = "",
        phone: String = "",
        nameConfirmed: Boolean = name.isNotBlank(),
        savedAddress: String? = null,
        savedReference: String? = null,
        savedNeighborhoodId: String? = null,
        age18ConfirmedAt: Long? = null,
        lgpdNoticeShownAt: Long? = null,
        createdAt: Long = 0L,
        lastOrderAt: Long? = null,
        anonymizedAt: Long? = null,
    ): CustomerProfile = addCustomer(
        CustomerProfile(
            clientId = clientId,
            name = name,
            phone = phone,
            nameConfirmed = nameConfirmed,
            savedAddress = savedAddress,
            savedReference = savedReference,
            savedNeighborhoodId = savedNeighborhoodId,
            age18ConfirmedAt = age18ConfirmedAt,
            lgpdNoticeShownAt = lgpdNoticeShownAt,
            createdAt = createdAt,
            lastOrderAt = lastOrderAt,
            anonymizedAt = anonymizedAt,
        ),
    )

    /** Registra um pedido histórico (ex.: base para "Repetir último pedido" ou STATUS). */
    fun addPastOrder(orderWithItems: OrderWithItems) {
        ordersById[orderWithItems.order.id] = orderWithItems
        if (orderWithItems.order.orderNumber >= nextNumber) {
            nextNumber = orderWithItems.order.orderNumber + 1
        }
        refreshOrders()
    }

    /** Motivo de atenção ativo atualmente na conversa, se houver. */
    fun attentionFor(conversationId: String): AttentionReason? =
        attentionByConversation[conversationId]?.first

    /** Histórico de motivos de atenção marcados na conversa na ordem em que ocorreram. */
    fun attentionHistory(conversationId: String): List<AttentionReason> =
        attentionLog.filter { it.first == conversationId }.map { it.second }

    /** Telefone detectado na notificação para esta conversa, se salvo via [setDetectedPhone]. */
    fun detectedPhoneFor(conversationId: String): String? = detectedPhones[conversationId]

    /** Todos os pedidos gravados em memória (mais antigos primeiro na ordem de inserção). */
    fun allOrders(): List<OrderWithItems> = ordersById.values.toList()

    // region CatalogRepository
    override fun observeCatalog(): Flow<CatalogSnapshot> = catalogFlow

    override suspend fun snapshot(): CatalogSnapshot = catalogFlow.value

    override suspend fun saveCategory(category: Category) {
        categoriesById[category.id] = category
        refreshCatalog()
    }

    override suspend fun saveProduct(product: Product): Boolean {
        if (product.categoryId !in categoriesById) return false
        productsById[product.id] = product
        refreshCatalog()
        return true
    }

    override suspend fun saveVariant(variant: ProductVariant): Boolean {
        if (variant.productId !in productsById) return false
        variantsById[variant.id] = variant.withStockStamp(variantsById[variant.id])
        refreshCatalog()
        return true
    }

    override suspend fun setProductInStock(productId: String, inStock: Boolean): Boolean {
        val current = productsById[productId] ?: return false
        productsById[productId] = current.copy(inStock = inStock)
        refreshCatalog()
        return true
    }

    override suspend fun setVariantInStock(variantId: String, temperature: Temperature, inStock: Boolean): Boolean {
        val current = variantsById[variantId] ?: return false
        variantsById[variantId] = when (temperature) {
            Temperature.COLD -> current.copy(coldInStock = inStock)
            Temperature.NATURAL, Temperature.NONE -> current.copy(naturalInStock = inStock)
        }
        refreshCatalog()
        return true
    }
    // endregion

    // region StoreRepository
    override fun observeSettings(): Flow<StoreSettings> = settingsFlow

    override suspend fun settings(): StoreSettings = settingsFlow.value

    override suspend fun saveSettings(settings: StoreSettings) {
        settingsFlow.value = settings
    }

    override suspend fun setOpen(open: Boolean) {
        setStoreOpen(open)
    }

    override fun observeHours(): Flow<List<StoreHours>> = hoursFlow

    override suspend fun hours(): List<StoreHours> = hoursFlow.value

    override suspend fun saveHours(hours: StoreHours) {
        hoursById[hours.id] = hours
        refreshHours()
    }

    override suspend fun deleteHours(id: String) {
        hoursById.remove(id)
        refreshHours()
    }

    override fun observeNeighborhoods(): Flow<List<Neighborhood>> = neighborhoodsFlow

    override suspend fun neighborhoods(): List<Neighborhood> = neighborhoodsFlow.value

    override suspend fun saveNeighborhood(neighborhood: Neighborhood) {
        if (neighborhoodBecomesAvailable(neighborhoodsById[neighborhood.id]?.active, neighborhood.active)) {
            // Mesma regra do banco de verdade: quem estava salvo como "Outro bairro" escolhe o bairro de novo.
            for ((clientId, profile) in customersById.entries.toList()) {
                if (profile.savedNeighborhoodId == CITY_NEIGHBORHOOD_ID) {
                    customersById[clientId] = profile.copy(savedNeighborhoodId = null)
                }
            }
        }
        neighborhoodsById[neighborhood.id] = neighborhood
        refreshNeighborhoods()
    }

    override suspend fun timeZone(): ZoneId = zone
    // endregion

    // region OrderRepository
    override suspend fun createOrder(draft: OrderDraft, now: Long): CreateOrderResult {
        val existing = ordersById[draft.orderKey]
        if (existing != null) {
            return if (matchesExistingOrder(existing, draft)) {
                CreateOrderResult.AlreadyCreated(existing)
            } else {
                CreateOrderResult.Rejected(OrderRejection.OrderKeyConflict)
            }
        }

        val settings = settingsFlow.value
        val hours = hoursFlow.value
        val storeStatus = StoreAvailability.evaluate(settings, hours, Instant.ofEpochMilli(now), zone)
        val customer = customersById[draft.clientId]
        val neighborhood = if (draft.neighborhoodId == CITY_NEIGHBORHOOD_ID) {
            settings.cityNeighborhood()
        } else {
            neighborhoodsById[draft.neighborhoodId]
        }
        // Mesma regra do banco (OrderStore): quem conta para o limite é decidido por OpenOrderPolicy dentro de OrderRules.
        val openOrders = ordersById.values.map { it.order }.filter { it.clientId == draft.clientId && it.status.isOpen }
        val isNew = isNewCustomer(draft.clientId)

        val outcome = OrderRules.price(
            OrderRuleInput(
                draft = draft,
                catalog = catalogFlow.value,
                settings = settings,
                storeStatus = storeStatus,
                neighborhood = neighborhood,
                customer = customer,
                isNewCustomer = isNew,
                openOrders = openOrders,
                now = now,
            ),
        )
        val priced = when (outcome) {
            is PricingOutcome.Rejected -> return CreateOrderResult.Rejected(outcome.reason)
            is PricingOutcome.Priced -> outcome
        }

        // Mesma regra do banco de verdade: gelada e natural da MESMA embalagem somam contra a contagem, e a recusa não grava nada.
        stockShortageOf(priced)?.let { return CreateOrderResult.Rejected(it) }

        val customerProfile = customer!!
        val orderNumber = nextNumber++
        val phone = customerProfile.phone.ifBlank {
            draft.conversationId?.let { detectedPhones[it] }.orEmpty()
        }
        val items = priced.lines.mapIndexed { idx, line ->
            OrderItem(
                id = "${draft.orderKey}-item-${idx + 1}",
                orderId = draft.orderKey,
                productId = line.offer.product.id,
                variantId = line.offer.variant.id,
                productNameSnapshot = line.offer.product.name,
                variantLabelSnapshot = line.offer.variant.label,
                temperature = line.offer.temperature,
                quantity = line.quantity,
                unitPriceCents = line.offer.unitPriceCents,
                lineTotalCents = line.lineTotalCents,
                isAlcoholicSnapshot = line.offer.product.isAlcoholic,
                hasReturnableDepositSnapshot = line.offer.variant.hasReturnableDeposit,
                customerBringsDeposit = if (line.offer.variant.hasReturnableDeposit) draft.customerBringsDeposit else null,
                depositUnitCentsSnapshot = line.offer.depositUnitCents,
                depositLineTotalCents = line.depositLineTotalCents,
            )
        }
        val order = Order(
            id = draft.orderKey,
            orderNumber = orderNumber,
            clientId = draft.clientId,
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
            deliveryAddress = draft.deliveryAddress,
            deliveryReference = draft.deliveryReference,
            hasLocationPin = draft.hasLocationPin,
            customerNameSnapshot = customerProfile.name,
            customerPhoneSnapshot = phone,
            isNewCustomer = isNew,
            containsAlcohol = priced.containsAlcohol,
            age18ConfirmedAt = customerProfile.age18ConfirmedAt,
            needsBottleExchange = priced.needsBottleExchange,
            estimatedDeliveryLabel = settings.estimatedDeliveryLabel,
            createdAt = now,
        )
        val created = OrderWithItems(order = order, items = items)
        ordersById[order.id] = created
        var stockChanged = false
        for ((variantId, qty) in quantityByVariant(priced)) {
            val current = variantsById[variantId] ?: continue
            val stock = current.stockCount ?: continue
            // O desconto não mexe em stockSetAt: ele só muda quando a dona digita a contagem.
            variantsById[variantId] = current.copy(stockCount = (stock - qty).coerceAtLeast(0))
            stockChanged = true
        }
        if (stockChanged) refreshCatalog()
        customersById[draft.clientId] = customerProfile.copy(
            savedAddress = draft.deliveryAddress,
            savedReference = draft.deliveryReference.ifBlank { null },
            savedNeighborhoodId = priced.neighborhood.id,
            lastOrderAt = now,
        )
        refreshOrders()
        return CreateOrderResult.Created(created)
    }

    override suspend fun moveStatus(
        orderId: String,
        to: OrderStatus,
        now: Long,
        cancelReason: String?,
    ): StatusChangeResult {
        val current = ordersById[orderId] ?: return StatusChangeResult.NotFound
        val order = current.order
        if (order.status == to) return StatusChangeResult.Unchanged(order)
        if (!order.status.canMoveTo(to)) return StatusChangeResult.NotAllowed(order.status, to)

        var updated = when (to) {
            OrderStatus.NEW -> order
            OrderStatus.ACCEPTED -> order.copy(status = to, acceptedAt = now)
            OrderStatus.OUT_FOR_DELIVERY -> order.copy(status = to, dispatchedAt = now)
            OrderStatus.DELIVERED -> order.copy(status = to, deliveredAt = now)
            OrderStatus.CANCELLED -> order.copy(status = to, cancelledAt = now, cancelReason = cancelReason)
        }
        val closedNow = to == OrderStatus.DELIVERED || to == OrderStatus.CANCELLED
        val ownerErased = updated.clientId?.let { customersById[it]?.anonymizedAt != null } == true
        if (closedNow && ownerErased) {
            updated = anonymizeClosedOrder(updated)
        }
        ordersById[orderId] = current.copy(order = updated)
        if (to == OrderStatus.CANCELLED) restoreStockOf(current)
        refreshOrders()
        return StatusChangeResult.Moved(updated)
    }

    override fun observeOrdersSince(fromEpochMs: Long): Flow<List<Order>> =
        ordersFlow.map { list ->
            list.filter { o -> listOfNotNull(o.createdAt, o.acceptedAt, o.deliveredAt, o.cancelledAt).any { it >= fromEpochMs } }
                .sortedWith(compareByDescending<Order> { it.createdAt }.thenByDescending { it.orderNumber })
        }

    override suspend fun ordersBetween(fromEpochMs: Long, untilEpochMs: Long): List<Order> =
        ordersById.values
            .map { it.order }
            .filter { it.createdAt in fromEpochMs until untilEpochMs }
            .sortedWith(compareByDescending<Order> { it.createdAt }.thenByDescending { it.orderNumber })

    override suspend fun order(orderId: String): OrderWithItems? = ordersById[orderId]

    override suspend fun openOrdersForClient(clientId: String): List<Order> =
        ordersById.values
            .map { it.order }
            .filter { it.clientId == clientId && it.status.isOpen }
            .sortedWith(compareByDescending<Order> { it.createdAt }.thenByDescending { it.orderNumber })

    override suspend fun markLocationPin(orderId: String): Boolean {
        val current = ordersById[orderId] ?: return false
        if (current.order.recebimento != Recebimento.ENTREGA || !current.order.status.isOpen) return false
        ordersById[orderId] = current.copy(order = current.order.copy(hasLocationPin = true))
        refreshOrders()
        return true
    }

    override suspend fun lastOrderIfCancelled(clientId: String, since: Long): Order? =
        ordersById.values.map { it.order }.filter { it.clientId == clientId }
            .maxWithOrNull(compareBy<Order> { it.createdAt }.thenBy { it.orderNumber })?.takeIf { it.canceladoDesde(since) }

    override suspend fun lastCancelledPixOrder(clientId: String, since: Long): Order? =
        ordersById.values.map { it.order }.filter { it.clientId == clientId && it.temParteNoPix && it.canceladoDesde(since) }
            .maxWithOrNull(compareBy<Order> { it.cancelledAt ?: 0L }.thenBy { it.orderNumber })

    override suspend fun lastCancelledOrder(clientId: String, since: Long): Order? =
        ordersById.values.map { it.order }.filter { it.clientId == clientId && it.canceladoDesde(since) }
            .maxWithOrNull(compareBy<Order> { it.cancelledAt ?: 0L }.thenBy { it.orderNumber })

    override suspend fun lastOrderForClient(clientId: String): OrderWithItems? =
        ordersById.values
            .filter { it.order.clientId == clientId && it.order.status != OrderStatus.CANCELLED }
            .maxWithOrNull(compareBy<OrderWithItems> { it.order.createdAt }.thenBy { it.order.orderNumber })
    // endregion

    /** Total pedido por embalagem (gelada + natural somadas), na ordem em que aparecem no pedido. */
    private fun quantityByVariant(priced: PricingOutcome.Priced): Map<String, Int> {
        val totals = LinkedHashMap<String, Int>()
        for (line in priced.lines) {
            totals[line.offer.variant.id] = (totals[line.offer.variant.id] ?: 0) + line.quantity
        }
        return totals
    }

    /** Primeira embalagem com contagem ligada em que o pedido pede mais do que resta (`available` pode ser 0). */
    private fun stockShortageOf(priced: PricingOutcome.Priced): OrderRejection.StockShortage? {
        for ((variantId, requested) in quantityByVariant(priced)) {
            val variant = variantsById[variantId] ?: continue
            val available = variant.stockCount ?: continue
            if (requested > available) {
                return OrderRejection.StockShortage(variant.productId, variantId, requested, available)
            }
        }
        return null
    }

    /**
     * Cancelamento devolve as unidades SÓ quando o pedido foi criado depois da última vez que a dona digitou a
     * contagem (`createdAt > stockSetAt`); sem carimbo ou com contagem desligada, não devolve. Respeita o teto.
     */
    private fun restoreStockOf(cancelled: OrderWithItems) {
        val totals = LinkedHashMap<String, Int>()
        for (item in cancelled.items) {
            val variantId = item.variantId ?: continue
            totals[variantId] = (totals[variantId] ?: 0) + item.quantity
        }
        var changed = false
        for ((variantId, qty) in totals) {
            val current = variantsById[variantId] ?: continue
            val stock = current.stockCount ?: continue
            val setAt = current.stockSetAt ?: continue
            if (cancelled.order.createdAt <= setAt) continue
            variantsById[variantId] = current.copy(stockCount = minOf(stock + qty, ProductVariant.MAX_STOCK_COUNT))
            changed = true
        }
        if (changed) refreshCatalog()
    }

    /**
     * `stockSetAt` só muda quando a contagem muda (ou liga); desligar a contagem apaga o carimbo. Editar preço
     * ou rótulo preserva o carimbo que já estava gravado.
     */
    private fun ProductVariant.withStockStamp(previous: ProductVariant?): ProductVariant = when {
        stockCount == null -> copy(stockSetAt = null)
        previous?.stockCount == stockCount -> copy(stockSetAt = previous.stockSetAt)
        else -> copy(stockSetAt = clock())
    }

    // region CustomerRepository & OrderCustomerWrites
    override suspend fun profile(clientId: String): CustomerProfile? = customersById[clientId]

    override suspend fun isNewCustomer(clientId: String): Boolean =
        ordersById.values.none { it.order.clientId == clientId && it.order.status == OrderStatus.DELIVERED }

    override suspend fun confirmName(clientId: String, name: String): Boolean {
        val current = customersById[clientId]
        customersById[clientId] = if (current == null) {
            CustomerProfile(
                clientId = clientId,
                name = name,
                phone = "",
                nameConfirmed = true,
                savedAddress = null,
                savedReference = null,
                savedNeighborhoodId = null,
                age18ConfirmedAt = null,
                lgpdNoticeShownAt = null,
                createdAt = 0L,
                lastOrderAt = null,
                anonymizedAt = null,
            )
        } else {
            current.copy(name = name, nameConfirmed = true)
        }
        return true
    }

    override suspend fun confirmAge18(clientId: String, at: Long): Boolean {
        val current = customersById[clientId] ?: return false
        if (current.age18ConfirmedAt == null) {
            customersById[clientId] = current.copy(age18ConfirmedAt = at)
        }
        return true
    }

    override suspend fun markLgpdNoticeShown(clientId: String, at: Long): Boolean {
        val current = customersById[clientId]
        customersById[clientId] = if (current == null) {
            CustomerProfile(
                clientId = clientId,
                name = "",
                phone = "",
                nameConfirmed = false,
                savedAddress = null,
                savedReference = null,
                savedNeighborhoodId = null,
                age18ConfirmedAt = null,
                lgpdNoticeShownAt = at,
                createdAt = at,
                lastOrderAt = null,
                anonymizedAt = null,
            )
        } else {
            current.copy(lgpdNoticeShownAt = current.lgpdNoticeShownAt ?: at)
        }
        return true
    }

    override suspend fun setDetectedPhone(conversationId: String, phone: String?): Boolean {
        if (phone == null) {
            detectedPhones.remove(conversationId)
        } else {
            detectedPhones[conversationId] = phone
        }
        return true
    }

    override suspend fun markAttention(conversationId: String, reason: AttentionReason, at: Long): Boolean {
        attentionByConversation[conversationId] = reason to at
        attentionLog += conversationId to reason
        return true
    }

    override suspend fun clearAttention(conversationId: String): Boolean =
        attentionByConversation.remove(conversationId) != null

    override suspend fun eraseClient(clientId: String, now: Long, conversa: String?): EraseResult {
        val current = customersById[clientId] ?: return EraseResult.NotFound
        customersById[clientId] = current.copy(
            name = REMOVED_CUSTOMER_NAME,
            phone = "",
            nameConfirmed = false,
            savedAddress = null,
            savedReference = null,
            savedNeighborhoodId = null,
            age18ConfirmedAt = null,
            lgpdNoticeShownAt = null,
            lastOrderAt = null,
            anonymizedAt = now,
        )

        var anonymizedOrders = 0
        var openOrdersKept = 0
        for ((id, entry) in ordersById.entries.toList()) {
            if (entry.order.clientId != clientId) continue
            if (entry.order.status.isOpen) {
                openOrdersKept++
            } else {
                ordersById[id] = entry.copy(order = anonymizeClosedOrder(entry.order))
                anonymizedOrders++
            }
        }

        val conversationsToClear = sessionsByConversation.entries
            .filter { it.value.clientId == clientId }
            .map { it.key }
        for (convId in conversationsToClear) {
            sessionsByConversation.remove(convId)
            detectedPhones.remove(convId)
            attentionByConversation.remove(convId)
        }

        refreshOrders()
        return EraseResult.Erased(anonymizedOrders = anonymizedOrders, openOrdersKept = openOrdersKept)
    }
    // endregion

    // region OrderSessionStore
    override suspend fun load(conversationId: String): StoredOrderSession? =
        sessionsByConversation[conversationId]

    override suspend fun save(
        conversationId: String,
        clientId: String,
        state: OrderConversationState,
        now: Long,
    ) {
        sessionsByConversation[conversationId] = StoredOrderSession(
            clientId = clientId,
            state = state,
            updatedAt = now,
        )
    }
    // endregion

    private fun matchesExistingOrder(existing: OrderWithItems, draft: OrderDraft): Boolean {
        if (existing.order.clientId != draft.clientId) return false
        if (existing.items.size != draft.items.size) return false
        return existing.items.zip(draft.items).all { (saved, incoming) ->
            saved.productId == incoming.productId &&
                saved.variantId == incoming.variantId &&
                saved.temperature == incoming.temperature &&
                saved.quantity == incoming.quantity
        }
    }

    private fun anonymizeClosedOrder(order: Order): Order = order.copy(
        clientId = null,
        conversationId = null,
        customerNameSnapshot = REMOVED_CUSTOMER_NAME,
        customerPhoneSnapshot = "",
        deliveryAddress = "",
        deliveryReference = "",
        observacao = "",
        hasLocationPin = false,
    )

    private fun refreshCatalog() {
        catalogFlow.value = CatalogSnapshot(
            categories = categoriesById.values.toList(),
            products = productsById.values.toList(),
            variants = variantsById.values.toList(),
        )
    }

    private fun refreshHours() {
        hoursFlow.value = hoursById.values
            .sortedWith(compareBy<StoreHours>({ it.dayOfWeek }, { it.openMinute }, { it.id }))
    }

    private fun refreshNeighborhoods() {
        neighborhoodsFlow.value = neighborhoodsById.values
            .sortedWith(compareBy<Neighborhood>({ it.sortOrder }, { it.name }, { it.id }))
    }

    private fun refreshOrders() {
        ordersFlow.value = ordersById.values
            .map { it.order }
            .sortedWith(compareByDescending<Order> { it.createdAt }.thenByDescending { it.orderNumber })
    }

    companion object {
        private const val REMOVED_CUSTOMER_NAME = "Cliente removido"
    }
}
