package com.ring.icc.planner

import android.content.BroadcastReceiver
import android.content.Context
import android.util.Log
import androidx.annotation.WorkerThread
import com.ring.icc.data.PlannerAlarm
import com.ring.icc.data.PlannerDatabase
import com.ring.icc.data.PlannerTask
import com.ring.icc.data.TaskList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZonedDateTime

/** What a completion changed, so it can be undone exactly. */
data class CompletionResult(
    val taskId: Long,
    val completedSubtaskIds: List<Long>,
    val createdOccurrenceId: Long?,
)

/**
 * Single entry point for planner data + scheduling. All methods block on SQLite and must run off the main
 * thread (ViewModels use Dispatchers.IO; receivers use [runAsync]). Every write bumps [changes] so open
 * screens refresh, including writes made from notification actions and alarm receivers.
 */
class PlannerRepository private constructor(context: Context) {
    private val app = context.applicationContext
    val db = PlannerDatabase(app)
    val settings = PlannerSettings(app)

    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()

    fun notifyChanged() = _changes.update { it + 1 }

    private fun now(): ZonedDateTime = ZonedDateTime.now()

    // ================================================================ alarms

    @WorkerThread
    fun saveAlarm(alarm: PlannerAlarm): PlannerAlarm {
        val id = db.saveAlarm(alarm)
        return reschedule(alarm.copy(id = id))
    }

    /** Schedules (or cancels) the alarm, persists its next ring time and refreshes UI. */
    @WorkerThread
    fun reschedule(alarm: PlannerAlarm, now: ZonedDateTime = now()): PlannerAlarm {
        val nextAt = PlannerAlarmScheduler.schedule(app, alarm, now)
        val updated = alarm.copy(nextAt = nextAt)
        db.saveAlarm(updated)
        if (alarm.snoozedUntil == null) PlannerNotifications.cancel(app, PlannerNotifications.snoozedId(alarm.id))
        notifyChanged()
        return updated
    }

    @WorkerThread
    fun setAlarmEnabled(id: Long, enabled: Boolean): PlannerAlarm? {
        val alarm = db.alarm(id) ?: return null
        PlannerNotifications.cancel(app, PlannerNotifications.upcomingId(id))
        return reschedule(alarm.copy(enabled = enabled, snoozedUntil = null, skipUntil = if (enabled) alarm.skipUntil else null))
    }

    @WorkerThread
    fun deleteAlarm(id: Long): PlannerAlarm? {
        val alarm = db.alarm(id) ?: return null
        PlannerAlarmScheduler.cancel(app, id)
        PlannerNotifications.cancelAlarm(app, id)
        db.deleteAlarm(id)
        notifyChanged()
        return alarm
    }

    @WorkerThread
    fun restoreAlarm(alarm: PlannerAlarm): PlannerAlarm = saveAlarm(alarm.copy(snoozedUntil = null))

    @WorkerThread
    fun skipNext(id: Long): PlannerAlarm? {
        val alarm = db.alarm(id) ?: return null
        PlannerNotifications.cancel(app, PlannerNotifications.upcomingId(id))
        PlannerNotifications.cancel(app, PlannerNotifications.snoozedId(id))
        return reschedule(AlarmMath.skipNext(alarm, now()))
    }

    @WorkerThread
    fun clearSkip(id: Long): PlannerAlarm? {
        val alarm = db.alarm(id) ?: return null
        return reschedule(alarm.copy(skipUntil = null))
    }

    /** "Dismiss now" from the upcoming notification: skip that occurrence (one-time alarms switch off). */
    @WorkerThread
    fun dismissUpcoming(id: Long, occurrenceAt: Long) {
        val alarm = db.alarm(id) ?: return
        PlannerNotifications.cancel(app, PlannerNotifications.upcomingId(id))
        PlannerNotifications.cancel(app, PlannerNotifications.snoozedId(id))
        val updated = if (alarm.snoozedUntil != null && alarm.snoozedUntil >= occurrenceAt - 1000) {
            alarm.copy(snoozedUntil = null)
        } else if (AlarmMath.isRepeating(alarm.repeatMask)) {
            alarm.copy(skipUntil = maxOf(occurrenceAt, alarm.skipUntil ?: 0L))
        } else {
            alarm.copy(enabled = false)
        }
        reschedule(updated)
    }

    /** Called when an alarm's PendingIntent fires. Returns the alarm to ring, or null for a stale fire. */
    @WorkerThread
    fun onAlarmFired(id: Long): PlannerAlarm? {
        val alarm = db.alarm(id) ?: return null
        val now = now()
        val nowMs = now.toInstant().toEpochMilli()
        val snoozeDue = alarm.snoozedUntil != null && alarm.snoozedUntil <= nowMs + 60_000
        if (!alarm.enabled && !snoozeDue) return null
        PlannerNotifications.cancel(app, PlannerNotifications.upcomingId(id))
        PlannerNotifications.cancel(app, PlannerNotifications.snoozedId(id))
        reschedule(AlarmMath.afterFire(alarm, nowMs), now)
        return alarm
    }

