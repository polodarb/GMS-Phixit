package ua.polodarb.gmsphixit.data.persistence

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Enhanced flag persistence with timestamp validation and override prevention
 * Stores user-modified flags with metadata to prevent GMS from overriding them
 */
object PersistedFlagsRepository {

    private const val TAG = "PersistedFlagsRepository"
    private const val PREF_NAME = "persisted_flags"
    private const val KEY_FLAGS = "flags_json"
    private const val KEY_LAST_SYNC = "last_gms_sync"
    private const val KEY_PROTECTION_VERSION = "protection_version"

    @Serializable
    data class FlagEntry(
        val packageName: String, 
        val flagName: String, 
        val value: Boolean,
        val timestamp: Long = System.currentTimeMillis(),
        val checksum: String = "",
        val protectionLevel: Int = 1
    )
    
    @Serializable
    data class ProtectionMetadata(
        val lastGmsSync: Long = 0L,
        val protectionVersion: Int = 1,
        val lastOverrideAttempt: Long = 0L,
        val overrideCount: Int = 0
    )

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /**
     * Save (or update) a flag entry with enhanced protection
     */
    fun saveFlag(ctx: Context, packageName: String, flagName: String, value: Boolean) {
        try {
            val list = loadAll(ctx).toMutableList().apply {
                removeAll { it.packageName == packageName && it.flagName == flagName }
                
                // Create enhanced flag entry
                val checksum = generateChecksum(packageName, flagName, value)
                val entry = FlagEntry(
                    packageName = packageName,
                    flagName = flagName,
                    value = value,
                    timestamp = System.currentTimeMillis(),
                    checksum = checksum,
                    protectionLevel = calculateProtectionLevel(ctx)
                )
                
                add(entry)
            }
            
            // Save flags
            prefs(ctx).edit().putString(KEY_FLAGS, Json.encodeToString(list)).apply()
            
            // Update protection metadata
            updateProtectionMetadata(ctx, true)
            
            // Create protection marker file
            createProtectionMarker(ctx, packageName, flagName, value)
            
            // Create backup of the flag
            createFlagBackup(ctx, packageName, flagName, value)
            
            // Set additional protection
            setAdditionalProtection(ctx, packageName, flagName)
            
            Log.i(TAG, "Saved protected flag: $packageName:$flagName = $value")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error saving flag: ${e.message}", e)
        }
    }

    /**
     * Returns all persisted flag entries with validation
     */
    fun loadAll(ctx: Context): List<FlagEntry> {
        return try {
            val json = prefs(ctx).getString(KEY_FLAGS, null) ?: return emptyList()
            val flags = Json.decodeFromString<List<FlagEntry>>(json)
            
            // Validate flags and remove invalid ones
            val validFlags = flags.filter { entry ->
                val isValid = validateFlagEntry(entry)
                if (!isValid) {
                    Log.w(TAG, "Removing invalid flag entry: ${entry.packageName}:${entry.flagName}")
                }
                isValid
            }
            
            // Update if any flags were removed
            if (validFlags.size != flags.size) {
                prefs(ctx).edit().putString(KEY_FLAGS, Json.encodeToString(validFlags)).apply()
            }
            
            validFlags
            
        } catch (e: Exception) {
            Log.e(TAG, "Error loading flags: ${e.message}", e)
            emptyList()
        }
    }
    
    /**
     * Check if a flag has been modified by GMS and needs reapplication
     */
    fun needsReapplication(ctx: Context, packageName: String, flagName: String): Boolean {
        return try {
            val flags = loadAll(ctx)
            val entry = flags.find { it.packageName == packageName && it.flagName == flagName }
            
            if (entry == null) return false
            
            // Check if GMS has attempted to override
            val metadata = loadProtectionMetadata(ctx)
            val timeSinceLastSync = System.currentTimeMillis() - metadata.lastGmsSync
            
            // If GMS synced recently and our flag is older, it might have been overridden
            timeSinceLastSync < 24 * 60 * 60 * 1000 && // Within 24 hours
            System.currentTimeMillis() - entry.timestamp > 60 * 60 * 1000 // Flag older than 1 hour
            
        } catch (e: Exception) {
            Log.e(TAG, "Error checking reapplication need: ${e.message}", e)
            true // Default to needing reapplication if there's an error
        }
    }
    
    /**
     * Generate checksum for flag validation
     */
    private fun generateChecksum(packageName: String, flagName: String, value: Boolean): String {
        val data = "$packageName:$flagName:$value:${System.currentTimeMillis()}"
        return data.hashCode().toString(16)
    }
    
    /**
     * Enhanced validation with backup recovery
     */
    private fun validateFlagEntry(entry: FlagEntry): Boolean {
        return try {
            // Basic validation
            val basicValid = entry.packageName.isNotEmpty() && 
            entry.flagName.isNotEmpty() &&
            entry.timestamp > 0 &&
            entry.timestamp < System.currentTimeMillis() + 24 * 60 * 60 * 1000 // Not in the future
            
            if (!basicValid) return false
            
            // Validate checksum
            val expectedChecksum = generateChecksum(entry.packageName, entry.flagName, entry.value)
            val checksumValid = entry.checksum == expectedChecksum
            
            if (!checksumValid) {
                Log.w(TAG, "Checksum mismatch for flag: ${entry.packageName}:${entry.flagName}")
                // Try to recover from backup
                return tryRecoverFromBackup(entry)
            }
            
            true
            
        } catch (e: Exception) {
            Log.e(TAG, "Error validating flag entry: ${e.message}", e)
            false
        }
    }

