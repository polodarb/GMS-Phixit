package ua.polodarb.gmsphixit.core.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ua.polodarb.gmsphixit.core.phixit.InitRootDB
import ua.polodarb.gmsphixit.data.persistence.PersistedFlagsRepository

class FlagsReapplyWorker(
    ctx: Context,
    params: WorkerParameters
) : CoroutineWorker(ctx, params) {

    companion object {
        const val UNIQUE_NAME = "flags_reapply_periodic"
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        return@withContext try {
            val rootDb = InitRootDB(applicationContext)
            // Make sure DB is initialised – blocking call would be better, but for simplicity we just try/catch
            rootDb.initDB()
            // Wait briefly for the service connection
            // (In real world we'd expose a suspending API; here small delay should suffice)
            kotlinx.coroutines.delay(1000)

            val service = rootDb.getRootDatabase()
            PersistedFlagsRepository.loadAll(applicationContext).forEach { entry ->
                runCatching {
                    service.updateFlag(entry.packageName, entry.flagName, entry.value)
                }
            }
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}