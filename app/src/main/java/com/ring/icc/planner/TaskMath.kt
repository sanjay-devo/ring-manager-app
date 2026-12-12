package com.ring.icc.planner

import com.ring.icc.data.PlannerTask
import com.ring.icc.data.RepeatType
import com.ring.icc.data.TaskRepeat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

enum class TaskSort { MY_ORDER, DATE, STARRED }

enum class TaskSection { OVERDUE, TODAY, TOMORROW, LATER, NO_DATE }

sealed interface TaskRow {
    val key: String
    data class Header(val section: TaskSection) : TaskRow { override val key = "h_$section" }
    data class Item(val task: PlannerTask, val isSubtask: Boolean, val section: TaskSection) : TaskRow {
        override val key = "t_${task.id}"
    }
}

data class TaskListView(
    val active: List<TaskRow>,
    val completed: List<TaskRow.Item>,
    val activeCount: Int,
)

/** Pure task repeat / bucketing logic (no Android dependencies, unit-tested). */
object TaskMath {
    private const val GUARD = 100_000

    /** The occurrence after [due] for [rule], or null when the task does not repeat. */
    fun nextOccurrence(due: LocalDate, rule: TaskRepeat): LocalDate? {
        val n = rule.interval.coerceAtLeast(1).toLong()
        return when (rule.type) {
            RepeatType.NONE -> null
            RepeatType.DAILY, RepeatType.CUSTOM -> due.plusDays(n)
            RepeatType.WEEKLY -> {
                if (rule.weekDays and AlarmMath.EVERY_DAY == 0) return due.plusWeeks(n)
                (1..7L).map { due.plusDays(it) }.first { rule.weekDays and AlarmMath.dayBit(it.dayOfWeek) != 0 }
            }
            RepeatType.MONTHLY -> {
                val anchor = if (rule.monthDay in 1..31) rule.monthDay else due.dayOfMonth
                val month = due.plusMonths(n)
                month.withDayOfMonth(minOf(anchor, month.lengthOfMonth()))
            }
        }
    }

    /** First date on/after [date] that matches the rule (weekly rules snap to a selected weekday). */
    fun alignToRule(date: LocalDate, rule: TaskRepeat): LocalDate {
        if (rule.type != RepeatType.WEEKLY || rule.weekDays and AlarmMath.EVERY_DAY == 0) return date
        return (0..6L).map { date.plusDays(it) }.first { rule.weekDays and AlarmMath.dayBit(it.dayOfWeek) != 0 }
    }

    /**
     * Rolls a repeating occurrence forward to the first one that is not in the past: date-only tasks to a date
     * on/after today, timed tasks to a reminder strictly after [now]. Non-repeating tasks are returned unchanged.
     */
    fun rollForward(due: LocalDate, reminderMinutes: Int?, rule: TaskRepeat, now: ZonedDateTime): LocalDate {
        var date = due
        repeat(GUARD) {
            if (!isPast(date, reminderMinutes, now)) return date
            date = nextOccurrence(date, rule) ?: return date
        }
        return date
    }

    fun isPast(date: LocalDate, reminderMinutes: Int?, now: ZonedDateTime): Boolean {
        if (reminderMinutes == null) return date.isBefore(now.toLocalDate())
        val at = ZonedDateTime.of(date, LocalTime.of(reminderMinutes / 60, reminderMinutes % 60), now.zone)
        return !at.isAfter(now)
    }

    /**
     * Due date of the occurrence created when a repeating task is completed (Google Tasks style): the next
     * occurrence after its due date, rolled forward so it never lands in the past.
     */
    fun nextAfterCompletion(task: PlannerTask, now: ZonedDateTime): LocalDate? {
        if (!task.repeat.isRepeating) return null
        val due = task.dueDate ?: now.toLocalDate()
        val next = nextOccurrence(due, task.repeat) ?: return null
        return rollForward(next, task.reminderMinutes, task.repeat, now)
    }

    fun section(due: LocalDate?, today: LocalDate): TaskSection = when {
        due == null -> TaskSection.NO_DATE
        due.isBefore(today) -> TaskSection.OVERDUE
        due == today -> TaskSection.TODAY
        due == today.plusDays(1) -> TaskSection.TOMORROW
        else -> TaskSection.LATER
    }

    fun matches(task: PlannerTask, query: String): Boolean {
        val q = query.trim()
        return q.isEmpty() || task.title.contains(q, ignoreCase = true) || task.notes.contains(q, ignoreCase = true)
    }

    /** Builds the rows shown for one list: active tasks (with subtasks under parents) and the completed section. */
    fun buildView(tasks: List<PlannerTask>, sort: TaskSort, today: LocalDate, query: String = ""): TaskListView {
        val ids = tasks.map { it.id }.toSet()
        val isTop: (PlannerTask) -> Boolean = { it.parentId == null || it.parentId !in ids }
        val children = tasks.filter { !isTop(it) }.groupBy { it.parentId }
        val completedItems = tasks.filter { it.completed && TaskMath.matches(it, query) }
            .sortedByDescending { it.completedAt ?: 0L }
            .map { TaskRow.Item(it, !isTop(it), section(it.dueDate, today)) }

        if (query.isNotBlank()) {
            val hits = tasks.filter { !it.completed && matches(it, query) }.sortedWith(dateComparator)
            return TaskListView(hits.map { TaskRow.Item(it, !isTop(it), section(it.dueDate, today)) }, completedItems, hits.size)
        }

        val parents = tasks.filter { isTop(it) && !it.completed }
        val rows = mutableListOf<TaskRow>()
        fun addWithChildren(p: PlannerTask) {
            val s = section(p.dueDate, today)
            rows += TaskRow.Item(p, false, s)
            children[p.id].orEmpty().filter { !it.completed }.sortedBy { it.position }
                .forEach { rows += TaskRow.Item(it, true, section(it.dueDate, today)) }
        }
        when (sort) {
            TaskSort.MY_ORDER -> parents.sortedWith(compareBy({ it.position }, { it.id })).forEach(::addWithChildren)
            TaskSort.STARRED -> parents.sortedWith(compareBy({ !it.starred }, { it.position }, { it.id })).forEach(::addWithChildren)
            TaskSort.DATE -> parents.groupBy { section(it.dueDate, today) }.toSortedMap().forEach { (s, list) ->
                rows += TaskRow.Header(s)
                list.sortedWith(dateComparator).forEach(::addWithChildren)
            }
        }
        val activeCount = tasks.count { !it.completed }
        return TaskListView(rows, completedItems, activeCount)
    }

    private val dateComparator: Comparator<PlannerTask> = compareBy<PlannerTask>(
        { it.dueDate ?: LocalDate.MAX },
        { it.reminderMinutes ?: -1 },
        { it.position },
        { it.id },
    )
}
