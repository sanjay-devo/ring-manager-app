package com.ring.icc.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ring.icc.data.ScheduleStore

/** Runs at the scheduled time: changes the ringer, then books the next day's alarm. */
class ScheduleAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ScheduleStore(context).load().enabled) {
            AlarmScheduler.cancelAll(context)
            return
        }
        when (intent.action) {
            AlarmScheduler.ACTION_SILENT -> RingerController.applySilent(context)
            AlarmScheduler.ACTION_RING -> RingerController.applyRing(context)
        }
        AlarmScheduler.reschedule(context)
    }
}
