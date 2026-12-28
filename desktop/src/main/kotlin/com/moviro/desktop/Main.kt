package com.moviro.desktop

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.moviro.pluginruntime.LoadedSandboxExtension
import com.moviro.pluginruntime.SandboxDetail
import com.moviro.pluginruntime.SandboxItem
import com.moviro.pluginruntime.SandboxLink
import com.moviro.pluginruntime.SandboxLinks
import com.moviro.pluginruntime.SandboxProvider
import com.moviro.pluginruntime.SandboxShelf
import com.moviro.pluginruntime.SandboxWorkerMain
import com.moviro.pluginruntime.SandboxedPluginLoader
import com.moviro.shared.AppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.system.exitProcess
import java.awt.Canvas
import java.awt.Dimension
import java.awt.FileDialog
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.io.File

// Midnight Cinema palette (mirrors the Android theme tokens).
internal val Bg = Color(0xFF0B1020)
internal val Surface = Color(0xFF151B31)
internal val SurfaceHigh = Color(0xFF1E2745)
internal val TextMain = Color(0xFFF2F4FA)
internal val TextMuted = Color(0xFF9AA3B8)
internal val Accent = Color(0xFF2DD4BF)
internal val Gold = Color(0xFFF5C451)
internal val ErrorRed = Color(0xFFF87171)

private sealed interface Screen {
    data object Home : Screen
    data object Extensions : Screen
    data object Downloads : Screen
    data class Search(val query: String) : Screen
    data class Detail(val item: SandboxItem) : Screen
    data class Player(val request: PlaybackRequest) : Screen
}

@Composable
internal fun Label(
    text: String,
    size: Int = 14,
    color: Color = TextMain,
    bold: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    modifier: Modifier = Modifier,
) {
    BasicText(
        text = text,
        style = TextStyle(
            color = color,
            fontSize = size.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            lineHeight = (size * 1.35f).sp,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
internal fun PillButton(
    label: String,
    enabled: Boolean = true,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                when {
                    !enabled -> Surface
                    primary -> Accent
                    hovered -> SurfaceHigh.copy(alpha = 0.75f)
                    else -> SurfaceHigh
                },
            )
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused || hovered) Accent else Color.Transparent,
                RoundedCornerShape(999.dp),
            )
            .hoverable(interaction, enabled = enabled)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Label(
            label,
            size = 13,
            color = when {
                !enabled -> TextMuted
                primary -> Bg
                else -> TextMain
            },
            bold = true,
        )
    }
}

@Composable
internal fun SourceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) Accent else if (hovered) SurfaceHigh else Surface)
            .border(
                if (focused) 2.dp else 1.dp,
                if (selected || focused || hovered) Accent else SurfaceHigh,
                RoundedCornerShape(999.dp),
            )
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Label(label, size = 13, color = if (selected) Bg else TextMuted, bold = selected)
    }
}

@Composable
internal fun PosterImage(
    url: String?,
    headers: Map<String, String>,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val bitmap = rememberPoster(url, headers)
    Box(modifier.background(SurfaceHigh), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Label("MoviRo", size = 13, color = TextMuted, bold = true)
        }
    }
}


@Composable
private fun PosterCard(item: SandboxItem, api: SandboxProvider?, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    Column(
        modifier = Modifier.width(148.dp)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = null) { onClick() },
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(14.dp))
                .border(
                    if (focused) 2.dp else 1.dp,
                    if (focused || hovered) Accent else Color.Transparent,
                    RoundedCornerShape(14.dp),
                ),
        ) {
            PosterImage(item.posterUrl, posterHeaders(api, item.posterHeaders), Modifier.fillMaxSize())
            item.score?.let { score ->
                Box(
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Label("★ $score", size = 11, color = Gold, bold = true)
                }
            }
        }
        Label(item.name, size = 13, bold = true, maxLines = 2, modifier = Modifier.padding(top = 8.dp).height(36.dp))
        val meta = listOfNotNull(item.year?.toString(), item.quality).joinToString(" · ")
        if (meta.isNotBlank()) Label(meta, size = 11, color = TextMuted, modifier = Modifier.padding(top = 2.dp))
    }
}

private fun posterHeaders(api: SandboxProvider?, headers: Map<String, String>): Map<String, String> {
    if (headers.keys.any { it.equals("referer", true) || it.equals("referrer", true) }) return headers
    val base = api?.mainUrl.orEmpty()
    return if (base.startsWith("http://") || base.startsWith("https://")) {
        headers + ("Referer" to base)
    } else {
        headers
    }
}

@Composable
private fun SkeletonHome() {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "skeleton-alpha",
    )
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp)) {
        Box(
            Modifier.fillMaxWidth().height(300.dp).alpha(alpha)
                .clip(RoundedCornerShape(22.dp)).background(SurfaceHigh),
        )
        Spacer(Modifier.height(26.dp))
        Box(Modifier.width(220.dp).height(22.dp).alpha(alpha).clip(RoundedCornerShape(8.dp)).background(SurfaceHigh))
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(6) {
                Column {
                    Box(
                        Modifier.width(148.dp).aspectRatio(2f / 3f).alpha(alpha)
                            .clip(RoundedCornerShape(14.dp)).background(SurfaceHigh),
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.width(120.dp).height(14.dp).alpha(alpha).clip(RoundedCornerShape(6.dp)).background(SurfaceHigh))
                }
            }
        }
    }
}

