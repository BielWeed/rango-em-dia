package com.barberflow.app.activation

import com.barberflow.app.cardapio.hora
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Faltando 2 dias ou menos o teste grátis fica em destaque e o lembrete único sai (desenho 19/12/2026). */
internal val TRIAL_ENDING_SOON_WINDOW: Duration = Duration.ofDays(2)

/** Faltando 5 dias ou menos a faixa do plano pago aparece no painel (em destaque) e o lembrete único sai. */
internal val PAID_ENDING_SOON_WINDOW: Duration = Duration.ofDays(5)

/** O que o painel diz quando o teste acabou (texto do desenho; o dono pode trocar depois). */
internal const val TRIAL_EXPIRED_MESSAGE =
    "Seu teste acabou. Seus dados estão salvos. O atendimento automático parou. Para continuar, fale com a gente."

/** Linha de estado da tela de Ativação com o teste vencido. */
internal const val TRIAL_OVER_STATUS = "Teste grátis acabou"

/** Linha de estado da tela de Ativação com o plano pago vencido. */
internal const val PAID_OVER_STATUS = "Plano pago acabou"

/** Linha de estado quando só a data do celular, ainda não confirmada, diz que o prazo acabou. */
internal const val CLOCK_DOUBT_STATUS = "Confira a data do celular"
internal const val FIX_CLOCK_HINT = "Acerte a data e a hora em Configurações do celular."
private const val CONTACT_US_HINT = "Fale com a gente para continuar."

/** Sem afirmar que acabou: pela data do celular, já teria. */
internal fun clockDoubtText(trial: Boolean): String =
    "$CLOCK_DOUBT_STATUS. Por ela, seu ${if (trial) "teste grátis" else "plano"} já teria acabado, e o robô parou."

/** O que dizer no lugar de "não ativado" quando o aparelho já teve prazo: o que houve e o que fazer. */
internal data class LicenseEnded(val status: String, val hint: String) {
    val sentence: String get() = "$status. $hint"
}

/** `null`: nunca ativou ou está ativo, e valem os textos de sempre. */
internal fun whyLicenseEnded(trialExpired: Boolean, paidExpired: Boolean, unconfirmedClock: Boolean): LicenseEnded? = when {
    !trialExpired && !paidExpired -> null
    unconfirmedClock -> LicenseEnded(CLOCK_DOUBT_STATUS, FIX_CLOCK_HINT)
    trialExpired -> LicenseEnded(TRIAL_OVER_STATUS, CONTACT_US_HINT)
    else -> LicenseEnded(PAID_OVER_STATUS, CONTACT_US_HINT)
}

internal val ActivationView.licenseEnded: LicenseEnded?
    get() = whyLicenseEnded(trialExpired, paidExpired, expiredByUnconfirmedClock)

/** Dia e mês (`"18/04"`) no fuso do negócio, sem depender do idioma do celular. */
internal fun formatShortDayMonth(endsAt: Instant, zone: ZoneId): String {
    val date = endsAt.atZone(zone).toLocalDate()
    val day = date.dayOfMonth.toString().padStart(2, '0')
    val month = date.monthValue.toString().padStart(2, '0')
    return "$day/$month"
}

/**
 * Dia da semana e data no fuso do NEGÓCIO (`bot_settings.timezone`), em português do Brasil e sem depender do idioma
 * do celular: `"sábado, 26/12"`. O gerador marca o fim às 23:59:59 de São Paulo, que no UTC já é o dia
 * seguinte; por isso o fuso nunca pode ser o do UTC. Em outro fuso o fim não cai às 23h59, e aí a hora vai junto:
 * `"sábado, 26/12 às 21h59"`.
 */
internal fun formatTrialEndDay(endsAt: Instant, zone: ZoneId): String {
    val end = endsAt.atZone(zone)
    val weekday = when (end.dayOfWeek) {
        DayOfWeek.MONDAY -> "segunda-feira"
        DayOfWeek.TUESDAY -> "terça-feira"
        DayOfWeek.WEDNESDAY -> "quarta-feira"
        DayOfWeek.THURSDAY -> "quinta-feira"
        DayOfWeek.FRIDAY -> "sexta-feira"
        DayOfWeek.SATURDAY -> "sábado"
        DayOfWeek.SUNDAY -> "domingo"
    }
    val day = "$weekday, ${formatShortDayMonth(endsAt, zone)}"
    return if (end.hour == 23 && end.minute == 59) day else "$day às ${hora(endsAt, zone)}"
}

/** Faixa na tela inicial: `"Teste grátis: termina sábado, 26/12"`. */
internal fun trialBannerText(endsAt: Instant, zone: ZoneId): String =
    "Teste grátis: termina ${formatTrialEndDay(endsAt, zone)}"

/** Linha de estado da tela de Ativação durante o teste: `"Teste grátis até sábado, 26/12"`. */
internal fun trialStatusText(endsAt: Instant, zone: ZoneId): String =
    "Teste grátis até ${formatTrialEndDay(endsAt, zone)}"

/** Título do lembrete único: `"Seu teste grátis termina sábado, 26/12"`. */
internal fun trialReminderTitle(endsAt: Instant, zone: ZoneId): String =
    "Seu teste grátis termina ${formatTrialEndDay(endsAt, zone)}"

/** Faixa na tela inicial nos últimos 5 dias do plano pago: `"Seu plano termina sábado, 18/04. Fale com a gente para renovar."`. */
internal fun paidBannerText(endsAt: Instant, zone: ZoneId): String =
    "Seu plano termina ${formatTrialEndDay(endsAt, zone)}. Fale com a gente para renovar."

/** Linha de estado da tela de Ativação durante o plano pago (sempre): `"Plano pago até sábado, 18/04"`. */
internal fun paidStatusText(endsAt: Instant, zone: ZoneId): String =
    "Plano pago até ${formatTrialEndDay(endsAt, zone)}"

/** Título do lembrete único de 5 dias do plano pago: `"Seu plano termina sábado, 18/04"`. */
internal fun paidReminderTitle(endsAt: Instant, zone: ZoneId): String =
    "Seu plano termina ${formatTrialEndDay(endsAt, zone)}"

/** Mensagem quando o plano pago venceu (mesma estrutura do fim do teste, com o dia no fuso do negócio). */
internal fun paidExpiredMessage(endsAt: Instant?, zone: ZoneId): String = if (endsAt != null) {
    "Seu plano terminou em ${formatShortDayMonth(endsAt, zone)}. Seus dados estão salvos. O atendimento automático parou. Para continuar, fale com a gente."
} else {
    "Seu plano terminou. Seus dados estão salvos. O atendimento automático parou. Para continuar, fale com a gente."
}

/** Lembrete só em horário de gente: das 9h às 20h59 no fuso do negócio (o canal do aviso toca alto). */
internal fun isReminderHour(now: Instant, zone: ZoneId): Boolean = now.atZone(zone).hour in 9..20

/** Verdadeiro só enquanto o teste ainda vale E faltam 2 dias (48 h) ou menos. */
internal fun isTrialEndingSoon(endsAt: Instant, now: Instant): Boolean {
    if (!endsAt.isAfter(now)) return false
    return Duration.between(now, endsAt) <= TRIAL_ENDING_SOON_WINDOW
}

/** Verdadeiro só enquanto o plano pago ainda vale E faltam 5 dias (120 h) ou menos. */
internal fun isPaidEndingSoon(endsAt: Instant, now: Instant): Boolean {
    if (!endsAt.isAfter(now)) return false
    return Duration.between(now, endsAt) <= PAID_ENDING_SOON_WINDOW
}
