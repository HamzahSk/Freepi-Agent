package rofil.movie.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import rofil.movie.app.BuildConfig
import rofil.movie.app.R
import rofil.movie.app.data.AppLanguage
import rofil.movie.app.data.ThemeMode
import rofil.movie.app.data.cloudstream.CsPluginRuntime.Status
import rofil.movie.app.ui.components.IconWell
import rofil.movie.app.ui.components.OptionRow
import rofil.movie.app.ui.components.PageHeading
import rofil.movie.app.ui.components.StatusTag
import rofil.movie.app.ui.theme.Space
import rofil.movie.app.ui.theme.TextSecondary

data class RemoteSourceOption(
    val id: String,
    val name: String,
    val version: String = "",
    val language: String = "",
    val contentTypes: String = "",
    val enabled: Boolean = true,
    val status: Status = Status.NOT_LOADED,
)

@Composable
fun SettingsScreen(
    selectedSource: String,
    sources: List<RemoteSourceOption>,
    manifestStatus: String,
    syncing: Boolean,
    autoPlayInline: Boolean,
    onSourceSelect: (String) -> Unit,
    onPluginEnabled: (String, Boolean) -> Unit,
    themeMode: ThemeMode = ThemeMode.DARK,
    onThemeChange: (ThemeMode) -> Unit = {},
    language: AppLanguage = AppLanguage.ENGLISH,
    onLanguageChange: (AppLanguage) -> Unit = {},
    onSync: () -> Unit,
    onClearCache: () -> Unit,
    onAutoPlayChange: (Boolean) -> Unit,
) {
    var pluginFilter by rememberSaveable { mutableStateOf("") }
    var managingSources by rememberSaveable { mutableStateOf(false) }
    val matching = remember(sources, pluginFilter) {
        val query = pluginFilter.trim()
        sources.filter { source -> listOf(source.name, source.language, source.contentTypes).any { it.contains(query, ignoreCase = true) } }
    }
    val active = sources.firstOrNull { it.enabled && it.id == selectedSource }
    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, top = Space.gutter, bottom = Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.gutter),
    ) {
        item(key = "heading") {
            PageHeading(stringResource(R.string.nav_settings), stringResource(R.string.settings_subtitle), Icons.Filled.Settings)
        }
        item(key = "appearance") {
            SettingsSection(Icons.Filled.Palette, stringResource(R.string.appearance), stringResource(R.string.appearance_body)) {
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
        }
        item(key = "language") {
            SettingsSection(Icons.Filled.Language, stringResource(R.string.language), stringResource(R.string.language_body)) {
                Column(Modifier.selectableGroup()) {
                    AppLanguage.entries.forEach { option ->
                        val name = if (option == AppLanguage.INDONESIAN) R.string.language_indonesian else R.string.language_english
                        val preview = if (option == AppLanguage.INDONESIAN) R.string.language_preview_id else R.string.language_preview_en
                        OptionRow(stringResource(name), option == language, { onLanguageChange(option) }, stringResource(preview))
                    }
                }
            }
        }
        item(key = "playback") {
            SettingsSection(Icons.Filled.PlayCircle, stringResource(R.string.playback), stringResource(R.string.playback_body)) {
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                        .toggleable(value = autoPlayInline, role = Role.Switch, onValueChange = onAutoPlayChange)
                        .padding(vertical = Space.sm),
                    horizontalArrangement = Arrangement.spacedBy(Space.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.autoplay), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.autoplay_body), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = autoPlayInline, onCheckedChange = null)
                }
            }
        }
        item(key = "sources") {
            SettingsSection(Icons.Filled.Dns, stringResource(R.string.sources), stringResource(R.string.sources_body)) {
                val colors = MaterialTheme.colorScheme
                active?.let { StatusTag(it.name, colors.primaryContainer, colors.onPrimaryContainer) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(manifestStatus, Modifier.weight(1f), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = onSync, enabled = !syncing) {
                        if (syncing) CircularProgressIndicator(Modifier.size(Space.gutter), strokeWidth = 2.dp)
                        else Icon(Icons.Filled.CloudSync, stringResource(R.string.registry_sync), tint = colors.primary)
                    }
                }
                FilledTonalButton(onClick = { managingSources = !managingSources }) {
                    Text(stringResource(if (managingSources) R.string.source_hide else R.string.source_manage))
                }
                if (managingSources) {
                    OutlinedTextField(
                        value = pluginFilter, onValueChange = { pluginFilter = it }, singleLine = true,
                        label = { Text(stringResource(R.string.source_filter)) },
                        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                    )
                    if (matching.isEmpty()) Text(stringResource(if (sources.isEmpty()) R.string.source_filter_empty else R.string.source_no_matches),
                        color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (managingSources) items(matching, key = { it.id }) { source ->
            SourcePreference(source, source.id == selectedSource && source.enabled, { onPluginEnabled(source.id, it) }, { onSourceSelect(source.id) })
        }
        item(key = "storage") {
            SettingsSection(Icons.Filled.Storage, stringResource(R.string.storage), stringResource(R.string.storage_body)) {
                OutlinedButton(onClick = onClearCache, enabled = !syncing) {
                    Icon(Icons.Filled.DeleteSweep, null, Modifier.size(Space.icon))
                    Spacer(Modifier.width(Space.sm))
                    Text(stringResource(R.string.clear_cache))
                }
            }
        }
        item(key = "about") {
            SettingsSection(Icons.Filled.Info, stringResource(R.string.about), stringResource(R.string.about_body)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}

@Composable
private fun SettingsSection(icon: ImageVector, title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer, border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
                IconWell(icon)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            content()
        }
    }
}

@Composable
private fun SourcePreference(source: RemoteSourceOption, selected: Boolean, onToggle: (Boolean) -> Unit, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val status = when (if (source.enabled) source.status else Status.DISABLED) {
        Status.NOT_LOADED -> R.string.plugin_not_loaded
        Status.DISABLED -> R.string.plugin_disabled
        Status.VERIFYING -> R.string.plugin_verifying
        Status.LOADING -> R.string.plugin_loading
        Status.LOADED -> R.string.plugin_loaded
        Status.CANCELLED -> R.string.plugin_cancelled
        Status.FAILED -> R.string.plugin_failed
        Status.UNLOAD_FAILED -> R.string.plugin_unload_failed
    }
    Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                Column(Modifier.weight(1f)) {
                    Text(source.name, style = MaterialTheme.typography.titleMedium)
                    val metadata = listOf(source.version, source.language, source.contentTypes).filter(String::isNotBlank).joinToString(" · ")
                    if (metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                val label = stringResource(R.string.source_enable, source.name)
                Switch(checked = source.enabled, onCheckedChange = onToggle, modifier = Modifier.semantics { contentDescription = label })
            }
            Text(stringResource(status), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            if (selected) StatusTag(stringResource(R.string.source_active), colors.primaryContainer, colors.onPrimaryContainer)
            else OutlinedButton(onClick = onSelect, enabled = source.enabled) { Text(stringResource(R.string.source_use)) }
        }
    }
}
