package ua.polodarb.gmsphixit.presentation.feature.flagsScanner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import android.util.Log
import ua.polodarb.gmsphixit.core.phixit.InitRootDB
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableFlagModel
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

@HiltViewModel
class FlagsScannerViewModel @Inject constructor(
    private val rootDB: InitRootDB
) : ViewModel() {

    private val _uiState = MutableStateFlow(FlagsScannerUiState())
    val uiState: StateFlow<FlagsScannerUiState> = _uiState.asStateFlow()

    fun scanFlags() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _uiState.value = _uiState.value.copy(isLoading = true, error = null)
                Log.i("FlagsScannerViewModel", "Starting feature scan from database...")
                
                val phixitService = rootDB.getRootDatabaseSafely()
                if (phixitService == null) {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = "Database service not available. Please ensure root access is granted."
                    )
                    return@launch
                }
                
                // First, rescan the database schema to ensure we have the latest structure
                phixitService.rescanDatabaseSchema()
                delay(1000) // Give time for rescan to complete
                
                // Get all available packages from the database
                val allPackages = withTimeout(30.seconds) {
                    phixitService.getEnhancedConfigPackages()
                }
                
                Log.i("FlagsScannerViewModel", "Found ${allPackages.size} packages in database")
                
                if (allPackages.isEmpty()) {
                    Log.w("FlagsScannerViewModel", "No packages found in database, attempting to populate defaults...")
                    // Try to populate with default packages if none exist
                    try {
                        phixitService.rescanDatabaseSchema() // This should trigger default population
                        delay(2000)
                        val retryPackages = phixitService.getEnhancedConfigPackages()
                        if (retryPackages.isNotEmpty()) {
                            Log.i("FlagsScannerViewModel", "Successfully populated ${retryPackages.size} default packages")
                            allPackages.addAll(retryPackages)
                        }
                    } catch (e: Exception) {
                        Log.e("FlagsScannerViewModel", "Error populating default packages: ${e.message}")
                    }
                }
                
                // Scan for features/flags in each package
                val allFeatures = mutableListOf<FeatureInfo>()
                var totalFlagsFound = 0
                
                for (packageName in allPackages) {
                    try {
                        // Get flags for this package using available methods
                        val boolFlags = phixitService.getBoolFlags(packageName)
                        val allFlags = phixitService.getAllFlags(packageName)
                        val totalFlags = boolFlags.size + allFlags.size
                        
                        if (totalFlags > 0) {
                            totalFlagsFound += totalFlags
                            
                            // Create feature info for this package
                            allFeatures.add(
                                FeatureInfo(
                                    packageName = packageName,
                                    flagCount = totalFlags,
                                    boolFlags = boolFlags,
                                    allFlags = allFlags
                                )
                            )
                            
                            Log.d("FlagsScannerViewModel", "Package $packageName has $totalFlags features")
                        } else {
                            // Still include the package even if no flags found
                            allFeatures.add(
                                FeatureInfo(
                                    packageName = packageName,
                                    flagCount = 0,
                                    boolFlags = emptyList(),
                                    allFlags = emptyList()
                                )
                            )
                        }
                    } catch (e: Exception) {
                        Log.w("FlagsScannerViewModel", "Could not extract features from $packageName: ${e.message}")
                        // Still include the package even if we can't extract features
                        allFeatures.add(
                            FeatureInfo(
                                packageName = packageName,
                                flagCount = 0,
                                boolFlags = emptyList(),
                                allFlags = emptyList()
                            )
                        )
                    }
                }
                
                Log.i("FlagsScannerViewModel", "Scan complete: ${allFeatures.size} packages, $totalFlagsFound total flags")
                
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    flags = allFeatures,
                    scanSummary = "Found ${allFeatures.size} packages with $totalFlagsFound total features"
                )
                
            } catch (e: Exception) {
                Log.e("FlagsScannerViewModel", "Error scanning features: ${e.message}", e)
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = "Scan failed: ${e.message}"
                )
            }
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
    
    fun clearScanResults() {
        _uiState.value = _uiState.value.copy(
            flags = emptyList(),
            scanSummary = null
        )
    }
}

data class FeatureInfo(
    val packageName: String,
    val flagCount: Int,
    val boolFlags: List<ParcelableFlagModel>,
    val allFlags: List<ParcelableFlagModel>
)

data class FlagsScannerUiState(
    val isLoading: Boolean = false,
    val flags: List<FeatureInfo> = emptyList(),
    val error: String? = null,
    val scanSummary: String? = null
)
