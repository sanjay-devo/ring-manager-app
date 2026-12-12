package com.ring.icc.planner

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ring.icc.data.PlannerAlarm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Everything the ringing service and screen need, passed by intent so no DB read is needed to start. */
data class RingingAlarm(
    val id: Long,
    val label: String,
    val hour: Int,
    val minute: Int,
    val tonePath: String?,
    val vibrate: Boolean,
    val gradual: Boolean,
    val snoozeMinutes: Int,
    val silenceAfterMinutes: Int,
    val ringAt: Long,
) {
    fun toIntent(intent: Intent): Intent = intent
        .putExtra(PlannerAlarmReceiver.EXTRA_ID, id).putExtra("label", label).putExtra("hour", hour)
        .putExtra("minute", minute).putExtra("tone", tonePath).putExtra("vibrate", vibrate)
        .putExtra("gradual", gradual).putExtra("snooze", snoozeMinutes).putExtra("silence", silenceAfterMinutes)
        .putExtra("ring_at", ringAt)

    companion object {
        fun from(a: PlannerAlarm, ringAt: Long) = RingingAlarm(
            a.id, a.title, a.hour, a.minute, a.ringtonePath, a.vibrate, a.gradualVolume,
            a.snoozeMinutes, a.silenceAfterMinutes, ringAt,
        )

        fun from(i: Intent?): RingingAlarm? {
            val id = i?.getLongExtra(PlannerAlarmReceiver.EXTRA_ID, -1L) ?: return null
            if (id <= 0) return null
            return RingingAlarm(
                id, i.getStringExtra("label") ?: "", i.getIntExtra("hour", 0), i.getIntExtra("minute", 0),
                i.getStringExtra("tone"), i.getBooleanExtra("vibrate", true), i.getBooleanExtra("gradual", false),
                i.getIntExtra("snooze", 10), i.getIntExtra("silence", 10), i.getLongExtra("ring_at", System.currentTimeMillis()),
            )
        }
    }
}

/**
 * Foreground service that rings an alarm: looping MediaPlayer on the ALARM usage (audible in Silent / DND ringer
 * modes, since alarm volume is independent of the ringer), alarm-usage vibration, a partial wake lock, optional
 * gradual volume and auto-silence. The notification carries a full-screen intent to [AlarmActivity].
 */
class AlarmRingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var current: RingingAlarm? = null
    private var rampStep = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val info = RingingAlarm.from(intent)
                if (info == null) {
                    // Must still satisfy the startForegroundService contract before stopping.
                    goForeground(null); stopSelfSafely()
                } else {
                    startRinging(info)
                }
            }
            ACTION_DISMISS -> finish(intent.getLongExtra(PlannerAlarmReceiver.EXTRA_ID, -1L), Outcome.DISMISS)
            ACTION_SNOOZE -> finish(intent.getLongExtra(PlannerAlarmReceiver.EXTRA_ID, -1L), Outcome.SNOOZE,
                intent.getIntExtra(EXTRA_SNOOZE_MINUTES, 0).takeIf { it in 1..60 })
            else -> if (current == null) stopSelfSafely()
        }
        return START_NOT_STICKY
    }

    private fun goForeground(info: RingingAlarm?) {
        val notification = PlannerNotifications.ringing(this, info ?: RingingAlarm(0, "", 0, 0, null, false, false, 10, 10, 0))
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, PlannerNotifications.ringId(info?.id ?: 0), notification, type)
    }

    private fun startRinging(info: RingingAlarm) {
        val previous = current
        if (previous != null && previous.id == info.id) return
        if (previous != null) {
            // A second alarm started while one was ringing: the first one counts as missed.
            stopPlayback()
            PlannerNotifications.cancel(this, PlannerNotifications.ringId(previous.id))
            PlannerRepository.scope.launch { PlannerRepository.get(this@AlarmRingService).onAlarmSilenced(previous.id, previous.ringAt) }
        }
        current = info
        goForeground(info)
        acquireWakeLock(info)
        startSound(info)
        if (info.vibrate) startVibration()
        handler.postDelayed(silenceRunnable, info.silenceAfterMinutes.coerceAtLeast(1) * 60_000L)
        _ringing.value = info
    }

    private val silenceRunnable = Runnable { current?.let { finish(it.id, Outcome.SILENCED) } }

    private fun finish(id: Long, outcome: Outcome, snoozeMinutes: Int? = null) {
        val info = current
        val targetId = if (id > 0) id else info?.id ?: return stopSelfSafely()
        if (info != null && info.id == targetId) {
            stopPlayback()
            current = null
            _ringing.value = null
        }
        val repo = PlannerRepository.get(this)
        PlannerRepository.scope.launch {
            when (outcome) {
                Outcome.DISMISS -> repo.notifyChanged()
                Outcome.SNOOZE -> repo.snooze(targetId, snoozeMinutes)
                Outcome.SILENCED -> repo.onAlarmSilenced(targetId, info?.ringAt ?: System.currentTimeMillis())
            }
            withContext(Dispatchers.Main) {
                PlannerNotifications.cancel(this@AlarmRingService, PlannerNotifications.ringId(targetId))
                if (current == null) stopSelfSafely()
            }
        }
    }

    private fun stopSelfSafely() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ---------------------------------------------------------------- sound

    private fun startSound(info: RingingAlarm) {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        for (uri in candidateUris(info)) {
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(attrs)
                mp.setDataSource(this, uri)
                mp.isLooping = true
                mp.prepare()
                if (info.gradual) mp.setVolume(RAMP_START, RAMP_START)
                mp.start()
                player = mp
                if (info.gradual) { rampStep = 0; handler.postDelayed(rampRunnable, RAMP_INTERVAL_MS) }
                return
            } catch (e: Exception) {
                Log.w("RingPlanner", "cannot play $uri", e)
                mp.release()
            }
        }
        // Last resort: a repeating beep on the alarm stream.
        tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME) }.getOrNull()
        handler.post(beepRunnable)
    }

    private fun candidateUris(info: RingingAlarm): List<Uri> = buildList {
        info.tonePath?.let { path ->
            val uri = Uri.parse(path)
            val usable = uri.scheme != "file" || uri.path?.let { File(it).canRead() } == true
            if (usable) add(uri)
        }
        RingtoneManager.getActualDefaultRingtoneUri(this@AlarmRingService, RingtoneManager.TYPE_ALARM)?.let(::add)
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.let(::add)
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)?.let(::add)
    }.distinct()

    private val beepRunnable: Runnable = object : Runnable {
        override fun run() {
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 900)
            handler.postDelayed(this, 1500)
        }
    }

    private val rampRunnable: Runnable = object : Runnable {
        override fun run() {
            val mp = player ?: return
            rampStep++
            val fraction = (rampStep * RAMP_INTERVAL_MS).toFloat() / RAMP_DURATION_MS
            val volume = (RAMP_START + (1f - RAMP_START) * fraction * fraction).coerceAtMost(1f)
            runCatching { mp.setVolume(volume, volume) }
            if (volume < 1f) handler.postDelayed(this, RAMP_INTERVAL_MS)
        }
    }

    // ---------------------------------------------------------------- vibration / wake lock

    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (!v.hasVibrator()) return
        vibrator = v
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 700, 500), 0)
        if (Build.VERSION.SDK_INT >= 33) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    private fun acquireWakeLock(info: RingingAlarm) {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RingManager:alarm").apply {
            setReferenceCounted(false)
            acquire((info.silenceAfterMinutes.coerceAtLeast(1) + 1) * 60_000L)
        }
    }

    private fun stopPlayback() {
        handler.removeCallbacks(silenceRunnable)
        handler.removeCallbacks(rampRunnable)
        handler.removeCallbacks(beepRunnable)
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        tone?.release(); tone = null
        vibrator?.cancel(); vibrator = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        stopPlayback()
        current = null
        _ringing.value = null
        super.onDestroy()
    }

    private enum class Outcome { DISMISS, SNOOZE, SILENCED }

    companion object {
        const val ACTION_START = "com.ring.icc.alarm.RING_START"
        const val ACTION_DISMISS = "com.ring.icc.alarm.RING_DISMISS"
        const val ACTION_SNOOZE = "com.ring.icc.alarm.RING_SNOOZE"
        /** Optional snooze length (minutes) for [ACTION_SNOOZE], e.g. from a voice request. */
        const val EXTRA_SNOOZE_MINUTES = "com.ring.icc.alarm.SNOOZE_MINUTES"
        private const val RAMP_START = 0.05f
        private const val RAMP_INTERVAL_MS = 1000L
        private const val RAMP_DURATION_MS = 30_000L

        private val _ringing = MutableStateFlow<RingingAlarm?>(null)
        /** The alarm currently ringing (same process), observed by [AlarmActivity]. */
        val ringing: StateFlow<RingingAlarm?> = _ringing.asStateFlow()

        @androidx.annotation.VisibleForTesting
        internal fun setRingingForTests(info: RingingAlarm?) { _ringing.value = info }

        /**
         * Starts ringing. A background foreground-service start is allowed for setAlarmClock alarms; if the OS
         * still refuses (e.g. the inexact fallback), a full-screen notification with its own alarm sound is posted
         * and [AlarmActivity] takes over the ringing once it opens.
         */
        fun start(context: Context, info: RingingAlarm) {
            val intent = info.toIntent(Intent(context, AlarmRingService::class.java).setAction(ACTION_START))
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w("RingPlanner", "foreground service start refused, using notification fallback", e)
                PlannerNotifications.ringingFallback(context, info)
            }
        }

        /** Routes Dismiss/Snooze to the service when [id] is ringing. Returns false when it is not. */
        fun sendIfRinging(context: Context, id: Long, action: String, snoozeMinutes: Int? = null): Boolean {
            if (_ringing.value?.id != id) return false
            return try {
                context.startService(Intent(context, AlarmRingService::class.java).setAction(action)
                    .putExtra(PlannerAlarmReceiver.EXTRA_ID, id)
                    .apply { if (snoozeMinutes != null) putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes) })
                true
            } catch (e: Exception) {
                false
            }
        }
    }
}
