package com.ring.icc.ui

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.ring.icc.R
import com.ring.icc.data.ScheduleStore
import com.ring.icc.data.RuleStore
import com.ring.icc.data.ScheduleSettings
import com.ring.icc.data.SilentRule
import com.ring.icc.schedule.AlarmScheduler
import com.ring.icc.schedule.RingerController
import com.ring.icc.schedule.ScheduleMath
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class PickerTarget { SILENT, RING }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RingManagerScreen() {
    val context = LocalContext.current
    val store = remember { ScheduleStore(context) }
    val ruleStore = remember { RuleStore(context) }
    var rules by remember { mutableStateOf(ruleStore.all()) }
    var editingRule by remember { mutableStateOf<SilentRule?>(null) }
    var showRuleEditor by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val initial = remember { store.load() }
    var enabled by remember { mutableStateOf(initial.enabled) }
    var silentMinutes by remember { mutableIntStateOf(initial.silentMinutes) }
    var ringMinutes by remember { mutableIntStateOf(initial.ringMinutes) }
    var dailyDays by remember { mutableStateOf(initial.days) }
    var hasDnd by remember { mutableStateOf(RingerController.hasDndAccess(context)) }
    var canExact by remember { mutableStateOf(AlarmScheduler.canScheduleExact(context)) }
    var batteryUnrestricted by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    var batterySetupAttempted by rememberSaveable { mutableStateOf(false) }
    var ringerMode by remember { mutableIntStateOf(RingerController.currentRingerMode(context)) }
    var lastError by remember { mutableStateOf(store.lastError) }
    var picker by rememberSaveable { mutableStateOf<PickerTarget?>(null) }
    var showDndDialog by rememberSaveable { mutableStateOf(false) }
    var enableWhenGranted by rememberSaveable { mutableStateOf(false) }
    val autostartPrefs = remember { context.getSharedPreferences("ring_manager_ui", Context.MODE_PRIVATE) }
    var autostartHintDismissed by remember { mutableStateOf(autostartPrefs.getBoolean("autostart_hint_dismissed", false)) }
    var autostartSettingsPending by rememberSaveable { mutableStateOf(false) }

    val is24h = DateFormat.is24HourFormat(context)
    fun fmt(minutes: Int) = formatTime(minutes, is24h)
    fun say(msg: String) = scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) }

    fun refreshSystemState() {
        hasDnd = RingerController.hasDndAccess(context)
        canExact = AlarmScheduler.canScheduleExact(context)
        batteryUnrestricted = isIgnoringBatteryOptimizations(context)
        ringerMode = RingerController.currentRingerMode(context)
        lastError = store.lastError
    }

    fun turnOn() {
        store.setEnabled(true)
        enabled = true
        AlarmScheduler.syncNow(context)
        refreshSystemState()
        say(context.getString(R.string.msg_schedule_on, fmt(silentMinutes), fmt(ringMinutes)))
    }

    fun turnOff() {
        store.setEnabled(false)
        enabled = false
        AlarmScheduler.cancelAll(context)
        // If the schedule silenced the phone, give its ring back when the schedule is switched off.
        if (store.lastApplied == com.ring.icc.data.AppliedMode.SILENT && hasDnd) {
            RingerController.applyRing(context)
        }
        store.lastApplied = com.ring.icc.data.AppliedMode.NONE
        refreshSystemState()
        say(context.getString(R.string.msg_schedule_off))
    }

    // Re-check permissions every time the user returns from Settings.
    LifecycleResumeEffect(Unit) {
        refreshSystemState()
        if (autostartSettingsPending) {
            autostartPrefs.edit().putBoolean("autostart_hint_dismissed", true).apply()
            autostartHintDismissed = true
            autostartSettingsPending = false
        }
        if (enableWhenGranted && hasDnd) {
            enableWhenGranted = false
            turnOn()
        } else if (enabled) {
            AlarmScheduler.syncNow(context)
            refreshSystemState()
        }
        onPauseOrDispose { }
    }

    // Keep the "Now" status live while the screen is open.
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                ringerMode = RingerController.currentRingerMode(context)
                lastError = store.lastError
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                Snackbar(
                    snackbarData = data,
                    shape = RoundedCornerShape(Tokens.RadiusLg),
                    containerColor = Tokens.DarkSurface,
                    contentColor = Tokens.DarkInk,
                    actionColor = Tokens.DarkInk,
                )
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Tokens.SpaceLg)
                    .padding(top = Tokens.SpaceSm, bottom = Tokens.Space3xl),
                verticalArrangement = Arrangement.spacedBy(Tokens.SpaceLg),
            ) {
                StatusHeader(
                    enabled = enabled,
                    ringerMode = ringerMode,
                    summary = scheduleSummary(context, enabled, ScheduleSettings(enabled, silentMinutes, ringMinutes, dailyDays), rules, ::fmt),
                )

                // One toggle controls the whole schedule.
                AppCard {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .toggleable(
                                value = enabled,
                                role = Role.Switch,
                                onValueChange = { on ->
                                    if (on) {
                                        if (!RingerController.hasDndAccess(context)) showDndDialog = true else turnOn()
                                    } else turnOff()
                                },
                            )
                            .padding(horizontal = Tokens.SpaceLg, vertical = Tokens.SpaceMd),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.toggle_title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(if (enabled) R.string.toggle_on_desc else R.string.toggle_off_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = LocalExtraColors.current.inkSecondary,
                            )
                        }
                        Spacer(Modifier.width(Tokens.SpaceMd))
                        Switch(
                            checked = enabled,
                            onCheckedChange = null, // handled by the row for a larger touch target
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                                uncheckedThumbColor = LocalExtraColors.current.inkSecondary,
                                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                                uncheckedBorderColor = LocalExtraColors.current.inkSecondary,
                            ),
                        )
                    }
                }

                SectionLabel(stringResource(R.string.section_times))
                AppCard {
                    TimeRow(
                        icon = Icons.AutoMirrored.Outlined.VolumeOff,
                        label = stringResource(R.string.silent_start),
                        value = fmt(silentMinutes),
                        onClick = { picker = PickerTarget.SILENT },
                    )
                    HorizontalDivider(color = LocalExtraColors.current.border, thickness = 1.dp)
                    TimeRow(
                        icon = Icons.AutoMirrored.Outlined.VolumeUp,
                        label = stringResource(R.string.ring_restore),
                        value = fmt(ringMinutes),
                        onClick = { picker = PickerTarget.RING },
                    )
                    HorizontalDivider(color = LocalExtraColors.current.border, thickness = 1.dp)
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = Tokens.SpaceLg, vertical = Tokens.SpaceMd),
                        verticalArrangement = Arrangement.spacedBy(Tokens.SpaceSm),
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Repeat on", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text(daysSummary(dailyDays), style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.inkSecondary)
                        }
                        DaySelector(selected = dailyDays) { day ->
                            val next = if (day in dailyDays) dailyDays - day else dailyDays + day
                            if (next.isEmpty()) {
                                say("Keep at least one day")
                            } else {
                                store.setDays(next)
                                dailyDays = next
                                if (enabled) {
                                    AlarmScheduler.syncNow(context)
                                    refreshSystemState()
                                }
                            }
                        }
                    }
                }

                SectionLabel("Custom rules")
                AppCard {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Tokens.SpaceLg, vertical = Tokens.SpaceMd),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Your rules", style = MaterialTheme.typography.titleMedium)
                            Text(if (rules.size == 1) "1 rule · works with daily times" else "${rules.size} rules · work with daily times", style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.inkSecondary)
                        }
                        PillButton("Add rule", primary = true) {
                            editingRule = null
                            showRuleEditor = true
                        }
                    }
                    if (rules.isEmpty()) {
                        Text(
                            "Add Lunch, Meeting, Study or any custom silent window.",
                            modifier = Modifier.padding(horizontal = Tokens.SpaceLg, vertical = Tokens.SpaceSm),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalExtraColors.current.inkSecondary,
                        )
                    } else {
                        rules.forEach { rule ->
                            HorizontalDivider(color = LocalExtraColors.current.border, thickness = 1.dp)
                            RuleItem(
                                rule = rule,
                                timeText = "${fmt(rule.silentMinutes)} – ${fmt(rule.ringMinutes)}" +
                                    if (rule.silentMinutes > rule.ringMinutes) " (next day)" else "",
                                onOpen = { editingRule = rule; showRuleEditor = true },
                                onToggle = { checked ->
                                    rules = rules.map { if (it.id == rule.id) it.copy(enabled = checked) else it }
                                    ruleStore.save(rules)
                                    if (enabled) { AlarmScheduler.syncNow(context); refreshSystemState() }
                                },
                                onDelete = {
                                    rules = rules.filterNot { it.id == rule.id }
                                    ruleStore.save(rules)
                                    if (enabled) { AlarmScheduler.syncNow(context); refreshSystemState() }
                                    say("Rule deleted")
                                },
                            )
                        }
                    }
                }

                // Ask for one setting at a time; returning from Settings refreshes each state.
                if (!hasDnd) {
                    NoticeCard(
                        icon = Icons.Outlined.DoNotDisturbOn,
                        tint = LocalExtraColors.current.warning,
                        title = stringResource(R.string.dnd_needed_title),
                        body = stringResource(R.string.dnd_needed_body),
                        actionLabel = stringResource(R.string.action_allow_access),
                        primary = true,
                        onAction = { openDndSettings(context) },
                    )
                } else if (enabled && !canExact) {
                    NoticeCard(
                        icon = Icons.Outlined.Alarm,
                        tint = LocalExtraColors.current.warning,
                        title = stringResource(R.string.exact_needed_title),
                        body = stringResource(R.string.exact_needed_body),
                        actionLabel = stringResource(R.string.action_allow_alarms),
                        primary = true,
                        onAction = { openExactAlarmSettings(context) },
                    )
                } else if (enabled && !batteryUnrestricted && !batterySetupAttempted) {
                    NoticeCard(
                        icon = Icons.Outlined.PowerSettingsNew,
                        tint = LocalExtraColors.current.info,
                        title = stringResource(R.string.battery_needed_title),
                        body = stringResource(R.string.battery_needed_body),
                        actionLabel = stringResource(R.string.action_allow_battery),
                        primary = false,
                        onAction = { batterySetupAttempted = true; openBatterySettings(context) },
                    )
                } else if (enabled && needsAutostartHint() && !autostartHintDismissed) {
                    NoticeCard(
                        icon = Icons.Outlined.PowerSettingsNew,
                        tint = LocalExtraColors.current.info,
                        title = stringResource(R.string.autostart_title),
                        body = stringResource(R.string.autostart_body),
                        actionLabel = stringResource(R.string.action_app_settings),
                        primary = false,
                        onAction = { autostartSettingsPending = true; openAutostartSettings(context) },
                    )
                } else if (lastError == RingerController.ERROR_NO_ACCESS && hasDnd) {
                    store.lastError = null
                    lastError = null
                }
            }
        }
    }

    picker?.let { target ->
        val current = if (target == PickerTarget.SILENT) silentMinutes else ringMinutes
        TimePickerDialog(
            title = stringResource(if (target == PickerTarget.SILENT) R.string.silent_start else R.string.ring_restore),
            initialMinutes = current,
            is24h = is24h,
            onDismiss = { picker = null },
            onConfirm = { minutes ->
                picker = null
                val other = if (target == PickerTarget.SILENT) ringMinutes else silentMinutes
                if (minutes == other) {
                    say(context.getString(R.string.msg_same_time))
                    return@TimePickerDialog
                }
                if (target == PickerTarget.SILENT) {
                    silentMinutes = minutes; store.setSilentMinutes(minutes)
                } else {
                    ringMinutes = minutes; store.setRingMinutes(minutes)
                }
                if (enabled) {
                    AlarmScheduler.syncNow(context)
                    refreshSystemState()
                }
                say(
                    context.getString(
                        if (target == PickerTarget.SILENT) R.string.msg_silent_set else R.string.msg_ring_set,
                        fmt(minutes),
                    )
                )
            },
        )
    }

    if (showRuleEditor) {
        RuleEditorDialog(
            initial = editingRule,
            is24h = is24h,
            onDismiss = { showRuleEditor = false; editingRule = null },
            onSave = { rule ->
                rules = if (rules.any { it.id == rule.id }) rules.map { if (it.id == rule.id) rule else it } else rules + rule
                ruleStore.save(rules)
                showRuleEditor = false
                editingRule = null
                if (enabled) AlarmScheduler.syncNow(context)
                if (enabled) refreshSystemState()
                say("Rule saved")
            },
        )
    }

    if (showDndDialog) {
        AlertDialog(
            onDismissRequest = { showDndDialog = false },
            icon = { Icon(Icons.Outlined.DoNotDisturbOn, contentDescription = null) },
            title = { Text(stringResource(R.string.dnd_dialog_title)) },
            text = { Text(stringResource(R.string.dnd_dialog_body)) },
            confirmButton = {
                PillButton(stringResource(R.string.action_open_settings), primary = true) {
                    showDndDialog = false
                    enableWhenGranted = true
                    openDndSettings(context)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDndDialog = false }, modifier = Modifier.heightIn(min = Tokens.TouchTarget)) {
                    Text(stringResource(R.string.action_not_now), color = MaterialTheme.colorScheme.onSurface)
                }
            },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(Tokens.Radius2xl),
        )
    }
}


