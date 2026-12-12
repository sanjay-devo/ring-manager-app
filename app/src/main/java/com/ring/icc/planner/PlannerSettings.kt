package com.ring.icc.planner

import android.content.Context
import android.content.Intent
import com.ring.icc.MainActivity
import com.ring.icc.data.PlannerDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Small planner preferences (SharedPreferences; tiny and read once per screen). */
class PlannerSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("planner_settings", Context.MODE_PRIVATE)
    private val tones = context.applicationContext.getSharedPreferences("ringtone_preferences", Context.MODE_PRIVATE)

    var defaultSnoozeMinutes: Int
        get() = prefs.getInt("default_snooze", 10).takeIf { it in AlarmMath.SNOOZE_CHOICES } ?: 10
        set(value) = prefs.edit().putInt("default_snooze", value).apply()

    var taskSort: TaskSort
        get() = runCatching { TaskSort.valueOf(prefs.getString("task_sort", TaskSort.DATE.name)!!) }.getOrDefault(TaskSort.DATE)
        set(value) = prefs.edit().putString("task_sort", value.name).apply()

    var selectedListId: Long
        get() = prefs.getLong("selected_list", PlannerDatabase.DEFAULT_LIST_ID)
        set(value) = prefs.edit().putLong("selected_list", value).apply()

    /** Default tone for new alarms; null path = system default alarm sound. */
    val defaultToneName: String get() = if (defaultTonePath == null) "" else tones.getString("name", "") ?: ""
    val defaultTonePath: String? get() = tones.getString("path", null)

    fun setDefaultTone(name: String, path: String?) {
        tones.edit().putString("name", name).apply { if (path == null) remove("path") else putString("path", path) }.apply()
    }
}

/** Requests coming from notifications / alarm clock "show" intents for the main screen. */
data class NavRequest(val tab: String, val taskId: Long? = null)

object PlannerNavigation {
    const val EXTRA_OPEN_TAB = "com.ring.icc.extra.OPEN_TAB"
    const val EXTRA_OPEN_TASK = "com.ring.icc.extra.OPEN_TASK"
    const val TAB_ALARM = "alarm"
    const val TAB_TASKS = "tasks"

    private val _pending = MutableStateFlow<NavRequest?>(null)
    val pending: StateFlow<NavRequest?> = _pending.asStateFlow()

    fun handle(intent: Intent?) {
        val tab = intent?.getStringExtra(EXTRA_OPEN_TAB) ?: return
        val task = intent.getLongExtra(EXTRA_OPEN_TASK, -1L).takeIf { it > 0 }
        _pending.value = NavRequest(tab, task)
        intent.removeExtra(EXTRA_OPEN_TAB)
        intent.removeExtra(EXTRA_OPEN_TASK)
    }

    fun consume() { _pending.value = null }

    fun mainIntent(context: Context, tab: String, taskId: Long? = null): Intent =
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_OPEN_TAB, tab)
            .apply { if (taskId != null) putExtra(EXTRA_OPEN_TASK, taskId) }
}
