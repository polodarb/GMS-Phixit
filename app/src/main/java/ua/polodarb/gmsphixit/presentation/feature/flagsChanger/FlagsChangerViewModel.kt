package ua.polodarb.gmsphixit.presentation.feature.flagsChanger

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import ua.polodarb.gmsphixit.core.phixit.InitRootDB
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableFlagModel
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableBoolFlag
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableIntFlag
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableFloatFlag
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableStringFlag
import ua.polodarb.gmsphixit.data.persistence.PersistedFlagsRepository
import javax.inject.Inject

@HiltViewModel
class FlagsChangerViewModel @Inject constructor(
    application: Application,
    private val rootDB: InitRootDB
) : AndroidViewModel(application) {

    var state by mutableStateOf(FlagsChangerState())
        private set

    private var currentPackageName: String = ""
    private var searchJob: kotlinx.coroutines.Job? = null

    fun loadFlags(packageName: String) {
        currentPackageName = packageName
        state = state.copy(isLoading = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val phixitService = rootDB.getRootDatabaseSafely()
                if (phixitService == null) {
                    launch(Dispatchers.Main) {
                        state = state.copy(
                            isLoading = false,
                            error = "Database service is not available. Please ensure root access is granted."
                        )
                    }
                    return@launch
                }
                
                // Load all flag types, not just boolean flags
                val boolFlags = phixitService.getBoolFlags(packageName)
                val allFlags = phixitService.getAllFlags(packageName)
                
                // Combine and deduplicate flags
                val combinedFlags = (boolFlags + allFlags).distinctBy { it.name }
                launch(Dispatchers.Main) {
                    state = state.copy(
                        isLoading = false,
                        flags = combinedFlags,
                        filteredFlags = combinedFlags,
                        packageName = packageName
                    )
                    filterFlags()
                }
            } catch (e: Exception) {
                launch(Dispatchers.Main) {
                    state = state.copy(
                        isLoading = false,
                        error = e.message ?: "Failed to load flags"
                    )
                }
            }
        }
    }

    fun onSearch(query: String) {
        state = state.copy(searchQuery = query)
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(300.milliseconds)
            filterFlags()
        }
    }

    private fun filterFlags() {
        val query = state.searchQuery.trim().lowercase()
        val filtered = if (query.isBlank()) {
            state.flags
        } else {
            state.flags.filter { flag ->
                // Search in both original name and decoded display name
                val originalName = flag.name.lowercase()
                val displayName = flag.getDisplayName(currentPackageName).lowercase()
                originalName.contains(query) || displayName.contains(query)
            }
        }
        val sorted = filtered.sortedWith(compareByDescending<ParcelableFlagModel> {
            it.name.toIntOrNull()
        }.thenBy {
            it.name.lowercase()
        })
        state = state.copy(filteredFlags = sorted)
    }

    fun updateFlag(flagName: String, newValue: Any) {
        val currentFlag = state.flags.find { it.name == flagName }
        val oldValue = when (currentFlag) {
            is ParcelableBoolFlag -> currentFlag.value
            is ParcelableIntFlag -> currentFlag.value
            is ParcelableFloatFlag -> currentFlag.value
            is ParcelableStringFlag -> currentFlag.value
            else -> null
        }
        
        val updated = state.flags.map { flag ->
            if (flag.name == flagName) {
                when (flag) {
                    is ParcelableBoolFlag -> if (newValue is Boolean) flag.copy(value = newValue) else flag
                    is ParcelableIntFlag -> if (newValue is Long) flag.copy(value = newValue) else flag
                    is ParcelableFloatFlag -> if (newValue is Double) flag.copy(value = java.lang.Double.doubleToRawLongBits(newValue)) else flag
                    is ParcelableStringFlag -> if (newValue is String) flag.copy(value = newValue) else flag
                    else -> flag
                }
            } else flag
        }.distinctBy { it.name }
        
        state = state.copy(flags = updated)
        filterFlags()
        
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val phixitService = rootDB.getRootDatabaseSafely()
                if (phixitService == null) {
                    launch(Dispatchers.Main) {
                        // Rollback changes
                        val rolledBack = state.flags.map { flag ->
                            if (flag.name == flagName && oldValue != null) {
                                when (flag) {
                                    is ParcelableBoolFlag -> if (oldValue is Boolean) flag.copy(value = oldValue) else flag
                                    is ParcelableIntFlag -> if (oldValue is Long) flag.copy(value = oldValue) else flag
                                    is ParcelableFloatFlag -> if (oldValue is Long) flag.copy(value = oldValue) else flag
                                    is ParcelableStringFlag -> if (oldValue is String) flag.copy(value = oldValue) else flag
                                    else -> flag
                                }
                            } else flag
                        }.distinctBy { it.name }
                        state = state.copy(flags = rolledBack, error = "Database service not available")
                        filterFlags()
                    }
                    return@launch
                }
                
                // Handle different flag types for database update
                when (newValue) {
                    is Boolean -> {
                        phixitService.updateFlag(currentPackageName, flagName, newValue)
                        PersistedFlagsRepository.saveFlag(getApplication(), currentPackageName, flagName, newValue)
                    }
                    is Long -> {
                        // For int flags, we need to use a different method or extend the service
                        // For now, we'll just update the UI
                        // TODO: Implement updateIntFlag in PhixitFlagsService
                    }
                    is Double -> {
                        // For float flags, we need to use a different method or extend the service
                        // For now, we'll just update the UI
                        // TODO: Implement updateFloatFlag in PhixitFlagsService
                    }
                    is String -> {
                        // For string flags, we need to use a different method or extend the service
                        // For now, we'll just update the UI
                        // TODO: Implement updateStringFlag in PhixitFlagsService
                    }
                }
            } catch (e: Exception) {
                launch(Dispatchers.Main) {
                    // Rollback changes on error
                    val rolledBack = state.flags.map { flag ->
                        if (flag.name == flagName && oldValue != null) {
                            when (flag) {
                                is ParcelableBoolFlag -> if (oldValue is Boolean) flag.copy(value = oldValue) else flag
                                is ParcelableIntFlag -> if (oldValue is Long) flag.copy(value = oldValue) else flag
                                is ParcelableFloatFlag -> if (oldValue is Long) flag.copy(value = oldValue) else flag
                                is ParcelableStringFlag -> if (oldValue is String) flag.copy(value = oldValue) else flag
                                else -> flag
                            }
                        } else flag
                    }.distinctBy { it.name }
                    state = state.copy(flags = rolledBack, error = "Failed to update flag: ${e.message}")
                    filterFlags()
                }
            }
        }
    }

    fun addFlag(flagName: String, flagValue: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val phixitService = rootDB.getRootDatabaseSafely()
                if (phixitService == null) {
                    launch(Dispatchers.Main) {
                        state = state.copy(error = "Database service not available")
                    }
                    return@launch
                }
                
                phixitService.addBoolFlag(currentPackageName, flagName, flagValue)
                // save for future reapply
                PersistedFlagsRepository.saveFlag(getApplication(), currentPackageName, flagName, flagValue)
                val updatedFlags = phixitService.getBoolFlags(currentPackageName).distinctBy { it.name }
                launch(Dispatchers.Main) {
                    state = state.copy(
                        flags = updatedFlags,
                        showAddDialog = false,
                        newFlagName = "",
                        newFlagValue = false
                    )
                    filterFlags()
                }
            } catch (e: Exception) {
                launch(Dispatchers.Main) {
                    state = state.copy(error = "Failed to add flag: ${e.message}")
                }
            }
        }
    }

    fun showAddDialog() {
        state = state.copy(showAddDialog = true)
    }

    fun hideAddDialog() {
        state = state.copy(showAddDialog = false)
    }

    fun updateNewFlagName(name: String) {
        state = state.copy(newFlagName = name)
    }

    fun updateNewFlagValue(value: Boolean) {
        state = state.copy(newFlagValue = value)
    }

    fun clearError() {
        state = state.copy(error = null)
    }
}

data class FlagsChangerState(
    val isLoading: Boolean = false,
    val flags: List<ParcelableFlagModel> = emptyList(),
    val filteredFlags: List<ParcelableFlagModel> = emptyList(),
    val packageName: String = "",
    val searchQuery: String = "",
    val error: String? = null,
    val showAddDialog: Boolean = false,
    val newFlagName: String = "",
    val newFlagValue: Boolean = false
)
