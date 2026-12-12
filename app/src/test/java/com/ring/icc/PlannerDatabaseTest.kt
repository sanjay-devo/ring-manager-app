package com.ring.icc

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.ring.icc.data.PlannerAlarm
import com.ring.icc.data.PlannerDatabase
import com.ring.icc.data.PlannerTask
import com.ring.icc.data.RepeatType
import com.ring.icc.data.TaskList
import com.ring.icc.data.TaskRepeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

/**
 * Needs Robolectric's native SQLite: runs on x86 CI, not on the ARM sandbox.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PlannerDatabaseTest {
    private lateinit var context: Context

    @Before fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(PlannerDatabase.DB_NAME)
    }

    @Test fun taskCanBeCreatedUpdatedAndDeleted() {
        val db = PlannerDatabase(context)
        val id = db.saveTask(PlannerTask(title = "Submit assignment", notes = "Maths"))
        assertEquals("Submit assignment", db.tasks().single().title)
        db.saveTask(db.task(id)!!.copy(notes = "Done", completed = true, completedAt = 5))
        assertTrue(db.tasks().single().completed)
        db.deleteTask(id)
        assertTrue(db.tasks().isEmpty())
    }

    @Test fun alarmPersistsImportedRingtoneReferenceAndRepeatDays() {
        val db = PlannerDatabase(context)
        val id = db.saveAlarm(PlannerAlarm(title = "Morning", hour = 7, minute = 15, repeatMask = 31, ringtoneName = "Custom", ringtonePath = "file:///private/tone.mp3"))
        val alarm = db.alarms().single()
        assertEquals(id, alarm.id)
        assertEquals(31, alarm.repeatMask)
        assertEquals("file:///private/tone.mp3", alarm.ringtonePath)
    }

    @Test fun v2FieldsRoundTrip() {
        val db = PlannerDatabase(context)
        val listId = db.saveList(TaskList(name = "Work", position = 1))
        val parent = PlannerTask(
            title = "Report", listId = listId, dueDate = LocalDate.of(2027, 1, 31), reminderMinutes = 9 * 60 + 30,
            repeat = TaskRepeat(RepeatType.MONTHLY, 1, 0, 31), starred = true, position = 4, createdAt = 10,
        )
        val parentId = db.saveTask(parent)
        val childId = db.saveTask(PlannerTask(title = "Draft", listId = listId, parentId = parentId, position = 5, createdAt = 11))
        assertEquals(parent.copy(id = parentId), db.task(parentId))
        assertEquals(listOf(childId), db.subtasks(parentId).map { it.id })
        assertEquals(listOf(parentId, childId), db.tasks(listId).map { it.id })
        assertTrue(db.tasks(PlannerDatabase.DEFAULT_LIST_ID).isEmpty())

        val alarm = PlannerAlarm(title = "x", hour = 6, minute = 0, repeatMask = 0, vibrate = false, gradualVolume = true,
            snoozeMinutes = 15, silenceAfterMinutes = 5, skipUntil = 100, snoozedUntil = 200, nextAt = 300)
        val alarmId = db.saveAlarm(alarm)
        assertEquals(alarm.copy(id = alarmId), db.alarm(alarmId))
    }

    @Test fun deletingParentDeletesSubtasksAndUndoRestoresSameIds() {
        val db = PlannerDatabase(context)
        val parentId = db.saveTask(PlannerTask(title = "P", createdAt = 1))
        val childId = db.saveTask(PlannerTask(title = "C", parentId = parentId, createdAt = 1))
        val removed = listOf(db.task(parentId)!!, db.task(childId)!!)
        db.deleteTask(parentId)
        assertTrue(db.tasks().isEmpty())
        removed.forEach { db.saveTask(it) }
        assertEquals(removed, db.tasks())
    }

    @Test fun listsDefaultExistsAndDeletingListDeletesItsTasks() {
        val db = PlannerDatabase(context)
        assertEquals("My Tasks", db.lists().single().name)
        val work = db.saveList(TaskList(name = "Work", position = 1))
        db.saveTask(PlannerTask(title = "W", listId = work))
        db.deleteList(work)
        assertTrue(db.tasks().isEmpty())
        db.deleteList(PlannerDatabase.DEFAULT_LIST_ID) // not allowed
        assertEquals(1, db.lists().size)
    }

    @Test fun migrationFromV1PreservesRows() {
        val path = context.getDatabasePath(PlannerDatabase.DB_NAME)
        path.parentFile?.mkdirs()
        val dueAt = Instant.parse("2026-12-20T03:30:00Z").toEpochMilli() // 09:00 IST
        SQLiteDatabase.openOrCreateDatabase(path, null).use { v1 ->
            PlannerDatabase.createV1(v1)
            v1.insert("tasks", null, ContentValues().apply { put("title", "Pay rent"); put("notes", "Landlord"); put("due_at", dueAt); put("repeat_daily", 1) })
            v1.insert("tasks", null, ContentValues().apply { put("title", "Old done"); put("completed", 1) })
            v1.insert("alarms", null, ContentValues().apply { put("title", "Gym"); put("hour", 6); put("minute", 15); put("enabled", 0); put("repeat_mask", 21) })
            v1.version = 1
        }
        val db = PlannerDatabase(context)
        val tasks = db.tasks()
        assertEquals(2, tasks.size)
        val rent = tasks.first { it.title == "Pay rent" }
        assertEquals("Landlord", rent.notes)
        assertEquals(LocalDate.of(2026, 12, 20), rent.dueDate)
        assertEquals(9 * 60, rent.reminderMinutes)
        assertEquals(RepeatType.DAILY, rent.repeat.type)
        assertEquals(PlannerDatabase.DEFAULT_LIST_ID, rent.listId)
        assertEquals(dueAt, rent.reminderAt(ZoneId.of("Asia/Kolkata")))
        val done = tasks.first { it.title == "Old done" }
        assertTrue(done.completed)
        assertNull(done.dueDate)
        assertEquals("My Tasks", db.lists().single().name)
        val gym = db.alarms().single()
        assertEquals(6, gym.hour); assertEquals(15, gym.minute); assertEquals(21, gym.repeatMask)
        assertFalse(gym.enabled)
        assertTrue(gym.vibrate)
        assertEquals(10, gym.snoozeMinutes)
        assertEquals(2, db.readableDatabase.version)
    }

    @Test fun replaceAllRestoresBackup() {
        val db = PlannerDatabase(context)
        db.saveTask(PlannerTask(title = "will be replaced"))
        db.replaceAll(
            listOf(TaskList(1, "Mine", 0), TaskList(5, "Home", 1)),
            listOf(PlannerTask(id = 9, title = "Restored", listId = 5, createdAt = 1)),
            listOf(PlannerAlarm(id = 4, title = "A", hour = 5, minute = 0)),
        )
        assertEquals(listOf("Restored"), db.tasks().map { it.title })
        assertEquals(listOf(1L, 5L), db.lists().map { it.id })
        assertEquals(4L, db.alarms().single().id)
    }
}
