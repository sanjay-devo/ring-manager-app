package com.ring.icc.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ring.icc.R
import com.ring.icc.data.PlannerAlarm
import com.ring.icc.planner.AlarmMath
import com.ring.icc.planner.PlannerAlarmScheduler
import com.ring.icc.planner.PlannerTone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlarmsScreen(vm: AlarmsViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val is24h = plannerIs24h(context)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(30_000) } }
    var showNewPicker by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(vm) {
        vm.eventFlow.collect { event ->
            when (event) {
                is AlarmEvent.Scheduled -> scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(context.getString(R.string.alarm_set_for, plannerDurationText(context, System.currentTimeMillis(), event.at)))
                }
                is AlarmEvent.Deleted -> scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val r = snackbar.showSnackbar(context.getString(R.string.alarm_deleted), context.getString(R.string.action_undo), duration = SnackbarDuration.Long)
                    if (r == SnackbarResult.ActionPerformed) vm.restore(event.alarm)
                }
                is AlarmEvent.Skipped -> scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val r = snackbar.showSnackbar(context.getString(R.string.alarm_skipped), context.getString(R.string.action_undo))
                    if (r == SnackbarResult.ActionPerformed) vm.clearSkip(event.alarm.id)
                }
            }
        }
    }

    val zone = ZoneId.systemDefault()
    val nowZ = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), zone)
    val nextAt = state.alarms.mapNotNull { AlarmMath.effectiveNext(it, nowZ) }.minOrNull()

    PlannerScreenFrame {
        Column(Modifier.fillMaxSize().padding(horizontal = Tokens.SpaceLg)) {
            Row(Modifier.fillMaxWidth().padding(top = Tokens.SpaceXl, bottom = Tokens.SpaceSm), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.alarms_title), style = MaterialTheme.typography.displaySmall)
                    Text(
                        if (nextAt == null) stringResource(R.string.alarms_none_on)
                        else stringResource(
                            R.string.alarms_next_line,
                            plannerClockText(nextAt.hour, nextAt.minute, is24h).let { t ->
                                if (AlarmMath.dayOffset(nowZ, nextAt) > 1) nextAt.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + " " + t else t
                            },
                            plannerDurationText(context, now, nextAt.toInstant().toEpochMilli()),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalExtraColors.current.inkSecondary,
                    )
                }
                PlannerPillButton(stringResource(R.string.action_add), onClick = { showNewPicker = true }, icon = Icons.Outlined.Add)
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Tokens.SpaceSm),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                item(key = "reliability") { PlannerReliabilityCard(Modifier.padding(bottom = Tokens.SpaceSm)) }
                if (state.loaded && state.alarms.isEmpty()) {
                    item(key = "empty") {
                        PlannerEmptyState(
                            icon = Icons.Outlined.AlarmOff,
                            title = stringResource(R.string.alarms_empty_title),
                            body = stringResource(R.string.alarms_empty_body),
                            actionLabel = stringResource(R.string.alarms_add),
                            onAction = { showNewPicker = true },
                            modifier = Modifier.padding(top = Tokens.Space3xl),
                        )
                    }
                }
                items(state.alarms, key = { it.id }) { alarm ->
                    SwipeToDeleteAlarm(onDelete = { vm.delete(alarm.id) }) {
                        AlarmCard(
                            alarm = alarm, nowZ = nowZ, is24h = is24h,
                            onClick = { editingId = alarm.id },
                            onToggle = { vm.setEnabled(alarm.id, it) },
                            onSkipNext = { vm.skipNext(alarm.id) },
                            onClearSkip = { vm.clearSkip(alarm.id) },
                            onCancelSnooze = { vm.cancelSnooze(alarm.id) },
                            onDelete = { vm.delete(alarm.id) },
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Tokens.SpaceLg))
    }

    if (showNewPicker) {
        val defaultTime = ZonedDateTime.now().plusHours(1)
        PlannerTimePickerDialog(
            initialHour = defaultTime.hour, initialMinute = 0,
            title = stringResource(R.string.alarms_new_title),
            onDismiss = { showNewPicker = false },
            onConfirm = { h, m -> showNewPicker = false; vm.create(h, m) },
        )
    }

    val editing = state.alarms.firstOrNull { it.id == editingId }
    if (editingId != null && editing != null) {
        AlarmEditSheet(
            alarm = editing,
            tones = state.tones,
            is24h = is24h,
            onDismiss = { editingId = null },
            onSave = { editingId = null; vm.save(it) },
            onDelete = { editingId = null; vm.delete(editing.id) },
            onImportTone = { uri, done -> vm.importTone(uri, done) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToDeleteAlarm(onDelete: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState(confirmValueChange = {
        if (it == SwipeToDismissBoxValue.EndToStart) { onDelete(); true } else false
    })
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.error, RoundedCornerShape(Tokens.Radius2xl)).padding(horizontal = Tokens.Space2xl),
                contentAlignment = Alignment.CenterEnd,
            ) { Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.onError) }
        },
    ) { content() }
}

