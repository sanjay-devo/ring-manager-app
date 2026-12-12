package com.ring.icc.planner

import com.ring.icc.data.PlannerAlarm
import com.ring.icc.data.PlannerTask
import com.ring.icc.data.RepeatType
import com.ring.icc.data.TaskList
import com.ring.icc.data.TaskRepeat
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class BackupData(
    val lists: List<TaskList>,
    val tasks: List<PlannerTask>,
    val alarms: List<PlannerAlarm>,
)

/** JSON backup of lists, tasks and alarms (format "ring-planner", version 1). IDs are kept so subtasks stay linked. */
object PlannerBackup {
    const val FORMAT = "ring-planner"
    const val FORMAT_VERSION = 1

    fun toJson(data: BackupData): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", FORMAT_VERSION)
        put("exportedAt", System.currentTimeMillis())
        put("lists", JSONArray().apply {
            data.lists.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("position", it.position)) }
        })
        put("tasks", JSONArray().apply {
            data.tasks.forEach { t ->
                put(JSONObject().apply {
                    put("id", t.id); put("title", t.title); put("notes", t.notes); put("listId", t.listId)
                    putOpt("parentId", t.parentId); putOpt("dueDate", t.dueDate?.toString())
                    putOpt("reminderMinutes", t.reminderMinutes)
                    put("repeatType", t.repeat.type.name); put("repeatInterval", t.repeat.interval)
                    put("repeatDays", t.repeat.weekDays); put("repeatMonthDay", t.repeat.monthDay)
                    put("starred", t.starred); put("completed", t.completed); putOpt("completedAt", t.completedAt)
                    put("position", t.position); put("createdAt", t.createdAt)
                })
            }
        })
        put("alarms", JSONArray().apply {
            data.alarms.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id); put("title", a.title); put("hour", a.hour); put("minute", a.minute)
                    put("enabled", a.enabled); put("repeatMask", a.repeatMask); put("ringtoneName", a.ringtoneName)
                    putOpt("ringtonePath", a.ringtonePath); put("vibrate", a.vibrate); put("gradual", a.gradualVolume)
                    put("snoozeMinutes", a.snoozeMinutes); put("silenceAfterMinutes", a.silenceAfterMinutes)
                    putOpt("skipUntil", a.skipUntil)
                })
            }
        })
    }.toString(2)

    /** Parses and validates a backup. Throws IllegalArgumentException for anything that is not a planner backup. */
    fun fromJson(json: String): BackupData {
        val root = try { JSONObject(json) } catch (e: Exception) { throw IllegalArgumentException("not json", e) }
        require(root.optString("format") == FORMAT) { "not a planner backup" }
        require(root.optInt("version", 0) in 1..FORMAT_VERSION) { "unsupported backup version" }
        val lists = root.optJSONArray("lists").objects().map {
            TaskList(it.getLong("id"), it.getString("name"), it.optLong("position"))
        }
        val tasks = root.optJSONArray("tasks").objects().map { o ->
            PlannerTask(
                id = o.getLong("id"),
                title = o.getString("title"),
                notes = o.optString("notes", ""),
                listId = o.optLong("listId", 1L),
                parentId = o.longOrNull("parentId"),
                dueDate = o.optString("dueDate", "").takeIf { it.isNotBlank() }?.let(LocalDate::parse),
                reminderMinutes = o.longOrNull("reminderMinutes")?.toInt()?.takeIf { it in 0 until 24 * 60 },
                repeat = TaskRepeat(
                    runCatching { RepeatType.valueOf(o.optString("repeatType", "NONE")) }.getOrDefault(RepeatType.NONE),
                    o.optInt("repeatInterval", 1).coerceAtLeast(1), o.optInt("repeatDays", 0), o.optInt("repeatMonthDay", 0),
                ),
                starred = o.optBoolean("starred"),
                completed = o.optBoolean("completed"),
                completedAt = o.longOrNull("completedAt"),
                position = o.optLong("position"),
                createdAt = o.optLong("createdAt"),
            )
        }
        val listIds = lists.map { it.id }.toSet() + 1L
        val alarms = root.optJSONArray("alarms").objects().map { o ->
            PlannerAlarm(
                id = o.getLong("id"),
                title = o.optString("title", ""),
                hour = o.getInt("hour").coerceIn(0, 23),
                minute = o.getInt("minute").coerceIn(0, 59),
                enabled = o.optBoolean("enabled", true),
                repeatMask = o.optInt("repeatMask", 0) and AlarmMath.EVERY_DAY,
                ringtoneName = o.optString("ringtoneName", ""),
                ringtonePath = o.optString("ringtonePath", "").takeIf { it.isNotBlank() },
                vibrate = o.optBoolean("vibrate", true),
                gradualVolume = o.optBoolean("gradual", false),
                snoozeMinutes = o.optInt("snoozeMinutes", 10),
                silenceAfterMinutes = o.optInt("silenceAfterMinutes", 10),
                skipUntil = o.longOrNull("skipUntil"),
            )
        }
        return BackupData(lists, tasks.map { if (it.listId in listIds) it else it.copy(listId = 1L) }, alarms)
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONObject.longOrNull(key: String): Long? = if (has(key) && !isNull(key)) getLong(key) else null
}