@Composable
private fun DesktopApp(
    startupFiles: List<File>,
    showExtensions: Boolean = false,
    startupRepository: String? = null,
    showDownloads: Boolean = false,
    showExtensionSettings: Boolean = false,
    showCloudflare: Boolean = false,
    onToggleFullscreen: () -> Unit,
) {
    // Phase 5: extensions run in sandboxed worker processes, never in-process.
    val loader = remember { SandboxedPluginLoader() }
    val store = remember { ExtensionStore() }
    val repositoryStore = remember { RepositoryStore() }
    val repositoryClient = remember { RepositoryClient(repositoryStore, store) }
    val downloadManager = remember { DownloadManager() }
    val clearanceService = remember { CloudflareClearanceService() }
    val scope = rememberCoroutineScope()
    val downloads by downloadManager.downloads.collectAsState()

    var providers by remember { mutableStateOf<List<SandboxProvider>>(emptyList()) }
    var loadedExtensions by remember { mutableStateOf<List<LoadedSandboxExtension>>(emptyList()) }
    var selected by remember { mutableStateOf<SandboxProvider?>(null) }
    // The startup screen is state from the first frame: loading the catalog
    // must not bounce Extensions/Downloads screenshots back to Home.
    var screen by remember {
        mutableStateOf<Screen>(
            when {
                showDownloads -> Screen.Downloads
                showExtensions -> Screen.Extensions
                else -> Screen.Home
            },
        )
    }
    var shelves by remember { mutableStateOf<List<SandboxShelf>>(emptyList()) }
    var searchResults by remember { mutableStateOf<List<SandboxItem>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var snapshots by remember { mutableStateOf<List<RepoSnapshot>>(emptyList()) }
    var installedRecords by remember { mutableStateOf<Map<String, InstalledRecord>>(emptyMap()) }
    var repositoryBusy by remember { mutableStateOf(false) }
    var settingsDialog by remember {
        mutableStateOf<SettingsDialogState?>(
            if (showExtensionSettings) {
                SettingsDialogState(
                    title = "Memuat ekstensi...",
                    message = "Menunggu ekstensi termuat di proses sandbox-nya.",
                    busy = true,
                )
            } else {
                null
            },
        )
    }
    var cloudflareDialog by remember {
        mutableStateOf<CloudflareDialogState?>(
            if (showCloudflare) {
                CloudflareDialogState(
                    initialUrl = "",
                    status = clearanceService.isWebView2Available().reason,
                )
            } else {
                null
            },
        )
    }

    fun refreshProviders(preferred: SandboxProvider? = null) {
        loadedExtensions = loader.extensions
        providers = loader.providers
        selected = preferred ?: selected?.takeIf { current ->
            providers.any { it.extensionId == current.extensionId && it.name == current.name }
        } ?: providers.firstOrNull()
    }

    /**
     * Desktop policy: 18+ extensions are off entirely on Windows. Copies
     * installed before the policy are unloaded, their files deleted and
     * their installed records removed. Runs at startup (from cache, before
     * anything loads) and again after every repository refresh.
     */
    suspend fun purgeAdultExtensions(currentSnapshots: List<RepoSnapshot>) {
        val removed = withContext(Dispatchers.IO) {
            repositoryStore.purgeAdultInstalled(currentSnapshots)
        }
        if (removed.isEmpty()) return
        for (record in removed) {
            val file = store.fileByName(record.fileName)
            withContext(Dispatchers.IO) { loader.unload(file) }
            withContext(Dispatchers.IO) { store.forget(file) }
        }
        installedRecords = withContext(Dispatchers.IO) { repositoryStore.installed() }
        refreshProviders()
        if (providers.isEmpty()) shelves = emptyList()
    }

    fun loadCatalog(api: SandboxProvider, navigateToHome: Boolean = true) {
        scope.launch {
            loading = true
            error = null
            if (navigateToHome) screen = Screen.Home
            try {
                shelves = withTimeout(90_000) { loader.mainPage(api) }
            } catch (t: Throwable) {
                shelves = emptyList()
                error = friendlyError(t)
            } finally {
                loading = false
            }
        }
    }

    /** Replays a stored clearance for a provider host into its worker. */
    suspend fun applyStoredClearance(extension: LoadedSandboxExtension) {
        for (provider in extension.providers) {
            val clearance = clearanceService.clearanceFor(provider.mainUrl) ?: continue
            runCatching {
                loader.setCloudflareClearance(
                    clearance.host,
                    clearance.cookieHeader,
                    clearance.userAgent,
                )
            }
        }
    }

    fun openExtensionSettings(extension: LoadedSandboxExtension) {
        val title = extension.manifestName ?: extension.file.name
        settingsDialog = SettingsDialogState(
            title = title,
            message = "Menjalankan openSettings di proses worker (PID ${extension.processId})...",
            hasSettings = extension.settings.hasSettings,
            busy = true,
        )
        scope.launch {
            try {
                val info = withTimeout(90_000) { loader.openSettings(extension.file) }
                settingsDialog = SettingsDialogState(
                    title = title,
                    message = info.message
                        ?: if (info.hasSettings) {
                            "Callback settings ekstensi sudah dijalankan di worker."
                        } else {
                            "Ekstensi ini tidak menyediakan settings."
                        },
                    hasSettings = info.hasSettings,
                )
            } catch (t: Throwable) {
                settingsDialog = SettingsDialogState(
                    title = title,
                    message = friendlyError(t),
                    hasSettings = extension.settings.hasSettings,
                )
            }
        }
    }

    fun addExtensions(files: List<File>, thenCatalog: Boolean = true) {
        if (files.isEmpty()) return
        scope.launch {
            busyLabel = "Memuat ekstensi di proses sandbox..."
            error = null
            var lastProvider: SandboxProvider? = null
            val failures = mutableListOf<String>()
            for (file in files) {
                try {
                    // 18+ is off entirely on desktop: refuse a bundle whose
                    // manifest declares NSFW before any code runs, and
                    // delete our stored copy of one installed earlier.
                    if (withContext(Dispatchers.IO) { bundleIsAdult(file) }) {
                        withContext(Dispatchers.IO) { store.forgetIfStored(file) }
                        failures += "${file.name}: $ADULT_EXTENSION_MESSAGE"
                        continue
                    }
                    val remembered = withContext(Dispatchers.IO) { store.remember(file) }
                    val loaded = withTimeout(150_000) { loader.load(remembered) }
                    // Manual .cs3 files usually carry no tvTypes in their
                    // manifest, so also check what the loaded providers
                    // declare; an NSFW provider is unloaded and deleted.
                    if (loaded.providers.any { it.isAdult }) {
                        withContext(Dispatchers.IO) { loader.unload(remembered) }
                        withContext(Dispatchers.IO) { store.forget(remembered) }
                        failures += "${file.name}: $ADULT_EXTENSION_MESSAGE"
                        continue
                    }
                    applyStoredClearance(loaded)
                    lastProvider = loaded.providers.firstOrNull() ?: lastProvider
                } catch (t: Throwable) {
                    failures += "${file.name}: ${friendlyError(t)}"
                }
            }
            refreshProviders(lastProvider)
            busyLabel = null
            if (failures.isNotEmpty()) error = summarizeLoadFailures(failures)
            if (showExtensionSettings && settingsDialog?.busy == true) {
                val first = loadedExtensions.firstOrNull()
                if (first == null) {
                    settingsDialog = SettingsDialogState(
                        title = "Belum ada ekstensi termuat",
                        message = "Pasang atau tambahkan ekstensi dulu, lalu buka Settings-nya " +
                            "dari daftar ekstensi terpasang.",
                        hasSettings = false,
                    )
                } else {
                    openExtensionSettings(first)
                }
            }
            val api = selected
            if (thenCatalog && api != null) {
                // Preserve Extensions/Downloads startup screens (screenshot fix).
                loadCatalog(api, navigateToHome = screen == Screen.Home)
            } else {
                loading = false
            }
        }
    }

    fun solveCloudflare(url: String) {
        val current = cloudflareDialog ?: CloudflareDialogState(url, "")
        cloudflareDialog = current.copy(
            initialUrl = url,
            status = "Membuka Microsoft Edge... selesaikan challenge di jendela browser.",
            busy = true,
        )
        scope.launch {
            val result = clearanceService.requestClearance(url)
            result.fold(
                onSuccess = { clearance ->
                    runCatching {
                        loader.setCloudflareClearance(
                            clearance.host,
                            clearance.cookieHeader,
                            clearance.userAgent,
                        )
                    }
                    cloudflareDialog = CloudflareDialogState(
                        initialUrl = url,
                        status = "Clearance untuk ${clearance.host} tertangkap dan diteruskan " +
                            "ke semua ekstensi. Memuat ulang katalog...",
                    )
                    selected?.let { loadCatalog(it, navigateToHome = screen == Screen.Home) }
                },
                onFailure = { failure ->
                    cloudflareDialog = CloudflareDialogState(
                        initialUrl = url,
                        status = "Gagal: ${friendlyError(failure)}",
                    )
                },
            )
        }
    }

    fun enqueueDownload(title: String, url: String, headers: Map<String, String>, subtitles: List<Pair<String, String>>) {
        try {
            downloadManager.enqueue(title, url, headers, subtitles)
            error = null
            busyLabel = "Unduhan ditambahkan: $title"
            scope.launch {
                delay(2_500)
                if (busyLabel?.startsWith("Unduhan ditambahkan") == true) busyLabel = null
            }
        } catch (t: Throwable) {
            error = friendlyError(t)
        }
    }

    fun refreshRepositories() {
        scope.launch {
            repositoryBusy = true
            try {
                val repositories = withContext(Dispatchers.IO) { repositoryStore.repositories() }
                snapshots = repositories.map { repository ->
                    snapshots.firstOrNull { it.repository.url == repository.url }
                        ?: withContext(Dispatchers.IO) { repositoryStore.cachedSnapshot(repository) }
                        ?: RepoSnapshot(repository)
                }
                snapshots = repositories.map { repository ->
                    try {
                        withContext(Dispatchers.IO) { repositoryClient.fetchRepository(repository) }
                    } catch (t: Throwable) {
                        val cached = withContext(Dispatchers.IO) {
                            repositoryStore.cachedSnapshot(repository)
                        }
                        (cached ?: RepoSnapshot(repository)).copy(error = friendlyError(t))
                    }
                }
                purgeAdultExtensions(snapshots)
            } finally {
                repositoryBusy = false
            }
        }
    }

    fun addRepository(url: String) {
        scope.launch {
            repositoryBusy = true
            error = null
            try {
                val candidate = ExtensionRepository.fromUrl(url)
                val snapshot = withContext(Dispatchers.IO) {
                    repositoryClient.fetchRepository(candidate)
                }
                withContext(Dispatchers.IO) { repositoryStore.add(url) }
                snapshots = snapshots.filterNot { it.repository.url == candidate.url } + snapshot
                purgeAdultExtensions(snapshots)
            } catch (t: Throwable) {
                error = friendlyError(t)
            } finally {
                repositoryBusy = false
            }
        }
    }

    fun removeRepository(repository: ExtensionRepository) {
        scope.launch {
            withContext(Dispatchers.IO) { repositoryStore.remove(repository.id) }
            snapshots = snapshots.filterNot { it.repository.id == repository.id }
        }
    }

    fun installExtension(entry: RepoEntry) {
        if (entry.extension.isAdult) {
            error = ADULT_EXTENSION_MESSAGE
            return
        }
        scope.launch {
            repositoryBusy = true
            busyLabel = "Memasang ${entry.extension.name}..."
            error = null
            try {
                val previous = entry.installed
                val record = withContext(Dispatchers.IO) {
                    repositoryClient.install(entry.repository, entry.extension)
                }
                installedRecords = withContext(Dispatchers.IO) { repositoryStore.installed() }
                if (previous != null && previous.fileName != record.fileName) {
                    withContext(Dispatchers.IO) { loader.unload(store.fileByName(previous.fileName)) }
                    withContext(Dispatchers.IO) { store.forget(store.fileByName(previous.fileName)) }
                }
                val file = store.fileByName(record.fileName)
                withContext(Dispatchers.IO) { loader.unload(file) }
                val loaded = withTimeout(150_000) { loader.load(file) }
                applyStoredClearance(loaded)
                refreshProviders(loaded.providers.firstOrNull())
            } catch (t: Throwable) {
                error = friendlyError(t)
            } finally {
                repositoryBusy = false
                busyLabel = null
            }
        }
    }

    fun uninstallExtension(entry: RepoEntry) {
        val record = entry.installed ?: return
        scope.launch {
            repositoryBusy = true
            error = null
            try {
                val file = store.fileByName(record.fileName)
                withContext(Dispatchers.IO) { loader.unload(file) }
                withContext(Dispatchers.IO) {
                    store.forget(file)
                    repositoryStore.removeInstalled(record.repositoryUrl, record.internalName)
                }
                installedRecords = withContext(Dispatchers.IO) { repositoryStore.installed() }
                refreshProviders()
                if (providers.isEmpty()) shelves = emptyList()
            } catch (t: Throwable) {
                error = friendlyError(t)
            } finally {
                repositoryBusy = false
            }
        }
    }

    fun pickExtensionFiles() {
        val dialog = FileDialog(null as Frame?, "Pilih ekstensi .cs3", FileDialog.LOAD)
        dialog.file = "*.cs3"
        dialog.isMultipleMode = true
        dialog.isVisible = true
        addExtensions(dialog.files?.toList().orEmpty())
    }

    LaunchedEffect(Unit) {
        installedRecords = withContext(Dispatchers.IO) { repositoryStore.installed() }
        // Purge pre-policy 18+ installs from cache before anything loads;
        // the refresh below repeats it against the live listings.
        val cachedSnapshots = withContext(Dispatchers.IO) {
            repositoryStore.repositories().mapNotNull { repositoryStore.cachedSnapshot(it) }
        }
        if (cachedSnapshots.isNotEmpty()) {
            snapshots = cachedSnapshots
            purgeAdultExtensions(cachedSnapshots)
        }
        startupRepository?.let { addRepository(it) }
        refreshRepositories()
        val remembered = withContext(Dispatchers.IO) { store.remembered() }
        val initial = (remembered + startupFiles).distinctBy { it.absolutePath }
        if (initial.isEmpty()) {
            loading = false
            if (showExtensionSettings) {
                settingsDialog = SettingsDialogState(
                    title = "Belum ada ekstensi termuat",
                    message = "Pasang atau tambahkan ekstensi dulu, lalu buka Settings-nya " +
                        "dari daftar ekstensi terpasang.",
                    hasSettings = false,
                )
            }
        } else {
            addExtensions(initial)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            downloadManager.close()
            Thread { loader.close() }.apply { isDaemon = true }.start()
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Label("MoviRo", size = 26, bold = true)
                Box(Modifier.size(8.dp).clip(CircleShape).background(Accent))
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(providers) { api ->
                        SourceChip(api.name, selected?.extensionId == api.extensionId && selected?.name == api.name) {
                            selected = api
                            loadCatalog(api)
                        }
                    }
                }
                Box(
                    modifier = Modifier.widthIn(min = 160.dp, max = 260.dp).weight(1f, fill = false).clip(RoundedCornerShape(999.dp))
                        .background(Surface).border(1.dp, SurfaceHigh, RoundedCornerShape(999.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    if (query.isEmpty()) Label("Cari judul...", size = 13, color = TextMuted)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = TextMain, fontSize = 13.sp),
                        cursorBrush = SolidColor(Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                PillButton("Cari", enabled = selected != null && query.isNotBlank() && busyLabel == null) {
                    val api = selected ?: return@PillButton
                    val text = query.trim()
                    scope.launch {
                        loading = true
                        error = null
                        screen = Screen.Search(text)
                        try {
                            if (!api.hasSearch) {
                                searchResults = emptyList()
                                error = "Source ${api.name} tidak mendukung pencarian."
                            } else {
                                searchResults = withTimeout(90_000) { loader.search(api, text) }
                            }
                        } catch (t: Throwable) {
                            searchResults = emptyList()
                            error = if (t.message?.contains("NotImplemented") == true) {
                                "Source ${api.name} tidak mendukung pencarian."
                            } else {
                                friendlyError(t)
                            }
                        } finally {
                            loading = false
                        }
                    }
                }
                PillButton("Unduhan", enabled = busyLabel == null) {
                    screen = Screen.Downloads
                }
                PillButton("Ekstensi", enabled = busyLabel == null, primary = true) {
                    screen = Screen.Extensions
                }
            }

            busyLabel?.let { Label(it, size = 13, color = Accent, modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp)) }
            error?.let { message ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp)).background(ErrorRed.copy(alpha = 0.14f))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Label(message, size = 13, color = ErrorRed, modifier = Modifier.weight(1f))
                    selected?.let { api ->
                        PillButton("Selesaikan Cloudflare") {
                            cloudflareDialog = CloudflareDialogState(
                                initialUrl = api.mainUrl,
                                status = clearanceService.isWebView2Available().reason,
                            )
                        }
                    }
                }
            }

            Box(Modifier.fillMaxSize()) {
                when {
                    loading && screen !is Screen.Player &&
                        screen !is Screen.Extensions && screen !is Screen.Downloads -> SkeletonHome()
                    screen is Screen.Extensions -> ExtensionsContent(
                        snapshots = snapshots,
                        installed = installedRecords,
                        loadedExtensions = loadedExtensions,
                        busy = repositoryBusy,
                        onBack = { screen = Screen.Home },
                        onAddRepository = ::addRepository,
                        onRemoveRepository = ::removeRepository,
                        onRefresh = ::refreshRepositories,
                        onInstall = ::installExtension,
                        onUninstall = ::uninstallExtension,
                        onAddFiles = ::pickExtensionFiles,
                        onOpenSettings = ::openExtensionSettings,
                        onOpenCloudflare = {
                            cloudflareDialog = CloudflareDialogState(
                                initialUrl = selected?.mainUrl.orEmpty(),
                                status = clearanceService.isWebView2Available().reason,
                            )
                        },
                    )
                    screen is Screen.Downloads -> DownloadsContent(
                        downloads = downloads,
                        onBack = { screen = Screen.Home },
                        onPause = downloadManager::pause,
                        onResume = downloadManager::resume,
                        onCancel = downloadManager::cancel,
                        onDelete = downloadManager::delete,
                        onPlay = { item ->
                            val file = File(item.filePath)
                            screen = Screen.Player(
                                PlaybackRequest(
                                    title = item.title,
                                    url = file.toURI().toString(),
                                    subtitles = item.subtitles.mapNotNull { subtitle ->
                                        subtitle.filePath?.let { path ->
                                            subtitle.lang to File(path).toURI().toString()
                                        }
                                    },
                                ),
                            )
                        },
                    )
                    providers.isEmpty() -> EmptyExtensions(
                        onFiles = { files -> addExtensions(files) },
                        onOpenExtensions = { screen = Screen.Extensions },
                    )
                    else -> when (val current = screen) {
                        Screen.Extensions, Screen.Downloads -> Unit
                        Screen.Home -> HomeContent(
                            api = selected,
                            shelves = shelves,
                            onOpen = { screen = Screen.Detail(it) },
                            onRetry = { selected?.let { loadCatalog(it) } },
                        )
                        is Screen.Search -> SearchContent(
                            api = selected,
                            query = current.query,
                            results = searchResults,
                            onBack = { screen = Screen.Home },
                            onOpen = { screen = Screen.Detail(it) },
                        )
                        is Screen.Detail -> DetailContent(
                            loader = loader,
                            api = selected,
                            item = current.item,
                            onBack = { screen = Screen.Home },
                            onOpenRelated = { screen = Screen.Detail(it) },
                            onPlay = { screen = Screen.Player(it) },
                            onDownload = ::enqueueDownload,
                        )
                        is Screen.Player -> PlayerContent(
                            request = current.request,
                            onBack = { screen = Screen.Home },
                            onToggleFullscreen = onToggleFullscreen,
                            onDownload = ::enqueueDownload,
                        )
                    }
                }
            }
        }

        settingsDialog?.let { state ->
            SettingsDialog(state = state, onClose = { settingsDialog = null })
        }
        cloudflareDialog?.let { state ->
            CloudflareDialog(
                state = state,
                onSolve = ::solveCloudflare,
                onClose = { if (!state.busy) cloudflareDialog = null },
            )
        }
    }
}

