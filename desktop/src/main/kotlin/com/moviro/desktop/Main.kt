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
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.DrmExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.moviro.pluginruntime.DesktopLinks
import com.moviro.pluginruntime.DesktopPluginLoader
import com.moviro.shared.AppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.awt.Canvas
import java.awt.FileDialog
import java.awt.Frame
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
    data class Search(val query: String) : Screen
    data class Detail(val item: SearchResponse) : Screen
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
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                when {
                    !enabled -> Surface
                    primary -> Accent
                    else -> SurfaceHigh
                },
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp, vertical = 9.dp),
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
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) Accent else Surface)
            .border(1.dp, if (selected) Accent else SurfaceHigh, RoundedCornerShape(999.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp),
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

private fun SearchResponse.yearLabel(): String? = when (this) {
    is MovieSearchResponse -> year?.toString()
    is TvSeriesSearchResponse -> year?.toString()
    is AnimeSearchResponse -> year?.toString()
    else -> null
}

@Composable
private fun PosterCard(item: SearchResponse, api: MainAPI?, onClick: () -> Unit) {
    Column(
        modifier = Modifier.width(148.dp).clickable { onClick() },
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(14.dp)),
        ) {
            PosterImage(item.posterUrl, posterHeaders(api, item.posterHeaders.orEmpty()), Modifier.fillMaxSize())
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
        Label(item.name, size = 13, bold = true, maxLines = 2, modifier = Modifier.padding(top = 8.dp))
        val meta = listOfNotNull(item.yearLabel(), item.quality?.name).joinToString(" · ")
        if (meta.isNotBlank()) Label(meta, size = 11, color = TextMuted, modifier = Modifier.padding(top = 2.dp))
    }
}

