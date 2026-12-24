package com.barberflow.app.cardapio

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

internal val SP: ZoneId = ZoneId.of("America/Sao_Paulo")
internal fun hora(texto: String): Instant = LocalDateTime.parse(texto).atZone(SP).toInstant()
internal val SEXTA: LocalDate = LocalDate.parse("2026-12-25")

class DiaDaCasaTest {
    @Test fun viraAsSeis() {
        assertEquals(SEXTA, diaDaCasa(hora("2026-12-26T00:00:00"), SP))
        assertEquals(SEXTA, diaDaCasa(hora("2026-12-26T05:59:59"), SP))
        assertEquals(SEXTA.plusDays(1), diaDaCasa(hora("2026-12-26T06:00:00"), SP))
    }

    @Test fun meiaNoiteEMeiaDeSextaAindaEhSexta() {
        assertEquals(5, SEXTA.dayOfWeek.value)
        assertEquals(hora("2026-12-26T00:30:00"), instanteDoDia(SEXTA, 1470, SP))
        assertEquals(hora("2026-12-25T18:00:00"), instanteDoDia(SEXTA, 18 * 60, SP))
        assertThrows(IllegalArgumentException::class.java) { instanteDoDia(SEXTA, 1801, SP) }
    }

    @Test fun soHojeAcabaNaVirada() {
        val hoje = Acabou(SEXTA)
        assertTrue(hoje.valeEm(SEXTA)); assertFalse(hoje.valeEm(SEXTA.plusDays(1)))
        assertFalse(hoje.valeEm(SEXTA.minusDays(1)))
        assertTrue(Acabou(null).valeEm(LocalDate.parse("2027-06-01")))
    }

    @Test fun valeAteReabreNoDiaSeguinteENaoAntesComRelogioAtrasado() {
        val ateSexta = Acabou(SEXTA)
        assertTrue(ateSexta.valeAte(SEXTA.minusDays(5)))
        assertTrue(ateSexta.valeAte(SEXTA.minusDays(1)))
        assertTrue(ateSexta.valeAte(SEXTA))
        assertFalse(ateSexta.valeAte(SEXTA.plusDays(1)))
        assertTrue(Acabou(null).valeAte(LocalDate.parse("2027-06-01")))
    }

    @Test fun feijoadaQuartaESabado() {
        val dias = Dias(setOf(3, 6))
        assertFalse(SEXTA in dias); assertTrue(SEXTA.plusDays(1) in dias); assertTrue(SEXTA in Dias.TODOS)
        assertThrows(IllegalArgumentException::class.java) { Dias(emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { Dias(setOf(0)) }
    }
}
