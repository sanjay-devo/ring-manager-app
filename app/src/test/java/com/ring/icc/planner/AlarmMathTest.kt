package com.ring.icc.planner

import com.ring.icc.data.PlannerAlarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class AlarmMathTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val ny = ZoneId.of("America/New_York")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, zone: ZoneId = ist) = ZonedDateTime.of(y, mo, d, h, mi, 0, 0, zone)
    private fun ms(z: ZonedDateTime) = z.toInstant().toEpochMilli()

    // 2026-12-14 is a Monday.
    private val monday6am = at(2026, 12, 14, 6, 0)

    @Test fun oneTimeLaterTodayRingsToday() {
        assertEquals(at(2026, 12, 14, 7, 0), AlarmMath.nextTrigger(7, 0, 0, monday6am))
    }

    @Test fun oneTimeEarlierOrSameMinuteRingsTomorrow() {
        assertEquals(at(2026, 12, 15, 5, 0), AlarmMath.nextTrigger(5, 0, 0, monday6am))
        assertEquals(at(2026, 12, 15, 6, 0), AlarmMath.nextTrigger(6, 0, 0, monday6am))
    }

    @Test fun weekdaysFromFridayEveningRingsMonday() {
        val friday = at(2026, 12, 18, 20, 0)
        val next = AlarmMath.nextTrigger(7, 30, AlarmMath.WEEKDAYS, friday)
        assertEquals(at(2026, 12, 21, 7, 30), next)
        assertEquals(DayOfWeek.MONDAY, next.dayOfWeek)
    }

    @Test fun singleDayAfterItsTimeRingsNextWeek() {
        val wedMask = AlarmMath.dayBit(DayOfWeek.WEDNESDAY)
        val wed9am = at(2026, 12, 16, 9, 0)
        assertEquals(at(2026, 12, 23, 8, 0), AlarmMath.nextTrigger(8, 0, wedMask, wed9am))
        assertEquals(at(2026, 12, 16, 10, 0), AlarmMath.nextTrigger(10, 0, wedMask, wed9am))
    }

    @Test fun weekendMask() {
        assertEquals(at(2026, 12, 19, 9, 0), AlarmMath.nextTrigger(9, 0, AlarmMath.WEEKEND, monday6am))
    }

    @Test fun dstSpringForwardKeepsWallClock() {
        // US DST starts 2027-03-14 02:00 -> 03:00.
        val sat = at(2027, 3, 13, 8, 0, ny)
        val next = AlarmMath.nextTrigger(7, 0, AlarmMath.EVERY_DAY, sat)
        assertEquals(7, next.hour)
        assertEquals(14, next.dayOfMonth)
        assertEquals(ZoneOffset.ofHours(-4), next.offset)
        // 23 wall-clock hours but only 22 real hours across the gap.
        assertEquals(22L * 3600_000, ms(next) - ms(at(2027, 3, 13, 8, 0, ny)))
    }

    @Test fun dstGapTimeShiftsForward() {
        val sat = at(2027, 3, 13, 23, 0, ny)
        val next = AlarmMath.nextTrigger(2, 30, 0, sat)
        assertEquals(at(2027, 3, 14, 3, 30, ny), next)
    }

    @Test fun dstFallBackOverlapUsesEarlierOffset() {
        // US DST ends 2027-11-07 02:00 -> 01:00; 01:30 happens twice.
        val sat = at(2027, 11, 6, 22, 0, ny)
        val next = AlarmMath.nextTrigger(1, 30, 0, sat)
        assertEquals(ZoneOffset.ofHours(-4), next.offset)
    }

    @Test fun skipNextSkipsOnlyOneOccurrence() {
        val alarm = PlannerAlarm(id = 1, title = "", hour = 7, minute = 0, repeatMask = AlarmMath.EVERY_DAY)
        val skipped = AlarmMath.skipNext(alarm, monday6am)
        assertEquals(ms(at(2026, 12, 14, 7, 0)), skipped.skipUntil)
        assertEquals(at(2026, 12, 15, 7, 0), AlarmMath.effectiveNext(skipped, monday6am))
        assertTrue(AlarmMath.isSkipping(skipped, ms(monday6am)))
        // After the skipped time has passed the skip no longer matters.
        val tuesday = at(2026, 12, 15, 6, 0)
        assertEquals(at(2026, 12, 15, 7, 0), AlarmMath.nextTrigger(7, 0, AlarmMath.EVERY_DAY, tuesday, skipped.skipUntil))
        assertFalse(AlarmMath.isSkipping(skipped, ms(tuesday)))
    }

    @Test fun skipNextOnWeekdaysFromFridaySkipsMonday() {
        val friday = at(2026, 12, 18, 9, 0)
        val alarm = PlannerAlarm(id = 1, title = "", hour = 7, minute = 0, repeatMask = AlarmMath.WEEKDAYS)
        val skipped = AlarmMath.skipNext(alarm, friday)
        assertEquals(at(2026, 12, 22, 7, 0), AlarmMath.effectiveNext(skipped, friday))
    }

    @Test fun snoozeIsTenMinutesByDefaultAndOverridesSchedule() {
        val now = ms(at(2026, 12, 14, 7, 0))
        val until = AlarmMath.snoozeUntil(now, 10)
        assertEquals(now + 600_000, until)
        // A one-time alarm is disabled once it rings, but its snooze still fires.
        val fired = AlarmMath.afterFire(PlannerAlarm(id = 1, title = "", hour = 7, minute = 0, repeatMask = 0), now)
        val snoozed = fired.copy(snoozedUntil = until)
        assertFalse(snoozed.enabled)
        assertEquals(until, ms(AlarmMath.effectiveNext(snoozed, at(2026, 12, 14, 7, 0))!!))
        // Expired snooze falls back to the regular schedule (none for a disabled one-time alarm).
        assertNull(AlarmMath.effectiveNext(snoozed, at(2026, 12, 14, 7, 20)))
    }

    @Test fun snoozeLengthIsClamped() {
        assertEquals(60_000L, AlarmMath.snoozeUntil(0, 0))
        assertEquals(20 * 60_000L, AlarmMath.snoozeUntil(0, 20))
    }

    @Test fun oneTimeAlarmDisablesAfterFiringRepeatingStaysOn() {
        val now = ms(monday6am)
        val once = AlarmMath.afterFire(PlannerAlarm(id = 1, title = "", hour = 6, minute = 0, repeatMask = 0, snoozedUntil = now), now)
        assertFalse(once.enabled)
        assertNull(once.snoozedUntil)
        val daily = AlarmMath.afterFire(PlannerAlarm(id = 2, title = "", hour = 6, minute = 0, repeatMask = 127), now)
        assertTrue(daily.enabled)
        assertEquals(at(2026, 12, 15, 6, 0), AlarmMath.effectiveNext(daily, monday6am))
    }

    @Test fun disabledAlarmHasNoNextTime() {
        assertNull(AlarmMath.effectiveNext(PlannerAlarm(id = 1, title = "", hour = 7, minute = 0, enabled = false), monday6am))
    }

    @Test fun untilPartsRoundUpToMinute() {
        val now = ms(at(2026, 12, 14, 23, 40)) + 30_000
        assertEquals(Triple(0, 7, 20), AlarmMath.untilParts(now, ms(at(2026, 12, 15, 7, 0))))
        assertEquals(Triple(2, 1, 0), AlarmMath.untilParts(0, (49 * 60) * 60_000L))
        assertEquals(Triple(0, 0, 0), AlarmMath.untilParts(10, 10))
    }

    @Test fun dayOffsetTodayTomorrowLater() {
        assertEquals(0L, AlarmMath.dayOffset(monday6am, at(2026, 12, 14, 23, 0)))
        assertEquals(1L, AlarmMath.dayOffset(monday6am, at(2026, 12, 15, 0, 5)))
        assertEquals(3L, AlarmMath.dayOffset(monday6am, at(2026, 12, 17, 7, 0)))
    }

    @Test fun daysListIsMondayFirst() {
        assertEquals(listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY), AlarmMath.days(1 or 64))
    }
}
