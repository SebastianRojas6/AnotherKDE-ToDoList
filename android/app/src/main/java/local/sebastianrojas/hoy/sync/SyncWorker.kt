package local.sebastianrojas.hoy.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import local.sebastianrojas.hoy.HoyApp

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = (applicationContext as HoyApp).sync
        return if (sync.sync()) Result.success() else Result.retry()
    }
}