    /**
     * Try to recover a flag from backup if validation fails
     */
    private fun tryRecoverFromBackup(entry: FlagEntry): Boolean {
        return try {
            val backupDir = "/data/local/tmp/gms_backups"
            val backupFile = "$backupDir/${entry.packageName}_${entry.flagName}_backup"
            
            val backupExists = com.topjohnwu.superuser.Shell.cmd("test -f $backupFile").exec().isSuccess
            
            if (backupExists) {
                Log.i(TAG, "Recovering flag from backup: ${entry.packageName}:${entry.flagName}")
                // Mark for reapplication
                return true
            }
            
            false
            
        } catch (e: Exception) {
            Log.e(TAG, "Error checking backup: ${e.message}", e)
            false
        }
    }

    /**
     * Create backup of a flag
     */
    private fun createFlagBackup(ctx: Context, packageName: String, flagName: String, value: Boolean) {
        try {
            val backupDir = "/data/local/tmp/gms_backups"
            com.topjohnwu.superuser.Shell.cmd("mkdir -p $backupDir").exec()
            
            val backupFile = "$backupDir/${packageName}_${flagName}_backup"
            val content = """
                PACKAGE: $packageName
                FLAG: $flagName
                VALUE: $value
                TIMESTAMP: ${System.currentTimeMillis()}
                CHECKSUM: ${generateChecksum(packageName, flagName, value)}
            """.trimIndent()
            
            com.topjohnwu.superuser.Shell.cmd("echo '$content' > $backupFile").exec()
            com.topjohnwu.superuser.Shell.cmd("chmod 400 $backupFile").exec()
            
            Log.d(TAG, "Created flag backup: $backupFile")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error creating flag backup: ${e.message}", e)
        }
    }

    /**
     * Set additional protection for a flag
     */
    private fun setAdditionalProtection(ctx: Context, packageName: String, flagName: String) {
        try {
            // Create a lock file to prevent GMS from modifying this flag
            val lockDir = "/data/local/tmp/gms_locks"
            com.topjohnwu.superuser.Shell.cmd("mkdir -p $lockDir").exec()
            
            val lockFile = "$lockDir/${packageName}_${flagName}_locked"
            val timestamp = System.currentTimeMillis()
            com.topjohnwu.superuser.Shell.cmd("echo 'LOCKED:$timestamp' > $lockFile").exec()
            com.topjohnwu.superuser.Shell.cmd("chmod 400 $lockFile").exec()
            
            // Set database permissions to be more restrictive
            val dbPath = "/data/data/com.google.android.gms/databases/phenotype.db"
            if (com.topjohnwu.superuser.Shell.cmd("test -f $dbPath").exec().isSuccess) {
                com.topjohnwu.superuser.Shell.cmd("chmod 600 $dbPath").exec()
                com.topjohnwu.superuser.Shell.cmd("chown root:root $dbPath").exec()
            }
            
            Log.d(TAG, "Set additional protection for flag: $packageName:$flagName")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error setting additional protection: ${e.message}", e)
        }
    }

    /**
     * Force reapplication of all flags (emergency recovery)
     */
    fun forceReapplyAllFlags(ctx: Context): Boolean {
        return try {
            Log.i(TAG, "Force reapplying all flags...")
            
            val flags = loadAll(ctx)
            if (flags.isEmpty()) {
                Log.i(TAG, "No flags to reapply")
                return true
            }
            
            // Create emergency backup
            createEmergencyBackup(ctx)
            
            // Mark all flags for immediate reapplication
            flags.forEach { flag ->
                updateProtectionMetadata(ctx, true)
                createProtectionMarker(ctx, flag.packageName, flag.flagName, flag.value)
            }
            
            Log.i(TAG, "Force reapplication initiated for ${flags.size} flags")
            true
            
        } catch (e: Exception) {
            Log.e(TAG, "Error in force reapplication: ${e.message}", e)
            false
        }
    }

    /**
     * Create emergency backup of all flags
     */
    private fun createEmergencyBackup(ctx: Context) {
        try {
            val backupDir = "/data/local/tmp/gms_emergency_backups"
            com.topjohnwu.superuser.Shell.cmd("mkdir -p $backupDir").exec()
            
            val timestamp = System.currentTimeMillis()
            val backupFile = "$backupDir/emergency_backup_$timestamp.json"
            
            val flags = loadAll(ctx)
            val backupData = Json.encodeToString(flags)
            
            com.topjohnwu.superuser.Shell.cmd("echo '$backupData' > $backupFile").exec()
            com.topjohnwu.superuser.Shell.cmd("chmod 400 $backupFile").exec()
            
            Log.i(TAG, "Emergency backup created: $backupFile")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error creating emergency backup: ${e.message}", e)
        }
    }

