package com.ring.icc.planner

import com.ring.icc.data.PlannerAlarm
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** Pure alarm timing logic (no Android dependencies, unit-tested). */
object AlarmMath {
    const val EVERY_DAY = 127
    const val WEEKDAYS = 31
    const val WEEKEND = 96
    const val UPCOMING_LEAD_MS = 2 * 60 * 60 * 1000L
    val SNOOZE_CHOICES = listOf(5, 10, 15, 20)
    val SILENCE_CHOICES = listOf(1, 5, 10, 15, 20, 30)

    fun dayBit(day: DayOfWeek): Int = 1 shl (day.value - 1)

    fun isRepeating(mask: Int): Boolean = mask and EVERY_DAY != 0

    /**
     * Next regular ring time strictly after [now]. Wall-clock based via [ZonedDateTime.of], so DST gaps
     * shift forward (02:30 in a spring-forward gap rings at 03:30) and overlaps use the earlier offset.
     * Occurrences at or before [skipUntil] are skipped. One-time alarms (mask 0) ring at the next HH:MM.
     */
    fun nextTrigger(hour: Int, minute: Int, mask: Int, now: ZonedDateTime, skipUntil: Long? = null): ZonedDateTime {
        val time = LocalTime.of(hour, minute)
        val today = now.toLocalDate()
        for (offset in 0..15L) {
            val date = today.plusDays(offset)
            val candidate = ZonedDateTime.of(date, time, now.zone)
            if (!candidate.isAfter(now)) continue
            if (isRepeating(mask) && mask and dayBit(date.dayOfWeek) == 0) continue
            if (skipUntil != null && candidate.toInstant().toEpochMilli() <= skipUntil) continue
            return candidate
        }
        // Unreachable for valid input; fall back to tomorrow at that time.
        return ZonedDateTime.of(today.plusDays(1), time, now.zone)
    }

    /** When the alarm should ring next, honoring snooze. Null when nothing is pending. */
    fun effectiveNext(alarm: PlannerAlarm, now: ZonedDateTime): ZonedDateTime? {
        val nowMs = now.toInstant().toEpochMilli()
        alarm.snoozedUntil?.takeIf { it > nowMs }?.let { return Instant.ofEpochMilli(it).atZone(now.zone) }
        if (!alarm.enabled) return null
        return nextTrigger(alarm.hour, alarm.minute, alarm.repeatMask, now, alarm.skipUntil)
    }

    /** State after the alarm starts ringing: a one-time alarm switches itself off; snooze/skip are consumed. */
    fun afterFire(alarm: PlannerAlarm, nowMs: Long): PlannerAlarm = alarm.copy(
        enabled = if (isRepeating(alarm.repeatMask)) alarm.enabled else false,
        snoozedUntil = null,
        skipUntil = alarm.skipUntil?.takeIf { it > nowMs },
        nextAt = null,
    )

    fun snoozeUntil(nowMs: Long, minutes: Int): Long = nowMs + minutes.coerceIn(1, 60) * 60_000L

    /** "Skip next": skip the next regular occurrence of a repeating alarm. */
    fun skipNext(alarm: PlannerAlarm, now: ZonedDateTime): PlannerAlarm {
        val next = nextTrigger(alarm.hour, alarm.minute, alarm.repeatMask, now, alarm.skipUntil)
        return alarm.copy(skipUntil = next.toInstant().toEpochMilli(), snoozedUntil = null)
    }

    /** The occurrence a "Skip next" would skip / has skipped, if any is currently skipped. */
    fun isSkipping(alarm: PlannerAlarm, nowMs: Long): Boolean = alarm.skipUntil?.let { it > nowMs } == true

    /** (days, hours, minutes) until [atMs], rounding up to the next whole minute like Google Clock. */
    fun untilParts(nowMs: Long, atMs: Long): Triple<Int, Int, Int> {
        val totalMinutes = ((atMs - nowMs).coerceAtLeast(0) + 59_999) / 60_000
        val days = (totalMinutes / (24 * 60)).toInt()
        val hours = ((totalMinutes % (24 * 60)) / 60).toInt()
        val minutes = (totalMinutes % 60).toInt()
        return Triple(days, hours, minutes)
    }

    /** Calendar days between today and the ring day: 0 = today, 1 = tomorrow. */
    fun dayOffset(now: ZonedDateTime, at: ZonedDateTime): Long =
        ChronoUnit.DAYS.between(now.toLocalDate(), at.withZoneSameInstant(now.zone).toLocalDate())

    /** Ordered Monday..Sunday days of a mask. */
    fun days(mask: Int): List<DayOfWeek> = DayOfWeek.entries.filter { mask and dayBit(it) != 0 }
}
