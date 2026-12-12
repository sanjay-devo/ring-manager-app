package com.ring.icc

import androidx.test.core.app.ApplicationProvider
import com.ring.icc.data.PlannerAlarm
import com.ring.icc.data.PlannerDatabase
import com.ring.icc.data.PlannerTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PlannerDatabaseTest {
    @Test fun taskCanBeCreatedUpdatedAndDeleted() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase("ring_planner.db")
        val db = PlannerDatabase(context)
        val id = db.saveTask(PlannerTask(title = "Submit assignment", notes = "Maths"))
        assertEquals("Submit assignment", db.tasks().single().title)
        db.saveTask(PlannerTask(id = id, title = "Submit assignment", notes = "Done", completed = true))
        assertTrue(db.tasks().single().completed)
        db.deleteTask(id)
        assertTrue(db.tasks().isEmpty())
    }

    @Test fun alarmPersistsImportedRingtoneReferenceAndRepeatDays() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase("ring_planner.db")
        val db = PlannerDatabase(context)
        val id = db.saveAlarm(PlannerAlarm(title = "Morning", hour = 7, minute = 15, repeatMask = 31, ringtoneName = "Custom", ringtonePath = "file:///private/tone.mp3"))
        val alarm = db.alarms().single()
        assertEquals(id, alarm.id)
        assertEquals(31, alarm.repeatMask)
        assertEquals("file:///private/tone.mp3", alarm.ringtonePath)
    }
}
