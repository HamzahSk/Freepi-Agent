@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package rofil.movie.app.ui.screens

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
    val candidateSources = remember(detail.slug) { mutableMapOf<StreamCandidate, StreamSource>() }
    var candidates by remember(detail.slug) { mutableStateOf<List<StreamCandidate>>(emptyList()) }
    var server by remember(detail.slug) { mutableStateOf<String?>(null) }
    var selected by remember(detail.slug) { mutableStateOf<StreamCandidate?>(null) }
    var choices by remember(detail.slug) { mutableStateOf<List<DownloadChoice>>(emptyList()) }
    var choice by remember(detail.slug) { mutableStateOf<DownloadChoice?>(null) }
    var loading by remember { mutableStateOf(true) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun storageGranted() = ContextCompat.checkSelfPermission(context, DownloadPermissions.STORAGE) == PackageManager.PERMISSION_GRANTED
    var permissionMessage by remember { mutableStateOf<String?>(null) }
    var notificationsAsked by remember { mutableStateOf(false) }
    var pendingSubmit by remember { mutableStateOf(false) }
    val submit: () -> Unit = {
        val stream = choice?.stream
        if (stream != null && !submitting) {
            submitting = true
            scope.launch {
                try { downloads.enqueue(detail, stream); onDismiss() }
                catch (e: CancellationException) { throw e }
                catch (_: SecurityException) { error = "Akses penyimpanan ditolak. Izinkan akses di pengaturan aplikasi, lalu coba lagi." }
                catch (_: Exception) { error = "Download gagal dimasukkan ke antrean. Coba lagi." }
                finally { submitting = false }
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        notificationsAsked = true
        if (!DownloadPermissions.canExport(Build.VERSION.SDK_INT, storageGranted())) {
            permissionMessage = "Izin penyimpanan diperlukan untuk menyimpan ke Download/moviro. Coba lagi atau buka pengaturan aplikasi."
            pendingSubmit = false
        } else if (result[DownloadPermissions.NOTIFICATIONS] == false) {
            permissionMessage = "Notifikasi ditolak. Unduhan tetap dapat berjalan; progres tersedia di tab Download. Anda dapat mengaktifkan notifikasi di pengaturan."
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
    LaunchedEffect(detail.slug) {
        try {
            val result = mutableListOf<StreamCandidate>()
            detail.sources.forEach { source ->
                try {
                    val found = repository.streamCandidates(detail, source)
                    found.forEach { candidateSources[it] = source }
                    result += found
                }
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
            val source = candidateSources[candidate] ?: error("No stream source")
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
            permissionMessage?.let { message ->
                Text(message, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { requestDownload() }) { Text("Coba lagi / Lanjutkan") }
                TextButton(onClick = {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:${context.packageName}")))
                }) { Text("Buka pengaturan aplikasi") }
            }
        }
    }, confirmButton = {
        TextButton(enabled = choice != null && !loading && !submitting, onClick = { requestDownload() }) { Text(if (submitting) "Menyiapkan…" else "Download") }
    }, dismissButton = { TextButton(enabled = !submitting, onClick = onDismiss) { Text("Batal") } })
}
