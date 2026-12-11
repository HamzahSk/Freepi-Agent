@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.moviro.app.ui.screens

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.userMessage
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.download.*
import com.moviro.app.data.model.*
import com.moviro.app.ui.theme.Space

@Composable
fun DownloadSelectionDialog(detail: MovieDetail, repository: MovieRepository, targetSlug: String? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var catalogAttempt by remember(detail.slug) { mutableIntStateOf(0) }
    var playableDetail by remember(detail.slug, catalogAttempt) { mutableStateOf<MovieDetail?>(null) }
    var entries by remember(detail.slug, catalogAttempt) { mutableStateOf<List<DownloadCandidate>>(emptyList()) }
    val candidates = entries.map { it.candidate }
    var server by remember(detail.slug) { mutableStateOf<String?>(null) }
    var selected by remember(detail.slug, catalogAttempt) { mutableStateOf<StreamCandidate?>(null) }
    var choices by remember(detail.slug, catalogAttempt, server, selected) { mutableStateOf<List<DownloadChoice>>(emptyList()) }
    var choice by remember(detail.slug, catalogAttempt, server, selected) { mutableStateOf<DownloadChoice?>(null) }
    var catalogLoading by remember(detail.slug, catalogAttempt) { mutableStateOf(true) }
    var validating by remember(detail.slug, catalogAttempt, server, selected) { mutableStateOf(false) }
    val loading = catalogLoading || validating
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    fun storageGranted() = ContextCompat.checkSelfPermission(context, DownloadPermissions.STORAGE) == PackageManager.PERMISSION_GRANTED
    var permissionMessage by remember { mutableStateOf<Int?>(null) }
    var notificationsAsked by remember { mutableStateOf(false) }
    var pendingSubmit by remember { mutableStateOf(false) }
    val submit: () -> Unit = {
        val stream = choice?.stream
        val playable = playableDetail
        if (stream != null && playable != null && !submitting) {
            submitting = true
            scope.launch {
                try { repository.queueDownload(playable, stream); onDismiss() }
                catch (e: CancellationException) { throw e }
                catch (failure: SecurityException) {
                    DiagnosticLog.record(DiagnosticArea.DOWNLOAD, failure)
                    error = R.string.download_storage_error
                }
                catch (failure: Exception) {
                    DiagnosticLog.record(DiagnosticArea.DOWNLOAD, failure)
                    error = downloadFailureMessage(failure, R.string.download_enqueue_error)
                }
                finally { submitting = false }
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        notificationsAsked = true
        if (!DownloadPermissions.canExport(Build.VERSION.SDK_INT, storageGranted())) {
            permissionMessage = R.string.download_storage_permission
            pendingSubmit = false
        } else if (result[DownloadPermissions.NOTIFICATIONS] == false) {
            permissionMessage = R.string.download_notification_permission
        } else if (pendingSubmit) { pendingSubmit = false; submit() }
    }
    fun requestDownload() {
        val missing = DownloadPermissions.requests(Build.VERSION.SDK_INT).filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED &&
                (it != DownloadPermissions.NOTIFICATIONS || !notificationsAsked)
        }
        if (missing.isEmpty()) submit()
        else { pendingSubmit = true; permission.launch(missing.toTypedArray()) }
    }
    LaunchedEffect(detail.slug, targetSlug, catalogAttempt) {
        error = null
        try {
            val playable = repository.playableDetail(detail, targetSlug)
            val result = repository.downloadCandidates(playable)
            ensureActive()
            playableDetail = playable
            entries = result
            if (result.none { it.candidate.server == server }) server = null
        } catch (e: CancellationException) { throw e }
        catch (failure: Exception) {
            ensureActive()
            error = downloadFailureMessage(failure, R.string.download_no_server)
        }
        finally { catalogLoading = false }
    }
    LaunchedEffect(entries, server, selected) {
        val name = server ?: return@LaunchedEffect
        val playable = playableDetail ?: return@LaunchedEffect
        val options = entries.filter { it.candidate.server == name && (selected == null || selected == it.candidate) }
        if (options.isEmpty()) return@LaunchedEffect
        validating = true
        error = null
        try {
            val result = repository.downloadChoices(playable, options)
            ensureActive()
            choices = result
            choice = choices.firstOrNull()
        } catch (e: CancellationException) { throw e }
        catch (failure: Exception) {
            ensureActive()
            error = downloadFailureMessage(failure, R.string.download_bad_server)
        }
        finally { validating = false }
    }
    AlertDialog(onDismissRequest = { if (!submitting) onDismiss() }, title = { Text(stringResource(R.string.download_choose_title, detail.title), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            Text(stringResource(R.string.stream_server), style = MaterialTheme.typography.titleMedium)
            StreamOptions.servers(candidates).forEach { name ->
                FilterChip(selected = server == name, onClick = {
                    if (!submitting && (server != name || selected != null)) {
                        server = name; selected = null; error = null
                    }
                }, label = { Text(name) }, modifier = Modifier.heightIn(min = Space.target))
            }
            if (server != null) Text(stringResource(R.string.download_variants), style = MaterialTheme.typography.titleMedium)
            StreamOptions.forServer(candidates, server).forEach { candidate ->
                val quality = if (candidate.quality > 0) candidate.qualityLabel else stringResource(R.string.automatic)
                FilterChip(selected = selected == candidate, onClick = { if (!submitting) selected = candidate }, label = { Text("${candidate.name} · $quality") }, modifier = Modifier.heightIn(min = Space.target))
            }
            if (loading) {
                val message = stringResource(R.string.download_validation)
                LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = message })
            }
            if (choices.isNotEmpty()) Text(stringResource(R.string.video_quality), style = MaterialTheme.typography.titleMedium)
            choices.forEach { option ->
                FilterChip(selected = choice == option, onClick = { if (!submitting) choice = option }, modifier = Modifier.heightIn(min = Space.target), label = {
                    Text(option.label + (option.bitrate?.let { " · ${it / 1000} kbps" } ?: ""))
                })
            }
            Text(stringResource(R.string.download_destination), style = MaterialTheme.typography.bodySmall)
            error?.let { message ->
                Text(stringResource(message), color = MaterialTheme.colorScheme.error)
                if (!loading && !submitting && permissionMessage == null) TextButton(onClick = {
                    if (choice != null) requestDownload() else {
                        repository.invalidateStreamResolution()
                        catalogAttempt++
                    }
                }, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.retry)) }
            }
            permissionMessage?.let { message ->
                Text(stringResource(message), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { requestDownload() }) { Text(stringResource(if (message == R.string.download_notification_permission) R.string.resume else R.string.retry)) }
                TextButton(onClick = {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:${context.packageName}")))
                }) { Text(stringResource(R.string.open_app_settings)) }
            }
        }
    }, confirmButton = {
        Button(enabled = choice != null && !loading && !submitting, onClick = { requestDownload() }) { Text(stringResource(if (submitting) R.string.download_prepare else R.string.download)) }
    }, dismissButton = { TextButton(enabled = !submitting, onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

private fun downloadFailureMessage(error: Exception, fallback: Int): Int = when (val message = error.userMessage()) {
    R.string.error_source, R.string.error_unexpected -> fallback
    else -> message
}
