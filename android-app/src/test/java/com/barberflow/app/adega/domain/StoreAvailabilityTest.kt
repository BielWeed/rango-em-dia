package com.barberflow.app.adega.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class StoreAvailabilityTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val friday = LocalDate.of(2026, 12, 18) // ISO 5
    private val saturday = LocalDate.of(2026, 12, 19) // ISO 6
    private val sunday = LocalDate.of(2026, 12, 20) // ISO 7
    private val monday = LocalDate.of(2026, 12, 21) // ISO 1
    private val nextFriday = LocalDate.of(2026, 12, 25) // ISO 5

    private fun instant(date: LocalDate, hour: Int, minute: Int): Instant =
        ZonedDateTime.of(date, LocalTime.of(hour, minute), zone).toInstant()

    @Test
    fun `friday overnight shift covers saturday 1h30`() {
        val hours = listOf(StoreHours("h-fri", dayOfWeek = 5, openMinute = 900, closeMinute = 180))
        val settings = StoreSettings(isOpen = true, useSchedule = true)

        assertTrue(StoreAvailability.isWithinHours(hours, LocalDateTime.of(saturday, LocalTime.of(1, 30))))

        val status = StoreAvailability.evaluate(settings, hours, instant(saturday, 1, 30), zone)
        assertTrue(status.open)
        assertNull(status.closedReason)
        assertNull(status.nextOpeningAt)
        assertTrue(status.alcoholAllowed)
    }

    @Test
    fun `sunday overnight shift wraps to monday`() {
        val hours = listOf(StoreHours("h-sun", dayOfWeek = 7, openMinute = 900, closeMinute = 180))
        val settings = StoreSettings(isOpen = true, useSchedule = true)

        val openAt2am = StoreAvailability.evaluate(settings, hours, instant(monday, 2, 0), zone)
        assertTrue(openAt2am.open)
        assertNull(openAt2am.closedReason)
        assertNull(openAt2am.nextOpeningAt)

        assertTrue(StoreAvailability.isWithinHours(hours, LocalDateTime.of(monday, LocalTime.of(2, 59))))
        assertFalse(StoreAvailability.isWithinHours(hours, LocalDateTime.of(monday, LocalTime.of(3, 0))))

        val closedAt3am = StoreAvailability.evaluate(settings, hours, instant(monday, 3, 0), zone)
        assertFalse(closedAt3am.open)
        assertEquals(StoreClosedReason.OUTSIDE_HOURS, closedAt3am.closedReason)
        assertEquals(
            ZonedDateTime.of(sunday.plusWeeks(1), LocalTime.of(15, 0), zone),
            closedAt3am.nextOpeningAt,
        )
    }

    @Test
    fun `manual switch closes even inside hours`() {
        val hours = listOf(StoreHours("h-fri", dayOfWeek = 5, openMinute = 900, closeMinute = 180))
        val settings = StoreSettings(
            isOpen = false,
            useSchedule = true,
            alcoholCutoffEnabled = true,
            alcoholStartMinute = 480,
            alcoholEndMinute = 1380,
        )

        val status = StoreAvailability.evaluate(settings, hours, instant(friday, 20, 0), zone)
        assertFalse(status.open)
        assertEquals(StoreClosedReason.MANUALLY_CLOSED, status.closedReason)
        assertNull(status.nextOpeningAt)
        assertTrue(status.alcoholAllowed)

        val afterAlcoholCutoff = StoreAvailability.evaluate(settings, hours, instant(friday, 23, 30), zone)
        assertFalse(afterAlcoholCutoff.open)
        assertEquals(StoreClosedReason.MANUALLY_CLOSED, afterAlcoholCutoff.closedReason)
        assertNull(afterAlcoholCutoff.nextOpeningAt)
        assertFalse(afterAlcoholCutoff.alcoholAllowed)
    }

    @Test
    fun `outside hours reports next opening`() {
        val hours = listOf(StoreHours("h-fri", dayOfWeek = 5, openMinute = 900, closeMinute = 180))
        val settings = StoreSettings(isOpen = true, useSchedule = true)

        val status = StoreAvailability.evaluate(settings, hours, instant(friday, 12, 0), zone)
        assertFalse(status.open)
        assertEquals(StoreClosedReason.OUTSIDE_HOURS, status.closedReason)
        assertEquals(ZonedDateTime.of(friday, LocalTime.of(15, 0), zone), status.nextOpeningAt)
    }

    @Test
    fun `without schedule only the switch matters`() {
        val emptyHours = emptyList<StoreHours>()
        val openSettings = StoreSettings(isOpen = true, useSchedule = false)
        val closedSettings = StoreSettings(isOpen = false, useSchedule = false)

        val openStatus = StoreAvailability.evaluate(openSettings, emptyHours, instant(friday, 4, 0), zone)
        assertTrue(openStatus.open)
        assertNull(openStatus.closedReason)
        assertNull(openStatus.nextOpeningAt)

        val closedStatus = StoreAvailability.evaluate(closedSettings, emptyHours, instant(friday, 20, 0), zone)
        assertFalse(closedStatus.open)
        assertEquals(StoreClosedReason.MANUALLY_CLOSED, closedStatus.closedReason)
        assertNull(closedStatus.nextOpeningAt)
    }

    @Test
    fun `alcohol window crossing midnight`() {
        val settings = StoreSettings(
            isOpen = true,
            alcoholCutoffEnabled = true,
            alcoholStartMinute = 1080, // 18:00
            alcoholEndMinute = 120, // 02:00
        )

        assertTrue(StoreAvailability.alcoholAllowed(settings, LocalTime.of(18, 0)))
        assertTrue(StoreAvailability.alcoholAllowed(settings, LocalTime.of(23, 0)))
        assertTrue(StoreAvailability.alcoholAllowed(settings, LocalTime.of(1, 59)))
        assertFalse(StoreAvailability.alcoholAllowed(settings, LocalTime.of(2, 0)))
        assertFalse(StoreAvailability.alcoholAllowed(settings, LocalTime.of(17, 59)))
    }

    @Test
    fun `no cutoff always allows alcohol`() {
        val settings = StoreSettings(
            isOpen = true,
            alcoholCutoffEnabled = false,
            alcoholStartMinute = 1080,
            alcoholEndMinute = 120,
        )

        assertTrue(StoreAvailability.alcoholAllowed(settings, LocalTime.of(3, 0)))
        assertTrue(StoreAvailability.alcoholAllowed(settings, LocalTime.of(12, 0)))
        assertTrue(StoreAvailability.alcoholAllowed(settings, LocalTime.of(23, 59)))
    }

    @Test
    fun `outside hours wraps next opening to next week and handles empty hours`() {
        val fridayOnly = listOf(StoreHours("h-fri", dayOfWeek = 5, openMinute = 900, closeMinute = 1380))
        val settings = StoreSettings(isOpen = true, useSchedule = true)

        val lateFriday = StoreAvailability.evaluate(settings, fridayOnly, instant(friday, 23, 30), zone)
        assertFalse(lateFriday.open)
        assertEquals(StoreClosedReason.OUTSIDE_HOURS, lateFriday.closedReason)
        assertEquals(ZonedDateTime.of(nextFriday, LocalTime.of(15, 0), zone), lateFriday.nextOpeningAt)

        val noShifts = StoreAvailability.evaluate(settings, emptyList(), instant(friday, 20, 0), zone)
        assertFalse(noShifts.open)
        assertEquals(StoreClosedReason.OUTSIDE_HOURS, noShifts.closedReason)
        assertNull(noShifts.nextOpeningAt)
    }

    @Test
    fun `outside hours picks earliest upcoming shift regardless of list order`() {
        val hours = listOf(
            StoreHours("h-night", dayOfWeek = 5, openMinute = 1080, closeMinute = 1380), // 18:00-23:00
            StoreHours("h-day", dayOfWeek = 5, openMinute = 600, closeMinute = 840), // 10:00-14:00
        )
        val settings = StoreSettings(isOpen = true, useSchedule = true)

        val morning = StoreAvailability.evaluate(settings, hours, instant(friday, 9, 0), zone)
        assertFalse(morning.open)
        assertEquals(ZonedDateTime.of(friday, LocalTime.of(10, 0), zone), morning.nextOpeningAt)

        val afternoonGap = StoreAvailability.evaluate(settings, hours, instant(friday, 15, 0), zone)
        assertFalse(afternoonGap.open)
        assertEquals(ZonedDateTime.of(friday, LocalTime.of(18, 0), zone), afternoonGap.nextOpeningAt)
    }
}
