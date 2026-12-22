package com.barberflow.app.adega.ui

import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import java.time.Instant
import java.time.ZoneId

/**
 * Textos exatos do roteiro (§4.2 "Compartilhar com o entregador" e §5 "Avisar cliente") e
 * normalização de telefone para links `wa.me`.
 */
internal object OrderMessages {
    private val WHITESPACE = Regex("\\s+")

    /** Monta a mensagem sem preços por item para enviar ao entregador (`roteiro-conversa.md` §4.2). */
    fun courierText(order: OrderWithItems, withEmojis: Boolean, zone: ZoneId): String {
        val o = order.order
        val createdTime = formatClockTime(o.createdAt, zone)
        val header = if (withEmojis) {
            "🛵 *ENTREGA — PEDIDO #${o.orderNumber}* ($createdTime)"
        } else {
            "*ENTREGA — PEDIDO #${o.orderNumber}* ($createdTime)"
        }

        val bottleQty = bottleExchangeQty(order.items)
        val bottleWord = if (bottleQty == 1) "casco" else "cascos"

        val alerts = buildList {
            if (o.containsAlcohol) {
                add(
                    if (withEmojis) "⚠️ *CONFERIR DOCUMENTO (+18)*"
                    else "*ATENÇÃO: CONFERIR DOCUMENTO (+18)*",
                )
            }
            if (o.needsBottleExchange && bottleQty > 0) {
                add(
                    if (withEmojis) "🔄 *TROCAR CASCO:* recolher $bottleQty $bottleWord"
                    else "*TROCAR CASCO:* recolher $bottleQty $bottleWord",
                )
            }
            if (o.isNewCustomer) {
                add(if (withEmojis) "🆕 *CLIENTE NOVO*" else "*CLIENTE NOVO*")
            }
            if (o.paymentMethod == PaymentMethod.PIX) {
                add(
                    if (withEmojis) "🏦 *PIX — CONFERIR NO BANCO ANTES DE SAIR*"
                    else "*PIX — CONFERIR NO BANCO ANTES DE SAIR*",
                )
            }
            if (o.paymentMethod == PaymentMethod.CARD) {
                add(if (withEmojis) "💳 *LEVAR MAQUININHA*" else "*LEVAR MAQUININHA*")
            }
        }

        val customerName = o.customerNameSnapshot.trim().ifEmpty { "Cliente" }
        val addressText = listOf(o.deliveryAddress.trim(), o.deliveryReference.trim())
            .filter { it.isNotEmpty() }
            .joinToString(", ")
        val neighborhood = o.neighborhoodName.trim()

        val deliveryBlock = buildList {
            add("*Cliente:* $customerName")
            if (addressText.isNotEmpty()) add("*Endereço:* $addressText")
            if (neighborhood.isNotEmpty()) add("*Bairro:* $neighborhood")
            if (o.hasLocationPin) {
                add(
                    if (withEmojis) "📍 *Mandou localização — ver na conversa da loja*"
                    else "*Mandou localização — ver na conversa da loja*",
                )
            }
        }

        val itemsBlock = buildList {
            add("*Itens:*")
            for (item in order.items) {
                add(formatCourierItemLine(item))
            }
        }

        val total = AdegaMoney.format(o.totalCents)
        val changeFor = o.cashChangeForCents
        val changeDue = o.changeDueCents
        val collectLine = when (o.paymentMethod) {
            PaymentMethod.PIX -> "R$ 0,00 (Pix — confirmar com a loja se caiu no banco)"
            PaymentMethod.CARD -> "*$total* na *maquininha*"
            PaymentMethod.CASH -> if (changeFor != null) "*$total* em *dinheiro*" else "*$total* em *dinheiro* (sem troco)"
        }
        val paymentBlock = buildList {
            add("*Cobrar na entrega:* $collectLine")
            if (o.paymentMethod == PaymentMethod.CASH && changeFor != null && changeDue != null) {
                add(
                    "*Troco para:* ${AdegaMoney.format(changeFor)} (*levar ${AdegaMoney.format(changeDue)} de troco*)",
                )
            }
        }

        val blocks = buildList {
            add(header)
            if (alerts.isNotEmpty()) add(alerts.joinToString("\n"))
            add(deliveryBlock.joinToString("\n"))
            add(itemsBlock.joinToString("\n"))
            add(paymentBlock.joinToString("\n"))
        }
        return blocks.joinToString("\n\n")
    }

