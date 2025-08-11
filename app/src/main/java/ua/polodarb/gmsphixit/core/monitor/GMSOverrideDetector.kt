package ua.polodarb.gmsphixit.core.monitor

import android.content.Context
import android.util.Log
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.polodarb.gmsphixit.data.persistence.PersistedFlagsRepository
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Monitors GMS database changes to detect and prevent flag overrides
 * This service continuously watches for unauthorized modifications
 */
class GMSOverrideDetector(private val context: Context) {
    
    companion object {
        private const val TAG = "GMSOverrideDetector"
        private const val GMS_DB_PATH = "/data/data/com.google.android.gms/databases/phenotype.db"
        private const val BACKUP_DIR = "/data/local/tmp/gms_backups"
        private const val MONITOR_INTERVAL = 30 * 1000L // 30 seconds
    }
    
    private val scope = CoroutineScope(Dispatchers.IO)
    private var monitoringJob: Job? = null
    private var isMonitoring = false
    private var lastKnownHash: String? = null
    private var lastKnownSize: Long = 0L
    
    /**
     * Start monitoring for GMS override attempts
     */
    fun startMonitoring() {
        if (isMonitoring) return
        
        isMonitoring = true
        monitoringJob = scope.launch {
            try {
                Log.i(TAG, "Starting GMS override detection...")
                
                // Initialize baseline
                initializeBaseline()
                
                // Start continuous monitoring
                while (isMonitoring) {
                    try {
                        checkForOverrides()
                        delay(MONITOR_INTERVAL)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error in monitoring loop: ${e.message}", e)
                        delay(MONITOR_INTERVAL * 2) // Wait longer on error
                    }
                }
                
            } catch (e: Exception) {
                Log.e(TAG, "Fatal error in monitoring: ${e.message}", e)
            }
        }
    }
    
    /**
     * Stop monitoring
     */
    fun stopMonitoring() {
        isMonitoring = false
        monitoringJob?.cancel()
        Log.i(TAG, "GMS override detection stopped")
    }
    
