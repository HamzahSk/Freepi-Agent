package com.moviro.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.moviro.app.R
import com.moviro.app.data.cloudstream.CsPluginRuntime.Status
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.TextSecondary

@Composable
fun SourcePreference(
    source: RemoteSourceOption,
    selected: Boolean,
    onToggle: (Boolean) -> Unit,
    onSelect: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val status = when {
        !source.enabled -> Status.DISABLED
        !source.available -> Status.FAILED
        else -> source.status
    }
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                Column(Modifier.weight(1f)) {
                    Text(source.name, style = MaterialTheme.typography.titleMedium)
                    if (source.isAdult) StatusTag(stringResource(R.string.settings_adult_badge), colors.tertiaryContainer, colors.onTertiaryContainer)
                    val metadata = listOf(source.version, source.language, source.contentTypes)
                        .filter(String::isNotBlank).joinToString(" · ")
                    if (metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                val label = stringResource(R.string.source_enable, source.name)
                Switch(
                    checked = source.enabled,
                    onCheckedChange = onToggle,
                    enabled = enabled,
                    modifier = Modifier.sizeIn(minWidth = Space.target, minHeight = Space.target)
                        .semantics { contentDescription = label },
                )
            }
            if (source.repository.isNotBlank()) {
                Text(
                    stringResource(R.string.source_from, source.repository),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(stringResource(statusLabel), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            if (selected) {
                StatusTag(stringResource(R.string.source_active), colors.primaryContainer, colors.onPrimaryContainer)
            } else {
                OutlinedButton(onClick = onSelect, enabled = enabled && source.usable, modifier = Modifier.heightIn(min = Space.target)) {
                    Text(stringResource(R.string.source_use))
                }
            }
        }
    }
}
