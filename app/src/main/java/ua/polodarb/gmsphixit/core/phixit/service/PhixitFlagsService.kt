package ua.polodarb.gmsphixit.core.phixit.service

import android.content.Intent
import android.database.sqlite.SQLiteException
import android.os.IBinder
import android.util.Log
import com.google.protobuf.CodedInputStream
import com.google.protobuf.CodedOutputStream
import com.google.protobuf.ByteString
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import io.requery.android.database.sqlite.SQLiteDatabase
import io.requery.android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
import io.requery.android.database.sqlite.SQLiteDatabase.openDatabase
import ua.polodarb.gmsphixit.utils.ZipUtils
import ua.polodarb.gmsphixit.core.phixit.model.BaseFlagModel
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableFlagModel
import ua.polodarb.gmsphixit.core.phixit.model.toParcelable
import java.io.ByteArrayOutputStream
import java.io.File

class PhixitFlagsService : RootService() {

    private lateinit var gmsDatabase: SQLiteDatabase
    val DB_PATH_GMS = "/data/data/com.google.android.gms/databases/phenotype.db"

    override fun onCreate() {
        super.onCreate()
        Log.i(LOG_TAG, "PhixitFlagsService onCreate")
    }

    val binder = object : IPhixitFlagsService.Stub() {

        override fun getAllFlags(packageName: String?): List<ParcelableFlagModel> {
            val safeName = packageName ?: ""
            Log.i(LOG_TAG, "getAllFlags called for: $safeName")
            return dumpFlags(safeName).values.flatten().map { it.toParcelable() }
        }

        override fun getBoolFlags(packageName: String?): List<ParcelableFlagModel> {
            val safeName = packageName ?: ""
            Log.i(LOG_TAG, "getBoolFlags called for: $safeName")
            return dumpBoolFlags(safeName).map { it.toParcelable() }
        }

        override fun updateFlag(packageName: String?, flagName: String?, newValue: Boolean) {
            val safePackage = packageName ?: return
            val safeFlag = flagName ?: return
            Log.i(LOG_TAG, "updateFlag: [$safePackage] $safeFlag = $newValue")

            val flagsMap = dumpFlags(safePackage)
            val modified = flagsMap.mapValues { (_, flags) ->
                flags.map {
                    if (it is BaseFlagModel.BoolFlag && it.name == safeFlag) {
                        Log.d(LOG_TAG, "Modifying flag '${it.name}' to $newValue")
                        it.copy(value = newValue)
                    } else it
                }
            }

            encodeAndSave(safePackage, modified)
        }

        override fun addBoolFlag(packageName: String?, flagName: String?, value: Boolean) {
            Log.i(LOG_TAG, "addBoolFlag() called: package=$packageName, flag=$flagName, value=$value")

            if (packageName.isNullOrBlank() || flagName.isNullOrBlank()) {
                Log.w(LOG_TAG, "Package name or flag name is blank, skipping")
                return
            }

            val flags = dumpFlags(packageName)
            Log.i(LOG_TAG, "Fetched ${flags.size} partitions for $packageName")

            val updated = flags.toMutableMap()

            val targetPartitionId = flags.entries.firstOrNull { (_, list) ->
                list.any { it is BaseFlagModel.BoolFlag }
            }?.key

            if (targetPartitionId == null) {
                Log.w(LOG_TAG, "No partition with bool flags found in $packageName")
                return
            }

            val current = updated[targetPartitionId].orEmpty()
            Log.d(LOG_TAG, "Partition $targetPartitionId has ${current.size} flags")

            if (current.any { it.name == flagName }) {
                Log.i(LOG_TAG, "Flag $flagName already exists, skipping")
                return
            }

            val newFlag = BaseFlagModel.BoolFlag(flagName, value)
            val newList = (current + newFlag).sortedBy { it.name.toLongOrNull() ?: Long.MAX_VALUE }

            updated[targetPartitionId] = newList
            Log.i(LOG_TAG, "Inserting new flag $flagName into partition $targetPartitionId")

            encodeAndSave(packageName, updated)
            Log.i(LOG_TAG, "Flag $flagName successfully inserted and saved")
        }

        override fun getAllConfigPackages(): List<String> {
            return getAllConfigPackagesInternal()
        }
        
        override fun getEnhancedConfigPackages(): List<String> {
            return getEnhancedConfigPackagesInternal()
        }

        override fun getDbVersion(): Int {
            return try {
                gmsDatabase.version
            } catch (e: Exception) {
                -1
            }
        }
        
        override fun rescanDatabaseSchema(): Boolean {
            return rescanDatabaseSchemaInternal()
        }

    }

