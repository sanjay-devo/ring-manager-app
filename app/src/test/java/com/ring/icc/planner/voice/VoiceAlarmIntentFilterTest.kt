package com.ring.icc.planner.voice

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The AlarmClock intents Google Assistant sends resolve to Ring Manager's handler (no SQLite needed). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 29, 31, 34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class VoiceAlarmIntentFilterTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val actions = listOf(
        AlarmClock.ACTION_SET_ALARM, AlarmClock.ACTION_DISMISS_ALARM,
        AlarmClock.ACTION_SNOOZE_ALARM, AlarmClock.ACTION_SHOW_ALARMS,
    )

    private fun resolve(intent: Intent) = context.packageManager
        .queryIntentActivities(intent.setPackage(context.packageName), PackageManager.MATCH_DEFAULT_ONLY)

    @Test fun everyAlarmClockActionResolvesToVoiceAlarmActivity() {
        for (action in actions) {
            val plain = resolve(Intent(action))
            assertEquals(action, VoiceAlarmActivity::class.java.name, plain.single().activityInfo.name)
            val voice = resolve(Intent(action).addCategory(Intent.CATEGORY_VOICE))
            assertEquals("$action (voice)", VoiceAlarmActivity::class.java.name, voice.single().activityInfo.name)
        }
    }

    @Test fun handlerIsExportedAndProtectedBySetAlarmPermission() {
        val info = resolve(Intent(AlarmClock.ACTION_SET_ALARM)).single().activityInfo
        assertTrue(info.exported)
        assertEquals("com.android.alarm.permission.SET_ALARM", info.permission)
    }

    @Test fun missingOrInvalidTimeCreatesNothing() {
        val handler = VoiceAlarmHandler(context)
        val missing = handler.setAlarm(SetAlarmExtras(null, 30, "x", null, null, true))
        assertFalse(missing.success)
        assertTrue(missing.alarmIds.isEmpty())
        val invalid = handler.setAlarm(SetAlarmExtras(25, 0, null, null, null, true))
        assertFalse(invalid.success)
        assertTrue(invalid.alarmIds.isEmpty())
    }

    @Test fun snoozeWithNothingRingingIsRefused() {
        val r = VoiceAlarmHandler(context).snooze(5)
        assertFalse(r.success)
        assertFalse(VoiceAlarmHandler(context).snooze(0).success)
    }
}
