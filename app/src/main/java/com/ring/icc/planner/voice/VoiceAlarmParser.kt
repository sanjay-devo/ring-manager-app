package com.ring.icc.planner.voice

import com.ring.icc.data.PlannerAlarm
import com.ring.icc.planner.AlarmMath
import java.time.DayOfWeek
import java.util.Calendar

/** Raw AlarmClock extras pulled out of an Intent (null = extra absent), kept Android-free for unit tests. */
data class SetAlarmExtras(
    val hour: Int?,
    val minutes: Int?,
    val message: String?,
    /** AlarmClock.EXTRA_DAYS: java.util.Calendar day values (SUNDAY = 1 ... SATURDAY = 7). */
    val days: List<Int>?,
    val vibrate: Boolean?,
    val skipUi: Boolean,
)

/** A validated alarm to create through the Planner alarm engine. repeatMask 0 = one-time. */
data class NewAlarmSpec(val hour: Int, val minute: Int, val label: String, val repeatMask: Int, val vibrate: Boolean)

sealed interface SetAlarmParse {
    data class Ok(val spec: NewAlarmSpec) : SetAlarmParse
    /** No hour was given: nothing can be created without asking the user for a time. */
    data object MissingTime : SetAlarmParse
    data class Invalid(val reason: Reason) : SetAlarmParse
    enum class Reason { HOUR_OUT_OF_RANGE, MINUTE_OUT_OF_RANGE, BAD_DAY }
}

/** How a dismiss / cancel request picks alarms (AlarmClock.EXTRA_ALARM_SEARCH_MODE). */
sealed interface AlarmSearch {
    data object Next : AlarmSearch
    data object All : AlarmSearch
    data class Time(val hour: Int, val minute: Int) : AlarmSearch
    data class Label(val label: String) : AlarmSearch
}

object VoiceAlarmParser {
    // Values of AlarmClock.ALARM_SEARCH_MODE_* (duplicated so this file stays Android-free).
    const val MODE_TIME = "android.time"
    const val MODE_NEXT = "android.next"
    const val MODE_LABEL = "android.label"
    const val MODE_ALL = "android.all"

    fun parseSet(x: SetAlarmExtras): SetAlarmParse {
        val hour = x.hour ?: return SetAlarmParse.MissingTime
        if (hour !in 0..23) return SetAlarmParse.Invalid(SetAlarmParse.Reason.HOUR_OUT_OF_RANGE)
        val minute = x.minutes ?: 0
        if (minute !in 0..59) return SetAlarmParse.Invalid(SetAlarmParse.Reason.MINUTE_OUT_OF_RANGE)
        val mask = daysToMask(x.days.orEmpty()) ?: return SetAlarmParse.Invalid(SetAlarmParse.Reason.BAD_DAY)
        return SetAlarmParse.Ok(NewAlarmSpec(hour, minute, normalizeLabel(x.message), mask, x.vibrate ?: true))
    }

    /** Calendar day (SUNDAY = 1 ... SATURDAY = 7) to the Planner mask bit (bit0 = Monday). Null when invalid. */
    fun calendarDayToBit(day: Int): Int? {
        if (day !in Calendar.SUNDAY..Calendar.SATURDAY) return null
        val dow = if (day == Calendar.SUNDAY) DayOfWeek.SUNDAY else DayOfWeek.of(day - 1)
        return AlarmMath.dayBit(dow)
    }

    /** Empty list = one-time alarm (mask 0). Null when any day value is invalid. */
    fun daysToMask(days: List<Int>): Int? {
        var mask = 0
        for (d in days) mask = mask or (calendarDayToBit(d) ?: return null)
        return mask
    }

    fun normalizeLabel(label: String?): String = label?.trim()?.replace(Regex("\\s+"), " ")?.take(60).orEmpty()

    /**
     * Search for a dismiss/cancel request. TIME mode needs a valid hour; EXTRA_IS_PM (when given) turns a 12-hour
     * value into 24-hour. Returns null when the request cannot identify any alarm.
     */
    fun parseSearch(mode: String?, hour: Int?, minutes: Int?, isPm: Boolean?, label: String?): AlarmSearch? = when (mode) {
        null, MODE_NEXT -> AlarmSearch.Next
        MODE_ALL -> AlarmSearch.All
        MODE_LABEL -> normalizeLabel(label).takeIf { it.isNotEmpty() }?.let { AlarmSearch.Label(it) }
        MODE_TIME -> {
            val h = hour?.let { to24h(it, isPm) }
            val m = minutes ?: 0
            if (h == null || m !in 0..59) null else AlarmSearch.Time(h, m)
        }
        else -> null
    }

    fun to24h(hour: Int, isPm: Boolean?): Int? = when {
        isPm == null -> hour.takeIf { it in 0..23 }
        hour !in 1..12 -> hour.takeIf { it in 0..23 } // already 24-hour (e.g. 19 with isPm=true)
        isPm -> if (hour == 12) 12 else hour + 12
        else -> if (hour == 12) 0 else hour
    }

    /** Same time, same repeat days and same label (case-insensitive): treated as the same alarm. */
    fun isDuplicate(existing: PlannerAlarm, spec: NewAlarmSpec): Boolean =
        existing.hour == spec.hour && existing.minute == spec.minute &&
            existing.repeatMask == spec.repeatMask &&
            normalizeLabel(existing.title).equals(spec.label, ignoreCase = true)

    fun matches(alarm: PlannerAlarm, search: AlarmSearch): Boolean = when (search) {
        AlarmSearch.All, AlarmSearch.Next -> true
        is AlarmSearch.Time -> alarm.hour == search.hour && alarm.minute == search.minute
        is AlarmSearch.Label -> normalizeLabel(alarm.title).equals(search.label, ignoreCase = true)
    }
}
