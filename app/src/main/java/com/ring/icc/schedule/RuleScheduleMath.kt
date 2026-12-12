package com.ring.icc.schedule

import com.ring.icc.data.SilentRule
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Evaluates all custom rules together. Any active rule keeps the phone silent. */
object RuleScheduleMath {
    fun isSilent(rules: List<SilentRule>, now: ZonedDateTime): Boolean =
        rules.any { isRuleActive(it, now) }

    private fun isRuleActive(rule: SilentRule, now: ZonedDateTime): Boolean {
        if (!rule.enabled || rule.days.isEmpty() || rule.silentMinutes == rule.ringMinutes) return false
        val minute = now.hour * 60 + now.minute
        val today = calendarDay(now.toLocalDate())
        val yesterday = calendarDay(now.toLocalDate().minusDays(1))
        return if (rule.silentMinutes < rule.ringMinutes) {
            today in rule.days && minute >= rule.silentMinutes && minute < rule.ringMinutes
        } else {
            (today in rule.days && minute >= rule.silentMinutes) ||
                (yesterday in rule.days && minute < rule.ringMinutes)
        }
    }

    /** Returns the next instant at which the aggregate silent/ring state changes. */
    fun nextTransition(rules: List<SilentRule>, now: ZonedDateTime): ZonedDateTime? {
        val active = rules.filter { it.enabled && it.days.isNotEmpty() && it.silentMinutes != it.ringMinutes }
        if (active.isEmpty()) return null
        val current = isSilent(active, now)
        val candidates = mutableSetOf<ZonedDateTime>()
        for (offset in 0..8) {
            val date = now.toLocalDate().plusDays(offset.toLong())
            val day = calendarDay(date)
            active.filter { day in it.days }.forEach { rule ->
                candidates += ZonedDateTime.of(date, LocalTime.of(rule.silentMinutes / 60, rule.silentMinutes % 60), now.zone)
                val endDate = if (rule.silentMinutes > rule.ringMinutes) date.plusDays(1) else date
                candidates += ZonedDateTime.of(endDate, LocalTime.of(rule.ringMinutes / 60, rule.ringMinutes % 60), now.zone)
            }
        }
        return candidates.asSequence().filter { it.isAfter(now) }.sorted().firstOrNull { candidate ->
            isSilent(active, candidate) != current
        }
    }

    private fun calendarDay(date: LocalDate): Int = date.dayOfWeek.value % 7 + 1
}
