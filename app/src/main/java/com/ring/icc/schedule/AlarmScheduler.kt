package com.ring.icc.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.media.AudioManager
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
            // Custom rules are Ring exceptions over the daily window; one alarm per mode change.
            val zoneNow = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault())
            nextChange(settings, rules, zoneNow)?.let {
                set(context, ACTION_RULE_TRANSITION, REQ_RULE, it.toInstant().toEpochMilli())
            }
        }
    }

    /** Every-day window with no enabled custom rules keeps the original two daily alarms. */
    internal fun usesLegacyAlarms(settings: ScheduleSettings, rules: List<SilentRule>): Boolean =
        rules.none { it.enabled } && settings.days == ScheduleStore.ALL_DAYS

    private fun daily(settings: ScheduleSettings) =
        DailyWindow(settings.silentMinutes, settings.ringMinutes, settings.days)

    /** Whether the schedule expects Silent at [now]: daily window active and no custom rule active. */
    fun shouldBeSilent(settings: ScheduleSettings, rules: List<SilentRule>, now: ZonedDateTime): Boolean =
        RuleScheduleMath.isSilent(daily(settings), rules.filter { it.enabled }, now)

    /** Next moment the expected mode changes, or null when nothing ever silences the phone. */
    fun nextChange(settings: ScheduleSettings, rules: List<SilentRule>, now: ZonedDateTime): ZonedDateTime? =
        RuleScheduleMath.nextTransition(daily(settings), rules.filter { it.enabled }, now)

    /**
     * Reschedules and, if the phone is not in the mode the schedule expects right now
     * (because a change was missed while it was off), applies that mode.
     */
    fun syncNow(
        context: Context,
        now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault()),
        atTransition: Boolean = false,
    ) {
        reschedule(context, now.toInstant().toEpochMilli())
        val store = ScheduleStore(context)
        val s = store.load()
        if (!s.enabled) return
        val silentNow = shouldBeSilent(s, RuleStore(context).all(), now)
        val expected = if (silentNow) AppliedMode.SILENT else AppliedMode.RING
        // At a scheduled change, check the phone's real ringer mode too: a stale record must never
        // keep the phone in the wrong mode. Otherwise only catch up on a missed change, so a mode the
        // user picked by hand outside a change is respected.
        val actual = RingerController.currentRingerMode(context)
        val actualMismatch = if (silentNow) actual != AudioManager.RINGER_MODE_SILENT else actual == AudioManager.RINGER_MODE_SILENT
        if (store.lastApplied != expected || (atTransition && actualMismatch)) {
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
