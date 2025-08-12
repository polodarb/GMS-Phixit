package ua.polodarb.gmsphixit.presentation

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.microsoft.clarity.Clarity
import com.microsoft.clarity.ClarityConfig
import com.microsoft.clarity.models.LogLevel
import dagger.hilt.android.AndroidEntryPoint
import ua.polodarb.gmsphixit.presentation.core.ui.theme.GMSPhixitTheme
import ua.polodarb.gmsphixit.presentation.navigation.NavigationManager
import ua.polodarb.gmsphixit.presentation.navigation.RootNavDisplay
import ua.polodarb.gmsphixit.presentation.navigation.ScreenDestination
import ua.polodarb.gmsphixit.core.phixit.InitRootDB
import ua.polodarb.gmsphixit.core.shell.InitShell
import ua.polodarb.gmsphixit.core.network.GMSNetworkBlocker
import ua.polodarb.gmsphixit.core.monitor.GMSOverrideDetector
import javax.inject.Inject
import android.util.Log

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var rootDBInitializer: InitRootDB

    @Inject
    lateinit var navigationManager: NavigationManager
    
    // Protection services
    private lateinit var networkBlocker: GMSNetworkBlocker
    private lateinit var overrideDetector: GMSOverrideDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        val config = ClarityConfig(
            projectId = "sewjadu3ol", // yeah yeah hardcode moment
            logLevel = LogLevel.Error
        )
        Clarity.initialize(applicationContext, config)

        val startDestination = navigationManager.getInitialDestination()

        // Always initialize shell and database for root access
        InitShell.initShell()
        rootDBInitializer.initRootDB()
        
        // Initialize and start protection services if starting with PackagePicker
        if (startDestination == ScreenDestination.PackagePicker) {
            initializeProtectionServices()
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                Color.Transparent.toArgb(),
                Color.Transparent.toArgb()
            ),
            navigationBarStyle = SystemBarStyle.light(
                Color.Transparent.toArgb(),
                Color.Transparent.toArgb()
            )
        )

        setContent {
            val backStack = rememberSaveable { mutableStateListOf<ScreenDestination>(startDestination) }
            GMSPhixitTheme {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest
                ) {
                    RootNavDisplay(backStack = backStack)
                }
            }
        }
    }
    
    /**
     * Initialize and start all protection mechanisms
     */
    private fun initializeProtectionServices() {
        try {
            Log.i("MainActivity", "Initializing GMS protection services...")
            
            // Initialize network blocker
            networkBlocker = GMSNetworkBlocker(this)
            
            // Initialize override detector
            overrideDetector = GMSOverrideDetector(this)
            
            // Start monitoring for override attempts
            overrideDetector.startMonitoring()
            
            // Start network blocking to prevent initial GMS sync
            networkBlocker.startBlocking()
            
            // Schedule network blocking to stop after system stabilizes
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                try {
                    networkBlocker.stopBlocking()
                    Log.i("MainActivity", "Initial network blocking stopped after system stabilization")
                } catch (e: Exception) {
                    Log.e("MainActivity", "Error stopping initial network blocking: ${e.message}", e)
                }
            }, 5 * 60 * 1000) // 5 minutes
            
            Log.i("MainActivity", "GMS protection services initialized successfully")
            
        } catch (e: Exception) {
            Log.e("MainActivity", "Error initializing protection services: ${e.message}", e)
        }
    }
    
    override fun onDestroy() {
        super.onDestroy()
        
        try {
            // Stop protection services
            if (::overrideDetector.isInitialized) {
                overrideDetector.stopMonitoring()
            }
            
            if (::networkBlocker.isInitialized) {
                networkBlocker.stopBlocking()
            }
            
            // Clean up database connection
            rootDBInitializer.cleanup()
            
            Log.i("MainActivity", "Protection services and database connection stopped")
            
        } catch (e: Exception) {
            Log.e("MainActivity", "Error stopping protection services: ${e.message}", e)
        }
    }
}