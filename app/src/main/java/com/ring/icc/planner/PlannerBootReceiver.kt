package com.ring.icc.planner

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ring.icc.data.PlannerDatabase

class PlannerBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PlannerDatabase(context).alarms().filter { it.enabled }.forEach { PlannerAlarmScheduler.schedule(context,it) }
    }
}
