package local.sebastianrojas.hoy.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import java.util.UUID

data class Task(val taskId: Long, val title: String, val done: Boolean)

data class DaySummary(val total: Int, val done: Int) {
    val hasTasks get() = total > 0
    val complete get() = total > 0 && done == total
}

data class PendingTask(val uuid: String, val state: TaskState, val dirty: Long)
data class PendingTitle(val taskUuid: String, val fromDay: Long, val title: String, val updatedAt: Long, val dirty: Long)
data class Pending(val tasks: List<PendingTask>, val titles: List<PendingTitle>) {
    val isEmpty get() = tasks.isEmpty() && titles.isEmpty()
}

data class RemoteTask(val uuid: String, val state: TaskState)
data class RemoteTitle(val taskUuid: String, val fromDay: Long, val title: String, val updatedAt: Long)

class StoreError(message: String) : Exception(message)

/**
 * The phone's copy of the history. Same schema (version 2) and same queries as
 * src/taskstore.cpp in the widget, so both read a day the same way.
 */
class TaskDb(context: Context, private val now: () -> Long = System::currentTimeMillis) :
    SQLiteOpenHelper(context, "historial.sqlite3", null, 2) {

    private val _revision = MutableStateFlow(0)
    /** Increases after every change, local or from the server. */
    val revision: StateFlow<Int> = _revision

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE tasks (id INTEGER PRIMARY KEY, created_day INTEGER NOT NULL, completed_day INTEGER," +
                " deleted_day INTEGER, uuid TEXT NOT NULL DEFAULT '', status_at INTEGER NOT NULL DEFAULT 0," +
                " dirty INTEGER NOT NULL DEFAULT 1)"
        )
        db.execSQL("CREATE UNIQUE INDEX tasks_uuid ON tasks(uuid)")
        db.execSQL(
            "CREATE TABLE task_titles (task_id INTEGER NOT NULL REFERENCES tasks(id), from_day INTEGER NOT NULL," +
                " title TEXT NOT NULL, updated_at INTEGER NOT NULL DEFAULT 0, dirty INTEGER NOT NULL DEFAULT 1," +
                " PRIMARY KEY (task_id, from_day)) WITHOUT ROWID"
        )
        db.execSQL("CREATE TABLE sync_state (key TEXT PRIMARY KEY, value) WITHOUT ROWID")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun changed() {
        _revision.value++
    }

    private fun <T> write(block: (SQLiteDatabase) -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val result = block(db)
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    private fun Cursor.longOrNull(index: Int): Long? = if (isNull(index)) null else getLong(index)

    // Completion includes its day; deletion excludes its day. An unchanged
    // open task covers any number of days without creating a daily record.
    fun tasksForDay(day: LocalDate, today: LocalDate): List<Task> {
        if (day > today) throw StoreError("Elige una fecha válida, de hoy o anterior.")
        val rows = mutableListOf<Task>()
        readableDatabase.rawQuery(
            """
            WITH selected(day) AS (VALUES (?))
            SELECT t.id,
                   (SELECT title FROM task_titles
                    WHERE task_id = t.id AND from_day <= selected.day
                    ORDER BY from_day DESC LIMIT 1),
                   t.completed_day = selected.day
            FROM tasks AS t CROSS JOIN selected
            WHERE t.created_day <= selected.day
              AND (t.completed_day IS NULL OR t.completed_day >= selected.day)
              AND (t.deleted_day IS NULL OR t.deleted_day > selected.day)
            ORDER BY t.id
            """.trimIndent(),
            arrayOf(day.julian().toString()),
        ).use { c ->
            while (c.moveToNext()) rows += Task(c.getLong(0), c.getString(1) ?: "", c.getInt(2) == 1)
        }
        return rows
    }

    /** One summary per day from [from] to [to], clamped to [today]. */
    fun daySummaries(from: LocalDate, to: LocalDate, today: LocalDate): Map<LocalDate, DaySummary> {
        val last = minOf(to, today)
        if (from > last) return emptyMap()
        val result = mutableMapOf<LocalDate, DaySummary>()
        readableDatabase.rawQuery(
            """
            WITH RECURSIVE days(day) AS (
                SELECT ? UNION ALL SELECT day + 1 FROM days WHERE day < ?
            )
            SELECT days.day, COUNT(t.id), COALESCE(SUM(t.completed_day = days.day), 0)
            FROM days LEFT JOIN tasks AS t
              ON t.created_day <= days.day
             AND (t.completed_day IS NULL OR t.completed_day >= days.day)
             AND (t.deleted_day IS NULL OR t.deleted_day > days.day)
            GROUP BY days.day
            ORDER BY days.day
            """.trimIndent(),
            arrayOf(from.julian().toString(), last.julian().toString()),
        ).use { c ->
            while (c.moveToNext()) result[dateOfJulian(c.getLong(0))] = DaySummary(c.getInt(1), c.getInt(2))
        }
        return result
    }

    /** Runs [operation] on a task that is still in today's list. */
    private fun writeTask(id: Long?, today: LocalDate, operation: (SQLiteDatabase, Long) -> Unit) {
        val day = today.julian()
        write { db ->
            if (id != null) {
                val visible = db.rawQuery(
                    "SELECT 1 FROM tasks WHERE id = ? AND created_day <= ? AND deleted_day IS NULL" +
                        " AND (completed_day IS NULL OR completed_day = ?)",
                    arrayOf(id.toString(), day.toString(), day.toString()),
                ).use { it.moveToFirst() }
                if (!visible) throw StoreError("La tarea ya no está en la lista de hoy.")
            }
            operation(db, day)
        }
        changed()
    }

    fun addTask(title: String, today: LocalDate) {
        val text = singleLine(title)
        if (text.isEmpty()) throw StoreError("Escribe un nombre para la tarea.")
        writeTask(null, today) { db, day ->
            val at = now()
            val id = db.insertOrThrow("tasks", null, ContentValues().apply {
                put("created_day", day)
                put("uuid", UUID.randomUUID().toString())
                put("status_at", at)
            })
            db.insertOrThrow("task_titles", null, ContentValues().apply {
                put("task_id", id)
                put("from_day", day)
                put("title", text)
                put("updated_at", at)
            })
        }
    }

    fun renameTask(id: Long, title: String, today: LocalDate) {
        val text = singleLine(title)
        if (text.isEmpty()) throw StoreError("El nombre de la tarea no puede quedar vacío.")
        writeTask(id, today) { db, day ->
            val at = now()
            db.compileStatement(
                "UPDATE task_titles SET title = ?, updated_at = ?, dirty = dirty + 1 WHERE task_id = ? AND from_day = ?"
            ).use {
                it.bindString(1, text); it.bindLong(2, at); it.bindLong(3, id); it.bindLong(4, day)
                if (it.executeUpdateDelete() == 0) {
                    db.insertOrThrow("task_titles", null, ContentValues().apply {
                        put("task_id", id); put("from_day", day); put("title", text); put("updated_at", at)
                    })
                }
            }
        }
    }

    fun setDone(id: Long, done: Boolean, today: LocalDate) = writeTask(id, today) { db, day ->
        db.execSQL(
            "UPDATE tasks SET completed_day = ?, status_at = ?, dirty = dirty + 1 WHERE id = ?",
            arrayOf<Any?>(if (done) day else null, now(), id),
        )
    }

    fun deleteTask(id: Long, today: LocalDate) = writeTask(id, today) { db, day ->
        db.execSQL("UPDATE tasks SET deleted_day = ?, dirty = dirty + 1 WHERE id = ?", arrayOf<Any?>(day, id))
    }

    fun exportMarkdown(day: LocalDate, today: LocalDate): String = buildString {
        append("# Tareas — ").append(day.toString()).append('\n')
        val tasks = tasksForDay(day, today)
        if (tasks.isNotEmpty()) append('\n')
        for (task in tasks) {
            append(if (task.done) "- [x] " else "- [ ] ").append(markdownTitle(task.title)).append('\n')
        }
    }

    // --- Synchronization -------------------------------------------------------------------

    fun pendingChanges(): Pending {
        val db = readableDatabase
        val tasks = mutableListOf<PendingTask>()
        db.rawQuery(
            "SELECT uuid, created_day, completed_day, deleted_day, status_at, dirty FROM tasks WHERE dirty > 0 ORDER BY id",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                tasks += PendingTask(
                    c.getString(0),
                    TaskState(c.getLong(1), c.longOrNull(2), c.longOrNull(3), c.getLong(4)),
                    c.getLong(5),
                )
            }
        }
        val titles = mutableListOf<PendingTitle>()
        db.rawQuery(
            "SELECT t.uuid, n.from_day, n.title, n.updated_at, n.dirty FROM task_titles AS n" +
                " JOIN tasks AS t ON t.id = n.task_id WHERE n.dirty > 0 ORDER BY n.task_id, n.from_day",
            null,
        ).use { c ->
            while (c.moveToNext()) titles += PendingTitle(c.getString(0), c.getLong(1), c.getString(2), c.getLong(3), c.getLong(4))
        }
        return Pending(tasks, titles)
    }

    fun hasPendingChanges(): Boolean = readableDatabase.rawQuery(
        "SELECT EXISTS (SELECT 1 FROM tasks WHERE dirty > 0) OR EXISTS (SELECT 1 FROM task_titles WHERE dirty > 0)",
        null,
    ).use { it.moveToFirst() && it.getInt(0) == 1 }

    /** Clears the pending mark of rows that did not change again after they were sent. */
    fun markSynced(sent: Pending) = write { db ->
        for (task in sent.tasks) {
            db.execSQL("UPDATE tasks SET dirty = 0 WHERE uuid = ? AND dirty = ?", arrayOf<Any?>(task.uuid, task.dirty))
        }
        for (title in sent.titles) {
            db.execSQL(
                "UPDATE task_titles SET dirty = 0 WHERE task_id = (SELECT id FROM tasks WHERE uuid = ?)" +
                    " AND from_day = ? AND dirty = ?",
                arrayOf<Any?>(title.taskUuid, title.fromDay, title.dirty),
            )
        }
    }

    /** Merges rows from the server. Returns how many rows changed here. */
    fun applyRemote(tasks: List<RemoteTask>, titles: List<RemoteTitle>): Int {
        val applied = write { db ->
            var applied = 0
            for (remote in tasks) {
                val local = db.rawQuery(
                    "SELECT id, created_day, completed_day, deleted_day, status_at FROM tasks WHERE uuid = ?",
                    arrayOf(remote.uuid),
                ).use { c ->
                    if (c.moveToFirst()) c.getLong(0) to TaskState(c.getLong(1), c.longOrNull(2), c.longOrNull(3), c.getLong(4))
                    else null
                }
                val values = ContentValues()
                if (local == null) {
                    values.put("uuid", remote.uuid)
                    values.putState(remote.state)
                    values.put("dirty", 0)
                    db.insertOrThrow("tasks", null, values)
                    applied++
                    continue
                }
                val merged = mergeTask(local.second, remote.state)
                if (merged != local.second) {
                    values.putState(merged)
                    db.update("tasks", values, "id = ?", arrayOf(local.first.toString()))
                    applied++
                }
            }
            for (remote in titles) {
                val text = singleLine(remote.title)
                if (text.isEmpty()) continue
                val taskId = db.rawQuery("SELECT id FROM tasks WHERE uuid = ?", arrayOf(remote.taskUuid))
                    .use { if (it.moveToFirst()) it.getLong(0) else null } ?: continue
                val local = db.rawQuery(
                    "SELECT title, updated_at FROM task_titles WHERE task_id = ? AND from_day = ?",
                    arrayOf(taskId.toString(), remote.fromDay.toString()),
                ).use { if (it.moveToFirst()) it.getString(0) to it.getLong(1) else null }
                if (local == null) {
                    db.insertOrThrow("task_titles", null, ContentValues().apply {
                        put("task_id", taskId); put("from_day", remote.fromDay); put("title", text)
                        put("updated_at", remote.updatedAt); put("dirty", 0)
                    })
                    applied++
                } else if (remoteTitleWins(local.second, remote.updatedAt)) {
                    db.execSQL(
                        "UPDATE task_titles SET title = ?, updated_at = ? WHERE task_id = ? AND from_day = ?",
                        arrayOf<Any?>(text, remote.updatedAt, taskId, remote.fromDay),
                    )
                    if (local.first != text) applied++
                }
            }
            applied
        }
        if (applied > 0) changed()
        return applied
    }

    private fun ContentValues.putState(state: TaskState) {
        put("created_day", state.created)
        put("completed_day", state.completed)
        put("deleted_day", state.deleted)
        put("status_at", state.statusAt)
    }

    private fun syncValue(key: String): String? =
        readableDatabase.rawQuery("SELECT value FROM sync_state WHERE key = ?", arrayOf(key))
            .use { if (it.moveToFirst()) it.getString(0) else null }

    private fun setSyncValue(db: SQLiteDatabase, key: String, value: Any) {
        db.execSQL("INSERT OR REPLACE INTO sync_state(key, value) VALUES (?, ?)", arrayOf<Any?>(key, value))
    }

    var syncCursor: Long
        get() = syncValue("cursor")?.toLongOrNull() ?: 0
        set(value) {
            if (value != syncCursor) write { setSyncValue(it, "cursor", value) }
        }

    /** Another account starts over: everything here becomes pending for it. */
    fun useSyncAccount(account: String) {
        if (syncValue("account") == account) return
        write { db ->
            setSyncValue(db, "account", account)
            setSyncValue(db, "cursor", 0)
            db.execSQL("UPDATE tasks SET dirty = dirty + 1")
            db.execSQL("UPDATE task_titles SET dirty = dirty + 1")
        }
    }
}
