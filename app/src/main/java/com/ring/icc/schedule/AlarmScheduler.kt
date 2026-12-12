package com.ring.icc.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.ring.icc.data.AppliedMode
import com.ring.icc.data.ScheduleStore
import com.ring.icc.data.RuleStore
import com.ring.icc.data.ScheduleSettings
import com.ring.icc.data.SilentRule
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
    const val DAILY_RULE_ID = "daily"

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
        if (usesLegacyAlarms(settings, rules)) {
            if (settings.silentMinutes != settings.ringMinutes) {
                set(context, ACTION_SILENT, REQ_SILENT, ScheduleMath.nextTriggerMillis(settings.silentMinutes, nowMillis))
                set(context, ACTION_RING, REQ_RING, ScheduleMath.nextTriggerMillis(settings.ringMinutes, nowMillis))
            }
        } else {
            // The daily window (on its selected days) and every enabled custom rule work together:
            // the phone stays Silent while any of them is active.
            val zoneNow = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault())
            RuleScheduleMath.nextTransition(effectiveRules(settings, rules), zoneNow)?.let {
                set(context, ACTION_RULE_TRANSITION, REQ_RULE, it.toInstant().toEpochMilli())
            }
        }
    }

    /** Every-day window with no enabled custom rules keeps the original two daily alarms. */
    internal fun usesLegacyAlarms(settings: ScheduleSettings, rules: List<SilentRule>): Boolean =
        rules.none { it.enabled } && settings.days == ScheduleStore.ALL_DAYS

    /** The daily window as a rule, plus the enabled custom rules. */
    fun effectiveRules(settings: ScheduleSettings, rules: List<SilentRule>): List<SilentRule> = buildList {
        if (settings.silentMinutes != settings.ringMinutes && settings.days.isNotEmpty()) {
            add(SilentRule(id = DAILY_RULE_ID, name = "Daily schedule", silentMinutes = settings.silentMinutes,
                ringMinutes = settings.ringMinutes, days = settings.days))
        }
        addAll(rules.filter { it.enabled })
    }

    /** Whether the schedule expects Silent at [now]. */
    fun shouldBeSilent(settings: ScheduleSettings, rules: List<SilentRule>, now: ZonedDateTime): Boolean =
        if (usesLegacyAlarms(settings, rules)) {
            settings.silentMinutes != settings.ringMinutes &&
                ScheduleMath.isInSilentWindow(settings.silentMinutes, settings.ringMinutes, ScheduleMath.minutesOf(now))
        } else {
            RuleScheduleMath.isSilent(effectiveRules(settings, rules), now)
        }

    /** Next moment the expected mode changes, or null when nothing ever silences the phone. */
    fun nextChange(settings: ScheduleSettings, rules: List<SilentRule>, now: ZonedDateTime): ZonedDateTime? =
        RuleScheduleMath.nextTransition(effectiveRules(settings, rules), now)

    /**
     * Reschedules and, if the phone is not in the mode the schedule expects right now
     * (because a change was missed while it was off), applies that mode.
     */
    fun syncNow(context: Context, now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault())) {
        reschedule(context, now.toInstant().toEpochMilli())
        val store = ScheduleStore(context)
        val s = store.load()
        if (!s.enabled) return
        val silentNow = shouldBeSilent(s, RuleStore(context).all(), now)
        val expected = if (silentNow) AppliedMode.SILENT else AppliedMode.RING
        if (store.lastApplied != expected) {
            if (silentNow) RingerController.applySilent(context) else RingerController.applyRing(context)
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