private fun posterHeaders(api: MainAPI?, headers: Map<String, String>): Map<String, String> {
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
    onToggleFullscreen: () -> Unit,
) {
    val loader = remember { DesktopPluginLoader() }
    val store = remember { ExtensionStore() }
    val repositoryStore = remember { RepositoryStore() }
    val repositoryClient = remember { RepositoryClient(repositoryStore, store) }
    val scope = rememberCoroutineScope()

    var providers by remember { mutableStateOf<List<MainAPI>>(emptyList()) }
    var selected by remember { mutableStateOf<MainAPI?>(null) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var shelves by remember { mutableStateOf<List<HomePageList>>(emptyList()) }
    var searchResults by remember { mutableStateOf<List<SearchResponse>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var snapshots by remember { mutableStateOf<List<RepoSnapshot>>(emptyList()) }
    var installedRecords by remember { mutableStateOf<Map<String, InstalledRecord>>(emptyMap()) }
    var repositoryBusy by remember { mutableStateOf(false) }

    fun refreshProviders(preferred: MainAPI? = null) {
        providers = loader.providers
        selected = preferred ?: selected?.takeIf { it in providers } ?: providers.firstOrNull()
    }

    fun loadCatalog(api: MainAPI) {
        scope.launch {
            loading = true
            error = null
            screen = Screen.Home
            try {
                shelves = withTimeout(90_000) { withContext(Dispatchers.IO) { loader.mainPage(api) } }
            } catch (t: Throwable) {
                shelves = emptyList()
                error = friendlyError(t)
            } finally {
                loading = false
            }
        }
    }

    fun addExtensions(files: List<File>, thenCatalog: Boolean = true) {
        if (files.isEmpty()) return
        scope.launch {
            busyLabel = "Memuat ekstensi..."
            error = null
            var lastProvider: MainAPI? = null
            val failures = mutableListOf<String>()
            for (file in files) {
                try {
                    val remembered = withContext(Dispatchers.IO) { store.remember(file) }
                    val loaded = withTimeout(120_000) { loader.load(remembered) }
                    lastProvider = loaded.providers.firstOrNull() ?: lastProvider
                } catch (t: Throwable) {
                    failures += "${file.name}: ${friendlyError(t)}"
                }
            }
            refreshProviders(lastProvider)
            busyLabel = null
            if (failures.isNotEmpty()) error = failures.joinToString("\n")
            val api = selected
            if (thenCatalog && api != null) loadCatalog(api) else loading = false
        }
    }

    fun refreshRepositories() {
        scope.launch {
            repositoryBusy = true
            try {
                val repositories = withContext(Dispatchers.IO) { repositoryStore.repositories() }
                // Show cache instantly, then replace with fresh lists.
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
                // Fetch first; only a link that parses as a repository is saved.
                val candidate = ExtensionRepository.fromUrl(url)
                val snapshot = withContext(Dispatchers.IO) {
                    repositoryClient.fetchRepository(candidate)
                }
                withContext(Dispatchers.IO) { repositoryStore.add(url) }
                snapshots = snapshots.filterNot { it.repository.url == candidate.url } + snapshot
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
                // Update path: drop the old bundle from the runtime first.
                if (previous != null && previous.fileName != record.fileName) {
                    loader.unload(store.fileByName(previous.fileName))
                    withContext(Dispatchers.IO) { store.forget(store.fileByName(previous.fileName)) }
                }
                val file = store.fileByName(record.fileName)
                loader.unload(file)
                val loaded = withTimeout(120_000) { loader.load(file) }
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
                loader.unload(file)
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
        if (showExtensions) screen = Screen.Extensions
        startupRepository?.let { addRepository(it) }
        refreshRepositories()
        val remembered = withContext(Dispatchers.IO) { store.remembered() }
        val initial = (remembered + startupFiles).distinctBy { it.absolutePath }
        if (initial.isEmpty()) {
            loading = false
        } else {
            addExtensions(initial)
        }
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        // Compact header: brand, source chips, search, add extension.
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
                    SourceChip(api.name, selected === api) {
                        selected = api
                        loadCatalog(api)
                    }
                }
            }
            Box(
                modifier = Modifier.width(280.dp).clip(RoundedCornerShape(999.dp))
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
                        searchResults = withTimeout(90_000) {
                            withContext(Dispatchers.IO) { loader.search(api, text) }
                        }
                    } catch (t: NotImplementedError) {
                        searchResults = emptyList()
                        error = "Source ${api.name} tidak mendukung pencarian."
                    } catch (t: Throwable) {
                        searchResults = emptyList()
                        error = friendlyError(t)
                    } finally {
                        loading = false
                    }
                }
            }
            PillButton("Ekstensi", enabled = busyLabel == null, primary = true) {
                screen = Screen.Extensions
            }
        }

        busyLabel?.let { Label(it, size = 13, color = Accent, modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp)) }
        error?.let {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp)).background(ErrorRed.copy(alpha = 0.14f))
                    .padding(12.dp),
            ) {
                Label(it, size = 13, color = ErrorRed)
            }
        }

        Box(Modifier.fillMaxSize()) {
            when {
                loading && screen !is Screen.Player && screen !is Screen.Extensions -> SkeletonHome()
                screen is Screen.Extensions -> ExtensionsContent(
                    snapshots = snapshots,
                    installed = installedRecords,
                    busy = repositoryBusy,
                    onBack = { screen = Screen.Home },
                    onAddRepository = ::addRepository,
                    onRemoveRepository = ::removeRepository,
                    onRefresh = ::refreshRepositories,
                    onInstall = ::installExtension,
                    onUninstall = ::uninstallExtension,
                    onAddFiles = ::pickExtensionFiles,
                )
                providers.isEmpty() -> EmptyExtensions(
                    onFiles = { files -> addExtensions(files) },
                    onOpenExtensions = { screen = Screen.Extensions },
                )
                else -> when (val current = screen) {
                    Screen.Extensions -> Unit
                    Screen.Home -> HomeContent(
                        api = selected,
                        shelves = shelves,
                        onOpen = { screen = Screen.Detail(it) },
                        onRetry = { selected?.let(::loadCatalog) },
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
                    )
                    is Screen.Player -> PlayerContent(
                        request = current.request,
                        onBack = { screen = Screen.Home },
                        onToggleFullscreen = onToggleFullscreen,
                    )
                }
            }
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
    api: MainAPI?,
    shelves: List<HomePageList>,
    onOpen: (SearchResponse) -> Unit,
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
    val hero = shelves.firstOrNull()?.list?.firstOrNull()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        if (hero != null) {
            item {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 28.dp).height(320.dp)
                        .clip(RoundedCornerShape(24.dp)),
                ) {
                    PosterImage(hero.posterUrl, posterHeaders(api, hero.posterHeaders.orEmpty()), Modifier.fillMaxSize())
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
                        Label(hero.name, size = 38, bold = true, maxLines = 2, modifier = Modifier.padding(top = 8.dp))
                        val meta = listOfNotNull(hero.yearLabel(), hero.score?.let { "★ $it" }, hero.quality?.name)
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
                    items(shelf.list) { item ->
                        PosterCard(item, api) { onOpen(item) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchContent(
    api: MainAPI?,
    query: String,
    results: List<SearchResponse>,
    onBack: () -> Unit,
    onOpen: (SearchResponse) -> Unit,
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

private data class EpisodeChoice(
    val label: String,
    val data: String,
    val episode: Episode?,
)

private fun LoadResponse.episodeChoices(): List<EpisodeChoice> = when (this) {
    is TvSeriesLoadResponse -> episodes.orEmpty().map { episode ->
        EpisodeChoice(episodeLabel(episode), episode.data, episode)
    }
    is AnimeLoadResponse -> episodes.orEmpty().flatMap { (dub, episodes) ->
        episodes.orEmpty().map { episode ->
            EpisodeChoice("${dub.name} · ${episodeLabel(episode)}", episode.data, episode)
        }
    }
    else -> emptyList()
}

private fun episodeLabel(episode: Episode): String {
    val season = episode.season?.takeIf { it >= 0 }
    val number = episode.episode?.toString() ?: "?"
    val base = if (season != null) "S$season E$number" else "E$number"
    return listOf(base, episode.name.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
}

private fun LoadResponse.playableData(): String? = when (this) {
    is MovieLoadResponse -> dataUrl
    is LiveStreamLoadResponse -> dataUrl
    else -> episodeChoices().firstOrNull()?.data
}?.takeIf { it.isNotBlank() }

@Composable
private fun DetailContent(
    loader: DesktopPluginLoader,
    api: MainAPI?,
    item: SearchResponse,
    onBack: () -> Unit,
    onOpenRelated: (SearchResponse) -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
) {
    var detail by remember(item.url) { mutableStateOf<LoadResponse?>(null) }
    var loading by remember(item.url) { mutableStateOf(true) }
    var error by remember(item.url) { mutableStateOf<String?>(null) }
    var selectedData by remember(item.url) { mutableStateOf<String?>(null) }
    var links by remember(item.url) { mutableStateOf<DesktopLinks?>(null) }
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
            detail = withTimeout(90_000) { withContext(Dispatchers.IO) { loader.loadDetail(api, item.url) } }
            selectedData = detail?.playableData()
        } catch (t: Throwable) {
            error = friendlyError(t)
        } finally {
            loading = false
        }
    }

    fun resolveAndPlay(data: String?) {
        if (api == null || data.isNullOrBlank()) return
        scope.launch {
            resolving = true
            error = null
            try {
                val resolved = withTimeout(120_000) {
                    withContext(Dispatchers.IO) { loader.loadLinks(api, data) }
                }
                links = resolved
                val playable = resolved.links.filterNot { it is DrmExtractorLink }
                val first = playable.firstOrNull()
                if (first == null) {
                    error = if (resolved.links.isNotEmpty()) {
                        "Link yang ditemukan memakai DRM dan tidak didukung player desktop."
                    } else {
                        "Tidak ada link streaming dari source ini."
                    }
                } else {
                    onPlay(first.toPlaybackRequest(detail?.name ?: item.name, resolved))
                }
            } catch (t: Throwable) {
                error = friendlyError(t)
            } finally {
                resolving = false
            }
        }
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
                    posterHeaders(api, response.posterHeaders.orEmpty()),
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
                        posterHeaders(api, response.posterHeaders.orEmpty()),
                        Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Label(response.name, size = 34, bold = true, maxLines = 3)
                    val meta = listOfNotNull(
                        response.year?.toString(),
                        response.score?.let { "★ $it" },
                        response.duration?.let { "$it mnt" },
                        response.type.name,
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) Label(meta, size = 13, color = Gold, modifier = Modifier.padding(top = 10.dp))
                    if (!response.tags.isNullOrEmpty()) {
                        LazyRow(
                            modifier = Modifier.padding(top = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(response.tags.orEmpty()) { tag -> SourceChip(tag, selected = false) {} }
                        }
                    }
                    if (!response.plot.isNullOrBlank()) {
                        Label(response.plot.orEmpty(), size = 14, color = TextMuted, modifier = Modifier.padding(top = 16.dp))
                    }
                    val cast = response.actors.orEmpty().mapNotNull { it.actor?.name }.filter { it.isNotBlank() }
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
                        if (selectedData.isNullOrBlank()) {
                            Label("Pilih episode dulu atau source tidak memberi data putar.", size = 12, color = TextMuted)
                        }
                    }
                    links?.let { resolved ->
                        val playable = resolved.links.filterNot { it is DrmExtractorLink }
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
                        }
                    }
                }
            }

            val episodes = response.episodeChoices().filter { it.data.isNotBlank() }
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
                            val number = choice.episode?.episode?.toString() ?: "•"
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

            val related = response.recommendations.orEmpty().filter { it.url.isNotBlank() }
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

private fun linkLabel(link: ExtractorLink): String =
    listOf(link.source, link.name, if (link.quality > 0) "${link.quality}p" else "")
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" · ")
        .ifBlank { linkHost(link.url) }

private fun ExtractorLink.toPlaybackRequest(title: String, resolved: DesktopLinks): PlaybackRequest =
    PlaybackRequest(
        title = title,
        url = url,
        headers = getAllHeaders().filterValues { it.isNotBlank() },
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
    // Headless CI proof: --smoke-test <path.cs3> [--query <text>] loads a real
    // extension, catalog, detail, links and libmpv without opening a window.
    if (smokeMain(args)) return
    val guiArgs = parseGuiArgs(args)
    application {
        val windowState = rememberWindowState(width = 1280.dp, height = 820.dp)
        Window(
            onCloseRequest = ::exitApplication,
            title = AppInfo.DESKTOP_NAME,
            state = windowState,
        ) {
            DesktopApp(
                startupFiles = guiArgs.cs3Files,
                showExtensions = guiArgs.showExtensions,
                startupRepository = guiArgs.repositoryUrl,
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
