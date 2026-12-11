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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    var catalogAttempt by remember(detail.slug, targetSlug) { mutableIntStateOf(0) }
    var playableDetail by remember(detail.slug, targetSlug, catalogAttempt) { mutableStateOf<MovieDetail?>(null) }
    var entries by remember(detail.slug, targetSlug, catalogAttempt) { mutableStateOf<List<DownloadCandidate>>(emptyList()) }
    val candidates = entries.map { it.candidate }
    var server by remember(detail.slug, targetSlug) { mutableStateOf<String?>(null) }
    var selected by remember(detail.slug, targetSlug, catalogAttempt) { mutableStateOf<StreamCandidate?>(null) }
    var choices by remember(detail.slug, targetSlug, catalogAttempt, server, selected) { mutableStateOf<List<DownloadChoice>>(emptyList()) }
    var choice by remember(detail.slug, targetSlug, catalogAttempt, server, selected) { mutableStateOf<DownloadChoice?>(null) }
    var catalogLoading by remember(detail.slug, catalogAttempt) { mutableStateOf(true) }
    var validating by remember(detail.slug, catalogAttempt, server, selected) { mutableStateOf(false) }
    val loading = catalogLoading || validating
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var notificationsAsked by rememberSaveable { mutableStateOf(false) }
    var notificationTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val submit: (String) -> Unit = { target ->
        val selection = choice
        val playable = playableDetail
        if (selection != null && playable?.slug == target && !submitting) {
            submitting = true
            scope.launch {
                try { repository.queueDownload(playable, selection); onDismiss() }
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
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        val target = notificationTarget
        notificationTarget = null
        target?.let(submit)
    }
    val access = rememberDownloadAccess { target ->
        if (Build.VERSION.SDK_INT >= 33 && !notificationsAsked &&
            ContextCompat.checkSelfPermission(context, DownloadPermissions.NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationsAsked = true
            notificationTarget = target
            notifications.launch(DownloadPermissions.NOTIFICATIONS)
        } else submit(target)
    }
    val busy = submitting || access.waiting || notificationTarget != null
    fun requestDownload() {
        if (!busy && !loading && choice != null) playableDetail?.slug?.let(access.request)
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
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(stringResource(R.string.download_choose_title, detail.title), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = Space.downloadPickerHeight).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            Text(stringResource(R.string.stream_server), style = MaterialTheme.typography.titleMedium)
            StreamOptions.servers(candidates).forEach { name ->
                FilterChip(selected = server == name, onClick = {
                    if (!busy && (server != name || selected != null)) {
                        server = name; selected = null; error = null
                    }
                }, label = { Text(name) }, modifier = Modifier.heightIn(min = Space.target))
            }
            if (server != null) Text(stringResource(R.string.download_variants), style = MaterialTheme.typography.titleMedium)
            StreamOptions.forServer(candidates, server).forEach { candidate ->
                val quality = if (candidate.quality > 0) candidate.qualityLabel else stringResource(R.string.automatic)
                FilterChip(selected = selected == candidate, onClick = { if (!busy) selected = candidate }, label = { Text("${candidate.name} · $quality") }, modifier = Modifier.heightIn(min = Space.target))
            }
            if (loading) {
                val message = stringResource(R.string.download_validation)
                LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = message })
            }
            if (choices.isNotEmpty()) Text(stringResource(R.string.video_quality), style = MaterialTheme.typography.titleMedium)
            choices.forEach { option ->
                FilterChip(selected = choice == option, onClick = { if (!busy) choice = option }, modifier = Modifier.heightIn(min = Space.target), label = {
                    Text(option.label + (option.bitrate?.let { " · ${it / 1000} kbps" } ?: ""))
                })
            }
            Text(stringResource(R.string.download_destination), style = MaterialTheme.typography.bodySmall)
            error?.let { message ->
                Text(stringResource(message), color = MaterialTheme.colorScheme.error)
                if (!loading && !busy && access.message == null) TextButton(onClick = {
                    if (choice != null) requestDownload() else {
                        repository.invalidateStreamResolution()
                        catalogAttempt++
                    }
                }, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.retry)) }
            }
            access.message?.let { DownloadAccessNotice(it) }
        }
    }, confirmButton = {
        Button(enabled = choice != null && !loading && !busy, onClick = { requestDownload() }, modifier = Modifier.heightIn(min = Space.target)) {
            Text(stringResource(if (submitting) R.string.download_prepare else R.string.download))
        }
    }, dismissButton = { TextButton(enabled = !busy, onClick = onDismiss, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.cancel)) } })
}

private fun downloadFailureMessage(error: Exception, fallback: Int): Int = when (val message = error.userMessage()) {
    R.string.error_source, R.string.error_unexpected -> fallback
    else -> message
}
