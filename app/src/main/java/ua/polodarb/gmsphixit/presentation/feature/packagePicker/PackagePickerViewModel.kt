package ua.polodarb.gmsphixit.presentation.feature.packagePicker

import android.app.Application
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Duration.Companion.milliseconds
import ua.polodarb.gmsphixit.core.phixit.InitRootDB
import javax.inject.Inject
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableFlagModel
import ua.polodarb.gmsphixit.core.phixit.model.BaseFlagModel
import ua.polodarb.gmsphixit.core.phixit.model.toParcelable
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableBoolFlag

/**
 * Data class to hold flag information for a package
 */
data class PackageFlags(
    val packageName: String,
    val boolFlags: List<ParcelableFlagModel>,
    val allFlags: List<ParcelableFlagModel>,
    val totalCount: Int,
    val lastUpdated: Long = System.currentTimeMillis()
)

@HiltViewModel
class PackagePickerViewModel @Inject constructor(
    application: Application,
    private val rootDB: InitRootDB
) : AndroidViewModel(application) {

    var state by mutableStateOf(PackagePickerState())
        private set

    var expandedSections by mutableStateOf(setOf<String>())
        private set

    var loadingSections by mutableStateOf(setOf<String>())
        private set

    private var searchJob: kotlinx.coroutines.Job? = null
    private var refreshJob: kotlinx.coroutines.Job? = null
    
    // Database change monitoring
    private val _databaseChangeDetected = MutableStateFlow(false)
    val databaseChangeDetected: StateFlow<Boolean> = _databaseChangeDetected.asStateFlow()
    
    // Auto-refresh state
    private val _autoRefreshEnabled = MutableStateFlow(true)
    val autoRefreshEnabled: StateFlow<Boolean> = _autoRefreshEnabled.asStateFlow()

    // State for populate features functionality
    private val _isPopulatingFeatures = MutableStateFlow(false)
    val isPopulatingFeatures: StateFlow<Boolean> = _isPopulatingFeatures
    
    private val _populateFeaturesProgress = MutableStateFlow<String>("")
    val populateFeaturesProgress: StateFlow<String> = _populateFeaturesProgress

    // State for storing flag data for each package
    private val _packageFlags = MutableStateFlow<Map<String, PackageFlags>>(emptyMap())
    val packageFlags: StateFlow<Map<String, PackageFlags>> = _packageFlags
    
    // State for currently selected package flags
    private val _selectedPackageFlags = MutableStateFlow<PackageFlags?>(null)
    val selectedPackageFlags: StateFlow<PackageFlags?> = _selectedPackageFlags
    
    // State for flag loading
    private val _isLoadingFlags = MutableStateFlow(false)
    val isLoadingFlags: StateFlow<Boolean> = _isLoadingFlags
    
    // State for flag loading error
    private val _flagLoadingError = MutableStateFlow<String?>(null)
    val flagLoadingError: StateFlow<String?> = _flagLoadingError

    init {
        state = state.copy(isLoading = true)
        observeDBInit()
        startDatabaseChangeMonitoring()
    }

    private fun observeDBInit() {
        viewModelScope.launch {
            rootDB.databaseInitializationStateFlow.collectLatest { dbState ->
                if (dbState.isInitialized) {
        loadPackages()
                    // Start periodic refresh when database is available
                    startPeriodicRefresh()
                } else {
                    state = state.copy(isLoading = true)
                    if (dbState.error != null) {
                        Log.e("PackagePickerViewModel", "Database initialization error: ${dbState.error}")
                        // Keep trying to load packages even if there was an error
                        // The retry mechanism in InitRootDB will handle reconnection
                    }
                }
            }
        }
    }
    
    /**
     * Start monitoring for database changes
     */
    private fun startDatabaseChangeMonitoring() {
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    delay(5000) // Check every 5 seconds
                    if (rootDB.isDatabaseInitialized()) {
                        val currentPackageCount = getCurrentPackageCount()
                        if (currentPackageCount != state.sections.sumOf { it.packages.size }) {
                            Log.i("PackagePickerViewModel", "Database change detected, reloading packages...")
                            _databaseChangeDetected.value = true
                            loadPackages()
                        }
                    }
                } catch (e: Exception) {
                    Log.e("PackagePickerViewModel", "Error monitoring database changes: ${e.message}")
                }
            }
        }
    }
    
    /**
     * Start periodic refresh of packages
     */
    private fun startPeriodicRefresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    delay(30000) // Refresh every 30 seconds
                    if (autoRefreshEnabled.value && rootDB.isDatabaseInitialized()) {
                        Log.d("PackagePickerViewModel", "Performing periodic package refresh...")
                        loadPackages()
                    }
                } catch (e: Exception) {
                    Log.e("PackagePickerViewModel", "Error in periodic refresh: ${e.message}")
                }
            }
        }
    }
    
    /**
     * Get current package count from database
     */
    private suspend fun getCurrentPackageCount(): Int {
        return try {
            val phixitService = rootDB.getRootDatabaseSafely()
            phixitService?.getEnhancedConfigPackages()?.size ?: 0
        } catch (e: Exception) {
            Log.e("PackagePickerViewModel", "Error getting package count: ${e.message}")
            0
        }
    }

    fun onSearch(query: String) {
        state = state.copy(searchQuery = query)
        
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(300.milliseconds)
            filterPackages()
        }
    }

    fun toggleManualInput() {
        state = state.copy(showManualInput = !state.showManualInput)
    }

    fun onManualPackageChange(packageName: String) {
        state = state.copy(manualPackageName = packageName)
    }

    fun onManualPackageSubmit(onClick: (packageName: String, appName: String) -> Unit) {
        val packageName = state.manualPackageName.trim()
        if (packageName.isNotEmpty()) {
            onClick(packageName, "Manual Package")
        }
    }

    fun toggleSection(packageName: String) {
        if (expandedSections.contains(packageName)) {
            expandedSections = expandedSections - packageName
        } else {
            expandedSections = expandedSections + packageName
            if (!loadingSections.contains(packageName)) {
                loadingSections = loadingSections + packageName
                viewModelScope.launch(Dispatchers.Default) {
                    kotlinx.coroutines.delay(500)
                    loadingSections = loadingSections - packageName
                }
            }
        }
    }
    
    /**
     * Manually refresh packages
     */
    fun refreshPackages() {
        viewModelScope.launch {
            state = state.copy(isLoading = true)
            loadPackages()
        }
    }
    
    /**
     * Toggle auto-refresh functionality
     */
    fun toggleAutoRefresh() {
        _autoRefreshEnabled.value = !_autoRefreshEnabled.value
        if (_autoRefreshEnabled.value) {
            startPeriodicRefresh()
        } else {
            refreshJob?.cancel()
        }
    }
    
    /**
     * Force reload packages with database rescan
     */
    fun forceReloadPackages() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                state = state.copy(isLoading = true)
                val phixitService = rootDB.getRootDatabaseSafely()
                phixitService?.rescanDatabaseSchema()
                delay(2000)
                loadPackages()
            } catch (e: Exception) {
                Log.e("PackagePickerViewModel", "Error in force reload: ${e.message}")
                state = state.copy(isLoading = false)
            }
        }
    }

    /**
     * Populate features directly from the database into the feature picker
     * Enhanced with loading indicators and schema version compatibility checks
     */
    fun populateFeaturesFromDatabase() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Set loading state
                _isPopulatingFeatures.value = true
                _populateFeaturesProgress.value = "Initializing feature population..."
                state = state.copy(isLoading = true)
                
                Log.i("PackagePickerViewModel", "Starting enhanced feature population from database...")
                
                // Step 1: Check database initialization
                _populateFeaturesProgress.value = "Checking database initialization..."
                if (!rootDB.isDatabaseInitialized()) {
                    Log.w("PackagePickerViewModel", "Database not yet initialized, waiting...")
                    _populateFeaturesProgress.value = "Waiting for database initialization..."
                    
                    // Wait for database to be initialized with timeout
                    var attempts = 0
                    val maxAttempts = 15 // 15 seconds timeout
                    while (!rootDB.isDatabaseInitialized() && attempts < maxAttempts) {
                        delay(1000)
                        attempts++
                        _populateFeaturesProgress.value = "Waiting for database initialization... attempt $attempts/$maxAttempts"
                        Log.d("PackagePickerViewModel", "Waiting for database initialization... attempt $attempts")
                    }
                    
                    if (!rootDB.isDatabaseInitialized()) {
                        val errorMsg = "Database failed to initialize after $maxAttempts attempts"
                        Log.e("PackagePickerViewModel", errorMsg)
                        _populateFeaturesProgress.value = "❌ $errorMsg"
                        state = state.copy(isLoading = false)
                        _isPopulatingFeatures.value = false
                        return@launch
                    }
                }
                
                _populateFeaturesProgress.value = "✅ Database initialized successfully"
                Log.i("PackagePickerViewModel", "Database is initialized, proceeding with feature population")
                
                // Step 2: Get database service
                _populateFeaturesProgress.value = "Obtaining database service..."
                val phixitService = rootDB.getRootDatabaseSafely()
                if (phixitService == null) {
                    val errorMsg = "Database service not available"
                    Log.e("PackagePickerViewModel", errorMsg)
                    _populateFeaturesProgress.value = "❌ $errorMsg"
                    state = state.copy(isLoading = false)
                    _isPopulatingFeatures.value = false
                    return@launch
                }
                
                _populateFeaturesProgress.value = "✅ Database service obtained successfully"
                Log.i("PackagePickerViewModel", "Database service obtained successfully")
                
                // Step 3: Check schema version compatibility
                _populateFeaturesProgress.value = "Checking schema version compatibility..."
                try {
                    val dbVersion = phixitService.getDbVersion()
                    val isPhixitSupported = phixitService.isPhixitSchemaSupported()
                    val schemaInfo = phixitService.getSchemaInfo()
                    
                    Log.i("PackagePickerViewModel", "Current database version: $dbVersion")
                    Log.i("PackagePickerViewModel", "Phixit schema supported: $isPhixitSupported")
                    Log.i("PackagePickerViewModel", "Schema info: $schemaInfo")
                    
                    if (!isPhixitSupported) {
                        val warningMsg = "Database may not fully support Phixit schema (Version: $dbVersion)"
                        Log.w("PackagePickerViewModel", warningMsg)
                        _populateFeaturesProgress.value = "⚠️ $warningMsg"
                        
                        // Continue anyway, but log the warning
                        _populateFeaturesProgress.value = "⚠️ Limited schema support detected, attempting to continue..."
                    } else {
                        _populateFeaturesProgress.value = "✅ Database version $dbVersion - Phixit schema compatible"
                    }
                } catch (e: Exception) {
                    Log.w("PackagePickerViewModel", "Could not determine schema compatibility: ${e.message}")
                    _populateFeaturesProgress.value = "⚠️ Could not determine schema compatibility, continuing..."
                }
                
                // Step 4: Rescan database schema
                _populateFeaturesProgress.value = "Rescanning database schema..."
                Log.i("PackagePickerViewModel", "Rescanning database schema...")
                val rescanResult = phixitService.rescanDatabaseSchema()
                Log.i("PackagePickerViewModel", "Database rescan result: $rescanResult")
                
                if (!rescanResult) {
                    Log.w("PackagePickerViewModel", "Database rescan failed, but continuing...")
                    _populateFeaturesProgress.value = "⚠️ Database rescan failed, but continuing..."
                } else {
                    _populateFeaturesProgress.value = "✅ Database schema rescanned successfully"
                }
                
                delay(1000) // Give time for rescan to complete
                
                // Step 5: Get enhanced config packages
                _populateFeaturesProgress.value = "Discovering available packages..."
                Log.i("PackagePickerViewModel", "Getting enhanced config packages...")
                val allPackages = withTimeout(30.seconds) {
                    phixitService.getEnhancedConfigPackages()
                }
                
                Log.i("PackagePickerViewModel", "Found ${allPackages.size} packages in database")
                _populateFeaturesProgress.value = "✅ Found ${allPackages.size} packages in database"
                
                if (allPackages.isNotEmpty()) {
                    allPackages.take(5).forEach { pkg ->
                        Log.d("PackagePickerViewModel", "Sample package: $pkg")
                    }
                }
                
                // Step 6: Handle empty package list
                if (allPackages.isEmpty()) {
                    Log.w("PackagePickerViewModel", "No packages found in database, attempting to populate defaults...")
                    _populateFeaturesProgress.value = "No packages found, attempting to populate defaults..."
                    
                    try {
                        phixitService.rescanDatabaseSchema() // This should trigger default population
                        delay(2000)
                        val retryPackages = phixitService.getEnhancedConfigPackages()
                        if (retryPackages.isNotEmpty()) {
                            Log.i("PackagePickerViewModel", "Successfully populated ${retryPackages.size} default packages")
                            _populateFeaturesProgress.value = "✅ Successfully populated ${retryPackages.size} default packages"
                            allPackages.addAll(retryPackages)
                        } else {
                            _populateFeaturesProgress.value = "⚠️ Still no packages found after default population attempt"
                        }
                    } catch (e: Exception) {
                        Log.e("PackagePickerViewModel", "Error populating default packages: ${e.message}")
                        _populateFeaturesProgress.value = "❌ Error populating default packages: ${e.message}"
                    }
                }
                
                // Step 7: Extract features from packages
                _populateFeaturesProgress.value = "Extracting features from packages..."
                val packagesWithFeatures = mutableListOf<String>()
                var totalFeaturesFound = 0
                
                for ((index, packageName) in allPackages.withIndex()) {
                    try {
                        _populateFeaturesProgress.value = "Processing package ${index + 1}/${allPackages.size}: $packageName"
                        Log.d("PackagePickerViewModel", "Processing package: $packageName")
                        
                        // Get flags for this package using available methods
                        val boolFlags = phixitService.getBoolFlags(packageName)
                        val allFlags = phixitService.getAllFlags(packageName)
                        val totalFlags = boolFlags.size + allFlags.size
                        
                        totalFeaturesFound += totalFlags
                        Log.d("PackagePickerViewModel", "Package $packageName: boolFlags=${boolFlags.size}, allFlags=${allFlags.size}, total=$totalFlags")
                        
                        if (totalFlags > 0) {
                            packagesWithFeatures.add(packageName)
                            Log.d("PackagePickerViewModel", "Package $packageName has $totalFlags features")
                        } else {
                            // Still include the package even if no flags found
                            packagesWithFeatures.add(packageName)
                            Log.d("PackagePickerViewModel", "Package $packageName added (no flags found)")
                        }
                    } catch (e: Exception) {
                        Log.w("PackagePickerViewModel", "Could not extract features from $packageName: ${e.message}")
                        // Still include the package even if we can't extract features
                        packagesWithFeatures.add(packageName)
                    }
                }
                
                _populateFeaturesProgress.value = "✅ Feature extraction complete: ${packagesWithFeatures.size} packages, $totalFeaturesFound total features"
                Log.i("PackagePickerViewModel", "Total packages with features: ${packagesWithFeatures.size}")
                
                // Step 8: Load packages with features
                _populateFeaturesProgress.value = "Loading packages into UI..."
                loadPackagesWithFeatures(packagesWithFeatures)
                
                _populateFeaturesProgress.value = "✅ Feature population completed successfully!"
                
            } catch (e: TimeoutCancellationException) {
                val errorMsg = "Feature population timed out"
                Log.e("PackagePickerViewModel", errorMsg)
                _populateFeaturesProgress.value = "❌ $errorMsg"
                state = state.copy(isLoading = false)
            } catch (e: Exception) {
                val errorMsg = "Error populating features: ${e.message}"
                Log.e("PackagePickerViewModel", errorMsg, e)
                _populateFeaturesProgress.value = "❌ $errorMsg"
                state = state.copy(isLoading = false)
            } finally {
                // Always reset loading states
                _isPopulatingFeatures.value = false
                state = state.copy(isLoading = false)
                
                // Clear progress after a delay to show completion
                delay(3000)
                _populateFeaturesProgress.value = ""
            }
        }
    }

    /**
     * Load packages with enhanced feature discovery and flag storage
     */
    private suspend fun loadPackagesWithFeatures(allPackages: List<String>) {
        try {
            Log.i("PackagePickerViewModel", "Starting enhanced package loading with flag storage...")
            
            val pm = getApplication<Application>().packageManager
            val allPackagesInfo = pm.getInstalledPackages(PackageManager.GET_META_DATA)
            val installedApps = allPackagesInfo.mapNotNull { it.applicationInfo }
            val appMap = installedApps
                .filter {
                    val pkg = it.packageName.lowercase()
                    pkg.contains("android") || pkg.contains("bkb") || pkg.contains("google")
                }
                .associateBy { it.packageName }
            
            val used = mutableSetOf<String>()
            val sections = mutableListOf<AppSection>()
            val packageFlagsMap = mutableMapOf<String, PackageFlags>()
            
            // Get database service for flag retrieval
            val phixitService = rootDB.getRootDatabaseSafely()
            if (phixitService == null) {
                Log.e("PackagePickerViewModel", "Database service not available for flag loading")
                throw RuntimeException("Database service not available")
            }
            
            for ((pkgName, appInfo) in appMap) {
                val matched = allPackages.filter { it.substringAfter('#', it) == pkgName }
                if (matched.isNotEmpty()) {
                    // Store flags for this package
                    for (matchedPackage in matched) {
                        try {
                            val boolFlags = phixitService.getBoolFlags(matchedPackage)
                            val allFlags = phixitService.getAllFlags(matchedPackage)
                            val totalCount = boolFlags.size + allFlags.size
                            
                            val packageFlags = PackageFlags(
                                packageName = matchedPackage,
                                boolFlags = boolFlags,
                                allFlags = allFlags,
                                totalCount = totalCount
                            )
                            
                            packageFlagsMap[matchedPackage] = packageFlags
                            Log.d("PackagePickerViewModel", "Stored flags for $matchedPackage: $totalCount total flags")
                            
                        } catch (e: Exception) {
                            Log.w("PackagePickerViewModel", "Could not retrieve flags for $matchedPackage: ${e.message}")
                            // Create empty package flags entry
                            packageFlagsMap[matchedPackage] = PackageFlags(
                                packageName = matchedPackage,
                                boolFlags = emptyList(),
                                allFlags = emptyList(),
                                totalCount = 0
                            )
                        }
                    }
                    
                    sections.add(
                        AppSection(
                            appName = pm.getApplicationLabel(appInfo).toString(),
                            appIcon = pm.getApplicationIcon(appInfo),
                            packageName = pkgName,
                            packages = matched
                        )
                    )
                    used.addAll(matched)
                }
            }
            
            val others = allPackages.filter { it !in used }
            if (others.isNotEmpty()) {
                // Store flags for "other" packages
                for (otherPackage in others) {
                    try {
                        val boolFlags = phixitService.getBoolFlags(otherPackage)
                        val allFlags = phixitService.getAllFlags(otherPackage)
                        val totalCount = boolFlags.size + allFlags.size
                        
                        val packageFlags = PackageFlags(
                            packageName = otherPackage,
                            boolFlags = boolFlags,
                            allFlags = allFlags,
                            totalCount = totalCount
                        )
                        
                        packageFlagsMap[otherPackage] = packageFlags
                        Log.d("PackagePickerViewModel", "Stored flags for other package $otherPackage: $totalCount total flags")
                        
                    } catch (e: Exception) {
                        Log.w("PackagePickerViewModel", "Could not retrieve flags for other package $otherPackage: ${e.message}")
                        packageFlagsMap[otherPackage] = PackageFlags(
                            packageName = otherPackage,
                            boolFlags = emptyList(),
                            allFlags = emptyList(),
                            totalCount = 0
                        )
                    }
                }
                
                sections.add(AppSection("Others", null, "others", others))
            }
            
            val sortedSections = sections.sortedWith(
                compareBy<AppSection> { it.appName == "Others" }.thenBy { it.appName }
            )
            
            // Update all state variables
            _packageFlags.value = packageFlagsMap
            state = state.copy(
                        isLoading = false,
                sections = sortedSections,
                filteredSections = sortedSections
            )
            
            Log.i("PackagePickerViewModel", "Successfully loaded ${sortedSections.size} sections with ${sortedSections.sumOf { it.packages.size }} total packages")
            Log.i("PackagePickerViewModel", "Stored flags for ${packageFlagsMap.size} packages")
            
            // Log some sample data for debugging
            packageFlagsMap.entries.take(3).forEach { (pkg, flags) ->
                Log.d("PackagePickerViewModel", "Sample package flags - $pkg: ${flags.totalCount} flags")
            }
            
        } catch (e: Exception) {
            Log.e("PackagePickerViewModel", "Error loading packages with features: ${e.message}", e)
            state = state.copy(isLoading = false)
            throw e
        }
    }

    private fun loadPackages() {
        viewModelScope.launch(Dispatchers.IO) {
            state = state.copy(isLoading = true)
            try {
                val phixitService = rootDB.getRootDatabaseSafely()
                if (phixitService == null) {
                    state = state.copy(isLoading = false)
                    throw RuntimeException("Database service is not available. Please ensure root access is granted and the database is accessible.")
                }
                
                val allPackages = withTimeout(20.seconds) {
                    phixitService.getEnhancedConfigPackages()
                }
                
                // If no packages found, try to populate with defaults
                if (allPackages.isEmpty()) {
                    Log.w("PackagePickerViewModel", "No packages found, attempting to populate defaults...")
                    try {
                        // Trigger database rescan to populate default packages
                        phixitService.rescanDatabaseSchema()
                        delay(1000)
                        
                        // Try to get packages again
                        val retryPackages = phixitService.getEnhancedConfigPackages()
                        if (retryPackages.isNotEmpty()) {
                            Log.i("PackagePickerViewModel", "Successfully populated ${retryPackages.size} default packages")
                            allPackages.addAll(retryPackages)
                }
            } catch (e: Exception) {
                        Log.e("PackagePickerViewModel", "Error populating default packages: ${e.message}")
                    }
                }
                
                val pm = getApplication<Application>().packageManager
                val allPackagesInfo = pm.getInstalledPackages(PackageManager.GET_META_DATA)
                val installedApps = allPackagesInfo.mapNotNull { it.applicationInfo }
                val appMap = installedApps
                    .filter {
                        val pkg = it.packageName.lowercase()
                        pkg.contains("android") || pkg.contains("bkb") || pkg.contains("google")
                    }
                    .associateBy { it.packageName }
                val used = mutableSetOf<String>()
                val sections = mutableListOf<AppSection>()
                for ((pkgName, appInfo) in appMap) {
                    val matched = allPackages.filter { it.substringAfter('#', it) == pkgName }
                    if (matched.isNotEmpty()) {
                        sections.add(
                            AppSection(
                                appName = pm.getApplicationLabel(appInfo).toString(),
                                appIcon = pm.getApplicationIcon(appInfo),
                                packageName = pkgName,
                                packages = matched
                            )
                        )
                        used.addAll(matched)
                    }
                }
                val others = allPackages.filter { it !in used }
                if (others.isNotEmpty()) {
                    sections.add(AppSection("Others", null, "others", others))
                }
                val sortedSections = sections.sortedWith(
                    compareBy<AppSection> { it.appName == "Others" }.thenBy { it.appName }
                )
                
                // Update state with new data
                state = state.copy(
                    isLoading = false,
                    sections = sortedSections,
                    filteredSections = sortedSections
                )
                
                // Reset database change detection
                _databaseChangeDetected.value = false
                
                Log.i("PackagePickerViewModel", "Successfully loaded ${sortedSections.size} sections with ${sortedSections.sumOf { it.packages.size }} total packages")
                
            } catch (e: TimeoutCancellationException) {
                throw RuntimeException("Loading packages timed out, current timeout is 20 seconds", e)
            } catch (e: Exception) {
                state = state.copy(isLoading = false)
                Log.e("PackagePickerViewModel", "Error loading packages: ${e.message}", e)
                throw e
            }
        }
    }

    private fun filterPackages() {
        val query = state.searchQuery.trim().lowercase()
        if (query.isBlank()) {
            state = state.copy(filteredSections = state.sections)
            return
        }
        val filtered = state.sections.mapNotNull { section ->
            val filteredPkgs = section.packages.filter { it.contains(query, true) }
            if (section.appName.contains(query, true) || filteredPkgs.isNotEmpty()) {
                section.copy(packages = filteredPkgs)
            } else null
        }.filter { it.packages.isNotEmpty() }
        state = state.copy(filteredSections = filtered)
    }
    
    /**
     * Load flags for a specific package when selected
     */
    fun loadFlagsForPackage(packageName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _isLoadingFlags.value = true
                _flagLoadingError.value = null
                _selectedPackageFlags.value = null
                
                Log.i("PackagePickerViewModel", "Loading flags for package: $packageName")
                
                // Check if we already have flags cached
                val cachedFlags = _packageFlags.value[packageName]
                if (cachedFlags != null && cachedFlags.totalCount > 0) {
                    Log.d("PackagePickerViewModel", "Using cached flags for $packageName: ${cachedFlags.totalCount} flags")
                    _selectedPackageFlags.value = cachedFlags
                    _isLoadingFlags.value = false
                    return@launch
                }
                
                // If not cached or empty, fetch from database
                val phixitService = rootDB.getRootDatabaseSafely()
                if (phixitService == null) {
                    val errorMsg = "Database service not available"
                    Log.e("PackagePickerViewModel", errorMsg)
                    _flagLoadingError.value = errorMsg
                    _isLoadingFlags.value = false
                    return@launch
                }
                
                Log.d("PackagePickerViewModel", "Fetching fresh flags for $packageName from database...")
                
                val boolFlags = phixitService.getBoolFlags(packageName)
                val allFlags = phixitService.getAllFlags(packageName)
                val totalCount = boolFlags.size + allFlags.size
                
                Log.d("PackagePickerViewModel", "Retrieved flags for $packageName: boolFlags=${boolFlags.size}, allFlags=${allFlags.size}, total=$totalCount")
                
                val packageFlags = PackageFlags(
                    packageName = packageName,
                    boolFlags = boolFlags,
                    allFlags = allFlags,
                    totalCount = totalCount
                )
                
                // Update both the selected flags and the cache
                _selectedPackageFlags.value = packageFlags
                _packageFlags.value = _packageFlags.value + (packageName to packageFlags)
                
                Log.i("PackagePickerViewModel", "Successfully loaded flags for $packageName: $totalCount total flags")
                
            } catch (e: Exception) {
                val errorMsg = "Error loading flags for $packageName: ${e.message}"
                Log.e("PackagePickerViewModel", errorMsg, e)
                _flagLoadingError.value = errorMsg
            } finally {
                _isLoadingFlags.value = false
            }
        }
    }
    
    /**
     * Clear the selected package flags
     */
    fun clearSelectedPackageFlags() {
        _selectedPackageFlags.value = null
        _flagLoadingError.value = null
    }
    
    /**
     * Refresh flags for a specific package
     */
    fun refreshFlagsForPackage(packageName: String) {
        // Remove from cache to force fresh fetch
        _packageFlags.value = _packageFlags.value - packageName
        loadFlagsForPackage(packageName)
    }
    
    override fun onCleared() {
        super.onCleared()
        searchJob?.cancel()
        refreshJob?.cancel()
    }
}

data class AppSection(
    val appName: String,
    val appIcon: Drawable?,
    val packageName: String,
    val packages: List<String>
)

data class PackagePickerState(
    val isLoading: Boolean = false,
    val sections: List<AppSection> = emptyList(),
    val filteredSections: List<AppSection> = emptyList(),
    val searchQuery: String = "",
    val showManualInput: Boolean = false,
    val manualPackageName: String = ""
)
