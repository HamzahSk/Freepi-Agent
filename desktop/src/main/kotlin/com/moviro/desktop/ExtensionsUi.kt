package com.moviro.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviro.pluginruntime.LoadedSandboxExtension

/** One extension row: listing + repository + installed state. */
data class RepoEntry(
    val repository: ExtensionRepository,
    val extension: RepoExtension,
    val installed: InstalledRecord?,
) {
    val updateAvailable: Boolean
        get() = installed != null && !installed.matches(extension)
}

/**
 * Extensions screen: paste a repository link (same link as Android), manage
 * saved repositories, and install/update/remove extensions from the merged
 * list. Installs load immediately; no restart needed.
 */
@Composable
internal fun ExtensionsContent(
    snapshots: List<RepoSnapshot>,
    installed: Map<String, InstalledRecord>,
    loadedExtensions: List<LoadedSandboxExtension> = emptyList(),
    busy: Boolean,
    onBack: () -> Unit,
    onAddRepository: (String) -> Unit,
    onRemoveRepository: (ExtensionRepository) -> Unit,
    onRefresh: () -> Unit,
    onInstall: (RepoEntry) -> Unit,
    onUninstall: (RepoEntry) -> Unit,
    onAddFiles: () -> Unit,
    onOpenSettings: (LoadedSandboxExtension) -> Unit = {},
    onOpenCloudflare: () -> Unit = {},
) {
    var repositoryInput by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    // Desktop policy: 18+ extensions are never listed (snapshots already
    // filter them; this is defence in depth, there is no toggle).
    val entries = snapshots.flatMap { snapshot ->
        snapshot.plugins.orEmpty().filterNot { it.isAdult }.map { extension ->
            RepoEntry(
                repository = snapshot.repository,
                extension = extension,
                installed = installed[installedKey(snapshot.repository.url, extension.internalName)],
            )
        }
    }
    val visible = entries.filter { entry ->
        val query = search.trim()
        query.isEmpty() ||
            entry.extension.name.contains(query, ignoreCase = true) ||
            entry.extension.internalName.contains(query, ignoreCase = true) ||
            entry.extension.language.contains(query, ignoreCase = true) ||
            entry.extension.tvTypes.any { it.contains(query, ignoreCase = true) }
    }.sortedWith(
        compareByDescending<RepoEntry> { it.installed != null }
            .thenBy { it.extension.name.lowercase() },
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                PillButton("← Beranda", onClick = onBack)
                Label("Ekstensi", size = 26, bold = true, modifier = Modifier.weight(1f))
                PillButton("File .cs3", enabled = !busy, onClick = onAddFiles)
                PillButton(if (busy) "Memuat..." else "Segarkan", enabled = !busy, onClick = onRefresh)
            }
            Spacer(Modifier.height(18.dp))
            Label("Repository", size = 18, bold = true)
            Label(
                "Tempel link repository yang sama dengan versi Android (repo.json). " +
                    "Ekstensi terpasang terverifikasi ukuran + SHA-256 sebelum dimuat.",
                size = 13,
                color = TextMuted,
                modifier = Modifier.padding(top = 6.dp),
            )
            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                InputField(
                    value = repositoryInput,
                    placeholder = "https://.../repo.json",
                    modifier = Modifier.weight(1f),
                ) { repositoryInput = it }
                PillButton(
                    "Tambah repository",
                    enabled = !busy && repositoryInput.isNotBlank(),
                    primary = true,
                ) {
                    onAddRepository(repositoryInput.trim())
                    repositoryInput = ""
                }
            }
        }
        items(snapshots) { snapshot ->
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp)).background(Surface)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Label(
                        snapshot.title + if (snapshot.repository.builtIn) " (bawaan)" else "",
                        size = 15,
                        bold = true,
                    )
                    Label(snapshot.repository.displayAddress, size = 12, color = TextMuted, maxLines = 1)
                    val status = when {
                        snapshot.error != null -> "Gagal dimuat: ${snapshot.error}"
                        snapshot.plugins != null ->
                            "${snapshot.plugins.size} ekstensi" +
                                if (snapshot.fromCache) " (cache, segarkan untuk terbaru)" else ""
                        else -> "Belum dimuat"
                    }
                    Label(
                        status,
                        size = 12,
                        color = if (snapshot.error != null) ErrorRed else Accent,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (!snapshot.repository.builtIn) {
                    PillButton("Hapus", enabled = !busy) { onRemoveRepository(snapshot.repository) }
                }
            }
        }
        item {
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Label("Cloudflare", size = 18, bold = true)
                    Label(
                        "Bila source terblokir Cloudflare, selesaikan challenge di jendela " +
                            "Microsoft Edge; cookie cf_clearance + user-agent diteruskan ke ekstensi.",
                        size = 12,
                        color = TextMuted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                PillButton("Selesaikan Cloudflare", enabled = !busy, primary = true, onClick = onOpenCloudflare)
            }
        }
        if (loadedExtensions.isNotEmpty()) {
            item {
                Spacer(Modifier.height(6.dp))
                Label("Ekstensi termuat (proses sandbox)", size = 18, bold = true)
                Label(
                    "Tiap ekstensi berjalan di proses worker terpisah. Settings dijalankan " +
                        "di worker itu; nilai SharedPreferences-nya awet per ekstensi.",
                    size = 12,
                    color = TextMuted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(loadedExtensions, key = { it.extensionId }) { extension ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp)).background(Surface)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Label(
                            extension.manifestName ?: extension.file.name,
                            size = 15,
                            bold = true,
                            maxLines = 1,
                        )
                        Label(
                            listOf(
                                extension.providers.joinToString(", ") { it.name },
                                "PID ${extension.processId}",
                                if (extension.settings.hasSettings) "punya settings" else "tanpa settings",
                                extension.isolation,
                            ).filter { it.isNotBlank() }.joinToString(" · "),
                            size = 11,
                            color = TextMuted,
                            maxLines = 2,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    PillButton("Settings", enabled = !busy) { onOpenSettings(extension) }
                }
            }
        }
        item {
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Label("Daftar ekstensi", size = 18, bold = true, modifier = Modifier.weight(1f))
                Label("${visible.size} dari ${entries.size}", size = 12, color = TextMuted)
            }
            Spacer(Modifier.height(10.dp))
            InputField(
                value = search,
                placeholder = "Cari ekstensi, bahasa, tipe...",
                modifier = Modifier.fillMaxWidth(),
            ) { search = it }
            if (entries.isEmpty()) {
                Label(
                    if (busy) "Memuat daftar ekstensi..." else
                        "Belum ada daftar ekstensi. Tambahkan repository atau tekan Segarkan.",
                    size = 13,
                    color = TextMuted,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
        items(visible) { entry ->
            val loaded = entry.installed?.let { record ->
                loadedExtensions.firstOrNull { it.file.name == record.fileName }
            }
            ExtensionRow(entry, busy, onInstall, onUninstall, loaded?.let { ext -> { onOpenSettings(ext) } })
        }
        item { Spacer(Modifier.height(28.dp)) }
    }
}

