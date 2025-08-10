package ua.polodarb.gmsphixit.core.network

import android.content.Context
import android.util.Log
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Aggressive GMS Network Blocker to prevent server syncs from overriding local flag changes
 * This service attempts to block GMS from communicating with Google servers
 */
class GMSNetworkBlocker(private val context: Context) {
    
    companion object {
        private const val TAG = "GMSNetworkBlocker"
        private const val GMS_PACKAGE = "com.google.android.gms"
        private const val VENDING_PACKAGE = "com.android.vending"
        private const val PHOTOS_PACKAGE = "com.google.android.apps.photos"
        
        // Network domains to block
        private val BLOCKED_DOMAINS = listOf(
            "play.googleapis.com",
            "android.clients.google.com", 
            "gms.googleapis.com",
            "phenotype.googleapis.com",
            "config.googleapis.com",
            "firebase.googleapis.com"
        )
    }
    
    private val scope = CoroutineScope(Dispatchers.IO)
    private var blockingJob: Job? = null
    private var isBlocking = false
    
    /**
     * Start aggressive network blocking for GMS
     */
    fun startBlocking() {
        if (isBlocking) return
        
        isBlocking = true
        blockingJob = scope.launch {
            try {
                Log.i(TAG, "Starting GMS network blocking...")
                
                // Block network access using iptables
                blockNetworkAccess()
                
                // Disable GMS background sync
                disableGMSSync()
                
                // Block specific domains
                blockDomains()
                
                // Monitor and re-apply blocks
                while (isBlocking) {
                    delay(5 * 60 * 1000) // Check every 5 minutes
                    reapplyBlocks()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in network blocking: ${e.message}", e)
            }
        }
    }
    
    /**
     * Stop network blocking
     */
    fun stopBlocking() {
        isBlocking = false
        blockingJob?.cancel()
        
        scope.launch {
            try {
                Log.i(TAG, "Stopping GMS network blocking...")
                
                // Remove iptables rules
                removeNetworkBlocks()
                
                // Re-enable GMS sync
                enableGMSSync()
                
                // Remove domain blocks
                removeDomainBlocks()
                
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping network blocking: ${e.message}", e)
            }
        }
    }
    
    private suspend fun blockNetworkAccess() = withContext(Dispatchers.IO) {
        try {
            // Block GMS network access using iptables
            val commands = listOf(
                "iptables -A OUTPUT -p tcp --dport 443 -m owner --uid-owner $(id -u $GMS_PACKAGE) -j DROP",
                "iptables -A OUTPUT -p tcp --dport 80 -m owner --uid-owner $(id -u $GMS_PACKAGE) -j DROP",
                "iptables -A OUTPUT -p tcp --dport 5228 -m owner --uid-owner $(id -u $GMS_PACKAGE) -j DROP",
                "iptables -A OUTPUT -p tcp --dport 443 -m owner --uid-owner $(id -u $VENDING_PACKAGE) -j DROP",
                "iptables -A OUTPUT -p tcp --dport 80 -m owner --uid-owner $(id -u $VENDING_PACKAGE) -j DROP"
            )
            
            commands.forEach { cmd ->
                Shell.cmd(cmd).exec()
            }
            
            Log.i(TAG, "Network access blocked for GMS packages")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to block network access: ${e.message}", e)
        }
    }
    
    private suspend fun disableGMSSync() = withContext(Dispatchers.IO) {
        try {
            // Disable GMS background sync and auto-update
            val commands = listOf(
                "settings put global package_verifier_enable 0",
                "settings put global package_verifier_user_consent 0",
                "settings put global package_verifier_timeout 0",
                "settings put global package_verifier_verify_adb_installs 0",
                "settings put global package_verifier_including_adb 0",
                "settings put global package_verifier_enable_rollback 0",
                "settings put global package_verifier_rollback_enabled 0"
            )
            
            commands.forEach { cmd ->
                Shell.cmd(cmd).exec()
            }
            
            // Force stop GMS to apply settings
            Shell.cmd("am force-stop $GMS_PACKAGE").exec()
            Shell.cmd("am force-stop $VENDING_PACKAGE").exec()
            
            Log.i(TAG, "GMS sync disabled")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to disable GMS sync: ${e.message}", e)
        }
    }
    
    private suspend fun blockDomains() = withContext(Dispatchers.IO) {
        try {
            // Add blocked domains to hosts file
            val hostsFile = File("/system/etc/hosts")
            if (hostsFile.canWrite()) {
                val blockedEntries = BLOCKED_DOMAINS.joinToString("\n") { "127.0.0.1 $it" }
                Shell.cmd("echo '$blockedEntries' >> /system/etc/hosts").exec()
                Log.i(TAG, "Domains blocked in hosts file")
            } else {
                // Try to remount system as writable
                Shell.cmd("mount -o rw,remount /system").exec()
                if (hostsFile.canWrite()) {
                    val blockedEntries = BLOCKED_DOMAINS.joinToString("\n") { "127.0.0.1 $it" }
                    Shell.cmd("echo '$blockedEntries' >> /system/etc/hosts").exec()
                    Log.i(TAG, "Domains blocked in hosts file after remount")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to block domains: ${e.message}", e)
        }
    }
    
    private suspend fun reapplyBlocks() = withContext(Dispatchers.IO) {
        try {
            // Check if blocks are still active and reapply if needed
            val result = Shell.cmd("iptables -L OUTPUT -n").exec()
            if (!result.out.contains("DROP")) {
                Log.w(TAG, "Network blocks removed, reapplying...")
                blockNetworkAccess()
            }
            
            // Check if GMS is trying to sync
            val gmsProcesses = Shell.cmd("ps | grep $GMS_PACKAGE").exec()
            if (gmsProcesses.out.isNotEmpty()) {
                Log.d(TAG, "GMS processes detected, ensuring sync is disabled")
                disableGMSSync()
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error reapplying blocks: ${e.message}", e)
        }
    }
    
    private suspend fun removeNetworkBlocks() = withContext(Dispatchers.IO) {
        try {
            // Remove iptables rules
            Shell.cmd("iptables -F OUTPUT").exec()
            Log.i(TAG, "Network blocks removed")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to remove network blocks: ${e.message}", e)
        }
    }
    
    private suspend fun enableGMSSync() = withContext(Dispatchers.IO) {
        try {
            // Re-enable GMS sync
            val commands = listOf(
                "settings put global package_verifier_enable 1",
                "settings put global package_verifier_user_consent 1"
            )
            
            commands.forEach { cmd ->
                Shell.cmd(cmd).exec()
            }
            
            Log.i(TAG, "GMS sync re-enabled")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to re-enable GMS sync: ${e.message}", e)
        }
    }
    
    private suspend fun removeDomainBlocks() = withContext(Dispatchers.IO) {
        try {
            // Remove blocked domains from hosts file
            Shell.cmd("sed -i '/127.0.0.1 play.googleapis.com/d' /system/etc/hosts").exec()
            Shell.cmd("sed -i '/127.0.0.1 android.clients.google.com/d' /system/etc/hosts").exec()
            Shell.cmd("sed -i '/127.0.0.1 gms.googleapis.com/d' /system/etc/hosts").exec()
            Shell.cmd("sed -i '/127.0.0.1 phenotype.googleapis.com/d' /system/etc/hosts").exec()
            Shell.cmd("sed -i '/127.0.0.1 config.googleapis.com/d' /system/etc/hosts").exec()
            Shell.cmd("sed -i '/127.0.0.1 firebase.googleapis.com/d' /system/etc/hosts").exec()
            
            Log.i(TAG, "Domain blocks removed")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to remove domain blocks: ${e.message}", e)
        }
    }
}
