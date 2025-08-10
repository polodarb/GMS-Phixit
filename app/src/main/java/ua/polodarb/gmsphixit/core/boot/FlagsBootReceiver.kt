package ua.polodarb.gmsphixit.core.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.OneTimeWorkRequestBuilder
import ua.polodarb.gmsphixit.core.worker.FlagsReapplyWorker
import ua.polodarb.gmsphixit.core.network.GMSNetworkBlocker
import java.util.concurrent.TimeUnit

class FlagsBootReceiver : BroadcastReceiver() {
    
    companion object {
        private const val TAG = "FlagsBootReceiver"
    }
    
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            Log.i(TAG, "Boot completed, setting up GMS protection...")
            scheduleWorker(context)
            setupInitialProtection(context)
        }
    }

    private fun scheduleWorker(ctx: Context) {
        try {
            // Schedule the main periodic worker (every 6 hours instead of 12)
            val periodicRequest = PeriodicWorkRequestBuilder<FlagsReapplyWorker>(6, TimeUnit.HOURS)
                .build()
            
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                FlagsReapplyWorker.UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                periodicRequest
            )
            
            Log.i(TAG, "Scheduled periodic flag reapplication every 6 hours")
            
            // Also schedule immediate one-time work to apply protection right away
            val immediateRequest = OneTimeWorkRequestBuilder<FlagsReapplyWorker>()
                .setInitialDelay(30, TimeUnit.SECONDS) // Wait 30 seconds after boot
                .build()
            
            WorkManager.getInstance(ctx).enqueue(immediateRequest)
            Log.i(TAG, "Scheduled immediate flag protection")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error scheduling workers: ${e.message}", e)
        }
    }
    
    private fun setupInitialProtection(ctx: Context) {
        try {
            // Start network blocking immediately after boot
            val networkBlocker = GMSNetworkBlocker(ctx)
            networkBlocker.startBlocking()
            
            Log.i(TAG, "Initial network blocking started")
            
            // Schedule network blocking to stop after 10 minutes to allow system to stabilize
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                try {
                    networkBlocker.stopBlocking()
                    Log.i(TAG, "Initial network blocking stopped after boot delay")
                } catch (e: Exception) {
                    Log.e(TAG, "Error stopping initial network blocking: ${e.message}", e)
                }
            }, 10 * 60 * 1000) // 10 minutes
            
        } catch (e: Exception) {
            Log.e(TAG, "Error setting up initial protection: ${e.message}", e)
        }
    }
}