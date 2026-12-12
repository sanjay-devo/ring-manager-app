package com.ring.icc.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class PlannerTask(
    val id: Long = 0,
    val title: String,
    val notes: String = "",
    val dueAt: Long? = null,
    val repeatDaily: Boolean = false,
    val completed: Boolean = false,
)

data class PlannerAlarm(
    val id: Long = 0,
    val title: String,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean = true,
    val repeatMask: Int = 127,
    val ringtoneName: String = "Beep Beep",
    val ringtonePath: String? = null,
)

class PlannerDatabase(context: Context) : SQLiteOpenHelper(context, "ring_planner.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE tasks(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT NOT NULL, notes TEXT NOT NULL DEFAULT '',
            due_at INTEGER, repeat_daily INTEGER NOT NULL DEFAULT 0,
            completed INTEGER NOT NULL DEFAULT 0)""")
        db.execSQL("""CREATE TABLE alarms(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT NOT NULL, hour INTEGER NOT NULL, minute INTEGER NOT NULL,
            enabled INTEGER NOT NULL DEFAULT 1, repeat_mask INTEGER NOT NULL DEFAULT 127,
            ringtone_name TEXT NOT NULL DEFAULT 'Beep Beep', ringtone_path TEXT)""")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun tasks(): List<PlannerTask> = readableDatabase.rawQuery(
        "SELECT id,title,notes,due_at,repeat_daily,completed FROM tasks ORDER BY completed,due_at IS NULL,due_at,id", null
    ).use { c -> buildList { while (c.moveToNext()) add(PlannerTask(c.getLong(0),c.getString(1),c.getString(2),if(c.isNull(3)) null else c.getLong(3),c.getInt(4)==1,c.getInt(5)==1)) } }

    fun saveTask(task: PlannerTask): Long {
        val v=ContentValues().apply { put("title",task.title);put("notes",task.notes);if(task.dueAt==null) putNull("due_at") else put("due_at",task.dueAt);put("repeat_daily",if(task.repeatDaily)1 else 0);put("completed",if(task.completed)1 else 0) }
        return if(task.id==0L) writableDatabase.insert("tasks",null,v) else { writableDatabase.update("tasks",v,"id=?", arrayOf(task.id.toString()));task.id }
    }
    fun deleteTask(id: Long) { writableDatabase.delete("tasks","id=?",arrayOf(id.toString())) }

    fun alarms(): List<PlannerAlarm> = readableDatabase.rawQuery(
        "SELECT id,title,hour,minute,enabled,repeat_mask,ringtone_name,ringtone_path FROM alarms ORDER BY hour,minute,id", null
    ).use { c -> buildList { while(c.moveToNext()) add(PlannerAlarm(c.getLong(0),c.getString(1),c.getInt(2),c.getInt(3),c.getInt(4)==1,c.getInt(5),c.getString(6),if(c.isNull(7)) null else c.getString(7))) } }
    fun saveAlarm(alarm: PlannerAlarm): Long {
        val v=ContentValues().apply { put("title",alarm.title);put("hour",alarm.hour);put("minute",alarm.minute);put("enabled",if(alarm.enabled)1 else 0);put("repeat_mask",alarm.repeatMask);put("ringtone_name",alarm.ringtoneName);if(alarm.ringtonePath==null)putNull("ringtone_path")else put("ringtone_path",alarm.ringtonePath) }
        return if(alarm.id==0L) writableDatabase.insert("alarms",null,v) else { writableDatabase.update("alarms",v,"id=?",arrayOf(alarm.id.toString()));alarm.id }
    }
    fun deleteAlarm(id: Long) { writableDatabase.delete("alarms","id=?",arrayOf(id.toString())) }
}
