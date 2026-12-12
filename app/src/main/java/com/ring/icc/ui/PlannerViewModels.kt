package com.ring.icc.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ring.icc.data.PlannerAlarm
import com.ring.icc.data.PlannerDatabase
import com.ring.icc.data.PlannerTask
import com.ring.icc.data.TaskList
import com.ring.icc.planner.CompletionResult
import com.ring.icc.planner.PlannerRepository
import com.ring.icc.planner.PlannerTone
import com.ring.icc.planner.PlannerTones
import com.ring.icc.planner.TaskListView
import com.ring.icc.planner.TaskMath
import com.ring.icc.planner.TaskSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

private val synced = AtomicBoolean(false)

/** Re-arms schedules once per process (covers app updates and alarms set by older versions). */
private fun PlannerRepository.syncOnce(scope: kotlinx.coroutines.CoroutineScope) {
    if (synced.compareAndSet(false, true)) scope.launch(Dispatchers.IO) { syncSchedules() }
}

// ====================================================================== alarms

data class AlarmsUiState(
    val alarms: List<PlannerAlarm> = emptyList(),
    val tones: List<PlannerTone> = emptyList(),
    val loaded: Boolean = false,
)

sealed interface AlarmEvent {
    data class Scheduled(val at: Long) : AlarmEvent
    data class Deleted(val alarm: PlannerAlarm) : AlarmEvent
    data class Skipped(val alarm: PlannerAlarm) : AlarmEvent
}

class AlarmsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = PlannerRepository.get(app)
    private val events = Channel<AlarmEvent>(Channel.BUFFERED)
    val eventFlow: Flow<AlarmEvent> = events.receiveAsFlow()

    val state: StateFlow<AlarmsUiState> = repo.changes
        .map { AlarmsUiState(repo.db.alarms(), PlannerTones.list(getApplication()), true) }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlarmsUiState())

    init { repo.syncOnce(viewModelScope) }

    val defaultSnooze: Int get() = repo.settings.defaultSnoozeMinutes

    private fun io(block: suspend () -> Unit) { viewModelScope.launch(Dispatchers.IO) { block() } }

    /** Google Clock style: a new alarm is one-time until days are picked. */
    fun create(hour: Int, minute: Int) = io {
        val s = repo.settings
        val saved = repo.saveAlarm(
            PlannerAlarm(
                title = "", hour = hour, minute = minute, enabled = true, repeatMask = 0,
                ringtoneName = s.defaultToneName, ringtonePath = s.defaultTonePath,
                snoozeMinutes = s.defaultSnoozeMinutes,
            )
        )
        saved.nextAt?.let { events.send(AlarmEvent.Scheduled(it)) }
    }

    fun save(alarm: PlannerAlarm) = io {
        val saved = repo.saveAlarm(alarm.copy(enabled = true, snoozedUntil = null, skipUntil = null))
        saved.nextAt?.let { events.send(AlarmEvent.Scheduled(it)) }
    }

    fun setEnabled(id: Long, enabled: Boolean) = io {
        val saved = repo.setAlarmEnabled(id, enabled)
        if (enabled) saved?.nextAt?.let { events.send(AlarmEvent.Scheduled(it)) }
    }

    fun delete(id: Long) = io { repo.deleteAlarm(id)?.let { events.send(AlarmEvent.Deleted(it)) } }
    fun restore(alarm: PlannerAlarm) = io { repo.restoreAlarm(alarm) }
    fun skipNext(id: Long) = io { repo.skipNext(id)?.let { events.send(AlarmEvent.Skipped(it)) } }
    fun clearSkip(id: Long) = io { repo.clearSkip(id) }
    fun cancelSnooze(id: Long) = io { repo.cancelSnooze(id) }

    fun importTone(uri: android.net.Uri, onDone: (PlannerTone?) -> Unit) = viewModelScope.launch {
        val tone = kotlinx.coroutines.withContext(Dispatchers.IO) { PlannerTones.import(getApplication(), uri) }
        repo.notifyChanged()
        onDone(tone)
    }
}

