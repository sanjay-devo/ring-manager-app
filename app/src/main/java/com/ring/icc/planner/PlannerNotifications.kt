package com.ring.icc.planner

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import com.ring.icc.R
import com.ring.icc.data.PlannerAlarm
import com.ring.icc.data.PlannerTask
import java.util.Date

object PlannerNotifications {
    const val CH_RING = "planner_alarm_ringing"
    const val CH_RING_FALLBACK = "planner_alarm_ringing_sound"
    const val CH_UPCOMING = "planner_alarm_upcoming"
    const val CH_SNOOZED = "planner_alarm_snoozed"
    const val CH_MISSED = "planner_alarm_missed"
    const val CH_TASKS = "planner_task_reminders"
    private const val LEGACY_ALARM_CHANNEL = "ring_alarm_channel"
    private const val LEGACY_TASK_CHANNEL = "ring_tasks"

    fun ringId(id: Long) = (100_000 + id).toInt()
    fun upcomingId(id: Long) = (200_000 + id).toInt()
    fun snoozedId(id: Long) = (300_000 + id).toInt()
    fun missedId(id: Long) = (400_000 + id).toInt()
    fun taskId(id: Long) = (500_000 + id).toInt()

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH_RING) != null) return
        nm.createNotificationChannel(NotificationChannel(CH_RING, context.getString(R.string.channel_alarm_ringing), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(CH_RING_FALLBACK, context.getString(R.string.channel_alarm_ringing_backup), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(CH_UPCOMING, context.getString(R.string.channel_alarm_upcoming), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_SNOOZED, context.getString(R.string.channel_alarm_snoozed), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_MISSED, context.getString(R.string.channel_alarm_missed), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_TASKS, context.getString(R.string.channel_task_reminders), NotificationManager.IMPORTANCE_HIGH))
        runCatching { nm.deleteNotificationChannel(LEGACY_ALARM_CHANNEL) }
        runCatching { nm.deleteNotificationChannel(LEGACY_TASK_CHANNEL) }
    }

    fun timeText(context: Context, millis: Long): String = DateFormat.getTimeFormat(context).format(Date(millis))

    private fun label(context: Context, title: String) = title.ifBlank { context.getString(R.string.alarm_default_label) }

    private fun broadcast(context: Context, intent: Intent, code: Int) =
        PendingIntent.getBroadcast(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun alarmScreen(context: Context, info: RingingAlarm, startService: Boolean): PendingIntent {
        val intent = info.toIntent(Intent(context, AlarmActivity::class.java))
            .putExtra(AlarmActivity.EXTRA_START_SERVICE, startService)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        return PendingIntent.getActivity(context, PlannerAlarmScheduler.requestCode(info.id, 2), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun ringingBuilder(context: Context, info: RingingAlarm, channel: String, fallback: Boolean): NotificationCompat.Builder {
        val time = timeText(context, info.ringAt)
        val screen = alarmScreen(context, info, startService = fallback)
        val dismiss = broadcast(context, AlarmActionReceiver.intent(context, AlarmActionReceiver.ACTION_DISMISS, info.id), PlannerAlarmScheduler.requestCode(info.id, 3))
        val snooze = broadcast(context, AlarmActionReceiver.intent(context, AlarmActionReceiver.ACTION_SNOOZE, info.id), PlannerAlarmScheduler.requestCode(info.id, 4))
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(label(context, info.label))
            .setContentText(context.getString(R.string.notif_alarm_ringing, time))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .addAction(0, context.getString(R.string.alarm_snooze), snooze)
            .addAction(0, context.getString(R.string.alarm_dismiss), dismiss)
    }

    /** Foreground notification of [AlarmRingService]. */
    fun ringing(context: Context, info: RingingAlarm): Notification {
        ensureChannels(context)
        return ringingBuilder(context, info, CH_RING, fallback = false).setSilent(true).build()
    }

    /** Posted when the ringing service cannot be started from the background; the channel plays the alarm sound. */
    fun ringingFallback(context: Context, info: RingingAlarm) {
        ensureChannels(context)
        val n = ringingBuilder(context, info, CH_RING_FALLBACK, fallback = true).build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        notify(context, ringId(info.id), n)
    }

    fun upcoming(context: Context, alarm: PlannerAlarm, at: Long) {
        ensureChannels(context)
        val dismiss = broadcast(context,
            AlarmActionReceiver.intent(context, AlarmActionReceiver.ACTION_DISMISS_UPCOMING, alarm.id, at),
            PlannerAlarmScheduler.requestCode(alarm.id, 5))
        val open = PendingIntent.getActivity(context, PlannerAlarmScheduler.requestCode(alarm.id, 6),
            PlannerNavigation.mainIntent(context, PlannerNavigation.TAB_ALARM),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        notify(context, upcomingId(alarm.id), NotificationCompat.Builder(context, CH_UPCOMING)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(context.getString(R.string.notif_upcoming_title))
            .setContentText(context.getString(R.string.notif_upcoming_text, timeText(context, at), label(context, alarm.title)))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setTimeoutAfter((at - System.currentTimeMillis()).coerceAtLeast(1000))
            .addAction(0, context.getString(R.string.notif_dismiss_now), dismiss)
            .build())
    }

    fun snoozed(context: Context, alarm: PlannerAlarm, until: Long) {
        ensureChannels(context)
        val cancel = broadcast(context,
            AlarmActionReceiver.intent(context, AlarmActionReceiver.ACTION_CANCEL_SNOOZE, alarm.id),
            PlannerAlarmScheduler.requestCode(alarm.id, 7))
        notify(context, snoozedId(alarm.id), NotificationCompat.Builder(context, CH_SNOOZED)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(label(context, alarm.title))
            .setContentText(context.getString(R.string.notif_snoozed_until, timeText(context, until)))
            .setOngoing(true)
            .setTimeoutAfter((until - System.currentTimeMillis()).coerceAtLeast(1000))
            .addAction(0, context.getString(R.string.action_cancel), cancel)
            .build())
    }

    fun missed(context: Context, alarm: PlannerAlarm, at: Long) {
        ensureChannels(context)
        val open = PendingIntent.getActivity(context, PlannerAlarmScheduler.requestCode(alarm.id, 6),
            PlannerNavigation.mainIntent(context, PlannerNavigation.TAB_ALARM),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        notify(context, missedId(alarm.id), NotificationCompat.Builder(context, CH_MISSED)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(context.getString(R.string.notif_missed_title))
            .setContentText(context.getString(R.string.notif_missed_text, timeText(context, at), label(context, alarm.title)))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build())
    }

    fun task(context: Context, task: PlannerTask) {
        ensureChannels(context)
        val open = PendingIntent.getActivity(context, task.id.toInt(),
            PlannerNavigation.mainIntent(context, PlannerNavigation.TAB_TASKS, task.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val complete = broadcast(context, TaskActionReceiver.intent(context, TaskActionReceiver.ACTION_COMPLETE, task.id), (task.id * 4 + 1).toInt())
        val snooze = broadcast(context, TaskActionReceiver.intent(context, TaskActionReceiver.ACTION_SNOOZE, task.id), (task.id * 4 + 2).toInt())
        notify(context, taskId(task.id), NotificationCompat.Builder(context, CH_TASKS)
            .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
            .setContentTitle(task.title)
            .setContentText(task.notes.ifBlank { context.getString(R.string.notif_task_reminder) })
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, context.getString(R.string.notif_task_complete), complete)
            .addAction(0, context.getString(R.string.notif_task_snooze), snooze)
            .build())
    }

    private fun notify(context: Context, id: Int, n: Notification) {
        runCatching { context.getSystemService(NotificationManager::class.java).notify(id, n) }
    }

    fun cancel(context: Context, id: Int) {
        context.getSystemService(NotificationManager::class.java).cancel(id)
    }

    fun cancelAlarm(context: Context, id: Long) {
        listOf(ringId(id), upcomingId(id), snoozedId(id), missedId(id)).forEach { cancel(context, it) }
    }
}
