package local.sebastianrojas.hoy.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import local.sebastianrojas.hoy.R
import local.sebastianrojas.hoy.sync.SyncState
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** qml/main.qml: the header island, the current view, and messages floating over the header. */
@Composable
fun MainScreen(vm: HoyViewModel) {
    val look = LocalLook.current
    BackHandler(enabled = vm.screen != Screen.Today) { vm.back() }
    Box(
        Modifier
            .fillMaxSize()
            .background(look.background)
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(look.gap)) {
            Header(vm)
            Crossfade(vm.screen, Modifier.weight(1f), animationSpec = tween(LONG_MS), label = "screen") { screen ->
                when (screen) {
                    Screen.Today -> TodayScreen(vm, Modifier.fillMaxSize())
                    Screen.History -> HistoryScreen(vm, Modifier.fillMaxSize())
                    Screen.Sync -> SyncScreen(vm, Modifier.fillMaxSize())
                }
            }
        }
        AnimatedVisibility(vm.message != null, enter = fadeIn(tween(LONG_MS)), exit = fadeOut(tween(LONG_MS))) {
            val message = vm.message
            Island(Modifier.fillMaxWidth().heightIn(min = 52.dp), padding = 4.dp) {
                Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(8.dp))
                    KdeIcon(
                        if (message?.isError == true) R.drawable.kde_dialog_close else R.drawable.kde_dialog_ok,
                        if (message?.isError == true) look.negative else look.positive, size = 18.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicText(
                        message?.text ?: "",
                        Modifier.weight(1f),
                        style = TextStyle(color = look.ink, fontSize = 14.sp),
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(R.drawable.kde_dialog_close, "Cerrar mensaje", { vm.dismissMessage() })
                }
            }
        }
    }
}

@Composable
private fun Header(vm: HoyViewModel) {
    val look = LocalLook.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by vm.sync.status.collectAsState()
    val screen = vm.screen
    val title = when (screen) {
        Screen.Sync -> "NUBE"
        Screen.History -> DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()).format(vm.historyDay)
            .replace(".", "").uppercase()
        Screen.Today -> "HOY"
    }
    val spoken = when (screen) {
        Screen.Sync -> "Sincronización"
        Screen.History -> "Historial, " + DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).format(vm.historyDay)
        Screen.Today -> "Hoy"
    }
    Island(Modifier.fillMaxWidth().heightIn(min = 52.dp), padding = 4.dp) {
        Row(Modifier.fillMaxWidth().align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
            if (screen == Screen.Today) {
                Spacer(Modifier.width(8.dp))
                KdeIcon(R.drawable.kde_view_task, look.tint, size = 22.dp)
                Spacer(Modifier.width(8.dp))
            } else {
                IconButton(R.drawable.kde_edit_undo, "Volver", { vm.back() })
                Spacer(Modifier.width(4.dp))
            }
            BasicText(
                title,
                Modifier.weight(1f).semantics { contentDescription = spoken },
                style = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = 18.sp, letterSpacing = 1.sp, color = look.tint),
                maxLines = 1,
            )
            if (screen != Screen.Sync) {
                ProgressMeter(vm.tasks.count { it.done }, vm.tasks.size)
                Spacer(Modifier.width(4.dp))
                IconButton(
                    if (status.state == SyncState.Working) R.drawable.kde_view_refresh else R.drawable.kde_cloudstatus,
                    when (status.state) {
                        SyncState.Failed -> "Sincronización: ${status.message}"
                        SyncState.SignedOut -> "Sincronizar con el escritorio"
                        else -> "Sincronización"
                    },
                    { vm.openSync() },
                    color = when (status.state) {
                        SyncState.Failed -> look.negative
                        SyncState.SignedOut -> look.muted
                        else -> look.tint
                    },
                )
            }
            when (screen) {
                Screen.Today -> IconButton(R.drawable.kde_view_calendar_day, "Abrir historial", { vm.openHistory() })
                Screen.History -> IconButton(R.drawable.kde_document_export, "Compartir en Markdown", {
                    scope.launch {
                        val text = runCatching { vm.markdown(vm.historyDay) }.getOrNull() ?: return@launch
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/markdown"
                            putExtra(Intent.EXTRA_SUBJECT, "Tareas — ${vm.historyDay}")
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        context.startActivity(Intent.createChooser(send, "Exportar tareas"))
                    }
                })
                Screen.Sync -> Unit
            }
        }
    }
}
