package com.ring.icc.data

import android.content.Context
import android.content.SharedPreferences

/** The mode the app last applied, used to catch up on a transition missed while the phone was off. */
enum class AppliedMode { NONE, SILENT, RING }

data class ScheduleSettings(
    val enabled: Boolean,
    val silentMinutes: Int,
    val ringMinutes: Int,
    /** Days the daily window starts on, java.util.Calendar values (Sunday=1 ... Saturday=7). */
    val days: Set<Int> = ScheduleStore.ALL_DAYS,
)

/**
 * Persistent schedule storage. SharedPreferences is used because broadcast receivers
 * need a fast, synchronous read right after boot.
 */
class ScheduleStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(): ScheduleSettings = ScheduleSettings(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        silentMinutes = prefs.getInt(KEY_SILENT, DEFAULT_SILENT),
        ringMinutes = prefs.getInt(KEY_RING, DEFAULT_RING),
        days = loadDays(),
    )

    /** Settings saved before 1.0.5 have no days key; they keep running every day. */
    private fun loadDays(): Set<Int> {
        val raw = prefs.getString(KEY_DAYS, null) ?: return ALL_DAYS
        val days = raw.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.toSet()
        return days.ifEmpty { ALL_DAYS }
    }

    fun setDays(days: Set<Int>) {
        val valid = days.filter { it in 1..7 }.toSet()
        require(valid.isNotEmpty()) { "At least one day is required" }
        prefs.edit().putString(KEY_DAYS, valid.sorted().joinToString(",")).apply()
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
        private const val KEY_DAYS = "days"
        val ALL_DAYS: Set<Int> = (1..7).toSet()
        const val DEFAULT_SILENT = 10 * 60        // 10:00 AM
        const val DEFAULT_RING = 16 * 60 + 45     // 04:45 PM
    }
}
