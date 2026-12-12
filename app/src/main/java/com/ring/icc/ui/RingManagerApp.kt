package com.ring.icc.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ring.icc.data.PlannerAlarm
import com.ring.icc.data.PlannerDatabase
import com.ring.icc.data.PlannerTask
import com.ring.icc.planner.PlannerAlarmScheduler
import com.ring.icc.planner.TaskReminderScheduler
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.Calendar

private enum class MainTab { RING, TASKS, ALARM }

@Composable
fun RingManagerApp() {
    var tab by remember { mutableStateOf(MainTab.RING) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected=tab==MainTab.RING,onClick={tab=MainTab.RING},icon={Icon(Icons.Outlined.Home,null)},label={Text("Ring")})
                NavigationBarItem(selected=tab==MainTab.TASKS,onClick={tab=MainTab.TASKS},icon={Icon(Icons.Outlined.TaskAlt,null)},label={Text("Tasks")})
                NavigationBarItem(selected=tab==MainTab.ALARM,onClick={tab=MainTab.ALARM},icon={Icon(Icons.Outlined.Alarm,null)},label={Text("Alarm")})
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when(tab) {
                MainTab.RING -> RingManagerScreen()
                MainTab.TASKS -> TasksScreen()
                MainTab.ALARM -> AlarmsScreen()
            }
        }
    }
}

@Composable
private fun TasksScreen() {
    val context= LocalContext.current
    val db= remember { PlannerDatabase(context) }
    var tasks by remember { mutableStateOf(db.tasks()) }
    var showAdd by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var dueAt by remember { mutableStateOf<Long?>(null) }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Tasks",style=MaterialTheme.typography.headlineMedium)
                Text("${tasks.count{!it.completed}} remaining",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick={title="";notes="";dueAt=null;showAdd=true},shape=CircleShape){Text("Add task")}
        }
        Spacer(Modifier.height(16.dp))
        if(tasks.isEmpty()) {
            Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { Text("No tasks yet. Add your first task.") }
        } else LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            items(tasks,key={it.id}) { task ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(checked=task.completed,onCheckedChange={checked->db.saveTask(task.copy(completed=checked));if(checked) TaskReminderScheduler.cancel(context,task.id) else if(task.dueAt!=null) TaskReminderScheduler.schedule(context,task.id,task.dueAt)})
                        Column(Modifier.weight(1f)) {
                            Text(task.title,style=MaterialTheme.typography.titleMedium)
                            if(task.notes.isNotBlank()) Text(task.notes,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick={TaskReminderScheduler.cancel(context,task.id);db.deleteTask(task.id);tasks=db.tasks()}) { Text("Delete") }
                    }
                }
            }
        }
    }
    if(showAdd) AlertDialog(
        onDismissRequest={showAdd=false},
        title={Text("New task")},
        text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(value=title,onValueChange={title=it},label={Text("Task title")},singleLine=true)
            OutlinedTextField(value=notes,onValueChange={notes=it},label={Text("Notes")})
            OutlinedButton(onClick={
                val now=Calendar.getInstance()
                DatePickerDialog(context,{_,year,month,day->
                    TimePickerDialog(context,{_,h,m->
                        val selected=Calendar.getInstance().apply { set(year,month,day,h,m,0);set(Calendar.MILLISECOND,0) }
                        dueAt=selected.timeInMillis
                    },9,0,false).show()
                },now.get(Calendar.YEAR),now.get(Calendar.MONTH),now.get(Calendar.DAY_OF_MONTH)).show()
            },modifier=Modifier.fillMaxWidth()){Text(if(dueAt==null) "Add reminder" else "Reminder set") }
        }},
        confirmButton={TextButton(enabled=title.isNotBlank(),onClick={val taskId=db.saveTask(PlannerTask(title=title.trim(),notes=notes.trim(),dueAt=dueAt));if(dueAt!=null) TaskReminderScheduler.schedule(context,taskId,dueAt!!);tasks=db.tasks();showAdd=false}){Text("Save")}},
        dismissButton={TextButton(onClick={showAdd=false}){Text("Cancel")}}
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
    var ringtoneName by remember { mutableStateOf("Beep Beep") }
    var ringtonePath by remember { mutableStateOf<String?>(null) }
    val picker= rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if(uri!=null) {
            runCatching {
                val name="ringtone_${System.currentTimeMillis()}" + (context.contentResolver.getType(uri)?.substringAfter("/")?.let { ".$it" } ?: ".audio")
                val target=File(context.filesDir,name)
                context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                ringtonePath=Uri.fromFile(target).toString()
                ringtoneName=target.name
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Alarm",style=MaterialTheme.typography.headlineMedium,modifier=Modifier.weight(1f))
            Button(onClick={title="Alarm";hour=7;minute=0;ringtoneName="Beep Beep";ringtonePath=null;showAdd=true},shape=CircleShape){Text("Add alarm")}
        }
        Spacer(Modifier.height(16.dp))
        if(alarms.isEmpty()) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text("No alarms set")}
        else LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            items(alarms,key={it.id}) { alarm ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(String.format(Locale.getDefault(),"%02d:%02d",alarm.hour,alarm.minute),style=MaterialTheme.typography.headlineSmall)
                            Text("${alarm.title} · ${alarm.ringtoneName}",style=MaterialTheme.typography.bodySmall)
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
            Text("Ringtone: $ringtoneName")
            OutlinedButton(onClick={picker.launch(arrayOf("audio/*"))},modifier=Modifier.fillMaxWidth()){Text("Import ringtone")}
            Text("Imported tones are copied into Ring Manager's private storage.",style=MaterialTheme.typography.bodySmall)
        }},
        confirmButton={TextButton(enabled=title.isNotBlank(),onClick={
            val alarm=PlannerAlarm(title=title.trim(),hour=hour,minute=minute,ringtoneName=ringtoneName,ringtonePath=ringtonePath)
            val id=db.saveAlarm(alarm);PlannerAlarmScheduler.schedule(context,alarm.copy(id=id));alarms=db.alarms();showAdd=false
        }){Text("Save")}},
        dismissButton={TextButton(onClick={showAdd=false}){Text("Cancel")}}
    )
}
