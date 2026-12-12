package com.ring.icc.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ring.icc.R
import com.ring.icc.data.PlannerDatabase
import com.ring.icc.data.PlannerTask
import com.ring.icc.data.RepeatType
import com.ring.icc.data.TaskList
import com.ring.icc.data.TaskRepeat
import com.ring.icc.planner.AlarmMath
import com.ring.icc.planner.TaskMath
import com.ring.icc.planner.TaskRow
import com.ring.icc.planner.TaskSection
import com.ring.icc.planner.TaskSort
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

@Composable
internal fun TasksScreen(
    openTaskId: Long? = null,
    onOpenTaskHandled: () -> Unit = {},
    vm: TasksViewModel = viewModel(),
) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val detailId by vm.detailId.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    LaunchedEffect(openTaskId) { if (openTaskId != null) { vm.openTask(openTaskId); onOpenTaskHandled() } }
    LaunchedEffect(vm) {
        vm.eventFlow.collect { event ->
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                when (event) {
                    is TaskEvent.Completed -> {
                        val r = snackbar.showSnackbar(context.getString(R.string.task_completed), context.getString(R.string.action_undo), duration = SnackbarDuration.Long)
                        if (r == SnackbarResult.ActionPerformed) vm.undoComplete(event.result)
                    }
                    is TaskEvent.Deleted -> {
                        val r = snackbar.showSnackbar(context.getString(R.string.task_deleted), context.getString(R.string.action_undo), duration = SnackbarDuration.Long)
                        if (r == SnackbarResult.ActionPerformed) vm.restore(event.tasks)
                    }
                    is TaskEvent.ListDeleted -> snackbar.showSnackbar(context.getString(R.string.list_deleted, event.name))
                }
            }
        }
    }

    PlannerScreenFrame {
        val detail = state.task(detailId)
        if (detailId != null && detail != null) {
            TaskDetailScreen(
                task = detail,
                subtasks = state.subtasks(detail.id),
                lists = state.lists,
                today = state.today,
                onBack = { edited -> if (edited != null) vm.update(edited); vm.openDetail(detail.parentId) },
                onDelete = { vm.delete(detail.id); vm.openDetail(detail.parentId) },
                onToggleComplete = { edited -> vm.saveAndSetCompleted(edited, detail, !detail.completed); vm.openDetail(detail.parentId) },
                onAddSubtask = { vm.addSubtask(detail, it) },
                onToggleSubtask = { vm.setCompleted(it, !it.completed) },
                onOpenSubtask = { vm.openDetail(it.id) },
            )
        } else {
            TaskListContent(state, vm)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Tokens.SpaceLg))
    }
}