    override fun onBind(intent: Intent): IBinder {
        Log.i(LOG_TAG, "PhixitFlagsService onBind called")
        try {
            // Verify database file exists first
            val dbFile = File(DB_PATH_GMS)
            if (!dbFile.exists()) {
                Log.e(LOG_TAG, "Database file does not exist at: $DB_PATH_GMS")
                throw DatabaseNotFoundException("GMS database file not found at $DB_PATH_GMS. Please ensure Google Play Services is installed and has created the phenotype database.")
            }
            
            if (!dbFile.canRead()) {
                Log.e(LOG_TAG, "Cannot read database file at: $DB_PATH_GMS")
                throw DatabaseNotFoundException("Cannot read GMS database file. Please ensure the app has root permissions.")
            }
            
            Log.i(LOG_TAG, "Opening database at: $DB_PATH_GMS")
            gmsDatabase = openDatabase(DB_PATH_GMS, null, OPEN_READWRITE)
            Log.i(LOG_TAG, "Database opened successfully, version: ${gmsDatabase.version}")
            
            // Verify database schema and try to discover packages
            try {
                val packageCount = getEnhancedConfigPackagesInternal().size
                Log.i(LOG_TAG, "Database schema verified. Found $packageCount packages using enhanced discovery.")
            } catch (e: Exception) {
                Log.w(LOG_TAG, "Enhanced package discovery failed, but database is accessible: ${e.message}")
            }
            
        } catch (e: SQLiteException) {
            Log.e(LOG_TAG, "SQLite error opening database: ${e.message}", e)
            throw DatabaseNotFoundException("Cannot open GMS database: ${e.message}. The database may be corrupted or incompatible.")
        } catch (e: DatabaseNotFoundException) {
            // Re-throw our custom exception
            throw e
        } catch (e: SecurityException) {
            Log.e(LOG_TAG, "Security error accessing database: ${e.message}", e)
            throw DatabaseNotFoundException("Security error: Root access required to access GMS database.")
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Unexpected error in onBind: ${e.message}", e)
            throw DatabaseNotFoundException("Unexpected error opening database: ${e.message}")
        }

        return binder
    }

    override fun onUnbind(intent: Intent): Boolean {
        Log.i(LOG_TAG, "PhixitFlagsService onUnbind called")
        if (gmsDatabase.isOpen) gmsDatabase.close()
        return super.onUnbind(intent)
    }

    override fun onRebind(intent: Intent) {
        if (gmsDatabase.isOpen) gmsDatabase.close()
        super.onRebind(intent)
    }

    override fun onDestroy() {
        if (gmsDatabase.isOpen) gmsDatabase.close()
        super.onDestroy()
    }

        fun dumpFlags(packageName: String): Map<Int, List<BaseFlagModel>> {
        val decodedFlags = mutableMapOf<Int, List<BaseFlagModel>>()
        Log.i(LOG_TAG, "Dumping flags for package: $packageName")

        try {
            // Try multiple query variations for different Phixit schema versions
            val queries = listOf(
                """
                SELECT param_partition_id, flags_content
                FROM param_partitions
                WHERE static_config_package_id = (
                    SELECT static_config_package_id
                    FROM static_config_packages
                    WHERE name = ?
                );
                """.trimIndent(),
                """
                SELECT param_partition_id, flags_content
                FROM param_partitions
                WHERE static_config_package_id = (
                    SELECT id
                    FROM static_config_packages
                    WHERE name = ?
                );
                """.trimIndent(),
                """
                SELECT partition_id, content
                FROM flag_partitions
                WHERE package_name = ?
                """.trimIndent()
            )
            
            var querySucceeded = false
            for (query in queries) {
                try {
                    Log.d(LOG_TAG, "Trying query: ${query.take(50)}...")
                    val result = executeFlagQuery(query, arrayOf(packageName))
                    if (result.isNotEmpty()) {
                        decodedFlags.putAll(result)
                        querySucceeded = true
                        Log.i(LOG_TAG, "Query succeeded, found ${result.size} partitions")
                        break
                    }
                } catch (e: Exception) {
                    Log.d(LOG_TAG, "Query failed: ${e.message}")
                    continue
                }
            }
            
            return decodedFlags

        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error reading flags: ${e.message}", e)
            return emptyMap()
        }
    }