@Composable
private fun EmptyExtensions(onFiles: (List<File>) -> Unit, onOpenExtensions: () -> Unit = {}) {
    Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Label("Belum ada ekstensi", size = 30, bold = true)
            Label(
                "Tambahkan dari link repository yang sama dengan Android, atau pilih file .cs3 yang kamu percaya. Ekstensi tersimpan di folder data MoviRo dan dimuat otomatis saat aplikasi dibuka lagi.",
                size = 14,
                color = TextMuted,
                modifier = Modifier.padding(top = 12.dp),
            )
            Spacer(Modifier.height(22.dp))
            PillButton("Tambah dari repository", primary = true, onClick = onOpenExtensions)
            Spacer(Modifier.height(12.dp))
            PillButton("Pilih file .cs3") {
                val dialog = FileDialog(null as Frame?, "Pilih ekstensi .cs3", FileDialog.LOAD)
                dialog.file = "*.cs3"
                dialog.isMultipleMode = true
                dialog.isVisible = true
                onFiles(dialog.files?.toList().orEmpty())
            }
        }
    }
}

@Composable
private fun HomeContent(
    api: SandboxProvider?,
    shelves: List<SandboxShelf>,
    onOpen: (SandboxItem) -> Unit,
    onRetry: () -> Unit,
) {
    if (shelves.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label("Katalog kosong", size = 24, bold = true)
                Label("Source belum mengembalikan judul. Coba muat ulang atau pilih source lain.", color = TextMuted, modifier = Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(18.dp))
                PillButton("Muat ulang", primary = true, onClick = onRetry)
            }
        }
        return
    }
    val hero = shelves.firstOrNull()?.items?.firstOrNull()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        if (hero != null) {
            item {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 28.dp).height(280.dp)
                        .clip(RoundedCornerShape(24.dp)),
                ) {
                    PosterImage(hero.posterUrl, posterHeaders(api, hero.posterHeaders), Modifier.fillMaxSize())
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.horizontalGradient(
                                listOf(Bg.copy(alpha = 0.94f), Bg.copy(alpha = 0.35f), Color.Transparent),
                            ),
                        ),
                    )
                    Column(
                        Modifier.align(Alignment.BottomStart).padding(30.dp).fillMaxWidth(0.62f),
                    ) {
                        Label(api?.name ?: "MoviRo", size = 12, color = Accent, bold = true)
                        Label(hero.name, size = 34, bold = true, maxLines = 2, modifier = Modifier.padding(top = 8.dp))
                        val meta = listOfNotNull(hero.year?.toString(), hero.score?.let { "★ $it" }, hero.quality)
                            .joinToString(" · ")
                        if (meta.isNotBlank()) Label(meta, size = 13, color = Gold, modifier = Modifier.padding(top = 8.dp))
                        Spacer(Modifier.height(18.dp))
                        PillButton("Lihat detail", primary = true) { onOpen(hero) }
                    }
                }
            }
        }
        items(shelves) { shelf ->
            Column {
                Label(
                    shelf.name.ifBlank { api?.name ?: "Katalog" },
                    size = 20,
                    bold = true,
                    modifier = Modifier.padding(horizontal = 28.dp),
                )
                Spacer(Modifier.height(14.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(shelf.items) { item ->
                        PosterCard(item, api) { onOpen(item) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchContent(
    api: SandboxProvider?,
    query: String,
    results: List<SandboxItem>,
    onBack: () -> Unit,
    onOpen: (SandboxItem) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PillButton("← Beranda", onClick = onBack)
            Label("Hasil untuk \"$query\"", size = 22, bold = true)
            Label("${results.size} judul", size = 13, color = TextMuted)
        }
        Spacer(Modifier.height(18.dp))
        if (results.isEmpty()) {
            Label("Tidak ada hasil. Coba kata kunci lain atau source lain.", color = TextMuted)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(148.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                items(results) { item -> PosterCard(item, api) { onOpen(item) } }
            }
        }
    }
}

private fun SandboxDetail.playableData(): String? =
    dataUrl?.takeIf { it.isNotBlank() }
        ?: episodes.firstOrNull { it.data.isNotBlank() }?.data

@Composable
private fun DetailContent(
    loader: SandboxedPluginLoader,
    api: SandboxProvider?,
    item: SandboxItem,
    onBack: () -> Unit,
    onOpenRelated: (SandboxItem) -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    onDownload: (String, String, Map<String, String>, List<Pair<String, String>>) -> Unit,
) {
    var detail by remember(item.url) { mutableStateOf<SandboxDetail?>(null) }
    var loading by remember(item.url) { mutableStateOf(true) }
    var error by remember(item.url) { mutableStateOf<String?>(null) }
    var selectedData by remember(item.url) { mutableStateOf<String?>(null) }
    var links by remember(item.url) { mutableStateOf<SandboxLinks?>(null) }
    var resolving by remember(item.url) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(item.url, api) {
        if (api == null) {
            error = "Source tidak tersedia."
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            detail = withTimeout(90_000) { loader.loadDetail(api, item.url) }
            selectedData = detail?.playableData()
        } catch (t: Throwable) {
            error = friendlyError(t)
        } finally {
            loading = false
        }
    }

    fun resolveLinks(data: String?, action: (SandboxLink, SandboxLinks) -> Unit) {
        if (api == null || data.isNullOrBlank()) return
        scope.launch {
            resolving = true
            error = null
            try {
                val resolved = withTimeout(120_000) { loader.loadLinks(api, data) }
                links = resolved
                val playable = resolved.links.filterNot { it.isDrm }
                val first = playable.firstOrNull()
                if (first == null) {
                    error = if (resolved.links.isNotEmpty()) {
                        "Link yang ditemukan memakai DRM dan tidak didukung player desktop."
                    } else {
                        "Tidak ada link streaming dari source ini."
                    }
                } else {
                    action(first, resolved)
                }
            } catch (t: Throwable) {
                error = friendlyError(t)
            } finally {
                resolving = false
            }
        }
    }

    fun resolveAndPlay(data: String?) =
        resolveLinks(data) { first, resolved ->
            onPlay(first.toPlaybackRequest(detail?.name ?: item.name, resolved))
        }

    fun resolveAndDownload(data: String?) =
        resolveLinks(data) { first, resolved ->
            onDownload(
                detail?.name ?: item.name,
                first.url,
                first.headers,
                resolved.subtitles.map { (it.lang.ifBlank { "Subtitle" }) to it.url },
            )
        }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
    ) {
        item {
            PillButton("← Kembali", onClick = onBack)
            Spacer(Modifier.height(18.dp))
            if (loading) {
                SkeletonHome()
                return@item
            }
            error?.let {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(ErrorRed.copy(alpha = 0.14f)).padding(12.dp),
                ) { Label(it, color = ErrorRed, size = 13) }
                Spacer(Modifier.height(16.dp))
            }
            val response = detail
            if (response == null) {
                Label(item.name, size = 30, bold = true)
                Label("Detail belum bisa dimuat dari source ini.", color = TextMuted, modifier = Modifier.padding(top = 10.dp))
                return@item
            }

            // Glass Sheet: backdrop band, then a compact sheet with poster/meta.
            Box(
                Modifier.fillMaxWidth().height(250.dp).clip(RoundedCornerShape(24.dp)),
            ) {
                PosterImage(
                    response.backgroundPosterUrl ?: response.posterUrl ?: item.posterUrl,
                    posterHeaders(api, response.posterHeaders),
                    Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color.Transparent, Bg.copy(alpha = 0.92f))),
                    ),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Box(Modifier.width(180.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(16.dp))) {
                    PosterImage(
                        response.posterUrl ?: item.posterUrl,
                        posterHeaders(api, response.posterHeaders),
                        Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Label(response.name, size = 34, bold = true, maxLines = 3)
                    val meta = listOfNotNull(
                        response.year?.toString(),
                        response.score?.let { "★ $it" },
                        response.duration?.let { "$it mnt" },
                        response.type,
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) Label(meta, size = 13, color = Gold, modifier = Modifier.padding(top = 10.dp))
                    if (response.tags.isNotEmpty()) {
                        LazyRow(
                            modifier = Modifier.padding(top = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(response.tags) { tag -> SourceChip(tag, selected = false) {} }
                        }
                    }
                    if (!response.plot.isNullOrBlank()) {
                        Label(response.plot.orEmpty(), size = 14, color = TextMuted, modifier = Modifier.padding(top = 16.dp))
                    }
                    val cast = response.cast.filter { it.isNotBlank() }
                    if (cast.isNotEmpty()) {
                        Label("Pemeran: ${cast.take(8).joinToString(", ")}", size = 12, color = TextMuted, modifier = Modifier.padding(top = 12.dp))
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        PillButton(
                            if (resolving) "Mencari link..." else "▶ Tonton",
                            enabled = !resolving && !selectedData.isNullOrBlank(),
                            primary = true,
                        ) { resolveAndPlay(selectedData) }
                        PillButton(
                            "⬇ Unduh",
                            enabled = !resolving && !selectedData.isNullOrBlank(),
                        ) { resolveAndDownload(selectedData) }
                        if (selectedData.isNullOrBlank()) {
                            Label("Pilih episode dulu atau source tidak memberi data putar.", size = 12, color = TextMuted)
                        }
                    }
                    links?.let { resolved ->
                        val playable = resolved.links.filterNot { it.isDrm }
                        if (playable.size > 1) {
                            Label("Pilih server/kualitas:", size = 13, bold = true, modifier = Modifier.padding(top = 18.dp))
                            LazyRow(
                                modifier = Modifier.padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(playable) { link ->
                                    SourceChip(linkLabel(link), selected = false) {
                                        onPlay(link.toPlaybackRequest(response.name, resolved))
                                    }
                                }
                            }
                            Label("Unduh dari server/kualitas:", size = 13, bold = true, modifier = Modifier.padding(top = 14.dp))
                            LazyRow(
                                modifier = Modifier.padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(playable) { link ->
                                    SourceChip("⬇ " + linkLabel(link), selected = false) {
                                        onDownload(
                                            response.name,
                                            link.url,
                                            link.headers,
                                            resolved.subtitles.map {
                                                (it.lang.ifBlank { "Subtitle" }) to it.url
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val episodes = response.episodes.filter { it.data.isNotBlank() }
            if (episodes.isNotEmpty()) {
                Spacer(Modifier.height(28.dp))
                Label("Episode", size = 20, bold = true)
                Spacer(Modifier.height(12.dp))
                episodes.chunked(8).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEach { choice ->
                            val number = choice.episode?.toString() ?: "•"
                            Box(
                                modifier = Modifier.weight(1f).height(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selectedData == choice.data) Accent else Surface)
                                    .clickable { selectedData = choice.data },
                                contentAlignment = Alignment.Center,
                            ) {
                                Label(
                                    number,
                                    size = 13,
                                    color = if (selectedData == choice.data) Bg else TextMain,
                                    bold = true,
                                )
                            }
                        }
                        repeat(8 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                episodes.firstOrNull { it.data == selectedData }?.let {
                    Label(it.label, size = 12, color = TextMuted)
                }
            }

            val related = response.recommendations.filter { it.url.isNotBlank() }
            if (related.isNotEmpty()) {
                Spacer(Modifier.height(30.dp))
                Label("Judul serupa", size = 20, bold = true)
                Spacer(Modifier.height(14.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(related) { relatedItem ->
                        PosterCard(relatedItem, api) { onOpenRelated(relatedItem) }
                    }
                }
            }
            Spacer(Modifier.height(36.dp))
        }
    }
}

private fun linkLabel(link: SandboxLink): String =
    listOf(link.source, link.name, if (link.quality > 0) "${link.quality}p" else "")
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" · ")
        .ifBlank { linkHost(link.url) }

private fun SandboxLink.toPlaybackRequest(title: String, resolved: SandboxLinks): PlaybackRequest =
    PlaybackRequest(
        title = title,
        url = url,
        headers = headers.filterValues { it.isNotBlank() },
        subtitles = resolved.subtitles.map { subtitle ->
            (subtitle.lang.ifBlank { "Subtitle" }) to subtitle.url
        },
    )

@Composable
private fun SeekBar(
    fraction: Float,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier.height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onSeekFraction((offset.x / size.width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    onSeekFraction((change.position.x / size.width).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val width = maxWidth
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp)).background(SurfaceHigh))
        Box(
            Modifier.width(width * fraction.coerceIn(0f, 1f)).height(5.dp)
                .clip(RoundedCornerShape(999.dp)).background(Accent),
        )
        Box(
            Modifier.padding(start = (width * fraction.coerceIn(0f, 1f) - 7.dp).coerceAtLeast(0.dp))
                .size(14.dp).clip(CircleShape).background(Accent),
        )
    }
}

@Composable
private fun PlayerContent(
    request: PlaybackRequest,
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onDownload: (String, String, Map<String, String>, List<Pair<String, String>>) -> Unit,
) {
    val canvas = remember { Canvas() }
    var player by remember { mutableStateOf<MpvPlayer?>(null) }
    var state by remember { mutableStateOf(MpvState()) }
    var error by remember { mutableStateOf<String?>(null) }
    var scrubbing by remember { mutableStateOf<Float?>(null) }

    DisposableEffect(Unit) {
        onDispose { player?.close() }
    }

    LaunchedEffect(request) {
        error = null
        // The AWT canvas needs its native peer before mpv can take the wid;
        // retry briefly while SwingPanel attaches it.
        var created: MpvPlayer? = null
        var lastFailure: Throwable? = null
        repeat(20) {
            if (created == null) {
                try {
                    created = withContext(Dispatchers.IO) { MpvPlayer.create(canvas) }
                } catch (t: Throwable) {
                    lastFailure = t
                    delay(250)
                }
            }
        }
        val mpv = created
        if (mpv == null) {
            error = friendlyError(lastFailure ?: IllegalStateException("Player tidak bisa dimulai"))
            return@LaunchedEffect
        }
        player = mpv
        try {
            withContext(Dispatchers.IO) { mpv.load(request) }
        } catch (t: Throwable) {
            error = friendlyError(t)
        }
        while (true) {
            state = withContext(Dispatchers.IO) { mpv.state() }
            delay(500)
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PillButton("← Kembali", onClick = onBack)
            Label(request.title, size = 18, bold = true, maxLines = 1, modifier = Modifier.weight(1f))
            Label(linkHost(request.url), size = 12, color = TextMuted)
            if (request.url.startsWith("http://") || request.url.startsWith("https://")) {
                PillButton("⬇ Unduh") {
                    onDownload(request.title, request.url, request.headers, request.subtitles)
                }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
            SwingPanel(
                factory = { canvas },
                modifier = Modifier.fillMaxSize(),
            )
            if (error != null) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Label("Player gagal dimulai", size = 22, bold = true)
                        Label(error.orEmpty(), color = ErrorRed, size = 13, modifier = Modifier.padding(top = 10.dp))
                    }
                }
            } else if (!state.loaded) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Label("Memuat stream...", color = TextMuted, size = 14)
                }
            }
        }
        // One-row seek bar under the player: time, bar, duration + fullscreen.
        Row(
            Modifier.fillMaxWidth().background(Bg).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PillButton(if (state.paused) "▶" else "❚❚", enabled = player != null) {
                player?.togglePaused()
            }
            Label(formatPlaybackTime(scrubbing?.let { it * state.durationSeconds } ?: state.positionSeconds), size = 12, color = TextMuted)
            SeekBar(
                fraction = scrubbing ?: if (state.durationSeconds > 0) {
                    (state.positionSeconds / state.durationSeconds).toFloat()
                } else {
                    0f
                },
                onSeekFraction = { fraction ->
                    scrubbing = fraction
                    if (state.durationSeconds > 0) {
                        player?.seekTo(fraction * state.durationSeconds)
                    }
                    scrubbing = null
                },
                modifier = Modifier.weight(1f),
            )
            Label(formatPlaybackTime(state.durationSeconds), size = 12, color = TextMuted)
            Label("Vol", size = 12, color = TextMuted)
            SeekBar(
                fraction = (state.volume / 100.0).toFloat().coerceIn(0f, 1f),
                onSeekFraction = { player?.setVolume(it * 100.0) },
                modifier = Modifier.width(90.dp),
            )
            PillButton("⛶", onClick = onToggleFullscreen)
        }
    }
}

fun main(args: Array<String>) {
    // Extension worker mode: the packaged app relaunches its own executable
    // per extension (the bundled runtime has no Java launcher, and the
    // user's laptop may have no Java installed). Handled before any UI or
    // Compose class loads; stdin/stdout are the worker protocol channel.
    extensionWorkerArgs(args)?.let { workerArgs ->
        prepareExtensionWorkerEnvironment(workerArgs)
        SandboxWorkerMain.main(workerArgs)
        exitProcess(0)
    }
    // Headless CI proof: --smoke-test <path.cs3> [--query <text>] loads a real
    // extension, catalog, detail, links and libmpv without opening a window.
    if (smokeMain(args)) return
    val guiArgs = parseGuiArgs(args)
    application {
        // Default window must fit the screen: a fixed 1280x820 window on a
        // 1024x768 display (CI runner, small laptops) pushes the header's
        // right-hand buttons off-screen. Clamp to the usable screen bounds
        // (converted from pixels to dp) and open centered.
        val env = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val bounds = env.maximumWindowBounds
        val scale = env.defaultScreenDevice.defaultConfiguration
            .defaultTransform.scaleX.coerceAtLeast(1.0)
        val windowState = rememberWindowState(
            position = WindowPosition(Alignment.Center),
            width = ((bounds.width - 32) / scale).toInt().coerceIn(960, 1280).dp,
            height = ((bounds.height - 32) / scale).toInt().coerceIn(600, 820).dp,
        )
        val appIcon = remember {
            runCatching {
                Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")
                    ?.use { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()) }
            }.getOrNull()
        }
        Window(
            onCloseRequest = ::exitApplication,
            title = AppInfo.DESKTOP_NAME,
            state = windowState,
            icon = appIcon,
        ) {
            LaunchedEffect(Unit) { window.minimumSize = Dimension(960, 600) }
            DesktopApp(
                startupFiles = guiArgs.cs3Files,
                showExtensions = guiArgs.showExtensions,
                startupRepository = guiArgs.repositoryUrl,
                showDownloads = guiArgs.showDownloads,
                showExtensionSettings = guiArgs.showExtensionSettings,
                showCloudflare = guiArgs.showCloudflare,
                onToggleFullscreen = {
                    windowState.placement =
                        if (windowState.placement == WindowPlacement.Fullscreen) {
                            WindowPlacement.Floating
                        } else {
                            WindowPlacement.Fullscreen
                        }
                },
            )
        }
    }
}
