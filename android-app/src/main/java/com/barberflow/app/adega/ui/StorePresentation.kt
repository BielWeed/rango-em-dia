package com.barberflow.app.adega.ui

import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings

internal data class PixGuardResult(
    val settings: StoreSettings,
    val notice: String?,
)

/**
 * Garante a invariante da Fase 2: `newNumberPixFirst` nunca fica ligado sem Pix aceito com chave
 * (`settings.accepts(PaymentMethod.PIX)`).
 */
internal fun applyPixGuard(before: StoreSettings, after: StoreSettings): PixGuardResult {
    if (after.newNumberPixFirst && !after.accepts(PaymentMethod.PIX)) {
        return if (!before.newNumberPixFirst) {
            PixGuardResult(
                settings = before,
                notice = "Para exigir Pix antes, ligue o Pix e cadastre a chave.",
            )
        } else {
            PixGuardResult(
                settings = after.copy(newNumberPixFirst = false),
                notice = "Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir.",
            )
        }
    }
    return PixGuardResult(settings = after, notice = null)
}

internal const val NO_SHIFTS_LABEL = "Fechada · sem turnos"
internal const val NO_SHIFTS_WARNING = "Sem turnos cadastrados: o robô vai dizer que a casa está fechada o tempo todo."
internal const val UNREGISTERED_STORE_WARNING = "Toque para colocar o nome da casa. Sem ele o robô não responde."

/** Resume os turnos da loja para a linha de horário da aba Adega. */
internal fun hoursLabel(useSchedule: Boolean, hours: List<StoreHours>): String {
    if (!useSchedule) return "Sem horário"
    // Seguir horário sem turno nenhum = o robô responde "fechada" o tempo todo (revisão Opus T5, M1).
    if (hours.isEmpty()) return NO_SHIFTS_LABEL
    val distinctRanges = hours.map { it.openMinute to it.closeMinute }.distinct()
    if (distinctRanges.size == 1) {
        val (open, close) = distinctRanges.first()
        return "${formatShortHour(open)} às ${formatShortHour(close)}"
    }
    return "${hours.size} turnos"
}

/**
 * Resume os bairros ativos e a faixa de taxa de entrega ("8 bairros · R$ 5 a 12", "1 bairro · R$ 7", "Nenhum bairro")
 * e, quando a loja atende o resto da cidade ([cityFeeCents] preenchida; `0` é grátis), a taxa dele.
 */
internal fun neighborhoodsLabel(list: List<Neighborhood>, cityFeeCents: Long? = null): String {
    val active = list.filter { it.active }
    val cityText = cityFeeCents?.let { if (it == 0L) "Grátis" else AdegaMoney.formatShort(it) }
    if (active.isEmpty()) {
        return if (cityText != null) "Só o resto da cidade · $cityText" else "Nenhum bairro"
    }
    val countText = if (active.size == 1) "1 bairro" else "${active.size} bairros"
    val minFee = active.minOf { it.deliveryFeeCents }
    val maxFee = active.maxOf { it.deliveryFeeCents }
    val rangeText = if (minFee == maxFee) {
        AdegaMoney.formatShort(minFee)
    } else {
        "${AdegaMoney.formatShort(minFee)} a ${AdegaMoney.formatShort(maxFee).removePrefix("R$ ")}"
    }
    val base = "$countText · $rangeText"
    return if (cityText != null) "$base · resto da cidade $cityText" else base
}

/**
 * Resume o corte de álcool para a linha "Parar álcool a partir de".
 * Em [StoreSettings], o álcool é permitido entre `alcoholStartMinute` e `alcoholEndMinute`;
 * portanto a janela de corte (quando o álcool fica parado) vai de `alcoholEndMinute` até `alcoholStartMinute`.
 */
internal fun alcoholLabel(settings: StoreSettings): String {
    if (!settings.alcoholCutoffEnabled) return "Desligado"
    return "${formatShortHour(settings.alcoholEndMinute)} às ${formatShortHour(settings.alcoholStartMinute)}"
}

internal fun deliveryTimeLabel(settings: StoreSettings): String = settings.estimatedDeliveryLabel

