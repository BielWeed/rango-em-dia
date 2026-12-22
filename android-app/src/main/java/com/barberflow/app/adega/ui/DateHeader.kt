package com.barberflow.app.adega.ui

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month

/**
 * Formata a data do topo da tela de Pedidos em português do Brasil, em caixa alta e sem "-feira"
 * (ex.: "TERÇA, 16 DE DEZEMBRO"), de forma independente do locale da JVM.
 */
internal fun formatTodayDateHeader(date: LocalDate): String {
    val weekday = when (date.dayOfWeek) {
        DayOfWeek.MONDAY -> "SEGUNDA"
        DayOfWeek.TUESDAY -> "TERÇA"
        DayOfWeek.WEDNESDAY -> "QUARTA"
        DayOfWeek.THURSDAY -> "QUINTA"
        DayOfWeek.FRIDAY -> "SEXTA"
        DayOfWeek.SATURDAY -> "SÁBADO"
        DayOfWeek.SUNDAY -> "DOMINGO"
    }
    val month = when (date.month) {
        Month.JANUARY -> "JANEIRO"
        Month.FEBRUARY -> "FEVEREIRO"
        Month.MARCH -> "MARÇO"
        Month.APRIL -> "ABRIL"
        Month.MAY -> "MAIO"
        Month.JUNE -> "JUNHO"
        Month.JULY -> "JULHO"
        Month.AUGUST -> "AGOSTO"
        Month.SEPTEMBER -> "SETEMBRO"
        Month.OCTOBER -> "OUTUBRO"
        Month.NOVEMBER -> "NOVEMBRO"
        Month.DECEMBER -> "DEZEMBRO"
    }
    return "$weekday, ${date.dayOfMonth} DE $month"
}
