package rofil.movie.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import rofil.movie.app.data.AppLanguage
import rofil.movie.app.data.localizedContext

@Composable
fun AppLocale(language: AppLanguage, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val resources = remember(context, configuration, language) { context.localizedContext(language, configuration).resources }
    CompositionLocalProvider(LocalResources provides resources, content = content)
}