    @WorkerThread
    fun snooze(id: Long, minutes: Int? = null): PlannerAlarm? {
        val alarm = db.alarm(id) ?: return null
        val until = AlarmMath.snoozeUntil(System.currentTimeMillis(), minutes ?: alarm.snoozeMinutes)
        val updated = reschedule(alarm.copy(snoozedUntil = until))
        PlannerNotifications.snoozed(app, updated, until)
        return updated
    }

    @WorkerThread
    fun cancelSnooze(id: Long) {
        val alarm = db.alarm(id) ?: return
        PlannerNotifications.cancel(app, PlannerNotifications.snoozedId(id))
        reschedule(alarm.copy(snoozedUntil = null))
    }

    /** Auto-silence: ringing stopped by itself, tell the user they missed it. */
    @WorkerThread
    fun onAlarmSilenced(id: Long, ringAt: Long) {
        val alarm = db.alarm(id) ?: return
        PlannerNotifications.missed(app, alarm, ringAt)
        notifyChanged()
    }

    // ================================================================ tasks

    @WorkerThread
    fun lists(): List<TaskList> = db.lists()

    @WorkerThread
    fun saveTask(task: PlannerTask): Long {
        var t = task
        if (t.id == 0L) {
            t = t.copy(
                position = if (t.position == 0L) db.nextTaskPosition(t.listId) else t.position,
                createdAt = if (t.createdAt == 0L) System.currentTimeMillis() else t.createdAt,
            )
        }
        if (t.repeat.isRepeating) {
            val due = TaskMath.alignToRule(t.dueDate ?: now().toLocalDate(), t.repeat)
            t = t.copy(dueDate = due)
        }
        if (t.dueDate == null) t = t.copy(reminderMinutes = null)
        val id = db.saveTask(t)
        scheduleReminder(t.copy(id = id))
        notifyChanged()
        return id
    }

    private fun scheduleReminder(task: PlannerTask, nowMs: Long = System.currentTimeMillis()) {
        TaskReminderScheduler.cancel(app, task.id)
        val at = task.reminderAt() ?: return
        if (!task.completed && at > nowMs) TaskReminderScheduler.schedule(app, task.id, at)
    }

    @WorkerThread
    fun setCompleted(id: Long, done: Boolean): CompletionResult? {
        val task = db.task(id) ?: return null
        PlannerNotifications.cancel(app, PlannerNotifications.taskId(id))
        if (!done) {
            val restored = task.copy(completed = false, completedAt = null)
            db.saveTask(restored)
            scheduleReminder(restored)
            notifyChanged()
            return CompletionResult(id, emptyList(), null)
        }
        if (task.completed) return null
        val nowMs = System.currentTimeMillis()
        db.saveTask(task.copy(completed = true, completedAt = nowMs))
        TaskReminderScheduler.cancel(app, id)
        val subtasks = db.subtasks(id).filter { !it.completed }
        subtasks.forEach {
            db.saveTask(it.copy(completed = true, completedAt = nowMs))
            TaskReminderScheduler.cancel(app, it.id)
        }
        var createdId: Long? = null
        val nextDue = TaskMath.nextAfterCompletion(task, now())
        if (nextDue != null) {
            val next = task.copy(id = 0, dueDate = nextDue, completed = false, completedAt = null, createdAt = nowMs)
            createdId = db.saveTask(next)
            scheduleReminder(next.copy(id = createdId))
        }
        notifyChanged()
        return CompletionResult(id, subtasks.map { it.id }, createdId)
    }

    @WorkerThread
    fun undoCompletion(result: CompletionResult) {
        result.createdOccurrenceId?.let { db.deleteTask(it); TaskReminderScheduler.cancel(app, it) }
        (listOf(result.taskId) + result.completedSubtaskIds).forEach { id ->
            db.task(id)?.let { t ->
                val restored = t.copy(completed = false, completedAt = null)
                db.saveTask(restored)
                scheduleReminder(restored)
            }
        }
        notifyChanged()
    }

    /** Deletes a task (and its subtasks); returns them for Undo. */
    @WorkerThread
    fun deleteTask(id: Long): List<PlannerTask> {
        val task = db.task(id) ?: return emptyList()
        val removed = listOf(task) + db.subtasks(id)
        removed.forEach {
            TaskReminderScheduler.cancel(app, it.id)
            PlannerNotifications.cancel(app, PlannerNotifications.taskId(it.id))
        }
        db.deleteTask(id)
        notifyChanged()
        return removed
    }

