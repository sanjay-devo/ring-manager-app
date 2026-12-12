package com.ring.icc.schedule

import com.ring.icc.data.SilentRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Custom rules are Ring exceptions that repeat every day and override the daily Silent window. */
class RuleScheduleMathTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val all = (1..7).toSet()
    private val daily = DailyWindow(10 * 60, 16 * 60 + 45, all)
    private val lunch = SilentRule(name = "Lunch", startMinutes = 13 * 60 + 40, endMinutes = 14 * 60 + 10)

    /** 2026-12-12 is a Saturday. */
    private fun at(h: Int, m: Int, dayOffset: Long = 0) = ZonedDateTime.of(2026, 12, 12, h, m, 0, 0, zone).plusDays(dayOffset)

    private fun silent(rules: List<SilentRule>, t: ZonedDateTime, d: DailyWindow? = daily) = RuleScheduleMath.isSilent(d, rules, t)
    private fun next(rules: List<SilentRule>, t: ZonedDateTime, d: DailyWindow? = daily) = RuleScheduleMath.nextTransition(d, rules, t)

    @Test fun lunchRuleRingsInsideDailySilent() {
        val r = listOf(lunch)
        assertTrue(silent(r, at(13, 19)))
        assertTrue(silent(r, at(13, 39)))
        assertFalse(silent(r, at(13, 40)))   // 1:40 PM Ring
        assertFalse(silent(r, at(14, 9)))
        assertTrue(silent(r, at(14, 10)))    // 2:10 PM Silent
        assertTrue(silent(r, at(16, 44)))
        assertFalse(silent(r, at(16, 45)))   // 4:45 PM Ring
        assertFalse(silent(r, at(9, 59)))
        assertTrue(silent(r, at(10, 0)))
    }

    @Test fun nextTransitionWalksRingAndSilentChanges() {
        val r = listOf(lunch)
        assertEquals(at(13, 40), next(r, at(13, 19)))
        assertEquals(at(14, 10), next(r, at(13, 40)))
        assertEquals(at(16, 45), next(r, at(14, 10)))
        assertEquals(at(10, 0, 1), next(r, at(16, 45)))
        assertEquals(at(10, 0), next(r, at(8, 0)))
    }

    @Test fun overlappingRulesRingUntilLastOneEnds() {
        val meeting = SilentRule(name = "Meeting", startMinutes = 14 * 60, endMinutes = 14 * 60 + 30)
        val r = listOf(lunch, meeting)
        assertFalse(silent(r, at(13, 40)))
        assertFalse(silent(r, at(14, 10)))
        assertFalse(silent(r, at(14, 29)))
        assertTrue(silent(r, at(14, 30)))
        assertEquals(at(13, 40), next(r, at(13, 0)))
        assertEquals(at(14, 30), next(r, at(13, 50)))
        assertEquals(at(16, 45), next(r, at(14, 30)))
    }

    @Test fun overnightRuleInsideOvernightDailyWindow() {
        val night = DailyWindow(22 * 60, 7 * 60, all)
        val call = SilentRule(name = "Call", startMinutes = 23 * 60 + 30, endMinutes = 30)
        val r = listOf(call)
        assertTrue(silent(r, at(23, 0), night))
        assertFalse(silent(r, at(23, 30), night))
        assertFalse(silent(r, at(0, 15, 1), night))
        assertTrue(silent(r, at(0, 30, 1), night))
        assertFalse(silent(r, at(7, 0, 1), night))
        assertEquals(at(23, 30), next(r, at(23, 0), night))
        assertEquals(at(0, 30, 1), next(r, at(23, 30), night))
        assertEquals(at(7, 0, 1), next(r, at(0, 30, 1), night))
        assertEquals(at(22, 0, 1), next(r, at(7, 0, 1), night))
    }

    @Test fun overnightRuleRepeatsEveryDayWithDailyWindow() {
        val call = SilentRule(name = "Late", startMinutes = 16 * 60, endMinutes = 10 * 60 + 30)
        val r = listOf(call)
        // Ring from 4 pm until 10:30 am next day; daily Silent only takes 10:30 am to 4 pm.
        assertFalse(silent(r, at(10, 15)))
        assertTrue(silent(r, at(10, 30)))
        assertFalse(silent(r, at(16, 0)))
        assertEquals(at(10, 30, 1), next(r, at(16, 0)))
    }

    @Test fun ruleOutsideDailyWindowChangesNothing() {
        val evening = SilentRule(name = "Evening", startMinutes = 18 * 60, endMinutes = 19 * 60)
        assertFalse(silent(listOf(evening), at(18, 30)))
        assertEquals(at(10, 0, 1), next(listOf(evening), at(16, 45)))
    }

    @Test fun disabledRuleIsIgnored() {
        val off = lunch.copy(enabled = false)
        assertTrue(silent(listOf(off), at(13, 45)))
        assertEquals(at(16, 45), next(listOf(off), at(13, 0)))
    }

    @Test fun rulesApplyEveryDay() {
        for (d in 0L..6L) assertFalse(silent(listOf(lunch), at(13, 50, d)))
    }

    @Test fun dailyDaysStillApply() {
        val weekdays = DailyWindow(10 * 60, 16 * 60 + 45, setOf(2, 3, 4, 5, 6))
        assertFalse(silent(listOf(lunch), at(11, 0), weekdays))           // Saturday
        assertEquals(at(10, 0, 2), next(listOf(lunch), at(11, 0), weekdays)) // Monday 10:00
        assertTrue(silent(listOf(lunch), at(11, 0, 2), weekdays))
    }

    @Test fun ruleCoveringWholeWindowMeansNoChange() {
        val allDay = SilentRule(name = "Open", startMinutes = 9 * 60, endMinutes = 17 * 60)
        assertFalse(silent(listOf(allDay), at(12, 0)))
        assertNull(next(listOf(allDay), at(12, 0)))
        assertNull(next(emptyList(), at(12, 0), null))
    }
}
