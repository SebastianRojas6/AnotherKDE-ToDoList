package local.sebastianrojas.hoy.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.sebastianrojas.hoy.R
import local.sebastianrojas.hoy.data.Task

/** One row of qml/TaskList.qml. Double tap the title, or use the menu, to rename it. */
@Composable
fun TaskRow(
    task: Task,
    editable: Boolean,
    editing: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onEditFinished: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val look = LocalLook.current
    var menuOpen by remember { mutableStateOf(false) }
    val titleAlpha by animateFloatAsState(if (task.done) 0.55f else 1f, tween(LONG_MS), label = "done")
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (menuOpen) look.hover else androidx.compose.ui.graphics.Color.Transparent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TaskCheck(task.done, task.title, if (editable) onToggle else null)
        Box(Modifier.weight(1f).padding(vertical = 6.dp)) {
            if (editing) {
                TitleEditor(task.title, onRename, onEditFinished)
            } else {
                BasicText(
                    task.title,
                    Modifier
                        .fillMaxWidth()
                        .pointerInput(editable) {
                            if (editable) detectTapGestures(onDoubleTap = { onEdit() }, onLongPress = { menuOpen = true })
                        }
                        .alpha(titleAlpha),
                    style = TextStyle(
                        color = look.ink,
                        fontSize = 16.sp,
                        textDecoration = if (task.done) TextDecoration.LineThrough else TextDecoration.None,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (editable && !editing) {
            Box {
                IconButton(R.drawable.kde_view_more, "Opciones de ${task.title}", { menuOpen = true }, color = look.muted)
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    shape = RoundedCornerShape(look.radius),
                    containerColor = androidx.compose.ui.graphics.Color(0xF0151A1E),
                    border = androidx.compose.foundation.BorderStroke(1.dp, look.islandBorder),
                ) {
                    val colors = MenuDefaults.itemColors(textColor = look.ink)
                    DropdownMenuItem(
                        text = { BasicText("Editar", style = TextStyle(color = look.ink, fontSize = 15.sp)) },
                        leadingIcon = { KdeIcon(R.drawable.kde_document_edit, look.tint) },
                        onClick = { menuOpen = false; onEdit() },
                        colors = colors,
                    )
                    DropdownMenuItem(
                        text = { BasicText("Eliminar", style = TextStyle(color = look.ink, fontSize = 15.sp)) },
                        leadingIcon = { KdeIcon(R.drawable.kde_edit_delete, look.negative) },
                        onClick = { menuOpen = false; onDelete() },
                        colors = colors,
                    )
                }
            }
        }
    }
}

/** Enter or leaving the field saves a changed title. */
@Composable
private fun TitleEditor(title: String, onRename: (String) -> Unit, onFinished: () -> Unit) {
    val look = LocalLook.current
    var value by remember { mutableStateOf(TextFieldValue(title, TextRange(0, title.length))) }
    var closed by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun close() {
        if (closed) return
        closed = true
        val text = value.text.trim()
        if (text.isNotEmpty() && text != title) onRename(value.text)
        onFinished()
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BasicTextField(
        value = value,
        onValueChange = { value = it },
        singleLine = true,
        textStyle = TextStyle(color = look.ink, fontSize = 16.sp),
        cursorBrush = SolidColor(look.tint),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { close() }),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .onFocusChanged {
                if (focused && !it.isFocused) close()
                focused = it.isFocused
            }
            .clip(RoundedCornerShape(6.dp))
            .background(look.ink.copy(alpha = 0.06f))
            .border(1.dp, look.tint.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
    )
}

@Composable
fun EmptyState(icon: Int, text: String, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    androidx.compose.foundation.layout.Column(
        modifier.padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        KdeIcon(icon, look.muted, size = 28.dp)
        BasicText(text, style = TextStyle(color = look.muted, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center))
    }
}