@Composable
private fun RuleEditorDialog(
    initial: SilentRule?,
    is24h: Boolean,
    onDismiss: () -> Unit,
    onSave: (SilentRule) -> Unit,
) {
    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var silent by remember(initial?.id) { mutableIntStateOf(initial?.silentMinutes ?: 13 * 60) }
    var ring by remember(initial?.id) { mutableIntStateOf(initial?.ringMinutes ?: 14 * 60) }
    var days by remember(initial?.id) { mutableStateOf(initial?.days ?: (1..7).toSet()) }
    var enabled by remember(initial?.id) { mutableStateOf(initial?.enabled ?: true) }
    var timeTarget by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add rule" else "Edit rule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Rule name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Silent start", modifier = Modifier.weight(1f))
                    TextButton(onClick = { timeTarget = 0 }) { Text(formatTime(silent, is24h)) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ring restore", modifier = Modifier.weight(1f))
                    TextButton(onClick = { timeTarget = 1 }) { Text(formatTime(ring, is24h)) }
                }
                Text("Repeat on", style = MaterialTheme.typography.labelLarge)
                DaySelector(selected = days) { day -> days = if (day in days) days - day else days + day }
                Text(daysSummary(days), style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.inkSecondary)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Rule enabled", modifier = Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                if (silent == ring) Text("Start and restore times must be different.", color = MaterialTheme.colorScheme.error)
                if (days.isEmpty()) Text("Select at least one day.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && silent != ring && days.isNotEmpty(),
                onClick = {
                    onSave(SilentRule(
                        id = initial?.id ?: java.util.UUID.randomUUID().toString(),
                        name = name.trim(), silentMinutes = silent, ringMinutes = ring,
                        days = days, enabled = enabled,
                    ))
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    timeTarget?.let { target ->
        val isRing = target == 1
        TimePickerDialog(
            title = if (isRing) "Ring restore" else "Silent start",
            initialMinutes = if (isRing) ring else silent,
            is24h = is24h,
            onDismiss = { timeTarget = null },
            onConfirm = { value -> if (isRing) ring = value else silent = value; timeTarget = null },
        )
    }
}

private fun dayLabel(calendarDay: Int): String = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    .getOrElse(calendarDay - 1) { "" }

private val DAY_ORDER = listOf(2, 3, 4, 5, 6, 7, 1) // Mon first

internal fun daysSummary(days: Set<Int>): String = when {
    days.size == 7 -> "Every day"
    days == setOf(2, 3, 4, 5, 6) -> "Weekdays"
    days == setOf(1, 7) -> "Weekends"
    days.isEmpty() -> "No days"
    else -> DAY_ORDER.filter { it in days }.joinToString(", ") { dayLabel(it) }
}

/** Seven equal-width day toggles that fit any screen width. */
@Composable
private fun DaySelector(selected: Set<Int>, onToggle: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DAY_ORDER.forEach { day ->
            val on = day in selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                    .border(1.dp, if (on) MaterialTheme.colorScheme.primary else LocalExtraColors.current.border, RoundedCornerShape(50))
                    .toggleable(value = on, role = Role.Checkbox, onValueChange = { onToggle(day) })
                    .semantics { contentDescription = dayLabel(day) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    dayLabel(day).take(2),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun RuleItem(
    rule: SilentRule,
    timeText: String,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = Tokens.SpaceLg, end = Tokens.SpaceSm, top = Tokens.SpaceMd, bottom = Tokens.SpaceXs),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(rule.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(timeText, style = MaterialTheme.typography.bodyMedium)
                Text(
                    daysSummary(rule.days),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalExtraColors.current.inkSecondary,
                )
            }
            Spacer(Modifier.width(Tokens.SpaceSm))
            Switch(
                checked = rule.enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.semantics { contentDescription = "Enable ${rule.name}" },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                    uncheckedThumbColor = LocalExtraColors.current.inkSecondary,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                    uncheckedBorderColor = LocalExtraColors.current.inkSecondary,
                ),
            )
            Spacer(Modifier.width(Tokens.SpaceSm))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onOpen) { Text("Edit") }
            TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun StatusHeader(enabled: Boolean, ringerMode: Int, summary: String) {
    val (modeIcon, modeLabel) = when (ringerMode) {
        AudioManager.RINGER_MODE_SILENT -> Icons.AutoMirrored.Outlined.VolumeOff to stringResource(R.string.mode_silent)
        AudioManager.RINGER_MODE_VIBRATE -> Icons.Outlined.Vibration to stringResource(R.string.mode_vibrate)
        else -> Icons.Outlined.NotificationsActive to stringResource(R.string.mode_ring)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = Tokens.SpaceSm)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(Tokens.SpaceMd),
    ) {
        Text(
            stringResource(if (enabled) R.string.status_on else R.string.status_off),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )
        Text(summary, style = MaterialTheme.typography.bodyLarge, color = LocalExtraColors.current.inkSecondary)
        // Chip: current phone mode, icon + text (never color alone).
        Row(
            Modifier
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .heightIn(min = 36.dp)
                .padding(horizontal = Tokens.SpaceMd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(modeIcon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(Tokens.SpaceSm))
            Text(
                stringResource(R.string.now_label, modeLabel),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = LocalExtraColors.current.inkSecondary,
        modifier = Modifier
            .padding(top = Tokens.SpaceSm, start = Tokens.SpaceXs)
            .semantics { heading() },
    )
}

@Composable
private fun AppCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(Tokens.Radius2xl),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, LocalExtraColors.current.border),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun TimeRow(icon: ImageVector, label: String, value: String, onClick: () -> Unit) {
    val change = stringResource(R.string.a11y_change_time)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClickLabel = change, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "$label, $value"
                stateDescription = value
            }
            .padding(horizontal = Tokens.SpaceLg, vertical = Tokens.SpaceMd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
        }
        Spacer(Modifier.width(Tokens.SpaceMd))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Visible,
        )
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = LocalExtraColors.current.inkSecondary,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun NoticeCard(
    icon: ImageVector,
    tint: Color,
    title: String,
    body: String,
    actionLabel: String,
    primary: Boolean,
    onAction: () -> Unit,
) {
    AppCard {
        Column(Modifier.padding(Tokens.SpaceLg), verticalArrangement = Arrangement.spacedBy(Tokens.SpaceMd)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(Tokens.SpaceMd))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    Spacer(Modifier.height(Tokens.SpaceXs))
                    Text(body, style = MaterialTheme.typography.bodyMedium, color = LocalExtraColors.current.inkSecondary)
                }
            }
            PillButton(actionLabel, primary = primary, modifier = Modifier.fillMaxWidth(), onClick = onAction)
        }
    }
}

