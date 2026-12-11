package com.ring.icc.schedule

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Pure time logic, kept free of Android types so it is unit-testable. */
object ScheduleMath {

    /** Next wall-clock occurrence of [minutesOfDay] strictly after [now], DST-safe. */
    fun nextTrigger(minutesOfDay: Int, now: ZonedDateTime): ZonedDateTime {
        val time = LocalTime.of(minutesOfDay / 60, minutesOfDay % 60)
        var date: LocalDate = now.toLocalDate()
        var candidate = ZonedDateTime.of(date, time, now.zone)
        if (!candidate.isAfter(now)) {
            date = date.plusDays(1)
            candidate = ZonedDateTime.of(date, time, now.zone)
        }
        return candidate
    }

    fun nextTriggerMillis(minutesOfDay: Int, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        nextTrigger(minutesOfDay, ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), zone))
            .toInstant().toEpochMilli()

    /**
     * Whether [nowMinutes] falls in the Silent window [silent, ring).
     * Handles windows that cross midnight (e.g. 22:00 to 07:00).
     */
    fun isInSilentWindow(silent: Int, ring: Int, nowMinutes: Int): Boolean = when {
        silent == ring -> false
        silent < ring -> nowMinutes in silent until ring
        else -> nowMinutes >= silent || nowMinutes < ring
    }

    fun minutesOf(now: ZonedDateTime): Int = now.hour * 60 + now.minute
}
