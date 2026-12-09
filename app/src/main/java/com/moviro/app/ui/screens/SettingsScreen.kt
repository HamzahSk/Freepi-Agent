package com.moviro.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.moviro.app.BuildConfig
import com.moviro.app.R
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.ThemeMode
import com.moviro.app.ui.components.IconWell
import com.moviro.app.ui.components.OptionRow
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.components.SectionCard
import com.moviro.app.ui.components.StatusTag
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.viewmodel.ExtensionsUiState

@Composable
fun SettingsScreen(
    extensions: ExtensionsUiState,
    autoPlayInline: Boolean,
    themeMode: ThemeMode = ThemeMode.DARK,
    onThemeChange: (ThemeMode) -> Unit = {},
    language: AppLanguage = AppLanguage.ENGLISH,
    onLanguageChange: (AppLanguage) -> Unit = {},
    onOpenNetwork: () -> Unit,
    onManageExtensions: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onAutoPlayChange: (Boolean) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, top = Space.gutter, bottom = Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.gutter),
    ) {
        item(key = "heading") {
            PageHeading(stringResource(R.string.nav_settings), stringResource(R.string.settings_subtitle), Icons.Filled.Settings)
        }
        item(key = "appearance") {
            SectionCard(Icons.Filled.Palette, stringResource(R.string.appearance), stringResource(R.string.appearance_body)) {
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
        item(key = "playback") {
            SectionCard(Icons.Filled.PlayCircle, stringResource(R.string.playback), stringResource(R.string.playback_body)) {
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
        item(key = "network") {
            val colors = MaterialTheme.colorScheme
            Surface(
                onClick = onOpenNetwork,
                modifier = Modifier.fillMaxWidth().heightIn(min = Space.target),
                shape = MaterialTheme.shapes.large,
                color = colors.surfaceContainer,
                border = BorderStroke(Stroke.border, colors.outlineVariant),
            ) {
                Row(
                    Modifier.padding(Space.gutter),
                    horizontalArrangement = Arrangement.spacedBy(Space.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconWell(Icons.Filled.Wifi)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.network_settings), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.network_settings_body), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(Space.icon))
                }
            }
        }
        item(key = "sources") {
            SectionCard(Icons.Filled.Dns, stringResource(R.string.extensions_title), stringResource(R.string.sources_body)) {
                val colors = MaterialTheme.colorScheme
                StatusTag(
                    extensions.activeSource?.name ?: stringResource(R.string.extensions_no_active),
                    colors.primaryContainer, colors.onPrimaryContainer,
                )
                Text(
                    stringResource(R.string.extensions_summary, extensions.repositories.size, extensions.sources.size),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(if (extensions.syncing) R.string.registry_syncing else extensions.syncStatus),
                    color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                )
                FilledTonalButton(onClick = { onManageExtensions(false) }, modifier = Modifier.heightIn(min = Space.target)) {
                    Text(stringResource(R.string.extensions_manage))
                }
                TextButton(onClick = { onManageExtensions(true) }, modifier = Modifier.heightIn(min = Space.target)) {
                    Text(stringResource(R.string.extensions_add_short))
                }
            }
        }
        item(key = "storage") {
            SectionCard(Icons.Filled.Storage, stringResource(R.string.storage), stringResource(R.string.storage_body)) {
                OutlinedButton(onClick = onClearCache, enabled = !extensions.busy, modifier = Modifier.heightIn(min = Space.target)) {
                    Icon(Icons.Filled.DeleteSweep, null, Modifier.size(Space.icon))
                    Spacer(Modifier.width(Space.sm))
                    Text(stringResource(R.string.clear_cache))
                }
            }
        }
        item(key = "about") {
            SectionCard(Icons.Filled.Info, stringResource(R.string.about), stringResource(R.string.about_body)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}
