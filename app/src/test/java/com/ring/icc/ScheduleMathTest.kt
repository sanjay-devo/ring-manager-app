package com.ring.icc

import com.ring.icc.schedule.ScheduleMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleMathTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int) = ZonedDateTime.of(2026, 12, 12, h, m, 0, 0, ist)
    private val silent = 10 * 60          // 10:00 AM
    private val ring = 16 * 60 + 45       // 04:45 PM

    @Test fun nextTriggerLaterToday() {
        val next = ScheduleMath.nextTrigger(silent, at(9, 0))
        assertEquals(at(10, 0), next)
    }

    @Test fun nextTriggerTomorrowWhenPassed() {
        assertEquals(at(10, 0).plusDays(1), ScheduleMath.nextTrigger(silent, at(10, 30)))
    }

    @Test fun nextTriggerExactlyNowGoesToTomorrow() {
        // Prevents an alarm from re-firing in a loop at the same minute.
        assertEquals(at(16, 45).plusDays(1), ScheduleMath.nextTrigger(ring, at(16, 45)))
    }

    @Test fun silentWindowSameDay() {
        assertFalse(ScheduleMath.isInSilentWindow(silent, ring, 9 * 60 + 59))
        assertTrue(ScheduleMath.isInSilentWindow(silent, ring, 10 * 60))
        assertTrue(ScheduleMath.isInSilentWindow(silent, ring, 16 * 60 + 44))
        assertFalse(ScheduleMath.isInSilentWindow(silent, ring, 16 * 60 + 45))
    }

    @Test fun silentWindowAcrossMidnight() {
        val s = 22 * 60; val r = 7 * 60
        assertTrue(ScheduleMath.isInSilentWindow(s, r, 23 * 60))
        assertTrue(ScheduleMath.isInSilentWindow(s, r, 2 * 60))
        assertFalse(ScheduleMath.isInSilentWindow(s, r, 7 * 60))
        assertFalse(ScheduleMath.isInSilentWindow(s, r, 12 * 60))
    }

    @Test fun equalTimesNeverSilent() {
        assertFalse(ScheduleMath.isInSilentWindow(600, 600, 600))
    }

    @Test fun dstGapIsHandled() {
        // 02:30 does not exist on 2026-03-08 in New York; java.time shifts it forward instead of crashing.
        val ny = ZoneId.of("America/New_York")
        val now = ZonedDateTime.of(2026, 3, 7, 23, 0, 0, 0, ny)
        val next = ScheduleMath.nextTrigger(2 * 60 + 30, now)
        assertEquals(8, next.dayOfMonth)
        assertTrue(next.isAfter(now))
    }
}
