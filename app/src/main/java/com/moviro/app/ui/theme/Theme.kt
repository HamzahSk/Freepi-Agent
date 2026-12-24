package com.moviro.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.moviro.app.data.ThemeMode
import com.moviro.app.ui.util.findActivity

// Semantic aliases keep all existing screens, skeletons and library rows theme-aware.
val Background: Color @Composable get() = MaterialTheme.colorScheme.background
val Surface: Color @Composable get() = MaterialTheme.colorScheme.surface
val SurfaceElevated: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainerHigh
val SurfaceGlass: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainer
val Primary: Color @Composable get() = MaterialTheme.colorScheme.primary
val PrimarySoft: Color @Composable get() = MaterialTheme.colorScheme.primaryContainer
val Accent: Color @Composable get() = MaterialTheme.colorScheme.tertiary
val TextPrimary: Color @Composable get() = MaterialTheme.colorScheme.onSurface
val TextSecondary: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val Outline: Color @Composable get() = MaterialTheme.colorScheme.outline
val Success: Color @Composable get() = MaterialTheme.colorScheme.secondary

internal val DarkScheme = darkColorScheme(
    // Midnight Cinema: teal primary + gold tertiary on a navy-black base.
    primary = CinemaTealBright, onPrimary = Color(0xFF06382C),
    primaryContainer = CinemaTealDeep, onPrimaryContainer = Color(0xFFE6FFF6),
    secondary = Color(0xFFA5DBCE), onSecondary = Color(0xFF12372F),
    secondaryContainer = Color(0xFF24453F), onSecondaryContainer = Color(0xFFBFEDE0),
    tertiary = CinemaGold, onTertiary = Color(0xFF462A00),
    tertiaryContainer = Color(0xFF493926), onTertiaryContainer = Color(0xFFFFDEAA),
    background = Color(0xFF0A101B), onBackground = Color(0xFFE8EFF8),
    surface = Color(0xFF101927), onSurface = Color(0xFFE8EFF8),
    surfaceContainerLowest = Color(0xFF070C14), surfaceContainerLow = Color(0xFF121C2B),
    surfaceContainer = Color(0xFF162233), surfaceContainerHigh = Color(0xFF1E2D42), surfaceContainerHighest = Color(0xFF29394F),
    surfaceVariant = Color(0xFF1E2D42), onSurfaceVariant = Color(0xFFBCCBDB),
    outline = Color(0xFF8595AA), outlineVariant = Color(0xFF31435A),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF5E272A), onErrorContainer = Color(0xFFFFDAD6),
)
internal val LightScheme = lightColorScheme(
    primary = CinemaTealDeep, onPrimary = Color.White,
    primaryContainer = Color(0xFFC3ECD7), onPrimaryContainer = Color(0xFF073C2A),
    secondary = Color(0xFF36665A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFC3ECD7), onSecondaryContainer = Color(0xFF073C2A),
    tertiary = Color(0xFF795900), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE7BB), onTertiaryContainer = Color(0xFF442B00),
    background = Color(0xFFF3F8F3), onBackground = Color(0xFF18231D),
    surface = Color(0xFFFCFEFA), onSurface = Color(0xFF18231D),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEDF5EF),
    surfaceContainer = Color(0xFFE7F0E8), surfaceContainerHigh = Color(0xFFDFEAE1), surfaceContainerHighest = Color(0xFFD5E3D9),
    surfaceVariant = Color(0xFFDDEADF), onSurfaceVariant = Color(0xFF45584B),
    outline = Color(0xFF6F8174), outlineVariant = Color(0xFFBCCDC2),
    error = Color(0xFFBA1A1A),
)

@Composable
fun MoviRoTheme(mode: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
    val dark = mode.isDark(isSystemInDarkTheme())
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        val activity = view.context.findActivity()
        activity?.window?.let { window ->
            androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
