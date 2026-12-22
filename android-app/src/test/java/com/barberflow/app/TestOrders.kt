package com.barberflow.app

import com.barberflow.app.adega.data.OrderEntity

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