// ====================================================================== tasks

data class TasksUiState(
    val lists: List<TaskList> = emptyList(),
    val listId: Long = PlannerDatabase.DEFAULT_LIST_ID,
    val tasks: List<PlannerTask> = emptyList(),
    val sort: TaskSort = TaskSort.DATE,
    val query: String = "",
    val view: TaskListView = TaskListView(emptyList(), emptyList(), 0),
    val today: LocalDate = LocalDate.now(),
    val loaded: Boolean = false,
) {
    val currentList: TaskList? get() = lists.firstOrNull { it.id == listId }
    fun task(id: Long?): PlannerTask? = if (id == null) null else tasks.firstOrNull { it.id == id }
    fun subtasks(id: Long): List<PlannerTask> = tasks.filter { it.parentId == id }.sortedBy { it.position }
}

sealed interface TaskEvent {
    data class Completed(val title: String, val result: CompletionResult) : TaskEvent
    data class Deleted(val tasks: List<PlannerTask>) : TaskEvent
    data class ListDeleted(val name: String) : TaskEvent
}

class TasksViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = PlannerRepository.get(app)
    private val settings = repo.settings
    private val selectedList = MutableStateFlow(settings.selectedListId)
    private val sort = MutableStateFlow(settings.taskSort)
    private val query = MutableStateFlow("")
    private val events = Channel<TaskEvent>(Channel.BUFFERED)
    val eventFlow: Flow<TaskEvent> = events.receiveAsFlow()

    private val _detailId = MutableStateFlow<Long?>(null)
    val detailId: StateFlow<Long?> = _detailId.asStateFlow()

    private data class Snapshot(val lists: List<TaskList>, val listId: Long, val tasks: List<PlannerTask>)

    private val snapshot = combine(repo.changes, selectedList) { _, id -> id }
        .map { id ->
            val lists = repo.lists()
            val valid = if (lists.any { it.id == id }) id else PlannerDatabase.DEFAULT_LIST_ID
            Snapshot(lists, valid, repo.db.tasks(valid))
        }
        .flowOn(Dispatchers.IO)

    val state: StateFlow<TasksUiState> = combine(snapshot, sort, query) { s, sort, q ->
        val today = LocalDate.now()
        TasksUiState(s.lists, s.listId, s.tasks, sort, q, TaskMath.buildView(s.tasks, sort, today, q), today, true)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TasksUiState())

    init { repo.syncOnce(viewModelScope) }

    private fun io(block: suspend () -> Unit) { viewModelScope.launch(Dispatchers.IO) { block() } }

    fun refresh() = repo.notifyChanged()
    fun selectList(id: Long) { settings.selectedListId = id; selectedList.value = id }
    fun setSort(value: TaskSort) { settings.taskSort = value; sort.value = value }
    fun setQuery(value: String) { query.value = value }
    fun openDetail(id: Long?) { _detailId.value = id }

    /** Opens a task from a notification, switching to its list first. */
    fun openTask(id: Long) = io {
        val task = repo.db.task(id) ?: return@io
        if (task.listId != selectedList.value) { settings.selectedListId = task.listId; selectedList.value = task.listId }
        _detailId.value = id
    }

    fun add(task: PlannerTask) = io { repo.saveTask(task.copy(listId = state.value.listId)) }
    fun update(task: PlannerTask) = io { repo.saveTask(task) }
    fun addSubtask(parent: PlannerTask, title: String) = io {
        repo.saveTask(PlannerTask(title = title, listId = parent.listId, parentId = parent.id))
    }

    fun setCompleted(task: PlannerTask, done: Boolean) = io {
        val result = repo.setCompleted(task.id, done) ?: return@io
        if (done) events.send(TaskEvent.Completed(task.title, result))
    }

    /** Saves pending detail edits first, then completes, in order. */
    fun saveAndSetCompleted(edited: PlannerTask?, task: PlannerTask, done: Boolean) = io {
        if (edited != null) repo.saveTask(edited)
        val result = repo.setCompleted(task.id, done) ?: return@io
        if (done) events.send(TaskEvent.Completed(task.title, result))
    }

    fun undoComplete(result: CompletionResult) = io { repo.undoCompletion(result) }

    fun toggleStar(task: PlannerTask) = update(task.copy(starred = !task.starred))

    fun delete(id: Long) = io {
        if (_detailId.value == id) _detailId.value = null
        val removed = repo.deleteTask(id)
        if (removed.isNotEmpty()) events.send(TaskEvent.Deleted(removed))
    }

    fun restore(tasks: List<PlannerTask>) = io { repo.restoreTasks(tasks) }

    fun reorder(orderedIds: List<Long>) = io { repo.reorder(orderedIds) }

    fun createList(name: String) = io {
        val id = repo.saveList(TaskList(name = name.trim()))
        settings.selectedListId = id
        selectedList.value = id
    }

    fun renameList(list: TaskList, name: String) = io { repo.saveList(list.copy(name = name.trim())) }

    fun deleteList(list: TaskList) = io {
        repo.deleteList(list.id)
        selectedList.value = PlannerDatabase.DEFAULT_LIST_ID
        events.send(TaskEvent.ListDeleted(list.name))
    }
}

