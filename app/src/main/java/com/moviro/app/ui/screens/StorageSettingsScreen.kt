package com.moviro.app.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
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
import com.moviro.app.ui.viewmodel.StorageSettingsViewModel

@Composable
fun StorageSettingsScreen(viewModel: StorageSettingsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirm by rememberSaveable { mutableStateOf<AppCacheScope?>(null) }
    var folderUnavailable by rememberSaveable { mutableStateOf(false) }
    SettingsPage(R.string.storage, onBack) {
        SectionCard(Icons.Filled.Folder, stringResource(R.string.settings_download_location), DownloadNames.relativePath) {
            FilledTonalButton(onClick = { folderUnavailable = !openDownloadFolder(context) }, modifier = Modifier.heightIn(min = Space.target)) {
                Text(stringResource(R.string.settings_open_download_folder))
            }
            if (folderUnavailable) {
                Text(stringResource(R.string.settings_download_folder_unavailable), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        SectionCard(Icons.Filled.DeleteSweep, stringResource(R.string.settings_app_cache), stringResource(R.string.settings_app_cache_scope)) {
            listOf(AppCacheScope.STREAM, AppCacheScope.IMAGES, AppCacheScope.ALL).forEach { scope ->
                FilledTonalButton(onClick = { confirm = scope }, enabled = state.clearing == null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Space.target)) {
                    Text(stringResource(scope.action))
                }
            }
            if (state.clearing != null) {
                Text(stringResource(R.string.settings_cache_clearing), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            state.result?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        }
    }
    confirm?.let { scope ->
        SettingsConfirmation(if (scope == AppCacheScope.ALL) R.string.settings_confirm_clear_cache else scope.action,
            scope.description, R.string.clear,
            onConfirm = { confirm = null; viewModel.clearCache(scope) }, onDismiss = { confirm = null })
    }
}

private val AppCacheScope.action: Int get() = when (this) {
    AppCacheScope.ALL -> R.string.clear_cache
    AppCacheScope.STREAM -> R.string.settings_clear_stream_cache
    AppCacheScope.IMAGES -> R.string.settings_clear_image_cache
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