@Composable
private fun TaskListContent(state: TasksUiState, vm: TasksViewModel) {
    val context = LocalContext.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var listMenu by remember { mutableStateOf(false) }
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var newList by rememberSaveable { mutableStateOf(false) }
    var renameList by remember { mutableStateOf<TaskList?>(null) }
    var deleteList by remember { mutableStateOf<TaskList?>(null) }
    var completedOpen by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = searching) { searching = false; vm.setQuery("") }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = Tokens.SpaceLg)) {
            Row(Modifier.fillMaxWidth().padding(top = Tokens.SpaceXl), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.tasks_title), style = MaterialTheme.typography.displaySmall)
                    Text(
                        pluralStringResource(R.plurals.tasks_remaining, state.view.activeCount, state.view.activeCount),
                        style = MaterialTheme.typography.bodyMedium, color = LocalExtraColors.current.inkSecondary,
                    )
                }
                IconButton(onClick = { searching = !searching; if (!searching) vm.setQuery("") }) {
                    Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.tasks_search))
                }
                Box {
                    IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = stringResource(R.string.tasks_sort)) }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        listOf(TaskSort.MY_ORDER to R.string.sort_my_order, TaskSort.DATE to R.string.sort_date, TaskSort.STARRED to R.string.sort_starred).forEach { (sort, label) ->
                            DropdownMenuItem(
                                text = { Text(stringResource(label)) },
                                trailingIcon = { if (state.sort == sort) Icon(Icons.Outlined.CheckCircle, contentDescription = stringResource(R.string.a11y_selected)) },
                                onClick = { sortMenu = false; vm.setSort(sort) },
                            )
                        }
                    }
                }
                Box {
                    IconButton(onClick = { listMenu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.action_more_options)) }
                    DropdownMenu(expanded = listMenu, onDismissRequest = { listMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.list_new)) }, onClick = { listMenu = false; newList = true })
                        state.currentList?.let { list ->
                            DropdownMenuItem(text = { Text(stringResource(R.string.list_rename)) }, onClick = { listMenu = false; renameList = list })
                            if (list.id != PlannerDatabase.DEFAULT_LIST_ID) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.list_delete)) }, onClick = { listMenu = false; deleteList = list })
                            }
                        }
                    }
                }
            }
            if (searching) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                OutlinedTextField(
                    value = state.query, onValueChange = vm::setQuery,
                    modifier = Modifier.fillMaxWidth().padding(top = Tokens.SpaceSm).focusRequester(focus),
                    placeholder = { Text(stringResource(R.string.tasks_search_hint)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        IconButton(onClick = { vm.setQuery(""); searching = false }) { Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.tasks_search_close)) }
                    },
                    singleLine = true, shape = RoundedCornerShape(Tokens.Radius2xl),
                    colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = LocalExtraColors.current.border),
                )
            }
            LazyRow(
                Modifier.fillMaxWidth().padding(vertical = Tokens.SpaceSm),
                horizontalArrangement = Arrangement.spacedBy(Tokens.SpaceSm),
            ) {
                items(state.lists, key = { it.id }) { list ->
                    PlannerChip(list.name, list.id == state.listId, { vm.selectList(list.id) })
                }
                item(key = "new") { PlannerChip(stringResource(R.string.list_new), false, { newList = true }, icon = Icons.Outlined.Add) }
            }
            TaskLazyList(state, vm, completedOpen, { completedOpen = !completedOpen }, onAdd = { showAdd = true })
        }
        PlannerPillButton(
            stringResource(R.string.tasks_add), onClick = { showAdd = true }, icon = Icons.Outlined.Add,
            modifier = Modifier.align(Alignment.BottomEnd).padding(Tokens.SpaceLg),
        )
    }

    if (showAdd) QuickAddSheet(onDismiss = { showAdd = false }, onSave = { vm.add(it) })
    if (newList) ListNameDialog(stringResource(R.string.list_new), "", { newList = false }) { newList = false; vm.createList(it) }
    renameList?.let { list -> ListNameDialog(stringResource(R.string.list_rename), list.name, { renameList = null }) { renameList = null; vm.renameList(list, it) } }
    deleteList?.let { list ->
        AlertDialog(
            onDismissRequest = { deleteList = null },
            title = { Text(stringResource(R.string.list_delete_title, list.name)) },
            text = { Text(stringResource(R.string.list_delete_body)) },
            confirmButton = { TextButton(onClick = { deleteList = null; vm.deleteList(list) }) { Text(stringResource(R.string.action_delete)) } },
            dismissButton = { TextButton(onClick = { deleteList = null }) { Text(stringResource(R.string.action_cancel)) } },
            containerColor = MaterialTheme.colorScheme.surface,
        )
    }
}

private data class TaskGroup(val parent: TaskRow.Item, val children: List<TaskRow.Item>)

