package ua.polodarb.gmsphixit.presentation.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ua.polodarb.gmsphixit.core.phixit.InitRootDB
import androidx.work.WorkManager
import androidx.work.OneTimeWorkRequestBuilder
import ua.polodarb.gmsphixit.core.worker.FlagsReapplyWorker
import ua.polodarb.gmsphixit.data.persistence.PersistedFlagsRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val phixitService: InitRootDB,
    private val workManager: WorkManager,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _dbVersion = MutableStateFlow<Int>(-1)
    val dbVersion: StateFlow<Int> = _dbVersion
    
    private val _isRescanning = MutableStateFlow(false)
    val isRescanning: StateFlow<Boolean> = _isRescanning
    
    private val _rescanResult = MutableStateFlow<String?>(null)
    val rescanResult: StateFlow<String?> = _rescanResult
    
    private val _packageCount = MutableStateFlow<Int?>(null)
    val packageCount: StateFlow<Int?> = _packageCount

    // New state for flag reapplication
    private val _isReapplying = MutableStateFlow(false)
    val isReapplying: StateFlow<Boolean> = _isReapplying

    private val _reapplyResult = MutableStateFlow<String?>(null)
    val reapplyResult: StateFlow<String?> = _reapplyResult

    private val _protectionStatus = MutableStateFlow<String>("Checking...")
    val protectionStatus: StateFlow<String> = _protectionStatus

    private val _persistedFlagsCount = MutableStateFlow<Int>(0)
    val persistedFlagsCount: StateFlow<Int> = _persistedFlagsCount

    init {
        fetchDatabaseVersion()
        fetchPackageCount()
        updateProtectionStatus()
        updatePersistedFlagsCount()
    }

    private fun fetchDatabaseVersion() {
        viewModelScope.launch(Dispatchers.IO) {
            val version = phixitService.getDbVersion()
            _dbVersion.value = version
        }
    }
    
    private fun fetchPackageCount() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val packages = phixitService.getEnhancedConfigPackages()
                _packageCount.value = packages.size
            } catch (e: Exception) {
                _packageCount.value = null
            }
        }
    }
    
    fun rescanDatabaseSchema() {
        viewModelScope.launch {
            _isRescanning.value = true
            _rescanResult.value = null
            
            try {
                val success = phixitService.rescanDatabaseSchema()
                if (success) {
                    _rescanResult.value = "✅ Database schema rescanned successfully"
                    fetchPackageCount() // Refresh package count
                } else {
                    _rescanResult.value = "❌ Failed to rescan database schema"
                }
            } catch (e: Exception) {
                _rescanResult.value = "❌ Error: ${e.message}"
            } finally {
                _isRescanning.value = false
            }
        }
    }
    
    fun clearRescanResult() {
        _rescanResult.value = null
    }

    // New function to manually reapply all persisted flags
    fun reapplyAllFlags() {
        viewModelScope.launch {
            _isReapplying.value = true
            _reapplyResult.value = null
            
            try {
                // Create a one-time work request for immediate reapplication
                val reapplyRequest = OneTimeWorkRequestBuilder<FlagsReapplyWorker>()
                    .setInitialDelay(0, TimeUnit.SECONDS)
                    .build()
                
                workManager.enqueue(reapplyRequest)
                
                _reapplyResult.value = "✅ Flag reapplication started. This may take a few minutes."
                
                // Update protection status after a delay
                delay(3000)
                updateProtectionStatus()
                updatePersistedFlagsCount()
                
            } catch (e: Exception) {
                _reapplyResult.value = "❌ Error starting reapplication: ${e.message}"
            } finally {
                _isReapplying.value = false
            }
        }
    }

    fun clearReapplyResult() {
        _reapplyResult.value = null
    }

    // Function to update protection status
    private fun updateProtectionStatus() {
        viewModelScope.launch {
            try {
                val flags = PersistedFlagsRepository.loadAll(context)
                val needsReapply = flags.any { flag ->
                    PersistedFlagsRepository.needsReapplication(
                        context,
                        flag.packageName,
                        flag.flagName
                    )
                }
                
                _protectionStatus.value = when {
                    flags.isEmpty() -> "No flags to protect"
                    needsReapply -> "⚠️ Some flags need reapplication"
                    else -> "✅ All flags are protected"
                }
            } catch (e: Exception) {
                _protectionStatus.value = "❌ Error checking protection"
            }
        }
    }

    // Function to update persisted flags count
    private fun updatePersistedFlagsCount() {
        viewModelScope.launch {
            try {
                val flags = PersistedFlagsRepository.loadAll(context)
                _persistedFlagsCount.value = flags.size
            } catch (e: Exception) {
                _persistedFlagsCount.value = 0
            }
        }
    }

    // Function to refresh all status information
    fun refreshStatus() {
        updateProtectionStatus()
        updatePersistedFlagsCount()
        fetchPackageCount()
    }
}