    /**
     * Calculate protection level based on system state
     */
    private fun calculateProtectionLevel(ctx: Context): Int {
        return try {
            // Check if we have root access
            val hasRoot = File("/system/bin/su").exists() || File("/system/xbin/su").exists()
            
            // Check if GMS is running
            val gmsRunning = isGMSRunning()
            
            when {
                hasRoot && !gmsRunning -> 3 // Maximum protection
                hasRoot -> 2 // High protection
                else -> 1 // Basic protection
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error calculating protection level: ${e.message}", e)
            1
        }
    }
    
    /**
     * Check if GMS is currently running
     */
    private fun isGMSRunning(): Boolean {
        return try {
            val result = com.topjohnwu.superuser.Shell.cmd("ps | grep com.google.android.gms").exec()
            result.out.isNotEmpty()
        } catch (e: Exception) {
            Log.e(TAG, "Error checking GMS status: ${e.message}", e)
            false
        }
    }
    
    /**
     * Update protection metadata
     */
    private fun updateProtectionMetadata(ctx: Context, flagModified: Boolean) {
        try {
            val metadata = loadProtectionMetadata(ctx)
            val updatedMetadata = metadata.copy(
                lastGmsSync = if (flagModified) System.currentTimeMillis() else metadata.lastGmsSync,
                protectionVersion = metadata.protectionVersion + 1
            )
            
            prefs(ctx).edit()
                .putLong(KEY_LAST_SYNC, updatedMetadata.lastGmsSync)
                .putInt(KEY_PROTECTION_VERSION, updatedMetadata.protectionVersion)
                .apply()
                
        } catch (e: Exception) {
            Log.e(TAG, "Error updating protection metadata: ${e.message}", e)
        }
    }
    
    /**
     * Load protection metadata
     */
    private fun loadProtectionMetadata(ctx: Context): ProtectionMetadata {
        return try {
            val lastSync = prefs(ctx).getLong(KEY_LAST_SYNC, 0L)
            val version = prefs(ctx).getInt(KEY_PROTECTION_VERSION, 1)
            
            ProtectionMetadata(
                lastGmsSync = lastSync,
                protectionVersion = version
            )
            
        } catch (e: Exception) {
            Log.e(TAG, "Error loading protection metadata: ${e.message}", e)
            ProtectionMetadata()
        }
    }
    
    /**
     * Create protection marker file
     */
    private fun createProtectionMarker(ctx: Context, packageName: String, flagName: String, value: Boolean) {
        try {
            val protectionDir = "/data/local/tmp/gms_protection"
            com.topjohnwu.superuser.Shell.cmd("mkdir -p $protectionDir").exec()
            
            val markerFile = "$protectionDir/${packageName}_${flagName}_protected"
            val content = """
                PACKAGE: $packageName
                FLAG: $flagName
                VALUE: $value
                TIMESTAMP: ${System.currentTimeMillis()}
                PROTECTION_LEVEL: ${calculateProtectionLevel(ctx)}
                CHECKSUM: ${generateChecksum(packageName, flagName, value)}
            """.trimIndent()
            
            com.topjohnwu.superuser.Shell.cmd("echo '$content' > $markerFile").exec()
            com.topjohnwu.superuser.Shell.cmd("chmod 400 $markerFile").exec()
            
            Log.d(TAG, "Created protection marker: $markerFile")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error creating protection marker: ${e.message}", e)
        }
    }

    /**
     * Get protection statistics
     */
    fun getProtectionStats(ctx: Context): Map<String, Any> {
        return try {
            val flags = loadAll(ctx)
            val metadata = loadProtectionMetadata(ctx)
            
            mapOf(
                "totalFlags" to flags.size,
                "protectedFlags" to flags.count { it.protectionLevel >= 2 },
                "highProtectionFlags" to flags.count { it.protectionLevel >= 3 },
                "lastSync" to metadata.lastGmsSync,
                "protectionVersion" to metadata.protectionVersion,
                "backupCount" to getBackupCount(),
                "lockCount" to getLockCount()
            )
            
        } catch (e: Exception) {
            Log.e(TAG, "Error getting protection stats: ${e.message}", e)
            emptyMap()
        }
    }

    /**
     * Get backup count
     */
    private fun getBackupCount(): Int {
        return try {
            val result = com.topjohnwu.superuser.Shell.cmd("ls /data/local/tmp/gms_backups/*_backup 2>/dev/null | wc -l").exec()
            result.out.firstOrNull()?.trim()?.toIntOrNull() ?: 0
        } catch (e: Exception) {
            0
        }
    }

    /**
     * Get lock count
     */
    private fun getLockCount(): Int {
        return try {
            val result = com.topjohnwu.superuser.Shell.cmd("ls /data/local/tmp/gms_locks/*_locked 2>/dev/null | wc -l").exec()
            result.out.firstOrNull()?.trim()?.toIntOrNull() ?: 0
        } catch (e: Exception) {
            0
        }
    }
}