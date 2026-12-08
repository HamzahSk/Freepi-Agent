package rofil.movie.app.ui.screens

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
    onThemeChange: (rofil.movie.app.data.ThemeMode) -> Unit = {},
    onSync: () -> Unit,
    onClearCache: () -> Unit,
    onAutoPlayChange: (Boolean) -> Unit,
) {
    var pluginFilter by remember { mutableStateOf("") }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Settings", style = MaterialTheme.typography.headlineLarge)
                    Text(
                        "Make yourself at home.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
                Icon(Icons.Filled.Settings, contentDescription = null, tint = Primary)
            }
        }

        item {
            SettingsSectionCard(
                title = "Tampilan",
                subtitle = "Hijau yang menenangkan di siang hari, biru elegan di malam hari.",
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
                            Text(mode.label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }

        item {
            SettingsSectionCard(
                title = "Sumber & ekstensi",
                subtitle = "Choose which catalog you want to explore.",
                icon = { Icon(Icons.Filled.Storage, contentDescription = null, tint = Primary) },
            ) {
                Text("DEX plugins run as trusted app code. Enable only repository plugins you trust.", style = MaterialTheme.typography.labelSmall)
                OutlinedTextField(value = pluginFilter, onValueChange = { pluginFilter = it }, label = { Text("Find extension") }, supportingText = { Text("Name, language or content type") }, modifier = Modifier.fillMaxWidth())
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
                                    modifier = Modifier.then(Modifier.semantics { contentDescription = "Aktifkan ${source.name}" }))
                            }
                            Text(source.status, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            OutlinedButton(onClick = { onSourceSelect(source.id) }, enabled = source.enabled && !selected,
                                modifier = Modifier.fillMaxWidth()) {
                                Text(if (selected) "Katalog aktif" else "Gunakan katalog")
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
                        Icon(Icons.Filled.Refresh, contentDescription = "Sync source registry", tint = Primary)
                    }
                }
            }
        }

        item {
            SettingsSectionCard(
                title = "Playback",
                subtitle = "Tune the first frame you see when opening a title.",
                icon = { Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = Primary) },
            ) {
                PreferenceRow(
                    title = "Auto-play inline player",
                    subtitle = "Resolve and start the selected provider as the detail screen opens.",
                    checked = autoPlayInline,
                    onCheckedChange = onAutoPlayChange,
                )
            }
        }

        item {
            SettingsSectionCard(
                title = "Storage & diagnostics",
                subtitle = "Room keeps favorites and history local. Remote modules are hash-verified before use.",
                icon = { Icon(Icons.Filled.Info, contentDescription = null, tint = Primary) },
            ) {
                Text(
                    "Catalog cache, HTTP responses, manifest snapshots, and runtime modules can be cleared together.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onClearCache,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SurfaceElevated,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null)
                    Text("Clear synced cache", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
        item {
            SettingsSectionCard("Tentang aplikasi", "Film dan serial dalam satu ruang.",
                { Icon(Icons.Filled.Info, null, tint = Primary) }) {
                Text("rofil.movie.app", style = MaterialTheme.typography.titleSmall)
                Text("Versi ${rofil.movie.app.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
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
