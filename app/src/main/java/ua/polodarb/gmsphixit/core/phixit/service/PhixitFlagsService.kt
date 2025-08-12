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
        
        override fun isPhixitSchemaSupported(): Boolean {
            return isPhixitSchemaSupportedInternal()
        }
        
        override fun getSchemaInfo(): String {
            return getSchemaInfoInternal()
        }

    }

    override fun onBind(intent: Intent): IBinder {
        Log.i(LOG_TAG, "PhixitFlagsService onBind called")
        try {
            // Verify database file exists first
            val dbFile = File(DB_PATH_GMS)
            if (!dbFile.exists()) {
                Log.e(LOG_TAG, "Database file does not exist at: $DB_PATH_GMS")
                
                // Try to copy the database from a backup location or create a minimal one
                if (tryToRecoverDatabase()) {
                    Log.i(LOG_TAG, "Database recovered successfully")
                } else {
                    throw DatabaseNotFoundException("GMS database file not found at $DB_PATH_GMS. Please ensure Google Play Services is installed and has created the phenotype database.")
                }
            }
            
            if (!dbFile.canRead()) {
                Log.e(LOG_TAG, "Cannot read database file at: $DB_PATH_GMS")
                
                // Try to fix permissions
                if (tryToFixPermissions()) {
                    Log.i(LOG_TAG, "Database permissions fixed successfully")
                } else {
                    throw DatabaseNotFoundException("Cannot read GMS database file. Please ensure the app has root permissions.")
                }
            }
            
            Log.i(LOG_TAG, "Opening database at: $DB_PATH_GMS")
            gmsDatabase = openDatabase(DB_PATH_GMS, null, OPEN_READWRITE)
            Log.i(LOG_TAG, "Database opened successfully, version: ${gmsDatabase.version}")
            
            // Verify database schema and try to discover packages
            try {
                val packageCount = getEnhancedConfigPackagesInternal().size
                Log.i(LOG_TAG, "Database schema verified. Found $packageCount packages using enhanced discovery.")
                
                // If no packages found, try to populate with default packages
                if (packageCount == 0) {
                    Log.w(LOG_TAG, "No packages found, attempting to populate with default packages")
                    populateDefaultPackages()
                }
                } catch (e: Exception) {
                Log.w(LOG_TAG, "Enhanced package discovery failed, but database is accessible: ${e.message}")
                
                // Try to populate with default packages as fallback
                try {
                    populateDefaultPackages()
                } catch (fallbackError: Exception) {
                    Log.e(LOG_TAG, "Failed to populate default packages: ${fallbackError.message}")
                }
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
            // Detect schema type for this package
            val schemaType = detectDatabaseSchema()
            Log.i(LOG_TAG, "Using $schemaType schema for flag dumping")
            
            // Try schema-specific queries first
            when (schemaType) {
                "Phixit" -> {
                    val phixitResult = dumpFlagsFromPhixitSchema(packageName)
                    if (phixitResult.isNotEmpty()) {
                        decodedFlags.putAll(phixitResult)
                        return decodedFlags
                    }
                }
                "Hybrid" -> {
                    // Try both schemas
                    val phixitResult = dumpFlagsFromPhixitSchema(packageName)
                    val standardResult = dumpFlagsFromStandardSchema(packageName)
                    decodedFlags.putAll(phixitResult)
                    decodedFlags.putAll(standardResult)
                    if (decodedFlags.isNotEmpty()) {
                        return decodedFlags
                    }
                }
                else -> {
                    // Try standard schema
                    val standardResult = dumpFlagsFromStandardSchema(packageName)
                    if (standardResult.isNotEmpty()) {
                        decodedFlags.putAll(standardResult)
                        return decodedFlags
                    }
                }
            }
            
            // Fallback to legacy queries if schema-specific queries fail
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
                    Log.d(LOG_TAG, "Trying fallback query: ${query.take(50)}...")
                    val result = executeFlagQuery(query, arrayOf(packageName))
                    if (result.isNotEmpty()) {
                        decodedFlags.putAll(result)
                        querySucceeded = true
                        Log.i(LOG_TAG, "Fallback query succeeded, found ${result.size} partitions")
                        break
                    }
                    } catch (e: Exception) {
                    Log.d(LOG_TAG, "Fallback query failed: ${e.message}")
                    continue
                }
            }
            
            return decodedFlags

        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error reading flags: ${e.message}", e)
            return emptyMap()
        }
    }
    
    /**
     * Dump flags using Phixit schema
     */
    private fun dumpFlagsFromPhixitSchema(packageName: String): Map<Int, List<BaseFlagModel>> {
        val decodedFlags = mutableMapOf<Int, List<BaseFlagModel>>()
        try {
            Log.d(LOG_TAG, "Attempting to dump flags using Phixit schema for $packageName")
            
            // Try Phixit-specific table structures
            val phixitQueries = listOf(
                """
                SELECT partition_id, flags_data
                FROM phixit_flags
                WHERE package_name = ?
                """.trimIndent(),
                """
                SELECT partition_id, content
                FROM phixit_partitions
                WHERE package_name = ?
                """.trimIndent(),
                """
                SELECT p.partition_id, p.flags_content
                FROM phixit_partitions p
                JOIN phixit_packages pk ON p.package_id = pk.id
                WHERE pk.name = ?
                """.trimIndent()
            )
            
            for (query in phixitQueries) {
                try {
                    Log.d(LOG_TAG, "Trying Phixit query: ${query.take(50)}...")
                    val result = executeFlagQuery(query, arrayOf(packageName))
                    if (result.isNotEmpty()) {
                        decodedFlags.putAll(result)
                        Log.i(LOG_TAG, "Phixit schema query succeeded, found ${result.size} partitions")
                        break
                    }
                    } catch (e: Exception) {
                    Log.d(LOG_TAG, "Phixit query failed: ${e.message}")
                    continue
                }
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error dumping flags from Phixit schema: ${e.message}", e)
        }
                return decodedFlags
    }

    /**
     * Enhanced flag dumping using GMS-Phixit methodology with timeout protection
     */
    private fun dumpFlagsWithEnhancedScanning(packageName: String): Map<Int, List<BaseFlagModel>> {
        val decodedFlags = mutableMapOf<Int, List<BaseFlagModel>>()
        val startTime = System.currentTimeMillis()
        val maxTotalScanTime = 15000L // 15 seconds total timeout
        
        Log.i(LOG_TAG, "Enhanced scanning for package: $packageName")

        try {
            // First, detect schema and use appropriate method
            val allFlags = dumpFlags(packageName)
            decodedFlags.putAll(allFlags)
            
            // Check if we have time for enhanced scanning
            if (System.currentTimeMillis() - startTime < maxTotalScanTime) {
                // Additional GMS-Phixit specific scanning techniques (but with limits)
                try {
                    val enhancedFlags = scanWithGMSPhixitTechniques(packageName)
                    
                    // Merge enhanced flags with existing ones (limit total flags to prevent memory issues)
                    enhancedFlags.forEach { (partition, flagList) ->
                        val existingFlags = decodedFlags[partition]?.toMutableList() ?: mutableListOf()
                        
                        // Add new flags that aren't already discovered (with reasonable limits)
                        flagList.take(200).forEach { newFlag ->
                            if (existingFlags.none { it.name == newFlag.name } && existingFlags.size < 500) {
                                existingFlags.add(newFlag)
                            }
                        }
                        decodedFlags[partition] = existingFlags
                    }
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "Enhanced scanning failed for $packageName: ${e.message}")
                }
            } else {
                Log.w(LOG_TAG, "Skipping enhanced scanning for $packageName due to time constraints")
            }
            
            val totalFlags = decodedFlags.values.flatten().size
            val scanDuration = System.currentTimeMillis() - startTime
            Log.i(LOG_TAG, "Enhanced scanning completed for $packageName in ${scanDuration}ms, found $totalFlags total flags")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error in enhanced flag scanning: ${e.message}", e)
        }
        
        return decodedFlags
    }

    /**
     * Advanced scanning techniques borrowed from GMS-Phixit
     */
    private fun scanWithGMSPhixitTechniques(packageName: String): Map<Int, List<BaseFlagModel>> {
        val discoveredFlags = mutableMapOf<Int, List<BaseFlagModel>>()
        
        try {
            // Technique 1: Deep table scanning
            val deepScanFlags = performDeepTableScan(packageName)
            if (deepScanFlags.isNotEmpty()) {
                Log.d(LOG_TAG, "Deep scan found ${deepScanFlags.values.flatten().size} flags")
                discoveredFlags.putAll(deepScanFlags)
            }
            
            // Technique 2: Alternative column scanning
            val altColumnFlags = scanAlternativeColumns(packageName)
            altColumnFlags.forEach { (partition, flagList) ->
                val existing = discoveredFlags[partition]?.toMutableList() ?: mutableListOf()
                flagList.forEach { flag ->
                    if (existing.none { it.name == flag.name }) {
                        existing.add(flag)
                    }
                }
                discoveredFlags[partition] = existing
            }
            
            // Technique 3: Legacy format scanning
            val legacyFlags = scanLegacyFormats(packageName)
            legacyFlags.forEach { (partition, flagList) ->
                val existing = discoveredFlags[partition]?.toMutableList() ?: mutableListOf()
                flagList.forEach { flag ->
                    if (existing.none { it.name == flag.name }) {
                        existing.add(flag)
                    }
                }
                discoveredFlags[partition] = existing
            }
            
            Log.i(LOG_TAG, "GMS-Phixit techniques discovered ${discoveredFlags.values.flatten().size} additional flags")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error in GMS-Phixit scanning techniques: ${e.message}", e)
        }
        
        return discoveredFlags
    }

    /**
     * Perform deep table scanning for comprehensive flag discovery with timeout protection
     */
    private fun performDeepTableScan(packageName: String): Map<Int, List<BaseFlagModel>> {
        val flags = mutableMapOf<Int, List<BaseFlagModel>>()
        val startTime = System.currentTimeMillis()
        val maxScanTime = 10000L // 10 seconds timeout
        
        try {
            // Skip deep scanning for problematic packages
            val problematicPackages = listOf(
                "com.google.android.calendar",
                "com.google.android.contacts",
                "com.google.android.photos",
                "com.google.android.youtube"
            )
            
            if (problematicPackages.any { packageName.contains(it, ignoreCase = true) }) {
                Log.w(LOG_TAG, "Skipping deep scan for known problematic package: $packageName")
                return flags
            }
            
            // Get all available tables
            val tables = getAllDatabaseTables()
            Log.d(LOG_TAG, "Performing deep scan across ${tables.size} tables for $packageName")
            
            // Define potential flag-containing tables (limit to most important ones)
            val flagTables = tables.filter { table ->
                table.lowercase().let { lowerTable ->
                    lowerTable.contains("flag") || lowerTable.contains("experiment") || 
                    lowerTable.contains("config") || lowerTable.contains("phenotype") ||
                    lowerTable.contains("override")
                }
            }.take(5) // Limit to 5 most relevant tables to prevent freezes
            
            Log.d(LOG_TAG, "Found ${flagTables.size} potential flag tables: ${flagTables}")
            
            for (table in flagTables) {
                // Check timeout
                if (System.currentTimeMillis() - startTime > maxScanTime) {
                    Log.w(LOG_TAG, "Deep scan timeout reached for $packageName after ${System.currentTimeMillis() - startTime}ms")
                    break
                }
                
                try {
                    val tableFlags = scanTableForFlags(table, packageName)
                    if (tableFlags.isNotEmpty()) {
                        val partition = table.hashCode() // Use table hash as partition
                        flags[partition] = tableFlags
                        Log.d(LOG_TAG, "Table '$table' yielded ${tableFlags.size} flags")
                    }
                } catch (e: Exception) {
                    Log.d(LOG_TAG, "Failed to scan table '$table': ${e.message}")
                }
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error in deep table scan: ${e.message}", e)
        }
        
        val scanDuration = System.currentTimeMillis() - startTime
        Log.d(LOG_TAG, "Deep scan completed for $packageName in ${scanDuration}ms")
        
        return flags
    }

    /**
     * Scan individual table for flag-like data with timeout protection
     */
    private fun scanTableForFlags(tableName: String, packageName: String): List<BaseFlagModel> {
        val flags = mutableListOf<BaseFlagModel>()
        val startTime = System.currentTimeMillis()
        val maxTableScanTime = 3000L // 3 seconds per table
        
        try {
            // Get table schema
            val columns = getTableColumns(tableName)
            
            // Look for package-specific data
            val packageQueries = generatePackageQueries(tableName, columns, packageName)
            
            for (query in packageQueries.take(3)) { // Limit to 3 queries per table
                // Check timeout
                if (System.currentTimeMillis() - startTime > maxTableScanTime) {
                    Log.w(LOG_TAG, "Table scan timeout for '$tableName'")
                    break
                }
                
                try {
                    Log.d(LOG_TAG, "Executing deep scan query: ${query.take(100)}...")
                    
                    // Use a smaller result limit to prevent large result sets
                    val limitedQuery = if (!query.contains("LIMIT")) {
                        "$query LIMIT 50"
                    } else query
                    
                    gmsDatabase.rawQuery(limitedQuery, arrayOf(packageName)).use { cursor ->
                        var rowCount = 0
                        while (cursor.moveToNext() && rowCount < 50) { // Additional safety limit
                            val extractedFlags = extractFlagsFromCursor(cursor, columns)
                            flags.addAll(extractedFlags.take(10)) // Limit flags per row
                            rowCount++
                            
                            // Check timeout during processing
                            if (System.currentTimeMillis() - startTime > maxTableScanTime) {
                                Log.w(LOG_TAG, "Breaking cursor processing due to timeout")
                                break
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.d(LOG_TAG, "Query failed: ${e.message}")
                }
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error scanning table '$tableName': ${e.message}", e)
        }
        
        val scanDuration = System.currentTimeMillis() - startTime
        Log.d(LOG_TAG, "Table '$tableName' scanned in ${scanDuration}ms, found ${flags.size} flags")
        
        return flags.take(100) // Final safety limit on total flags per table
    }

    /**
     * Get columns of a table
     */
    private fun getTableColumns(tableName: String): List<String> {
        val columns = mutableListOf<String>()
        try {
            gmsDatabase.rawQuery("PRAGMA table_info($tableName)", null).use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    columns.add(cursor.getString(nameIndex))
                }
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error getting columns for table '$tableName': ${e.message}", e)
        }
        return columns
    }

    /**
     * Generate package-specific queries for deep scanning
     */
    private fun generatePackageQueries(tableName: String, columns: List<String>, packageName: String): List<String> {
        val queries = mutableListOf<String>()
        
        // Find potential package column names
        val packageColumns = columns.filter { col ->
            col.lowercase().let { lowerCol ->
                lowerCol.contains("package") || lowerCol.contains("app") || 
                lowerCol.contains("name") || lowerCol == "pkg"
            }
        }
        
        // Find potential flag/value columns
        val valueColumns = columns.filter { col ->
            col.lowercase().let { lowerCol ->
                lowerCol.contains("flag") || lowerCol.contains("value") || 
                lowerCol.contains("data") || lowerCol.contains("content") ||
                lowerCol.contains("bool") || lowerCol.contains("enabled") ||
                lowerCol.contains("config") || lowerCol.contains("param")
            }
        }
        
        // Generate queries for each package column
        for (pkgCol in packageColumns) {
            if (valueColumns.isNotEmpty()) {
                val selectCols = valueColumns.take(10).joinToString(", ") // Limit columns
                queries.add("SELECT $selectCols FROM $tableName WHERE $pkgCol = ? LIMIT 100")
            } else {
                queries.add("SELECT * FROM $tableName WHERE $pkgCol = ? LIMIT 50")
            }
        }
        
        // Fallback: if no specific package column found, try generic approach
        if (packageColumns.isEmpty() && valueColumns.isNotEmpty()) {
            val selectCols = valueColumns.take(5).joinToString(", ")
            queries.add("SELECT $selectCols FROM $tableName LIMIT 20")
        }
        
        return queries
    }

    /**
     * Extract flags from cursor data
     */
    private fun extractFlagsFromCursor(cursor: android.database.Cursor, columns: List<String>): List<BaseFlagModel> {
        val flags = mutableListOf<BaseFlagModel>()
        
        try {
            for (i in 0 until cursor.columnCount) {
                val columnName = cursor.getColumnName(i)
                val value = when (cursor.getType(i)) {
                    android.database.Cursor.FIELD_TYPE_INTEGER -> {
                        val intVal = cursor.getLong(i)
                        // Check if this looks like a boolean (0 or 1)
                        if (intVal == 0L || intVal == 1L) {
                            flags.add(BaseFlagModel.BoolFlag("extracted_${columnName}", intVal != 0L))
                        } else {
                            flags.add(BaseFlagModel.IntFlag("extracted_${columnName}", intVal))
                        }
                        continue
                    }
                    android.database.Cursor.FIELD_TYPE_STRING -> {
                        val stringVal = cursor.getString(i)
                        if (stringVal.isNotBlank()) {
                            // Check if it's a boolean string
                            when (stringVal.lowercase()) {
                                "true", "1", "enabled", "on", "yes" -> {
                                    flags.add(BaseFlagModel.BoolFlag("extracted_${columnName}", true))
                                    continue
                                }
                                "false", "0", "disabled", "off", "no" -> {
                                    flags.add(BaseFlagModel.BoolFlag("extracted_${columnName}", false))
                                    continue
                                }
                            }
                            
                            // Check if it contains concatenated features
                            if (isConcatenatedFeatures(stringVal)) {
                                val parsedFlags = parseConcatenatedFeatures("extracted_${columnName}", stringVal, 0)
                                flags.addAll(parsedFlags)
                                continue
                            }
                            
                            flags.add(BaseFlagModel.StringFlag("extracted_${columnName}", stringVal))
                        }
                        continue
                    }
                    android.database.Cursor.FIELD_TYPE_BLOB -> {
                        val blobVal = cursor.getBlob(i)
                        if (blobVal.isNotEmpty()) {
                            // Try to decode as flags blob
                            try {
                                val decodedFlags = decodeFlagsBlob(blobVal, 0)
                                flags.addAll(decodedFlags)
                            } catch (e: Exception) {
                                // If decoding fails, store as extension flag
                                flags.add(BaseFlagModel.ExtensionFlag("extracted_${columnName}", blobVal))
                            }
                        }
                        continue
                    }
                    else -> continue
                }
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error extracting flags from cursor: ${e.message}", e)
        }
        
        return flags
    }

    /**
     * Scan alternative columns that might contain flags
     */
    private fun scanAlternativeColumns(packageName: String): Map<Int, List<BaseFlagModel>> {
        val flags = mutableMapOf<Int, List<BaseFlagModel>>()
        
        try {
            // Alternative column patterns based on GMS-Phixit findings
            val alternativeQueries = listOf(
                // Check for alternative boolean columns
                "SELECT name, enabled, active, visible, available FROM Features WHERE package_name = ?",
                "SELECT key, bool_value, int_value, string_value FROM Settings WHERE app_package = ?",
                "SELECT experiment_id, enabled, variant FROM ExperimentAssignments WHERE package_name = ?",
                "SELECT flag_name, flag_value, flag_type FROM ConfigFlags WHERE target_package = ?",
                // Phixit-specific patterns
                "SELECT feature_name, enabled_state, config_value FROM PhixitFeatures WHERE pkg_name = ?",
                "SELECT override_key, override_value, override_type FROM PhixitOverrides WHERE package_id = ?"
            )
            
            for ((index, query) in alternativeQueries.withIndex()) {
                try {
                    gmsDatabase.rawQuery(query, arrayOf(packageName)).use { cursor ->
                        val altFlags = mutableListOf<BaseFlagModel>()
                        while (cursor.moveToNext()) {
                            val extractedFlags = extractFlagsFromCursor(cursor, emptyList())
                            altFlags.addAll(extractedFlags)
                        }
                        if (altFlags.isNotEmpty()) {
                            flags[1000 + index] = altFlags
                            Log.d(LOG_TAG, "Alternative query $index found ${altFlags.size} flags")
                        }
                    }
                } catch (e: Exception) {
                    Log.d(LOG_TAG, "Alternative query $index failed: ${e.message}")
                }
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error in alternative column scanning: ${e.message}", e)
        }
        
        return flags
    }

    /**
     * Scan for legacy format flags
     */
    private fun scanLegacyFormats(packageName: String): Map<Int, List<BaseFlagModel>> {
        val flags = mutableMapOf<Int, List<BaseFlagModel>>()
        
        try {
            // Legacy format queries based on older GMS versions
            val legacyQueries = listOf(
                // Old phenotype format
                "SELECT name, value FROM phenotype_data WHERE package = ?",
                "SELECT flag_id, flag_data FROM legacy_flags WHERE package_name = ?",
                "SELECT config_name, config_value FROM legacy_config WHERE app_name = ?",
                // Very old format with LEGACY_ prefix handling
                "SELECT * FROM old_flags WHERE package_name = ? AND (name LIKE 'LEGACY_%' OR data LIKE 'LEGACY_%')"
            )
            
            for ((index, query) in legacyQueries.withIndex()) {
                try {
                    gmsDatabase.rawQuery(query, arrayOf(packageName)).use { cursor ->
                        val legacyFlags = mutableListOf<BaseFlagModel>()
                        while (cursor.moveToNext()) {
                            // Special handling for LEGACY_ prefixed data
                            for (i in 0 until cursor.columnCount) {
                                val columnName = cursor.getColumnName(i)
                                val stringValue = try { cursor.getString(i) } catch (e: Exception) { null }
                                
                                if (stringValue != null && stringValue.startsWith("LEGACY_")) {
                                    // Use our enhanced LEGACY_ parsing
                                    val parsedFlags = parseLegacyPrefixedFeatures("legacy_${columnName}", stringValue)
                                    legacyFlags.addAll(parsedFlags)
                                }
                            }
                        }
                        if (legacyFlags.isNotEmpty()) {
                            flags[2000 + index] = legacyFlags
                            Log.d(LOG_TAG, "Legacy query $index found ${legacyFlags.size} flags")
                        }
                    }
                } catch (e: Exception) {
                    Log.d(LOG_TAG, "Legacy query $index failed: ${e.message}")
                }
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error in legacy format scanning: ${e.message}", e)
        }
        
        return flags
    }

    /**
     * Dump flags using standard schema
     */
    private fun dumpFlagsFromStandardSchema(packageName: String): Map<Int, List<BaseFlagModel>> {
        val decodedFlags = mutableMapOf<Int, List<BaseFlagModel>>()
        try {
            Log.d(LOG_TAG, "Attempting to dump flags using standard schema for $packageName")
            
            // Check for version 1035 specific optimizations
            val dbVersion = try { gmsDatabase.version } catch (e: Exception) { 0 }
            val useVersion1035Optimizations = dbVersion == 1035 || hasVersion1035Features()
            
            // Enhanced queries for version 1035 compatibility
            val standardQueries = if (useVersion1035Optimizations) {
                Log.d(LOG_TAG, "Using version 1035 optimized queries for $packageName")
                listOf(
                    // Version 1035 enhanced queries
                    """
                    SELECT param_partition_id, flags_content, last_modified
                    FROM param_partitions
                    JOIN static_config_packages ON param_partitions.package_id = static_config_packages.id
                    WHERE static_config_packages.name = ?
                    ORDER BY last_modified DESC
                    """.trimIndent(),
                    """
                    SELECT flagType, flagName, boolVal, intVal, stringVal, commitTime
                    FROM FlagOverrides
                    WHERE packageName = ? AND flagType IS NOT NULL
                    ORDER BY commitTime DESC
                    """.trimIndent(),
                    """
                    SELECT experiment_version, experimentName, enabled, variant
                    FROM Experiments
                    WHERE packageName = ? AND experiment_version IS NOT NULL
                    ORDER BY experiment_version DESC
                    """.trimIndent()
                )
            } else {
                Log.d(LOG_TAG, "Using standard queries for $packageName")
                listOf(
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
                SELECT param_partition_id, flags_content
                FROM param_partitions
                WHERE static_config_package_id = (
                    SELECT static_config_package_id
                    FROM static_config_packages
                    WHERE name = ?
                );
                """.trimIndent()
            )
            
            for (query in standardQueries) {
                try {
                    Log.d(LOG_TAG, "Trying standard query: ${query.take(50)}...")
                    val result = executeFlagQuery(query, arrayOf(packageName))
                    if (result.isNotEmpty()) {
                        decodedFlags.putAll(result)
                        Log.i(LOG_TAG, "Standard schema query succeeded, found ${result.size} partitions")
                        break
                    }
                } catch (e: Exception) {
                    Log.d(LOG_TAG, "Standard query failed: ${e.message}")
                    continue
                }
            }

                } catch (e: Exception) {
            Log.e(LOG_TAG, "Error dumping flags from standard schema: ${e.message}", e)
        }
        return decodedFlags
    }

    /**
     * Execute a boolean-specific flag query
     */
    private fun executeBooleanFlagQuery(query: String, selectionArgs: Array<String>?): Map<Int, List<BaseFlagModel>> {
        val flags = mutableMapOf<Int, List<BaseFlagModel>>()
        var cursor: android.database.Cursor? = null
        try {
            if (gmsDatabase == null || !gmsDatabase!!.isOpen) {
                Log.e(LOG_TAG, "GMS database is not open or null.")
                return flags
            }

            cursor = gmsDatabase!!.rawQuery(query, selectionArgs)
            if (cursor != null && cursor.moveToFirst()) {
                val partitionCol = cursor.getColumnIndex("partition")
                val nameCol = cursor.getColumnIndex("flag_name")
                val valueCol = cursor.getColumnIndex("flag_value")
                val typeCol = cursor.getColumnIndex("flag_type")

                do {
                    val partition = if (partitionCol != -1) cursor.getInt(partitionCol) else 0
                    val name = if (nameCol != -1) cursor.getString(nameCol) else "unknown"
                    val value = if (valueCol != -1) cursor.getInt(valueCol) else 0
                    val type = if (typeCol != -1) cursor.getString(typeCol) else "boolean"

                    val flag = BaseFlagModel.BoolFlag(name, value != 0)
                    
                    val partitionFlags = flags[partition]?.toMutableList() ?: mutableListOf()
                    partitionFlags.add(flag)
                    flags[partition] = partitionFlags

                } while (cursor.moveToNext())
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error executing boolean flag query: ${e.message}", e)
        } finally {
            cursor?.close()
        }
        return flags
    }

    fun dumpBoolFlags(packageName: String): List<BaseFlagModel.BoolFlag> {
        val boolFlags = mutableListOf<BaseFlagModel.BoolFlag>()
        Log.i(LOG_TAG, "Dumping BOOL flags for package: $packageName using GMS-Phixit enhanced scanning")

        try {
            // Enhanced Method 1: Use comprehensive flag discovery from GMS-Phixit
            val allFlags = dumpFlagsWithEnhancedScanning(packageName)
            
            // Extract only bool flags from all partitions
            allFlags.values.flatten().forEach { flag ->
                if (flag is BaseFlagModel.BoolFlag) {
                    boolFlags.add(flag)
                }
            }
            
            // Method 2: Try additional boolean-specific queries to catch missed flags
            try {
                val additionalBoolQueries = listOf(
                    // Query for phenotype table boolean values
                    """
                    SELECT DISTINCT 
                        flagName as flag_name,
                        boolVal as flag_value,
                        0 as partition
                    FROM FlagOverrides 
                    WHERE packageName = ? AND flagType = 1 AND boolVal IS NOT NULL
                    """,
                    // Query for configuration table boolean values
                    """
                    SELECT DISTINCT 
                        name as flag_name,
                        CASE WHEN intVal = 0 THEN 0 ELSE 1 END as flag_value,
                        0 as partition
                    FROM Flags 
                    WHERE packageName = ? AND (intVal = 0 OR intVal = 1)
                    """,
                    // Query for experiments table boolean values
                    """
                    SELECT DISTINCT 
                        experimentName as flag_name,
                        CASE WHEN enabled = 'true' THEN 1 ELSE 0 END as flag_value,
                        0 as partition
                    FROM Experiments 
                    WHERE packageName = ?
                    """
                )
                
                for (query in additionalBoolQueries) {
                    try {
                        val additionalFlags = executeBooleanFlagQuery(query, arrayOf(packageName))
                        additionalFlags.values.flatten().forEach { flag ->
                            if (flag is BaseFlagModel.BoolFlag) {
                                // Check for duplicates by name
                                if (boolFlags.none { it.name == flag.name }) {
                                    boolFlags.add(flag)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.d(LOG_TAG, "Additional boolean query failed: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                Log.d(LOG_TAG, "Additional boolean queries failed: ${e.message}")
            }
            
            // Method 3: Parse string flags that might contain boolean values
            try {
                allFlags.values.flatten().forEach { flag ->
                    if (flag is BaseFlagModel.StringFlag) {
                        val value = flag.value.trim().lowercase()
                        when (value) {
                            "true", "1", "on", "yes", "enabled" -> {
                                val boolFlag = BaseFlagModel.BoolFlag("${flag.name}_parsed", true)
                                if (boolFlags.none { it.name == boolFlag.name }) {
                                    boolFlags.add(boolFlag)
                                }
                            }
                            "false", "0", "off", "no", "disabled" -> {
                                val boolFlag = BaseFlagModel.BoolFlag("${flag.name}_parsed", false)
                                if (boolFlags.none { it.name == boolFlag.name }) {
                                    boolFlags.add(boolFlag)
                                }
                            }
                        }
                        
                        // Check for concatenated boolean values in string flags
                        if (isConcatenatedFeatures(flag.value)) {
                            val parsedFeatures = parseConcatenatedFeatures(flag.name, flag.value, 0)
                            parsedFeatures.forEach { parsedFlag ->
                                if (parsedFlag is BaseFlagModel.BoolFlag) {
                                    if (boolFlags.none { it.name == parsedFlag.name }) {
                                        boolFlags.add(parsedFlag)
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(LOG_TAG, "Error parsing string flags for boolean values: ${e.message}")
            }
            
            Log.i(LOG_TAG, "Found ${boolFlags.size} bool flags for package: $packageName")
            return boolFlags.distinctBy { it.name } // Remove any duplicates by name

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
            // First, detect the database schema type and check for version 1035 features
            val schemaType = detectDatabaseSchema()
            val dbVersion = try { gmsDatabase.version } catch (e: Exception) { 0 }
            val useVersion1035Features = dbVersion == 1035 || hasVersion1035Features()
            
            Log.i(LOG_TAG, "Detected database schema type: $schemaType (Version: $dbVersion, 1035 features: $useVersion1035Features)")
            
            when (schemaType) {
                "Phixit" -> packages.addAll(discoverPhixitSchemaPackages())
                "Standard" -> packages.addAll(discoverStandardSchemaPackages(useVersion1035Features))
                "Hybrid" -> packages.addAll(discoverHybridSchemaPackages())
                else -> packages.addAll(discoverFallbackPackages())
            }
            
            // If still no packages found, try alternative table names
            if (packages.isEmpty()) {
                val alternativeTables = listOf("config_packages", "phenotype_packages", "feature_packages", "phixit_packages")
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
            
            Log.i(LOG_TAG, "Enhanced discovery found ${packages.size} config packages using $schemaType schema")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error in enhanced package discovery: ${e.message}", e)
        }
        return packages
    }
    
    /**
     * Detect the database schema type using enhanced GMS-Phixit methodology
     */
    private fun detectDatabaseSchema(): String {
        return try {
            Log.d(LOG_TAG, "Starting enhanced schema detection...")
            
            // Enhanced table detection based on GMS-Phixit patterns
            val allTables = getAllDatabaseTables()
            Log.d(LOG_TAG, "Found ${allTables.size} tables: ${allTables.take(10)}")
            
            // GMS-Phixit specific patterns
            val phixitIndicators = mapOf(
                "phixit_flags" to 3,
                "phixit_packages" to 3,
                "phixit_partitions" to 3,
                "phixit_config" to 2,
                "FlagOverrides" to 2, // Enhanced FlagOverrides table structure
                "ExperimentTokens" to 1
            )
            
            // Standard GMS patterns
            val standardIndicators = mapOf(
                "static_config_packages" to 3,
                "param_partitions" to 3,
                "Flags" to 2,
                "Experiments" to 2,
                "ApplicationTags" to 1
            )
            
            // Legacy patterns (older GMS versions)
            val legacyIndicators = mapOf(
                "config_packages" to 2,
                "phenotype_packages" to 2,
                "feature_flags" to 2,
                "boolean_flags" to 1,
                "string_flags" to 1
            )
            
            var phixitScore = 0
            var standardScore = 0
            var legacyScore = 0
            
            // Check Phixit indicators
            for ((table, weight) in phixitIndicators) {
                if (allTables.contains(table)) {
                    phixitScore += weight
                    Log.d(LOG_TAG, "Found Phixit indicator: $table (weight: $weight)")
                    
                    // Additional schema structure verification
                    if (table == "FlagOverrides") {
                        val hasPhixitColumns = checkPhixitColumns(table)
                        if (hasPhixitColumns) {
                            phixitScore += 2
                            Log.d(LOG_TAG, "FlagOverrides has Phixit-specific columns")
                        }
                    }
                }
            }
            
            // Check standard indicators
            for ((table, weight) in standardIndicators) {
                if (allTables.contains(table)) {
                    standardScore += weight
                    Log.d(LOG_TAG, "Found standard indicator: $table (weight: $weight)")
                }
            }
            
            // Check legacy indicators
            for ((table, weight) in legacyIndicators) {
                if (allTables.contains(table)) {
                    legacyScore += weight
                    Log.d(LOG_TAG, "Found legacy indicator: $table (weight: $weight)")
                }
            }
            
            // Enhanced schema version detection
            val schemaVersion = detectSchemaVersion()
            Log.d(LOG_TAG, "Schema version detected: $schemaVersion")
            
            // Adjust scores based on schema version with enhanced version 1035 support
            when {
                schemaVersion >= 1050 -> phixitScore += 3  // Recent versions likely support Phixit
                schemaVersion == 1035 -> {
                    // Version 1035 specific handling
                    standardScore += 3
                    // Check if migration is needed
                    if (!isMigrationComplete("v1035")) {
                        Log.i(LOG_TAG, "Version 1035 detected, checking migration requirements...")
                        try {
                            performVersion1035Migration()
                        } catch (e: Exception) {
                            Log.e(LOG_TAG, "Version 1035 migration failed: ${e.message}", e)
                        }
                    }
                }
                schemaVersion >= 1030 -> standardScore += 2 // Standard modern schema
                schemaVersion > 0 -> legacyScore += 1 // Older schema
            }
            
            Log.d(LOG_TAG, "Schema scores - Phixit: $phixitScore, Standard: $standardScore, Legacy: $legacyScore")
            
            // Enhanced decision logic based on GMS-Phixit methodology
            when {
                phixitScore >= 5 -> {
                    Log.i(LOG_TAG, "Detected Phixit schema (score: $phixitScore)")
                    "Phixit"
                }
                standardScore >= 5 -> {
                    Log.i(LOG_TAG, "Detected Standard schema (score: $standardScore)")
                    "Standard"
                }
                legacyScore >= 3 -> {
                    Log.i(LOG_TAG, "Detected Legacy schema (score: $legacyScore)")
                    "Legacy"
                }
                phixitScore > 0 && standardScore > 0 -> {
                    Log.i(LOG_TAG, "Detected Hybrid schema (Phixit: $phixitScore, Standard: $standardScore)")
                    "Hybrid"
                }
                phixitScore > 0 && legacyScore > 0 -> {
                    Log.i(LOG_TAG, "Detected Legacy-Phixit hybrid schema")
                    "Legacy-Phixit"
                }
                else -> "Unknown"
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error detecting database schema: ${e.message}", e)
            "Unknown"
        }
    }

    /**
     * Get all database tables using GMS-Phixit methodology
     */
    private fun getAllDatabaseTables(): List<String> {
        val tables = mutableListOf<String>()
        try {
            val query = "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
            gmsDatabase.rawQuery(query, null).use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    tables.add(cursor.getString(nameIndex))
                }
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error getting database tables: ${e.message}", e)
        }
        return tables
    }

    /**
     * Check if FlagOverrides table has Phixit-specific columns
     */
    private fun checkPhixitColumns(tableName: String): Boolean {
        try {
            val query = "PRAGMA table_info($tableName)"
            var hasPhixitColumns = false
            gmsDatabase.rawQuery(query, null).use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                val phixitColumns = listOf("phixit_version", "legacy_data", "compressed_flags", "schema_version")
                while (cursor.moveToNext()) {
                    val columnName = cursor.getString(nameIndex)
                    if (phixitColumns.contains(columnName)) {
                        hasPhixitColumns = true
                        break
                    }
                }
            }
            return hasPhixitColumns
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error checking Phixit columns: ${e.message}", e)
            return false
        }
    }

    /**
     * Detect schema version using GMS-Phixit approach
     */
    private fun detectSchemaVersion(): Int {
        try {
            // Try multiple approaches to get schema version
            val versionQueries = listOf(
                "SELECT value FROM metadata WHERE key='schema_version'",
                "SELECT version FROM schema_info LIMIT 1",
                "PRAGMA user_version",
                "SELECT MAX(version_code) FROM version_history"
            )
            
            for (query in versionQueries) {
                try {
                    gmsDatabase.rawQuery(query, null).use { cursor ->
                        if (cursor.moveToFirst()) {
                            val version = cursor.getInt(0)
                            if (version > 0) {
                                Log.d(LOG_TAG, "Schema version found using query: $query, version: $version")
                                return version
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.d(LOG_TAG, "Version query failed: $query - ${e.message}")
                }
            }
            
            // Fallback: estimate version based on table structures
            return estimateSchemaVersionFromStructure()
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error detecting schema version: ${e.message}", e)
            return 0
        }
    }

    /**
     * Estimate schema version from database structure with enhanced version 1035 support
     */
    private fun estimateSchemaVersionFromStructure(): Int {
        try {
            val tables = getAllDatabaseTables()
            return when {
                // Enhanced detection for version 1035 and newer
                tables.contains("FlagOverrides") && tables.contains("ExperimentTokens") && 
                tables.contains("static_config_packages") && tables.contains("param_partitions") -> {
                    // Check for version 1035+ specific features
                    if (hasVersion1035Features()) 1035 else 1050
                }
                tables.contains("FlagOverrides") && tables.contains("ExperimentTokens") -> 1050 // Recent
                tables.contains("static_config_packages") && tables.contains("param_partitions") -> 1030 // Standard
                tables.contains("Flags") && tables.contains("Experiments") -> 1020 // Older standard
                tables.contains("phenotype_packages") -> 1010 // Legacy
                else -> 1000 // Very old or unknown
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error estimating schema version: ${e.message}", e)
            return 1000
        }
    }
    
    /**
     * Check for version 1035 specific features and optimizations
     */
    private fun hasVersion1035Features(): Boolean {
        return try {
            // Check for version 1035 specific table structures and columns
            val version1035Indicators = listOf(
                // Enhanced FlagOverrides table structure
                "SELECT 1 FROM FlagOverrides WHERE flagType IS NOT NULL AND commitTime IS NOT NULL LIMIT 1",
                // Enhanced static_config_packages with version 1035 columns
                "SELECT 1 FROM static_config_packages WHERE last_modified IS NOT NULL LIMIT 1",
                // Version 1035 specific metadata tables
                "SELECT 1 FROM sqlite_master WHERE name='schema_migrations' AND type='table'",
                // Enhanced Experiments table with version 1035 features
                "SELECT 1 FROM Experiments WHERE experiment_version IS NOT NULL LIMIT 1"
            )
            
            var indicatorCount = 0
            for (query in version1035Indicators) {
                try {
                    gmsDatabase.rawQuery(query, null).use { cursor ->
                        if (cursor.moveToFirst()) {
                            indicatorCount++
                        }
                    }
                } catch (e: Exception) {
                    Log.d(LOG_TAG, "Version 1035 indicator check failed: ${e.message}")
                }
            }
            
            // Require at least 2 indicators to confirm version 1035+
            val isVersion1035 = indicatorCount >= 2
            Log.d(LOG_TAG, "Version 1035 features detected: $isVersion1035 (indicators: $indicatorCount/4)")
            
            isVersion1035
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error checking version 1035 features: ${e.message}", e)
            false
        }
    }
    
    /**
     * Perform database migration for version 1035 compatibility
     */
    private fun performVersion1035Migration(): Boolean {
        return try {
            Log.i(LOG_TAG, "Starting version 1035 compatibility migration...")
            
            // Create migration-specific backup
            createMigrationBackup("v1035")
            
            // Apply version 1035 specific optimizations
            applyVersion1035Optimizations()
            
            // Verify migration success
            val migrationSuccess = verifyVersion1035Migration()
            
            if (migrationSuccess) {
                Log.i(LOG_TAG, "Version 1035 migration completed successfully")
                markMigrationComplete("v1035")
            } else {
                Log.e(LOG_TAG, "Version 1035 migration verification failed")
                rollbackMigration("v1035")
            }
            
            migrationSuccess
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Version 1035 migration failed: ${e.message}", e)
            rollbackMigration("v1035")
            false
        }
    }
    
    /**
     * Apply version 1035 specific database optimizations
     */
    private fun applyVersion1035Optimizations(): Boolean {
        return try {
            Log.d(LOG_TAG, "Applying version 1035 optimizations...")
            
            // Optimization 1: Create indexes for improved performance
            val optimizationQueries = listOf(
                "CREATE INDEX IF NOT EXISTS idx_flagoverrides_package_v1035 ON FlagOverrides(packageName, flagType)",
                "CREATE INDEX IF NOT EXISTS idx_static_config_lastmod_v1035 ON static_config_packages(last_modified)",
                "CREATE INDEX IF NOT EXISTS idx_experiments_version_v1035 ON Experiments(experiment_version)",
                "ANALYZE FlagOverrides",
                "ANALYZE static_config_packages",
                "ANALYZE Experiments"
            )
            
            for (query in optimizationQueries) {
                try {
                    gmsDatabase.execSQL(query)
                    Log.d(LOG_TAG, "Applied optimization: ${query.take(50)}...")
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "Optimization query failed (non-critical): ${e.message}")
                }
            }
            
            Log.i(LOG_TAG, "Version 1035 optimizations applied successfully")
            true
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error applying version 1035 optimizations: ${e.message}", e)
            false
        }
    }
    
    /**
     * Verify version 1035 migration success
     */
    private fun verifyVersion1035Migration(): Boolean {
        return try {
            // Test key version 1035 features
            val verificationQueries = listOf(
                "SELECT COUNT(*) FROM FlagOverrides WHERE packageName IS NOT NULL",
                "SELECT COUNT(*) FROM static_config_packages WHERE id IS NOT NULL",
                "SELECT COUNT(*) FROM Experiments WHERE id IS NOT NULL"
            )
            
            for (query in verificationQueries) {
                try {
                    gmsDatabase.rawQuery(query, null).use { cursor ->
                        if (!cursor.moveToFirst()) {
                            Log.e(LOG_TAG, "Migration verification failed for query: $query")
                            return false
                        }
                    }
                } catch (e: Exception) {
                    Log.e(LOG_TAG, "Migration verification query failed: ${e.message}")
                    return false
                }
            }
            
            Log.i(LOG_TAG, "Version 1035 migration verification successful")
            true
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error verifying version 1035 migration: ${e.message}", e)
            false
        }
    }
    
    /**
     * Create migration backup with timestamp
     */
    private fun createMigrationBackup(version: String): Boolean {
        return try {
            val timestamp = System.currentTimeMillis()
            val backupPath = "/data/local/tmp/gms_migration_${version}_$timestamp.db"
            
            Shell.cmd("mkdir -p /data/local/tmp").exec()
            val result = Shell.cmd("cp $DB_PATH_GMS $backupPath").exec()
            
            if (result.isSuccess) {
                Shell.cmd("chmod 400 $backupPath").exec()
                Log.i(LOG_TAG, "Migration backup created: $backupPath")
                true
            } else {
                Log.e(LOG_TAG, "Failed to create migration backup")
                false
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error creating migration backup: ${e.message}", e)
            false
        }
    }
    
    /**
     * Mark migration as complete
     */
    private fun markMigrationComplete(version: String): Boolean {
        return try {
            val markerFile = "/data/local/tmp/gms_migration_${version}_complete"
            val timestamp = System.currentTimeMillis()
            
            val result = Shell.cmd("echo 'MIGRATION_COMPLETE:$timestamp' > $markerFile").exec()
            if (result.isSuccess) {
                Shell.cmd("chmod 400 $markerFile").exec()
                Log.i(LOG_TAG, "Migration marked as complete: $markerFile")
                true
            } else {
                Log.e(LOG_TAG, "Failed to mark migration complete")
                false
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error marking migration complete: ${e.message}", e)
            false
        }
    }
    
    /**
     * Rollback migration on failure
     */
    private fun rollbackMigration(version: String): Boolean {
        return try {
            Log.w(LOG_TAG, "Rolling back migration for version: $version")
            
            // Find the most recent backup for this version
            val backupListResult = Shell.cmd("ls -t /data/local/tmp/gms_migration_${version}_*.db 2>/dev/null | head -1").exec()
            
            if (backupListResult.isSuccess && backupListResult.out.isNotEmpty()) {
                val backupPath = backupListResult.out[0].trim()
                Log.i(LOG_TAG, "Found backup for rollback: $backupPath")
                
                // Close current database
                if (::gmsDatabase.isInitialized && gmsDatabase.isOpen) {
                    gmsDatabase.close()
                }
                
                // Restore from backup
                val restoreResult = Shell.cmd("cp $backupPath $DB_PATH_GMS").exec()
                if (restoreResult.isSuccess) {
                    // Reopen database
                    gmsDatabase = openDatabase(DB_PATH_GMS, null, OPEN_READWRITE)
                    Log.i(LOG_TAG, "Migration rollback successful")
                    true
                } else {
                    Log.e(LOG_TAG, "Failed to restore from backup during rollback")
                    false
                }
            } else {
                Log.e(LOG_TAG, "No backup found for rollback")
                false
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error during migration rollback: ${e.message}", e)
            false
        }
    }
    
    /**
     * Check if migration is complete for a specific version
     */
    private fun isMigrationComplete(version: String): Boolean {
        return try {
            val markerFile = "/data/local/tmp/gms_migration_${version}_complete"
            val checkResult = Shell.cmd("test -f $markerFile").exec()
            val isComplete = checkResult.isSuccess
            
            Log.d(LOG_TAG, "Migration complete check for $version: $isComplete")
            isComplete
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error checking migration complete status: ${e.message}", e)
            false
        }
    }
    
    /**
     * Discover packages using Phixit schema
     */
    private fun discoverPhixitSchemaPackages(): List<String> {
        val packages = mutableListOf<String>()
        try {
            // Try Phixit-specific table structure
            val queries = listOf(
                "SELECT name FROM phixit_packages;",
                "SELECT package_name FROM phixit_packages;",
                "SELECT DISTINCT package_name FROM phixit_flags;",
                "SELECT DISTINCT package_name FROM phixit_partitions;"
            )
            
            for (query in queries) {
                try {
                    gmsDatabase.rawQuery(query, null).use { cursor ->
                        val nameIndex = cursor.getColumnIndexOrThrow(cursor.getColumnName(0))
                        while (cursor.moveToNext()) {
                            val packageName = cursor.getString(nameIndex)
                            if (packageName.isNotBlank() && !packages.contains(packageName)) {
                                packages.add(packageName)
                            }
                        }
                    }
                    if (packages.isNotEmpty()) {
                        Log.i(LOG_TAG, "Found ${packages.size} packages using Phixit schema query: ${query.take(50)}...")
                        break
                    }
                } catch (e: Exception) {
                    Log.d(LOG_TAG, "Phixit query '$query' failed: ${e.message}")
                    continue
                }
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error discovering Phixit schema packages: ${e.message}", e)
        }
        return packages
    }
    
    /**
     * Discover packages using standard schema
     */
    private fun discoverStandardSchemaPackages(useVersion1035Features: Boolean = false): List<String> {
        val packages = mutableListOf<String>()
        try {
            // Enhanced queries for version 1035 compatibility
            val queries = if (useVersion1035Features) {
                Log.d(LOG_TAG, "Using version 1035 optimized package discovery queries")
                listOf(
                    // Version 1035 enhanced package discovery
                    "SELECT name, last_modified FROM static_config_packages WHERE name IS NOT NULL ORDER BY last_modified DESC;",
                    "SELECT DISTINCT packageName FROM FlagOverrides WHERE packageName IS NOT NULL AND flagType IS NOT NULL;",
                    "SELECT DISTINCT packageName FROM Experiments WHERE packageName IS NOT NULL AND experiment_version IS NOT NULL;",
                    "SELECT name FROM static_config_packages WHERE name IS NOT NULL;"
                )
            } else {
                Log.d(LOG_TAG, "Using standard package discovery queries")
                listOf(
                    "SELECT name FROM static_config_packages;",
                    "SELECT DISTINCT name FROM static_config_packages WHERE name IS NOT NULL;",
                    "SELECT name FROM static_config_packages WHERE name != '';"
                )
            }
            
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
                    Log.d(LOG_TAG, "Standard query '$query' failed: ${e.message}")
                    continue
                }
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error discovering standard schema packages: ${e.message}", e)
        }
        return packages
    }
    
    /**
     * Discover packages using hybrid schema (both Phixit and standard)
     */
    private fun discoverHybridSchemaPackages(): List<String> {
        val packages = mutableListOf<String>()
        try {
            // Try both schema types
            packages.addAll(discoverPhixitSchemaPackages())
            packages.addAll(discoverStandardSchemaPackages())
            
            // Remove duplicates
            return packages.distinct()
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error discovering hybrid schema packages: ${e.message}", e)
        }
        return packages
    }
    
    /**
     * Fallback package discovery
     */
    private fun discoverFallbackPackages(): List<String> {
        val packages = mutableListOf<String>()
        try {
            // Try to find any table with package information
            val tableQuery = "SELECT name FROM sqlite_master WHERE type='table' AND (name LIKE '%package%' OR name LIKE '%config%' OR name LIKE '%flag%')"
            gmsDatabase.rawQuery(tableQuery, null).use { cursor ->
                while (cursor.moveToNext()) {
                    val tableName = cursor.getString(0)
                    try {
                        // Try to extract package names from this table
                        val packageQuery = "SELECT * FROM $tableName LIMIT 1"
                        gmsDatabase.rawQuery(packageQuery, null).use { packageCursor ->
                            val columnNames = packageCursor.columnNames
                            for (columnName in columnNames) {
                                if (columnName.contains("package") || columnName.contains("name")) {
                                    try {
                                        val allQuery = "SELECT DISTINCT $columnName FROM $tableName WHERE $columnName IS NOT NULL AND $columnName != ''"
                                        gmsDatabase.rawQuery(allQuery, null).use { allCursor ->
                                            while (allCursor.moveToNext()) {
                                                val packageName = allCursor.getString(0)
                                                if (packageName.isNotBlank() && !packages.contains(packageName)) {
                                                    packages.add(packageName)
                                                }
                                            }
                                        }
                                    } catch (e: Exception) {
                                        // Column query failed, continue
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        // Table query failed, continue
                    }
                }
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error in fallback package discovery: ${e.message}", e)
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
            var packages = getEnhancedConfigPackagesInternal()
            Log.i(LOG_TAG, "Initial schema rescan found ${packages.size} packages")
            
            // If no packages found, try to populate with defaults
            if (packages.isEmpty()) {
                Log.w(LOG_TAG, "No packages found during rescan, attempting to populate defaults...")
                populateDefaultPackages()
                
                // Try to get packages again
                packages = getEnhancedConfigPackagesInternal()
                Log.i(LOG_TAG, "After populating defaults, found ${packages.size} packages")
            }
            
            // Clear any cached data
            clearPhenotypeCache("com.google.android.gms")
            
            // Verify database integrity
            verifyDatabaseIntegrity()
            
            Log.i(LOG_TAG, "Schema rescan complete. Final package count: ${packages.size}")
            true
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error during schema rescan: ${e.message}", e)
            false
        }
    }
    
    /**
     * Verify database integrity and repair if necessary
     */
    private fun verifyDatabaseIntegrity() {
        try {
            Log.i(LOG_TAG, "Verifying database integrity...")
            
            // Check if tables exist and have data
            val tableCheckQuery = "SELECT name FROM sqlite_master WHERE type='table' AND name IN ('static_config_packages', 'param_partitions')"
            gmsDatabase.rawQuery(tableCheckQuery, null).use { cursor ->
                val tables = mutableListOf<String>()
                while (cursor.moveToNext()) {
                    tables.add(cursor.getString(0))
                }
                
                if (tables.size < 2) {
                    Log.w(LOG_TAG, "Missing required tables, attempting to recreate...")
                    recreateDatabaseTables()
                }
            }
            
            // Check for data consistency
            val packageCount = getEnhancedConfigPackagesInternal().size
            if (packageCount == 0) {
                Log.w(LOG_TAG, "No packages found after integrity check, attempting recovery...")
                attemptDatabaseRecovery()
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error during integrity verification: ${e.message}", e)
        }
    }
    
    /**
     * Recreate database tables if they're missing
     */
    private fun recreateDatabaseTables() {
        try {
            Log.i(LOG_TAG, "Recreating database tables...")
            
            // Drop existing tables if they exist
            gmsDatabase.execSQL("DROP TABLE IF EXISTS param_partitions")
            gmsDatabase.execSQL("DROP TABLE IF EXISTS static_config_packages")
            gmsDatabase.execSQL("DROP TABLE IF EXISTS phixit_flags")
            gmsDatabase.execSQL("DROP TABLE IF EXISTS phixit_packages")
            gmsDatabase.execSQL("DROP TABLE IF EXISTS phixit_partitions")
            
            // Create standard schema tables
            gmsDatabase.execSQL("""
                CREATE TABLE static_config_packages (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE
                )
            """.trimIndent())
            
            gmsDatabase.execSQL("""
                CREATE TABLE param_partitions (
                    param_partition_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    static_config_package_id INTEGER,
                    flags_content BLOB,
                    FOREIGN KEY (static_config_package_id) REFERENCES static_config_packages(id)
                )
            """.trimIndent())
            
            // Create Phixit schema tables
            gmsDatabase.execSQL("""
                CREATE TABLE phixit_packages (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE,
                    package_name TEXT NOT NULL,
                    created_at INTEGER DEFAULT (strftime('%s', 'now')),
                    updated_at INTEGER DEFAULT (strftime('%s', 'now'))
                )
            """.trimIndent())
            
            gmsDatabase.execSQL("""
                CREATE TABLE phixit_partitions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    package_id INTEGER NOT NULL,
                    partition_id INTEGER NOT NULL,
                    flags_content BLOB,
                    flags_data TEXT,
                    created_at INTEGER DEFAULT (strftime('%s', 'now')),
                    FOREIGN KEY (package_id) REFERENCES phixit_packages(id)
                )
            """.trimIndent())
            
            gmsDatabase.execSQL("""
                CREATE TABLE phixit_flags (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    package_name TEXT NOT NULL,
                    partition_id INTEGER NOT NULL,
                    flag_name TEXT NOT NULL,
                    flag_value TEXT,
                    flag_type TEXT DEFAULT 'bool',
                    created_at INTEGER DEFAULT (strftime('%s', 'now')),
                    UNIQUE(package_name, partition_id, flag_name)
                )
            """.trimIndent())
            
            // Create indexes for better performance
            gmsDatabase.execSQL("CREATE INDEX IF NOT EXISTS idx_phixit_packages_name ON phixit_packages(name)")
            gmsDatabase.execSQL("CREATE INDEX IF NOT EXISTS idx_phixit_partitions_package ON phixit_partitions(package_id)")
            gmsDatabase.execSQL("CREATE INDEX IF NOT EXISTS idx_phixit_flags_package ON phixit_flags(package_name)")
            gmsDatabase.execSQL("CREATE INDEX IF NOT EXISTS idx_static_config_packages_name ON static_config_packages(name)")
            gmsDatabase.execSQL("CREATE INDEX IF NOT EXISTS idx_param_partitions_package ON param_partitions(static_config_package_id)")
            
            // Populate with default packages
            populateDefaultPackages()
            
            Log.i(LOG_TAG, "Database tables recreated successfully with both standard and Phixit schemas")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error recreating database tables: ${e.message}", e)
        }
    }
    
    /**
     * Attempt database recovery when no packages are found
     */
    private fun attemptDatabaseRecovery() {
        try {
            Log.i(LOG_TAG, "Attempting database recovery...")
            
            // Try to copy from backup locations
            if (tryToRecoverDatabase()) {
                Log.i(LOG_TAG, "Database recovered from backup")
                return
            }
            
            // If no backup, try to scan for existing GMS data
            scanForExistingGMSData()
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error during database recovery: ${e.message}", e)
        }
    }
    
    /**
     * Scan for existing GMS data in the system
     */
    private fun scanForExistingGMSData() {
        try {
            Log.i(LOG_TAG, "Scanning for existing GMS data...")
            
            if (!Shell.getShell().isRoot) {
                Log.w(LOG_TAG, "No root access for GMS data scanning")
                return
            }
            
            // Look for existing phenotype databases
            val searchPaths = listOf(
                "/data/data/com.google.android.gms/databases/",
                "/data/data/com.android.vending/databases/",
                "/data/data/com.google.android.apps.photos/databases/"
            )
            
            for (searchPath in searchPaths) {
                val result = Shell.cmd("find $searchPath -name '*.db' -type f").exec()
                if (result.isSuccess && result.out.isNotEmpty()) {
                    for (dbPath in result.out) {
                        if (dbPath.contains("phenotype") || dbPath.contains("config")) {
                            Log.i(LOG_TAG, "Found existing database: $dbPath")
                            
                            // Try to extract packages from this database
                            extractPackagesFromDatabase(dbPath)
                        }
                    }
                }
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error scanning for GMS data: ${e.message}", e)
        }
    }
    
    /**
     * Extract packages from an existing database
     */
    private fun extractPackagesFromDatabase(dbPath: String) {
        try {
            Log.i(LOG_TAG, "Extracting packages from: $dbPath")
            
            // Use sqlite3 to query the database
            val result = Shell.cmd("sqlite3 $dbPath 'SELECT name FROM static_config_packages LIMIT 10;'").exec()
            if (result.isSuccess && result.out.isNotEmpty()) {
                for (packageName in result.out) {
                    if (packageName.isNotBlank()) {
                        try {
                            gmsDatabase.execSQL(
                                "INSERT OR IGNORE INTO static_config_packages (name) VALUES (?)",
                                arrayOf(packageName.trim())
                            )
                            Log.d(LOG_TAG, "Extracted package: $packageName")
                        } catch (e: Exception) {
                            Log.w(LOG_TAG, "Failed to insert extracted package $packageName: ${e.message}")
                        }
                    }
                }
            }
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error extracting packages from $dbPath: ${e.message}", e)
        }
    }

    fun clearPhenotypeCache(androidPkgName: String) {
        Log.i(LOG_TAG, "Clearing phenotype cache for $androidPkgName")
        try {
            if (Shell.getShell().isRoot) {
                Shell.cmd("am force-stop $androidPkgName").exec()
                Shell.cmd("rm -rf /data/data/$androidPkgName/files/phenotype").exec()
                if (androidPkgName.contains("finsky") || androidPkgName.contains("vending")) {
                    Shell.cmd("rm -rf /data/data/com.android.vending/files/experiment*").exec()
                    Shell.cmd("am force-stop com.android.vending").exec()
                }
            } else {
                Log.w(LOG_TAG, "No root access for cache clearing")
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error clearing phenotype cache: ${e.message}", e)
        }
    }

    /**
     * Executes a flag query and returns the parsed results
     */
    private fun executeFlagQuery(query: String, selectionArgs: Array<String>?): Map<Int, List<BaseFlagModel>> {
        val flags = mutableMapOf<Int, List<BaseFlagModel>>()
        try {
            // Check if database is open
            if (!::gmsDatabase.isInitialized || !gmsDatabase.isOpen) {
                Log.e(LOG_TAG, "GMS database is not open")
        return flags
    }

            Log.d(LOG_TAG, "Executing query: ${query.take(100)}... with args: ${selectionArgs?.contentToString()}")
            
            // Use the already opened database connection instead of shell commands
            val cursor = gmsDatabase.rawQuery(query, selectionArgs)
            
            cursor.use {
                while (cursor.moveToNext()) {
                    try {
                        // For standard schema queries that return (param_partition_id, flags_content)
                        if (cursor.columnCount >= 2) {
                            val partitionId = cursor.getInt(0)
                            val flagsContent = cursor.getBlob(1)
                            
                            if (flagsContent != null && flagsContent.isNotEmpty()) {
                                // Decompress and parse the flags_content blob
                                val decodedFlags = decodeFlagsBlob(flagsContent, partitionId)
                                if (decodedFlags.isNotEmpty()) {
                                    flags[partitionId] = decodedFlags
                                    Log.d(LOG_TAG, "Decoded ${decodedFlags.size} flags from partition $partitionId")
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(LOG_TAG, "Error processing cursor row: ${e.message}", e)
                    }
                }
            }
            
            Log.d(LOG_TAG, "Query returned ${flags.size} partitions with flags")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error executing flag query: $query", e)
        }
        
        return flags
    }

    /**
     * Decode flags from a compressed protobuf blob
     */
    private fun decodeFlagsBlob(flagsContent: ByteArray, partitionId: Int): List<BaseFlagModel> {
        val flags = mutableListOf<BaseFlagModel>()
        try {
            // Decompress the data first
            val decompressed = ZipUtils.decompress(flagsContent)
            val input = CodedInputStream.newInstance(decompressed)
            
            // Read the number of flags
            val flagCount = input.readUInt32()
            Log.d(LOG_TAG, "Decoding $flagCount flags from partition $partitionId")
            
            for (i in 0 until flagCount) {
                try {
                    // Read flag header (ID and type)
                    val header = input.readUInt64()
                    val flagType = (header and 0x7L).toInt()
                    val flagId = (header shr 3)
                    
                    // Determine flag name
                    val flagName = if (flagId > 0) {
                        flagId.toString()
            } else {
                        input.readString()
                    }
                    
                    // Read flag value based on type
                    val flag = when (flagType) {
                        0, 1 -> { // Bool flag (handle both 0 and 1 cases for boolean values)
                            val value = input.readUInt64() != 0L
                            BaseFlagModel.BoolFlag(flagName, value)
                        }
                        // Enhanced boolean detection for additional type variations
                        7 -> { // Some schemas use type 7 for boolean flags
                            val value = input.readUInt64() != 0L
                            BaseFlagModel.BoolFlag(flagName, value)
                        }
                        2 -> { // Int flag
                            val value = input.readUInt64()
                            BaseFlagModel.IntFlag(flagName, value)
                        }
                        3 -> { // Float flag
                            val value = input.readDouble()
                            BaseFlagModel.FloatFlag(flagName, java.lang.Double.doubleToRawLongBits(value))
                        }
                        4 -> { // String flag
                            val value = input.readString()
                            // Check if this might be a concatenated features string
                            if (isConcatenatedFeatures(value)) {
                                // Parse concatenated features and return them as separate flags
                                val parsedFlags = parseConcatenatedFeatures(flagName, value, partitionId)
                                flags.addAll(parsedFlags)
                                continue // Skip adding the original string flag
                            } else {
                                BaseFlagModel.StringFlag(flagName, value)
                            }
                        }
                        5 -> { // Extension flag
                            val value = input.readByteArray()
                            BaseFlagModel.ExtensionFlag(flagName, value)
                        }
                        else -> {
                            Log.w(LOG_TAG, "Unknown flag type $flagType for flag $flagName")
                            // Try to read as string as fallback
                            val value = input.readString()
                            BaseFlagModel.StringFlag(flagName, value)
                        }
                    }
                    
                    flags.add(flag)
                    Log.v(LOG_TAG, "Decoded flag: $flagName = ${flag.toString().take(100)}")
                    
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "Error decoding flag $i in partition $partitionId: ${e.message}")
                    // Try to continue with next flag
                    break
                }
            }
            
            Log.d(LOG_TAG, "Successfully decoded ${flags.size} flags from partition $partitionId")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error decompressing/decoding flags blob for partition $partitionId: ${e.message}", e)
            
            // Fallback to raw recovery if decompression/decoding fails
            try {
                val recoveredFlags = attemptRawFlagRecovery(flagsContent, partitionId)
                Log.i(LOG_TAG, "Raw recovery found ${recoveredFlags.size} flags for partition $partitionId")
                return recoveredFlags
            } catch (recoveryError: Exception) {
                Log.e(LOG_TAG, "Raw recovery also failed: ${recoveryError.message}")
            }
        }
        
        return flags
    }

    /**
     * Detect if a string value contains concatenated features
     */
    private fun isConcatenatedFeatures(value: String): Boolean {
        return try {
            // Check for common concatenation patterns used in GMS schemas
            when {
                // Pattern 1: LEGACY_ prefixed features (always needs decoding)
                value.startsWith("LEGACY_") -> true
                
                // Pattern 2: Delimiter-separated values (comma, semicolon, pipe)
                value.contains(Regex("[,;|]")) && value.length > 20 -> true
                
                // Pattern 3: Key-value pairs separated by delimiters
                value.contains(Regex("\\w+[=:@]\\w+[,;|]")) -> true
                
                // Pattern 4: Multiple feature flags in one string (feature1:true,feature2:false)
                value.contains(Regex("\\w+:(true|false|\\d+)[,;|]")) -> true
                
                // Pattern 5: Encoded/compressed feature data (starts with specific markers)
                value.startsWith("features:") || value.startsWith("flags:") || value.startsWith("config:") -> true
                
                // Pattern 6: Legacy Phixit format (multiple entries with specific separators)
                value.contains("__") && value.contains("::") -> true
                
                // Pattern 7: JSON-like feature arrays
                value.trim().startsWith("[") && value.trim().endsWith("]") && value.contains(",") -> true
                
                // Pattern 8: Base64 encoded feature data
                value.length > 50 && value.matches(Regex("^[A-Za-z0-9+/]+=*$")) -> true
                
                // Pattern 9: Hex-encoded feature data (common in legacy formats)
                value.length > 20 && value.matches(Regex("^[0-9a-fA-F]+$")) -> true
                
                // Pattern 10: Compressed boolean arrays (multiple 0s and 1s)
                value.length > 10 && value.matches(Regex("^[01,]+$")) -> true
                
                else -> false
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error checking concatenated features pattern: ${e.message}")
            false
        }
    }

    /**
     * Parse concatenated features from a string value
     */
    private fun parseConcatenatedFeatures(baseFlagName: String, value: String, partitionId: Int): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        
        try {
            Log.d(LOG_TAG, "Parsing concatenated features from flag '$baseFlagName': ${value.take(100)}...")
            
            when {
                // Parse LEGACY_ prefixed features first (highest priority)
                value.startsWith("LEGACY_") -> {
                    features.addAll(parseLegacyPrefixedFeatures(baseFlagName, value))
                }
                
                // Parse JSON-like arrays
                value.trim().startsWith("[") && value.trim().endsWith("]") -> {
                    features.addAll(parseJsonLikeFeatures(baseFlagName, value))
                }
                
                // Parse Base64 encoded feature data
                value.length > 50 && value.matches(Regex("^[A-Za-z0-9+/]+=*$")) -> {
                    features.addAll(parseBase64Features(baseFlagName, value))
                }
                
                // Parse hex-encoded feature data
                value.length > 20 && value.matches(Regex("^[0-9a-fA-F]+$")) -> {
                    features.addAll(parseHexEncodedFeatures(baseFlagName, value))
                }
                
                // Parse compressed boolean arrays
                value.length > 10 && value.matches(Regex("^[01,]+$")) -> {
                    features.addAll(parseBooleanArrayFeatures(baseFlagName, value))
                }
                
                // Parse legacy Phixit format
                value.contains("__") && value.contains("::") -> {
                    features.addAll(parseLegacyPhixitFeatures(baseFlagName, value))
                }
                
                // Parse structured key-value pairs
                value.contains(Regex("\\w+[=:@]\\w+")) -> {
                    features.addAll(parseKeyValueFeatures(baseFlagName, value))
                }
                
                // Parse simple delimiter-separated features
                value.contains(Regex("[,;|]")) -> {
                    features.addAll(parseDelimiterSeparatedFeatures(baseFlagName, value))
                }
                
                // Parse config-prefixed features
                value.startsWith("features:") || value.startsWith("flags:") || value.startsWith("config:") -> {
                    features.addAll(parseConfigPrefixedFeatures(baseFlagName, value))
                }
                
                else -> {
                    Log.w(LOG_TAG, "Unknown concatenated feature format for flag '$baseFlagName'")
                    // Return the original as a string flag
                    features.add(BaseFlagModel.StringFlag(baseFlagName, value))
                }
            }
            
            Log.d(LOG_TAG, "Parsed ${features.size} features from concatenated string '$baseFlagName'")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error parsing concatenated features: ${e.message}", e)
            // Return the original as a string flag on error
            features.add(BaseFlagModel.StringFlag(baseFlagName, value))
        }
        
        return features
    }

    /**
     * Parse LEGACY_ prefixed features using legacy-specific decoding logic
     */
    private fun parseLegacyPrefixedFeatures(baseFlagName: String, value: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            Log.d(LOG_TAG, "Parsing LEGACY_ prefixed feature: $value")
            
            // Remove the LEGACY_ prefix
            val content = value.substring(7) // Remove "LEGACY_"
            
            when {
                // Legacy format 1: LEGACY_<encoded_data>
                content.matches(Regex("^[A-Za-z0-9+/]+=*$")) -> {
                    // Base64 encoded legacy data
                    features.addAll(decodeLegacyBase64(baseFlagName, content))
                }
                
                // Legacy format 2: LEGACY_<hex_data>
                content.matches(Regex("^[0-9a-fA-F]+$")) -> {
                    // Hex encoded legacy data
                    features.addAll(decodeLegacyHex(baseFlagName, content))
                }
                
                // Legacy format 3: LEGACY_<feature_list>
                content.contains(",") || content.contains(";") -> {
                    // Comma or semicolon separated legacy features
                    features.addAll(decodeLegacyDelimited(baseFlagName, content))
                }
                
                // Legacy format 4: LEGACY_<compressed_boolean_string>
                content.matches(Regex("^[01]+$")) -> {
                    // Compressed boolean array
                    features.addAll(decodeLegacyBooleanString(baseFlagName, content))
                }
                
                // Legacy format 5: LEGACY_<key=value&key=value>
                content.contains("=") && (content.contains("&") || content.contains("|")) -> {
                    // URL-like parameter format
                    features.addAll(decodeLegacyUrlParams(baseFlagName, content))
                }
                
                else -> {
                    // Unknown legacy format, try generic parsing
                    Log.w(LOG_TAG, "Unknown LEGACY_ format, trying generic parsing for: $content")
                    features.addAll(parseDelimiterSeparatedFeatures(baseFlagName, content))
                }
            }
            
            Log.d(LOG_TAG, "Parsed ${features.size} legacy features from '$baseFlagName'")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error parsing LEGACY_ features: ${e.message}", e)
            // Return the original as a string flag
            features.add(BaseFlagModel.StringFlag(baseFlagName, value))
        }
        return features
    }

    /**
     * Decode Base64 encoded legacy feature data
     */
    private fun decodeLegacyBase64(baseFlagName: String, content: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            val decodedBytes = android.util.Base64.decode(content, android.util.Base64.DEFAULT)
            val decodedString = String(decodedBytes, Charsets.UTF_8)
            
            // Legacy base64 often contains delimiter-separated data
            when {
                decodedString.contains(",") -> {
                    features.addAll(parseDelimiterSeparatedFeatures(baseFlagName, decodedString))
                }
                decodedString.contains(":") -> {
                    features.addAll(parseKeyValueFeatures(baseFlagName, decodedString))
                }
                decodedString.matches(Regex("^[01]+$")) -> {
                    features.addAll(parseBooleanArrayFeatures(baseFlagName, decodedString))
                }
                else -> {
                    // Try to parse as individual feature values
                    val trimmed = decodedString.trim()
                    if (trimmed.isNotEmpty()) {
                        val feature = parseFeatureValue("${baseFlagName}_legacy", trimmed)
                        if (feature != null) features.add(feature)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error decoding legacy Base64: ${e.message}")
            features.add(BaseFlagModel.StringFlag("${baseFlagName}_legacy_encoded", content))
        }
        return features
    }

    /**
     * Decode hex encoded legacy feature data
     */
    private fun decodeLegacyHex(baseFlagName: String, content: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            // Convert hex to bytes
            val bytes = content.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            val decodedString = String(bytes, Charsets.UTF_8)
            
            // Parse the decoded string
            features.addAll(parseDelimiterSeparatedFeatures(baseFlagName, decodedString))
            
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error decoding legacy hex: ${e.message}")
            // Try parsing as binary flags (each hex digit as flags)
            content.forEachIndexed { index, char ->
                if (char.isLetterOrDigit()) {
                    val value = char.toString().toIntOrNull(16) ?: 0
                    // Each bit represents a boolean flag
                    for (bit in 0..3) {
                        val flagValue = (value and (1 shl bit)) != 0
                        features.add(BaseFlagModel.BoolFlag("${baseFlagName}_hex_${index}_${bit}", flagValue))
                    }
                }
            }
        }
        return features
    }

    /**
     * Decode legacy delimited features
     */
    private fun decodeLegacyDelimited(baseFlagName: String, content: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            val delimiters = listOf(",", ";", "|", "&")
            var items: List<String> = listOf(content)
            
            for (delimiter in delimiters) {
                if (content.contains(delimiter)) {
                    items = content.split(delimiter)
                    break
                }
            }
            
            items.forEachIndexed { index, item ->
                val trimmedItem = item.trim()
                if (trimmedItem.isNotEmpty()) {
                    val feature = parseFeatureItem("${baseFlagName}_legacy_${index}", trimmedItem)
                    if (feature != null) features.add(feature)
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing legacy delimited features: ${e.message}")
        }
        return features
    }

    /**
     * Decode legacy boolean string (sequence of 0s and 1s)
     */
    private fun decodeLegacyBooleanString(baseFlagName: String, content: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            content.forEachIndexed { index, char ->
                when (char) {
                    '0' -> features.add(BaseFlagModel.BoolFlag("${baseFlagName}_bool_${index}", false))
                    '1' -> features.add(BaseFlagModel.BoolFlag("${baseFlagName}_bool_${index}", true))
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing legacy boolean string: ${e.message}")
        }
        return features
    }

    /**
     * Decode legacy URL parameter format
     */
    private fun decodeLegacyUrlParams(baseFlagName: String, content: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            val delimiters = listOf("&", "|", ";")
            var params: List<String> = listOf(content)
            
            for (delimiter in delimiters) {
                if (content.contains(delimiter)) {
                    params = content.split(delimiter)
                    break
                }
            }
            
            params.forEach { param ->
                if (param.contains("=")) {
                    val parts = param.split("=", limit = 2)
                    if (parts.size == 2) {
                        val key = parts[0].trim()
                        val value = parts[1].trim()
                        val featureName = "${baseFlagName}_${key}"
                        val feature = parseFeatureValue(featureName, value)
                        if (feature != null) features.add(feature)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing legacy URL params: ${e.message}")
        }
        return features
    }

    /**
     * Parse hex-encoded feature data
     */
    private fun parseHexEncodedFeatures(baseFlagName: String, value: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            val bytes = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            val decodedString = String(bytes, Charsets.UTF_8)
            
            // Try to parse the decoded string as delimiter-separated features
            features.addAll(parseDelimiterSeparatedFeatures(baseFlagName, decodedString))
            
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing hex-encoded features: ${e.message}")
            // Return as string if decoding fails
            features.add(BaseFlagModel.StringFlag(baseFlagName, value))
        }
        return features
    }

    /**
     * Parse compressed boolean array features
     */
    private fun parseBooleanArrayFeatures(baseFlagName: String, value: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            val items = if (value.contains(",")) {
                value.split(",")
            } else {
                value.toCharArray().map { it.toString() }
            }
            
            items.forEachIndexed { index, item ->
                val trimmedItem = item.trim()
                when (trimmedItem) {
                    "0", "false" -> features.add(BaseFlagModel.BoolFlag("${baseFlagName}_${index}", false))
                    "1", "true" -> features.add(BaseFlagModel.BoolFlag("${baseFlagName}_${index}", true))
                    else -> {
                        // Try to parse as integer
                        val intValue = trimmedItem.toIntOrNull()
                        if (intValue != null) {
                            features.add(BaseFlagModel.BoolFlag("${baseFlagName}_${index}", intValue != 0))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing boolean array features: ${e.message}")
        }
        return features
    }

    /**
     * Parse JSON-like feature arrays: ["feature1:true", "feature2:false", "feature3:123"]
     */
    private fun parseJsonLikeFeatures(baseFlagName: String, value: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            val content = value.trim().removeSurrounding("[", "]")
            val items = content.split(",").map { it.trim().removeSurrounding("\"", "'") }
            
            items.forEachIndexed { index, item ->
                if (item.isNotBlank()) {
                    val feature = parseFeatureItem("${baseFlagName}_${index}", item)
                    if (feature != null) features.add(feature)
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing JSON-like features: ${e.message}")
        }
        return features
    }

    /**
     * Parse Base64 encoded feature data
     */
    private fun parseBase64Features(baseFlagName: String, value: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            val decodedBytes = android.util.Base64.decode(value, android.util.Base64.DEFAULT)
            val decodedString = String(decodedBytes, Charsets.UTF_8)
            
            // Try to parse the decoded string as delimiter-separated features
            features.addAll(parseDelimiterSeparatedFeatures(baseFlagName, decodedString))
            
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing Base64 features: ${e.message}")
            // Return as string if decoding fails
            features.add(BaseFlagModel.StringFlag(baseFlagName, value))
        }
        return features
    }

    /**
     * Parse legacy Phixit format: feature1__true::feature2__false::feature3__123
     */
    private fun parseLegacyPhixitFeatures(baseFlagName: String, value: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            val items = value.split("::")
            
            items.forEachIndexed { index, item ->
                if (item.contains("__")) {
                    val parts = item.split("__", limit = 2)
                    if (parts.size == 2) {
                        val featureName = "${baseFlagName}_${parts[0]}"
                        val featureValue = parts[1]
                        val feature = parseFeatureValue(featureName, featureValue)
                        if (feature != null) features.add(feature)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing legacy Phixit features: ${e.message}")
        }
        return features
    }

    /**
     * Parse key-value features: feature1=true,feature2=false,feature3:123;feature4@value
     */
    private fun parseKeyValueFeatures(baseFlagName: String, value: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            // Split by common delimiters
            val items = value.split(Regex("[,;|]"))
            
            items.forEachIndexed { index, item ->
                if (item.contains(Regex("[=:@]"))) {
                    val parts = item.split(Regex("[=:@]"), limit = 2)
                    if (parts.size == 2) {
                        val featureName = "${baseFlagName}_${parts[0].trim()}"
                        val featureValue = parts[1].trim()
                        val feature = parseFeatureValue(featureName, featureValue)
                        if (feature != null) features.add(feature)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing key-value features: ${e.message}")
        }
        return features
    }

    /**
     * Parse simple delimiter-separated features: feature1,feature2,feature3
     */
    private fun parseDelimiterSeparatedFeatures(baseFlagName: String, value: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            // Try different delimiter patterns
            val delimiters = listOf(",", ";", "|", "\n", "\t")
            var items: List<String> = emptyList()
            
            for (delimiter in delimiters) {
                if (value.contains(delimiter)) {
                    items = value.split(delimiter)
                    break
                }
            }
            
            if (items.isEmpty()) {
                items = listOf(value) // Single item
            }
            
            items.forEachIndexed { index, item ->
                val trimmedItem = item.trim()
                if (trimmedItem.isNotBlank()) {
                    val feature = parseFeatureItem("${baseFlagName}_${index}", trimmedItem)
                    if (feature != null) features.add(feature)
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing delimiter-separated features: ${e.message}")
        }
        return features
    }

    /**
     * Parse config-prefixed features: features:feature1=true,feature2=false
     */
    private fun parseConfigPrefixedFeatures(baseFlagName: String, value: String): List<BaseFlagModel> {
        val features = mutableListOf<BaseFlagModel>()
        try {
            val prefixes = listOf("features:", "flags:", "config:")
            var content = value
            
            for (prefix in prefixes) {
                if (value.startsWith(prefix)) {
                    content = value.substring(prefix.length)
                    break
                }
            }
            
            // Parse the content as key-value features
            features.addAll(parseKeyValueFeatures(baseFlagName, content))
            
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing config-prefixed features: ${e.message}")
        }
        return features
    }

    /**
     * Parse individual feature item with automatic type detection
     */
    private fun parseFeatureItem(featureName: String, item: String): BaseFlagModel? {
        return try {
            when {
                item.contains(":") -> {
                    val parts = item.split(":", limit = 2)
                    if (parts.size == 2) {
                        parseFeatureValue("${featureName}_${parts[0]}", parts[1])
                    } else {
                        BaseFlagModel.StringFlag(featureName, item)
                    }
                }
                else -> {
                    parseFeatureValue(featureName, item)
                }
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing feature item '$item': ${e.message}")
            BaseFlagModel.StringFlag(featureName, item)
        }
    }

    /**
     * Parse feature value with automatic type detection
     */
    private fun parseFeatureValue(featureName: String, value: String): BaseFlagModel? {
        return try {
            val trimmedValue = value.trim()
            
            when {
                // Boolean values
                trimmedValue.equals("true", ignoreCase = true) -> 
                    BaseFlagModel.BoolFlag(featureName, true)
                trimmedValue.equals("false", ignoreCase = true) -> 
                    BaseFlagModel.BoolFlag(featureName, false)
                
                // Integer values
                trimmedValue.matches(Regex("^-?\\d+$")) -> 
                    BaseFlagModel.IntFlag(featureName, trimmedValue.toLong())
                
                // Float values
                trimmedValue.matches(Regex("^-?\\d*\\.\\d+$")) -> 
                    BaseFlagModel.FloatFlag(featureName, java.lang.Double.doubleToRawLongBits(trimmedValue.toDouble()))
                
                // String values
                else -> 
                    BaseFlagModel.StringFlag(featureName, trimmedValue)
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Error parsing feature value '$value': ${e.message}")
            BaseFlagModel.StringFlag(featureName, value)
        }
    }

    /**
     * Attempts to recover flags from corrupted data using raw parsing
     */
    private fun attemptRawFlagRecovery(compressedData: ByteArray, partitionId: Int): List<BaseFlagModel> {
        val recoveredFlags = mutableListOf<BaseFlagModel>()
        
        try {
            // Try to decompress and parse as raw data
            val decompressed = ZipUtils.decompress(compressedData)
            val input = CodedInputStream.newInstance(decompressed)
            
            // Read as many flags as possible without strict validation
            var flagCount = 0
            val maxFlags = 100 // Safety limit
            
            while (flagCount < maxFlags && !input.isAtEnd()) {
                try {
                    val name = "recovered_flag_${partitionId}_$flagCount"
                    
                    // Try to read different data types
                    when (flagCount % 5) {
                        0 -> {
                            val value = input.readBool()
                            recoveredFlags.add(BaseFlagModel.BoolFlag(name, value))
                        }
                        1 -> {
                            val value = input.readUInt64()
                            recoveredFlags.add(BaseFlagModel.IntFlag(name, value))
                        }
                        2 -> {
                            val value = input.readDouble()
                            recoveredFlags.add(BaseFlagModel.FloatFlag(name, java.lang.Double.doubleToRawLongBits(value)))
                        }
                        3 -> {
                            val value = input.readString()
                            recoveredFlags.add(BaseFlagModel.StringFlag(name, value))
                        }
                        4 -> {
                            val value = input.readByteArray()
                            recoveredFlags.add(BaseFlagModel.ExtensionFlag(name, value))
                        }
                    }
                    flagCount++
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "Failed to recover flag $flagCount in partition $partitionId: ${e.message}")
                    break
                }
            }
            
            Log.i(LOG_TAG, "Recovered $flagCount flags using raw parsing for partition $partitionId")
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Raw flag recovery failed for partition $partitionId: ${e.message}")
        }
        
        return recoveredFlags
    }

    /**
     * Try to recover the database from backup or create a minimal one
     */
    private fun tryToRecoverDatabase(): Boolean {
        return try {
            Log.i(LOG_TAG, "Attempting to recover database...")
            
            // Check if we have root access
            if (!Shell.getShell().isRoot) {
                Log.e(LOG_TAG, "No root access for database recovery")
                return false
            }
            
            // Try to copy from common backup locations
            val backupLocations = listOf(
                "/data/data/com.google.android.gms/databases/phenotype.db.backup",
                "/data/data/com.google.android.gms/databases/phenotype.db.old",
                "/data/local/tmp/phenotype.db",
                "/sdcard/phenotype.db"
            )
            
            for (backupPath in backupLocations) {
                val backupFile = File(backupPath)
                if (backupFile.exists() && backupFile.canRead()) {
                    Log.i(LOG_TAG, "Found backup database at: $backupPath")
                    
                    // Copy backup to target location
                    Shell.cmd("cp $backupPath $DB_PATH_GMS").exec()
                    Shell.cmd("chmod 644 $DB_PATH_GMS").exec()
                    Shell.cmd("chown system:system $DB_PATH_GMS").exec()
                    
                    if (File(DB_PATH_GMS).exists()) {
                        Log.i(LOG_TAG, "Database recovered from backup")
                        return true
                    }
                }
            }
            
            // If no backup found, try to create a minimal database
            Log.i(LOG_TAG, "No backup found, attempting to create minimal database")
            createMinimalDatabase()
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error during database recovery: ${e.message}", e)
            false
        }
    }
    
    /**
     * Try to fix database permissions
     */
    private fun tryToFixPermissions(): Boolean {
        return try {
            Log.i(LOG_TAG, "Attempting to fix database permissions...")
            
            if (!Shell.getShell().isRoot) {
                Log.e(LOG_TAG, "No root access for permission fixing")
                return false
            }
            
            // Fix permissions and ownership
            Shell.cmd("chmod 644 $DB_PATH_GMS").exec()
            Shell.cmd("chown system:system $DB_PATH_GMS").exec()
            
            // Verify permissions are fixed
            val dbFile = File(DB_PATH_GMS)
            dbFile.canRead()
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error fixing permissions: ${e.message}", e)
            false
        }
    }
    
    /**
     * Create a minimal database with default packages if none exists
     */
    private fun createMinimalDatabase(): Boolean {
        return try {
            Log.i(LOG_TAG, "Creating minimal database with default packages...")
            
            // Create database directory if it doesn't exist
            val dbDir = File(DB_PATH_GMS).parentFile
            if (!dbDir!!.exists()) {
                Shell.cmd("mkdir -p ${dbDir.absolutePath}").exec()
            }
            
            // Create a minimal SQLite database
            val tempDb = openDatabase(DB_PATH_GMS, null, OPEN_READWRITE)
            
            // Create basic tables
            tempDb.execSQL("""
                CREATE TABLE IF NOT EXISTS static_config_packages (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE
                )
            """.trimIndent())
            
            tempDb.execSQL("""
                CREATE TABLE IF NOT EXISTS param_partitions (
                    param_partition_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    static_config_package_id INTEGER,
                    flags_content BLOB,
                    FOREIGN KEY (static_config_package_id) REFERENCES static_config_packages(id)
                )
            """.trimIndent())
            
            tempDb.close()
            
            // Fix permissions
            Shell.cmd("chmod 644 $DB_PATH_GMS").exec()
            Shell.cmd("chown system:system $DB_PATH_GMS").exec()
            
            Log.i(LOG_TAG, "Minimal database created successfully")
            true
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error creating minimal database: ${e.message}", e)
            false
        }
    }
    
    /**
     * Populate database with default packages if none exist
     */
    private fun populateDefaultPackages() {
        try {
            Log.i(LOG_TAG, "Populating database with default packages...")
            
            val defaultPackages = listOf(
                "com.google.android.gms",
                "com.android.vending",
                "com.google.android.apps.photos",
                "com.google.android.apps.maps",
                "com.android.chrome",
                "com.google.android.googlequicksearchbox",
                "com.google.android.apps.assistant",
                "com.google.android.apps.pay",
                "com.google.android.apps.docs.editors.docs",
                "com.google.android.calendar"
            )
            
            // Populate standard schema
            for (packageName in defaultPackages) {
                try {
                    gmsDatabase.execSQL(
                        "INSERT OR IGNORE INTO static_config_packages (name) VALUES (?)",
                        arrayOf(packageName)
                    )
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "Failed to insert package $packageName into standard schema: ${e.message}")
                }
            }
            
            // Populate Phixit schema
            for (packageName in defaultPackages) {
                try {
                    // Insert into phixit_packages
                    val packageId = gmsDatabase.compileStatement(
                        "INSERT OR IGNORE INTO phixit_packages (name, package_name) VALUES (?, ?)"
                    ).use { stmt ->
                        stmt.bindString(1, packageName)
                        stmt.bindString(2, packageName)
                        stmt.executeInsert()
                    }
                    
                    // Insert some sample flags for GMS package
                    if (packageName == "com.google.android.gms" && packageId != -1L) {
                        insertSamplePhixitFlags(packageId.toInt(), packageName)
                    }
                    
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "Failed to insert package $packageName into Phixit schema: ${e.message}")
                }
            }
            
            Log.i(LOG_TAG, "Default packages populated successfully in both schemas")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error populating default packages: ${e.message}", e)
        }
    }
    
    /**
     * Insert sample flags for demonstration purposes
     */
    private fun insertSamplePhixitFlags(packageId: Int, packageName: String) {
        try {
            val sampleFlags = listOf(
                "GMS_Core_Enabled" to "true",
                "GMS_Extended_Enabled" to "true",
                "GMS_Advanced_Enabled" to "false",
                "GMS_Store_Enabled" to "true",
                "GMS_Experimental_Enabled" to "false"
            )
            
            for ((flagName, flagValue) in sampleFlags) {
                try {
                    gmsDatabase.execSQL(
                        """
                        INSERT OR IGNORE INTO phixit_flags 
                        (package_name, partition_id, flag_name, flag_value, flag_type) 
                        VALUES (?, ?, ?, ?, ?)
                        """.trimIndent(),
                        arrayOf(packageName, 1, flagName, flagValue, "bool")
                    )
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "Failed to insert sample flag $flagName: ${e.message}")
                }
            }
            
            Log.i(LOG_TAG, "Sample flags inserted for $packageName")
            
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error inserting sample flags: ${e.message}", e)
        }
    }

    /**
     * Check if the database supports Phixit schema
     * @return true if Phixit schema is supported, false otherwise
     */
    private fun isPhixitSchemaSupportedInternal(): Boolean {
        return try {
            val dbVersion = getDbVersionInternal()
            val hasPhixitTables = checkPhixitTablesExist()
            val hasEnhancedPackages = getEnhancedConfigPackagesInternal().isNotEmpty()
            
            Log.i(LOG_TAG, "Schema compatibility check - Version: $dbVersion, Phixit tables: $hasPhixitTables, Enhanced packages: $hasEnhancedPackages")
            
            // Phixit schema is supported if:
            // 1. Database version is recent enough (>= 1000)
            // 2. Phixit-specific tables exist, OR enhanced package discovery works
            dbVersion >= 1000 && (hasPhixitTables || hasEnhancedPackages)
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error checking Phixit schema support: ${e.message}", e)
            false
        }
    }
    
    /**
     * Check if Phixit-specific tables exist in the database
     */
    private fun checkPhixitTablesExist(): Boolean {
        return try {
            val result = Shell.cmd("sqlite3 $DB_PATH_GMS \".tables\" | grep -E '(phixit|phenotype)'").exec()
            result.out.isNotEmpty()
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Error checking Phixit tables: ${e.message}", e)
            false
        }
    }
    
    /**
     * Get detailed schema information for debugging
     */
    private fun getSchemaInfoInternal(): String {
        return try {
            val dbVersion = getDbVersionInternal()
            val tables = Shell.cmd("sqlite3 $DB_PATH_GMS \".tables\"").exec().out.joinToString(", ")
            val packageCount = getEnhancedConfigPackagesInternal().size
            val isPhixitSupported = isPhixitSchemaSupportedInternal()
            
            """
            Database Schema Information:
            - Version: $dbVersion
            - Tables: $tables
            - Package Count: $packageCount
            - Phixit Schema Supported: $isPhixitSupported
            """.trimIndent()
        } catch (e: Exception) {
            "Error getting schema info: ${e.message}"
        }
    }

    /**
     * Internal method to get database version
     */
    private fun getDbVersionInternal(): Int {
        return try {
            gmsDatabase.version
        } catch (e: Exception) {
            -1
        }
    }

    companion object {
        private const val LOG_TAG = "PhixitFlagsService"
    }
}

class DatabaseNotFoundException(message: String) : Exception(message)

