package local.sebastianrojas.hoy.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import local.sebastianrojas.hoy.BuildConfig
import local.sebastianrojas.hoy.data.Pending
import local.sebastianrojas.hoy.data.RemoteTask
import local.sebastianrojas.hoy.data.RemoteTitle
import local.sebastianrojas.hoy.data.TaskDb
import local.sebastianrojas.hoy.data.TaskState
import local.sebastianrojas.hoy.data.dateOfJulian
import local.sebastianrojas.hoy.data.julian
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.concurrent.TimeUnit

enum class SyncState { SignedOut, Idle, Working, Failed }

data class SyncStatus(val state: SyncState, val message: String? = null, val lastSync: Long? = null)

data class Notice(val text: String, val isError: Boolean)

/**
 * Keeps the phone's history in step with the shared copy in Supabase, the same way
 * src/syncclient.cpp does for the widget: push pending rows, then pull what changed.
 */
class SyncManager(context: Context, private val db: TaskDb, private val scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private var debounce: Job? = null

    private val _status = MutableStateFlow(SyncStatus(if (signedIn) SyncState.Idle else SyncState.SignedOut))
    val status: StateFlow<SyncStatus> = _status
    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 4)
    val notices: SharedFlow<Notice> = _notices
    // Declared before init, which already uses it when a session exists.
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    val serverUrl: String get() = prefs.getString("url", null) ?: BuildConfig.SUPABASE_URL
    val apiKey: String get() = prefs.getString("key", null) ?: BuildConfig.SUPABASE_KEY
    val email: String get() = prefs.getString("email", "") ?: ""
    val signedIn: Boolean get() = !prefs.getString("refresh_token", null).isNullOrEmpty()
    /** The project comes with the build (android/local.properties); otherwise the user types it. */
    val serverBuiltIn: Boolean get() = BuildConfig.SUPABASE_URL.isNotEmpty() && BuildConfig.SUPABASE_KEY.isNotEmpty()

    init {
        if (signedIn) schedulePeriodic()
    }

    private fun setStatus(state: SyncState, message: String? = null) {
        _status.value = SyncStatus(state, message, _status.value.lastSync)
    }

    private fun notice(text: String, isError: Boolean) {
        _notices.tryEmit(Notice(text, isError))
    }

    /** Syncs shortly after a local change, so several quick edits go in one request. */
    fun requestSync() {
        if (!signedIn) return
        debounce?.cancel()
        debounce = scope.launch {
            delay(1200)
            if (!sync()) scheduleRetry()
        }
    }

    // --- Account ---------------------------------------------------------------------------

    suspend fun signIn(url: String, key: String, email: String, password: String) {
        if (!rememberServer(url, key, email, password)) return
        setStatus(SyncState.Working, "Entrando…")
        val (status, body) = post("/auth/v1/token?grant_type=password",
            JSONObject().put("email", email.trim()).put("password", password), null)
        if (status != 200 || !adoptSession(body)) {
            val message = describe(status, body)
            setStatus(SyncState.SignedOut, message)
            notice(message, true)
            return
        }
        withContext(Dispatchers.IO) { db.useSyncAccount(prefs.getString("user", "") ?: "") }
        setStatus(SyncState.Idle)
        notice("Sesión iniciada. Sincronizando tus tareas.", false)
        schedulePeriodic()
        sync()
    }

    suspend fun signUp(url: String, key: String, email: String, password: String) {
        if (!rememberServer(url, key, email, password)) return
        setStatus(SyncState.Working, "Creando la cuenta…")
        val (status, body) = post("/auth/v1/signup", JSONObject().put("email", email.trim()).put("password", password), null)
        when {
            status != 200 -> {
                val message = describe(status, body)
                setStatus(SyncState.SignedOut, message)
                notice(message, true)
            }
            body.has("access_token") -> signIn(url, key, email, password)
            else -> {
                setStatus(SyncState.SignedOut)
                notice("Te enviamos un correo para confirmar la cuenta. Luego entra aquí.", false)
            }
        }
    }

    fun signOut() {
        val access = prefs.getString("access_token", null)
        if (access != null) {
            // Only this phone: a global logout would also sign out the desktop widget.
            scope.launch { post("/auth/v1/logout?scope=local", JSONObject(), access) }
        }
        prefs.edit().remove("refresh_token").remove("access_token").remove("expires_at").apply()
        WorkManager.getInstance(appContext).cancelUniqueWork(PERIODIC)
        WorkManager.getInstance(appContext).cancelUniqueWork(RETRY)
        setStatus(SyncState.SignedOut)
    }

    private fun rememberServer(url: String, key: String, email: String, password: String): Boolean {
        var server = url.trim().trimEnd('/')
        if (server.isNotEmpty() && "://" !in server) server = "https://$server"
        if (server.isEmpty() || key.isBlank() || email.isBlank() || password.isEmpty()) {
            notice("Completa el correo y la contraseña.", true)
            return false
        }
        prefs.edit().putString("url", server).putString("key", key.trim()).putString("email", email.trim()).apply()
        return true
    }

    private fun adoptSession(body: JSONObject): Boolean {
        val access = body.optString("access_token")
        val refresh = body.optString("refresh_token")
        if (access.isEmpty() || refresh.isEmpty()) return false
        val user = body.optJSONObject("user")
        prefs.edit()
            .putString("access_token", access)
            .putString("refresh_token", refresh)
            .putLong("expires_at", System.currentTimeMillis() + body.optLong("expires_in", 3600) * 1000)
            .apply {
                user?.optString("id")?.takeIf { it.isNotEmpty() }?.let { putString("user", it) }
                user?.optString("email")?.takeIf { it.isNotEmpty() }?.let { putString("email", it) }
            }
            .commit()
        return true
    }

    /** A valid access token, refreshing it when it is about to expire; null if that failed. */
    private suspend fun accessToken(): String? {
        val access = prefs.getString("access_token", null)
        if (access != null && prefs.getLong("expires_at", 0) - System.currentTimeMillis() > 60_000) return access
        val refresh = prefs.getString("refresh_token", null) ?: return null
        val (status, body) = post("/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", refresh), null)
        if (status == 200 && adoptSession(body)) return prefs.getString("access_token", null)
        if (status in 400..499) {
            // Revoked or expired: only signing in again helps.
            signOut()
            setStatus(SyncState.SignedOut, "La sesión expiró. Vuelve a entrar.")
            notice("La sesión expiró. Vuelve a entrar.", true)
        } else {
            setStatus(SyncState.Failed, describe(status, body))
        }
        return null
    }

    // --- Push and pull ---------------------------------------------------------------------

    /** Sends pending changes and receives the others. Returns false when it should be retried. */
    suspend fun sync(): Boolean = mutex.withLock {
        if (!signedIn) return true
        setStatus(SyncState.Working, "Sincronizando…")
        val token = accessToken() ?: return !signedIn
        val pending = withContext(Dispatchers.IO) { db.pendingChanges() }
        if (!pending.isEmpty) {
            val (status, body) = post("/rest/v1/rpc/push_changes", pushBody(pending), token)
            if (status !in 200..299) return fail(status, body)
            withContext(Dispatchers.IO) { db.markSynced(pending) }
        }
        val since = withContext(Dispatchers.IO) { db.syncCursor }
        val (status, body) = post("/rest/v1/rpc/pull_changes", JSONObject().put("p_since", since), token)
        if (status != 200) return fail(status, body)
        withContext(Dispatchers.IO) {
            db.applyRemote(remoteTasks(body.optJSONArray("tasks")), remoteTitles(body.optJSONArray("titles")))
            db.syncCursor = body.optLong("cursor", since)
        }
        _status.value = SyncStatus(SyncState.Idle, null, System.currentTimeMillis())
        true
    }

    private fun fail(status: Int, body: JSONObject): Boolean {
        if (status == 401) prefs.edit().remove("access_token").apply()
        setStatus(SyncState.Failed, describe(status, body))
        return false
    }

    private fun day(julian: Long?): Any = julian?.let { dateOfJulian(it).toString() } ?: JSONObject.NULL

    private fun pushBody(pending: Pending): JSONObject {
        val tasks = JSONArray()
        for (task in pending.tasks) {
            tasks.put(JSONObject()
                .put("id", task.uuid)
                .put("created_day", day(task.state.created))
                .put("completed_day", day(task.state.completed))
                .put("deleted_day", day(task.state.deleted))
                .put("status_at", task.state.statusAt))
        }
        val titles = JSONArray()
        for (title in pending.titles) {
            titles.put(JSONObject()
                .put("task_id", title.taskUuid)
                .put("from_day", day(title.fromDay))
                .put("title", title.title)
                .put("updated_at", title.updatedAt))
        }
        return JSONObject().put("p_tasks", tasks).put("p_titles", titles)
    }

    private fun JSONObject.julianOrNull(name: String): Long? =
        if (isNull(name)) null else runCatching { LocalDate.parse(getString(name)).julian() }.getOrNull()

    private fun remoteTasks(rows: JSONArray?): List<RemoteTask> = buildList {
        for (i in 0 until (rows?.length() ?: 0)) {
            val row = rows!!.getJSONObject(i)
            val created = row.julianOrNull("created_day") ?: continue
            add(RemoteTask(row.getString("id"),
                TaskState(created, row.julianOrNull("completed_day"), row.julianOrNull("deleted_day"), row.optLong("status_at"))))
        }
    }

    private fun remoteTitles(rows: JSONArray?): List<RemoteTitle> = buildList {
        for (i in 0 until (rows?.length() ?: 0)) {
            val row = rows!!.getJSONObject(i)
            val day = row.julianOrNull("from_day") ?: continue
            add(RemoteTitle(row.getString("task_id"), day, row.optString("title"), row.optLong("updated_at")))
        }
    }

    private suspend fun post(path: String, body: JSONObject, token: String?): Pair<Int, JSONObject> =
        withContext(Dispatchers.IO) {
            val connection = try {
                URL(serverUrl + path).openConnection() as HttpURLConnection
            } catch (e: IOException) {
                return@withContext 0 to JSONObject().put("msg", e.message)
            } catch (e: IllegalArgumentException) {
                return@withContext 0 to JSONObject().put("msg", e.message)
            }
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("apikey", apiKey)
                if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
                val status = connection.responseCode
                val stream = if (status >= 400) connection.errorStream else connection.inputStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                status to (runCatching { JSONObject(text) }.getOrNull() ?: JSONObject())
            } catch (e: IOException) {
                0 to JSONObject().put("msg", e.message)
            } finally {
                connection.disconnect()
            }
        }

    private fun describe(status: Int, body: JSONObject): String {
        val code = body.optString("error_code").ifEmpty { body.optString("code") }
        return when {
            status == 0 -> "Sin conexión con el servidor."
            code == "invalid_credentials" -> "Correo o contraseña incorrectos."
            code == "email_not_confirmed" -> "Confirma tu correo antes de entrar."
            code == "user_already_exists" || code == "email_exists" -> "Ese correo ya tiene una cuenta. Entra con él."
            code == "weak_password" -> "La contraseña es muy débil: usa al menos 6 caracteres."
            status == 429 || code.startsWith("over_") -> "Demasiados intentos. Espera un momento."
            status == 401 && body.optString("message").contains("API key", ignoreCase = true) ->
                "La clave pública no es válida para ese proyecto."
            code == "PGRST202" -> "Falta preparar la base de datos (supabase/migrations)."
            else -> listOf("msg", "message", "error_description").map { body.optString(it) }.firstOrNull { it.isNotEmpty() }
                ?: "El servidor respondió con el error $status."
        }
    }

    // --- Background work -------------------------------------------------------------------

    private fun schedulePeriodic() {
        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(online).build(),
        )
    }

    /** Changes made offline go up as soon as there is a connection, even with the app closed. */
    fun scheduleRetry() {
        if (!signedIn) return
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            RETRY, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build(),
        )
    }

    private companion object {
        const val PERIODIC = "hoy-sync"
        const val RETRY = "hoy-sync-retry"
    }
}
