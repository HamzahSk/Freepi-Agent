package rofil.movie.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import rofil.movie.app.data.ThemeMode
import rofil.movie.app.ui.util.findActivity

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
    primary = CinemaAccent, onPrimary = Color(0xFF112E4B),
    primaryContainer = Color(0xFF233F5D), onPrimaryContainer = Color(0xFFD6E9FF),
    secondary = Color(0xFFA5DBCE), onSecondary = Color(0xFF12372F),
    secondaryContainer = Color(0xFF24453F), onSecondaryContainer = Color(0xFFBFEDE0),
    tertiary = CinemaGold, onTertiary = Color(0xFF462A00),
    tertiaryContainer = Color(0xFF493926), onTertiaryContainer = Color(0xFFFFDEAA),
    background = Color(0xFF101620), onBackground = Color(0xFFE8EFF8),
    surface = Color(0xFF151D29), onSurface = Color(0xFFE8EFF8),
    surfaceContainerLowest = Color(0xFF0D131C), surfaceContainerLow = Color(0xFF181F2C),
    surfaceContainer = Color(0xFF1B2533), surfaceContainerHigh = Color(0xFF243143), surfaceContainerHighest = Color(0xFF2E3C4E),
    surfaceVariant = Color(0xFF243143), onSurfaceVariant = Color(0xFFBCCBDB),
    outline = Color(0xFF8595AA), outlineVariant = Color(0xFF36465B),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF5E272A), onErrorContainer = Color(0xFFFFDAD6),
)
internal val LightScheme = lightColorScheme(
    primary = Color(0xFF25634C), onPrimary = Color.White,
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
fun FreepiTheme(mode: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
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
