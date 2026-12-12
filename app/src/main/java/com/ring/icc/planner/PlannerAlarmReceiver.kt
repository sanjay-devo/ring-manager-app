package com.ring.icc.planner

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import com.ring.icc.MainActivity
import com.ring.icc.R
import com.ring.icc.data.PlannerAlarm
import com.ring.icc.data.PlannerDatabase
import java.time.LocalDateTime
import java.time.ZoneId

class PlannerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1L)
        val alarm = PlannerDatabase(context).alarms().firstOrNull { it.id == id } ?: return
        if (!alarm.enabled) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Alarms", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, id.toInt(), Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getBroadcast(context, (id+10000).toInt(), Intent(context, AlarmActionReceiver::class.java).setAction(ACTION_STOP).putExtra(EXTRA_ID, id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(alarm.title)
            .setContentText("Alarm is ringing").setContentIntent(open).setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX).setOngoing(true).addAction(0, "Dismiss", stop).build()
        nm.notify(id.toInt(), notification)
        if (alarm.ringtonePath == null) {
            val tone = ToneGenerator(android.media.AudioManager.STREAM_ALARM, 90)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 900)
            tone.release()
        } else {
            runCatching { RingtoneManager.getRingtone(context, android.net.Uri.parse(alarm.ringtonePath))?.play() }
        }
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        if (vibrator.hasVibrator()) vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0,500,300,500),0))
        if (alarm.repeatMask != 0) PlannerAlarmScheduler.scheduleNext(context, alarm)
    }
    companion object { const val EXTRA_ID="alarm_id"; const val CHANNEL="ring_alarm_channel"; const val ACTION_STOP="com.ring.icc.alarm.STOP" }
}

class AlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if(intent.action==PlannerAlarmReceiver.ACTION_STOP) {
            context.getSystemService(NotificationManager::class.java).cancel(intent.getLongExtra(PlannerAlarmReceiver.EXTRA_ID, -1L).toInt())
            (context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).cancel()
        }
    }
}

object PlannerAlarmScheduler {
    fun schedule(context: Context, alarm: PlannerAlarm) {
        if (!alarm.enabled) { cancel(context,alarm.id); return }
        scheduleNext(context,alarm)
    }
    fun scheduleNext(context: Context, alarm: PlannerAlarm) {
        val now=LocalDateTime.now()
        var next=now.withHour(alarm.hour).withMinute(alarm.minute).withSecond(0).withNano(0)
        var found=false
        for(offset in 0..7) {
            val candidate=next.plusDays(offset.toLong())
            val dayBit=1 shl (candidate.dayOfWeek.value-1)
            if(candidate.isAfter(now) && (alarm.repeatMask==0 || alarm.repeatMask and dayBit != 0)) { next=candidate;found=true;break }
        }
        if(!found) return
        val pi=pending(context,alarm.id)
        val am=context.getSystemService(AlarmManager::class.java)
        val at=next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if(Build.VERSION.SDK_INT>=23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi) else am.setExact(AlarmManager.RTC_WAKEUP,at,pi)
    }
    fun cancel(context: Context,id:Long) { context.getSystemService(AlarmManager::class.java).cancel(pending(context,id)) }
    private fun pending(context:Context,id:Long)=PendingIntent.getBroadcast(context,id.toInt(),Intent(context,PlannerAlarmReceiver::class.java).putExtra(PlannerAlarmReceiver.EXTRA_ID,id),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}
