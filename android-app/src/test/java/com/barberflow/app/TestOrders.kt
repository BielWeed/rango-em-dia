package com.barberflow.app

import com.barberflow.app.adega.data.OrderEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset

/** Pedido mínimo e válido para testes que só precisam de uma linha na tabela `orders`. */
internal fun testOrderEntity(
    id: String,
    orderNumber: Int = 1,
    clientId: String? = null,
    status: String = "NEW",
    createdAt: Long = 1_000L,
) = OrderEntity(
    id = id,
    orderNumber = orderNumber,
    clientId = clientId,
    conversationId = null,
    status = status,
    subtotalCents = 1_000L,
    depositTotalCents = 0L,
    deliveryFeeCents = 0L,
    totalCents = 1_000L,
    paymentMethod = "PIX",
    cashChangeForCents = null,
    pixPrepayRequired = false,
    neighborhoodId = null,
    neighborhoodName = "Centro",
    deliveryAddress = "Rua Sigilosa, 1",
    deliveryReference = "",
    hasLocationPin = false,
    customerNameSnapshot = "Cliente Sigiloso",
    customerPhoneSnapshot = "+5511987654321",
    isNewCustomer = false,
    containsAlcohol = false,
    age18ConfirmedAt = null,
    needsBottleExchange = false,
    estimatedDeliveryLabel = "",
    createdAt = createdAt,
)

/**
 * Muda o fuso da casa para que [agora] seja 15h (ou [hora]) nela. Quem usa a hora do computador junto com a virada das 6h precisa disto: sem
 * isso o teste falha só na bateria que cai de manhã cedo.
 */
internal suspend fun AppDatabase.casaNoMeioDaTarde(agora: Long, hora: LocalTime = LocalTime.of(15, 0)) {
    val aqui = Instant.ofEpochMilli(agora).atOffset(ZoneOffset.UTC).toLocalTime()
    val fuso = ZoneOffset.ofTotalSeconds((hora.toSecondOfDay() - aqui.toSecondOfDay()).let { if (it < -12 * 3_600) it + 24 * 3_600 else if (it > 12 * 3_600) it - 24 * 3_600 else it })
    dao().saveSettings((dao().settingsValue() ?: BotSettingsEntity()).copy(timezone = fuso.id))
}