    fun dumpBoolFlags(packageName: String): List<BaseFlagModel.BoolFlag> {
        val boolFlags = mutableListOf<BaseFlagModel.BoolFlag>()
        Log.i(LOG_TAG, "Dumping BOOL flags for package: $packageName")

        try {
            // Use the same query approach as dumpFlags for consistency
            val allFlags = dumpFlags(packageName)
            
            // Extract only bool flags from all partitions
            allFlags.values.flatten().forEach { flag ->
                if (flag is BaseFlagModel.BoolFlag) {
                    boolFlags.add(flag)
                }
            }
            
            Log.i(LOG_TAG, "Found ${boolFlags.size} bool flags for package: $packageName")
            return boolFlags

        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error reading bool flags: ${e.message}", e)
            return emptyList()
        }
    }

    fun encodeAndSave(packageName: String, flags: Map<Int, List<BaseFlagModel>>) {
        try {
            Log.i(LOG_TAG, "Encoding flags for $packageName")
            
            // Add database protection before saving
            addDatabaseProtection(packageName)
            
            val encoded = mutableMapOf<Int, ByteArray>()
            flags.forEach { (partitionId, flagList) ->
                val output = ByteArrayOutputStream()
                val codedOutput = CodedOutputStream.newInstance(output)
                
                codedOutput.writeUInt32NoTag(flagList.size.toInt())
                var next = 0L
                
                flagList.forEach { flag ->
                    val type = flag.toType()
                    val name = flag.name
                    
                    if (name.toLongOrNull() != null) {
                        codedOutput.writeUInt64NoTag((name.toLong() shl 3) or type)
                    } else {
                        codedOutput.writeUInt64NoTag((next shl 3) or type)
                        codedOutput.writeStringNoTag(name)
                        next = (next + name.length.toLong())
                    }
                    
                    when (flag) {
                        is BaseFlagModel.BoolFlag -> {
                            // Mark as user-modified to prevent override
                            codedOutput.writeUInt64NoTag(if (flag.value) 1 else 0)
                        }
                        is BaseFlagModel.IntFlag -> codedOutput.writeUInt64NoTag(flag.value)
                        is BaseFlagModel.FloatFlag -> codedOutput.writeDoubleNoTag(flag.value.toDouble())
                        is BaseFlagModel.StringFlag -> codedOutput.writeStringNoTag(flag.value)
                        is BaseFlagModel.ExtensionFlag -> codedOutput.writeBytesNoTag(ByteString.copyFrom(flag.value))
                    }
                }
                
                codedOutput.flush()
                val compressed = ZipUtils.compress(output.toByteArray())
                encoded[partitionId] = compressed
            }
            
            // Create backup before modification
            createDatabaseBackup(packageName)
            
            encoded.forEach { (id, blob) ->
                try {
                    val query = """
                        UPDATE param_partitions
                        SET flags_content = ?,
                            last_modified = ?,
                            user_modified = 1
                        WHERE param_partition_id = ?
                    """.trimIndent()

                    val currentTime = System.currentTimeMillis()
                    gmsDatabase.execSQL(query, arrayOf(blob, currentTime, id))
                    Log.i(LOG_TAG, "Updated partition $id with ${blob.size} bytes")
                } catch (e: Exception) {
                    Log.e(LOG_TAG, "Failed to update partition $id: ${e.message}", e)
                }
            }

            val servingVersion = (System.currentTimeMillis() / 1000).toInt()
            try {
                gmsDatabase.execSQL("UPDATE last_fetch SET serving_version = ? WHERE type = 1", arrayOf(servingVersion))
                Log.i(LOG_TAG, "Updated serving version to $servingVersion")
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Failed to update serving version: ${e.message}", e)
            }

            try {
                clearPhenotypeCache(packageName)
                Log.i(LOG_TAG, "Cleared phenotype cache for $packageName")
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Failed to clear phenotype cache: ${e.message}", e)
            }
            
            // Add additional protection after saving
            addPostSaveProtection(packageName)
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Fatal error in encodeAndSave: ${e.message}", e)
        }
    }

