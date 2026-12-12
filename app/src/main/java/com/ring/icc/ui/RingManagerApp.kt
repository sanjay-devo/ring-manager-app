package com.ring.icc.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ring.icc.data.PlannerAlarm
import com.ring.icc.data.PlannerDatabase
import com.ring.icc.data.PlannerTask
import com.ring.icc.planner.PlannerAlarmScheduler
import com.ring.icc.planner.TaskReminderScheduler
import java.io.File
import java.util.Locale
import java.util.Calendar

private enum class MainTab { RING, TASKS, ALARM, PROFILE }

@Composable
fun RingManagerApp() {
    var tab by remember { mutableStateOf(MainTab.RING) }
    var showRingtonePreferences by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(30.dp)
            ) {
                Surface(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    color = Color.White,
                    shape = RoundedCornerShape(22.dp),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        PillNavigationItem(
                            selected = tab == MainTab.RING,
                            label = "Home",
                            onClick = { tab = MainTab.RING },
                            icon = { Icon(Icons.Outlined.Home, contentDescription = "Home") }
                        )
                        PillNavigationItem(
                            selected = tab == MainTab.TASKS,
                            label = "Search",
                            onClick = { tab = MainTab.TASKS },
                            icon = { Icon(Icons.Outlined.Search, contentDescription = "Search") }
                        )
                        PillNavigationItem(
                            selected = tab == MainTab.ALARM,
                            label = "Notification",
                            onClick = { tab = MainTab.ALARM },
                            icon = { Icon(Icons.Outlined.Notifications, contentDescription = "Notification") }
                        )
                        PillNavigationItem(
                            selected = tab == MainTab.PROFILE,
                            label = "Profile",
                            onClick = { tab = MainTab.PROFILE; showRingtonePreferences = false },
                            icon = { Icon(Icons.Outlined.PersonOutline, contentDescription = "Profile") }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                MainTab.RING -> RingManagerScreen()
                MainTab.TASKS -> TasksScreen()
                MainTab.ALARM -> AlarmsScreen()
                MainTab.PROFILE -> if (showRingtonePreferences) RingtonePreferencesScreen(onBack = { showRingtonePreferences = false }) else ProfileScreen(onOpenRingtone = { showRingtonePreferences = true })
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
private fun TasksScreen() {
    val context = LocalContext.current
    val db = remember { PlannerDatabase(context) }
    var tasks by remember { mutableStateOf(db.tasks()) }
    var showAdd by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var dueAt by remember { mutableStateOf<Long?>(null) }
    var reminderError by remember { mutableStateOf(false) }
    val dateTimeFormat = remember { java.text.SimpleDateFormat("EEE, d MMM · h:mm a", Locale.getDefault()) }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Tasks", style = MaterialTheme.typography.headlineMedium)
                Text("${tasks.count { !it.completed }} remaining", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = { title = ""; notes = ""; dueAt = null; reminderError = false; showAdd = true }, shape = CircleShape) { Text("Add task") }
        }
        Spacer(Modifier.height(16.dp))
        if (tasks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No tasks yet. Add your first task.") }
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(tasks, key = { it.id }) { task ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = task.completed, onCheckedChange = { checked ->
                            db.saveTask(task.copy(completed = checked))
                            if (checked) TaskReminderScheduler.cancel(context, task.id) else if (task.dueAt != null && task.dueAt > System.currentTimeMillis()) TaskReminderScheduler.schedule(context, task.id, task.dueAt)
                            tasks = db.tasks()
                        })
                        Column(Modifier.weight(1f)) {
                            Text(task.title, style = MaterialTheme.typography.titleMedium)
                            if (task.notes.isNotBlank()) Text(task.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (task.dueAt != null) {
                                Spacer(Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Alarm, contentDescription = null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(5.dp))
                                    Text("Reminder · " + dateTimeFormat.format(java.util.Date(task.dueAt)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        TextButton(onClick = { TaskReminderScheduler.cancel(context, task.id); db.deleteTask(task.id); tasks = db.tasks() }) { Text("Delete") }
                    }
                }
            }
        }
    }
    if (showAdd) AlertDialog(
        onDismissRequest = { showAdd = false },
        title = { Text("New task") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Task title") }, singleLine = true)
            OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") })
            OutlinedButton(onClick = {
                val now = Calendar.getInstance()
                val initial = (Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) })
                DatePickerDialog(context, { _, year, month, day ->
                    TimePickerDialog(context, { _, hour, minute ->
                        val selected = Calendar.getInstance().apply { set(year, month, day, hour, minute, 0); set(Calendar.MILLISECOND, 0) }
                        if (selected.timeInMillis > System.currentTimeMillis()) { dueAt = selected.timeInMillis; reminderError = false } else { dueAt = null; reminderError = true }
                    }, initial.get(Calendar.HOUR_OF_DAY), initial.get(Calendar.MINUTE), false).show()
                }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).apply { datePicker.minDate = System.currentTimeMillis() }.show()
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (dueAt == null) "Add reminder" else "Reminder · " + dateTimeFormat.format(java.util.Date(dueAt!!)))
            }
            if (reminderError) Text("Choose a future date and time.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (dueAt != null) TextButton(onClick = { dueAt = null; reminderError = false }) { Text("Remove reminder") }
        } },
        confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = {
            val taskId = db.saveTask(PlannerTask(title = title.trim(), notes = notes.trim(), dueAt = dueAt))
            if (dueAt != null) TaskReminderScheduler.schedule(context, taskId, dueAt!!)
            tasks = db.tasks(); showAdd = false
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
    )
}

@Composable
private fun AlarmsScreen() {
    val context= LocalContext.current
    val db= remember { PlannerDatabase(context) }
    var alarms by remember { mutableStateOf(db.alarms()) }
    var showAdd by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("Alarm") }
    var hour by remember { mutableIntStateOf(7) }
    var minute by remember { mutableIntStateOf(0) }
    val ringtonePrefs = remember { context.getSharedPreferences("ringtone_preferences", android.content.Context.MODE_PRIVATE) }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Alarm",style=MaterialTheme.typography.headlineMedium,modifier=Modifier.weight(1f))
            Button(onClick={title="Alarm";hour=7;minute=0;showAdd=true},shape=CircleShape){Text("Add alarm")}
        }
        Spacer(Modifier.height(16.dp))
        if(alarms.isEmpty()) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text("No alarms set")}
        else LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            items(alarms,key={it.id}) { alarm ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(String.format(Locale.getDefault(),"%02d:%02d",alarm.hour,alarm.minute),style=MaterialTheme.typography.headlineSmall)
                            Text(alarm.title,style=MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked=alarm.enabled,onCheckedChange={v->
                            val updated=alarm.copy(enabled=v);db.saveAlarm(updated)
                            if(v) PlannerAlarmScheduler.schedule(context,updated) else PlannerAlarmScheduler.cancel(context,alarm.id)
                            alarms=db.alarms()
                        })
                        TextButton(onClick={PlannerAlarmScheduler.cancel(context,alarm.id);db.deleteAlarm(alarm.id);alarms=db.alarms()}){Text("Delete")}
                    }
                }
            }
        }
    }
    if(showAdd) AlertDialog(
        onDismissRequest={showAdd=false},
        title={Text("New alarm")},
        text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(value=title,onValueChange={title=it},label={Text("Alarm name")},singleLine=true)
            Row(verticalAlignment=Alignment.CenterVertically) {
                OutlinedTextField(value=String.format(Locale.getDefault(),"%02d",hour),onValueChange={it.toIntOrNull()?.takeIf{n->n in 0..23}?.let{hour=it}},label={Text("Hour")},modifier=Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(value=String.format(Locale.getDefault(),"%02d",minute),onValueChange={it.toIntOrNull()?.takeIf{n->n in 0..59}?.let{minute=it}},label={Text("Minute")},modifier=Modifier.weight(1f))
            }

        }},
        confirmButton={TextButton(enabled=title.isNotBlank(),onClick={
            val alarm=PlannerAlarm(title=title.trim(),hour=hour,minute=minute,ringtoneName=ringtonePrefs.getString("name", "Beep Beep") ?: "Beep Beep",ringtonePath=ringtonePrefs.getString("path", null))
            val id=db.saveAlarm(alarm);PlannerAlarmScheduler.schedule(context,alarm.copy(id=id));alarms=db.alarms();showAdd=false
        }){Text("Save")}},
        dismissButton={TextButton(onClick={showAdd=false}){Text("Cancel")}}
    )
}

@Composable
private fun ProfileScreen(onOpenRingtone: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Profile", style = MaterialTheme.typography.headlineMedium)
        Text("Preferences", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(onClick = onOpenRingtone, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.MusicNote, contentDescription = null)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Ringtone", style = MaterialTheme.typography.titleMedium)
                    Text("Choose the default alarm sound", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun RingtonePreferencesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ringtone_preferences", android.content.Context.MODE_PRIVATE) }
    var ringtoneName by remember { mutableStateOf(prefs.getString("name", "Beep Beep") ?: "Beep Beep") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) runCatching {
            val extension = context.contentResolver.getType(uri)?.substringAfter("/")?.let { ".$it" } ?: ".audio"
            val target = File(context.filesDir, "default_ringtone_" + System.currentTimeMillis() + extension)
            context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            ringtoneName = target.name
            prefs.edit().putString("name", ringtoneName).putString("path", Uri.fromFile(target).toString()).apply()
        }
    }
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
            Text("Ringtone", style = MaterialTheme.typography.headlineMedium)
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Default alarm ringtone", style = MaterialTheme.typography.titleMedium)
                Text(ringtoneName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { picker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Import ringtone") }
                Text("Imported tones are copied into Ring Manager's private storage and used for new alarms.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
