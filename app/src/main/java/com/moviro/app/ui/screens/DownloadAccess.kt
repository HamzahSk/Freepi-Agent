package com.moviro.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.moviro.app.R
import com.moviro.app.data.download.DownloadPermissions
import com.moviro.app.data.download.StorageAccess
import com.moviro.app.ui.theme.Space

internal data class DownloadAccess(val request: (String) -> Unit, val waiting: Boolean, val message: Int?)

@Composable
internal fun rememberDownloadAccess(dispatch: (String) -> Unit): DownloadAccess {
    val context = LocalContext.current
    val onAllowed by rememberUpdatedState(dispatch)
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    fun access() = DownloadPermissions.storageAccess(Build.VERSION.SDK_INT, DownloadPermissions.canExport(context), asked,
        context.activity()?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, DownloadPermissions.STORAGE) } == true)

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pending
        pending = null
        blocked = !granted || !DownloadPermissions.canExport(context)
        if (!blocked && action != null) onAllowed(action)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (DownloadPermissions.canExport(context)) blocked = false
    }
    return DownloadAccess(request = { action ->
        if (pending == null) {
            when (access()) {
                StorageAccess.GRANTED -> { blocked = false; onAllowed(action) }
                StorageAccess.SETTINGS -> { blocked = true }
                StorageAccess.REQUEST -> {
                    pending = action
                    asked = true
                    launcher.launch(DownloadPermissions.STORAGE)
                }
            }
        }
    }, waiting = pending != null, message = if (!blocked) null else when (access()) {
        StorageAccess.SETTINGS -> R.string.download_storage_error
        StorageAccess.REQUEST -> R.string.download_storage_permission
        StorageAccess.GRANTED -> null
    })
}

@Composable
internal fun DownloadAccessNotice(message: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier) {
        Text(stringResource(message), style = MaterialTheme.typography.bodyMedium)
        if (message == R.string.download_storage_error) {
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.open_app_settings)) }
        }
    }
}

private fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.takeUnless { it === this }?.activity()
    else -> null
}
