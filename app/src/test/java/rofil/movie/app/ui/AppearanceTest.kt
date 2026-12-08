package rofil.movie.app.ui

import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.*
import org.junit.Test
import rofil.movie.app.data.ThemeMode
import rofil.movie.app.ui.theme.DarkScheme
import rofil.movie.app.ui.theme.LightScheme

class AppearanceTest {
    @Test fun systemIsTheDefaultIncludingUnknownStoredValues() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored("unsupported"))
        ThemeMode.entries.forEach { assertEquals(it, ThemeMode.fromStored(it.name)) }
    }

    @Test fun explicitThemeOverridesSystemAndSystemFollowsBothModes() {
        assertFalse(ThemeMode.SYSTEM.isDark(false))
        assertTrue(ThemeMode.SYSTEM.isDark(true))
        listOf(false, true).forEach {
            assertTrue(ThemeMode.DARK.isDark(it))
            assertFalse(ThemeMode.LIGHT.isDark(it))
        }
    }

    @Test fun textAndActionColorsHaveAccessibleContrastInBothPalettes() {
        listOf(LightScheme, DarkScheme).forEach { scheme ->
            listOf(
                scheme.onBackground to scheme.background,
                scheme.onSurface to scheme.surface,
                scheme.onSurfaceVariant to scheme.surfaceVariant,
                scheme.onSurfaceVariant to scheme.surfaceContainer,
                scheme.onPrimary to scheme.primary,
                scheme.primary to scheme.background,
            ).forEach { (text, surface) -> assertTrue("Contrast $text / $surface", contrast(text, surface) >= 4.5) }
        }
    }

    private fun luminance(color: Color): Double {
        fun linear(channel: Float): Double = if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
        return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
    }
    private fun contrast(a: Color, b: Color): Double {
        val x = luminance(a); val y = luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }
}
