package com.ring.icc.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.ring.icc.data.AppliedMode
import com.ring.icc.data.ScheduleStore
import com.ring.icc.data.RuleStore
import java.time.ZoneId
import java.time.ZonedDateTime

/** Registers the two daily alarms with AlarmManager and keeps the ringer in step with the schedule. */
object AlarmScheduler {

    const val ACTION_SILENT = "com.ring.icc.action.SILENT"
    const val ACTION_RING = "com.ring.icc.action.RING"
    private const val REQ_SILENT = 1001
    private const val REQ_RING = 1002
    const val ACTION_RULE_TRANSITION = "com.ring.icc.action.RULE_TRANSITION"
    private const val REQ_RULE = 1003

    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Cancels and (when enabled) re-registers both alarms for their next occurrence. */
    fun reschedule(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        val store = ScheduleStore(context)
        val settings = store.load()
        cancelAll(context)
        if (!settings.enabled) return
        val rules = RuleStore(context).all()
        if (rules.isEmpty()) {
            if (settings.silentMinutes != settings.ringMinutes) {
                set(context, ACTION_SILENT, REQ_SILENT, ScheduleMath.nextTriggerMillis(settings.silentMinutes, nowMillis))
                set(context, ACTION_RING, REQ_RING, ScheduleMath.nextTriggerMillis(settings.ringMinutes, nowMillis))
            }
        } else {
            // Configured custom rules replace the legacy daily window completely.
            // If every custom rule is disabled, the phone stays in Ring mode.
            val zoneNow = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault())
            RuleScheduleMath.nextTransition(rules.filter { it.enabled }, zoneNow)?.let {
                set(context, ACTION_RULE_TRANSITION, REQ_RULE, it.toInstant().toEpochMilli())
            }
        }
    }

    /**
     * Reschedules and, if the phone is not in the mode the schedule expects right now
     * (because a change was missed while it was off), applies that mode.
     */
    fun syncNow(context: Context, now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault())) {
        reschedule(context, now.toInstant().toEpochMilli())
        val store = ScheduleStore(context)
        val s = store.load()
        if (!s.enabled) return
        val rules = RuleStore(context).all()
        val shouldBeSilent = if (rules.isNotEmpty()) {
            RuleScheduleMath.isSilent(rules.filter { it.enabled }, now)
        } else {
            s.silentMinutes != s.ringMinutes &&
                ScheduleMath.isInSilentWindow(s.silentMinutes, s.ringMinutes, ScheduleMath.minutesOf(now))
        }
        val expected = if (shouldBeSilent) AppliedMode.SILENT else AppliedMode.RING
        if (store.lastApplied != expected) {
            if (shouldBeSilent) RingerController.applySilent(context) else RingerController.applyRing(context)
        }
    }

    fun cancelAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(pending(context, ACTION_SILENT, REQ_SILENT))
        am.cancel(pending(context, ACTION_RING, REQ_RING))
        am.cancel(pending(context, ACTION_RULE_TRANSITION, REQ_RULE))
    }

    private fun set(context: Context, action: String, requestCode: Int, triggerAt: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pending(context, action, requestCode)
        if (canScheduleExact(context)) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                return
            } catch (_: SecurityException) {
                // Permission revoked between the check and the call; fall through to inexact.
            }
        }
        // Without exact-alarm access Android may deliver this a few minutes late.
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
    }

    private fun pending(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, ScheduleAlarmReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
