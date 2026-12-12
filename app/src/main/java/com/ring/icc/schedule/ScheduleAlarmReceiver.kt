package com.ring.icc.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ring.icc.data.ScheduleStore
import java.time.ZoneId
import java.time.ZonedDateTime

/** Runs at the scheduled time: changes the ringer, then books the next day's alarm. */
class ScheduleAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ScheduleStore(context).load().enabled) {
            AlarmScheduler.cancelAll(context)
            return
        }
        // Re-evaluate the daily window and every rule, and enforce the result on the real ringer.
        AlarmScheduler.syncNow(context, clock(), atTransition = true)
    }

    companion object {
        /** Source of "now" for the receiver; tests pin it for deterministic results. */
        internal var clock: () -> ZonedDateTime = { ZonedDateTime.now(ZoneId.systemDefault()) }
    }
}