@Composable
private fun AlarmCard(
    alarm: PlannerAlarm,
    nowZ: ZonedDateTime,
    is24h: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onSkipNext: () -> Unit,
    onClearSkip: () -> Unit,
    onCancelSnooze: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val nowMs = nowZ.toInstant().toEpochMilli()
    val snoozed = alarm.snoozedUntil?.let { it > nowMs } == true
    val on = alarm.enabled || snoozed
    val (time, period) = plannerClockParts(alarm.hour, alarm.minute, is24h)
    val inkColor = if (on) MaterialTheme.colorScheme.onSurface else LocalExtraColors.current.inkSecondary
    val repeating = AlarmMath.isRepeating(alarm.repeatMask)
    val skipping = AlarmMath.isSkipping(alarm, nowMs)
    var menu by remember { mutableStateOf(false) }

    val statusLine = when {
        snoozed -> stringResource(R.string.alarm_snoozed_until, plannerClockText(
            ZonedDateTime.ofInstant(Instant.ofEpochMilli(alarm.snoozedUntil!!), nowZ.zone).hour,
            ZonedDateTime.ofInstant(Instant.ofEpochMilli(alarm.snoozedUntil), nowZ.zone).minute, is24h))
        alarm.enabled -> {
            val next = AlarmMath.nextTrigger(alarm.hour, alarm.minute, alarm.repeatMask, nowZ, alarm.skipUntil)
            val day = when (AlarmMath.dayOffset(nowZ, next)) {
                0L -> stringResource(R.string.date_today)
                1L -> stringResource(R.string.date_tomorrow)
                else -> next.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            }
            val base = "$day · ${plannerRepeatText(context, alarm.repeatMask)}"
            if (skipping) stringResource(R.string.alarm_next_skipped, base) else base
        }
        else -> plannerRepeatText(context, alarm.repeatMask)
    }

    PlannerCard(Modifier.fillMaxWidth(), onClick = onClick, onClickLabel = stringResource(R.string.alarm_edit)) {
        Row(Modifier.fillMaxWidth().padding(start = Tokens.SpaceLg, end = Tokens.SpaceSm, top = Tokens.SpaceMd), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (alarm.title.isNotBlank()) {
                    Text(alarm.title, style = MaterialTheme.typography.bodyMedium, color = LocalExtraColors.current.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(time, fontSize = 44.sp, fontWeight = FontWeight.Light, color = inkColor, maxLines = 1)
                    if (period != null) {
                        Spacer(Modifier.width(Tokens.SpaceXs))
                        Text(period, style = MaterialTheme.typography.titleMedium, color = inkColor, modifier = Modifier.padding(bottom = 8.dp))
                    }
                }
            }
            PlannerSwitch(
                checked = on,
                onCheckedChange = onToggle,
                description = stringResource(R.string.alarm_switch_a11y, plannerClockText(alarm.hour, alarm.minute, is24h)),
            )
        }
        Row(Modifier.fillMaxWidth().padding(start = Tokens.SpaceLg, end = Tokens.SpaceXs, bottom = Tokens.SpaceXs), verticalAlignment = Alignment.CenterVertically) {
            if (snoozed) Icon(Icons.Outlined.Snooze, null, Modifier.size(16.dp).padding(end = 2.dp), tint = LocalExtraColors.current.inkSecondary)
            Text(statusLine, style = MaterialTheme.typography.bodyMedium, color = LocalExtraColors.current.inkSecondary, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.action_more_options)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.alarm_edit)) }, onClick = { menu = false; onClick() })
                    if (snoozed) DropdownMenuItem(text = { Text(stringResource(R.string.alarm_cancel_snooze)) }, onClick = { menu = false; onCancelSnooze() })
                    if (repeating && alarm.enabled && !skipping) DropdownMenuItem(text = { Text(stringResource(R.string.alarm_skip_next)) }, onClick = { menu = false; onSkipNext() })
                    if (skipping) DropdownMenuItem(text = { Text(stringResource(R.string.alarm_undo_skip)) }, onClick = { menu = false; onClearSkip() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlarmEditSheet(
    alarm: PlannerAlarm,
    tones: List<PlannerTone>,
    is24h: Boolean,
    onDismiss: () -> Unit,
    onSave: (PlannerAlarm) -> Unit,
    onDelete: () -> Unit,
    onImportTone: (Uri, (PlannerTone?) -> Unit) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(alarm.id) { mutableStateOf(alarm) }
    var pickTime by remember { mutableStateOf(false) }
    var pickTone by remember { mutableStateOf(false) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportTone(uri) { tone -> if (tone != null) draft = draft.copy(ringtoneName = tone.name, ringtonePath = tone.path) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Tokens.Space2xl).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(Tokens.SpaceMd),
        ) {
            val (time, period) = plannerClockParts(draft.hour, draft.minute, is24h)
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = stringResource(R.string.alarm_change_time)) { pickTime = true },
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(time, fontSize = 56.sp, fontWeight = FontWeight.Light)
                if (period != null) Text(" $period", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 10.dp))
            }
            OutlinedTextField(
                value = draft.title, onValueChange = { draft = draft.copy(title = it.take(60)) },
                label = { Text(stringResource(R.string.alarm_label)) }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(Tokens.RadiusXl),
                colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = LocalExtraColors.current.border),
            )
            PlannerSectionTitle(stringResource(R.string.alarm_repeat))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Tokens.SpaceSm)) {
                PlannerChip(stringResource(R.string.repeat_once), draft.repeatMask == 0, { draft = draft.copy(repeatMask = 0) })
                PlannerChip(stringResource(R.string.repeat_every_day), draft.repeatMask == AlarmMath.EVERY_DAY, { draft = draft.copy(repeatMask = AlarmMath.EVERY_DAY) })
                PlannerChip(stringResource(R.string.repeat_weekdays), draft.repeatMask == AlarmMath.WEEKDAYS, { draft = draft.copy(repeatMask = AlarmMath.WEEKDAYS) })
            }
            PlannerDayChips(draft.repeatMask, { draft = draft.copy(repeatMask = it) })

            PlannerCard(Modifier.fillMaxWidth()) {
                PlannerSettingRow(
                    icon = Icons.Outlined.MusicNote,
                    title = stringResource(R.string.alarm_sound),
                    value = toneLabel(draft),
                    onClick = { pickTone = true },
                )
            }
            PlannerSwitchRow(stringResource(R.string.alarm_vibrate), null, draft.vibrate) { draft = draft.copy(vibrate = it) }
            PlannerSwitchRow(stringResource(R.string.alarm_gradual), stringResource(R.string.alarm_gradual_desc), draft.gradualVolume) { draft = draft.copy(gradualVolume = it) }

            PlannerSectionTitle(stringResource(R.string.alarm_snooze_length))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Tokens.SpaceSm)) {
                AlarmMath.SNOOZE_CHOICES.forEach { m ->
                    PlannerChip(stringResource(R.string.duration_minutes, m), draft.snoozeMinutes == m, { draft = draft.copy(snoozeMinutes = m) })
                }
            }
            PlannerSectionTitle(stringResource(R.string.alarm_silence_after))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Tokens.SpaceSm)) {
                AlarmMath.SILENCE_CHOICES.forEach { m ->
                    PlannerChip(stringResource(R.string.duration_minutes, m), draft.silenceAfterMinutes == m, { draft = draft.copy(silenceAfterMinutes = m) })
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = Tokens.SpaceLg), horizontalArrangement = Arrangement.spacedBy(Tokens.SpaceSm)) {
                PlannerPillButton(stringResource(R.string.action_delete), onDelete, Modifier.weight(1f), primary = false, icon = Icons.Outlined.Delete)
                PlannerPillButton(stringResource(R.string.action_save), { onSave(draft) }, Modifier.weight(1f))
            }
        }
    }

    if (pickTime) {
        PlannerTimePickerDialog(
            initialHour = draft.hour, initialMinute = draft.minute,
            title = stringResource(R.string.alarm_change_time),
            onDismiss = { pickTime = false },
            onConfirm = { h, m -> pickTime = false; draft = draft.copy(hour = h, minute = m) },
        )
    }
    if (pickTone) {
        TonePickerDialog(
            tones = tones,
            selectedPath = draft.ringtonePath,
            onDismiss = { pickTone = false },
            onSelect = { tone -> pickTone = false; draft = draft.copy(ringtoneName = tone?.name ?: "", ringtonePath = tone?.path) },
            onImport = { pickTone = false; importer.launch(arrayOf("audio/*")) },
        )
    }
}

