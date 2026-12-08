package rofil.movie.app.ui

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import rofil.movie.app.R
import rofil.movie.app.ui.screens.BrowseScreen
import rofil.movie.app.ui.screens.DetailScreen
import rofil.movie.app.ui.screens.HomeScreen
import rofil.movie.app.ui.screens.LibraryScreen
import rofil.movie.app.ui.screens.PlayerScreen
import rofil.movie.app.ui.screens.SearchScreen
import rofil.movie.app.ui.screens.RemoteSourceOption
import rofil.movie.app.ui.screens.SettingsScreen
import rofil.movie.app.data.PlaybackPreferences
import rofil.movie.app.ui.theme.Background
import rofil.movie.app.ui.theme.Space
import rofil.movie.app.ui.theme.TextSecondary
import rofil.movie.app.ui.viewmodel.BrowseViewModel
import rofil.movie.app.ui.viewmodel.DetailViewModel
import rofil.movie.app.ui.viewmodel.HomeViewModel
import rofil.movie.app.ui.viewmodel.LibraryViewModel
import rofil.movie.app.ui.viewmodel.PlayerViewModel
import rofil.movie.app.ui.viewmodel.SearchViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object Routes {
    const val DOWNLOADS = "downloads"
    const val HOME = "home"
    const val SEARCH = "search"
    const val FAVORITE = "favorite"
    const val SETTINGS = "settings"
    const val DETAIL = "detail/{slug}"
    const val BROWSE = "browse?path={path}&title={title}"
    const val PLAYER = "player/{slug}?source={source}"
}

