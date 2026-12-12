package com.ring.icc.data

import android.content.Context
import android.content.SharedPreferences

/** The mode the app last applied, used to catch up on a transition missed while the phone was off. */
enum class AppliedMode { NONE, SILENT, RING }

data class ScheduleSettings(
    val enabled: Boolean,
    val silentMinutes: Int,
    val ringMinutes: Int,
)

/**
 * Persistent schedule storage. SharedPreferences is used because broadcast receivers
 * need a fast, synchronous read right after boot.
 */
class ScheduleStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(): ScheduleSettings {
        // Migrate the app's previous built-in 4:45 PM default to the requested 5:00 PM.
        val storedRing = prefs.getInt(KEY_RING, DEFAULT_RING)
        val migratedRing = if (storedRing == LEGACY_DEFAULT_RING) DEFAULT_RING else storedRing
        if (migratedRing != storedRing) prefs.edit().putInt(KEY_RING, migratedRing).apply()
        return ScheduleSettings(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            silentMinutes = prefs.getInt(KEY_SILENT, DEFAULT_SILENT),
            ringMinutes = migratedRing,
        )
    }

    fun setEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    fun setSilentMinutes(minutes: Int) = prefs.edit().putInt(KEY_SILENT, minutes).apply()
    fun setRingMinutes(minutes: Int) = prefs.edit().putInt(KEY_RING, minutes).apply()

    var lastApplied: AppliedMode
        get() = runCatching { AppliedMode.valueOf(prefs.getString(KEY_LAST, null) ?: "NONE") }
            .getOrDefault(AppliedMode.NONE)
        set(value) { prefs.edit().putString(KEY_LAST, value.name).apply() }

    /** True when entering Silent switched the phone into Do Not Disturb, so Ring should switch it back off. */
    var dndTurnedOnByApp: Boolean
        get() = prefs.getBoolean(KEY_DND_BY_APP, false)
        set(value) { prefs.edit().putBoolean(KEY_DND_BY_APP, value).apply() }

    /** Error from the last automatic change (e.g. access revoked), shown on the screen. */
    var lastError: String?
        get() = prefs.getString(KEY_ERROR, null)
        set(value) { prefs.edit().putString(KEY_ERROR, value).apply() }

    companion object {
        private const val FILE = "ring_schedule"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_SILENT = "silent_minutes"
        private const val KEY_RING = "ring_minutes"
        private const val KEY_LAST = "last_applied"
        private const val KEY_DND_BY_APP = "dnd_by_app"
        private const val KEY_ERROR = "last_error"
        const val DEFAULT_SILENT = 10 * 60        // 10:00 AM
        private const val LEGACY_DEFAULT_RING = 16 * 60 + 45
        const val DEFAULT_RING = 17 * 60           // 05:00 PM
    }
}
