package local.sebastianrojas.hoy.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.sebastianrojas.hoy.R

/** qml/TodayView.qml: pending tasks, the finished ones folded away, and the entry. */
@Composable
fun TodayScreen(vm: HoyViewModel, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    val pending = vm.tasks.filter { !it.done }
    val completed = vm.tasks.filter { it.done }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableLongStateOf(-1L) }
    var entry by rememberSaveable { mutableStateOf("") }
    var entryFocused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(completed.isEmpty()) { if (completed.isEmpty()) expanded = false }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(look.gap)) {
        Island(Modifier.fillMaxWidth().weight(1f), padding = 6.dp) {
            if (vm.tasks.isEmpty()) {
                EmptyState(R.drawable.kde_view_task, "Tu lista está en blanco.", Modifier.align(Alignment.Center))
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    item(key = "pending-label") {
                        MonoText("PENDIENTES", look.muted, Modifier.padding(start = 10.dp, top = 4.dp, bottom = 2.dp))
                    }
                    items(pending, key = { it.taskId }) { task ->
                        TaskRow(
                            task, editable = true, editing = editingId == task.taskId,
                            onToggle = { vm.setDone(task.taskId, true) },
                            onEdit = { editingId = task.taskId },
                            onEditFinished = { editingId = -1 },
                            onRename = { vm.rename(task.taskId, it) },
                            onDelete = { vm.delete(task.taskId) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                    if (pending.isEmpty()) {
                        item(key = "pending-empty") {
                            EmptyState(R.drawable.kde_object_select, "No quedan tareas pendientes.", Modifier.fillMaxWidth())
                        }
                    }
                    if (completed.isNotEmpty()) {
                        item(key = "completed-toggle") {
                            val rotation by animateFloatAsState(if (expanded) 90f else 0f, tween(SHORT_MS), label = "fold")
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(role = Role.Button, onClickLabel = if (expanded) "Ocultar" else "Mostrar") {
                                        expanded = !expanded
                                    }
                                    .padding(start = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                KdeIcon(R.drawable.kde_go_next, look.tint, Modifier.rotate(rotation), size = 16.dp)
                                MonoText("TERMINADAS · ${completed.size}", look.muted)
                            }
                        }
                        if (expanded) {
                            items(completed, key = { it.taskId }) { task ->
                                TaskRow(
                                    task, editable = true, editing = editingId == task.taskId,
                                    onToggle = { vm.setDone(task.taskId, false) },
                                    onEdit = { editingId = task.taskId },
                                    onEditFinished = { editingId = -1 },
                                    onRename = { vm.rename(task.taskId, it) },
                                    onDelete = { vm.delete(task.taskId) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(look.gap)) {
            fun add() {
                if (entry.isNotBlank()) vm.add(entry) { entry = "" }
            }
            Island(Modifier.weight(1f).height(52.dp), focused = entryFocused, padding = 2.dp) {
                BasicTextField(
                    value = entry,
                    onValueChange = { entry = it },
                    singleLine = true,
                    textStyle = TextStyle(color = look.ink, fontSize = 16.sp),
                    cursorBrush = SolidColor(look.tint),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add() }),
                    modifier = Modifier
                        .fillMaxSize()
                        .onFocusChanged { entryFocused = it.isFocused }
                        .padding(horizontal = 12.dp),
                    decorationBox = { field ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                            if (entry.isEmpty()) {
                                androidx.compose.foundation.text.BasicText(
                                    "Añadir tarea…", style = TextStyle(color = look.muted, fontSize = 16.sp),
                                )
                            }
                            field()
                        }
                    },
                )
            }
            Island(Modifier.size(52.dp), padding = 4.dp) {
                IconButton(R.drawable.kde_list_add, "Añadir tarea", { add() }, Modifier.fillMaxSize())
            }
        }
    }
}

