package com.ring.icc.planner

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ring.icc.data.PlannerAlarm
import com.ring.icc.data.PlannerTask
import com.ring.icc.data.RepeatType
import com.ring.icc.data.TaskList
import com.ring.icc.data.TaskRepeat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowAlarmManager
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Scheduling / notification behavior that does not need SQLite (so it also runs on ARM). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PlannerSchedulerRobolectricTest {
    private lateinit var context: Context
    private lateinit var am: AlarmManager
    private val zone = ZoneId.of("Asia/Kolkata")

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        am = context.getSystemService(AlarmManager::class.java)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @After fun tearDown() = ShadowAlarmManager.setCanScheduleExactAlarms(true)

    private fun fireAlarms() = shadowOf(am).scheduledAlarms.filter { it.operation?.intentAction() == PlannerAlarmReceiver.ACTION_FIRE }

    private fun android.app.PendingIntent.intentAction(): String? = shadowOf(this).savedIntent.action

    @Test fun schedulesWithSetAlarmClock() {
        val now = ZonedDateTime.now(zone)
        val alarm = PlannerAlarm(id = 7, title = "Wake", hour = 7, minute = 0, repeatMask = AlarmMath.EVERY_DAY)
        val at = PlannerAlarmScheduler.schedule(context, alarm, now)
        assertNotNull(at)
        val fire = fireAlarms().single()
        assertNotNull("setAlarmClock must be used", fire.alarmClockInfo)
        assertEquals(at, fire.alarmClockInfo.triggerTime)
        assertEquals(at, fire.triggerAtMs)
        assertEquals(PlannerAlarmScheduler.Mode.ALARM_CLOCK, PlannerAlarmScheduler.lastMode)
        assertEquals(7L, shadowOf(fire.operation).savedIntent.getLongExtra(PlannerAlarmReceiver.EXTRA_ID, -1))
    }

    @Test fun withoutExactPermissionFallsBackWithoutCrashing() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val alarm = PlannerAlarm(id = 8, title = "", hour = 6, minute = 30, repeatMask = 0)
        val at = PlannerAlarmScheduler.schedule(context, alarm, ZonedDateTime.now(zone))
        assertNotNull(at)
        assertEquals(PlannerAlarmScheduler.Mode.INEXACT, PlannerAlarmScheduler.lastMode)
        val fire = fireAlarms().single()
        assertNull(fire.alarmClockInfo)
        assertEquals(at, fire.triggerAtMs)
    }

    @Test fun disabledAlarmIsCancelled() {
        val alarm = PlannerAlarm(id = 9, title = "", hour = 6, minute = 30)
        PlannerAlarmScheduler.schedule(context, alarm, ZonedDateTime.now(zone))
        assertEquals(1, fireAlarms().size)
        assertNull(PlannerAlarmScheduler.schedule(context, alarm.copy(enabled = false), ZonedDateTime.now(zone)))
        assertTrue(fireAlarms().isEmpty())
    }

    @Test fun snoozedOneTimeAlarmIsScheduledAtSnoozeTime() {
        val now = ZonedDateTime.now(zone)
        val until = AlarmMath.snoozeUntil(now.toInstant().toEpochMilli(), 10)
        val fired = AlarmMath.afterFire(PlannerAlarm(id = 10, title = "", hour = now.hour, minute = now.minute, repeatMask = 0), now.toInstant().toEpochMilli())
        val at = PlannerAlarmScheduler.schedule(context, fired.copy(snoozedUntil = until), now)
        assertEquals(until, at)
        assertEquals(until, fireAlarms().single().triggerAtMs)
    }

    @Test fun upcomingNotificationOfferedWithinTwoHours() {
        val now = ZonedDateTime.now(zone).withSecond(0).withNano(0)
        val soon = now.plusMinutes(90)
        val alarm = PlannerAlarm(id = 11, title = "Gym", hour = soon.hour, minute = soon.minute, repeatMask = 0)
        val at = PlannerAlarmScheduler.schedule(context, alarm, now)!!
        val nm = context.getSystemService(NotificationManager::class.java)
        val posted = shadowOf(nm).allNotifications
        val upcoming = posted.firstOrNull { it.channelId == PlannerNotifications.CH_UPCOMING }
        assertNotNull(upcoming)
        assertEquals(context.getString(com.ring.icc.R.string.notif_dismiss_now), upcoming!!.actions.single().title.toString())
        assertTrue(at > now.toInstant().toEpochMilli())
    }

    @Test fun taskReminderUsesExactAlarmAndCancels() {
        val at = System.currentTimeMillis() + 3_600_000
        TaskReminderScheduler.schedule(context, 42, at)
        val scheduled = shadowOf(am).scheduledAlarms.single { shadowOf(it.operation).savedIntent.getLongExtra(TaskReminderScheduler.EXTRA_TASK_ID, -1) == 42L }
        assertEquals(at, scheduled.triggerAtMs)
        TaskReminderScheduler.cancel(context, 42)
        assertTrue(shadowOf(am).scheduledAlarms.none { shadowOf(it.operation).savedIntent.getLongExtra(TaskReminderScheduler.EXTRA_TASK_ID, -1) == 42L })
    }

    @Test fun backupRoundTrip() {
        val data = BackupData(
            lists = listOf(TaskList(1, "My Tasks", 0), TaskList(2, "Work", 1)),
            tasks = listOf(
                PlannerTask(id = 1, title = "Parent", listId = 2, dueDate = LocalDate.of(2027, 1, 31), reminderMinutes = 540,
                    repeat = TaskRepeat(RepeatType.MONTHLY, 1, 0, 31), starred = true, position = 3, createdAt = 5),
                PlannerTask(id = 2, title = "Child", listId = 2, parentId = 1, completed = true, completedAt = 99),
            ),
            alarms = listOf(PlannerAlarm(id = 3, title = "Wake", hour = 6, minute = 45, repeatMask = 31, ringtonePath = "file:///x.mp3",
                ringtoneName = "x", vibrate = false, gradualVolume = true, snoozeMinutes = 15, silenceAfterMinutes = 5)),
        )
        val parsed = PlannerBackup.fromJson(PlannerBackup.toJson(data))
        assertEquals(data.lists, parsed.lists)
        assertEquals(data.tasks, parsed.tasks)
        assertEquals(data.alarms, parsed.alarms)
    }

    @Test(expected = IllegalArgumentException::class)
    fun backupRejectsForeignJson() {
        PlannerBackup.fromJson("""{"hello":"world"}""")
    }
}
