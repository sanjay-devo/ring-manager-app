package com.ring.icc.planner.voice

import android.content.Context
import androidx.annotation.WorkerThread
import com.ring.icc.R
import com.ring.icc.data.PlannerAlarm
import com.ring.icc.planner.AlarmMath
import com.ring.icc.planner.AlarmRingService
import com.ring.icc.planner.PlannerNotifications
import com.ring.icc.planner.PlannerRepository
import java.time.ZonedDateTime

/** Outcome of a voice / AlarmClock request, with the words spoken or shown back to the user. */
data class VoiceResult(val success: Boolean, val message: String, val alarmIds: List<Long> = emptyList())

/**
 * Carries out AlarmClock requests (Google Assistant and other apps) on the existing Planner alarm engine:
 * alarms are stored in the Planner database and scheduled by [PlannerRepository] exactly like ones made in the
 * Alarm tab. Silent/Ring schedules are never touched.
 */
class VoiceAlarmHandler(context: Context, private val repo: PlannerRepository = PlannerRepository.get(context)) {
    private val app = context.applicationContext

    @WorkerThread
    fun setAlarm(extras: SetAlarmExtras, now: ZonedDateTime = ZonedDateTime.now()): VoiceResult = synchronized(LOCK) {
        val spec = when (val p = VoiceAlarmParser.parseSet(extras)) {
            is SetAlarmParse.Ok -> p.spec
            SetAlarmParse.MissingTime -> return VoiceResult(false, app.getString(R.string.voice_alarm_missing_time))
            is SetAlarmParse.Invalid -> return VoiceResult(false, app.getString(R.string.voice_alarm_invalid_time))
        }
        val existing = repo.db.alarms().firstOrNull { VoiceAlarmParser.isDuplicate(it, spec) }
        val saved = when {
            existing != null && existing.enabled && existing.snoozedUntil == null && existing.skipUntil == null -> {
                return VoiceResult(true, app.getString(R.string.voice_alarm_already_set, timeText(existing, now)), listOf(existing.id))
            }
            existing != null -> repo.reschedule(existing.copy(enabled = true, snoozedUntil = null, skipUntil = null, vibrate = spec.vibrate), now)
            else -> repo.saveAlarm(
                PlannerAlarm(
                    title = spec.label,
                    hour = spec.hour,
                    minute = spec.minute,
                    enabled = true,
                    repeatMask = spec.repeatMask,
                    vibrate = spec.vibrate,
                    snoozeMinutes = repo.settings.defaultSnoozeMinutes,
                ),
            ).let { repo.reschedule(it, now) }
        }
        if (saved.nextAt == null) return VoiceResult(false, app.getString(R.string.voice_alarm_not_scheduled))
        VoiceResult(true, app.getString(R.string.voice_alarm_set, timeText(saved, now)), listOf(saved.id))
    }

    /**
     * Dismiss / cancel. A ringing alarm is dismissed first. "Next" with nothing ringing dismisses the next
     * occurrence (a repeating alarm keeps its later days). Time, label and all searches turn the matching
     * alarms off; they stay in the list and can be switched back on.
     */
    @WorkerThread
    fun dismiss(search: AlarmSearch?, now: ZonedDateTime = ZonedDateTime.now()): VoiceResult = synchronized(LOCK) {
        if (search == null) return VoiceResult(false, app.getString(R.string.voice_alarm_dismiss_unclear))
        val ringing = AlarmRingService.ringing.value
        if (ringing != null) {
            val alarm = repo.db.alarm(ringing.id)
            if (alarm == null || VoiceAlarmParser.matches(alarm, search)) {
                AlarmRingService.sendIfRinging(app, ringing.id, AlarmRingService.ACTION_DISMISS)
                return VoiceResult(true, app.getString(R.string.voice_alarm_dismissed_ringing), listOf(ringing.id))
            }
        }
        val active = repo.db.alarms().filter { it.enabled || it.snoozedUntil != null }
        if (search == AlarmSearch.Next) {
            val next = active.mapNotNull { a -> AlarmMath.effectiveNext(a, now)?.let { a to it } }.minByOrNull { it.second }
                ?: return VoiceResult(false, app.getString(R.string.voice_alarm_none_found))
            repo.dismissUpcoming(next.first.id, next.second.toInstant().toEpochMilli())
            return VoiceResult(true, app.getString(R.string.voice_alarm_dismissed_next, timeText(next.first, now)), listOf(next.first.id))
        }
        val matched = active.filter { VoiceAlarmParser.matches(it, search) }
        if (matched.isEmpty()) return VoiceResult(false, app.getString(R.string.voice_alarm_none_found))
        matched.forEach {
            PlannerNotifications.cancelAlarm(app, it.id)
            repo.reschedule(it.copy(enabled = false, snoozedUntil = null, skipUntil = null), now)
        }
        VoiceResult(true, app.resources.getQuantityString(R.plurals.voice_alarm_turned_off, matched.size, matched.size), matched.map { it.id })
    }

    /** Snoozes the ringing alarm. With nothing ringing there is nothing to snooze (same as Google Clock). */
    @WorkerThread
    fun snooze(minutes: Int?): VoiceResult = synchronized(LOCK) {
        if (minutes != null && minutes !in 1..60) return VoiceResult(false, app.getString(R.string.voice_alarm_snooze_invalid))
        val ringing = AlarmRingService.ringing.value
            ?: return VoiceResult(false, app.getString(R.string.voice_alarm_nothing_ringing))
        val sent = AlarmRingService.sendIfRinging(app, ringing.id, AlarmRingService.ACTION_SNOOZE, minutes)
        if (!sent) return VoiceResult(false, app.getString(R.string.voice_alarm_nothing_ringing))
        val m = minutes ?: repo.db.alarm(ringing.id)?.snoozeMinutes ?: repo.settings.defaultSnoozeMinutes
        VoiceResult(true, app.resources.getQuantityString(R.plurals.voice_alarm_snoozed, m, m), listOf(ringing.id))
    }

    private fun timeText(alarm: PlannerAlarm, now: ZonedDateTime): String {
        val at = AlarmMath.effectiveNext(alarm, now) ?: AlarmMath.nextTrigger(alarm.hour, alarm.minute, alarm.repeatMask, now)
        return PlannerNotifications.timeText(app, at.toInstant().toEpochMilli())
    }

    private companion object {
        val LOCK = Any()
    }
}
