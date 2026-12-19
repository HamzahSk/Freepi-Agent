package com.moviro.app.data

import android.content.Context
import android.content.res.Configuration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromStored(value: String?): ThemeMode = entries.firstOrNull { it.name == value } ?: DARK
    }
}

enum class AppLanguage(val tag: String) {
    INDONESIAN("id"), ENGLISH("en");

    val locale: Locale get() = Locale.forLanguageTag(tag)

    companion object {
        fun fromStored(value: String?, systemLocale: Locale): AppLanguage = entries.firstOrNull { it.tag == value }
            ?: if (systemLocale.language in setOf("id", "in")) INDONESIAN else ENGLISH
    }
}

fun Context.localizedContext(language: AppLanguage, configuration: Configuration = resources.configuration): Context =
    createConfigurationContext(Configuration(configuration).apply { setLocale(language.locale) })

/** Application-owned preferences; independent of Room and playback sessions. */
class AppearancePreferences(context: Context) {
    private val application = context.applicationContext
    private val preferences = application.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private val _theme = MutableStateFlow(ThemeMode.fromStored(preferences.getString("theme", null)))
    val theme = _theme.asStateFlow()
    private val _language = MutableStateFlow(selectedLanguage(application.resources.configuration))
    val language = _language.asStateFlow()
    private val _animationsEnabled = MutableStateFlow(preferences.getBoolean("animations_enabled", true))
    val animationsEnabled = _animationsEnabled.asStateFlow()

    fun selectedLanguage(configuration: Configuration): AppLanguage =
        AppLanguage.fromStored(preferences.getString("language", null), configuration.locales[0] ?: Locale.getDefault())

    fun setTheme(mode: ThemeMode) {
        preferences.edit().putString("theme", mode.name).apply()
        _theme.value = mode
    }

    fun setLanguage(language: AppLanguage) {
        preferences.edit().putString("language", language.tag).apply()
        _language.value = language
    }

    fun setAnimationsEnabled(enabled: Boolean) {
        preferences.edit().putBoolean("animations_enabled", enabled).apply()
        _animationsEnabled.value = enabled
    }
}
