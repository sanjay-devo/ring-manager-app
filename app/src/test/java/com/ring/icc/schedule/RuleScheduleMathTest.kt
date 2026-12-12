package com.ring.icc.schedule

import com.ring.icc.data.SilentRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class RuleScheduleMathTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    @Test fun weekdayRuleOnlyAppliesOnSelectedDay() {
        val monday = ZonedDateTime.parse("2026-12-14T13:30:00+05:30[Asia/Kolkata]")
        val rule = SilentRule(name = "Lunch", silentMinutes = 13 * 60, ringMinutes = 14 * 60,
            days = setOf(2))
        assertTrue(RuleScheduleMath.isSilent(listOf(rule), monday))
        assertFalse(RuleScheduleMath.isSilent(listOf(rule), monday.plusDays(1)))
    }

    @Test fun overnightRuleContinuesIntoFollowingMorning() {
        val fridayNight = ZonedDateTime.parse("2026-12-11T23:00:00+05:30[Asia/Kolkata]")
        val saturdayBeforeRestore = fridayNight.plusHours(6).minusMinutes(1)
        val saturdayAtRestore = fridayNight.plusHours(7)
        val rule = SilentRule(name = "Night", silentMinutes = 22 * 60, ringMinutes = 6 * 60,
            days = setOf(6))
        assertTrue(RuleScheduleMath.isSilent(listOf(rule), fridayNight))
        assertTrue(RuleScheduleMath.isSilent(listOf(rule), saturdayBeforeRestore))
        assertFalse(RuleScheduleMath.isSilent(listOf(rule), saturdayAtRestore))
    }

    @Test fun overlappingRulesKeepSilentUntilLastRuleEnds() {
        val now = ZonedDateTime.parse("2026-12-14T13:30:00+05:30[Asia/Kolkata]")
        val lunch = SilentRule(name = "Lunch", silentMinutes = 13 * 60, ringMinutes = 14 * 60, days = setOf(2))
        val meeting = SilentRule(name = "Meeting", silentMinutes = 13 * 60 + 30, ringMinutes = 14 * 60 + 30, days = setOf(2))
        assertTrue(RuleScheduleMath.isSilent(listOf(lunch, meeting), now))
        assertTrue(RuleScheduleMath.isSilent(listOf(lunch, meeting), now.plusMinutes(30)))
        assertFalse(RuleScheduleMath.isSilent(listOf(lunch, meeting), now.plusMinutes(61)))
    }
}
