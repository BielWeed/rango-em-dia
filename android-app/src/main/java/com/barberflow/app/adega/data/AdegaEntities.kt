package com.barberflow.app.adega.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.data.ClientEntity

@Entity(
    tableName = "categories",
    indices = [Index(value = ["active", "sortOrder"])],
)
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sortOrder: Int = 0,
    val active: Boolean = true,
)

@Entity(
    tableName = "products",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["categoryId"])],
)
data class ProductEntity(
    @PrimaryKey val id: String,
    val categoryId: String,
    val name: String,
    val description: String = "",
    val isCombo: Boolean = false,
    val isAlcoholic: Boolean = false,
    val temperatureApplies: Boolean = true,
    val inStock: Boolean = true,
    val active: Boolean = true,
    val sortOrder: Int = 0,
)

@Entity(
    tableName = "product_variants",
    foreignKeys = [
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["productId"])],
)
data class ProductVariantEntity(
    @PrimaryKey val id: String,
    val productId: String,
    val label: String,
    val naturalPriceCents: Long?,
    val coldPriceCents: Long?,
    val naturalInStock: Boolean = true,
    val coldInStock: Boolean = true,
    val hasReturnableDeposit: Boolean = false,
    val depositPriceCents: Long = 0L,
    val active: Boolean = true,
    val sortOrder: Int = 0,
    val stockCount: Int? = null,
    val stockSetAt: Long? = null,
)

@Entity(
    tableName = "neighborhoods",
    indices = [Index(value = ["active", "sortOrder"])],
)
data class NeighborhoodEntity(
    @PrimaryKey val id: String,
    val name: String,
    val deliveryFeeCents: Long,
    val sortOrder: Int = 0,
    val active: Boolean = true,
)

@Entity(tableName = "store_settings")
data class StoreSettingsEntity(
    @PrimaryKey val singleton: Int = 1,
    val storeName: String = "",
    val isOpen: Boolean = false,
    val useSchedule: Boolean = false,
    val alcoholCutoffEnabled: Boolean = false,
    val alcoholStartMinute: Int = 480,
    val alcoholEndMinute: Int = 1380,
    val minOrderCents: Long = 0L,
    val estimatedDeliveryMinMinutes: Int = 30,
    val estimatedDeliveryMaxMinutes: Int = 45,
    val acceptPix: Boolean = true,
    val acceptCardOnDelivery: Boolean = true,
    val acceptCash: Boolean = true,
    val pixKey: String = "",
    val pixHolderName: String = "",
    val newNumberPixFirst: Boolean = false,
    val maxOpenOrdersPerClient: Int = 2,
    val maxUnitsPerItem: Int = 50,
    val inactiveClientRetentionDays: Int = 180,
    val nextOrderNumber: Int = 1,
    val cityDeliveryFeeCents: Long? = null,
) {
    init {
        require(singleton == 1 && nextOrderNumber >= 1)
    }
}

@Entity(
    tableName = "store_hours",
    indices = [Index(value = ["dayOfWeek"])],
)
data class StoreHoursEntity(
    @PrimaryKey val id: String,
    val dayOfWeek: Int,
    val openMinute: Int,
    val closeMinute: Int,
)

@Entity(
    tableName = "orders",
    indices = [
        Index(value = ["orderNumber"], unique = true),
        Index(value = ["status", "createdAt"]),
        Index(value = ["createdAt"]),
        Index(value = ["clientId", "createdAt"]),
        // O dia da casa procura pelas quatro datas com OR: sem índice em todas, o SQLite lê a tabela inteira.
        Index(value = ["acceptedAt"]),
        Index(value = ["deliveredAt"]),
        Index(value = ["cancelledAt"]),
    ],
)
data class OrderEntity(
    @PrimaryKey val id: String,
    val orderNumber: Int,
    val clientId: String?,
    val conversationId: String?,
    val status: String,
    val subtotalCents: Long,
    val depositTotalCents: Long,
    val deliveryFeeCents: Long,
    val totalCents: Long,
    val paymentMethod: String,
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
    @ColumnInfo(defaultValue = "ENTREGA") val recebimento: String = Recebimento.ENTREGA.name,
    @ColumnInfo(defaultValue = "") val observacao: String = "",
    val previsaoDe: Long? = null,
    val previsaoAte: Long? = null,
)

