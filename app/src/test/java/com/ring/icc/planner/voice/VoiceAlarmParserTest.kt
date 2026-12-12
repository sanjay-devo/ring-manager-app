package com.ring.icc.planner.voice

import com.ring.icc.data.PlannerAlarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class VoiceAlarmParserTest {
    private fun extras(hour: Int? = 7, minutes: Int? = 30, message: String? = null, days: List<Int>? = null, vibrate: Boolean? = null) =
        SetAlarmExtras(hour, minutes, message, days, vibrate, skipUi = true)

    @Test fun validTimeLabelAndDefaults() {
        val ok = VoiceAlarmParser.parseSet(extras(message = "  Gym   time ")) as SetAlarmParse.Ok
        assertEquals(NewAlarmSpec(7, 30, "Gym time", 0, true), ok.spec)
    }

    @Test fun missingMinutesMeansOnTheHour() {
        val ok = VoiceAlarmParser.parseSet(extras(hour = 6, minutes = null)) as SetAlarmParse.Ok
        assertEquals(0, ok.spec.minute)
    }

    @Test fun missingHourAsksForTime() {
        assertEquals(SetAlarmParse.MissingTime, VoiceAlarmParser.parseSet(extras(hour = null)))
    }

    @Test fun invalidValuesAreRejected() {
        assertEquals(SetAlarmParse.Invalid(SetAlarmParse.Reason.HOUR_OUT_OF_RANGE), VoiceAlarmParser.parseSet(extras(hour = 24)))
        assertEquals(SetAlarmParse.Invalid(SetAlarmParse.Reason.HOUR_OUT_OF_RANGE), VoiceAlarmParser.parseSet(extras(hour = -1)))
        assertEquals(SetAlarmParse.Invalid(SetAlarmParse.Reason.MINUTE_OUT_OF_RANGE), VoiceAlarmParser.parseSet(extras(minutes = 60)))
        assertEquals(SetAlarmParse.Invalid(SetAlarmParse.Reason.BAD_DAY), VoiceAlarmParser.parseSet(extras(days = listOf(2, 9))))
    }

    @Test fun calendarDaysMapToPlannerMask() {
        // Planner mask: bit0 = Monday ... bit6 = Sunday.
        assertEquals(1, VoiceAlarmParser.calendarDayToBit(Calendar.MONDAY))
        assertEquals(1 shl 4, VoiceAlarmParser.calendarDayToBit(Calendar.FRIDAY))
        assertEquals(1 shl 5, VoiceAlarmParser.calendarDayToBit(Calendar.SATURDAY))
        assertEquals(1 shl 6, VoiceAlarmParser.calendarDayToBit(Calendar.SUNDAY))
        val weekdays = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY)
        assertEquals(0b0011111, VoiceAlarmParser.daysToMask(weekdays))
        assertEquals(127, VoiceAlarmParser.daysToMask((1..7).toList()))
        assertEquals(0, VoiceAlarmParser.daysToMask(emptyList()))
        val ok = VoiceAlarmParser.parseSet(extras(days = listOf(Calendar.SATURDAY, Calendar.SUNDAY))) as SetAlarmParse.Ok
        assertEquals(0b1100000, ok.spec.repeatMask)
    }

    @Test fun vibrateExtraIsHonored() {
        assertFalse((VoiceAlarmParser.parseSet(extras(vibrate = false)) as SetAlarmParse.Ok).spec.vibrate)
    }

    @Test fun twelveHourSearchValues() {
        assertEquals(19, VoiceAlarmParser.to24h(7, true))
        assertEquals(7, VoiceAlarmParser.to24h(7, false))
        assertEquals(0, VoiceAlarmParser.to24h(12, false))
        assertEquals(12, VoiceAlarmParser.to24h(12, true))
        assertEquals(19, VoiceAlarmParser.to24h(19, null))
        assertEquals(19, VoiceAlarmParser.to24h(19, true))
        assertNull(VoiceAlarmParser.to24h(25, null))
    }

    @Test fun searchModes() {
        assertEquals(AlarmSearch.Next, VoiceAlarmParser.parseSearch(null, null, null, null, null))
        assertEquals(AlarmSearch.All, VoiceAlarmParser.parseSearch(VoiceAlarmParser.MODE_ALL, null, null, null, null))
        assertEquals(AlarmSearch.Time(19, 0), VoiceAlarmParser.parseSearch(VoiceAlarmParser.MODE_TIME, 7, null, true, null))
        assertEquals(AlarmSearch.Label("gym"), VoiceAlarmParser.parseSearch(VoiceAlarmParser.MODE_LABEL, null, null, null, " gym "))
        assertNull(VoiceAlarmParser.parseSearch(VoiceAlarmParser.MODE_TIME, null, 30, null, null))
        assertNull(VoiceAlarmParser.parseSearch(VoiceAlarmParser.MODE_LABEL, null, null, null, "  "))
        assertNull(VoiceAlarmParser.parseSearch("android.unknown", 7, 0, null, null))
    }

    @Test fun duplicatesMatchTimeDaysAndLabel() {
        val spec = NewAlarmSpec(7, 30, "Gym", 0, true)
        assertTrue(VoiceAlarmParser.isDuplicate(PlannerAlarm(title = "gym", hour = 7, minute = 30, repeatMask = 0), spec))
        assertFalse(VoiceAlarmParser.isDuplicate(PlannerAlarm(title = "gym", hour = 7, minute = 31, repeatMask = 0), spec))
        assertFalse(VoiceAlarmParser.isDuplicate(PlannerAlarm(title = "gym", hour = 7, minute = 30, repeatMask = 127), spec))
        assertFalse(VoiceAlarmParser.isDuplicate(PlannerAlarm(title = "Work", hour = 7, minute = 30, repeatMask = 0), spec))
    }
}
