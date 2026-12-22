package com.barberflow.app.adega.domain

import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Regras puras de funcionamento da loja e do corte de álcool.
 * Turno com `closeMinute < openMinute` vira a meia-noite e fecha no dia seguinte (7 → 1).
 */
object StoreAvailability {
    fun evaluate(
        settings: StoreSettings,
        hours: List<StoreHours>,
        now: Instant,
        zone: ZoneId,
    ): StoreStatus {
        val zonedNow = now.atZone(zone)
        val localNow = zonedNow.toLocalDateTime()
        val alcohol = alcoholAllowed(settings, localNow.toLocalTime())

        if (!settings.isOpen) {
            return StoreStatus(
                open = false,
                closedReason = StoreClosedReason.MANUALLY_CLOSED,
                alcoholAllowed = alcohol,
                nextOpeningAt = null,
            )
        }
        if (!settings.useSchedule || isWithinHours(hours, localNow)) {
            return StoreStatus(
                open = true,
                closedReason = null,
                alcoholAllowed = alcohol,
                nextOpeningAt = null,
            )
        }
        return StoreStatus(
            open = false,
            closedReason = StoreClosedReason.OUTSIDE_HOURS,
            alcoholAllowed = alcohol,
            nextOpeningAt = findNextOpening(hours, now, zonedNow, zone),
        )
    }

    fun isWithinHours(hours: List<StoreHours>, local: LocalDateTime): Boolean {
        val dayOfWeek = local.dayOfWeek.value
        val minuteOfDay = local.hour * 60 + local.minute
        return hours.any { shift ->
            if (!shift.crossesMidnight) {
                shift.dayOfWeek == dayOfWeek && minuteOfDay >= shift.openMinute && minuteOfDay < shift.closeMinute
            } else {
                val nextDay = if (shift.dayOfWeek == 7) 1 else shift.dayOfWeek + 1
                (shift.dayOfWeek == dayOfWeek && minuteOfDay >= shift.openMinute) ||
                    (nextDay == dayOfWeek && minuteOfDay < shift.closeMinute)
            }
        }
    }

    fun alcoholAllowed(settings: StoreSettings, local: LocalTime): Boolean {
        if (!settings.alcoholCutoffEnabled) return true
        val minuteOfDay = local.hour * 60 + local.minute
        val start = settings.alcoholStartMinute
        val end = settings.alcoholEndMinute
        return if (start < end) {
            minuteOfDay >= start && minuteOfDay < end
        } else {
            minuteOfDay >= start || minuteOfDay < end
        }
    }

    private fun findNextOpening(
        hours: List<StoreHours>,
        now: Instant,
        zonedNow: ZonedDateTime,
        zone: ZoneId,
    ): ZonedDateTime? {
        if (hours.isEmpty()) return null
        val startDate = zonedNow.toLocalDate()
        var earliest: ZonedDateTime? = null
        // Inclui o 7º dia para cobrir o mesmo dia da semana seguinte quando o turno de hoje já passou.
        for (dayOffset in 0L..7L) {
            val date = startDate.plusDays(dayOffset)
            val dow = date.dayOfWeek.value
            for (shift in hours) {
                if (shift.dayOfWeek != dow) continue
                val openTime = LocalTime.of(shift.openMinute / 60, shift.openMinute % 60)
                val candidate = ZonedDateTime.of(date, openTime, zone)
                if (!candidate.toInstant().isAfter(now)) continue
                if (earliest == null || candidate.toInstant().isBefore(earliest.toInstant())) {
                    earliest = candidate
                }
            }
        }
        return earliest
    }
}
