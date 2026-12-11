package com.ring.icc.schedule

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import com.ring.icc.data.AppliedMode
import com.ring.icc.data.ScheduleStore

/** Changes the phone's ringer mode. Requires Do Not Disturb (notification policy) access. */
object RingerController {

    fun hasDndAccess(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    fun currentRingerMode(context: Context): Int =
        context.getSystemService(AudioManager::class.java).ringerMode

    /** Puts the phone in Silent. Returns false when access is missing or the system refused. */
    fun applySilent(context: Context): Boolean {
        val store = ScheduleStore(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            store.lastError = ERROR_NO_ACCESS
            return false
        }
        return try {
            val filterBefore = nm.currentInterruptionFilter
            audio.ringerMode = AudioManager.RINGER_MODE_SILENT
            val filterAfter = nm.currentInterruptionFilter
            // Some phones turn on Do Not Disturb together with Silent; remember if we caused it.
            store.dndTurnedOnByApp = filterBefore == NotificationManager.INTERRUPTION_FILTER_ALL &&
                filterAfter != NotificationManager.INTERRUPTION_FILTER_ALL
            store.lastApplied = AppliedMode.SILENT
            store.lastError = null
            true
        } catch (e: SecurityException) {
            store.lastError = ERROR_NO_ACCESS
            false
        }
    }

    /** Restores normal ringing. Returns false when access is missing or the system refused. */
    fun applyRing(context: Context): Boolean {
        val store = ScheduleStore(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            store.lastError = ERROR_NO_ACCESS
            return false
        }
        return try {
            if (store.dndTurnedOnByApp &&
                nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
            ) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            }
            store.dndTurnedOnByApp = false
            audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
            store.lastApplied = AppliedMode.RING
            store.lastError = null
            true
        } catch (e: SecurityException) {
            store.lastError = ERROR_NO_ACCESS
            false
        }
    }

    const val ERROR_NO_ACCESS = "no_dnd_access"
}
