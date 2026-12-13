package com.moviro.app.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moviro.app.R
import com.moviro.app.data.AppCacheScope
import com.moviro.app.data.download.DownloadNames
import com.moviro.app.ui.components.SectionCard
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.viewmodel.StorageSettingsViewModel

@Composable
fun StorageSettingsScreen(viewModel: StorageSettingsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirm by rememberSaveable { mutableStateOf<AppCacheScope?>(null) }
    var folderUnavailable by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    SettingsPage(
        title = R.string.storage,
        onBack = onBack,
        icon = Icons.Filled.Folder,
        subtitle = stringResource(R.string.storage_body),
    ) {
        SectionCard(Icons.Filled.Folder, stringResource(R.string.settings_download_location), "") {
            Surface(
                color = colors.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    DownloadNames.relativePath,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                    modifier = Modifier.padding(horizontal = Space.md, vertical = Space.sm),
                )
            }
            val openInteractions = remember { MutableInteractionSource() }
            FilledTonalButton(
                onClick = { folderUnavailable = !openDownloadFolder(context) },
                interactionSource = openInteractions,
                modifier = Modifier.fillMaxWidth().heightIn(min = Space.target).pressScale(openInteractions),
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(Space.icon))
                Spacer(Modifier.width(Space.sm))
                Text(stringResource(R.string.settings_open_download_folder))
            }
            AnimatedVisibility(visible = folderUnavailable) {
                Text(
                    stringResource(R.string.settings_download_folder_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        SectionCard(Icons.Filled.DeleteSweep, stringResource(R.string.settings_app_cache), stringResource(R.string.settings_app_cache_scope)) {
            val scopes = listOf(AppCacheScope.STREAM, AppCacheScope.IMAGES, AppCacheScope.ALL)
            scopes.forEachIndexed { index, scope ->
                CacheActionRow(
                    title = scope.action,
                    description = scope.description,
                    buttonLabel = scope.shortAction,
                    icon = scope.icon,
                    destructive = scope == AppCacheScope.ALL,
                    enabled = state.clearing == null,
                    onClick = { confirm = scope },
                )
                if (index < scopes.lastIndex) {
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))
                }
            }
            if (state.clearing != null) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(
                        stringResource(R.string.settings_cache_clearing),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
                }
            }
            state.result?.let {
                Text(
                    stringResource(it),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.primary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
    confirm?.let { scope ->
        SettingsConfirmation(
            if (scope == AppCacheScope.ALL) R.string.settings_confirm_clear_cache else scope.action,
            scope.description,
            R.string.clear,
            onConfirm = { confirm = null; viewModel.clearCache(scope) },
            onDismiss = { confirm = null },
        )
    }
}

@Composable
private fun CacheActionRow(
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes buttonLabel: Int,
    icon: ImageVector,
    destructive: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (destructive) colors.error else colors.primary,
                modifier = Modifier.size(Space.icon),
            )
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        }
        Text(stringResource(description), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interactions,
            colors = if (destructive) {
                ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                )
            } else {
                ButtonDefaults.filledTonalButtonColors()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = Space.target).pressScale(interactions, enabled = enabled),
        ) {
            Text(stringResource(buttonLabel))
        }
    }
}

private val AppCacheScope.action: Int get() = when (this) {
    AppCacheScope.ALL -> R.string.clear_cache
    AppCacheScope.STREAM -> R.string.settings_clear_stream_cache
    AppCacheScope.IMAGES -> R.string.settings_clear_image_cache
}

private val AppCacheScope.shortAction: Int get() = when (this) {
    AppCacheScope.ALL -> R.string.settings_clear_all_cache_short
    AppCacheScope.STREAM -> R.string.settings_clear_stream_cache_short
    AppCacheScope.IMAGES -> R.string.settings_clear_image_cache_short
}

private val AppCacheScope.icon: ImageVector get() = when (this) {
    AppCacheScope.ALL -> Icons.Filled.DeleteForever
    AppCacheScope.STREAM -> Icons.Filled.Cached
    AppCacheScope.IMAGES -> Icons.Filled.Image
}

private val AppCacheScope.description: Int get() = when (this) {
    AppCacheScope.ALL -> R.string.settings_app_cache_scope
    AppCacheScope.STREAM -> R.string.settings_stream_cache_scope
    AppCacheScope.IMAGES -> R.string.settings_image_cache_scope
}

private fun openDownloadFolder(context: Context): Boolean {
    val folder = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:${DownloadNames.relativePath}")
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
