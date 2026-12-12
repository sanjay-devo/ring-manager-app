package com.ring.icc.planner

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Re-arms alarms and task reminders after reboot, app update, clock/time-zone change and when the exact-alarm
 * permission changes. On boot it also posts "Missed alarm" for alarms that passed while the phone was off.
 */
class PlannerBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val boot = action in BOOT_ACTIONS
        val timeChanged = action == Intent.ACTION_TIME_CHANGED || action == Intent.ACTION_TIMEZONE_CHANGED
        runAsync { PlannerRepository.get(context).rescheduleAll(boot = boot, timeChanged = timeChanged) }
    }

    private companion object {
        val BOOT_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
        )
    }
}
