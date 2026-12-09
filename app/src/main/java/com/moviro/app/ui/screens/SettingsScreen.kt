package com.moviro.app.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.moviro.app.BuildConfig
import com.moviro.app.R
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.ThemeMode
import com.moviro.app.ui.Routes
import com.moviro.app.ui.components.IconWell
import com.moviro.app.ui.components.OptionRow
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.components.SectionCard
import com.moviro.app.ui.theme.Space

private enum class SettingsCategory(val route: String, @field:StringRes val title: Int, @field:StringRes val summary: Int, val icon: ImageVector) {
    APPEARANCE(Routes.APPEARANCE, R.string.appearance, R.string.appearance_body, Icons.Filled.Palette),
    EXTENSIONS(Routes.EXTENSIONS, R.string.extensions_title, R.string.extensions_subtitle, Icons.Filled.Extension),
    PLAYBACK(Routes.PLAYBACK_SETTINGS, R.string.playback, R.string.playback_body, Icons.Filled.PlayCircle),
    STORAGE(Routes.STORAGE_SETTINGS, R.string.storage, R.string.storage_body, Icons.Filled.Folder),
    NETWORK(Routes.NETWORK_SETTINGS, R.string.network_settings, R.string.network_settings_body, Icons.Filled.Dns),
    ABOUT(Routes.ABOUT, R.string.about, R.string.about_body, Icons.Filled.Info),
}

@Composable
fun SettingsScreen(onOpen: (String) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = settingsPadding,
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        item {
            PageHeading(stringResource(R.string.nav_settings), stringResource(R.string.settings_subtitle), Icons.Filled.Settings)
        }
        items(SettingsCategory.entries, key = { it.route }) { category ->
            Surface(
                onClick = { onOpen(category.route) },
                modifier = Modifier.fillMaxWidth().heightIn(min = Space.target),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    Modifier.padding(Space.md),
                    horizontalArrangement = Arrangement.spacedBy(Space.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconWell(category.icon)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(stringResource(category.title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(category.summary), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(Space.icon))
                }
            }
        }
    }
}

@Composable
fun AppearanceSettingsScreen(
    themeMode: ThemeMode,
    language: AppLanguage,
    onThemeChange: (ThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onBack: () -> Unit,
) {
    SettingsPage(R.string.appearance, onBack) {
        SectionCard(Icons.Filled.Palette, stringResource(R.string.settings_theme), "") {
            Column(Modifier.selectableGroup()) {
                ThemeMode.entries.forEach { mode ->
                    val label = when (mode) {
                        ThemeMode.SYSTEM -> R.string.theme_system
                        ThemeMode.LIGHT -> R.string.theme_light
                        ThemeMode.DARK -> R.string.theme_dark
                    }
                    OptionRow(stringResource(label), mode == themeMode, { onThemeChange(mode) })
                }
            }
        }
        SectionCard(Icons.Filled.Language, stringResource(R.string.language), stringResource(R.string.language_body)) {
            Column(Modifier.selectableGroup()) {
                AppLanguage.entries.forEach { option ->
                    val name = if (option == AppLanguage.INDONESIAN) R.string.language_indonesian else R.string.language_english
                    val preview = if (option == AppLanguage.INDONESIAN) R.string.language_preview_id else R.string.language_preview_en
                    OptionRow(stringResource(name), option == language, { onLanguageChange(option) }, stringResource(preview))
                }
            }
        }
    }
}

@Composable
fun AboutSettingsScreen(onBack: () -> Unit) {
    SettingsPage(R.string.about, onBack) {
        SectionCard(Icons.Filled.Info, stringResource(R.string.app_name),
            stringResource(R.string.settings_build, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)) {
            Text(stringResource(R.string.settings_frontend))
        }
        SectionCard(Icons.Filled.FavoriteBorder, stringResource(R.string.settings_credits), stringResource(R.string.settings_licenses_scope)) {
            Text(stringResource(R.string.settings_credit_cloudstream))
            Text(stringResource(R.string.settings_credit_nonton_indo))
            Text(stringResource(R.string.settings_credit_media3))
        }
    }
}

private val settingsPadding = PaddingValues(start = Space.gutter, end = Space.gutter, top = Space.gutter, bottom = Space.xl)

@Composable
internal fun SettingsPage(@StringRes title: Int, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = settingsPadding, verticalArrangement = Arrangement.spacedBy(Space.gutter)) {
        item { PageHeading(stringResource(title), "", Icons.Filled.Settings, onBack = onBack) }
        item { Column(verticalArrangement = Arrangement.spacedBy(Space.gutter), content = content) }
    }
}

@Composable
internal fun SettingsSwitch(
    @StringRes title: Int,
    @StringRes description: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Space.target).clip(MaterialTheme.shapes.small)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = Space.sm),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(description), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun SettingsConfirmation(
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes confirm: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(description), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.cancel)) }
        },
    )
}
