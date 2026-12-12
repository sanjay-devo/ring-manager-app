package com.ring.icc.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.util.Consumer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ring.icc.R
import com.ring.icc.planner.AlarmMath
import com.ring.icc.planner.PlannerNavigation
import com.ring.icc.planner.PlannerSettings
import java.time.LocalDate
import kotlinx.coroutines.launch

private enum class MainTab { RING, TASKS, ALARM, PROFILE }

@Composable
fun RingManagerApp() {
    var tab by remember { mutableStateOf(MainTab.RING) }
    var showRingtonePreferences by remember { mutableStateOf(false) }
    var openTaskId by remember { mutableStateOf<Long?>(null) }
    val activity = LocalContext.current as? ComponentActivity
    DisposableEffect(activity) {
        PlannerNavigation.handle(activity?.intent)
        val listener = Consumer<Intent> { PlannerNavigation.handle(it) }
        activity?.addOnNewIntentListener(listener)
        onDispose { activity?.removeOnNewIntentListener(listener) }
    }
    val navRequest by PlannerNavigation.pending.collectAsStateWithLifecycle()
    LaunchedEffect(navRequest) {
        val request = navRequest ?: return@LaunchedEffect
        when (request.tab) {
            PlannerNavigation.TAB_ALARM -> tab = MainTab.ALARM
            PlannerNavigation.TAB_TASKS -> { tab = MainTab.TASKS; openTaskId = request.taskId }
        }
        PlannerNavigation.consume()
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .navigationBarsPadding(),
                color = Color.White,
                shape = RoundedCornerShape(32.dp),
                tonalElevation = 0.dp,
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    PillNavigationItem(
                        selected = tab == MainTab.RING,
                        label = "Ring",
                        onClick = { tab = MainTab.RING },
                        icon = { Icon(Icons.Outlined.Home, contentDescription = "Ring") }
                    )
                    PillNavigationItem(
                        selected = tab == MainTab.TASKS,
                        label = "Tasks",
                        onClick = { tab = MainTab.TASKS },
                        icon = { Icon(Icons.Outlined.TaskAlt, contentDescription = "Tasks") }
                    )
                    PillNavigationItem(
                        selected = tab == MainTab.ALARM,
                        label = "Alarm",
                        onClick = { tab = MainTab.ALARM },
                        icon = { Icon(Icons.Outlined.Alarm, contentDescription = "Alarm") }
                    )
                    PillNavigationItem(
                        selected = tab == MainTab.PROFILE,
                        label = "Profile",
                        onClick = { tab = MainTab.PROFILE; showRingtonePreferences = false },
                        icon = { Icon(Icons.Outlined.AccountCircle, contentDescription = "Profile") }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                MainTab.RING -> RingManagerScreen()
                MainTab.TASKS -> TasksScreen(openTaskId = openTaskId, onOpenTaskHandled = { openTaskId = null })
                MainTab.ALARM -> AlarmsScreen()
                MainTab.PROFILE -> {
                    if (showRingtonePreferences) {
                        RingtonePreferencesScreen(onBack = { showRingtonePreferences = false })
                    } else {
                        ProfileScreen(onOpenRingtone = { showRingtonePreferences = true })
                    }
                }
            }
        }
    }
}