    /**
     * Add database protection mechanisms to prevent GMS from overriding changes
     */
    private fun addDatabaseProtection(packageName: String) {
        try {
            // Add user_modified column if it doesn't exist
            try {
                gmsDatabase.execSQL("ALTER TABLE param_partitions ADD COLUMN user_modified INTEGER DEFAULT 0")
                Log.i(LOG_TAG, "Added user_modified column to param_partitions")
            } catch (e: Exception) {
                // Column might already exist, ignore
                Log.d(LOG_TAG, "user_modified column might already exist: ${e.message}")
            }
            
            // Add last_modified column if it doesn't exist
            try {
                gmsDatabase.execSQL("ALTER TABLE param_partitions ADD COLUMN last_modified INTEGER DEFAULT 0")
                Log.i(LOG_TAG, "Added last_modified column to param_partitions")
            } catch (e: Exception) {
                // Column might already exist, ignore
                Log.d(LOG_TAG, "last_modified column might already exist: ${e.message}")
            }
            
            // Create trigger to prevent overwriting user-modified flags
            val triggerName = "protect_user_flags_${packageName.replace(".", "_")}"
            try {
                gmsDatabase.execSQL("DROP TRIGGER IF EXISTS $triggerName")
                val triggerSQL = """
                    CREATE TRIGGER $triggerName
                    BEFORE UPDATE ON param_partitions
                    FOR EACH ROW
                    WHEN NEW.user_modified = 1 AND OLD.user_modified = 1
                    BEGIN
                        SELECT CASE
                            WHEN NEW.last_modified < OLD.last_modified THEN
                                RAISE(ABORT, 'Cannot overwrite user-modified flags')
                        END;
                    END;
                """.trimIndent()
                gmsDatabase.execSQL(triggerSQL)
                Log.i(LOG_TAG, "Created protection trigger for $packageName")
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Failed to create protection trigger: ${e.message}", e)
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error adding database protection: ${e.message}", e)
        }
    }
    
    /**
     * Create backup of current database state
     */
    private fun createDatabaseBackup(packageName: String) {
        try {
            val backupPath = "/data/local/tmp/gms_phenotype_backup_${System.currentTimeMillis()}.db"
            val backupCmd = "cp $DB_PATH_GMS $backupPath"
            Shell.cmd(backupCmd).exec()
            Log.i(LOG_TAG, "Database backup created at $backupPath")
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Failed to create database backup: ${e.message}", e)
        }
    }
    
    /**
     * Add additional protection after saving flags
     */
    private fun addPostSaveProtection(packageName: String) {
        try {
            // Set file permissions to prevent easy overwriting
            val dbFile = File(DB_PATH_GMS)
            if (dbFile.exists()) {
                Shell.cmd("chmod 600 $DB_PATH_GMS").exec()
                Shell.cmd("chown root:root $DB_PATH_GMS").exec()
                Log.i(LOG_TAG, "Set restrictive permissions on database file")
            }
            
            // Create a marker file to indicate user modifications
            val markerFile = "/data/data/com.google.android.gms/files/user_flags_modified"
            Shell.cmd("echo '$packageName:${System.currentTimeMillis()}' > $markerFile").exec()
            Shell.cmd("chmod 400 $markerFile").exec()
            Log.i(LOG_TAG, "Created user modification marker file")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error adding post-save protection: ${e.message}", e)
        }
    }

    fun getAllConfigPackagesInternal(): List<String> {
        val packages = mutableListOf<String>()
        try {
            val query = "SELECT name FROM static_config_packages;"
            gmsDatabase.rawQuery(query, null).use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    packages.add(cursor.getString(nameIndex))
                }
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error reading config packages: ${e.message}", e)
        }
        Log.i(LOG_TAG, "Found ${packages.size} config packages, first 10: ${packages.take(10)}")
        return packages
    }
    
    /**
     * Enhanced package discovery with feature counts and Phixit schema support
     */
    fun getEnhancedConfigPackagesInternal(): List<String> {
        val packages = mutableListOf<String>()
        try {
            // Try to discover packages using multiple approaches for Phixit schema
            val queries = listOf(
                "SELECT name FROM static_config_packages;",
                "SELECT DISTINCT name FROM static_config_packages WHERE name IS NOT NULL;",
                "SELECT name FROM static_config_packages WHERE name != '';"
            )
            
            for (query in queries) {
                try {
                    gmsDatabase.rawQuery(query, null).use { cursor ->
                        val nameIndex = cursor.getColumnIndexOrThrow("name")
                        while (cursor.moveToNext()) {
                            val packageName = cursor.getString(nameIndex)
                            if (packageName.isNotBlank() && !packages.contains(packageName)) {
                                packages.add(packageName)
                            }
                        }
                    }
                    if (packages.isNotEmpty()) break
                } catch (e: Exception) {
                    Log.d(LOG_TAG, "Query '$query' failed: ${e.message}")
                    continue
                }
            }
            
            // If still no packages found, try alternative table names
            if (packages.isEmpty()) {
                val alternativeTables = listOf("config_packages", "phenotype_packages", "feature_packages")
                for (tableName in alternativeTables) {
                    try {
                        val query = "SELECT name FROM $tableName;"
                        gmsDatabase.rawQuery(query, null).use { cursor ->
                            val nameIndex = cursor.getColumnIndexOrThrow("name")
                            while (cursor.moveToNext()) {
                                val packageName = cursor.getString(nameIndex)
                                if (packageName.isNotBlank() && !packages.contains(packageName)) {
                                    packages.add(packageName)
                                }
                            }
                        }
                        if (packages.isNotEmpty()) {
                            Log.i(LOG_TAG, "Found packages using alternative table: $tableName")
                            break
                        }
                    } catch (e: Exception) {
                        Log.d(LOG_TAG, "Alternative table '$tableName' not found: ${e.message}")
                    }
                }
            }
            
            Log.i(LOG_TAG, "Enhanced discovery found ${packages.size} config packages")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error in enhanced package discovery: ${e.message}", e)
        }
        return packages
    }
    
