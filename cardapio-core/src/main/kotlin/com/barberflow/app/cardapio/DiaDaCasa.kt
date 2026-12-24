package com.barberflow.app.cardapio

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** O dia da casa vira às 6h da manhã, em tudo: turno, dias em que vale, "só hoje" e caixa (§4.5 do desenho). */
const val VIRADA_MINUTO: Int = 6 * 60

/** Último minuto do dia da casa, contado da meia-noite em que ele começou: 6h do dia seguinte. */
const val FIM_DO_DIA_MINUTO: Int = 24 * 60 + VIRADA_MINUTO

/** Antes das 6h ainda é o dia anterior. */
fun diaDaCasa(agora: Instant, fuso: ZoneId): LocalDate {
    val local = agora.atZone(fuso)
    return if (local.hour * 60 + local.minute < VIRADA_MINUTO) local.toLocalDate().minusDays(1) else local.toLocalDate()
}

/** Minuto contado da meia-noite do [dia]: 1470 é 0h30 da madrugada seguinte, que ainda pertence ao [dia]. */
fun instanteDoDia(dia: LocalDate, minuto: Int, fuso: ZoneId): Instant {
    require(minuto in 0..FIM_DO_DIA_MINUTO) { "minuto fora do dia da casa" }
    return dia.atStartOfDay().plusMinutes(minuto.toLong()).atZone(fuso).toInstant()
}

/** Dias da semana em que algo vale (ISO: 1 = segunda … 7 = domingo). Vazio não existe: seria um item que nunca aparece. */
data class Dias(val iso: Set<Int>) {
    init {
        require(iso.isNotEmpty() && iso.all { it in 1..7 }) { "dias inválidos" }
    }

    operator fun contains(dia: LocalDate): Boolean = dia.dayOfWeek.value in iso

    companion object {
        val TODOS: Dias = Dias((1..7).toSet())
    }
}

/** "Acabou" ou "fechado": [soNoDia] guarda o dia da casa em que foi marcado ("só hoje") ou, para a casa, o último dia fechado; `null` = até alguém religar. */
data class Acabou(val soNoDia: LocalDate?) {
    fun valeEm(dia: LocalDate): Boolean = soNoDia == null || soNoDia == dia

    /** Só para o fechamento da casa: vale até [soNoDia], inclusive. Se o relógio voltar atrás, não reabre antes; passado o dia, reabre sempre. */
    fun valeAte(dia: LocalDate): Boolean = soNoDia == null || !dia.isAfter(soNoDia)
}
