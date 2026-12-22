package com.barberflow.app.adega.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class DateHeaderTest {
    @Test
    fun `formatTodayDateHeader formats all weekdays and months in pt-BR uppercase`() {
        assertEquals("SEGUNDA, 15 DE DEZEMBRO", formatTodayDateHeader(LocalDate.of(2025, 12, 15)))
        assertEquals("TERÇA, 16 DE DEZEMBRO", formatTodayDateHeader(LocalDate.of(2025, 12, 16)))
        assertEquals("QUARTA, 17 DE DEZEMBRO", formatTodayDateHeader(LocalDate.of(2025, 12, 17)))
        assertEquals("QUINTA, 18 DE DEZEMBRO", formatTodayDateHeader(LocalDate.of(2025, 12, 18)))
        assertEquals("SEXTA, 19 DE DEZEMBRO", formatTodayDateHeader(LocalDate.of(2025, 12, 19)))
        assertEquals("SÁBADO, 20 DE DEZEMBRO", formatTodayDateHeader(LocalDate.of(2025, 12, 20)))
        assertEquals("DOMINGO, 21 DE DEZEMBRO", formatTodayDateHeader(LocalDate.of(2025, 12, 21)))

        assertEquals("QUINTA, 1 DE JANEIRO", formatTodayDateHeader(LocalDate.of(2026, 1, 1)))
        assertEquals("DOMINGO, 1 DE FEVEREIRO", formatTodayDateHeader(LocalDate.of(2026, 2, 1)))
        assertEquals("DOMINGO, 1 DE MARÇO", formatTodayDateHeader(LocalDate.of(2026, 3, 1)))
        assertEquals("QUARTA, 1 DE ABRIL", formatTodayDateHeader(LocalDate.of(2026, 4, 1)))
        assertEquals("SEXTA, 1 DE MAIO", formatTodayDateHeader(LocalDate.of(2026, 5, 1)))
        assertEquals("SEGUNDA, 1 DE JUNHO", formatTodayDateHeader(LocalDate.of(2026, 6, 1)))
        assertEquals("QUARTA, 1 DE JULHO", formatTodayDateHeader(LocalDate.of(2026, 7, 1)))
        assertEquals("SÁBADO, 1 DE AGOSTO", formatTodayDateHeader(LocalDate.of(2026, 8, 1)))
        assertEquals("TERÇA, 1 DE SETEMBRO", formatTodayDateHeader(LocalDate.of(2026, 9, 1)))
        assertEquals("QUINTA, 1 DE OUTUBRO", formatTodayDateHeader(LocalDate.of(2026, 10, 1)))
        assertEquals("DOMINGO, 1 DE NOVEMBRO", formatTodayDateHeader(LocalDate.of(2026, 11, 1)))
    }
}
