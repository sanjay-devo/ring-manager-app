package com.ring.icc.planner

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ring.icc.R
import com.ring.icc.ui.LocalExtraColors
import com.ring.icc.ui.PlannerPillButton
import com.ring.icc.ui.RingManagerTheme
import com.ring.icc.ui.Tokens
import kotlinx.coroutines.delay

/** Full-screen ringing alarm, shown over the lock screen via the notification's full-screen intent. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        val info = RingingAlarm.from(intent)
        if (info == null) { finish(); return }
        // Fallback path: the service could not start from the background, start it now that we are visible.
        val startedService = intent.getBooleanExtra(EXTRA_START_SERVICE, false) && AlarmRingService.ringing.value?.id != info.id
        if (startedService) {
            runCatching {
                ContextCompat.startForegroundService(this,
                    info.toIntent(Intent(this, AlarmRingService::class.java).setAction(AlarmRingService.ACTION_START)))
            }
        }
        setContent {
            RingManagerTheme(dark = true) {
                val ringing by AlarmRingService.ringing.collectAsStateWithLifecycle()
                var seenRinging by remember { mutableStateOf(false) }
                LaunchedEffect(ringing) {
                    if (ringing?.id == info.id) seenRinging = true
                    else if (seenRinging || !startedService) finish()
                    else { delay(5_000); if (AlarmRingService.ringing.value?.id != info.id) finish() }
                }
                AlarmRingingContent(
                    info = info,
                    onSnooze = { send(info.id, AlarmRingService.ACTION_SNOOZE, AlarmActionReceiver.ACTION_SNOOZE) },
                    onDismiss = { send(info.id, AlarmRingService.ACTION_DISMISS, AlarmActionReceiver.ACTION_DISMISS) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Another alarm started ringing while this screen was up: show that one.
        setIntent(intent)
        recreate()
    }

    private fun send(id: Long, serviceAction: String, receiverAction: String) {
        if (!AlarmRingService.sendIfRinging(this, id, serviceAction)) {
            sendBroadcast(AlarmActionReceiver.intent(this, receiverAction, id))
        }
        finish()
    }

    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    companion object {
        const val EXTRA_START_SERVICE = "start_service"
    }
}

@Composable
private fun AlarmRingingContent(info: RingingAlarm, onSnooze: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(Tokens.Space2xl), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Tokens.SpaceLg),
            ) {
                Icon(Icons.Outlined.Alarm, contentDescription = null, modifier = Modifier.size(40.dp))
                Text(
                    PlannerNotifications.timeText(context, now),
                    fontSize = 72.sp, fontWeight = FontWeight.Light, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    info.label.ifBlank { stringResource(R.string.alarm_default_label) },
                    style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(R.string.alarm_snooze_for, info.snoozeMinutes),
                    style = MaterialTheme.typography.bodyMedium, color = LocalExtraColors.current.inkSecondary,
                )
                Spacer(Modifier.height(Tokens.Space3xl))
                PlannerPillButton(
                    text = stringResource(R.string.alarm_snooze), primary = false, onClick = onSnooze,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                )
                PlannerPillButton(
                    text = stringResource(R.string.alarm_dismiss), primary = true, onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                )
            }
        }
    }
}
