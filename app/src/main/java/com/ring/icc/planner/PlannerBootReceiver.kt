package com.ring.icc.planner

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ring.icc.data.PlannerDatabase

class PlannerBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val db = PlannerDatabase(context)
        db.alarms().filter { it.enabled }.forEach { PlannerAlarmScheduler.schedule(context,it) }
        db.tasks().filter { !it.completed && it.dueAt != null }.forEach { task ->
            val due = task.dueAt!!
            val next = if (task.repeatDaily && due < System.currentTimeMillis()) due + 86_400_000L else due
            TaskReminderScheduler.schedule(context, task.id, next)
        }
    }
}