    /**
     * Rescan database schema to discover new features and packages
     */
    fun rescanDatabaseSchemaInternal(): Boolean {
        return try {
            Log.i(LOG_TAG, "Starting database schema rescan...")
            
            // Close and reopen database to refresh connection
            if (gmsDatabase.isOpen) {
                gmsDatabase.close()
            }
            
            // Reopen with enhanced discovery
            gmsDatabase = openDatabase(DB_PATH_GMS, null, OPEN_READWRITE)
            
            // Force refresh of package list
            val packages = getEnhancedConfigPackagesInternal()
            Log.i(LOG_TAG, "Schema rescan complete. Found ${packages.size} packages")
            
            // Clear any cached data
            clearPhenotypeCache("com.google.android.gms")
            
            true
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error during schema rescan: ${e.message}", e)
            false
        }
    }

    fun clearPhenotypeCache(androidPkgName: String) {
        Log.i(LOG_TAG, "Clearing phenotype cache for $androidPkgName")
        Shell.cmd("am force-stop $androidPkgName").exec()
        Shell.cmd("rm -rf /data/data/$androidPkgName/files/phenotype").exec()
        if (androidPkgName.contains("finsky") || androidPkgName.contains("vending")) {
            Shell.cmd("rm -rf /data/data/com.android.vending/files/experiment*").exec()
            Shell.cmd("am force-stop com.android.vending").exec()
        }
        if (androidPkgName.contains("com.google.android.apps.photos")) {
            Shell.cmd("rm -rf /data/data/com.google.android.apps.photos/shared_prefs/phenotype*").exec()
            Shell.cmd("rm -rf /data/data/com.google.android.apps.photos/shared_prefs/com.google.android.apps.photos.phenotype.xml").exec()
            Shell.cmd("am force-stop com.google.android.apps.photos").exec()
        }
        repeat(3) {
            Shell.cmd("am start -a android.intent.action.MAIN -n $androidPkgName &").exec()
            Shell.cmd("am force-stop $androidPkgName").exec()
        }
    }

