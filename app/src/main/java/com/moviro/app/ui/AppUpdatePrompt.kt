package com.moviro.app.ui

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moviro.app.R
import com.moviro.app.data.AppUpdates
import com.moviro.app.data.MovieRepository
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.viewmodel.AppUpdateViewModel
import kotlinx.coroutines.delay

@Composable
internal fun AppUpdatePrompt(repository: MovieRepository, allowDialog: Boolean) {
    val vm: AppUpdateViewModel = viewModel(factory = viewModelFactory { AppUpdateViewModel(repository) })
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.check()
                delay(AppUpdates.INTERVAL_MS)
            }
        }
    }
    val update by vm.update.collectAsStateWithLifecycle()
    val available = update ?: return
    if (!allowDialog) return
    val uriHandler = LocalUriHandler.current
    var openFailed by remember(available) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = vm::dismiss,
        title = { Text(stringResource(R.string.app_update_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(stringResource(R.string.app_update_version, available.version))
                Text(stringResource(R.string.app_update_changes), style = MaterialTheme.typography.titleSmall)
                Text(available.notes.ifBlank { stringResource(R.string.app_update_no_notes) })
                if (openFailed) Text(stringResource(R.string.app_update_open_failed), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    uriHandler.openUri(AppUpdates.DOWNLOAD_PAGE)
                    vm.dismiss()
                } catch (_: ActivityNotFoundException) {
                    openFailed = true
                } catch (_: IllegalArgumentException) {
                    openFailed = true
                }
            }, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.app_update_download)) }
        },
        dismissButton = {
            TextButton(onClick = vm::dismiss, modifier = Modifier.heightIn(min = Space.target)) {
                Text(stringResource(R.string.app_update_later))
            }
        },
    )
}
