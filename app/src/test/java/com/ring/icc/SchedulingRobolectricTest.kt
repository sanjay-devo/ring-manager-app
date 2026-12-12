package com.ring.icc

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import com.ring.icc.data.AppliedMode
import com.ring.icc.data.ScheduleStore
import com.ring.icc.data.RuleStore
import com.ring.icc.data.SilentRule
import com.ring.icc.schedule.AlarmScheduler
import com.ring.icc.schedule.RingerController
import com.ring.icc.schedule.ScheduleAlarmReceiver
import com.ring.icc.schedule.SystemEventReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF) // no native Conscrypt needed; keeps tests portable (e.g. ARM Linux CI)
class SchedulingRobolectricTest {
    private lateinit var context: Context
    private lateinit var audio: AudioManager
    private lateinit var nm: NotificationManager
    private lateinit var am: AlarmManager
    private lateinit var store: ScheduleStore
    private val ist = ZoneId.of("Asia/Kolkata")

    @Before fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone(ist))
        context = ApplicationProvider.getApplicationContext()
        audio = context.getSystemService(AudioManager::class.java)
        nm = context.getSystemService(NotificationManager::class.java)
        am = context.getSystemService(AlarmManager::class.java)
        store = ScheduleStore(context)
        RuleStore(context).save(emptyList())
        store.setDays(ScheduleStore.ALL_DAYS)
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        store.setSilentMinutes(10 * 60)
        store.setRingMinutes(16 * 60 + 45)
    }

    @After fun tearDown() {
        ScheduleAlarmReceiver.clock = { ZonedDateTime.now(ZoneId.systemDefault()) }
    }

    private fun at(h: Int, m: Int) = ZonedDateTime.of(2026, 12, 12, h, m, 0, 0, ist)

    @Test fun silentAndRingActuallyChangeRingerMode() {
        assertTrue(RingerController.applySilent(context))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        assertTrue(RingerController.applyRing(context))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
    }

    @Test fun withoutDndAccessNothingChangesAndErrorIsRecorded() {
        shadowOf(nm).setNotificationPolicyAccessGranted(false)
        assertFalse(RingerController.applySilent(context))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertEquals(RingerController.ERROR_NO_ACCESS, store.lastError)
    }

    @Test fun enablingSchedulesTwoExactAlarmsAtTheRightTimes() {
        store.setEnabled(true)
        AlarmScheduler.reschedule(context, at(9, 0).toInstant().toEpochMilli())
        val alarms = shadowOf(am).scheduledAlarms
        assertEquals(2, alarms.size)
        val times = alarms.map { it.triggerAtTime }.sorted()
        assertEquals(at(10, 0).toInstant().toEpochMilli(), times[0])
        assertEquals(at(16, 45).toInstant().toEpochMilli(), times[1])
        assertTrue(alarms.all { it.allowWhileIdle })
    }

    @Test fun disabledScheduleRegistersNoAlarms() {
        store.setEnabled(false)
        AlarmScheduler.reschedule(context, at(9, 0).toInstant().toEpochMilli())
        assertTrue(shadowOf(am).scheduledAlarms.isEmpty())
    }

    @Test fun alarmReceiverSilencesAndBooksNextDay() {
        store.setEnabled(true)
        // Receiver evaluates the real schedule against the device clock; pin it to each alarm time.
        ScheduleAlarmReceiver.clock = { at(10, 0) }
        ScheduleAlarmReceiver().onReceive(context, Intent(AlarmScheduler.ACTION_SILENT))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        assertEquals(AppliedMode.SILENT, store.lastApplied)
        assertEquals(2, shadowOf(am).scheduledAlarms.size)

        ScheduleAlarmReceiver.clock = { at(16, 45) }
        ScheduleAlarmReceiver().onReceive(context, Intent(AlarmScheduler.ACTION_RING))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertEquals(AppliedMode.RING, store.lastApplied)
    }

    @Test fun bootRecreatesAlarmsAndCatchesUpMissedSilent() {
        store.setEnabled(true)
        store.lastApplied = AppliedMode.RING
        // Phone was off at 10:00 and boots at 11:30: alarms are gone, Silent was missed.
        shadowOf(am).scheduledAlarms.clear()
        AlarmScheduler.syncNow(context, at(11, 30))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        assertEquals(2, shadowOf(am).scheduledAlarms.size)
    }

    @Test fun bootReceiverRestoresAlarms() {
        store.setEnabled(true)
        SystemEventReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(2, shadowOf(am).scheduledAlarms.size)
    }

    @Test fun bootDoesNotOverrideWhenAlreadyInExpectedMode() {
        store.setEnabled(true)
        store.lastApplied = AppliedMode.RING
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE // user's own choice outside the window
        AlarmScheduler.syncNow(context, at(18, 0))
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audio.ringerMode)
    }

    @Test fun withoutExactPermissionFallsBackToInexactAlarm() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(false)
        store.setEnabled(true)
        AlarmScheduler.reschedule(context, at(9, 0).toInstant().toEpochMilli())
        assertEquals(2, shadowOf(am).scheduledAlarms.size)
    }

    // ---- 1.0.5: daily window and custom rules work together; daily window has its own days ----

    private val monToSat = setOf(2, 3, 4, 5, 6, 7)

    @Test fun customRuleDoesNotCancelDailyWindow() {
        store.setEnabled(true)
        store.lastApplied = AppliedMode.SILENT
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        RuleStore(context).save(listOf(SilentRule(name = "lunch", silentMinutes = 13 * 60 + 40, ringMinutes = 14 * 60 + 10, days = monToSat)))
        // Saturday 1:19 pm is inside the daily 10:00-4:45 window, so the phone must stay Silent.
        AlarmScheduler.syncNow(context, at(13, 19))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        val alarms = shadowOf(am).scheduledAlarms
        assertEquals(1, alarms.size)
        assertEquals(at(16, 45).toInstant().toEpochMilli(), alarms.single().triggerAtTime)
    }

    @Test fun customRuleOutsideDailyWindowSilencesAndRestores() {
        store.setEnabled(true)
        store.lastApplied = AppliedMode.RING
        RuleStore(context).save(listOf(SilentRule(name = "Night", silentMinutes = 22 * 60, ringMinutes = 6 * 60, days = monToSat)))
        AlarmScheduler.syncNow(context, at(18, 0))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertEquals(at(22, 0).toInstant().toEpochMilli(), shadowOf(am).scheduledAlarms.single().triggerAtTime)
        AlarmScheduler.syncNow(context, at(23, 0))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        assertEquals(at(6, 0).plusDays(1).toInstant().toEpochMilli(), shadowOf(am).scheduledAlarms.single().triggerAtTime)
    }

    @Test fun disabledCustomRulesKeepClassicDailyAlarms() {
        store.setEnabled(true)
        RuleStore(context).save(listOf(SilentRule(name = "Off", silentMinutes = 13 * 60, ringMinutes = 14 * 60, enabled = false)))
        AlarmScheduler.reschedule(context, at(9, 0).toInstant().toEpochMilli())
        assertEquals(2, shadowOf(am).scheduledAlarms.size)
    }

    @Test fun dailyWindowSkipsUnselectedDays() {
        store.setEnabled(true)
        store.setDays(monToSat)
        store.lastApplied = AppliedMode.SILENT
        val sunday = at(11, 0).plusDays(1)
        AlarmScheduler.syncNow(context, sunday)
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        // Next change is Monday 10:00.
        assertEquals(at(10, 0).plusDays(2).toInstant().toEpochMilli(), shadowOf(am).scheduledAlarms.single().triggerAtTime)
        // Saturday is selected, so it is still silenced.
        AlarmScheduler.syncNow(context, at(11, 0))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
    }

    @Test fun dailyDaysPersistAndOldSettingsMeanEveryDay() {
        context.getSharedPreferences("ring_schedule", Context.MODE_PRIVATE).edit().remove("days").commit()
        assertEquals(ScheduleStore.ALL_DAYS, ScheduleStore(context).load().days)
        store.setDays(setOf(2, 3, 4, 5, 6))
        assertEquals(setOf(2, 3, 4, 5, 6), ScheduleStore(context).load().days)
        assertEquals(10 * 60, ScheduleStore(context).load().silentMinutes)
    }
}