// ====================================================================== profile

class ProfileViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = PlannerRepository.get(app)
    private val _snooze = MutableStateFlow(repo.settings.defaultSnoozeMinutes)
    val snooze: StateFlow<Int> = _snooze.asStateFlow()

    fun setDefaultSnooze(minutes: Int) { repo.settings.defaultSnoozeMinutes = minutes; _snooze.value = minutes }

    /** Writes the backup to [uri]; returns success on the main thread. */
    fun export(uri: android.net.Uri, onDone: (Boolean) -> Unit) = viewModelScope.launch {
        val ok = kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                val json = repo.exportJson()
                getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) }
            }.isSuccess
        }
        onDone(ok)
    }

    fun import(uri: android.net.Uri, onDone: (Int?) -> Unit) = viewModelScope.launch {
        val count = kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                val json = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                val data = repo.importJson(json)
                data.tasks.size + data.alarms.size
            }.getOrNull()
        }
        onDone(count)
    }
}

// ====================================================================== ringtone

data class TonesUiState(val tones: List<PlannerTone> = emptyList(), val selectedPath: String? = null)

class TonesViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = PlannerRepository.get(app)
    private val _state = MutableStateFlow(TonesUiState(selectedPath = repo.settings.defaultTonePath))
    val state: StateFlow<TonesUiState> = _state.asStateFlow()

    init { reload() }

    private fun reload() = viewModelScope.launch {
        val tones = kotlinx.coroutines.withContext(Dispatchers.IO) { PlannerTones.list(getApplication()) }
        _state.value = TonesUiState(tones, repo.settings.defaultTonePath)
    }

    fun select(tone: PlannerTone?) {
        repo.settings.setDefaultTone(tone?.name ?: "", tone?.path)
        reload()
    }

    fun import(uri: android.net.Uri) = viewModelScope.launch {
        val tone = kotlinx.coroutines.withContext(Dispatchers.IO) { PlannerTones.import(getApplication(), uri) }
        if (tone != null) repo.settings.setDefaultTone(tone.name, tone.path)
        reload()
    }

    fun delete(tone: PlannerTone) = viewModelScope.launch {
        kotlinx.coroutines.withContext(Dispatchers.IO) { PlannerTones.delete(tone) }
        if (repo.settings.defaultTonePath == tone.path) repo.settings.setDefaultTone("", null)
        reload()
    }
}
