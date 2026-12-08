@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package rofil.movie.app.ui.screens

import android.Manifest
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import rofil.movie.app.data.MovieRepository
import rofil.movie.app.data.download.*
import rofil.movie.app.data.model.*

@Composable
fun DownloadSelectionDialog(detail: MovieDetail, repository: MovieRepository, http: OkHttpClient, downloads: OfflineDownloads, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var candidates by remember(detail.slug) { mutableStateOf<List<StreamCandidate>>(emptyList()) }
    var server by remember(detail.slug) { mutableStateOf<String?>(null) }
    var selected by remember(detail.slug) { mutableStateOf<StreamCandidate?>(null) }
    var choices by remember(detail.slug) { mutableStateOf<List<DownloadChoice>>(emptyList()) }
    var choice by remember(detail.slug) { mutableStateOf<DownloadChoice?>(null) }
    var loading by remember { mutableStateOf(true) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var permitted by remember { mutableStateOf(Build.VERSION.SDK_INT >= 29 || ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permitted = it }
    LaunchedEffect(detail.slug) {
        try {
            val result = mutableListOf<StreamCandidate>()
            detail.sources.forEach { source ->
                try { result += repository.streamCandidates(detail, source) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Other provider payloads may still resolve. */ }
            }
            candidates = result.distinct()
            if (candidates.isEmpty()) error = "No downloadable server was returned by the extension."
        } finally { loading = false }
    }
    LaunchedEffect(selected) {
        val candidate = selected ?: return@LaunchedEffect
        choices = emptyList(); choice = null; loading = true; error = null
        try {
            val source = detail.sources.firstOrNull() ?: error("No stream source")
            val resolved = repository.resolve(detail, source.copy(candidate = candidate))
            choices = downloadChoices(http, resolved)
            choice = choices.firstOrNull()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "This server cannot be downloaded. Try another server (finite MP4 or HLS VOD required)." }
        finally { loading = false }
    }
    AlertDialog(onDismissRequest = { if (!submitting) onDismiss() }, title = { Text("Download · ${detail.title}") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Server Stream", style = MaterialTheme.typography.titleSmall)
            StreamOptions.servers(candidates).forEach { name ->
                FilterChip(selected = server == name, onClick = {
                    if (!submitting) { server = name; selected = null; choices = emptyList(); choice = null; error = null }
                }, label = { Text(name) })
            }
            if (server != null) Text("Kualitas / varian ekstensi", style = MaterialTheme.typography.titleSmall)
            StreamOptions.forServer(candidates, server).forEach { candidate ->
                FilterChip(selected = selected == candidate, onClick = { if (!submitting) selected = candidate }, label = { Text("${candidate.name} · ${candidate.qualityLabel}") })
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (choices.isNotEmpty()) Text("Kualitas Video", style = MaterialTheme.typography.titleSmall)
            choices.forEach { option ->
                FilterChip(selected = choice == option, onClick = { if (!submitting) choice = option }, label = {
                    Text(option.label + (option.bitrate?.let { " · ${it / 1000} kbps" } ?: ""))
                })
            }
            Text("Download/moviro · Tonton dari tab Download setelah buffer awal tersedia.", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!permitted) TextButton(onClick = { permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }) { Text("Izinkan penyimpanan") }
        }
    }, confirmButton = {
        TextButton(enabled = choice != null && !loading && !submitting && permitted, onClick = {
            val stream = choice?.stream ?: return@TextButton
            submitting = true
            scope.launch {
                try { downloads.enqueue(detail, stream); onDismiss() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = "Download gagal dimasukkan ke antrean. Coba lagi." }
                finally { submitting = false }
            }
        }) { Text(if (submitting) "Menyiapkan…" else "Download") }
    }, dismissButton = { TextButton(enabled = !submitting, onClick = onDismiss) { Text("Batal") } })
}
