package com.ring.icc.planner

import com.ring.icc.data.PlannerTask
import com.ring.icc.data.RepeatType
import com.ring.icc.data.TaskRepeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class TaskMathTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private fun now(y: Int, m: Int, day: Int, h: Int, mi: Int = 0) = ZonedDateTime.of(y, m, day, h, mi, 0, 0, zone)
    private val monthly = TaskRepeat(RepeatType.MONTHLY, 1, 0, 31)

    // ------------------------------------------------------------ next occurrence

    @Test fun dailyAndCustom() {
        assertEquals(d(2026, 12, 13), TaskMath.nextOccurrence(d(2026, 12, 12), TaskRepeat.DAILY))
        assertEquals(d(2027, 1, 1), TaskMath.nextOccurrence(d(2026, 12, 31), TaskRepeat.DAILY))
        assertEquals(d(2026, 12, 15), TaskMath.nextOccurrence(d(2026, 12, 12), TaskRepeat(RepeatType.CUSTOM, 3)))
        assertNull(TaskMath.nextOccurrence(d(2026, 12, 12), TaskRepeat.NONE))
    }

    @Test fun weeklyWithDaysPicksNextSelectedDay() {
        val mwf = AlarmMath.dayBit(DayOfWeek.MONDAY) or AlarmMath.dayBit(DayOfWeek.WEDNESDAY) or AlarmMath.dayBit(DayOfWeek.FRIDAY)
        val rule = TaskRepeat(RepeatType.WEEKLY, 1, mwf)
        assertEquals(d(2026, 12, 21), TaskMath.nextOccurrence(d(2026, 12, 18), rule)) // Fri -> Mon
        assertEquals(d(2026, 12, 16), TaskMath.nextOccurrence(d(2026, 12, 14), rule)) // Mon -> Wed
    }

    @Test fun weeklyWithoutDaysIsSameWeekday() {
        assertEquals(d(2026, 12, 19), TaskMath.nextOccurrence(d(2026, 12, 12), TaskRepeat(RepeatType.WEEKLY)))
    }

    @Test fun monthlyClampsToMonthEndAndKeepsAnchor() {
        val feb = TaskMath.nextOccurrence(d(2027, 1, 31), monthly)
        assertEquals(d(2027, 2, 28), feb)
        assertEquals(d(2027, 3, 31), TaskMath.nextOccurrence(feb!!, monthly))
        assertEquals(d(2028, 2, 29), TaskMath.nextOccurrence(d(2028, 1, 31), monthly)) // leap year
        assertEquals(d(2027, 4, 30), TaskMath.nextOccurrence(d(2027, 3, 31), monthly))
    }

    @Test fun monthlyWithoutAnchorUsesDueDay() {
        assertEquals(d(2027, 2, 15), TaskMath.nextOccurrence(d(2027, 1, 15), TaskRepeat(RepeatType.MONTHLY)))
        assertEquals(d(2027, 2, 28), TaskMath.nextOccurrence(d(2027, 1, 31), TaskRepeat(RepeatType.MONTHLY)))
    }

    @Test fun alignWeeklySnapsToSelectedDay() {
        val wed = TaskRepeat(RepeatType.WEEKLY, 1, AlarmMath.dayBit(DayOfWeek.WEDNESDAY))
        assertEquals(d(2026, 12, 16), TaskMath.alignToRule(d(2026, 12, 14), wed))
        assertEquals(d(2026, 12, 16), TaskMath.alignToRule(d(2026, 12, 16), wed))
        assertEquals(d(2026, 12, 14), TaskMath.alignToRule(d(2026, 12, 14), TaskRepeat.DAILY))
    }

    // ------------------------------------------------------------ rolling forward

    @Test fun pastDailyDateOnlyRollsToToday() {
        val today = now(2026, 12, 12, 10)
        assertEquals(d(2026, 12, 12), TaskMath.rollForward(d(2026, 12, 5), null, TaskRepeat.DAILY, today))
    }

    @Test fun pastDailyTimedRollsToNextFutureReminder() {
        // 09:00 already passed today -> tomorrow, not "yesterday + 1 day".
        val today = now(2026, 12, 12, 10)
        assertEquals(d(2026, 12, 13), TaskMath.rollForward(d(2026, 12, 1), 9 * 60, TaskRepeat.DAILY, today))
        // 18:00 is still ahead today.
        assertEquals(d(2026, 12, 12), TaskMath.rollForward(d(2026, 12, 1), 18 * 60, TaskRepeat.DAILY, today))
    }

    @Test fun pastCustomAndWeeklyRollPastManyPeriods() {
        val today = now(2026, 12, 12, 10)
        // every 10 days from Nov 1: Nov 11, 21, Dec 1, 11, 21
        assertEquals(d(2026, 12, 21), TaskMath.rollForward(d(2026, 11, 1), null, TaskRepeat(RepeatType.CUSTOM, 10), today))
        assertEquals(d(2026, 12, 14), TaskMath.rollForward(d(2026, 1, 5), null, TaskRepeat(RepeatType.WEEKLY), today)) // Mondays
    }

    @Test fun pastMonthlyRollsKeepingAnchor() {
        val today = now(2027, 3, 1, 10)
        assertEquals(d(2027, 3, 31), TaskMath.rollForward(d(2027, 1, 31), null, monthly, today))
    }

    @Test fun futureOrNonRepeatingUnchanged() {
        val today = now(2026, 12, 12, 10)
        assertEquals(d(2026, 12, 20), TaskMath.rollForward(d(2026, 12, 20), 9 * 60, TaskRepeat.DAILY, today))
        assertEquals(d(2026, 12, 1), TaskMath.rollForward(d(2026, 12, 1), null, TaskRepeat.NONE, today))
    }

    @Test fun completionCreatesNextOccurrenceNeverInThePast() {
        val today = now(2026, 12, 12, 10)
        val onTime = PlannerTask(id = 1, title = "t", dueDate = d(2026, 12, 12), repeat = TaskRepeat.DAILY)
        assertEquals(d(2026, 12, 13), TaskMath.nextAfterCompletion(onTime, today))
        val overdue = onTime.copy(dueDate = d(2026, 12, 1))
        assertEquals(d(2026, 12, 12), TaskMath.nextAfterCompletion(overdue, today))
        val monthlyTask = onTime.copy(dueDate = d(2027, 1, 31), repeat = monthly)
        assertEquals(d(2027, 2, 28), TaskMath.nextAfterCompletion(monthlyTask, now(2027, 1, 31, 9)))
        assertNull(TaskMath.nextAfterCompletion(onTime.copy(repeat = TaskRepeat.NONE), today))
    }

    // ------------------------------------------------------------ sections

    @Test fun sectionBucketing() {
        val today = d(2026, 12, 12)
        assertEquals(TaskSection.OVERDUE, TaskMath.section(d(2026, 12, 11), today))
        assertEquals(TaskSection.TODAY, TaskMath.section(today, today))
        assertEquals(TaskSection.TOMORROW, TaskMath.section(d(2026, 12, 13), today))
        assertEquals(TaskSection.LATER, TaskMath.section(d(2026, 12, 14), today))
        assertEquals(TaskSection.NO_DATE, TaskMath.section(null, today))
    }

    @Test fun dateViewGroupsSectionsInOrderWithSubtasksUnderParent() {
        val today = d(2026, 12, 12)
        val tasks = listOf(
            PlannerTask(id = 1, title = "later", dueDate = d(2026, 12, 20), position = 1),
            PlannerTask(id = 2, title = "overdue", dueDate = d(2026, 12, 1), position = 2),
            PlannerTask(id = 3, title = "nodate", position = 3),
            PlannerTask(id = 4, title = "today", dueDate = today, reminderMinutes = 9 * 60, position = 4),
            PlannerTask(id = 5, title = "sub", parentId = 4, position = 5),
            PlannerTask(id = 6, title = "done", dueDate = today, completed = true, completedAt = 10, position = 6),
            PlannerTask(id = 7, title = "done sub", parentId = 4, completed = true, completedAt = 20, position = 7),
        )
        val view = TaskMath.buildView(tasks, TaskSort.DATE, today)
        val keys = view.active.map { if (it is TaskRow.Header) it.section.name else (it as TaskRow.Item).task.title }
        assertEquals(listOf("OVERDUE", "overdue", "TODAY", "today", "sub", "LATER", "later", "NO_DATE", "nodate"), keys)
        assertTrue((view.active[4] as TaskRow.Item).isSubtask)
        assertEquals(listOf(7L, 6L), view.completed.map { it.task.id })
        assertEquals(5, view.activeCount)
    }

    @Test fun myOrderAndStarredSorts() {
        val today = d(2026, 12, 12)
        val tasks = listOf(
            PlannerTask(id = 1, title = "a", position = 3),
            PlannerTask(id = 2, title = "b", position = 1, starred = true),
            PlannerTask(id = 3, title = "c", position = 2),
            PlannerTask(id = 4, title = "d", position = 4, starred = true),
        )
        val my = TaskMath.buildView(tasks, TaskSort.MY_ORDER, today).active.map { (it as TaskRow.Item).task.id }
        assertEquals(listOf(2L, 3L, 1L, 4L), my)
        val starred = TaskMath.buildView(tasks, TaskSort.STARRED, today).active.map { (it as TaskRow.Item).task.id }
        assertEquals(listOf(2L, 4L, 3L, 1L), starred)
    }

    @Test fun searchMatchesTitleAndNotes() {
        val today = d(2026, 12, 12)
        val tasks = listOf(
            PlannerTask(id = 1, title = "Buy milk"),
            PlannerTask(id = 2, title = "Call", notes = "about MILK delivery"),
            PlannerTask(id = 3, title = "Other"),
        )
        val view = TaskMath.buildView(tasks, TaskSort.MY_ORDER, today, "milk")
        assertEquals(setOf(1L, 2L), view.active.map { (it as TaskRow.Item).task.id }.toSet())
    }
}
