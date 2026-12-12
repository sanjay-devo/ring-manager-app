package com.ring.icc.planner

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

object TaskReminderScheduler {
    const val EXTRA_TASK_ID = "task_id"
    const val SNOOZE_MINUTES = 10

    /** Exact when allowed, otherwise an inexact while-idle alarm; never throws for missing permission. */
    fun schedule(context: Context, taskId: Long, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pending(context, taskId)
        try {
            if (PlannerAlarmScheduler.canScheduleExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                return
            }
        } catch (_: SecurityException) {
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun cancel(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(pending(context, id))
    }

    // Same shape as v1 (no action, requestCode = id) so a v1 reminder is replaced/cancelled too.
    private fun pending(context: Context, id: Long) = PendingIntent.getBroadcast(
        context, id.toInt(),
        Intent(context, TaskReminderReceiver::class.java).putExtra(EXTRA_TASK_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Posts the task reminder with "Mark complete" and "Snooze 10 min". */
class TaskReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(TaskReminderScheduler.EXTRA_TASK_ID, -1L)
        if (id <= 0) return
        runAsync {
            val task = PlannerRepository.get(context).db.task(id) ?: return@runAsync
            if (task.completed) return@runAsync
            PlannerNotifications.task(context, task)
        }
    }
}

class TaskActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(TaskReminderScheduler.EXTRA_TASK_ID, -1L)
        if (id <= 0) return
        PlannerNotifications.cancel(context, PlannerNotifications.taskId(id))
        when (intent.action) {
            ACTION_COMPLETE -> runAsync { PlannerRepository.get(context).setCompleted(id, true) }
            ACTION_SNOOZE -> TaskReminderScheduler.schedule(
                context, id, System.currentTimeMillis() + TaskReminderScheduler.SNOOZE_MINUTES * 60_000L,
            )
        }
    }

    companion object {
        const val ACTION_COMPLETE = "com.ring.icc.task.COMPLETE"
        const val ACTION_SNOOZE = "com.ring.icc.task.SNOOZE"

        fun intent(context: Context, action: String, id: Long): Intent =
            Intent(context, TaskActionReceiver::class.java).setAction(action).putExtra(TaskReminderScheduler.EXTRA_TASK_ID, id)
    }
}