@Composable
private fun toneLabel(alarm: PlannerAlarm): String =
    if (alarm.ringtonePath == null) stringResource(R.string.tone_default) else alarm.ringtoneName.ifBlank { stringResource(R.string.tone_imported) }

@Composable
internal fun TonePickerDialog(
    tones: List<PlannerTone>,
    selectedPath: String?,
    onDismiss: () -> Unit,
    onSelect: (PlannerTone?) -> Unit,
    onImport: () -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.alarm_sound)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ToneOption(stringResource(R.string.tone_default), selectedPath == null) { onSelect(null) }
                tones.forEach { tone -> ToneOption(tone.name, selectedPath == tone.path) { onSelect(tone) } }
                Spacer(Modifier.height(Tokens.SpaceSm))
                PlannerPillButton(stringResource(R.string.tone_import), onImport, Modifier.fillMaxWidth(), primary = false, icon = Icons.Outlined.Add)
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        containerColor = MaterialTheme.colorScheme.surface,
    )
}

@Composable
private fun ToneOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Tokens.TouchTarget).selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(Tokens.SpaceSm))
        Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ====================================================================== reliability

private data class Reliability(val notifications: Boolean, val exact: Boolean, val fullScreen: Boolean) {
    val allGood get() = notifications && exact && fullScreen
}

