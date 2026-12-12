package com.ring.icc.planner

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.ring.icc.MainActivity
import com.ring.icc.data.PlannerDatabase
import java.time.Instant
import java.time.temporal.ChronoUnit

object TaskReminderScheduler {
    fun schedule(context: Context, taskId: Long, dueAt: Long) {
        val pi = PendingIntent.getBroadcast(context, taskId.toInt(), Intent(context, TaskReminderReceiver::class.java).putExtra("task_id", taskId), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val am = context.getSystemService(AlarmManager::class.java)
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueAt, pi) }
        catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueAt, pi) }
    }
    fun cancel(context: Context, id: Long) {
        val pi = PendingIntent.getBroadcast(context, id.toInt(), Intent(context, TaskReminderReceiver::class.java).putExtra("task_id", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        context.getSystemService(AlarmManager::class.java).cancel(pi)
    }
}

class TaskReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("task_id", -1L)
        val task = PlannerDatabase(context).tasks().firstOrNull { it.id == id } ?: return
        if (task.completed || task.dueAt == null) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("ring_tasks", "Task reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, id.toInt(), Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify((id + 50000).toInt(), NotificationCompat.Builder(context, "ring_tasks")
            .setSmallIcon(android.R.drawable.ic_menu_my_calendar).setContentTitle(task.title)
            .setContentText(if (task.notes.isBlank()) "Task reminder" else task.notes)
            .setContentIntent(open).setAutoCancel(true).build())
        if (task.repeatDaily) TaskReminderScheduler.schedule(context, id, Instant.ofEpochMilli(task.dueAt).plus(1, ChronoUnit.DAYS).toEpochMilli())
    }
}