    /** Monta a mensagem de "Avisar cliente" (saiu para entrega, `roteiro-conversa.md` §5). */
    fun customerDispatchText(order: OrderWithItems, withEmojis: Boolean): String {
        val o = order.order
        val firstName = firstNameOf(o.customerNameSnapshot)
        val namePart = if (firstName.isNotEmpty()) ", $firstName" else ""
        val header = if (withEmojis) {
            "🛵 *Seu pedido #${o.orderNumber} saiu para entrega$namePart!*"
        } else {
            "*Seu pedido #${o.orderNumber} saiu para entrega$namePart!*"
        }

        val paymentShort = when (o.paymentMethod) {
            PaymentMethod.PIX -> "Pix"
            PaymentMethod.CARD -> "cartão na entrega"
            PaymentMethod.CASH -> "dinheiro"
        }

        val bottleQty = bottleExchangeQty(order.items)
        val bottleWord = if (bottleQty == 1) "casco" else "cascos"

        val details = buildList {
            add("*Total:* ${AdegaMoney.format(o.totalCents)} ($paymentShort)")
            val changeFor = o.cashChangeForCents
            val changeDue = o.changeDueCents
            if (o.paymentMethod == PaymentMethod.CASH && changeFor != null && changeDue != null) {
                add("O entregador leva *${AdegaMoney.format(changeDue)}* de troco (para ${AdegaMoney.format(changeFor)}).")
            }
            if (o.needsBottleExchange && bottleQty > 0) {
                add(
                    if (withEmojis) "🔄 Deixe *$bottleQty $bottleWord* separado(s) para trocar na entrega."
                    else "Deixe *$bottleQty $bottleWord* separado(s) para trocar na entrega.",
                )
            }
            if (o.containsAlcohol) {
                add(
                    if (withEmojis) "⚠️ Tenha um *documento com foto* em mãos (bebida alcoólica)."
                    else "Tenha um *documento com foto* em mãos (bebida alcoólica).",
                )
            }
        }

        return "$header\n\n${details.joinToString("\n")}"
    }

    /**
     * Normaliza um telefone para os dígitos aceitos em `https://wa.me/<digits>`.
     * Recusa identificadores não telefônicos (ex.: `@lid`, letras), vazio e comprimentos fora de
     * 10..15 dígitos. Números nacionais sem DDI (10–11 dígitos) recebem prefixo `55`.
     */
    fun waMeDigits(phone: String): String? {
        val cleaned = phone
            .filterNot { it == '\u200E' || it == '\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
            .trim { it.isWhitespace() || Character.isSpaceChar(it) }
        if (cleaned.isEmpty()) return null
        if (!cleaned.all {
                it in '0'..'9' || it.isWhitespace() || Character.isSpaceChar(it) ||
                    it == '+' || it == '(' || it == ')' || it == '-' || it == '.'
            }
        ) {
            return null
        }
        if (cleaned.indexOf('+', startIndex = 1) != -1) return null
        val digits = cleaned.filter { it in '0'..'9' }
        // "034 99999-0000": o zero de discagem não existe no wa.me e viraria o número de outra pessoa.
        if (!cleaned.startsWith('+') && digits.startsWith('0')) return null
        return when (digits.length) {
            in 10..11 -> if (cleaned.startsWith('+')) digits else "55$digits"
            in 12..15 -> digits
            else -> null
        }
    }

    private fun bottleExchangeQty(items: List<OrderItem>): Int =
        items.filter { it.hasReturnableDepositSnapshot && it.customerBringsDeposit == true }
            .sumOf { it.quantity }

    private fun firstNameOf(raw: String): String =
        raw.replace("*", "").trim().split(WHITESPACE, limit = 2).firstOrNull().orEmpty()

    private fun formatClockTime(epochMs: Long, zone: ZoneId): String {
        val zoned = Instant.ofEpochMilli(epochMs).atZone(zone)
        val hour = zoned.hour.toString().padStart(2, '0')
        val minute = zoned.minute.toString().padStart(2, '0')
        return "$hour:$minute"
    }

    private fun formatCourierItemLine(item: OrderItem): String = buildString {
        val product = item.productNameSnapshot.trim()
        val variant = item.variantLabelSnapshot.trim()
        append("• ")
        append(item.quantity)
        append("x ")
        append(product)
        if (!isRedundantVariant(product, variant)) {
            append(" (")
            append(variant)
            append(')')
        }
        when (item.temperature) {
            Temperature.COLD -> append(" · gelada")
            Temperature.NATURAL -> append(" · natural")
            Temperature.NONE -> Unit
        }
    }

    private fun isRedundantVariant(productName: String, variantLabel: String): Boolean {
        if (variantLabel.isEmpty()) return true
        if (productName.equals(variantLabel, ignoreCase = true)) return true
        if (productName.startsWith("$variantLabel ", ignoreCase = true)) return true
        if (productName.endsWith(" $variantLabel", ignoreCase = true)) return true
        return false
    }
}
