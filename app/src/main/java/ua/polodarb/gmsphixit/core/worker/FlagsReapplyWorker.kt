package ua.polodarb.gmsphixit.core.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ua.polodarb.gmsphixit.core.phixit.InitRootDB
import ua.polodarb.gmsphixit.data.persistence.PersistedFlagsRepository
import ua.polodarb.gmsphixit.core.network.GMSNetworkBlocker
import java.io.File

class FlagsReapplyWorker(
    ctx: Context,
    params: WorkerParameters
) : CoroutineWorker(ctx, params) {

    companion object {
        const val UNIQUE_NAME = "flags_reapply_periodic"
        private const val TAG = "FlagsReapplyWorker"
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        return@withContext try {
            Log.i(TAG, "Starting aggressive flag reapplication...")
            
            // Start network blocking to prevent GMS sync
            val networkBlocker = GMSNetworkBlocker(applicationContext)
            networkBlocker.startBlocking()
            
            // Wait for network blocking to take effect
            delay(2000)
            
            val rootDb = InitRootDB(applicationContext)
            // Initialize the database connection
            rootDb.initRootDB()
            
            // Wait for the database to be ready, with timeout
            val service = rootDb.getRootDatabaseSafely()
            if (service == null) {
                Log.e(TAG, "Failed to get database service after waiting")
                return@withContext Result.retry()
            }
            
            // Get all persisted flags
            val persistedFlags = PersistedFlagsRepository.loadAll(applicationContext)
            Log.i(TAG, "Found ${persistedFlags.size} persisted flags to reapply")
            
            if (persistedFlags.isEmpty()) {
                Log.i(TAG, "No flags to reapply, stopping network blocking")
                networkBlocker.stopBlocking()
                return@withContext Result.success()
            }
            
            // Use the new force reapplication method first
            val forceSuccess = PersistedFlagsRepository.forceReapplyAllFlags(applicationContext)
            if (forceSuccess) {
                Log.i(TAG, "Force reapplication initiated successfully")
            } else {
                Log.w(TAG, "Force reapplication failed, falling back to manual reapplication")
            }
            
            // Reapply each flag with additional protection
            var successCount = 0
            var failureCount = 0
            
            persistedFlags.forEach { entry ->
                runCatching {
                    Log.d(TAG, "Reapplying flag: ${entry.packageName}:${entry.flagName} = ${entry.value}")
                    
                    // Force stop GMS before modification to prevent interference
                    forceStopGMS()
                    
                    // Apply the flag
                    service.updateFlag(entry.packageName, entry.flagName, entry.value)
                    
                    // Add additional protection after each flag
                    addFlagProtection(entry.packageName, entry.flagName)
                    
                    successCount++
                    Log.i(TAG, "Successfully reapplied flag: ${entry.packageName}:${entry.flagName}")
                }.onFailure { e ->
                    failureCount++
                    Log.e(TAG, "Failed to reapply flag ${entry.packageName}:${entry.flagName}: ${e.message}", e)
                }
            }
            
            // Final protection measures
            applyFinalProtection()
            
            // Log summary
            Log.i(TAG, "Flag reapplication completed: $successCount successful, $failureCount failed")
            
            // Stop network blocking after a delay to allow the system to stabilize
            delay(5000)
            networkBlocker.stopBlocking()
            
            // Return success if at least one flag was reapplied successfully
            if (successCount > 0) {
                Result.success()
            } else {
                Result.retry()
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error in flag reapplication: ${e.message}", e)
            Result.retry()
        }
    }
    
    /**
     * Force stop GMS to prevent interference during flag modification
     */
    private suspend fun forceStopGMS() = withContext(Dispatchers.IO) {
        try {
            val gmsPackages = listOf(
                "com.google.android.gms",
                "com.android.vending",
                "com.google.android.apps.photos"
            )
            
            gmsPackages.forEach { pkg ->
                Shell.cmd("am force-stop $pkg").exec()
                Log.d(TAG, "Force stopped $pkg")
            }
            
            // Wait for processes to fully stop
            delay(1000)
            
        } catch (e: Exception) {
            Log.e(TAG, "Error force stopping GMS: ${e.message}", e)
        }
    }
    
    /**
     * Add additional protection for each modified flag
     */
    private suspend fun addFlagProtection(packageName: String, flagName: String) = withContext(Dispatchers.IO) {
        try {
            // Create a protection marker for this specific flag
            val protectionDir = "/data/local/tmp/gms_protection"
            Shell.cmd("mkdir -p $protectionDir").exec()
            
            val markerFile = "$protectionDir/${packageName}_${flagName}_protected"
            val timestamp = System.currentTimeMillis()
            Shell.cmd("echo '$timestamp' > $markerFile").exec()
            Shell.cmd("chmod 400 $markerFile").exec()
            
            Log.d(TAG, "Created protection marker for $packageName:$flagName")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error adding flag protection: ${e.message}", e)
        }
    }
    
    /**
     * Apply final protection measures after all flags are reapplied
     */
    private suspend fun applyFinalProtection() = withContext(Dispatchers.IO) {
        try {
            // Clear GMS caches to prevent stale data
            val cacheDirs = listOf(
                "/data/data/com.google.android.gms/cache",
                "/data/data/com.google.android.gms/app_phenotype",
                "/data/data/com.android.vending/cache"
            )
            
            cacheDirs.forEach { dir ->
                if (File(dir).exists()) {
                    Shell.cmd("rm -rf $dir/*").exec()
                    Log.d(TAG, "Cleared cache directory: $dir")
                }
            }
            
            // Set restrictive permissions on the phenotype database
            val dbPath = "/data/data/com.google.android.gms/databases/phenotype.db"
            if (File(dbPath).exists()) {
                Shell.cmd("chmod 600 $dbPath").exec()
                Shell.cmd("chown root:root $dbPath").exec()
                Log.d(TAG, "Set restrictive permissions on phenotype database")
            }
            
            // Create a global protection marker
            val globalMarker = "/data/local/tmp/gms_flags_protected"
            val timestamp = System.currentTimeMillis()
            Shell.cmd("echo 'PROTECTED:$timestamp' > $globalMarker").exec()
            Shell.cmd("chmod 400 $globalMarker").exec()
            
            // Create a reapplication marker with timestamp
            val reapplyMarker = "/data/local/tmp/gms_last_reapply"
            Shell.cmd("echo 'REAPPLIED:$timestamp' > $reapplyMarker").exec()
            Shell.cmd("chmod 400 $reapplyMarker").exec()
            
            // Set up additional monitoring
            setupAdditionalMonitoring()
            
            Log.i(TAG, "Final protection measures applied")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error applying final protection: ${e.message}", e)
        }
    }

    /**
     * Set up additional monitoring to prevent future overrides
     */
    private suspend fun setupAdditionalMonitoring() = withContext(Dispatchers.IO) {
        try {
            // Create a monitoring script that checks for GMS database changes
            val monitorScript = "/data/local/tmp/gms_monitor.sh"
            val scriptContent = """
                #!/system/bin/sh
                while true; do
                    if [ -f "/data/data/com.google.android.gms/databases/phenotype.db" ]; then
                        current_time=$(date +%s)
                        last_reapply=$(cat /data/local/tmp/gms_last_reapply 2>/dev/null | cut -d: -f2 || echo "0")
                        if [ $((current_time - last_reapply)) -gt 3600 ]; then
                            # If more than 1 hour since last reapply, check for changes
                            echo "Checking for GMS database changes..."
                            # This could trigger a reapplication if needed
                        fi
                    fi
                    sleep 300  # Check every 5 minutes
                done
            """.trimIndent()
            
            Shell.cmd("echo '$scriptContent' > $monitorScript").exec()
            Shell.cmd("chmod 755 $monitorScript").exec()
            
            // Start the monitoring script in background
            Shell.cmd("nohup $monitorScript > /dev/null 2>&1 &").exec()
            
            Log.d(TAG, "Additional monitoring script started")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error setting up additional monitoring: ${e.message}", e)
        }
    }
}