@Composable
private fun PillNavigationItem(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val background by animateColorAsState(
        targetValue = if (selected) Color(0xFF171821) else Color.Transparent,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
        label = "navigationPillBackground"
    )
    val content by animateColorAsState(
        targetValue = if (selected) Color.White else Color(0xFF171717),
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 600f),
        label = "navigationPillContent"
    )
    val iconScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (selected) 1.06f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 650f),
        label = "navigationIconScale"
    )
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(background)
            .animateContentSize(animationSpec = spring(dampingRatio = 0.78f, stiffness = 480f))
            .clickable {
                if (!selected) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            }
            .padding(horizontal = if (selected) 22.dp else 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides content) {
            Box(Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) { icon() }
            if (selected) {
                Spacer(Modifier.width(9.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ProfileScreen(onOpenRingtone: () -> Unit, vm: ProfileViewModel = viewModel()) {
    val context = LocalContext.current
    val settings = remember { PlannerSettings(context) }
    val snooze by vm.snooze.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.export(uri) { ok ->
            scope.launch { snackbar.showSnackbar(context.getString(if (ok) R.string.backup_exported else R.string.backup_export_failed)) }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pendingImport = uri }
    val toneName = settings.defaultTonePath?.let { settings.defaultToneName.ifBlank { stringResource(R.string.tone_imported) } }
        ?: stringResource(R.string.tone_default)

    PlannerScreenFrame {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Tokens.SpaceLg),
            verticalArrangement = Arrangement.spacedBy(Tokens.SpaceSm),
        ) {
            Text(stringResource(R.string.profile_title), style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = Tokens.SpaceXl))
            PlannerSectionTitle(stringResource(R.string.profile_alarms_section))
            PlannerCard(Modifier.fillMaxWidth()) {
                PlannerSettingRow(Icons.Outlined.MusicNote, stringResource(R.string.profile_default_sound), toneName, onOpenRingtone)
                Column(Modifier.padding(horizontal = Tokens.SpaceLg, vertical = Tokens.SpaceSm)) {
                    Text(stringResource(R.string.profile_default_snooze), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.profile_default_snooze_desc), style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.inkSecondary)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Tokens.SpaceSm)) {
                        AlarmMath.SNOOZE_CHOICES.forEach { m ->
                            PlannerChip(stringResource(R.string.duration_minutes, m), snooze == m, { vm.setDefaultSnooze(m) })
                        }
                    }
                }
            }
            PlannerSectionTitle(stringResource(R.string.reliability_title))
            PlannerReliabilityCard(showWhenOk = true)
            PlannerSectionTitle(stringResource(R.string.profile_backup_section))
            PlannerCard(Modifier.fillMaxWidth()) {
                PlannerSettingRow(Icons.Outlined.FileDownload, stringResource(R.string.backup_export), stringResource(R.string.backup_export_desc), {
                    exporter.launch("ring-manager-backup-${LocalDate.now()}.json")
                })
                PlannerSettingRow(Icons.Outlined.FileUpload, stringResource(R.string.backup_import), stringResource(R.string.backup_import_desc), {
                    importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                })
            }
            Spacer(Modifier.height(112.dp))
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Tokens.SpaceLg))
    }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text(stringResource(R.string.backup_import_confirm_title)) },
            text = { Text(stringResource(R.string.backup_import_confirm_body)) },
            containerColor = MaterialTheme.colorScheme.surface,
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    vm.import(uri) { count ->
                        scope.launch {
                            snackbar.showSnackbar(
                                if (count == null) context.getString(R.string.backup_import_failed)
                                else context.getString(R.string.backup_imported, count)
                            )
                        }
                    }
                }) { Text(stringResource(R.string.backup_import_action)) }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun RingtonePreferencesScreen(onBack: () -> Unit, vm: TonesViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.import(uri)
    }
    PlannerScreenFrame {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Tokens.SpaceLg),
            verticalArrangement = Arrangement.spacedBy(Tokens.SpaceMd),
        ) {
            Row(Modifier.padding(top = Tokens.SpaceSm), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
                Text(stringResource(R.string.profile_default_sound), style = MaterialTheme.typography.titleLarge)
            }
            Text(stringResource(R.string.tone_screen_desc), style = MaterialTheme.typography.bodyMedium, color = LocalExtraColors.current.inkSecondary)
            PlannerCard(Modifier.fillMaxWidth()) {
                ToneRow(stringResource(R.string.tone_default), state.selectedPath == null, onSelect = { vm.select(null) }, onDelete = null)
                state.tones.forEach { tone ->
                    ToneRow(tone.name, state.selectedPath == tone.path, onSelect = { vm.select(tone) }, onDelete = { vm.delete(tone) })
                }
            }
            PlannerPillButton(stringResource(R.string.tone_import), { picker.launch(arrayOf("audio/*")) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Add)
            Text(stringResource(R.string.tone_import_desc), style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.inkSecondary)
            Spacer(Modifier.height(112.dp))
        }
    }
}

@Composable
private fun ToneRow(label: String, selected: Boolean, onSelect: () -> Unit, onDelete: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(start = Tokens.SpaceSm, end = Tokens.SpaceXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(Tokens.SpaceSm))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (onDelete != null) IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.tone_delete, label)) }
    }
}
