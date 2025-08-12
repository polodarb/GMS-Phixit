package ua.polodarb.gmsphixit.core.phixit

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import com.topjohnwu.superuser.ipc.RootService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import ua.polodarb.gmsphixit.core.phixit.service.IPhixitFlagsService
import ua.polodarb.gmsphixit.core.phixit.service.PhixitFlagsService
import ua.polodarb.gmsphixit.core.phixit.service.DatabaseNotFoundException
import javax.inject.Inject
import com.topjohnwu.superuser.Shell

data class DatabaseInitializationState(val isInitialized: Boolean, val error: String? = null)

class InitRootDB @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val _databaseInitializationStateFlow =
        MutableStateFlow(DatabaseInitializationState(false))
    val databaseInitializationStateFlow: Flow<DatabaseInitializationState> =
        _databaseInitializationStateFlow

    fun setDatabaseInitialized(isInitialized: Boolean, error: String? = null) {
        _databaseInitializationStateFlow.value = DatabaseInitializationState(isInitialized, error)
    }

    private var rootDatabase: IPhixitFlagsService? = null
    private var serviceConnection: ServiceConnection? = null
    private var isConnecting = false

    /**
     * Initialize the root database with proper error handling
     */
    fun initRootDB() {
        if (isConnecting) {
            Log.d("InitRootDB", "initRootDB already in progress, skipping")
            return
        }
        
        Log.d("InitRootDB", "initRootDB called")
        isConnecting = true
        
        // Check root access first
        if (!isRootAccessAvailable()) {
            Log.e("InitRootDB", "Root access not available")
            setDatabaseInitialized(false, "Root access not available")
            isConnecting = false
            return
        }
        
        val intent = Intent(context, PhixitFlagsService::class.java)
        serviceConnection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                Log.d("InitRootDB", "onServiceConnected: $name, binder=$binder")
                try {
                    rootDatabase = IPhixitFlagsService.Stub.asInterface(binder)
                    Log.d("InitRootDB", "rootDatabase assigned: $rootDatabase")
                    setDatabaseInitialized(true)
                    Log.d("InitRootDB", "setDatabaseInitialized(true)")
                    isConnecting = false
                } catch (e: Exception) {
                    Log.e("InitRootDB", "Error connecting to database", e)
                    setDatabaseInitialized(false, "Connection error: ${e.message}")
                    isConnecting = false
                    
                    // Retry connection after a delay
                    retryConnection()
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                Log.d("InitRootDB", "onServiceDisconnected: $name")
                rootDatabase = null
                setDatabaseInitialized(false)
                Log.d("InitRootDB", "setDatabaseInitialized(false)")
                isConnecting = false
                
                // Attempt to reconnect
                retryConnection()
            }
        }
        
        try {
            RootService.bind(intent, serviceConnection!!)
            Log.d("InitRootDB", "RootService.bind called")
        } catch (e: Exception) {
            Log.e("InitRootDB", "Exception during service binding", e)
            setDatabaseInitialized(false, "Service binding exception: ${e.message}")
            isConnecting = false
            retryConnection()
        }
    }

    private fun retryConnection() {
        // Use a simple thread for retry to avoid complexity
        Thread {
            try {
                Log.d("InitRootDB", "Retrying connection in 3 seconds...")
                Thread.sleep(3000)
                if (!_databaseInitializationStateFlow.value.isInitialized && !isConnecting) {
                    Log.d("InitRootDB", "Attempting to reconnect...")
                    initRootDB()
                }
            } catch (e: Exception) {
                Log.e("InitRootDB", "Error during retry", e)
            }
        }.start()
    }

    fun getRootDatabase(): IPhixitFlagsService {
        val database = rootDatabase
        if (database != null) {
            return database
        } else {
            val state = _databaseInitializationStateFlow.value
            val errorMsg = if (state.error != null) {
                "Database not initialized: ${state.error}"
            } else {
                "Database not initialized yet. Please wait for initialization to complete."
            }
            throw IllegalStateException(errorMsg)
        }
    }

    suspend fun getRootDatabaseSafely(): IPhixitFlagsService? {
        return try {
            // Wait up to 10 seconds for database initialization
            withTimeoutOrNull(10000) {
                while (!_databaseInitializationStateFlow.value.isInitialized) {
                    delay(100)
                }
                getRootDatabase()
            }
        } catch (e: Exception) {
            Log.e("InitRootDB", "Error getting database safely", e)
            null
        }
    }

    suspend fun getDbVersion(): Int {
        return try {
            val database = getRootDatabaseSafely()
            database?.getDbVersion() ?: -1
        } catch (e: Exception) {
            Log.e("InitRootDB", "Failed to get DB version", e)
            -1
        }
    }
    
    /**
     * Trigger a database schema rescan to discover new features
     */
    suspend fun rescanDatabaseSchema(): Boolean {
        return try {
            val database = getRootDatabaseSafely()
            database?.rescanDatabaseSchema() ?: false
        } catch (e: Exception) {
            Log.e("InitRootDB", "Failed to rescan database schema", e)
            false
        }
    }
    
    /**
     * Get enhanced config packages with better discovery
     */
    suspend fun getEnhancedConfigPackages(): List<String> {
        return try {
            val database = getRootDatabaseSafely()
            database?.getEnhancedConfigPackages() ?: emptyList()
        } catch (e: Exception) {
            Log.e("InitRootDB", "Failed to get enhanced config packages", e)
            emptyList()
        }
    }

    /**
     * Check if root access is available
     */
    fun isRootAccessAvailable(): Boolean {
        return try {
            Shell.getShell().isRoot
        } catch (e: Exception) {
            Log.e("InitRootDB", "Error checking root access", e)
            false
        }
    }

    /**
     * Check if database is initialized and accessible
     */
    fun isDatabaseInitialized(): Boolean {
        return _databaseInitializationStateFlow.value.isInitialized
    }

    fun cleanup() {
        try {
            serviceConnection?.let { 
                RootService.unbind(it)
                Log.d("InitRootDB", "Service unbound")
            }
        } catch (e: Exception) {
            Log.e("InitRootDB", "Error during cleanup", e)
        }
        rootDatabase = null
        serviceConnection = null
        isConnecting = false
        setDatabaseInitialized(false)
    }
}