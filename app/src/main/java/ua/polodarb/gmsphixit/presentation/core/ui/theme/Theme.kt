package ua.polodarb.gmsphixit.presentation.core.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

// Simplified expressive color schemes
private val DarkColorScheme = darkColorScheme(
    primary = ExpressivePurple80,
    secondary = ExpressivePurpleGrey80,
    tertiary = ExpressivePink80,
    surface = ExpressiveSurfaceDark,
    surfaceContainer = ExpressiveSurfaceContainerDark,
    surfaceContainerHigh = ExpressiveSurfaceContainerHighDark,
    surfaceContainerLow = ExpressiveSurfaceContainerLowDark,
    surfaceContainerLowest = ExpressiveSurfaceContainerLowestDark,
    onSurface = ExpressiveOnSurfaceDark,
    onSurfaceVariant = ExpressiveOnSurfaceVariantDark
)

private val LightColorScheme = lightColorScheme(
    primary = ExpressivePurple40,
    secondary = ExpressivePurpleGrey40,
    tertiary = ExpressivePink40,
    surface = ExpressiveSurfaceLight,
    surfaceContainer = ExpressiveSurfaceContainerLight,
    surfaceContainerHigh = ExpressiveSurfaceContainerHighLight,
    surfaceContainerLow = ExpressiveSurfaceContainerLowLight,
    surfaceContainerLowest = ExpressiveSurfaceContainerLowestLight,
    onSurface = ExpressiveOnSurfaceLight,
    onSurfaceVariant = ExpressiveOnSurfaceVariantLight
)

@Composable
fun GMSPhixitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val view = LocalView.current
    val window = (view.context as? Activity)?.window

    SideEffect {
        window?.let {
            // Enable edge-to-edge design
            WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !darkTheme
            // Enable expressive design features
            WindowCompat.getInsetsController(it, view).isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ExpressiveTypography,
        content = content
    )
}