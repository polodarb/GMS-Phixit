package ua.polodarb.gmsphixit.core.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import ua.polodarb.gmsphixit.core.worker.FlagsReapplyWorker
import java.util.concurrent.TimeUnit

class FlagsBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            scheduleWorker(context)
        }
    }

    private fun scheduleWorker(ctx: Context) {
        val request = PeriodicWorkRequestBuilder<FlagsReapplyWorker>(12, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            FlagsReapplyWorker.UNIQUE_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}