package local.sebastianrojas.hoy.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import local.sebastianrojas.hoy.R
import local.sebastianrojas.hoy.data.DaySummary
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

private val firstDayOfWeek: DayOfWeek get() = WeekFields.of(Locale.getDefault()).firstDayOfWeek
private val longDate: DateTimeFormatter get() = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)

private fun narrowName(day: DayOfWeek) = day.getDisplayName(TextStyle.NARROW, Locale.getDefault()).uppercase()

private fun status(summary: DaySummary?): String = when {
    summary == null || summary.total == 0 -> "sin tareas"
    summary.complete -> "todo completado"
    else -> "${summary.done} de ${summary.total} completadas"
}

/** qml/HistoryView.qml: the week strip, or the month picker, over the chosen day's tasks. */
@Composable
fun HistoryScreen(vm: HoyViewModel, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    var choosingDay by rememberSaveable { mutableStateOf(false) }
    val revision by vm.revision.collectAsState()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(look.gap)) {
        if (choosingDay) {
            Island(Modifier.fillMaxWidth().weight(1f), padding = 6.dp) {
                MonthPicker(vm, revision, onPicked = { vm.historyDay = it; choosingDay = false }, onClose = { choosingDay = false })
            }
        } else {
            Island(Modifier.fillMaxWidth(), padding = 6.dp) {
                WeekStrip(vm, revision, onMonth = { choosingDay = true })
            }
            Island(Modifier.fillMaxWidth().weight(1f), padding = 6.dp) {
                if (vm.tasks.isEmpty()) {
                    EmptyState(R.drawable.kde_view_calendar_day, "Sin tareas ese día.", Modifier.align(Alignment.Center))
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(vm.tasks, key = { it.taskId }) { task ->
                            TaskRow(task, editable = false, editing = false, {}, {}, {}, {}, {})
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekStrip(vm: HoyViewModel, revision: Int, onMonth: () -> Unit) {
    val look = LocalLook.current
    val selected = vm.historyDay
    val today = vm.today
    val start = selected.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
    val days = (0L until 7L).map { start.plusDays(it) }
    val summaries by produceState(emptyMap<LocalDate, DaySummary>(), start, revision, today) {
        value = vm.summaries(days.first(), days.last())
    }
    fun select(day: LocalDate) {
        vm.historyDay = minOf(day, today)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(R.drawable.kde_go_previous, "Semana anterior", { select(selected.minusWeeks(1)) }, size = 36.dp)
        for (day in days) {
            DayCell(day, selected, today, summaries[day], { select(day) }, compact = false)
        }
        IconButton(R.drawable.kde_go_next, "Semana siguiente", { select(selected.plusWeeks(1)) },
            enabled = days.last() < today, size = 36.dp)
        IconButton(R.drawable.kde_view_calendar_month, "Elegir mes", onMonth, size = 36.dp)
    }
}

@Composable
private fun RowScope.DayCell(
    day: LocalDate,
    selected: LocalDate,
    today: LocalDate,
    summary: DaySummary?,
    onClick: () -> Unit,
    compact: Boolean,
) {
    val look = LocalLook.current
    val isSelected = day == selected
    val enabled = day <= today
    val background by animateColorAsState(if (isSelected) look.accent else Color.Transparent, tween(SHORT_MS), label = "cell")
    val number = when {
        isSelected -> look.accentText
        day == today -> look.tint
        else -> look.ink
    }
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "${day.format(longDate)}, ${status(summary)}" }
            .alpha(if (enabled) 1f else 0.35f)
            .padding(vertical = if (compact) 4.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (!compact) {
            MonoText(narrowName(day.dayOfWeek), if (isSelected) look.accentText else look.muted, size = 10f, spacing = 0f)
        }
        MonoText(
            day.dayOfMonth.toString(), number, size = if (compact) 13f else 15f,
            weight = if (day == today) FontWeight.Bold else FontWeight.Normal, spacing = 0f,
        )
        DayDot(summary, size = if (compact) 5.dp else 6.dp)
    }
}

@Composable
private fun MonthPicker(vm: HoyViewModel, revision: Int, onPicked: (LocalDate) -> Unit, onClose: () -> Unit) {
    val look = LocalLook.current
    var month by rememberSaveable { mutableStateOf(YearMonth.from(vm.historyDay)) }
    val summaries by produceState(emptyMap<LocalDate, DaySummary>(), month, revision, vm.today) {
        value = vm.summaries(month.atDay(1), month.atEndOfMonth())
    }
    val title = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault()).format(month).uppercase()
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(R.drawable.kde_go_previous, "Mes anterior", { month = month.minusMonths(1) })
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { MonoText(title, look.tint, size = 14f) }
            IconButton(R.drawable.kde_go_next, "Mes siguiente", { month = month.plusMonths(1) },
                enabled = month < YearMonth.from(vm.today))
            IconButton(R.drawable.kde_dialog_close, "Cerrar calendario", onClose)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            for (i in 0L until 7L) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    MonoText(narrowName(firstDayOfWeek.plus(i)), look.muted, size = 10f, spacing = 0f)
                }
            }
        }
        val first = month.atDay(1).with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        for (week in 0L until 6L) {
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                for (d in 0L until 7L) {
                    val day = first.plusDays(week * 7 + d)
                    if (YearMonth.from(day) == month) {
                        DayCell(day, vm.historyDay, vm.today, summaries[day], { onPicked(day) }, compact = true)
                    } else {
                        Spacer(Modifier.weight(1f).height(1.dp))
                    }
                }
            }
        }
    }
}
