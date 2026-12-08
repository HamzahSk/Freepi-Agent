package rofil.movie.app.ui.localization

import android.content.res.Configuration
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

/** Resource scope only: changing language keeps the Activity, navigation and player alive. */
@Composable
fun AppLanguage(code: String?, content: @Composable () -> Unit) {
    val base = LocalContext.current
    val system = LocalConfiguration.current
    val configuration = remember(system, code) {
        Configuration(system).apply { if (code != null) setLocale(Locale.forLanguageTag(code)) }
    }
    val localized = remember(base, configuration) {
        val resources = base.createConfigurationContext(configuration).resources
        object : android.content.ContextWrapper(base) {
            override fun getResources() = resources
            override fun getAssets() = resources.assets
        }
    }
    CompositionLocalProvider(LocalContext provides localized, LocalConfiguration provides configuration, content = content)
}

class UiStrings(private val context: android.content.Context) {
    operator fun invoke(id: Int, vararg args: Any): String = context.getString(id, *args)
}

/** Capture resources during composition; safe in event callbacks and lazy item builders. */
@Composable
fun uiStrings(): UiStrings {
    val context = LocalContext.current
    return remember(context) { UiStrings(context) }
}