@Composable
private fun TaskLazyList(
    state: TasksUiState,
    vm: TasksViewModel,
    completedOpen: Boolean,
    toggleCompleted: () -> Unit,
    onAdd: () -> Unit,
) {
    val view = state.view
    val dragEnabled = state.sort == TaskSort.MY_ORDER && state.query.isBlank()
    val groups = remember(view) {
        if (!dragEnabled) emptyList() else buildList {
            var current: TaskRow.Item? = null
            val kids = mutableListOf<TaskRow.Item>()
            view.active.filterIsInstance<TaskRow.Item>().forEach { item ->
                if (!item.isSubtask) { current?.let { add(TaskGroup(it, kids.toList())) }; current = item; kids.clear() } else kids += item
            }
            current?.let { add(TaskGroup(it, kids.toList())) }
        }
    }
    var dragOrder by remember { mutableStateOf<List<Long>?>(null) }
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(groups) { if (draggingId == null) dragOrder = null }
    val currentGroups by rememberUpdatedState(groups)
    val stepPx = with(LocalDensity.current) { 76.dp.toPx() }

    fun move(id: Long, delta: Int): Boolean {
        val order = (dragOrder ?: currentGroups.map { it.parent.task.id }).toMutableList()
        val from = order.indexOf(id)
        val to = from + delta
        if (from < 0 || to !in order.indices) return false
        order.add(to, order.removeAt(from))
        dragOrder = order
        return true
    }

    val orderedRows: List<TaskRow> = if (dragEnabled) {
        val byId = groups.associateBy { it.parent.task.id }
        (dragOrder?.mapNotNull { byId[it] } ?: groups).flatMap { listOf(it.parent) + it.children }
    } else view.active

    if (state.loaded && view.active.isEmpty() && view.completed.isEmpty()) {
        PlannerEmptyState(
            icon = Icons.Outlined.TaskAlt,
            title = stringResource(if (state.query.isBlank()) R.string.tasks_empty_title else R.string.tasks_search_empty),
            body = stringResource(if (state.query.isBlank()) R.string.tasks_empty_body else R.string.tasks_search_empty_body),
            actionLabel = if (state.query.isBlank()) stringResource(R.string.tasks_add) else null,
            onAction = if (state.query.isBlank()) onAdd else null,
            modifier = Modifier.padding(top = Tokens.Space3xl),
        )
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(Tokens.SpaceSm),
        contentPadding = PaddingValues(bottom = 112.dp),
    ) {
        if (view.active.isEmpty() && state.query.isBlank()) {
            item(key = "all_done") {
                Text(stringResource(R.string.tasks_all_done), style = MaterialTheme.typography.bodyMedium, color = LocalExtraColors.current.inkSecondary, modifier = Modifier.padding(vertical = Tokens.SpaceLg))
            }
        }
        items(orderedRows, key = { it.key }) { row ->
            when (row) {
                is TaskRow.Header -> SectionHeader(row.section)
                is TaskRow.Item -> {
                    val isDragging = draggingId == row.task.id
                    val handle: (@Composable () -> Unit)? = if (dragEnabled && !row.isSubtask) {
                        {
                            val moveUp = stringResource(R.string.task_move_up)
                            val moveDown = stringResource(R.string.task_move_down)
                            val reorderLabel = stringResource(R.string.task_reorder)
                            Box(
                                Modifier
                                    .size(Tokens.TouchTarget)
                                    .semantics {
                                        contentDescription = reorderLabel
                                        customActions = listOf(
                                            CustomAccessibilityAction(moveUp) { move(row.task.id, -1).also { if (it) vm.reorder(dragOrder!!) } },
                                            CustomAccessibilityAction(moveDown) { move(row.task.id, 1).also { if (it) vm.reorder(dragOrder!!) } },
                                        )
                                    }
                                    .pointerInput(row.task.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { draggingId = row.task.id; dragOffset = 0f; dragOrder = currentGroups.map { it.parent.task.id } },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragOffset += amount.y
                                                if (dragOffset > stepPx && move(row.task.id, 1)) dragOffset -= stepPx
                                                else if (dragOffset < -stepPx && move(row.task.id, -1)) dragOffset += stepPx
                                            },
                                            onDragEnd = { dragOrder?.let { vm.reorder(it) }; draggingId = null; dragOffset = 0f },
                                            onDragCancel = { draggingId = null; dragOffset = 0f; dragOrder = null },
                                        )
                                    },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Outlined.DragHandle, contentDescription = null, tint = LocalExtraColors.current.inkSecondary) }
                        }
                    } else null
                    SwipeableTaskRow(
                        item = row, today = state.today, dragHandle = handle,
                        modifier = if (isDragging) Modifier.zIndex(1f).graphicsLayer { translationY = dragOffset; shadowElevation = 12f } else Modifier,
                        onToggle = { vm.setCompleted(row.task, !row.task.completed) },
                        onOpen = { vm.openDetail(row.task.id) },
                        onStar = { vm.toggleStar(row.task) },
                        onDelete = { vm.delete(row.task.id) },
                    )
                }
            }
        }
        if (view.completed.isNotEmpty()) {
            item(key = "completed_header") {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Tokens.TouchTarget).clickable(role = Role.Button, onClick = toggleCompleted).padding(horizontal = Tokens.SpaceXs).semantics { heading() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.tasks_completed_count, view.completed.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Icon(
                        if (completedOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = stringResource(if (completedOpen) R.string.a11y_collapse else R.string.a11y_expand),
                    )
                }
            }
            if (completedOpen) {
                items(view.completed, key = { it.key }) { row ->
                    SwipeableTaskRow(
                        item = row, today = state.today, dragHandle = null,
                        onToggle = { vm.setCompleted(row.task, false) },
                        onOpen = { vm.openDetail(row.task.id) },
                        onStar = { vm.toggleStar(row.task) },
                        onDelete = { vm.delete(row.task.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(section: TaskSection) {
    val label = when (section) {
        TaskSection.OVERDUE -> R.string.section_overdue
        TaskSection.TODAY -> R.string.section_today
        TaskSection.TOMORROW -> R.string.section_tomorrow
        TaskSection.LATER -> R.string.section_later
        TaskSection.NO_DATE -> R.string.section_no_date
    }
    PlannerSectionTitle(
        stringResource(label),
        modifier = Modifier.semantics { heading() },
        color = if (section == TaskSection.OVERDUE) MaterialTheme.colorScheme.error else LocalExtraColors.current.inkSecondary,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableTaskRow(
    item: TaskRow.Item,
    today: LocalDate,
    dragHandle: (@Composable () -> Unit)?,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onStar: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val toggle by rememberUpdatedState(onToggle)
    val delete by rememberUpdatedState(onDelete)
    // Always snap back: the row moves (completed section) or disappears once the data changes.
    val swipe = rememberSwipeToDismissBoxState(confirmValueChange = {
        when (it) {
            SwipeToDismissBoxValue.StartToEnd -> toggle()
            SwipeToDismissBoxValue.EndToStart -> delete()
            SwipeToDismissBoxValue.Settled -> Unit
        }
        false
    })
    SwipeToDismissBox(
        state = swipe,
        modifier = modifier.padding(start = if (item.isSubtask) 32.dp else 0.dp),
        backgroundContent = {
            val toEnd = swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Box(
                Modifier.fillMaxSize().background(
                    if (toEnd) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    RoundedCornerShape(Tokens.Radius2xl),
                ).padding(horizontal = Tokens.Space2xl),
                contentAlignment = if (toEnd) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                if (toEnd) Icon(Icons.Outlined.CheckCircle, stringResource(if (item.task.completed) R.string.task_mark_incomplete_short else R.string.task_mark_complete_short), tint = MaterialTheme.colorScheme.onPrimary)
                else Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.onError)
            }
        },
    ) {
        TaskRowCard(item, today, dragHandle, onToggle, onOpen, onStar)
    }
}

@Composable
private fun TaskRowCard(
    item: TaskRow.Item,
    today: LocalDate,
    dragHandle: (@Composable () -> Unit)?,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onStar: () -> Unit,
) {
    val context = LocalContext.current
    val task = item.task
    val muted = LocalExtraColors.current.inkSecondary
    PlannerCard(Modifier.fillMaxWidth(), onClick = onOpen, onClickLabel = stringResource(R.string.task_open)) {
        Row(Modifier.fillMaxWidth().padding(end = Tokens.SpaceXs), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggle) {
                Icon(
                    if (task.completed) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = stringResource(if (task.completed) R.string.task_mark_incomplete else R.string.task_mark_complete, task.title),
                    tint = if (task.completed) MaterialTheme.colorScheme.primary else muted,
                )
            }
            Column(Modifier.weight(1f).padding(vertical = Tokens.SpaceMd)) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                    color = if (task.completed) muted else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (task.notes.isNotBlank()) {
                    Text(task.notes, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (task.dueDate != null && !task.completed) {
                    val overdue = TaskMath.section(task.dueDate, today) == TaskSection.OVERDUE
                    val color = if (overdue) MaterialTheme.colorScheme.error else muted
                    Row(Modifier.padding(top = Tokens.SpaceXs), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Event, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(Tokens.SpaceXs))
                        Text(taskWhenText(context, task, today), style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (task.repeat.isRepeating) {
                            Spacer(Modifier.width(Tokens.SpaceXs))
                            Icon(Icons.Outlined.Repeat, contentDescription = stringResource(R.string.task_repeats), tint = color, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
            if (!item.isSubtask) {
                IconButton(onClick = onStar) {
                    Icon(
                        if (task.starred) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                        contentDescription = stringResource(if (task.starred) R.string.task_unstar else R.string.task_star),
                        tint = if (task.starred) MaterialTheme.colorScheme.onSurface else muted,
                    )
                }
            }
            dragHandle?.invoke()
        }
    }
}

private fun taskWhenText(context: Context, task: PlannerTask, today: LocalDate): String {
    val date = task.dueDate ?: return ""
    val d = plannerDateText(context, date, today)
    val m = task.reminderMinutes ?: return d
    return d + ", " + plannerClockText(m / 60, m % 60, plannerIs24h(context))
}

private fun repeatSummary(context: Context, r: TaskRepeat): String = when (r.type) {
    RepeatType.NONE -> context.getString(R.string.task_repeat_none)
    RepeatType.DAILY -> if (r.interval <= 1) context.getString(R.string.task_repeat_daily)
        else context.resources.getQuantityString(R.plurals.task_repeat_every_days, r.interval, r.interval)
    RepeatType.CUSTOM -> context.resources.getQuantityString(R.plurals.task_repeat_every_days, r.interval, r.interval)
    RepeatType.WEEKLY -> if (r.weekDays and AlarmMath.EVERY_DAY == 0) context.getString(R.string.task_repeat_weekly)
        else context.getString(R.string.task_repeat_weekly_on, plannerRepeatText(context, r.weekDays))
    RepeatType.MONTHLY -> context.getString(R.string.task_repeat_monthly_on, r.monthDay.takeIf { it in 1..31 } ?: 1)
}

// ====================================================================== quick add

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickAddSheet(onDismiss: () -> Unit, onSave: (PlannerTask) -> Unit) {
    val context = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var showNotes by rememberSaveable { mutableStateOf(false) }
    var date by remember { mutableStateOf<LocalDate?>(null) }
    var minutes by remember { mutableStateOf<Int?>(null) }
    var starred by rememberSaveable { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun save() {
        if (title.isBlank()) return
        onSave(PlannerTask(title = title.trim(), notes = notes.trim(), dueDate = date, reminderMinutes = minutes, starred = starred))
        onDismiss()
    }
    val fieldColors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Tokens.SpaceLg).navigationBarsPadding().imePadding()) {
            TextField(
                value = title, onValueChange = { title = it.replace("\n", "") },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = { Text(stringResource(R.string.task_new_hint)) },
                singleLine = true, colors = fieldColors, textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
            )
            if (showNotes) {
                TextField(
                    value = notes, onValueChange = { notes = it }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.task_details_hint)) }, colors = fieldColors,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
            if (date != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.SpaceSm)) {
                    PlannerChip(plannerDateText(context, date!!), true, { showPlannerDatePicker(context, date!!) { date = it } }, icon = Icons.Outlined.Event)
                    PlannerChip(
                        minutes?.let { plannerClockText(it / 60, it % 60, plannerIs24h(context)) } ?: stringResource(R.string.task_add_time),
                        minutes != null, { pickTime = true }, icon = Icons.Outlined.Schedule,
                    )
                    IconButton(onClick = { date = null; minutes = null }) { Icon(Icons.Outlined.Close, stringResource(R.string.task_clear_date)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = Tokens.SpaceSm), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showNotes = !showNotes }) { Icon(Icons.AutoMirrored.Outlined.Notes, stringResource(R.string.task_add_details)) }
                IconButton(onClick = { showPlannerDatePicker(context, date ?: LocalDate.now()) { date = it } }) { Icon(Icons.Outlined.Event, stringResource(R.string.task_set_date)) }
                IconButton(onClick = { starred = !starred }) {
                    Icon(if (starred) Icons.Outlined.Star else Icons.Outlined.StarBorder, stringResource(if (starred) R.string.task_unstar else R.string.task_star))
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { save() }, enabled = title.isNotBlank()) { Text(stringResource(R.string.action_save), style = MaterialTheme.typography.labelLarge) }
            }
        }
    }
    if (pickTime) {
        val now = LocalTime.now().plusHours(1)
        PlannerTimePickerDialog(
            initialHour = minutes?.div(60) ?: now.hour, initialMinute = minutes?.rem(60) ?: 0,
            title = stringResource(R.string.task_set_time),
            onDismiss = { pickTime = false },
            onConfirm = { h, m -> pickTime = false; minutes = h * 60 + m },
        )
    }
}

// ====================================================================== detail

@Composable
private fun TaskDetailScreen(
    task: PlannerTask,
    subtasks: List<PlannerTask>,
    lists: List<TaskList>,
    today: LocalDate,
    onBack: (PlannerTask?) -> Unit,
    onDelete: () -> Unit,
    onToggleComplete: (PlannerTask?) -> Unit,
    onAddSubtask: (String) -> Unit,
    onToggleSubtask: (PlannerTask) -> Unit,
    onOpenSubtask: (PlannerTask) -> Unit,
) {
    val context = LocalContext.current
    var draft by remember(task.id) { mutableStateOf(task) }
    var pickTime by remember { mutableStateOf(false) }
    var pickRepeat by remember { mutableStateOf(false) }
    var listMenu by remember { mutableStateOf(false) }
    var newSubtask by rememberSaveable(task.id) { mutableStateOf("") }
    val isSubtask = task.parentId != null

    fun edited(): PlannerTask? {
        val d = draft.copy(title = draft.title.trim().ifBlank { task.title }, completed = task.completed, completedAt = task.completedAt)
        return if (d != task) d else null
    }
    BackHandler { onBack(edited()) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Tokens.SpaceLg).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(top = Tokens.SpaceSm), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onBack(edited()) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back)) }
            Spacer(Modifier.weight(1f))
            if (!isSubtask) IconButton(onClick = { draft = draft.copy(starred = !draft.starred) }) {
                Icon(if (draft.starred) Icons.Outlined.Star else Icons.Outlined.StarBorder, stringResource(if (draft.starred) R.string.task_unstar else R.string.task_star))
            }
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, stringResource(R.string.task_delete)) }
        }
        if (!isSubtask) {
            Box {
                PlannerChip(lists.firstOrNull { it.id == draft.listId }?.name ?: "", false, { listMenu = true }, icon = Icons.Outlined.ExpandMore)
                DropdownMenu(expanded = listMenu, onDismissRequest = { listMenu = false }) {
                    lists.forEach { l -> DropdownMenuItem(text = { Text(l.name) }, onClick = { listMenu = false; draft = draft.copy(listId = l.id) }) }
                }
            }
        }
        val fieldColors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = LocalExtraColors.current.border, unfocusedIndicatorColor = Color.Transparent,
        )
        TextField(
            value = draft.title, onValueChange = { draft = draft.copy(title = it.replace("\n", "")) },
            modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp),
            placeholder = { Text(stringResource(R.string.task_title_hint)) }, colors = fieldColors,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        )
        TextField(
            value = draft.notes, onValueChange = { draft = draft.copy(notes = it) },
            modifier = Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.task_details_hint)) },
            colors = fieldColors, minLines = 2,
            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Notes, contentDescription = null) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        Spacer(Modifier.size(Tokens.SpaceSm))
        PlannerCard(Modifier.fillMaxWidth()) {
            val date = draft.dueDate
            val overdue = date != null && !task.completed && TaskMath.section(date, today) == TaskSection.OVERDUE
            DetailRow(
                icon = Icons.Outlined.Event,
                text = date?.let { plannerDateText(context, it, today) } ?: stringResource(R.string.task_add_date),
                color = if (overdue) MaterialTheme.colorScheme.error else null,
                onClick = { showPlannerDatePicker(context, date ?: today) { draft = draft.copy(dueDate = TaskMath.alignToRule(it, draft.repeat)) } },
                onClear = if (date != null) ({ draft = draft.copy(dueDate = null, reminderMinutes = null, repeat = TaskRepeat.NONE) }) else null,
                clearLabel = stringResource(R.string.task_clear_date),
            )
            DetailRow(
                icon = Icons.Outlined.Schedule,
                text = draft.reminderMinutes?.let { plannerClockText(it / 60, it % 60, plannerIs24h(context)) } ?: stringResource(R.string.task_add_time),
                onClick = { pickTime = true },
                onClear = if (draft.reminderMinutes != null) ({ draft = draft.copy(reminderMinutes = null) }) else null,
                clearLabel = stringResource(R.string.task_clear_time),
            )
            DetailRow(
                icon = Icons.Outlined.Repeat,
                text = repeatSummary(context, draft.repeat),
                onClick = { pickRepeat = true },
                onClear = if (draft.repeat.isRepeating) ({ draft = draft.copy(repeat = TaskRepeat.NONE) }) else null,
                clearLabel = stringResource(R.string.task_clear_repeat),
            )
        }
        if (!isSubtask) {
            PlannerSectionTitle(stringResource(R.string.task_subtasks))
            subtasks.forEach { sub ->
                Row(Modifier.fillMaxWidth().heightIn(min = Tokens.TouchTarget), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onToggleSubtask(sub) }) {
                        Icon(
                            if (sub.completed) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                            stringResource(if (sub.completed) R.string.task_mark_incomplete else R.string.task_mark_complete, sub.title),
                        )
                    }
                    Text(
                        sub.title, style = MaterialTheme.typography.bodyLarge,
                        textDecoration = if (sub.completed) TextDecoration.LineThrough else null,
                        modifier = Modifier.weight(1f).clickable { onBack(edited()); onOpenSubtask(sub) }.padding(vertical = Tokens.SpaceSm),
                    )
                }
            }
            TextField(
                value = newSubtask, onValueChange = { newSubtask = it.replace("\n", "") },
                modifier = Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors,
                placeholder = { Text(stringResource(R.string.task_add_subtask)) },
                leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (newSubtask.isNotBlank()) { onAddSubtask(newSubtask.trim()); newSubtask = "" } }),
            )
        }
        Spacer(Modifier.size(Tokens.SpaceXl))
        PlannerPillButton(
            stringResource(if (task.completed) R.string.task_mark_uncompleted_button else R.string.task_mark_completed_button),
            onClick = { onToggleComplete(edited()) },
            modifier = Modifier.fillMaxWidth().padding(bottom = 112.dp),
            primary = !task.completed,
        )
    }

    if (pickTime) {
        val initial = draft.reminderMinutes ?: (LocalTime.now().plusHours(1).hour * 60)
        PlannerTimePickerDialog(
            initialHour = initial / 60, initialMinute = initial % 60,
            title = stringResource(R.string.task_set_time),
            onDismiss = { pickTime = false },
            onConfirm = { h, m -> pickTime = false; draft = draft.copy(reminderMinutes = h * 60 + m, dueDate = draft.dueDate ?: today) },
        )
    }
    if (pickRepeat) {
        RepeatDialog(
            initial = draft.repeat, due = draft.dueDate ?: today,
            onDismiss = { pickRepeat = false },
            onConfirm = { r ->
                pickRepeat = false
                draft = draft.copy(repeat = r, dueDate = if (r.isRepeating) TaskMath.alignToRule(draft.dueDate ?: today, r) else draft.dueDate)
            },
        )
    }
}

