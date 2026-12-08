package rofil.movie.app.ui.screens

import rofil.movie.app.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import rofil.movie.app.ui.theme.Outline
import rofil.movie.app.ui.theme.Primary
import rofil.movie.app.ui.theme.Surface
import rofil.movie.app.ui.theme.SurfaceElevated
import rofil.movie.app.ui.theme.TextSecondary

data class RemoteSourceOption(val id: String, val name: String, val version: String = "", val language: String = "", val website: String = "", val enabled: Boolean = true, val status: String = "Not loaded")

@Composable
fun SettingsScreen(
    selectedSource: String,
    sources: List<RemoteSourceOption>,
    manifestStatus: String,
    syncing: Boolean,
    autoPlayInline: Boolean,
    onSourceSelect: (String) -> Unit,
    onPluginEnabled: (String, Boolean) -> Unit,
    themeMode: rofil.movie.app.data.ThemeMode = rofil.movie.app.data.ThemeMode.SYSTEM,
    language: String? = null,
    onLanguageChange: (String) -> Unit = {},
    onThemeChange: (rofil.movie.app.data.ThemeMode) -> Unit = {},
    onSync: () -> Unit,
    onClearCache: () -> Unit,
    onAutoPlayChange: (Boolean) -> Unit,
) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    var pluginFilter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var confirmCache by remember { mutableStateOf(false) }
    if (confirmCache) AlertCacheClear({ confirmCache = false }, { onClearCache(); confirmCache = false })
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s(R.string.label_settings), style = MaterialTheme.typography.headlineLarge)
                    Text(
                        s(R.string.label_make_yourself_at_home),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
                Icon(Icons.Filled.Settings, contentDescription = null, tint = Primary)
            }
        }

        item {
            SettingsSectionCard(
                title = s(R.string.label_appearance),
                subtitle = s(R.string.label_calm_surfaces_day_and_night),
                icon = { Icon(Icons.Filled.Settings, null, tint = Primary) },
            ) {
                rofil.movie.app.data.ThemeMode.entries.forEach { mode ->
                    androidx.compose.material3.Surface(
                        onClick = { onThemeChange(mode) },
                        color = if (themeMode == mode) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(selected = themeMode == mode, onClick = null)
                            Text(s(when (mode) { rofil.movie.app.data.ThemeMode.SYSTEM -> R.string.system_theme; rofil.movie.app.data.ThemeMode.LIGHT -> R.string.light_theme; rofil.movie.app.data.ThemeMode.DARK -> R.string.dark_theme }), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }

        item {
            SettingsSectionCard(s(R.string.language), s(R.string.language_hint),
                { Icon(Icons.Filled.Info, null, tint = Primary) }) {
                val effective = language ?: androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
                listOf("id" to "Bahasa Indonesia", "en" to "English").forEach { (code, label) ->
                    val selected = code == effective || (code == "id" && effective == "in")
                    androidx.compose.material3.Surface(onClick = { onLanguageChange(code) },
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        shape = rofil.movie.app.ui.theme.DesignTokens.controlShape,
                        modifier = Modifier.fillMaxWidth().semantics { this.selected = selected; role = Role.RadioButton }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(selected, onClick = null)
                            Text(label, Modifier.padding(start = 12.dp).weight(1f), style = MaterialTheme.typography.bodyLarge)
                            if (selected) Icon(Icons.Filled.CheckCircle, null, tint = Primary)
                        }
                    }
                }
            }
        }

        item {
            SettingsSectionCard(
                title = s(R.string.label_sources_extensions),
                subtitle = s(R.string.label_choose_which_catalog_you_want_to_explore),
                icon = { Icon(Icons.Filled.Storage, contentDescription = null, tint = Primary) },
            ) {
                Text(s(R.string.label_dex_plugins_run_as_trusted_app_code_enable_only_repository_plugins_you_trus), style = MaterialTheme.typography.labelSmall)
                OutlinedTextField(value = pluginFilter, onValueChange = { pluginFilter = it }, label = { Text(s(R.string.label_find_extension)) }, supportingText = { Text(s(R.string.label_name_language_or_content_type)) }, modifier = Modifier.fillMaxWidth())
                sources.filter { pluginFilter.isBlank() || listOf(it.name, it.language, it.website).any { field -> field.contains(pluginFilter, ignoreCase = true) } }.forEach { source ->
                    val selected = source.id == selectedSource
                    androidx.compose.material3.Surface(
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(source.name, style = MaterialTheme.typography.titleSmall)
                                    Text(listOf(source.version, source.language).filter(String::isNotBlank).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }
                                Switch(checked = source.enabled, onCheckedChange = { onPluginEnabled(source.id, it) },
                                    modifier = Modifier.then(Modifier.semantics { contentDescription = s(R.string.enable_source, source.name) }))
                            }
                            Text(s(if (!source.enabled) R.string.plugin_disabled else if (source.status.startsWith("Loaded")) R.string.plugin_ready else if (source.status.contains("fail", true) || source.status.contains("unavailable", true)) R.string.registry_failed else R.string.plugin_pending), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            var diagnostics by remember(source.id) { mutableStateOf(false) }
                            TextButton(onClick = { diagnostics = !diagnostics }) { Text(s(R.string.diagnostics)) }
                            if (diagnostics) Text(source.status, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            OutlinedButton(onClick = { onSourceSelect(source.id) }, enabled = source.enabled && !selected,
                                modifier = Modifier.fillMaxWidth()) {
                                Text(if (selected) s(R.string.label_active_catalog) else s(R.string.label_use_catalog))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                HorizontalDivider(color = Outline.copy(alpha = 0.7f), modifier = Modifier.padding(vertical = 4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CloudSync, contentDescription = null, tint = TextSecondary)
                    Text(
                        manifestStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                    IconButton(onClick = onSync, enabled = !syncing) {
                        Icon(Icons.Filled.Refresh, contentDescription = s(R.string.label_sync_source_registry), tint = Primary)
                    }
                }
            }
        }

        item {
            SettingsSectionCard(
                title = s(R.string.label_playback),
                subtitle = s(R.string.label_tune_the_first_frame_you_see_when_opening_a_title),
                icon = { Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = Primary) },
            ) {
                PreferenceRow(
                    title = s(R.string.label_auto_play_inline_player),
                    subtitle = s(R.string.label_resolve_and_start_the_selected_provider_as_the_detail_screen_opens),
                    checked = autoPlayInline,
                    onCheckedChange = onAutoPlayChange,
                )
            }
        }

        item {
            SettingsSectionCard(
                title = s(R.string.label_storage_diagnostics),
                subtitle = s(R.string.label_room_keeps_favorites_and_history_local_remote_modules_are_hash_verified_bef),
                icon = { Icon(Icons.Filled.Info, contentDescription = null, tint = Primary) },
            ) {
                Text(
                    s(R.string.label_catalog_cache_http_responses_manifest_snapshots_and_runtime_modules_can_be_),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { confirmCache = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SurfaceElevated,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null)
                    Text(s(R.string.label_clear_synced_cache), modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
        item {
            SettingsSectionCard(s(R.string.label_about), s(R.string.label_movies_and_series_in_one_place),
                { Icon(Icons.Filled.Info, null, tint = Primary) }) {
                Text("rofil.movie.app", style = MaterialTheme.typography.titleSmall)
                Text(s(R.string.version, rofil.movie.app.BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon()
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun PreferenceRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AlertCacheClear(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    androidx.compose.material3.AlertDialog(onDismissRequest = onDismiss,
        title = { Text(s(R.string.cache_title)) }, text = { Text(s(R.string.cache_message)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(s(R.string.label_clear)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(s(R.string.label_cancel)) } })
}