    @WorkerThread
    fun restoreTasks(tasks: List<PlannerTask>) {
        tasks.forEach { db.saveTask(it); scheduleReminder(it) }
        notifyChanged()
    }

    @WorkerThread
    fun reorder(orderedIds: List<Long>) {
        db.updateTaskPositions(orderedIds)
        notifyChanged()
    }

    @WorkerThread
    fun saveList(list: TaskList): Long {
        val id = db.saveList(if (list.id == 0L) list.copy(position = (db.lists().maxOfOrNull { it.position } ?: 0) + 1) else list)
        notifyChanged()
        return id
    }

    @WorkerThread
    fun deleteList(id: Long) {
        if (id == PlannerDatabase.DEFAULT_LIST_ID) return
        db.tasks(id).forEach { TaskReminderScheduler.cancel(app, it.id) }
        db.deleteList(id)
        if (settings.selectedListId == id) settings.selectedListId = PlannerDatabase.DEFAULT_LIST_ID
        notifyChanged()
    }

    // ================================================================ system events

    /**
     * Re-arms everything. [boot]: alarms whose time passed while the phone was off get a "Missed alarm"
     * notification (one-time ones switch off). [boot] or [timeChanged]: overdue repeating tasks move forward to
     * their next future occurrence (not just +1 day) so their reminders keep working.
     */
    @WorkerThread
    fun rescheduleAll(boot: Boolean, timeChanged: Boolean) {
        val now = now()
        val nowMs = now.toInstant().toEpochMilli()
        db.alarms().forEach { alarm ->
            var a = alarm
            val missedAt = a.nextAt
            if (boot && missedAt != null && missedAt < nowMs - 30_000 && (a.enabled || a.snoozedUntil != null)) {
                PlannerNotifications.missed(app, a, missedAt)
                a = AlarmMath.afterFire(a, nowMs)
            }
            if (a.snoozedUntil != null && a.snoozedUntil <= nowMs) a = a.copy(snoozedUntil = null)
            val nextAt = PlannerAlarmScheduler.schedule(app, a, now)
            if (a != alarm || nextAt != alarm.nextAt) db.saveAlarm(a.copy(nextAt = nextAt))
        }
        db.tasks().filter { !it.completed && it.dueDate != null }.forEach { task ->
            var t = task
            if ((boot || timeChanged) && t.repeat.isRepeating && TaskMath.isPast(t.dueDate!!, t.reminderMinutes, now)) {
                t = t.copy(dueDate = TaskMath.rollForward(t.dueDate!!, t.reminderMinutes, t.repeat, now))
                db.saveTask(t)
            }
            scheduleReminder(t, nowMs)
        }
        notifyChanged()
    }

    /** Cheap re-arm on app start (no missed notifications, no task rolling). */
    @WorkerThread
    fun syncSchedules() = rescheduleAll(boot = false, timeChanged = false)

    // ================================================================ backup

    @WorkerThread
    fun exportJson(): String = PlannerBackup.toJson(BackupData(db.lists(), db.tasks(), db.alarms()))

    @WorkerThread
    fun importJson(json: String): BackupData {
        val data = PlannerBackup.fromJson(json)
        db.alarms().forEach { PlannerAlarmScheduler.cancel(app, it.id); PlannerNotifications.cancelAlarm(app, it.id) }
        db.tasks().forEach { TaskReminderScheduler.cancel(app, it.id) }
        db.replaceAll(data.lists, data.tasks, data.alarms.map { it.copy(snoozedUntil = null, nextAt = null) })
        if (data.lists.none { it.id == settings.selectedListId }) settings.selectedListId = PlannerDatabase.DEFAULT_LIST_ID
        syncSchedules()
        return data
    }

    companion object {
        @Volatile private var instance: PlannerRepository? = null

        fun get(context: Context): PlannerRepository =
            instance ?: synchronized(this) { instance ?: PlannerRepository(context).also { instance = it } }

        /** Tests only: drop the cached instance so each test gets a fresh database. */
        @androidx.annotation.VisibleForTesting
        internal fun resetForTests() { instance?.db?.close(); instance = null }

        /** Process-wide scope for work that must outlive a receiver/service call. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun timeOf(ms: Long): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
    }
}

/** Runs receiver work off the main thread while keeping the broadcast alive (goAsync). */
fun BroadcastReceiver.runAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    PlannerRepository.scope.launch {
        try {
            block()
        } catch (t: Throwable) {
            Log.e("RingPlanner", "receiver work failed", t)
        } finally {
            pending.finish()
        }
    }
}
