package com.moviro.app.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.heightIn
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
import com.moviro.app.data.download.DownloadNames
import com.moviro.app.ui.components.SectionCard
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.viewmodel.StorageSettingsViewModel

@Composable
fun StorageSettingsScreen(viewModel: StorageSettingsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirm by rememberSaveable { mutableStateOf(false) }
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
            FilledTonalButton(onClick = { confirm = true }, enabled = !state.clearing, modifier = Modifier.heightIn(min = Space.target)) {
                Text(stringResource(R.string.clear_cache))
            }
            if (state.clearing) LinearProgressIndicator()
            state.result?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        }
    }
    if (confirm) SettingsConfirmation(R.string.settings_confirm_clear_cache, R.string.settings_app_cache_scope, R.string.clear,
        onConfirm = { confirm = false; viewModel.clearCache() }, onDismiss = { confirm = false })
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
