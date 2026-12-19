package com.moviro.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.moviro.app.R
import com.moviro.app.data.RemoteSourceOption
import com.moviro.app.data.SourceLanguage
import com.moviro.app.data.cloudstream.CsPluginRuntime.Status
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.TextSecondary

@Composable
internal fun SourcePreference(
    source: RemoteSourceOption,
    selected: Boolean,
    status: Status,
    editable: Boolean,
    working: Boolean,
    error: Int?,
    onInstall: () -> Unit,
    onRemove: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onSelect: () -> Unit,
    conflictOrigin: String? = source.conflictOrigin,
) {
    val colors = MaterialTheme.colorScheme
    val statusLabel = when (status) {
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
            Text(source.name, style = MaterialTheme.typography.titleMedium)
            if (source.isAdult) StatusTag(stringResource(R.string.settings_adult_badge), colors.tertiaryContainer, colors.onTertiaryContainer)
            Text(SourceLanguage.fromMetadata(source.language).label(), style = MaterialTheme.typography.bodyMedium)
            if (source.categories.isNotEmpty()) Text(source.categories.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.repo_source_id, source.registration.plugin.internalName), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.bundle_available_version, source.version), style = MaterialTheme.typography.bodySmall)
                    val installed = source.installed
                    Text(if (installed == null) stringResource(R.string.bundle_not_installed)
                    else stringResource(R.string.bundle_installed_version, installed.version), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (source.updateAvailable) Text(stringResource(R.string.bundle_update_available), color = colors.primary)
            if (!source.available) {
                val origin = conflictOrigin
                Text(if (origin == null) stringResource(R.string.repo_source_unavailable)
                else stringResource(R.string.repo_source_conflict, origin), color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(if (source.enabled) R.string.bundle_enabled else R.string.plugin_disabled), style = MaterialTheme.typography.bodyMedium)
                        if (source.enabled || status == Status.UNLOAD_FAILED) Text(stringResource(statusLabel), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        if (!source.enabled && source.installed == null) Text(stringResource(R.string.bundle_install_first), style = MaterialTheme.typography.bodySmall)
                    }
                    val label = stringResource(R.string.source_enable, source.name)
                    Switch(checked = source.enabled, onCheckedChange = onToggle,
                        enabled = editable && (source.enabled || source.installed != null),
                        modifier = Modifier.sizeIn(minWidth = Space.target, minHeight = Space.target).semantics { contentDescription = label })
                }
                if (selected) StatusTag(stringResource(R.string.source_active), colors.primaryContainer, colors.onPrimaryContainer)
            }
            if (working) {
                Text(stringResource(R.string.bundle_working), style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            error?.let { Text(stringResource(it), color = colors.error, style = MaterialTheme.typography.bodyMedium) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (source.available && (source.installed == null || source.updateAvailable)) {
                    FilledTonalButton(onClick = onInstall, enabled = editable, modifier = Modifier.heightIn(min = Space.target)) {
                        Text(stringResource(if (source.installed == null) R.string.bundle_install else R.string.bundle_update))
                    }
                }
                if (source.installed != null) TextButton(onClick = onRemove, enabled = editable, modifier = Modifier.heightIn(min = Space.target)) {
                    Text(stringResource(R.string.bundle_remove))
                }
                if (!selected && source.usable && source.installed != null) {
                    OutlinedButton(onClick = onSelect, enabled = editable, modifier = Modifier.heightIn(min = Space.target)) {
                        Text(stringResource(R.string.source_use))
                    }
                }
            }
        }
    }
}