@Composable
private fun PillButton(text: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    if (primary) {
        Button(
            onClick = onClick,
            shape = CircleShape,
            modifier = modifier.heightIn(min = Tokens.ButtonHeight),
            contentPadding = PaddingValues(horizontal = Tokens.SpaceXl),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }
    } else {
        OutlinedButton(
            onClick = onClick,
            shape = CircleShape,
            modifier = modifier.heightIn(min = Tokens.ButtonHeight),
            contentPadding = PaddingValues(horizontal = Tokens.SpaceXl),
            border = BorderStroke(1.dp, LocalExtraColors.current.border),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialog(
    title: String,
    initialMinutes: Int,
    is24h: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val state = rememberTimePickerState(initialMinutes / 60, initialMinutes % 60, is24h)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(
                    state = state,
                    colors = TimePickerDefaults.colors(
                        clockDialColor = MaterialTheme.colorScheme.surfaceVariant,
                        selectorColor = MaterialTheme.colorScheme.primary,
                        clockDialSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
                        clockDialUnselectedContentColor = MaterialTheme.colorScheme.onSurface,
                        periodSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary,
                        periodSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
                        periodSelectorUnselectedContainerColor = MaterialTheme.colorScheme.surface,
                        periodSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurface,
                        periodSelectorBorderColor = LocalExtraColors.current.border,
                        timeSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary,
                        timeSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
                        timeSelectorUnselectedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        timeSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                )
            }
        },
        confirmButton = {
            PillButton(stringResource(R.string.action_save), primary = true) {
                onConfirm(state.hour * 60 + state.minute)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Tokens.TouchTarget)) {
                Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurface)
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(Tokens.Radius2xl),
    )
}

internal fun formatTime(minutes: Int, is24h: Boolean): String {
    val pattern = if (is24h) "HH:mm" else "h:mm a"
    return LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}

private fun scheduleSummary(
    context: Context,
    enabled: Boolean,
    settings: ScheduleSettings,
    rules: List<SilentRule>,
    fmt: (Int) -> String,
): String {
    if (!enabled) return context.getString(R.string.summary_off)
    val now = ZonedDateTime.now()
    val next = AlarmScheduler.nextChange(settings, rules, now) ?: return "No silent time is set."
    val nextIsRing = AlarmScheduler.shouldBeSilent(settings, rules, now)
    val day = when (next.toLocalDate()) {
        now.toLocalDate() -> context.getString(R.string.day_today)
        now.toLocalDate().plusDays(1) -> context.getString(R.string.day_tomorrow)
        else -> "on " + next.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())
    }
    return context.getString(
        if (nextIsRing) R.string.summary_next_ring else R.string.summary_next_silent,
        fmt(next.hour * 60 + next.minute), day,
    )
}

