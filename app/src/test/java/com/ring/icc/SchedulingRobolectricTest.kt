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

    // ---- 1.0.6: custom rules are daily Ring exceptions over the daily Silent window ----

    private val lunch = SilentRule(name = "lunch", startMinutes = 13 * 60 + 40, endMinutes = 14 * 60 + 10)

    private fun fireAt(t: ZonedDateTime) {
        ScheduleAlarmReceiver.clock = { t }
        ScheduleAlarmReceiver().onReceive(context, Intent(AlarmScheduler.ACTION_RULE_TRANSITION))
    }

    private fun nextAlarm() = shadowOf(am).scheduledAlarms.single().triggerAtTime

    @Test fun lunchRuleRingsAt140SilentAt210RingAt445() {
        store.setEnabled(true)
        RuleStore(context).save(listOf(lunch))
        AlarmScheduler.syncNow(context, at(13, 19))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        assertEquals(at(13, 40).toInstant().toEpochMilli(), nextAlarm())

        fireAt(at(13, 40))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertEquals(at(14, 10).toInstant().toEpochMilli(), nextAlarm())

        fireAt(at(14, 10))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        assertEquals(at(16, 45).toInstant().toEpochMilli(), nextAlarm())

        fireAt(at(16, 45))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertEquals(at(10, 0).plusDays(1).toInstant().toEpochMilli(), nextAlarm())
    }

    @Test fun transitionChecksRealRingerNotOnlyLastApplied() {
        store.setEnabled(true)
        RuleStore(context).save(listOf(lunch))
        // Record says Silent, but the phone is actually ringing at 2:10 PM: it must be silenced.
        store.lastApplied = AppliedMode.SILENT
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        fireAt(at(14, 10))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        // Record says Ring, but the phone is actually silent at 4:45 PM: Ring must be restored.
        store.lastApplied = AppliedMode.RING
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        fireAt(at(16, 45))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
    }

    @Test fun overlappingRulesRingUntilLastEnds() {
        store.setEnabled(true)
        RuleStore(context).save(listOf(lunch, SilentRule(name = "meeting", startMinutes = 14 * 60, endMinutes = 14 * 60 + 30)))
        fireAt(at(13, 40))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertEquals(at(14, 30).toInstant().toEpochMilli(), nextAlarm())
        fireAt(at(14, 30))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        assertEquals(at(16, 45).toInstant().toEpochMilli(), nextAlarm())
    }

    @Test fun overnightRuleInsideOvernightDailyWindow() {
        store.setEnabled(true)
        store.setSilentMinutes(22 * 60)
        store.setRingMinutes(7 * 60)
        RuleStore(context).save(listOf(SilentRule(name = "call", startMinutes = 23 * 60 + 30, endMinutes = 30)))
        fireAt(at(22, 0))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        assertEquals(at(23, 30).toInstant().toEpochMilli(), nextAlarm())
        fireAt(at(23, 30))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertEquals(at(0, 30).plusDays(1).toInstant().toEpochMilli(), nextAlarm())
        fireAt(at(0, 30).plusDays(1))
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
        assertEquals(at(7, 0).plusDays(1).toInstant().toEpochMilli(), nextAlarm())
        fireAt(at(7, 0).plusDays(1))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
    }

    @Test fun disabledCustomRulesKeepClassicDailyAlarms() {
        store.setEnabled(true)
        RuleStore(context).save(listOf(lunch.copy(enabled = false)))
        AlarmScheduler.reschedule(context, at(9, 0).toInstant().toEpochMilli())
        assertEquals(2, shadowOf(am).scheduledAlarms.size)
    }

    @Test fun dailyWindowSkipsUnselectedDays() {
        store.setEnabled(true)
        store.setDays(setOf(2, 3, 4, 5, 6))
        store.lastApplied = AppliedMode.SILENT
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        AlarmScheduler.syncNow(context, at(11, 0)) // Saturday
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        assertEquals(at(10, 0).plusDays(2).toInstant().toEpochMilli(), nextAlarm())
    }

    @Test fun savedRulesFromOlderVersionLoadAndIgnoreDays() {
        context.getSharedPreferences("silent_rules", Context.MODE_PRIVATE).edit().putString(
            "rules_v1",
            """[{"id":"a","name":"lunch","silent":820,"ring":850,"days":[2,3],"enabled":true}]""",
        ).commit()
        val rule = RuleStore(context).all().single()
        assertEquals(820, rule.startMinutes)
        assertEquals(850, rule.endMinutes)
        store.setEnabled(true)
        AlarmScheduler.syncNow(context, at(13, 45)) // Saturday, not in old days: still a Ring exception
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
    }

    @Test fun dailyDaysPersistAndOldSettingsMeanEveryDay() {
        context.getSharedPreferences("ring_schedule", Context.MODE_PRIVATE).edit().remove("days").commit()
        assertEquals(ScheduleStore.ALL_DAYS, ScheduleStore(context).load().days)
        store.setDays(setOf(2, 3, 4, 5, 6))
        assertEquals(setOf(2, 3, 4, 5, 6), ScheduleStore(context).load().days)
    }
}