@Composable
fun AppRoot() {
    val navController = rememberNavController()
    val container = rememberContainer()
    val context = LocalContext.current
    var selectedSource by remember(container) { mutableStateOf(container.sourceSelection.selectedId) }
    val playbackPreferences = remember(context) { PlaybackPreferences(context) }
    var autoPlayInline by remember(context) { mutableStateOf(playbackPreferences.autoPlayInline) }
    var remoteSources by remember { mutableStateOf(emptyList<RemoteSourceOption>()) }
    var manifestStatus by remember { mutableIntStateOf(R.string.registry_unsynced) }
    var syncingManifest by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val themeMode by container.appearance.theme.collectAsStateWithLifecycleCompat()
    val language by container.appearance.language.collectAsStateWithLifecycleCompat()
    val pluginStatuses by container.pluginRuntime.statuses.collectAsStateWithLifecycleCompat()
    fun syncManifest(force: Boolean = true) {
        if (syncingManifest) return
        scope.launch {
            syncingManifest = true
            runCatching {
                withContext(Dispatchers.IO) { container.pluginStore.refresh(force) }
            }.onSuccess { manifest ->
                remoteSources = manifest.map { RemoteSourceOption(it.id, it.name, it.version.toString(), it.language, it.tvTypes.joinToString(), container.pluginRuntime.enabled(it.id), container.pluginRuntime.status(it.id)) }
                val enabled = remoteSources.filter { it.enabled }
                if (enabled.isNotEmpty() && enabled.none { it.id == selectedSource }) {
                    container.repository.selectSource(enabled.first().id)
                    selectedSource = enabled.first().id
                }
                container.repository.clearCaches()
                manifestStatus = if (container.pluginStore.lastRefreshError != null) R.string.registry_cached else R.string.registry_current
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                manifestStatus = R.string.registry_failed
            }
            syncingManifest = false
        }
    }
    LaunchedEffect(container) { syncManifest(false) }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in setOf(Routes.HOME, Routes.FAVORITE, Routes.DOWNLOADS, Routes.SETTINGS)
    var fullscreenSlug by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val detailFullscreen = currentRoute == Routes.DETAIL && fullscreenSlug == backStackEntry?.arguments?.getString("slug")
    val isPlayer = currentRoute == Routes.PLAYER || currentRoute == "offline/{id}" || detailFullscreen
    LaunchedEffect(backStackEntry) {
        if (currentRoute != Routes.DETAIL) fullscreenSlug = null
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Background,
        contentWindowInsets = if (isPlayer) WindowInsets(0, 0, 0, 0)
        else ScaffoldDefaults.contentWindowInsets,
        bottomBar = {
            if (showBottomBar) {
                MainNavigation(currentRoute) { navigateTab(navController, it) }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier
                .fillMaxSize()
                .then(if (isPlayer) Modifier else Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)),
        ) {
            composable(Routes.HOME) {
                val vm: HomeViewModel = viewModel(
                    factory = viewModelFactory { HomeViewModel(container.repository) }
                )
                val state by vm.state.collectAsStateWithLifecycleCompat()
                val continueWatching by vm.continueWatching.collectAsStateWithLifecycleCompat()
                LaunchedEffect(selectedSource) { vm.sourceChanged() }
                HomeScreen(
                    state = state,
                    continueWatching = continueWatching,
                    onMovieClick = { navController.navigateDetail(it.slug) },
                    onResume = { navController.navigateDetail(it.slug) },
                    onBrowse = { path, title -> navController.navigateBrowse(path, title) },
                    onSearch = { navController.navigate(Routes.SEARCH) },
                    onRefresh = vm::refresh,
                    sourceId = selectedSource,
                    sourceOptions = remoteSources.filter { it.enabled }.map { it.id to it.name },
                    onSourceSelect = { sourceId ->
                        if (sourceId != selectedSource) {
                            container.repository.selectSource(sourceId)
                            selectedSource = sourceId
                        }
                    },
                )
            }

            composable(Routes.SEARCH) {
                val vm: SearchViewModel = viewModel(
                    factory = viewModelFactory { SearchViewModel(container.repository) }
                )
                val state by vm.state.collectAsStateWithLifecycleCompat()
                LaunchedEffect(selectedSource) { vm.sourceChanged() }
                SearchScreen(
                    state = state,
                    sourceId = selectedSource,
                    sourceOptions = remoteSources.filter { it.enabled }.map { it.id to it.name },
                    onSourceSelect = { id ->
                        if (id != selectedSource) {
                            container.repository.selectSource(id)
                            selectedSource = id
                        }
                    },
                    onBack = { navController.popBackStack() },
                    onQueryChange = vm::onQueryChange,
                    onSubmit = vm::submit,
                    onMovieClick = { navController.navigateDetail(it.slug) },
                    onLoadMore = vm::loadMore,
                )
            }

            composable(Routes.FAVORITE) {
                val vm: LibraryViewModel = viewModel(
                    factory = viewModelFactory { LibraryViewModel(container.repository) }
                )
                val state by vm.state.collectAsStateWithLifecycleCompat()
                LibraryScreen(
                    state = state,
                    onOpen = { navController.navigateDetail(it) },
                    onRemoveHistory = vm::removeHistory,
                    onRemoveFavorite = vm::removeFavorite,
                    onClearHistory = vm::clearHistory,
                )
            }

            composable(Routes.DOWNLOADS) {
                rofil.movie.app.ui.screens.DownloadsScreen(container.downloads, onRetry = { navController.navigateDetail(it) }) {
                    navController.navigate("offline/${Uri.encode(it)}")
                }
            }
            composable("offline/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                rofil.movie.app.ui.screens.OfflineScreen(container.downloads, entry.arguments?.getString("id").orEmpty(), container.repository, container.appScope) { navController.popBackStack() }
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    selectedSource = selectedSource,
                    sources = remoteSources.map { it.copy(status = pluginStatuses[it.id] ?: container.pluginRuntime.status(it.id)) },
                    manifestStatus = when {
                        syncingManifest -> stringResource(R.string.registry_syncing)
                        manifestStatus == R.string.registry_current -> stringResource(manifestStatus, remoteSources.size)
                        else -> stringResource(manifestStatus)
                    },
                    syncing = syncingManifest,
                    autoPlayInline = autoPlayInline,
                    onSourceSelect = { sourceId ->
                        if (sourceId != selectedSource) {
                            container.repository.selectSource(sourceId)
                            selectedSource = sourceId
                        }
                    },
                    onPluginEnabled = { id, enabled -> scope.launch {
                        container.pluginRuntime.setEnabled(id, enabled)
                        container.repository.clearCaches()
                        remoteSources = remoteSources.map { if (it.id == id) it.copy(enabled = enabled, status = container.pluginRuntime.status(id)) else it }
                    } },
                    themeMode = themeMode,
                    onThemeChange = container.appearance::setTheme,
                    language = language,
                    onLanguageChange = container.appearance::setLanguage,
                    onSync = { syncManifest(true) },
                    onClearCache = {
                        container.repository.clearCaches()
                        remoteSources = emptyList()
                        scope.launch {
                            container.pluginRuntime.reset()
                            container.pluginStore.clear()
                            manifestStatus = R.string.registry_syncing
                            syncManifest(true)
                        }
                    },
                    onAutoPlayChange = {
                        autoPlayInline = it
                        playbackPreferences.autoPlayInline = it
                    },
                )
            }

            composable(
                route = Routes.DETAIL,
                arguments = listOf(navArgument("slug") { type = NavType.StringType }),
            ) { entry ->
                val slug = entry.arguments?.getString("slug").orEmpty()
                val vm: DetailViewModel = viewModel(
                    key = "detail:$slug",
                    factory = viewModelFactory { DetailViewModel(container.repository, slug) },
                )
                val state by vm.state.collectAsStateWithLifecycleCompat()
                val favorite by vm.isFavorite.collectAsStateWithLifecycleCompat()
                val inlinePlayer: PlayerViewModel = viewModel(
                    key = "inline-player:$slug",
                    factory = viewModelFactory {
                        PlayerViewModel(
                            context = context,
                            repository = container.repository,
                            okHttpClient = container.playerHttpClient,
                            appScope = container.appScope,
                            slug = slug,
                            initialSourceIndex = 0,
                            autoPlay = autoPlayInline,
                        )
                    },
                )
                val preparingDownload = false
                val detailDownloads by container.downloads.downloads.collectAsStateWithLifecycleCompat()
                val activePlayback by inlinePlayer.state.collectAsStateWithLifecycleCompat()
                var downloadDetail by remember(slug) { mutableStateOf<rofil.movie.app.data.model.MovieDetail?>(null) }
                downloadDetail?.let { detail ->
                    rofil.movie.app.ui.screens.DownloadSelectionDialog(detail, container.repository, container.playerHttpClient, container.downloads) { downloadDetail = null }
                }
                DetailScreen(
                    state = state,
                    isFavorite = favorite,
                    onBack = { navController.popBackStack() },
                    downloading = preparingDownload,
                    downloadAvailable = detailDownloads.any { it.request.id == (activePlayback.detail?.slug ?: slug) &&
                        it.state in setOf(androidx.media3.exoplayer.offline.Download.STATE_COMPLETED, androidx.media3.exoplayer.offline.Download.STATE_DOWNLOADING, androidx.media3.exoplayer.offline.Download.STATE_QUEUED, androidx.media3.exoplayer.offline.Download.STATE_STOPPED) },
                    onWatchDownload = { detail ->
                        val download = container.downloads.snapshot().firstOrNull { it.request.id == detail.slug }
                        if (download != null && container.downloads.canPlay(download)) navController.navigate("offline/${Uri.encode(detail.slug)}")
                        else navController.navigate(Routes.DOWNLOADS)
                    },
                    fullscreen = detailFullscreen,
                    onExitFullscreen = { fullscreenSlug = null },
                    onPlay = { _, _ ->
                        inlinePlayer.start()
                        fullscreenSlug = slug
                    },
                    onMovieClick = { navController.navigateDetail(it.slug) },
                    onOpenEpisode = { slug -> navController.navigate("detail/${Uri.encode(slug)}") },
                    onToggleFavorite = vm::toggleFavorite,
                    onRetry = { vm.load(forceRefresh = true) },
                    onRemoveHistory = vm::removeFromHistory,
                    inlinePlayer = inlinePlayer,
                    onDownload = { detail, _ -> downloadDetail = detail },
                )
            }

            composable(
                route = Routes.BROWSE,
                arguments = listOf(
                    navArgument("path") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType },
                ),
            ) { entry ->
                val path = entry.arguments?.getString("path").orEmpty()
                val title = entry.arguments?.getString("title").orEmpty()
                val vm: BrowseViewModel = viewModel(
                    key = "browse:$path",
                    factory = viewModelFactory { BrowseViewModel(container.repository, path, title) },
                )
                val state by vm.state.collectAsStateWithLifecycleCompat()
                BrowseScreen(
                    state = state,
                    onBack = { navController.popBackStack() },
                    onMovieClick = { navController.navigateDetail(it.slug) },
                    onSelect = vm::loadFirst,
                    onLoadMore = vm::loadMore,
                    onRetry = vm::retry,
                )
            }

            composable(
                route = Routes.PLAYER,
                arguments = listOf(
                    navArgument("slug") { type = NavType.StringType },
                    navArgument("source") {
                        type = NavType.IntType
                        defaultValue = 0
                    },
                ),
            ) { entry ->
                val slug = entry.arguments?.getString("slug").orEmpty()
                val source = entry.arguments?.getInt("source") ?: 0
                val vm: PlayerViewModel = viewModel(
                    key = "player:$slug:$source",
                    factory = viewModelFactory {
                        PlayerViewModel(
                            context = context,
                            repository = container.repository,
                            okHttpClient = container.playerHttpClient,
                            appScope = container.appScope,
                            slug = slug,
                            initialSourceIndex = source,
                            autoPlay = true,
                        )
                    },
                )
                PlayerScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

@Composable
internal fun MainNavigation(currentRoute: String?, onSelect: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column {
            HorizontalDivider(color = colors.outlineVariant)
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(NavigationBarDefaults.windowInsets)
                    .padding(horizontal = Space.xs, vertical = Space.xs).selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                navigationItems.forEach { item ->
                    val selected = currentRoute == item.route
                    Column(
                        Modifier.weight(1f).heightIn(min = 60.dp).clip(MaterialTheme.shapes.medium)
                            .selectable(selected, role = Role.Tab, onClick = { onSelect(item.route) })
                            .padding(vertical = Space.xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.xs, Alignment.CenterVertically),
                    ) {
                        Box(
                            Modifier.size(width = 42.dp, height = 26.dp).then(
                                if (selected) Modifier.background(colors.primaryContainer, CircleShape) else Modifier
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(if (selected) item.active else item.icon, null, Modifier.size(Space.icon), tint = if (selected) colors.onPrimaryContainer else TextSecondary)
                        }
                        Text(stringResource(item.label), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall,
                            color = if (selected) colors.primary else TextSecondary)
                    }
                }
            }
        }
    }
}

private data class NavigationItem(val route: String, @field:StringRes val label: Int, val icon: ImageVector, val active: ImageVector)

private val navigationItems = listOf(
    NavigationItem(Routes.HOME, R.string.nav_home, Icons.Outlined.Home, Icons.Filled.Home),
    NavigationItem(Routes.FAVORITE, R.string.nav_favorite, Icons.Outlined.FavoriteBorder, Icons.Filled.Favorite),
    NavigationItem(Routes.DOWNLOADS, R.string.nav_downloads, Icons.Outlined.Download, Icons.Filled.Download),
    NavigationItem(Routes.SETTINGS, R.string.nav_settings, Icons.Outlined.Settings, Icons.Filled.Settings),
)

internal fun navigateTab(navController: NavHostController, route: String) {
    navController.navigate(route) {
        popUpTo(navController.graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun NavHostController.navigateDetail(slug: String) {
    navigate("detail/${Uri.encode(slug)}")
}

private fun NavHostController.navigateBrowse(path: String, title: String) {
    navigate("browse?path=${Uri.encode(path)}&title=${Uri.encode(title)}")
}

/**
 * collectAsStateWithLifecycle is the recommended API. Kept behind a tiny helper
 * so the import surface stays in one place.
 */
@Composable
private fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateWithLifecycleCompat():
    androidx.compose.runtime.State<T> = collectAsStateWithLifecycle()