@Composable
private fun InputField(
    value: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    Box(
        modifier = modifier.clip(RoundedCornerShape(999.dp))
            .background(Surface).border(1.dp, SurfaceHigh, RoundedCornerShape(999.dp))
            .padding(horizontal = 16.dp, vertical = 11.dp),
    ) {
        if (value.isEmpty()) Label(placeholder, size = 13, color = TextMuted)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = TextMain, fontSize = 13.sp),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ExtensionRow(
    entry: RepoEntry,
    busy: Boolean,
    onInstall: (RepoEntry) -> Unit,
    onUninstall: (RepoEntry) -> Unit,
    onSettings: (() -> Unit)? = null,
) {
    val extension = entry.extension
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp)).background(Surface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))) {
            PosterImage(extension.icon.takeIf { it.startsWith("https://") }, emptyMap(), Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Label(extension.name, size = 15, bold = true, maxLines = 1)
                if (entry.installed != null) {
                    Label(
                        if (entry.updateAvailable) "Terpasang v${entry.installed.version}" else "Terpasang",
                        size = 11,
                        color = Accent,
                        bold = true,
                    )
                }
            }
            val meta = listOf(
                "v${extension.version}",
                extension.language.uppercase().takeIf { it.isNotBlank() },
                extension.tvTypes.joinToString(", ").takeIf { it.isNotBlank() },
                "${extension.fileSize / 1024} KB",
            ).filterNotNull().joinToString(" · ")
            Label(meta, size = 12, color = TextMuted, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
            if (extension.description.isNotBlank()) {
                Label(
                    extension.description,
                    size = 12,
                    color = TextMuted,
                    maxLines = 2,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        if (entry.installed != null && onSettings != null) {
            PillButton("Settings", enabled = !busy, onClick = onSettings)
        }
        when {
            entry.installed == null ->
                PillButton("Pasang", enabled = !busy, primary = true) { onInstall(entry) }
            entry.updateAvailable -> {
                PillButton("Perbarui", enabled = !busy, primary = true) { onInstall(entry) }
                Spacer(Modifier.width(8.dp))
                PillButton("Hapus", enabled = !busy) { onUninstall(entry) }
            }
            else -> PillButton("Hapus", enabled = !busy) { onUninstall(entry) }
        }
    }
}