private fun needsAutostartHint(): Boolean {
    val m = Build.MANUFACTURER.lowercase(Locale.ROOT)
    return listOf("xiaomi", "redmi", "poco", "oppo", "vivo", "realme", "oneplus", "huawei", "honor", "iqoo")
        .any { m.contains(it) }
}

private fun openDndSettings(context: Context) {
    safeStart(context, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val i = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
        if (!safeStart(context, i)) openAppSettings(context)
    }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    val power = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
    return power.isIgnoringBatteryOptimizations(context.packageName)
}

private fun openBatterySettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val request = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        )
        if (!safeStart(context, request)) {
            safeStart(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}

private fun openAutostartSettings(context: Context) {
    val manufacturer = Build.MANUFACTURER.lowercase(Locale.ROOT)
    val candidates = when {
        listOf("xiaomi", "redmi", "poco").any { manufacturer.contains(it) } -> listOf(
            "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity",
        )
        listOf("oppo", "realme").any { manufacturer.contains(it) } -> listOf(
            "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.oplus.safecenter/com.oplus.safecenter.permission.startup.StartupAppListActivity",
            "com.oplus.safecenter/com.oplus.safecenter.startupapp.StartupAppListActivity",
        )
        listOf("vivo", "iqoo").any { manufacturer.contains(it) } -> listOf(
            "com.iqoo.secure/com.iqoo.secure.safeguard.PurviewTabActivity",
            "com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        )
        listOf("huawei", "honor").any { manufacturer.contains(it) } -> listOf(
            "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager/com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
        )
        manufacturer.contains("oneplus") -> listOf(
            "com.oplus.safecenter/com.oplus.safecenter.permission.startup.StartupAppListActivity",
            "com.oneplus.security/com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
        )
        else -> emptyList()
    }

    for (component in candidates) {
        val parts = component.split("/", limit = 2)
        if (safeStart(context, Intent().setClassName(parts[0], parts[1]))) return
    }

    val securityApps = listOf(
        "com.miui.securitycenter", "com.coloros.safecenter", "com.oplus.safecenter",
        "com.iqoo.secure", "com.vivo.permissionmanager", "com.huawei.systemmanager",
    )
    for (packageName in securityApps) {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null && safeStart(context, launch)) return
    }
    safeStart(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
}

private fun openAppSettings(context: Context) {
    safeStart(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
}

private fun safeStart(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

