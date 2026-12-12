package local.sebastianrojas.hoy

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import local.sebastianrojas.hoy.data.TaskDb
import local.sebastianrojas.hoy.sync.SyncManager

class HoyApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db by lazy { TaskDb(this) }
    val sync by lazy { SyncManager(this, db, scope) }
}
