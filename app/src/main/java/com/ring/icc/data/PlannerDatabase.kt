package com.ring.icc.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.ring.icc.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** How a task repeats. Stored as an int code so the schema stays stable. */
enum class RepeatType(val code: Int) {
    NONE(0), DAILY(1), WEEKLY(2), MONTHLY(3), CUSTOM(4);

    companion object {
        fun of(code: Int): RepeatType = entries.firstOrNull { it.code == code } ?: NONE
    }
}

/**
 * Repeat rule for a task.
 * - DAILY / CUSTOM: every [interval] days (DAILY is interval 1).
 * - WEEKLY: on the days in [weekDays] (bit0 = Monday .. bit6 = Sunday); 0 means "same weekday every week".
 * - MONTHLY: every [interval] months on [monthDay] (clamped to the month's length, Jan 31 -> Feb 28/29 -> Mar 31).
 */
data class TaskRepeat(
    val type: RepeatType = RepeatType.NONE,
    val interval: Int = 1,
    val weekDays: Int = 0,
    val monthDay: Int = 0,
) {
    val isRepeating: Boolean get() = type != RepeatType.NONE

    companion object {
        val NONE = TaskRepeat()
        val DAILY = TaskRepeat(RepeatType.DAILY)
    }
}

data class TaskList(
    val id: Long = 0,
    val name: String,
    val position: Long = 0,
)

data class PlannerTask(
    val id: Long = 0,
    val title: String,
    val notes: String = "",
    val listId: Long = PlannerDatabase.DEFAULT_LIST_ID,
    val parentId: Long? = null,
    /** Due date (date-only allowed). */
    val dueDate: LocalDate? = null,
    /** Optional reminder time on [dueDate], minutes after midnight. */
    val reminderMinutes: Int? = null,
    val repeat: TaskRepeat = TaskRepeat.NONE,
    val starred: Boolean = false,
    val completed: Boolean = false,
    val completedAt: Long? = null,
    val position: Long = 0,
    val createdAt: Long = 0,
) {
    /** Epoch millis of the reminder, or null when there is no date or no time. */
    fun reminderAt(zone: ZoneId = ZoneId.systemDefault()): Long? {
        val date = dueDate ?: return null
        val minutes = reminderMinutes ?: return null
        return ZonedDateTime.of(date, LocalTime.of(minutes / 60, minutes % 60), zone).toInstant().toEpochMilli()
    }
}

data class PlannerAlarm(
    val id: Long = 0,
    val title: String,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean = true,
    /** bit0 = Monday .. bit6 = Sunday; 0 = one-time alarm. */
    val repeatMask: Int = 127,
    val ringtoneName: String = "",
    /** Imported tone uri; null = system default alarm sound. */
    val ringtonePath: String? = null,
    val vibrate: Boolean = true,
    val gradualVolume: Boolean = false,
    val snoozeMinutes: Int = 10,
    val silenceAfterMinutes: Int = 10,
    /** Regular occurrences at or before this instant are skipped ("Skip next" / "Dismiss now"). */
    val skipUntil: Long? = null,
    /** When set and in the future, the alarm is snoozed until this instant. */
    val snoozedUntil: Long? = null,
    /** The instant the alarm was last scheduled for (used to detect alarms missed while the phone was off). */
    val nextAt: Long? = null,
)

/**
 * Planner storage (tasks, task lists, alarms).
 *
 * Versioned SQLiteOpenHelper with explicit migrations:
 *  - v1: tasks(id,title,notes,due_at,repeat_daily,completed), alarms(id,title,hour,minute,enabled,repeat_mask,ringtone_name,ringtone_path)
 *  - v2: task_lists table; tasks gain list/subtask/date/reminder/repeat/star/order columns; alarms gain per-alarm settings,
 *        skip/snooze state and next_at. Legacy due_at/repeat_daily are converted and kept (SQLite cannot drop columns on API 26).
 * A fresh install runs the v1 schema and then the same migration, so new and upgraded databases are identical.
 */
