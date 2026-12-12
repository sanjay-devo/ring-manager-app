package com.ring.icc.planner.voice

import android.app.Activity
import android.app.VoiceInteractor
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.util.Log
import android.widget.Toast
import com.ring.icc.R
import com.ring.icc.planner.PlannerNavigation
import java.util.concurrent.Executors

/**
 * Entry point for android.provider.AlarmClock intents (Google Assistant "set an alarm", other apps, adb):
 * SET_ALARM, DISMISS_ALARM, SNOOZE_ALARM and SHOW_ALARMS. Work is done on the Planner alarm engine by
 * [VoiceAlarmHandler]; this screen only reads the request, answers it (spoken through the VoiceInteractor in
 * a voice session, otherwise a short toast) and closes. Callers must hold com.android.alarm.permission.SET_ALARM.
 */
class VoiceAlarmActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) { finish(); return } // never repeat a request after recreation
        val request = intent ?: run { finish(); return }
        if (request.action == AlarmClock.ACTION_SHOW_ALARMS) {
            openAlarmTab()
            setResult(RESULT_OK)
            finish()
            return
        }
        val skipUi = request.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        EXECUTOR.execute {
            val result = try {
                handle(request)
            } catch (t: Throwable) {
                Log.e(TAG, "AlarmClock request failed", t)
                VoiceResult(false, getString(R.string.voice_alarm_failed))
            }
            main.post { respond(request, result, skipUi) }
        }
    }

    private fun handle(i: Intent): VoiceResult {
        val handler = VoiceAlarmHandler(this)
        return when (i.action) {
            AlarmClock.ACTION_SET_ALARM -> handler.setAlarm(setExtras(i))
            AlarmClock.ACTION_DISMISS_ALARM -> handler.dismiss(
                VoiceAlarmParser.parseSearch(
                    mode = i.getStringExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE),
                    hour = i.intOrNull(AlarmClock.EXTRA_HOUR),
                    minutes = i.intOrNull(AlarmClock.EXTRA_MINUTES),
                    isPm = if (i.hasExtra(AlarmClock.EXTRA_IS_PM)) i.getBooleanExtra(AlarmClock.EXTRA_IS_PM, false) else null,
                    label = i.getStringExtra(AlarmClock.EXTRA_MESSAGE),
                ),
            )
            AlarmClock.ACTION_SNOOZE_ALARM -> handler.snooze(i.intOrNull(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION))
            else -> VoiceResult(false, getString(R.string.voice_alarm_unsupported))
        }
    }

    private fun respond(request: Intent, result: VoiceResult, skipUi: Boolean) {
        if (isFinishing || isDestroyed) return
        setResult(if (result.success) RESULT_OK else RESULT_CANCELED)
        val missingTime = request.action == AlarmClock.ACTION_SET_ALARM && !request.hasExtra(AlarmClock.EXTRA_HOUR)
        if (isVoiceInteraction) {
            val prompt = VoiceInteractor.Prompt(result.message)
            val voiceRequest = if (result.success) {
                object : VoiceInteractor.CompleteVoiceRequest(prompt, null) {
                    override fun onCompleteResult(result: Bundle?) = finish()
                    override fun onCancel() = finish()
                }
            } else {
                object : VoiceInteractor.AbortVoiceRequest(prompt, null) {
                    override fun onAbortResult(result: Bundle?) = finish()
                    override fun onCancel() = finish()
                }
            }
            if (voiceInteractor?.submitRequest(voiceRequest) != true) finish()
            return
        }
        Toast.makeText(applicationContext, result.message, Toast.LENGTH_LONG).show()
        // Like Google Clock: without EXTRA_SKIP_UI show the alarm list; with no time given, let the user pick one there.
        if (!skipUi && (result.success || missingTime) && request.action == AlarmClock.ACTION_SET_ALARM) openAlarmTab()
        finish()
    }

    private fun openAlarmTab() {
        startActivity(PlannerNavigation.mainIntent(this, PlannerNavigation.TAB_ALARM))
    }

    companion object {
        private const val TAG = "RingVoiceAlarm"
        private val EXECUTOR = Executors.newSingleThreadExecutor()

        fun Intent.intOrNull(key: String): Int? = if (hasExtra(key)) getIntExtra(key, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE } else null

        fun setExtras(i: Intent): SetAlarmExtras = SetAlarmExtras(
            hour = i.intOrNull(AlarmClock.EXTRA_HOUR),
            minutes = i.intOrNull(AlarmClock.EXTRA_MINUTES),
            message = i.getStringExtra(AlarmClock.EXTRA_MESSAGE),
            days = i.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS)?.filterNotNull()
                ?: i.getIntArrayExtra(AlarmClock.EXTRA_DAYS)?.toList(),
            vibrate = if (i.hasExtra(AlarmClock.EXTRA_VIBRATE)) i.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true) else null,
            skipUi = i.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false),
        )
    }
}