@Composable
private fun DetailRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    onClick: () -> Unit,
    onClear: (() -> Unit)?,
    clearLabel: String,
    color: Color? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(start = Tokens.SpaceLg, end = Tokens.SpaceXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color ?: LocalExtraColors.current.inkSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Tokens.SpaceMd))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color ?: MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        if (onClear != null) IconButton(onClick = onClear) { Icon(Icons.Outlined.Close, clearLabel) }
    }
}

@Composable
private fun RepeatDialog(initial: TaskRepeat, due: LocalDate, onDismiss: () -> Unit, onConfirm: (TaskRepeat) -> Unit) {
    var type by remember { mutableStateOf(initial.type) }
    var days by remember { mutableStateOf(if (initial.weekDays != 0) initial.weekDays else AlarmMath.dayBit(due.dayOfWeek)) }
    var every by remember { mutableStateOf((if (initial.type == RepeatType.CUSTOM) initial.interval else 2).toString()) }
    val options = listOf(
        RepeatType.NONE to R.string.task_repeat_none,
        RepeatType.DAILY to R.string.task_repeat_daily,
        RepeatType.WEEKLY to R.string.task_repeat_weekly,
        RepeatType.MONTHLY to R.string.task_repeat_monthly,
        RepeatType.CUSTOM to R.string.task_repeat_custom,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.task_repeat)) },
        containerColor = MaterialTheme.colorScheme.surface,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (t, label) ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = Tokens.TouchTarget).selectable(type == t, role = Role.RadioButton) { type = t },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = type == t, onClick = null)
                        Spacer(Modifier.width(Tokens.SpaceSm))
                        Text(
                            if (t == RepeatType.MONTHLY) stringResource(R.string.task_repeat_monthly_on, due.dayOfMonth) else stringResource(label),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    if (t == RepeatType.WEEKLY && type == RepeatType.WEEKLY) PlannerDayChips(days, { days = it })
                    if (t == RepeatType.CUSTOM && type == RepeatType.CUSTOM) {
                        OutlinedTextField(
                            value = every, onValueChange = { v -> every = v.filter(Char::isDigit).take(3) },
                            label = { Text(stringResource(R.string.task_repeat_every_n_label)) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    when (type) {
                        RepeatType.NONE -> TaskRepeat.NONE
                        RepeatType.DAILY -> TaskRepeat.DAILY
                        RepeatType.WEEKLY -> TaskRepeat(RepeatType.WEEKLY, 1, days and AlarmMath.EVERY_DAY)
                        RepeatType.MONTHLY -> TaskRepeat(RepeatType.MONTHLY, 1, 0, due.dayOfMonth)
                        RepeatType.CUSTOM -> TaskRepeat(RepeatType.CUSTOM, (every.toIntOrNull() ?: 1).coerceIn(1, 365))
                    }
                )
            }) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun ListNameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        containerColor = MaterialTheme.colorScheme.surface,
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                label = { Text(stringResource(R.string.list_name)) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onConfirm(name) }),
            )
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
