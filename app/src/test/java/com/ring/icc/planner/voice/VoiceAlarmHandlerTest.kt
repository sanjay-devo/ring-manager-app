package com.ring.icc.planner.voice

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import com.ring.icc.planner.AlarmMath
import com.ring.icc.planner.AlarmRingService
import com.ring.icc.planner.PlannerAlarmReceiver
import com.ring.icc.planner.PlannerAlarmScheduler
import com.ring.icc.planner.PlannerRepository
import com.ring.icc.planner.RingingAlarm
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowAlarmManager
import java.time.ZonedDateTime
import java.util.Calendar

/**
 * AlarmClock requests on the real Planner engine: SQLite storage + AlarmManager scheduling.
 * Needs Robolectric's native SQLite (x86 CI); it cannot run on ARM Linux.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class VoiceAlarmHandlerTest {
    private lateinit var context: Context
    private lateinit var am: AlarmManager
    private lateinit var repo: PlannerRepository
    private lateinit var handler: VoiceAlarmHandler

    @Before fun setUp() {
        PlannerRepository.resetForTests()
        AlarmRingService.setRingingForTests(null)
        context = ApplicationProvider.getApplicationContext()
        am = context.getSystemService(AlarmManager::class.java)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        repo = PlannerRepository.get(context)
        handler = VoiceAlarmHandler(context, repo)
    }

    @After fun tearDown() {
        AlarmRingService.setRingingForTests(null)
        PlannerRepository.resetForTests()
    }

    private fun set(hour: Int?, minute: Int? = 0, label: String? = null, days: List<Int>? = null) =
        handler.setAlarm(SetAlarmExtras(hour, minute, label, days, null, skipUi = true))

    private fun fireAlarms() = shadowOf(am).scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == PlannerAlarmReceiver.ACTION_FIRE }
    private fun fireFor(id: Long) = fireAlarms().filter { shadowOf(it.operation).savedIntent.getLongExtra(PlannerAlarmReceiver.EXTRA_ID, -1) == id }

    @Test fun setAlarmIsStoredAndScheduledWithAlarmClock() {
        val weekdays = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY)
        val r = set(7, 30, "Gym", weekdays)
        assertTrue(r.message, r.success)
        val alarm = repo.db.alarms().single()
        assertEquals("Gym", alarm.title)
        assertEquals(7, alarm.hour); assertEquals(30, alarm.minute)
        assertEquals(0b0011111, alarm.repeatMask)
        assertTrue(alarm.enabled)
        val expected = AlarmMath.nextTrigger(7, 30, 0b0011111, ZonedDateTime.now()).toInstant().toEpochMilli()
        val fire = fireFor(alarm.id).single()
        assertNotNull(fire.alarmClockInfo)
        assertEquals(expected, fire.alarmClockInfo.triggerTime)
        assertEquals(expected, alarm.nextAt)
    }

    @Test fun repeatedRequestDoesNotDuplicate() {
        val first = set(6, 15, "Wake")
        val second = set(6, 15, "wake")
        assertTrue(second.success)
        assertEquals(first.alarmIds, second.alarmIds)
        assertEquals(1, repo.db.alarms().size)
        assertEquals(1, fireAlarms().size)
        set(6, 15, "Other") // different label is a different alarm
        assertEquals(2, repo.db.alarms().size)
    }

    @Test fun disabledDuplicateIsSwitchedBackOn() {
        val id = set(5, 0).alarmIds.single()
        repo.setAlarmEnabled(id, false)
        assertTrue(fireFor(id).isEmpty())
        val again = set(5, 0)
        assertEquals(listOf(id), again.alarmIds)
        assertTrue(repo.db.alarm(id)!!.enabled)
        assertEquals(1, fireFor(id).size)
        assertEquals(1, repo.db.alarms().size)
    }

    @Test fun invalidOrMissingTimeCreatesNothing() {
        assertFalse(set(null).success)
        assertFalse(set(24).success)
        assertFalse(set(7, 75).success)
        assertFalse(set(7, 0, days = listOf(0)).success)
        assertTrue(repo.db.alarms().isEmpty())
        assertTrue(fireAlarms().isEmpty())
    }

    @Test fun cancelByTimeTurnsOffOnlyThatAlarm() {
        val seven = set(19, 0).alarmIds.single()
        val eight = set(20, 0).alarmIds.single()
        val r = handler.dismiss(VoiceAlarmParser.parseSearch(VoiceAlarmParser.MODE_TIME, 7, 0, true, null))
        assertTrue(r.message, r.success)
        assertFalse(repo.db.alarm(seven)!!.enabled)
        assertTrue(fireFor(seven).isEmpty())
        assertTrue(repo.db.alarm(eight)!!.enabled)
        assertEquals(1, fireFor(eight).size)
    }

    @Test fun cancelByLabelAndAll() {
        val gym = set(6, 0, "Gym").alarmIds.single()
        val work = set(8, 0, "Work").alarmIds.single()
        assertTrue(handler.dismiss(AlarmSearch.Label("gym")).success)
        assertFalse(repo.db.alarm(gym)!!.enabled)
        assertTrue(repo.db.alarm(work)!!.enabled)
        assertFalse(handler.dismiss(AlarmSearch.Label("nothing")).success)
        assertTrue(handler.dismiss(AlarmSearch.All).success)
        assertTrue(repo.db.alarms().none { it.enabled })
        assertTrue(fireAlarms().isEmpty())
        assertEquals(2, repo.db.alarms().size) // turned off, not deleted
    }

    @Test fun dismissNextSkipsOnlyTheNextOccurrence() {
        val now = ZonedDateTime.now()
        val soon = now.plusHours(1)
        val later = now.plusHours(3)
        val oneTime = set(soon.hour, soon.minute, "Soon").alarmIds.single()
        val repeating = set(later.hour, later.minute, "Later", (1..7).toList()).alarmIds.single()
        val r = handler.dismiss(AlarmSearch.Next)
        assertTrue(r.message, r.success)
        if (soon.toLocalDate() == now.toLocalDate() || later.toLocalDate() != now.toLocalDate()) {
            // "Soon" is the next one: a one-time alarm switches off; the repeating one is untouched.
            assertFalse(repo.db.alarm(oneTime)!!.enabled)
            assertTrue(repo.db.alarm(repeating)!!.enabled)
            assertEquals(1, fireFor(repeating).size)
        }
    }

    @Test fun dismissAndSnoozeGoToTheRingingAlarm() {
        val id = set(9, 0).alarmIds.single()
        val alarm = repo.db.alarm(id)!!
        AlarmRingService.setRingingForTests(RingingAlarm.from(alarm, System.currentTimeMillis()))
        val app = shadowOf(context as Application)
        app.clearStartedServices()

        val snooze = handler.snooze(5)
        assertTrue(snooze.message, snooze.success)
        val sIntent = app.nextStartedService
        assertEquals(AlarmRingService.ACTION_SNOOZE, sIntent.action)
        assertEquals(5, sIntent.getIntExtra(AlarmRingService.EXTRA_SNOOZE_MINUTES, 0))
        assertFalse(handler.snooze(90).success)

        val dismiss = handler.dismiss(AlarmSearch.Next)
        assertTrue(dismiss.message, dismiss.success)
        assertEquals(AlarmRingService.ACTION_DISMISS, app.nextStartedService.action)
    }

    @Test fun rebootRecoveryReschedulesVoiceAlarm() {
        val id = set(7, 45, days = (1..7).toList()).alarmIds.single()
        val before = fireFor(id).single().triggerAtMs
        PlannerAlarmScheduler.cancel(context, id) // what a reboot does to AlarmManager
        assertTrue(fireFor(id).isEmpty())
        repo.rescheduleAll(boot = true, timeChanged = false)
        assertEquals(before, fireFor(id).single().triggerAtMs)
        assertNotNull(fireFor(id).single().alarmClockInfo)
    }

    @Test fun activityHandlesSetAlarmIntentEndToEnd() {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, 6).putExtra(AlarmClock.EXTRA_MINUTES, 5)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Assistant").putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val activity = Robolectric.buildActivity(VoiceAlarmActivity::class.java, intent).setup().get()
        val deadline = System.currentTimeMillis() + 10_000
        while (!activity.isFinishing && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue(activity.isFinishing)
        val alarm = repo.db.alarms().single()
        assertEquals("Assistant", alarm.title)
        assertEquals(6, alarm.hour); assertEquals(5, alarm.minute)
        assertEquals(0, alarm.repeatMask)
        assertEquals(1, fireFor(alarm.id).size)
        assertEquals(android.app.Activity.RESULT_OK, shadowOf(activity).resultCode)
    }
}
