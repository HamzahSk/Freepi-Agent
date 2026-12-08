package rofil.movie.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import rofil.movie.app.data.ThemeMode

// Semantic aliases keep all existing screens, skeletons and library rows theme-aware.
val Background: Color @Composable get() = MaterialTheme.colorScheme.background
val Surface: Color @Composable get() = MaterialTheme.colorScheme.surface
val SurfaceElevated: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
val SurfaceGlass: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainer
val Primary: Color @Composable get() = MaterialTheme.colorScheme.primary
val PrimarySoft: Color @Composable get() = MaterialTheme.colorScheme.primaryContainer
val Accent: Color @Composable get() = MaterialTheme.colorScheme.tertiary
val TextPrimary: Color @Composable get() = MaterialTheme.colorScheme.onSurface
val TextSecondary: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val Outline: Color @Composable get() = MaterialTheme.colorScheme.outline
val Success: Color @Composable get() = MaterialTheme.colorScheme.secondary

internal val DarkScheme = darkColorScheme(
    primary = Color(0xFFA5C9FF), onPrimary = Color(0xFF00315F),
    primaryContainer = Color(0xFF164672), onPrimaryContainer = Color(0xFFD6E7FF),
    secondary = Color(0xFF8DD8CF), onSecondary = Color(0xFF003731),
    secondaryContainer = Color(0xFF244C60), onSecondaryContainer = Color(0xFFD6E7FF),
    tertiary = Color(0xFFFFD582),
    background = Color(0xFF090F1B), onBackground = Color(0xFFE5EDF9),
    surface = Color(0xFF111B2B), onSurface = Color(0xFFE5EDF9),
    surfaceContainer = Color(0xFF162235), surfaceVariant = Color(0xFF202F44),
    onSurfaceVariant = Color(0xFFBDCBDF), outline = Color(0xFF78889F),
    error = Color(0xFFFFB4AB),
)
internal val LightScheme = lightColorScheme(
    primary = Color(0xFF25634C), onPrimary = Color.White,
    primaryContainer = Color(0xFFC3ECD7), onPrimaryContainer = Color(0xFF073C2A),
    secondary = Color(0xFF36665A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFC3ECD7), onSecondaryContainer = Color(0xFF073C2A),
    tertiary = Color(0xFF795900),
    background = Color(0xFFF3F8F3), onBackground = Color(0xFF18231D),
    surface = Color(0xFFFCFEFA), onSurface = Color(0xFF18231D),
    surfaceContainer = Color(0xFFE7F0E8), surfaceVariant = Color(0xFFDDEADF),
    onSurfaceVariant = Color(0xFF45584B), outline = Color(0xFF6F8174),
    error = Color(0xFFBA1A1A),
)

@Composable
fun FreepiTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = mode.isDark(isSystemInDarkTheme())
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        val activity = view.context.let { context ->
            var current = context
            while (current is android.content.ContextWrapper && current !is android.app.Activity) current = current.baseContext
            current as? android.app.Activity
        }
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
        content = content,
    )
}
