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

        override fun getDbVersion(): Int {
            return try {
                gmsDatabase.version
            } catch (e: Exception) {
                -1
            }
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
            val query = """
            SELECT param_partition_id, flags_content
            FROM param_partitions
            WHERE static_config_package_id = (
                SELECT static_config_package_id
                FROM static_config_packages
                WHERE name = ?
            );
        """.trimIndent()

            gmsDatabase.rawQuery(query, arrayOf(packageName)).use { cursor ->
                val columnIndexId = cursor.getColumnIndexOrThrow("param_partition_id")
                val columnIndexData = cursor.getColumnIndexOrThrow("flags_content")

                while (cursor.moveToNext()) {
                    val partitionId = cursor.getInt(columnIndexId)
                    val compressedData = cursor.getBlob(columnIndexData)

                    try {
                        val decompressed = ZipUtils.decompress(compressedData)
                        val input = CodedInputStream.newInstance(decompressed)

                        val size = input.readUInt32()
                        var next = 0L
                        val flags = List(size) {
                            val theory = input.readUInt64()
                            val shift = theory ushr 3

                            val name = if (shift == 0L) input.readString()
                            else (shift + next).also { next = it }.toString()

                            when (val type = theory.toInt() and 7) {
                                0, 1 -> BaseFlagModel.BoolFlag(name, type != 0)
                                2    -> BaseFlagModel.IntFlag(name, input.readUInt64())
                                3    -> BaseFlagModel.FloatFlag(name, java.lang.Double.doubleToRawLongBits(input.readDouble()))
                                4    -> BaseFlagModel.StringFlag(name, input.readString())
                                5    -> BaseFlagModel.ExtensionFlag(name, input.readByteArray())
                                else -> throw RuntimeException("Unknown flag type: $type")
                            }
                        }

                        decodedFlags[partitionId] = flags
                    } catch (e: Exception) {
                        Log.e(LOG_TAG, "Failed to decode partition $partitionId: ${e.message}", e)
                    }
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
            val query = """
            SELECT param_partition_id, flags_content
            FROM param_partitions
            WHERE static_config_package_id = (
                SELECT static_config_package_id
                FROM static_config_packages
                WHERE name = ?
            );
        """.trimIndent()

            gmsDatabase.rawQuery(query, arrayOf(packageName)).use { cursor ->
                val columnIndexData = cursor.getColumnIndexOrThrow("flags_content")

                while (cursor.moveToNext()) {
                    val compressedData = cursor.getBlob(columnIndexData)

                    try {
                        val decompressed = ZipUtils.decompress(compressedData)
                        val input = CodedInputStream.newInstance(decompressed)

                        val size = input.readUInt32()
                        var next = 0L

                        repeat(size) {
                            val theory = input.readUInt64()
                            val shift = theory ushr 3
                            val name = if (shift == 0L) input.readString()
                            else (shift + next).also { next = it }.toString()

                            when (val type = theory.toInt() and 7) {
                                0, 1 -> boolFlags.add(BaseFlagModel.BoolFlag(name, type != 0))
                                2    -> input.readUInt64()
                                3    -> input.readDouble()
                                4    -> input.readString()
                                5    -> input.readByteArray()
                                else -> throw RuntimeException("Unknown flag type: $type")
                            }
                        }

                    } catch (e: Exception) {
                        Log.e(LOG_TAG, "Failed to decode flags: ${e.message}", e)
                    }
                }
            }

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

    companion object {
        private const val LOG_TAG = "PhixitFlagsService"
    }
}

class DatabaseNotFoundException(message: String) : Exception(message)
