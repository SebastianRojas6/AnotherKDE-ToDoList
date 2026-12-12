package local.sebastianrojas.hoy.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.sebastianrojas.hoy.HoyApp
import local.sebastianrojas.hoy.data.DaySummary
import local.sebastianrojas.hoy.data.StoreError
import local.sebastianrojas.hoy.data.Task
import java.time.LocalDate

enum class Screen { Today, History, Sync }

data class Message(val text: String, val isError: Boolean)

/** The state of qml/main.qml: which view is open, which day is shown and its tasks. */
class HoyViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HoyApp
    val db = app.db
    val sync = app.sync

    var today by mutableStateOf(LocalDate.now())
        private set
    var screen by mutableStateOf(Screen.Today)
        private set
    /** The view to return to when the sync view closes. */
    private var behindSync = Screen.Today
    var historyDay by mutableStateOf(today)
    var tasks by mutableStateOf<List<Task>>(emptyList())
        private set
    var message by mutableStateOf<Message?>(null)
        private set
    private var hideMessage: Job? = null

    val displayedDay get() = if (screen == Screen.History || (screen == Screen.Sync && behindSync == Screen.History)) historyDay else today
    val revision get() = db.revision

    init {
        viewModelScope.launch {
            combine(db.revision, snapshotFlow { displayedDay to today }) { _, day -> day }.collect { (day, now) ->
                tasks = runCatching { withContext(Dispatchers.IO) { db.tasksForDay(day, now) } }.getOrDefault(emptyList())
            }
        }
        viewModelScope.launch {
            sync.notices.collect { notify(it.text, it.isError) }
        }
    }

    /** Local midnight: unfinished tasks carry over to the new day. */
    fun refreshToday() {
        val now = LocalDate.now()
        if (now != today) {
            today = now
            if (historyDay > now) historyDay = now
        }
    }

    fun notify(text: String, isError: Boolean) {
        message = Message(text, isError)
        hideMessage?.cancel()
        if (!isError) {
            hideMessage = viewModelScope.launch {
                delay(4000)
                message = null
            }
        }
    }

    fun dismissMessage() {
        message = null
    }

    fun openHistory() {
        message = null
        historyDay = today
        screen = Screen.History
    }

    fun openSync() {
        message = null
        behindSync = screen
        screen = Screen.Sync
    }

    fun back() {
        message = null
        screen = if (screen == Screen.Sync) behindSync else Screen.Today
    }

    private fun edit(operation: () -> Unit, after: () -> Unit = {}) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { operation() }
                after()
                sync.requestSync()
            } catch (e: StoreError) {
                notify(e.message ?: "No se pudo guardar.", true)
            } catch (e: android.database.SQLException) {
                notify("No se pudo acceder al historial: ${e.message}", true)
            }
        }
    }

    fun add(title: String, done: () -> Unit) = edit({ db.addTask(title, today) }, done)
    fun rename(id: Long, title: String) = edit({ db.renameTask(id, title, today) })
    fun setDone(id: Long, done: Boolean) = edit({ db.setDone(id, done, today) })
    fun delete(id: Long) = edit({ db.deleteTask(id, today) })

    suspend fun summaries(from: LocalDate, to: LocalDate): Map<LocalDate, DaySummary> =
        withContext(Dispatchers.IO) { db.daySummaries(from, to, today) }

    suspend fun markdown(day: LocalDate): String = withContext(Dispatchers.IO) { db.exportMarkdown(day, today) }
}