internal fun pickupTimeLabel(minMinutes: Int, maxMinutes: Int): String =
    if (minMinutes == maxMinutes) "$minMinutes min" else "$minMinutes a $maxMinutes min"

/**
 * Monta a linha de preços de um produto na aba Cardápio:
 * - 1 variação ativa: `"R$ 9,99"`; várias: `"Lata R$ 6,50 · Fardo 12 R$ 69,90"`;
 * - preço principal = natural, senão gelada; gelada diferente da natural acrescenta `" (gelada R$ 6,90)"`;
 * - casco retornável > 0 acrescenta `" · sem casco para trocar + R$ 8"`;
 * - combo acrescenta `" · preço fechado"`.
 */
internal fun productPriceLine(product: Product, variants: List<ProductVariant>): String {
    val active = variants
        .filter { it.productId == product.id && it.active }
        .sortedBy { it.sortOrder }
    if (active.isEmpty()) return ""

    val base = if (active.size == 1) {
        formatVariantPrice(product, active.first())
    } else {
        active.joinToString(" · ") { variant ->
            "${variant.label.trim()} ${formatVariantPrice(product, variant)}"
        }
    }

    return buildString {
        append(base)
        val depositPrices = active
            .filter { it.hasReturnableDeposit && it.depositPriceCents > 0L }
            .map { it.depositPriceCents }
            .distinct()
        if (depositPrices.size == 1) {
            append(" · sem casco para trocar + ")
            append(AdegaMoney.formatShort(depositPrices.first()))
        } else if (depositPrices.size > 1) {
            val minDeposit = depositPrices.minOf { it }
            val maxDeposit = depositPrices.maxOf { it }
            append(" · sem casco para trocar + ")
            append(AdegaMoney.formatShort(minDeposit))
            append(" a ")
            append(AdegaMoney.formatShort(maxDeposit).removePrefix("R$ "))
        }
        if (product.isCombo) {
            append(" · preço fechado")
        }
    }
}

/** Monta o subtítulo curto do produto na aba Cardápio ("Gelada ou natural", "Retornável · gelada ou natural", "Combo", "Só natural", ""). */
internal fun productSubtitle(product: Product, variants: List<ProductVariant>): String {
    if (product.isCombo) return "Combo"
    val active = variants.filter { it.productId == product.id && it.active }
    val hasDeposit = active.any { it.hasReturnableDeposit }
    if (!product.temperatureApplies) {
        return if (hasDeposit) "Retornável" else ""
    }
    val hasCold = active.any { it.coldPriceCents != null }
    val hasNatural = active.any { it.naturalPriceCents != null }
    val tempLabel = when {
        hasCold && hasNatural -> "Gelada ou natural"
        hasCold -> "Só gelada"
        hasNatural -> "Só natural"
        else -> ""
    }
    return when {
        hasDeposit && tempLabel.isNotEmpty() ->
            "Retornável · ${tempLabel.replaceFirstChar { it.lowercaseChar() }}"
        hasDeposit -> "Retornável"
        else -> tempLabel
    }
}

private fun formatVariantPrice(product: Product, variant: ProductVariant): String {
    if (!product.temperatureApplies) {
        // Sem temperatura o pedido cobra o preço natural (Temperature.NONE); o gelado nem aparece.
        return variant.naturalPriceCents?.let(AdegaMoney::format) ?: "sem preço"
    }
    val natural = variant.naturalPriceCents
    val cold = variant.coldPriceCents
    return when {
        natural != null && cold != null && cold != natural ->
            "${AdegaMoney.format(natural)} (gelada ${AdegaMoney.format(cold)})"
        natural != null -> AdegaMoney.format(natural)
        cold != null -> AdegaMoney.format(cold)
        else -> ""
    }
}

private fun formatShortHour(minute: Int): String {
    val clamped = minute.coerceIn(0, 1439)
    val hour = clamped / 60
    val mins = clamped % 60
    return if (mins == 0) "${hour}h" else "${hour}h${mins.toString().padStart(2, '0')}"
}
