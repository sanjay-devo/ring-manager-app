package com.ring.icc.schedule

import com.ring.icc.data.SilentRule
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** The daily Silent window and the days it starts on (java.util.Calendar values, Sunday=1 ... Saturday=7). */
data class DailyWindow(val silentMinutes: Int, val ringMinutes: Int, val days: Set<Int>)

/**
 * Combined schedule logic, free of Android types.
 *
 * The phone is Silent while the daily window is active, except while an enabled custom rule is
 * active: a custom rule is a Ring exception and overrides the daily schedule. Custom rules repeat
 * every day.
 */
object RuleScheduleMath {

    fun isSilent(daily: DailyWindow?, rules: List<SilentRule>, now: ZonedDateTime): Boolean {
        if (rules.any { isRuleActive(it, now) }) return false
        return daily != null && isDailyActive(daily, now)
    }

    fun isDailyActive(daily: DailyWindow, now: ZonedDateTime): Boolean {
        if (daily.silentMinutes == daily.ringMinutes || daily.days.isEmpty()) return false
        val minute = now.hour * 60 + now.minute
        val today = calendarDay(now.toLocalDate())
        val yesterday = calendarDay(now.toLocalDate().minusDays(1))
        return if (daily.silentMinutes < daily.ringMinutes) {
            today in daily.days && minute >= daily.silentMinutes && minute < daily.ringMinutes
        } else {
            // Crosses midnight: the part after midnight belongs to the day the window started.
            (today in daily.days && minute >= daily.silentMinutes) ||
                (yesterday in daily.days && minute < daily.ringMinutes)
        }
    }

    fun isRuleActive(rule: SilentRule, now: ZonedDateTime): Boolean {
        if (!rule.enabled || rule.startMinutes == rule.endMinutes) return false
        val minute = now.hour * 60 + now.minute
        return if (rule.startMinutes < rule.endMinutes) {
            minute >= rule.startMinutes && minute < rule.endMinutes
        } else {
            minute >= rule.startMinutes || minute < rule.endMinutes
        }
    }

    /**
     * Next instant after [now] at which the expected mode changes (Silent to Ring or Ring to
     * Silent), or null when the phone is never silenced.
     */
    fun nextTransition(daily: DailyWindow?, rules: List<SilentRule>, now: ZonedDateTime): ZonedDateTime? {
        val usable = rules.filter { it.enabled && it.startMinutes != it.endMinutes }
        val dailyUsable = daily?.takeIf { it.silentMinutes != it.ringMinutes && it.days.isNotEmpty() } ?: return null
        val current = isSilent(dailyUsable, usable, now)
        val candidates = sortedSetOf<ZonedDateTime>()
        for (offset in -1..8) {
            val date = now.toLocalDate().plusDays(offset.toLong())
            candidates += at(date, dailyUsable.silentMinutes, now)
            candidates += at(date, dailyUsable.ringMinutes, now)
            usable.forEach { rule ->
                candidates += at(date, rule.startMinutes, now)
                candidates += at(date, rule.endMinutes, now)
            }
        }
        return candidates.firstOrNull { it.isAfter(now) && isSilent(dailyUsable, usable, it) != current }
    }

    private fun at(date: LocalDate, minutes: Int, now: ZonedDateTime): ZonedDateTime =
        ZonedDateTime.of(date, LocalTime.of(minutes / 60, minutes % 60), now.zone)

    internal fun calendarDay(date: LocalDate): Int = date.dayOfWeek.value % 7 + 1
}
