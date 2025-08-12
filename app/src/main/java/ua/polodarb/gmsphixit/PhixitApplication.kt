package ua.polodarb.gmsphixit

import android.app.Application
import com.google.android.material.color.DynamicColors
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class PhixitApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        
        // Apply dynamic colors if available
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}