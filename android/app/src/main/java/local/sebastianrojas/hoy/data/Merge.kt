package local.sebastianrojas.hoy.data

import java.time.LocalDate

// Local days are Julian day numbers, like the widget's QDate::toJulianDay().
private const val JULIAN_UNIX_EPOCH = 2440588L

fun LocalDate.julian(): Long = toEpochDay() + JULIAN_UNIX_EPOCH

fun dateOfJulian(day: Long): LocalDate = LocalDate.ofEpochDay(day - JULIAN_UNIX_EPOCH)

/** The synchronized part of a task. Days are Julian day numbers. */
data class TaskState(val created: Long, val completed: Long?, val deleted: Long?, val statusAt: Long)

/**
 * The same rules as push_changes() in supabase/migrations and TaskStore::applyRemote():
 * the earliest creation and deletion win, and the newest completion change wins.
 */
fun mergeTask(local: TaskState, remote: TaskState): TaskState = TaskState(
    created = minOf(local.created, remote.created),
    completed = if (remote.statusAt > local.statusAt) remote.completed else local.completed,
    deleted = earliest(local.deleted, remote.deleted),
    statusAt = maxOf(local.statusAt, remote.statusAt),
)

private fun earliest(a: Long?, b: Long?): Long? = if (a == null || b == null) a ?: b else minOf(a, b)

/** A title written for one day: the newest write wins. */
fun remoteTitleWins(localUpdatedAt: Long, remoteUpdatedAt: Long): Boolean = remoteUpdatedAt > localUpdatedAt

private val lineBreaks = Regex("[\\r\\n\\u0085\\u2028\\u2029]+")

fun singleLine(title: String): String = title.replace(lineBreaks, " ").trim()

private val markdownSpecial = "\\[]*_`~<>"

fun markdownTitle(title: String): String = buildString {
    for (ch in title) {
        if (ch in markdownSpecial) append('\\')
        append(ch)
    }
}