class PlannerDatabase(context: Context, name: String? = DB_NAME) :
    SQLiteOpenHelper(context.applicationContext, name, null, VERSION) {

    private val defaultListName: String = context.applicationContext.getString(R.string.tasks_default_list)

    override fun onCreate(db: SQLiteDatabase) {
        createV1(db)
        migrateToV2(db, defaultListName)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) migrateToV2(db, defaultListName)
    }

    // ---------------------------------------------------------------- lists

    fun lists(): List<TaskList> = readableDatabase.rawQuery(
        "SELECT id,name,position FROM task_lists ORDER BY position,id", null
    ).use { c -> buildList { while (c.moveToNext()) add(TaskList(c.getLong(0), c.getString(1), c.getLong(2))) } }

    fun saveList(list: TaskList): Long {
        val v = ContentValues().apply { put("name", list.name); put("position", list.position) }
        return upsert("task_lists", list.id, v)
    }

    /** Deletes a list and its tasks. The default list cannot be deleted. */
    fun deleteList(id: Long) {
        if (id == DEFAULT_LIST_ID) return
        writableDatabase.transaction {
            delete("tasks", "list_id=?", arrayOf(id.toString()))
            delete("task_lists", "id=?", arrayOf(id.toString()))
        }
    }

    // ---------------------------------------------------------------- tasks

    fun tasks(listId: Long? = null): List<PlannerTask> {
        val where = if (listId == null) "" else "WHERE list_id=?"
        val args = if (listId == null) null else arrayOf(listId.toString())
        return readableDatabase.rawQuery("SELECT $TASK_COLUMNS FROM tasks $where ORDER BY position,id", args)
            .use { c -> buildList { while (c.moveToNext()) add(readTask(c)) } }
    }

    fun task(id: Long): PlannerTask? = readableDatabase.rawQuery(
        "SELECT $TASK_COLUMNS FROM tasks WHERE id=?", arrayOf(id.toString())
    ).use { c -> if (c.moveToFirst()) readTask(c) else null }

    fun subtasks(parentId: Long): List<PlannerTask> = readableDatabase.rawQuery(
        "SELECT $TASK_COLUMNS FROM tasks WHERE parent_id=? ORDER BY position,id", arrayOf(parentId.toString())
    ).use { c -> buildList { while (c.moveToNext()) add(readTask(c)) } }

    fun nextTaskPosition(listId: Long): Long = readableDatabase.rawQuery(
        "SELECT COALESCE(MAX(position),0)+1 FROM tasks WHERE list_id=?", arrayOf(listId.toString())
    ).use { c -> if (c.moveToFirst()) c.getLong(0) else 1L }

    /** Inserts when id is 0 (or the row no longer exists, e.g. undo of a delete); otherwise updates. */
    fun saveTask(task: PlannerTask): Long {
        val v = ContentValues().apply {
            put("title", task.title)
            put("notes", task.notes)
            put("list_id", task.listId)
            if (task.parentId == null) putNull("parent_id") else put("parent_id", task.parentId)
            if (task.dueDate == null) putNull("due_date") else put("due_date", task.dueDate.toEpochDay())
            if (task.reminderMinutes == null) putNull("reminder_minutes") else put("reminder_minutes", task.reminderMinutes)
            val legacyDue = task.reminderAt()
            if (legacyDue == null) putNull("due_at") else put("due_at", legacyDue)
            put("repeat_daily", if (task.repeat.type == RepeatType.DAILY && task.repeat.interval == 1) 1 else 0)
            put("repeat_type", task.repeat.type.code)
            put("repeat_interval", task.repeat.interval.coerceAtLeast(1))
            put("repeat_days", task.repeat.weekDays)
            put("repeat_month_day", task.repeat.monthDay)
            put("starred", task.starred.toInt())
            put("completed", task.completed.toInt())
            if (task.completedAt == null) putNull("completed_at") else put("completed_at", task.completedAt)
            put("position", task.position)
            put("created_at", if (task.createdAt == 0L) System.currentTimeMillis() else task.createdAt)
        }
        return upsert("tasks", task.id, v)
    }

    fun updateTaskPositions(orderedIds: List<Long>) {
        writableDatabase.transaction {
            orderedIds.forEachIndexed { index, id ->
                update("tasks", ContentValues().apply { put("position", index.toLong() + 1) }, "id=?", arrayOf(id.toString()))
            }
        }
    }

    /** Deletes a task and its subtasks. */
    fun deleteTask(id: Long) {
        writableDatabase.transaction {
            delete("tasks", "parent_id=?", arrayOf(id.toString()))
            delete("tasks", "id=?", arrayOf(id.toString()))
        }
    }

    // ---------------------------------------------------------------- alarms

    fun alarms(): List<PlannerAlarm> = readableDatabase.rawQuery(
        "SELECT $ALARM_COLUMNS FROM alarms ORDER BY hour,minute,id", null
    ).use { c -> buildList { while (c.moveToNext()) add(readAlarm(c)) } }

    fun alarm(id: Long): PlannerAlarm? = readableDatabase.rawQuery(
        "SELECT $ALARM_COLUMNS FROM alarms WHERE id=?", arrayOf(id.toString())
    ).use { c -> if (c.moveToFirst()) readAlarm(c) else null }

    fun saveAlarm(alarm: PlannerAlarm): Long {
        val v = ContentValues().apply {
            put("title", alarm.title)
            put("hour", alarm.hour)
            put("minute", alarm.minute)
            put("enabled", alarm.enabled.toInt())
            put("repeat_mask", alarm.repeatMask)
            put("ringtone_name", alarm.ringtoneName)
            if (alarm.ringtonePath == null) putNull("ringtone_path") else put("ringtone_path", alarm.ringtonePath)
            put("vibrate", alarm.vibrate.toInt())
            put("gradual", alarm.gradualVolume.toInt())
            put("snooze_minutes", alarm.snoozeMinutes)
            put("silence_after", alarm.silenceAfterMinutes)
            putNullable("skip_until", alarm.skipUntil)
            putNullable("snoozed_until", alarm.snoozedUntil)
            putNullable("next_at", alarm.nextAt)
        }
        return upsert("alarms", alarm.id, v)
    }

    fun deleteAlarm(id: Long) { writableDatabase.delete("alarms", "id=?", arrayOf(id.toString())) }

    /** Replaces every list, task and alarm (backup restore). Runs in one transaction. */
    fun replaceAll(lists: List<TaskList>, tasks: List<PlannerTask>, alarms: List<PlannerAlarm>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("tasks", null, null)
            db.delete("alarms", null, null)
            db.delete("task_lists", null, null)
            lists.forEach { saveList(it) }
            if (lists.none { it.id == DEFAULT_LIST_ID }) saveList(TaskList(DEFAULT_LIST_ID, defaultListName, 0))
            tasks.forEach { saveTask(it) }
            alarms.forEach { saveAlarm(it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun upsert(table: String, id: Long, v: ContentValues): Long {
        val db = writableDatabase
        if (id != 0L) {
            if (db.update(table, v, "id=?", arrayOf(id.toString())) > 0) return id
            v.put("id", id)
        }
        return db.insertOrThrow(table, null, v)
    }

    private fun readTask(c: Cursor) = PlannerTask(
        id = c.getLong(0),
        title = c.getString(1),
        notes = c.getString(2) ?: "",
        listId = c.getLong(3),
        parentId = c.longOrNull(4),
        dueDate = c.longOrNull(5)?.let { LocalDate.ofEpochDay(it) },
        reminderMinutes = c.longOrNull(6)?.toInt(),
        repeat = TaskRepeat(RepeatType.of(c.getInt(7)), c.getInt(8).coerceAtLeast(1), c.getInt(9), c.getInt(10)),
        starred = c.getInt(11) == 1,
        completed = c.getInt(12) == 1,
        completedAt = c.longOrNull(13),
        position = c.getLong(14),
        createdAt = c.getLong(15),
    )

    private fun readAlarm(c: Cursor) = PlannerAlarm(
        id = c.getLong(0),
        title = c.getString(1),
        hour = c.getInt(2),
        minute = c.getInt(3),
        enabled = c.getInt(4) == 1,
        repeatMask = c.getInt(5),
        ringtoneName = c.getString(6) ?: "",
        ringtonePath = if (c.isNull(7)) null else c.getString(7),
        vibrate = c.getInt(8) == 1,
        gradualVolume = c.getInt(9) == 1,
        snoozeMinutes = c.getInt(10),
        silenceAfterMinutes = c.getInt(11),
        skipUntil = c.longOrNull(12),
        snoozedUntil = c.longOrNull(13),
        nextAt = c.longOrNull(14),
    )

    companion object {
        const val DB_NAME = "ring_planner.db"
        const val VERSION = 2
        const val DEFAULT_LIST_ID = 1L

        private const val TASK_COLUMNS = "id,title,notes,list_id,parent_id,due_date,reminder_minutes,repeat_type," +
            "repeat_interval,repeat_days,repeat_month_day,starred,completed,completed_at,position,created_at"
        private const val ALARM_COLUMNS = "id,title,hour,minute,enabled,repeat_mask,ringtone_name,ringtone_path," +
            "vibrate,gradual,snooze_minutes,silence_after,skip_until,snoozed_until,next_at"

        /** The original (v1) schema, exactly as shipped. */
        fun createV1(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE tasks(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '',
                due_at INTEGER, repeat_daily INTEGER NOT NULL DEFAULT 0,
                completed INTEGER NOT NULL DEFAULT 0)"""
            )
            db.execSQL(
                """CREATE TABLE alarms(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL, hour INTEGER NOT NULL, minute INTEGER NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 1, repeat_mask INTEGER NOT NULL DEFAULT 127,
                ringtone_name TEXT NOT NULL DEFAULT 'Beep Beep', ringtone_path TEXT)"""
            )
        }

        /** v1 -> v2. Additive only: every existing row is kept and converted. */
        fun migrateToV2(db: SQLiteDatabase, defaultListName: String, zone: ZoneId = ZoneId.systemDefault()) {
            db.execSQL("CREATE TABLE IF NOT EXISTS task_lists(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, position INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("INSERT OR IGNORE INTO task_lists(id,name,position) VALUES($DEFAULT_LIST_ID,?,0)", arrayOf(defaultListName))
            val taskColumns = listOf(
                "list_id INTEGER NOT NULL DEFAULT $DEFAULT_LIST_ID",
                "parent_id INTEGER",
                "due_date INTEGER",
                "reminder_minutes INTEGER",
                "repeat_type INTEGER NOT NULL DEFAULT 0",
                "repeat_interval INTEGER NOT NULL DEFAULT 1",
                "repeat_days INTEGER NOT NULL DEFAULT 0",
                "repeat_month_day INTEGER NOT NULL DEFAULT 0",
                "starred INTEGER NOT NULL DEFAULT 0",
                "position INTEGER NOT NULL DEFAULT 0",
                "completed_at INTEGER",
                "created_at INTEGER NOT NULL DEFAULT 0",
            )
            taskColumns.forEach { db.execSQL("ALTER TABLE tasks ADD COLUMN $it") }
            db.execSQL("UPDATE tasks SET position=id, repeat_type=CASE WHEN repeat_daily=1 THEN 1 ELSE 0 END")
            // Legacy due_at (epoch millis) becomes a local due date + reminder time.
            db.rawQuery("SELECT id,due_at FROM tasks WHERE due_at IS NOT NULL", null).use { c ->
                while (c.moveToNext()) {
                    val local = Instant.ofEpochMilli(c.getLong(1)).atZone(zone)
                    db.update("tasks", ContentValues().apply {
                        put("due_date", local.toLocalDate().toEpochDay())
                        put("reminder_minutes", local.hour * 60 + local.minute)
                    }, "id=?", arrayOf(c.getLong(0).toString()))
                }
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS tasks_by_list ON tasks(list_id, parent_id)")
            val alarmColumns = listOf(
                "vibrate INTEGER NOT NULL DEFAULT 1",
                "gradual INTEGER NOT NULL DEFAULT 0",
                "snooze_minutes INTEGER NOT NULL DEFAULT 10",
                "silence_after INTEGER NOT NULL DEFAULT 10",
                "skip_until INTEGER",
                "snoozed_until INTEGER",
                "next_at INTEGER",
            )
            alarmColumns.forEach { db.execSQL("ALTER TABLE alarms ADD COLUMN $it") }
        }
    }
}

private fun Boolean.toInt() = if (this) 1 else 0
private fun Cursor.longOrNull(i: Int): Long? = if (isNull(i)) null else getLong(i)
private fun ContentValues.putNullable(key: String, value: Long?) { if (value == null) putNull(key) else put(key, value) }
private inline fun SQLiteDatabase.transaction(block: SQLiteDatabase.() -> Unit) {
    beginTransaction()
    try { block(); setTransactionSuccessful() } finally { endTransaction() }
}