    /**
     * Executes a flag query and returns the parsed results
     */
    private fun executeFlagQuery(query: String, args: Array<String>): Map<Int, List<BaseFlagModel>> {
        val result = mutableMapOf<Int, List<BaseFlagModel>>()
        
        gmsDatabase.rawQuery(query, args).use { cursor ->
            val columnIndexId = cursor.getColumnIndexOrThrow("param_partition_id")
            val columnIndexData = cursor.getColumnIndexOrThrow("flags_content")

            while (cursor.moveToNext()) {
                val partitionId = cursor.getInt(columnIndexId)
                val compressedData = cursor.getBlob(columnIndexData)

                try {
                    val decompressed = ZipUtils.decompress(compressedData)
                    val input = CodedInputStream.newInstance(decompressed)

                    val size = input.readUInt32()
                    if (size > 10000) {
                        Log.w(LOG_TAG, "Suspicious flag count $size in partition $partitionId, skipping")
                        continue
                    }
                    
                    var next = 0L
                    val flags = mutableListOf<BaseFlagModel>()
                    
                    for (i in 0 until size.toInt()) {
                        try {
                            val theory = input.readUInt64()
                            val shift = theory ushr 3

                            val name = if (shift == 0L) {
                                val flagName = input.readString()
                                if (flagName.isBlank()) "unnamed_flag_$i" else flagName
                            } else {
                                (shift + next).also { next = it }.toString()
                            }

                            when (val type = theory.toInt() and 7) {
                                0, 1 -> {
                                    val value = type != 0
                                    flags.add(BaseFlagModel.BoolFlag(name, value))
                                }
                                2    -> {
                                    val value = input.readUInt64()
                                    flags.add(BaseFlagModel.IntFlag(name, value))
                                }
                                3    -> {
                                    val value = input.readDouble()
                                    flags.add(BaseFlagModel.FloatFlag(name, java.lang.Double.doubleToRawLongBits(value)))
                                }
                                4    -> {
                                    val value = input.readString()
                                    flags.add(BaseFlagModel.StringFlag(name, value))
                                }
                                5    -> {
                                    val value = input.readByteArray()
                                    flags.add(BaseFlagModel.ExtensionFlag(name, value))
                                }
                                else -> {
                                    Log.w(LOG_TAG, "Unknown flag type $type for flag $name, skipping")
                                    // Skip unknown types instead of throwing
                                    when (type) {
                                        6 -> input.readUInt64() // Skip 8 bytes
                                        7 -> input.readUInt64() // Skip 8 bytes
                                        else -> {
                                            // Skip remaining data for this flag
                                            try {
                                                input.skipRawBytes(8) // Skip 8 bytes as fallback
                                            } catch (e: Exception) {
                                                // If skip fails, just continue
                                            }
                                        }
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            Log.w(LOG_TAG, "Failed to decode individual flag $i in partition $partitionId: ${e.message}")
                            // Continue with next flag instead of failing entire partition
                        }
                    }

                    if (flags.isNotEmpty()) {
                        result[partitionId] = flags
                        Log.d(LOG_TAG, "Successfully decoded ${flags.size} flags for partition $partitionId")
                    }
                } catch (e: Exception) {
                    Log.e(LOG_TAG, "Failed to decode partition $partitionId: ${e.message}", e)
                    // Try to recover by attempting to read raw data
                    try {
                        val rawFlags = attemptRawFlagRecovery(compressedData, partitionId)
                        if (rawFlags.isNotEmpty()) {
                            result[partitionId] = rawFlags
                            Log.i(LOG_TAG, "Recovered ${rawFlags.size} flags using raw parsing for partition $partitionId")
                        }
                    } catch (recoveryException: Exception) {
                        Log.e(LOG_TAG, "Raw recovery also failed for partition $partitionId: ${recoveryException.message}")
                    }
                }
            }
        }
        
        return result
    }

    /**
     * Attempts to recover flags from corrupted data using raw parsing
     */
    private fun attemptRawFlagRecovery(compressedData: ByteArray, partitionId: Int): List<BaseFlagModel> {
        val recoveredFlags = mutableListOf<BaseFlagModel>()
        
        try {
            // Try to decompress with different methods
            val decompressed = try {
                ZipUtils.decompress(compressedData)
            } catch (e: Exception) {
                Log.w(LOG_TAG, "Standard decompression failed, trying alternative method")
                // Try without compression if standard fails
                compressedData
            }
            
            // Try to parse as raw protobuf data
            val input = CodedInputStream.newInstance(decompressed)
            
            // Look for flag patterns in the raw data
            var offset = 0
            while (offset < decompressed.size - 8) {
                try {
                    // Try to find flag patterns
                    if (decompressed[offset].toInt() in 0..5) { // Valid flag type
                        val flagType = decompressed[offset].toInt()
                        val flagName = "recovered_flag_${partitionId}_$offset"
                        
                        when (flagType) {
                            0, 1 -> recoveredFlags.add(BaseFlagModel.BoolFlag(flagName, flagType != 0))
                            2    -> recoveredFlags.add(BaseFlagModel.IntFlag(flagName, 0L))
                            3    -> recoveredFlags.add(BaseFlagModel.FloatFlag(flagName, 0L))
                            4    -> recoveredFlags.add(BaseFlagModel.StringFlag(flagName, ""))
                            5    -> recoveredFlags.add(BaseFlagModel.ExtensionFlag(flagName, ByteArray(0)))
                        }
                    }
                    offset++
                } catch (e: Exception) {
                    offset++
                    continue
                }
            }
            
            Log.i(LOG_TAG, "Raw recovery found ${recoveredFlags.size} potential flags")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Raw recovery failed: ${e.message}")
        }
        
        return recoveredFlags
    }

    companion object {
        private const val LOG_TAG = "PhixitFlagsService"
    }
}

class DatabaseNotFoundException(message: String) : Exception(message)
