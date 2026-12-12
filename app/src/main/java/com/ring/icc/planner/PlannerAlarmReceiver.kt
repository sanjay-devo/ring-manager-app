package com.ring.icc.planner

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.ring.icc.data.PlannerAlarm
import java.time.ZonedDateTime

/** Receives the alarm-clock fire and the "upcoming alarm" reminder. */
class PlannerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1L)
        if (id <= 0) return
        val repo = PlannerRepository.get(context)
        when (intent.action) {
            ACTION_UPCOMING -> runAsync {
                val at = intent.getLongExtra(EXTRA_AT, 0L)
                val alarm = repo.db.alarm(id) ?: return@runAsync
                if (alarm.nextAt == at && at > System.currentTimeMillis()) PlannerNotifications.upcoming(context, alarm, at)
            }
            // ACTION_FIRE, or a v1 PendingIntent (no action) still registered from before the upgrade.
            else -> runAsync {
                val alarm = repo.onAlarmFired(id) ?: return@runAsync
                AlarmRingService.start(context, RingingAlarm.from(alarm, System.currentTimeMillis()))
            }
        }
    }

    companion object {
        const val EXTRA_ID = "alarm_id"
        const val EXTRA_AT = "alarm_at"
        const val ACTION_FIRE = "com.ring.icc.alarm.FIRE"
        const val ACTION_UPCOMING = "com.ring.icc.alarm.UPCOMING"
        /** Kept for notifications posted by v1. */
        const val ACTION_STOP = "com.ring.icc.alarm.STOP"
    }
}

/** Notification actions for alarms: Dismiss / Snooze while ringing, cancel snooze, "Dismiss now" for upcoming. */
class AlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(PlannerAlarmReceiver.EXTRA_ID, -1L)
        if (id <= 0) return
        val repo = PlannerRepository.get(context)
        when (intent.action) {
            ACTION_DISMISS, PlannerAlarmReceiver.ACTION_STOP -> {
                if (!AlarmRingService.sendIfRinging(context, id, AlarmRingService.ACTION_DISMISS)) {
                    PlannerNotifications.cancel(context, PlannerNotifications.ringId(id))
                    runAsync { repo.notifyChanged() }
                }
            }
            ACTION_SNOOZE -> {
                if (!AlarmRingService.sendIfRinging(context, id, AlarmRingService.ACTION_SNOOZE)) {
                    PlannerNotifications.cancel(context, PlannerNotifications.ringId(id))
                    runAsync { repo.snooze(id) }
                }
            }
            ACTION_CANCEL_SNOOZE -> runAsync { repo.cancelSnooze(id) }
            ACTION_DISMISS_UPCOMING -> runAsync { repo.dismissUpcoming(id, intent.getLongExtra(PlannerAlarmReceiver.EXTRA_AT, 0L)) }
        }
    }

    companion object {
        const val ACTION_DISMISS = "com.ring.icc.alarm.DISMISS"
        const val ACTION_SNOOZE = "com.ring.icc.alarm.SNOOZE"
        const val ACTION_CANCEL_SNOOZE = "com.ring.icc.alarm.CANCEL_SNOOZE"
        const val ACTION_DISMISS_UPCOMING = "com.ring.icc.alarm.DISMISS_UPCOMING"

        fun intent(context: Context, action: String, id: Long, at: Long? = null): Intent =
            Intent(context, AlarmActionReceiver::class.java).setAction(action)
                .putExtra(PlannerAlarmReceiver.EXTRA_ID, id)
                .apply { if (at != null) putExtra(PlannerAlarmReceiver.EXTRA_AT, at) }
    }
}

object PlannerAlarmScheduler {
    enum class Mode { ALARM_CLOCK, INEXACT }

    /** Mode used by the last [setAlarm] call (diagnostics / tests). */
    @Volatile var lastMode: Mode = Mode.ALARM_CLOCK
        private set

    /** Arms the alarm's next ring (snooze-aware) and its upcoming notice. Returns the ring time or null. */
    fun schedule(context: Context, alarm: PlannerAlarm, now: ZonedDateTime = ZonedDateTime.now()): Long? {
        cancel(context, alarm.id)
        val next = AlarmMath.effectiveNext(alarm, now) ?: return null
        val at = next.toInstant().toEpochMilli()
        val nowMs = now.toInstant().toEpochMilli()
        setAlarm(context, alarm.id, at)
        val snoozed = alarm.snoozedUntil?.let { it > nowMs } == true
        if (!snoozed) scheduleUpcoming(context, alarm, at, nowMs)
        return at
    }

    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /**
     * setAlarmClock (exact, shown in the status bar, exempt from Doze). Without the exact-alarm permission it
     * falls back to an inexact while-idle alarm instead of crashing.
     */
    fun setAlarm(context: Context, id: Long, at: Long): Mode {
        val am = context.getSystemService(AlarmManager::class.java)
        val op = firePending(context, id)
        if (canScheduleExact(context)) {
            try {
                val show = PendingIntent.getActivity(
                    context, SHOW_REQUEST,
                    PlannerNavigation.mainIntent(context, PlannerNavigation.TAB_ALARM),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), op)
                lastMode = Mode.ALARM_CLOCK
                return Mode.ALARM_CLOCK
            } catch (e: SecurityException) {
                Log.w("RingPlanner", "exact alarm not allowed, falling back", e)
            }
        }
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
        } catch (e: RuntimeException) {
            am.set(AlarmManager.RTC_WAKEUP, at, op)
        }
        lastMode = Mode.INEXACT
        return Mode.INEXACT
    }

    private fun scheduleUpcoming(context: Context, alarm: PlannerAlarm, at: Long, nowMs: Long) {
        val noticeAt = at - AlarmMath.UPCOMING_LEAD_MS
        if (noticeAt <= nowMs) {
            PlannerNotifications.upcoming(context, alarm.copy(nextAt = at), at)
            return
        }
        PlannerNotifications.cancel(context, PlannerNotifications.upcomingId(alarm.id))
        val am = context.getSystemService(AlarmManager::class.java)
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, noticeAt, upcomingPending(context, alarm.id, at)) }
    }

    fun cancel(context: Context, id: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(firePending(context, id))
        am.cancel(upcomingPending(context, id, 0L))
        // v1 registered an action-less PendingIntent with requestCode = id.
        val legacy = PendingIntent.getBroadcast(
            context, id.toInt(),
            Intent(context, PlannerAlarmReceiver::class.java).putExtra(PlannerAlarmReceiver.EXTRA_ID, id),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (legacy != null) { am.cancel(legacy); legacy.cancel() }
    }

    fun firePending(context: Context, id: Long): PendingIntent = PendingIntent.getBroadcast(
        context, requestCode(id, 0),
        Intent(context, PlannerAlarmReceiver::class.java).setAction(PlannerAlarmReceiver.ACTION_FIRE)
            .putExtra(PlannerAlarmReceiver.EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun upcomingPending(context: Context, id: Long, at: Long): PendingIntent = PendingIntent.getBroadcast(
        context, requestCode(id, 1),
        Intent(context, PlannerAlarmReceiver::class.java).setAction(PlannerAlarmReceiver.ACTION_UPCOMING)
            .putExtra(PlannerAlarmReceiver.EXTRA_ID, id).putExtra(PlannerAlarmReceiver.EXTRA_AT, at),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Distinct request codes per alarm and purpose (purpose 0..7). */
    fun requestCode(id: Long, purpose: Int): Int = (0x4000_0000 + id * 8 + purpose).toInt()

    private const val SHOW_REQUEST = 0x3FFF_FFF0
}