@Entity(
    tableName = "order_items",
    foreignKeys = [
        ForeignKey(
            entity = OrderEntity::class,
            parentColumns = ["id"],
            childColumns = ["orderId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["orderId"])],
)
data class OrderItemEntity(
    @PrimaryKey val id: String,
    val orderId: String,
    val productId: String?,
    val variantId: String?,
    val productNameSnapshot: String,
    val variantLabelSnapshot: String,
    val temperature: String,
    val quantity: Int,
    val unitPriceCents: Long,
    val lineTotalCents: Long,
    val isAlcoholicSnapshot: Boolean,
    val hasReturnableDepositSnapshot: Boolean,
    val customerBringsDeposit: Boolean?,
    val depositUnitCentsSnapshot: Long,
    val depositLineTotalCents: Long,
    val detailsJson: String? = null,
)

@Entity(
    tableName = "order_events",
    indices = [Index(value = ["orderId"]), Index(value = ["occurredAt"])],
)
data class OrderEventEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val orderId: String?,
    val occurredAt: Long,
) {
    init {
        require(id.isNotBlank() && kind in VALID_KINDS && occurredAt >= 0L)
        require(orderId == null || orderId.isNotBlank())
    }

    companion object {
        val VALID_KINDS = setOf(
            "ORDER_CREATED",
            "ORDER_ACCEPTED",
            "ORDER_DISPATCHED",
            "ORDER_DELIVERED",
            "ORDER_CANCELLED",
            "CLIENT_ERASED",
        )
    }
}

@Entity(tableName = "erased_clients")
data class ErasedClientEntity(
    @PrimaryKey val clientId: String,
    val erasedAt: Long,
) {
    init {
        require(clientId.isNotBlank())
        require(erasedAt >= 0L)
    }
}

fun CategoryEntity.toDomain(): Category = Category(
    id = id,
    name = name,
    sortOrder = sortOrder,
    active = active,
)

fun Category.toEntity(): CategoryEntity = CategoryEntity(
    id = id,
    name = name,
    sortOrder = sortOrder,
    active = active,
)

fun ProductEntity.toDomain(): Product = Product(
    id = id,
    categoryId = categoryId,
    name = name,
    description = description,
    isCombo = isCombo,
    isAlcoholic = isAlcoholic,
    temperatureApplies = temperatureApplies,
    inStock = inStock,
    active = active,
    sortOrder = sortOrder,
)

fun Product.toEntity(): ProductEntity = ProductEntity(
    id = id,
    categoryId = categoryId,
    name = name,
    description = description,
    isCombo = isCombo,
    isAlcoholic = isAlcoholic,
    temperatureApplies = temperatureApplies,
    inStock = inStock,
    active = active,
    sortOrder = sortOrder,
)

fun ProductVariantEntity.toDomain(): ProductVariant = ProductVariant(
    id = id,
    productId = productId,
    label = label,
    naturalPriceCents = naturalPriceCents,
    coldPriceCents = coldPriceCents,
    naturalInStock = naturalInStock,
    coldInStock = coldInStock,
    hasReturnableDeposit = hasReturnableDeposit,
    depositPriceCents = depositPriceCents,
    active = active,
    sortOrder = sortOrder,
    stockCount = stockCount,
    stockSetAt = stockSetAt,
)

fun ProductVariant.toEntity(): ProductVariantEntity = ProductVariantEntity(
    id = id,
    productId = productId,
    label = label,
    naturalPriceCents = naturalPriceCents,
    coldPriceCents = coldPriceCents,
    naturalInStock = naturalInStock,
    coldInStock = coldInStock,
    hasReturnableDeposit = hasReturnableDeposit,
    depositPriceCents = depositPriceCents,
    active = active,
    sortOrder = sortOrder,
    stockCount = stockCount,
    stockSetAt = stockSetAt,
)

fun NeighborhoodEntity.toDomain(): Neighborhood = Neighborhood(
    id = id,
    name = name,
    deliveryFeeCents = deliveryFeeCents,
    sortOrder = sortOrder,
    active = active,
)

fun Neighborhood.toEntity(): NeighborhoodEntity = NeighborhoodEntity(
    id = id,
    name = name,
    deliveryFeeCents = deliveryFeeCents,
    sortOrder = sortOrder,
    active = active,
)

fun StoreSettingsEntity.toDomain(): StoreSettings = StoreSettings(
    storeName = storeName,
    isOpen = isOpen,
    useSchedule = useSchedule,
    alcoholCutoffEnabled = alcoholCutoffEnabled,
    alcoholStartMinute = alcoholStartMinute,
    alcoholEndMinute = alcoholEndMinute,
    minOrderCents = minOrderCents,
    estimatedDeliveryMinMinutes = estimatedDeliveryMinMinutes,
    estimatedDeliveryMaxMinutes = estimatedDeliveryMaxMinutes,
    acceptPix = acceptPix,
    acceptCardOnDelivery = acceptCardOnDelivery,
    acceptCash = acceptCash,
    pixKey = pixKey,
    pixHolderName = pixHolderName,
    newNumberPixFirst = newNumberPixFirst,
    maxOpenOrdersPerClient = maxOpenOrdersPerClient,
    maxUnitsPerItem = maxUnitsPerItem,
    inactiveClientRetentionDays = inactiveClientRetentionDays,
    cityDeliveryFeeCents = cityDeliveryFeeCents,
)

fun StoreSettings.toEntity(nextOrderNumber: Int): StoreSettingsEntity = StoreSettingsEntity(
    singleton = 1,
    storeName = storeName,
    isOpen = isOpen,
    useSchedule = useSchedule,
    alcoholCutoffEnabled = alcoholCutoffEnabled,
    alcoholStartMinute = alcoholStartMinute,
    alcoholEndMinute = alcoholEndMinute,
    minOrderCents = minOrderCents,
    estimatedDeliveryMinMinutes = estimatedDeliveryMinMinutes,
    estimatedDeliveryMaxMinutes = estimatedDeliveryMaxMinutes,
    acceptPix = acceptPix,
    acceptCardOnDelivery = acceptCardOnDelivery,
    acceptCash = acceptCash,
    pixKey = pixKey,
    pixHolderName = pixHolderName,
    newNumberPixFirst = newNumberPixFirst,
    maxOpenOrdersPerClient = maxOpenOrdersPerClient,
    maxUnitsPerItem = maxUnitsPerItem,
    inactiveClientRetentionDays = inactiveClientRetentionDays,
    nextOrderNumber = nextOrderNumber,
    cityDeliveryFeeCents = cityDeliveryFeeCents,
)

fun StoreHoursEntity.toDomain(): StoreHours = StoreHours(
    id = id,
    dayOfWeek = dayOfWeek,
    openMinute = openMinute,
    closeMinute = closeMinute,
)

fun StoreHours.toEntity(): StoreHoursEntity = StoreHoursEntity(
    id = id,
    dayOfWeek = dayOfWeek,
    openMinute = openMinute,
    closeMinute = closeMinute,
)

fun OrderEntity.toDomain(): Order = Order(
    id = id,
    orderNumber = orderNumber,
    clientId = clientId,
    conversationId = conversationId,
    status = OrderStatus.valueOf(status),
    subtotalCents = subtotalCents,
    depositTotalCents = depositTotalCents,
    deliveryFeeCents = deliveryFeeCents,
    totalCents = totalCents,
    paymentMethod = PaymentMethod.valueOf(paymentMethod),
    cashChangeForCents = cashChangeForCents,
    pixPrepayRequired = pixPrepayRequired,
    neighborhoodId = neighborhoodId,
    neighborhoodName = neighborhoodName,
    deliveryAddress = deliveryAddress,
    deliveryReference = deliveryReference,
    hasLocationPin = hasLocationPin,
    customerNameSnapshot = customerNameSnapshot,
    customerPhoneSnapshot = customerPhoneSnapshot,
    isNewCustomer = isNewCustomer,
    containsAlcohol = containsAlcohol,
    age18ConfirmedAt = age18ConfirmedAt,
    needsBottleExchange = needsBottleExchange,
    estimatedDeliveryLabel = estimatedDeliveryLabel,
    createdAt = createdAt,
    acceptedAt = acceptedAt,
    dispatchedAt = dispatchedAt,
    deliveredAt = deliveredAt,
    cancelledAt = cancelledAt,
    cancelReason = cancelReason,
    recebimento = Recebimento.valueOf(recebimento),
    observacao = observacao,
    previsaoDe = previsaoDe,
    previsaoAte = previsaoAte,
)

fun Order.toEntity(): OrderEntity = OrderEntity(
    id = id,
    orderNumber = orderNumber,
    clientId = clientId,
    conversationId = conversationId,
    status = status.name,
    subtotalCents = subtotalCents,
    depositTotalCents = depositTotalCents,
    deliveryFeeCents = deliveryFeeCents,
    totalCents = totalCents,
    paymentMethod = paymentMethod.name,
    cashChangeForCents = cashChangeForCents,
    pixPrepayRequired = pixPrepayRequired,
    neighborhoodId = neighborhoodId,
    neighborhoodName = neighborhoodName,
    deliveryAddress = deliveryAddress,
    deliveryReference = deliveryReference,
    hasLocationPin = hasLocationPin,
    customerNameSnapshot = customerNameSnapshot,
    customerPhoneSnapshot = customerPhoneSnapshot,
    isNewCustomer = isNewCustomer,
    containsAlcohol = containsAlcohol,
    age18ConfirmedAt = age18ConfirmedAt,
    needsBottleExchange = needsBottleExchange,
    estimatedDeliveryLabel = estimatedDeliveryLabel,
    createdAt = createdAt,
    acceptedAt = acceptedAt,
    dispatchedAt = dispatchedAt,
    deliveredAt = deliveredAt,
    cancelledAt = cancelledAt,
    cancelReason = cancelReason,
    recebimento = recebimento.name,
    observacao = observacao,
    previsaoDe = previsaoDe,
    previsaoAte = previsaoAte,
)

fun OrderItemEntity.toDomain(): OrderItem = OrderItem(
    id = id,
    orderId = orderId,
    productId = productId,
    variantId = variantId,
    productNameSnapshot = productNameSnapshot,
    variantLabelSnapshot = variantLabelSnapshot,
    temperature = Temperature.valueOf(temperature),
    quantity = quantity,
    unitPriceCents = unitPriceCents,
    lineTotalCents = lineTotalCents,
    isAlcoholicSnapshot = isAlcoholicSnapshot,
    hasReturnableDepositSnapshot = hasReturnableDepositSnapshot,
    customerBringsDeposit = customerBringsDeposit,
    depositUnitCentsSnapshot = depositUnitCentsSnapshot,
    depositLineTotalCents = depositLineTotalCents,
    detailsJson = detailsJson,
)

fun OrderItem.toEntity(): OrderItemEntity = OrderItemEntity(
    id = id,
    orderId = orderId,
    productId = productId,
    variantId = variantId,
    productNameSnapshot = productNameSnapshot,
    variantLabelSnapshot = variantLabelSnapshot,
    temperature = temperature.name,
    quantity = quantity,
    unitPriceCents = unitPriceCents,
    lineTotalCents = lineTotalCents,
    isAlcoholicSnapshot = isAlcoholicSnapshot,
    hasReturnableDepositSnapshot = hasReturnableDepositSnapshot,
    customerBringsDeposit = customerBringsDeposit,
    depositUnitCentsSnapshot = depositUnitCentsSnapshot,
    depositLineTotalCents = depositLineTotalCents,
    detailsJson = detailsJson,
)

fun ClientEntity.toCustomerProfile(): CustomerProfile = CustomerProfile(
    clientId = id,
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
)