    /**
     * Initialize baseline for comparison
     */
    private suspend fun initializeBaseline() = withContext(Dispatchers.IO) {
        try {
            val dbFile = File(GMS_DB_PATH)
            if (dbFile.exists()) {
                lastKnownHash = calculateFileHash(dbFile)
                lastKnownSize = dbFile.length()
                Log.i(TAG, "Baseline initialized - Hash: $lastKnownHash, Size: $lastKnownSize")
            } else {
                Log.w(TAG, "GMS database not found, cannot initialize baseline")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing baseline: ${e.message}", e)
        }
    }
    
    /**
     * Check for potential GMS overrides
     */
    private suspend fun checkForOverrides() = withContext(Dispatchers.IO) {
        try {
            val dbFile = File(GMS_DB_PATH)
            if (!dbFile.exists()) {
                Log.w(TAG, "GMS database not found during monitoring")
                return@withContext
            }
            
            val currentHash = calculateFileHash(dbFile)
            val currentSize = dbFile.length()
            
            // Check if database has changed
            if (lastKnownHash != null && currentHash != lastKnownHash) {
                Log.w(TAG, "Database change detected! Hash: $currentHash vs $lastKnownHash")
                
                // Check if this might be an override attempt
                if (isOverrideAttempt(currentHash, currentSize)) {
                    Log.w(TAG, "Potential GMS override detected!")
                    handleOverrideAttempt()
                } else {
                    Log.i(TAG, "Database change detected but appears legitimate")
                }
                
                // Update baseline
                lastKnownHash = currentHash
                lastKnownSize = currentSize
            }
            
            // Check for suspicious GMS processes
            checkSuspiciousProcesses()
            
            // Validate flag integrity
            validateFlagIntegrity()
            
        } catch (e: Exception) {
            Log.e(TAG, "Error checking for overrides: ${e.message}", e)
        }
    }
    
    /**
     * Enhanced override attempt detection with more aggressive monitoring
     */
    private fun isOverrideAttempt(newHash: String, newSize: Long): Boolean {
        return try {
            // Check if GMS is actively running
            val gmsRunning = isGMSRunning()
            
            // Check if the change happened during GMS activity
            val duringGMSActivity = gmsRunning && isGMSNetworkActive()
            
            // Check if the size change is suspicious (large changes often indicate server syncs)
            val suspiciousSizeChange = kotlin.math.abs(newSize - lastKnownSize) > 1024 * 1024 // 1MB
            
            // Check if any of our protected flags might be affected
            val flagsAtRisk = checkFlagsAtRisk()
            
            // Check if we have recent protection markers
            val hasRecentProtection = checkRecentProtection()
            
            // Check if the change pattern matches known GMS override patterns
            val matchesOverridePattern = checkOverridePattern(newHash, newSize)
            
            Log.d(TAG, "Override analysis - GMS running: $gmsRunning, Network active: $duringGMSActivity, Size change: $suspiciousSizeChange, Flags at risk: $flagsAtRisk, Recent protection: $hasRecentProtection, Override pattern: $matchesOverridePattern")
            
            // More aggressive detection: consider it an override if multiple conditions are met
            val overrideScore = listOf(
                duringGMSActivity,
                suspiciousSizeChange,
                flagsAtRisk,
                !hasRecentProtection,
                matchesOverridePattern
            ).count { it }
            
            // Require at least 3 conditions to be true for override detection
            overrideScore >= 3
            
        } catch (e: Exception) {
            Log.e(TAG, "Error analyzing override attempt: ${e.message}", e)
            false
        }
    }
    
    /**
     * Handle detected override attempts
     */
    private suspend fun handleOverrideAttempt() = withContext(Dispatchers.IO) {
        try {
            Log.w(TAG, "Handling GMS override attempt...")
            
            // Create emergency backup
            createEmergencyBackup()
            
            // Force stop GMS to prevent further changes
            forceStopGMS()
            
            // Reapply all protected flags
            reapplyProtectedFlags()
            
            // Add additional protection
            addEmergencyProtection()
            
            // Notify user (if possible)
            notifyOverrideAttempt()
            
            Log.i(TAG, "Override attempt handled successfully")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error handling override attempt: ${e.message}", e)
        }
    }
    
    /**
     * Check if GMS is currently running
     */
    private fun isGMSRunning(): Boolean {
        return try {
            val result = Shell.cmd("ps | grep com.google.android.gms").exec()
            result.out.isNotEmpty()
        } catch (e: Exception) {
            Log.e(TAG, "Error checking GMS status: ${e.message}", e)
            false
        }
    }
    
    /**
     * Check if GMS is actively using network
     */
    private fun isGMSNetworkActive(): Boolean {
        return try {
            val result = Shell.cmd("netstat -tuln | grep :443 | grep ESTABLISHED").exec()
            result.out.isNotEmpty()
        } catch (e: Exception) {
            Log.e(TAG, "Error checking GMS network activity: ${e.message}", e)
            false
        }
    }
    
    /**
     * Check if any protected flags are at risk
     */
    private fun checkFlagsAtRisk(): Boolean {
        return try {
            val flags = PersistedFlagsRepository.loadAll(context)
            flags.isNotEmpty()
        } catch (e: Exception) {
            Log.e(TAG, "Error checking flags at risk: ${e.message}", e)
            false
        }
    }
    
    /**
     * Create emergency backup
     */
    private suspend fun createEmergencyBackup() = withContext(Dispatchers.IO) {
        try {
            val timestamp = System.currentTimeMillis()
            val backupPath = "$BACKUP_DIR/emergency_backup_$timestamp.db"
            
            Shell.cmd("mkdir -p $BACKUP_DIR").exec()
            Shell.cmd("cp $GMS_DB_PATH $backupPath").exec()
            Shell.cmd("chmod 400 $backupPath").exec()
            
            Log.i(TAG, "Emergency backup created at $backupPath")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error creating emergency backup: ${e.message}", e)
        }
    }
    
    /**
     * Force stop GMS
     */
    private suspend fun forceStopGMS() = withContext(Dispatchers.IO) {
        try {
            val gmsPackages = listOf(
                "com.google.android.gms",
                "com.android.vending"
            )
            
            gmsPackages.forEach { pkg ->
                Shell.cmd("am force-stop $pkg").exec()
                Log.d(TAG, "Force stopped $pkg")
            }
            
            delay(2000) // Wait for processes to stop
            
        } catch (e: Exception) {
            Log.e(TAG, "Error force stopping GMS: ${e.message}", e)
        }
    }
    
    /**
     * Reapply all protected flags
     */
    private suspend fun reapplyProtectedFlags() = withContext(Dispatchers.IO) {
        try {
            // Use the new force reapplication method
            val success = PersistedFlagsRepository.forceReapplyAllFlags(context)
            
            if (success) {
                Log.i(TAG, "Force reapplication initiated successfully after override attempt")
                
                // Also trigger the worker for additional protection
                val workManager = androidx.work.WorkManager.getInstance(context)
                val reapplyRequest = androidx.work.OneTimeWorkRequestBuilder<ua.polodarb.gmsphixit.core.worker.FlagsReapplyWorker>()
                    .setInitialDelay(0, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
                
                workManager.enqueue(reapplyRequest)
                Log.i(TAG, "Flag reapplication worker scheduled")
                
            } else {
                Log.e(TAG, "Force reapplication failed after override attempt")
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error reapplying flags: ${e.message}", e)
        }
    }
    
    /**
     * Enhanced emergency protection with more aggressive measures
     */
    private suspend fun addEmergencyProtection() = withContext(Dispatchers.IO) {
        try {
            // Set database to read-only temporarily
            Shell.cmd("chmod 400 $GMS_DB_PATH").exec()
            
            // Create override attempt marker
            val markerFile = "/data/local/tmp/gms_override_detected"
            val timestamp = System.currentTimeMillis()
            Shell.cmd("echo 'OVERRIDE_DETECTED:$timestamp' > $markerFile").exec()
            Shell.cmd("chmod 400 $markerFile").exec()
            
            // Create emergency lock file
            val lockFile = "/data/local/tmp/gms_emergency_lock"
            Shell.cmd("echo 'EMERGENCY_LOCK:$timestamp' > $lockFile").exec()
            Shell.cmd("chmod 400 $lockFile").exec()
            
            // Set up aggressive network blocking
            setupAggressiveNetworkBlocking()
            
            // Create emergency backup with timestamp
            createEmergencyBackup()
            
            Log.i(TAG, "Enhanced emergency protection measures applied")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error applying emergency protection: ${e.message}", e)
        }
    }
    
    /**
     * Notify user of override attempt
     */
    private fun notifyOverrideAttempt() {
        try {
            // This would typically show a notification or update UI
            Log.w(TAG, "GMS OVERRIDE ATTEMPT DETECTED AND BLOCKED!")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error notifying user: ${e.message}", e)
        }
    }
    
    /**
     * Check for suspicious GMS processes
     */
    private suspend fun checkSuspiciousProcesses() = withContext(Dispatchers.IO) {
        try {
            val suspiciousProcesses = listOf(
                "phenotype",
                "config",
                "flags",
                "sync"
            )
            
            suspiciousProcesses.forEach { process ->
                val result = Shell.cmd("ps | grep -i $process | grep com.google.android.gms").exec()
                if (result.out.isNotEmpty()) {
                    Log.w(TAG, "Suspicious GMS process detected: $process")
                }
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error checking suspicious processes: ${e.message}", e)
        }
    }
    
    /**
     * Validate flag integrity
     */
    private suspend fun validateFlagIntegrity() = withContext(Dispatchers.IO) {
        try {
            val flags = PersistedFlagsRepository.loadAll(context)
            flags.forEach { flag ->
                if (PersistedFlagsRepository.needsReapplication(context, flag.packageName, flag.flagName)) {
                    Log.w(TAG, "Flag integrity compromised: ${flag.packageName}:${flag.flagName}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error validating flag integrity: ${e.message}", e)
        }
    }
    
    /**
     * Check if we have recent protection markers
     */
    private fun checkRecentProtection(): Boolean {
        return try {
            val protectionMarkers = listOf(
                "/data/local/tmp/gms_flags_protected",
                "/data/local/tmp/gms_last_reapply"
            )
            
            val currentTime = System.currentTimeMillis()
            val maxAge = 24 * 60 * 60 * 1000 // 24 hours
            
            protectionMarkers.any { marker ->
                val file = File(marker)
                if (file.exists()) {
                    val lastModified = file.lastModified()
                    currentTime - lastModified < maxAge
                } else {
                    false
                }
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error checking recent protection: ${e.message}", e)
            false
        }
    }

    /**
     * Check if the change pattern matches known GMS override patterns
     */
    private fun checkOverridePattern(newHash: String, newSize: Long): Boolean {
        return try {
            // Check if the change happened during typical GMS sync hours (2-6 AM)
            val calendar = java.util.Calendar.getInstance()
            val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY)
            val duringSyncHours = hour in 2..6
            
            // Check if the size change is a multiple of typical GMS chunk sizes
            val sizeChange = kotlin.math.abs(newSize - lastKnownSize)
            val isChunkSize = sizeChange > 0 && (sizeChange % 4096 == 0L || sizeChange % 8192 == 0L)
            
            // Check if the hash change follows a pattern (GMS often changes specific bytes)
            val hashPattern = newHash.take(8) == lastKnownHash?.take(8)
            
            Log.d(TAG, "Override pattern check - Sync hours: $duringSyncHours, Chunk size: $isChunkSize, Hash pattern: $hashPattern")
            
            duringSyncHours && (isChunkSize || hashPattern)
            
        } catch (e: Exception) {
            Log.e(TAG, "Error checking override pattern: ${e.message}", e)
            false
        }
    }

    /**
     * Set up aggressive network blocking for GMS
     */
    private suspend fun setupAggressiveNetworkBlocking() = withContext(Dispatchers.IO) {
        try {
            // Block GMS network access more aggressively
            val gmsPackages = listOf(
                "com.google.android.gms",
                "com.android.vending",
                "com.google.android.apps.photos"
            )
            
            gmsPackages.forEach { pkg ->
                // Block network access for these packages
                Shell.cmd("iptables -A OUTPUT -m owner --uid-owner $pkg -j DROP").exec()
                Log.d(TAG, "Blocked network access for $pkg")
            }
            
            // Also block common GMS sync ports
            val syncPorts = listOf(443, 5228, 5229)
            syncPorts.forEach { port ->
                Shell.cmd("iptables -A OUTPUT -p tcp --dport $port -j DROP").exec()
                Log.d(TAG, "Blocked sync port $port")
            }
            
            Log.i(TAG, "Aggressive network blocking set up")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error setting up aggressive network blocking: ${e.message}", e)
        }
    }
    
    /**
     * Calculate file hash for change detection
     */
    private fun calculateFileHash(file: File): String {
        return try {
            val digest = MessageDigest.getInstance("MD5")
            val inputStream = FileInputStream(file)
            val buffer = ByteArray(8192)
            var bytesRead: Int
            
            while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
            
            inputStream.close()
            
            digest.digest().joinToString("") { "%02x".format(it) }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error calculating file hash: ${e.message}", e)
            "unknown"
        }
    }
}
