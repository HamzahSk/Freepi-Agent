package rofil.movie.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    SYSTEM("Ikuti Sistem"), LIGHT("Mode Terang"), DARK("Mode Gelap");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromStored(value: String?): ThemeMode = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

/** Application-owned preferences; independent of Room and playback sessions. */
class AppearancePreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private val _theme = MutableStateFlow(ThemeMode.fromStored(preferences.getString("theme", null)))
    val theme = _theme.asStateFlow()

    private val _language = MutableStateFlow(preferences.getString("language", null))
    val language = _language.asStateFlow()

    fun setLanguage(code: String) {
        require(code in setOf("id", "en"))
        preferences.edit().putString("language", code).apply()
        _language.value = code
    }

    fun setTheme(mode: ThemeMode) {
        preferences.edit().putString("theme", mode.name).apply()
        _theme.value = mode
    }
}