private fun readReliability(context: Context): Reliability {
    val nm = context.getSystemService(NotificationManager::class.java)
    val notifications = nm.areNotificationsEnabled() && (Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    val fullScreen = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
    return Reliability(notifications, PlannerAlarmScheduler.canScheduleExact(context), fullScreen)
}

private fun openSettings(context: Context, action: String, withPackageUri: Boolean) {
    val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (withPackageUri) intent.data = Uri.parse("package:" + context.packageName)
    if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** Shown only when something would stop alarms from ringing on time or on the lock screen. */
@Composable
internal fun PlannerReliabilityCard(modifier: Modifier = Modifier, showWhenOk: Boolean = false) {
    val context = LocalContext.current
    var status by remember { mutableStateOf(readReliability(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { status = readReliability(context) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        status = readReliability(context)
        if (!it) openSettings(context, Settings.ACTION_APP_NOTIFICATION_SETTINGS, false)
    }
    if (status.allGood && !showWhenOk) return
    PlannerCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(Tokens.SpaceLg)) {
            Text(stringResource(R.string.reliability_title), style = MaterialTheme.typography.titleMedium)
            if (status.allGood) {
                Text(stringResource(R.string.reliability_ok), style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.inkSecondary)
            }
            if (!status.notifications) PlannerNotice(
                stringResource(R.string.reliability_notifications_title), stringResource(R.string.reliability_notifications_body),
                stringResource(R.string.action_allow),
                {
                    if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else openSettings(context, Settings.ACTION_APP_NOTIFICATION_SETTINGS, false)
                },
            )
            if (!status.exact && Build.VERSION.SDK_INT >= 31) PlannerNotice(
                stringResource(R.string.reliability_exact_title), stringResource(R.string.reliability_exact_body),
                stringResource(R.string.action_allow),
                { openSettings(context, Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, true) },
            )
            if (!status.fullScreen && Build.VERSION.SDK_INT >= 34) PlannerNotice(
                stringResource(R.string.reliability_fullscreen_title), stringResource(R.string.reliability_fullscreen_body),
                stringResource(R.string.action_allow),
                { openSettings(context, Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, true) },
            )
        }
    }
}

