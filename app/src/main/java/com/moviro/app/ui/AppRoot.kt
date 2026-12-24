package com.moviro.app.ui

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory as savedStateViewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.moviro.app.R
import com.moviro.app.data.PreferencesSearchHistoryStore
import com.moviro.app.data.local.WatchAction
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.local.titleSlug
import com.moviro.app.ui.player.PlaybackPage
import com.moviro.app.ui.screens.AboutSettingsScreen
import com.moviro.app.ui.screens.AppearanceSettingsScreen
import com.moviro.app.ui.screens.BrowseScreen
import com.moviro.app.ui.screens.DetailScreen
import com.moviro.app.ui.screens.HomeScreen
import com.moviro.app.ui.screens.LibraryScreen
import com.moviro.app.ui.screens.NetworkSettingsScreen
import com.moviro.app.ui.screens.OfflineScreen
import com.moviro.app.ui.screens.PlaybackSettingsScreen
import com.moviro.app.ui.screens.SearchScreen
import com.moviro.app.ui.screens.SettingsScreen
import com.moviro.app.ui.screens.SettingsSummary
import com.moviro.app.ui.screens.SplashScreen
import com.moviro.app.ui.screens.StorageSettingsScreen
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.CinemaTealDeep
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.viewmodel.BrowseViewModel
import com.moviro.app.ui.viewmodel.DetailUiState
import com.moviro.app.ui.viewmodel.DetailViewModel
import com.moviro.app.ui.viewmodel.ExtensionsViewModel
import com.moviro.app.ui.viewmodel.HomeViewModel
import com.moviro.app.ui.viewmodel.LibraryViewModel
import com.moviro.app.ui.viewmodel.OfflineDetailViewModel
import com.moviro.app.ui.viewmodel.PlaybackSessionViewModel
import com.moviro.app.ui.viewmodel.PlayerViewModel
import com.moviro.app.ui.viewmodel.SearchViewModel
import com.moviro.app.ui.viewmodel.StorageSettingsViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal object Routes {
    const val DOWNLOADS = "downloads"
    const val DOWNLOAD_SERIES = "$DOWNLOADS/series/{groupId}"
    fun downloadSeries(groupId: String) = "$DOWNLOADS/series/${Uri.encode(groupId)}"
    const val HOME = "home"
    const val SEARCH = "search"
    const val FAVORITE = "favorite"
    const val SETTINGS = "settings"
    const val APPEARANCE = "settings/appearance"
    const val PLAYBACK_SETTINGS = "settings/playback"
    const val STORAGE_SETTINGS = "settings/storage"
    const val NETWORK_SETTINGS = "settings/network"
    const val EXTENSIONS = "settings/extensions"
    const val REPO_SOURCES = "$EXTENSIONS/{repoId}"
    fun repoSources(repoId: String) = "$EXTENSIONS/$repoId"
    const val ABOUT = "settings/about"
    const val DETAIL = "detail/{slug}?resume={resume}"
    fun detail(slug: String, resume: Boolean = false) = "detail/${Uri.encode(slug)}" + if (resume) "?resume=true" else ""
    const val BROWSE = "browse?path={path}&title={title}"
    const val PLAYER = "player"
    const val OFFLINE = "offline/{id}"
    fun offline(id: String) = "offline/${Uri.encode(id)}"
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun AppRoot(downloadDetailRequests: Flow<String> = emptyFlow()) {
    val navController = rememberNavController()
    LaunchedEffect(navController, downloadDetailRequests) {
        downloadDetailRequests.collect { id ->
            val route = Routes.offline(id)
            if (!navController.popBackStack(route, inclusive = false)) {
                navController.navigate(route) { launchSingleTop = true }
            }
        }
    }
    val container = rememberContainer()
    val appContext = LocalContext.current.applicationContext
    val sessions: PlaybackSessionViewModel = viewModel(factory = viewModelFactory {
        PlaybackSessionViewModel { request, onStop ->
            PlayerViewModel(
                context = appContext,
                repository = container.repository,
                okHttpClient = container.playerHttpClient,
                appScope = container.appScope,
                slug = request.contentId,
                initialSourceIndex = request.sourceIndex,
                autoPlay = false,
                onAutoPlayNextChange = { container.playback.autoPlayNext = it },
                offline = request.page is PlaybackPage.Download,
                playbackSettings = { container.playback.state.value },
                onSessionStop = onStop,
            )
        }
    })
    AppUpdatePrompt(container.repository, allowDialog = sessions.active.collectAsStateWithLifecycle().value == null)
    val extensionsViewModel: ExtensionsViewModel = viewModel(
        factory = viewModelFactory { ExtensionsViewModel(container.repository) },
    )
    val extensions by extensionsViewModel.state.collectAsStateWithLifecycleCompat()
    val sourceSettings = rememberSourceSettingsCoordinator(container.repository)
    val selectedSource = extensions.selectedSource
    val sourceOptions = extensions.catalog.catalogSources.map {
        it.id to if (it.isAdult) stringResource(R.string.settings_adult_source, it.name) else it.name
    }
    val playback by container.playback.state.collectAsStateWithLifecycleCompat()
    val network by container.network.state.collectAsStateWithLifecycleCompat()
    val themeMode by container.appearance.theme.collectAsStateWithLifecycleCompat()
    val language by container.appearance.language.collectAsStateWithLifecycleCompat()
    val animationsEnabled by container.appearance.animationsEnabled.collectAsStateWithLifecycleCompat()
    // Cold-start splash (animated cat mascot logo). rememberSaveable so rotation/process
    // recreation mid-splash does not replay it; the app content below is
    // already composed and loading while the splash is visible.
    var splashVisible by rememberSaveable { mutableStateOf(true) }
    var playerDownloadOpen by remember { mutableStateOf(false) }
    if (playerDownloadOpen) {
        val playingDetail = sessions.active.value?.player?.state?.value?.detail
        if (playingDetail != null) {
            com.moviro.app.ui.screens.DownloadSelectionDialog(playingDetail, container.repository, playingDetail.slug) {
                playerDownloadOpen = false
            }
        } else {
            playerDownloadOpen = false
        }
    }
    Box(Modifier.fillMaxSize()) {
    PlaybackHost(
        navController = navController,
        sessions = sessions,
        backgroundPlayback = playback.backgroundPlayback,
        hasBottomBar = { route -> navigationItems.any { it.route == route } },
        tabIndex = { route -> navigationItems.indexOfFirst { it.route == route } },
        bottomBar = { route -> MainNavigation(route) { navigateTab(navController, it) } },
        onPlayerDownload = { playerDownloadOpen = true },
    ) { playbackNavigation ->
        composable(Routes.HOME) { entry ->
            val vm: HomeViewModel = viewModel(
                factory = viewModelFactory { HomeViewModel(container.repository) }
            )
            val state by vm.state.collectAsStateWithLifecycleCompat()
            val continueWatching by vm.continueWatching.collectAsStateWithLifecycleCompat()
            val sourceHeader by container.repository.activeSourceHeader.collectAsStateWithLifecycle(initialValue = null)
            val request = sourceHeader?.settings
            var settingsError by remember(request) { mutableStateOf<Int?>(null) }
            val openSourceSettings: (() -> Unit)? = if (request != null && sourceSettings != null) {
                {
                    sourceSettings.open(request, routeReady = {
                        navController.currentBackStackEntry == entry && entry.lifecycle.currentState == Lifecycle.State.RESUMED
                    }) { settingsError = it }
                }
            } else null
            HomeScreen(
                state = state,
                continueWatching = continueWatching,
                onMovieClick = { navController.navigateDetail(it.slug) },
                onResume = { navController.navigateContinue(it) },
                onBrowse = { path, title -> navController.navigateBrowse(path, title) },
                onSearch = { navController.navigate(Routes.SEARCH) },
                onRefresh = {
                    sourceSettings?.acknowledgeManualRefresh()
                    settingsError = null
                    vm.refresh()
                },
                sourceId = selectedSource,
                sourceOptions = sourceOptions,
                onSourceSelect = extensionsViewModel::selectSource,
                sourceLanguages = extensions.catalog.languageOptions,
                languageFilter = extensions.catalog.languageFilter,
                onLanguageFilter = extensionsViewModel::filterLanguage,
                sourceHeader = sourceHeader,
                onOpenSettings = openSourceSettings,
                settingsEnabled = sourceSettings?.busy != true,
                settingsError = settingsError,
            )
        }

        composable(Routes.SEARCH) { entry ->
            val vm: SearchViewModel = viewModel(
                factory = savedStateViewModelFactory {
                    initializer { SearchViewModel(container.repository, createSavedStateHandle(), PreferencesSearchHistoryStore(appContext)) }
                },
            )
            val currentEntry by navController.currentBackStackEntryAsState()
            val isCurrent = currentEntry?.id == entry.id
            DisposableEffect(vm, isCurrent) {
                if (isCurrent) vm.enterScreen()
                onDispose { if (isCurrent) vm.leaveScreen() }
            }
            val state by vm.state.collectAsStateWithLifecycleCompat()
            SearchScreen(
                state = state,
                sourceId = selectedSource,
                sourceOptions = sourceOptions,
                onSourceSelect = extensionsViewModel::selectSource,
                onBack = { navController.popBackStack() },
                onQueryChange = vm::onQueryChange,
                onSubmit = vm::submit,
                onMovieClick = { navController.navigateDetail(it.slug) },
                onLoadMore = vm::loadMore,
                onRetryMore = vm::retryMore,
                onGlobalSearchChange = vm::onGlobalSearchChange,
                onClearHistory = vm::clearHistory,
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
                onContinue = { navController.navigateContinue(it) },
                onRemoveHistory = {
                    sessions.active.value?.player?.saveProgress(force = true)
                    vm.removeHistory(it)
                },
                onRemoveFavorite = vm::removeFavorite,
                onClearHistory = {
                    sessions.active.value?.player?.saveProgress(force = true)
                    vm.clearHistory()
                },
            )
        }

        composable(Routes.DOWNLOADS) {
            com.moviro.app.ui.screens.DownloadsScreen(
                container.repository,
                onOpenDetails = { navController.navigate(Routes.offline(it)) { launchSingleTop = true } },
                onOpenSeries = { navController.navigate(Routes.downloadSeries(it)) { launchSingleTop = true } },
            )
        }
        composable(Routes.DOWNLOAD_SERIES) { entry ->
            com.moviro.app.ui.screens.DownloadsScreen(
                container.repository,
                onOpenDetails = { navController.navigate(Routes.offline(it)) { launchSingleTop = true } },
                seriesId = requireNotNull(entry.arguments?.getString("groupId")),
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.OFFLINE, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val vm: OfflineDetailViewModel = viewModel(
                key = "offline:$id",
                factory = viewModelFactory { OfflineDetailViewModel(container.repository, id) },
            )
            val state by vm.state.collectAsStateWithLifecycleCompat()
            val favorite by vm.isFavorite.collectAsStateWithLifecycleCompat()
            val player = inlinePlayer(entry.id)
            val openDownload: (String, Boolean) -> Unit = { slug, fullscreen ->
                state.title?.playableDownloadId(slug)?.let { downloadId ->
                    playbackNavigation.playInline(
                        entry.id,
                        PlaybackPage.Download(downloadId),
                        resumePaused = true,
                    )
                    if (fullscreen) playbackNavigation.fullscreen()
                }
            }
            OfflineScreen(
                state = state,
                isFavorite = favorite,
                player = player,
                onBack = { navController.popBackStack() },
                onPlay = { openDownload(it, false) },
                onPlayFullscreen = { openDownload(it, true) },
                onExpandPlayer = playbackNavigation::fullscreen,
                onToggleFavorite = vm::toggleFavorite,
                onRetry = vm::refresh,
                onRemoveHistory = vm::removeFromHistory,
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                summary = SettingsSummary(
                    themeMode = themeMode,
                    language = language,
                    activeSourcesCount = extensions.catalog.catalogSources.size,
                    playbackQuality = playback.videoHeight,
                    dnsProvider = network.dnsProvider,
                ),
            ) { route -> navController.navigate(route) { launchSingleTop = true } }
        }

        composable(Routes.APPEARANCE) {
            AppearanceSettingsScreen(
                themeMode = themeMode,
                language = language,
                onThemeChange = container.appearance::setTheme,
                onLanguageChange = container.appearance::setLanguage,
                animationsEnabled = animationsEnabled,
                onAnimationsChange = container.appearance::setAnimationsEnabled,
            ) { navController.popBackStack() }
        }

        composable(Routes.PLAYBACK_SETTINGS) {
            PlaybackSettingsScreen(container.playback) { navController.popBackStack() }
        }

        composable(Routes.STORAGE_SETTINGS) {
            val vm: StorageSettingsViewModel = viewModel(factory = viewModelFactory { StorageSettingsViewModel(container.repository) })
            StorageSettingsScreen(vm) { navController.popBackStack() }
        }

        composable(Routes.ABOUT) {
            AboutSettingsScreen { navController.popBackStack() }
        }

        composable(Routes.NETWORK_SETTINGS) {
            val failure by container.dnsFailure.collectAsStateWithLifecycleCompat()
            NetworkSettingsScreen(network, failure?.takeIf { it.revision == network.dnsRevision }, container::saveNetworkSettings,
                container::checkDns) { navController.popBackStack() }
        }

        extensionSettingsRoutes(navController, extensionsViewModel)

        composable(
            route = Routes.DETAIL,
            arguments = listOf(
                navArgument("slug") { type = NavType.StringType },
                navArgument("resume") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            val slug = entry.arguments?.getString("slug").orEmpty()
            val vm: DetailViewModel = viewModel(
                key = "detail:$slug",
                factory = viewModelFactory { DetailViewModel(container.repository, slug) },
            )
            val state by vm.state.collectAsStateWithLifecycleCompat()
            val favorite by vm.isFavorite.collectAsStateWithLifecycleCompat()
            val page = PlaybackPage.Detail(slug)
            val currentEntry by navController.currentBackStackEntryAsState()
            val isCurrent = currentEntry?.id == entry.id
            PlayOnDetailEntry(isCurrent, entry.arguments?.getBoolean("resume") == true, vm.state,
                allowAutoPlay = { container.playback.state.value.autoPlayInline && sessions.active.value == null },
                onPlay = { slug, replay ->
                    playbackNavigation.playInline(entry.id, page, episode = slug, resumePaused = true, replay = replay)
                },
            )
            val inlinePlayer = inlinePlayer(entry.id)
            val preparingDownload = false
            val activePlayback = inlinePlayer?.state?.collectAsStateWithLifecycleCompat()?.value
            val downloadSlug = activePlayback?.detail?.slug ?: state.target?.slug
            val downloadAvailable by remember(downloadSlug) { container.repository.observeDownloadAvailability(downloadSlug) }
                .collectAsStateWithLifecycle(initialValue = false)
            val downloadScope = rememberCoroutineScope()
            var downloadTarget by rememberSaveable(slug) { mutableStateOf<String?>(null) }
            var downloadDetail by remember(slug) { mutableStateOf<com.moviro.app.data.model.MovieDetail?>(null) }
            downloadTarget?.let { target ->
                (downloadDetail ?: state.detail)?.let { detail ->
                    com.moviro.app.ui.screens.DownloadSelectionDialog(detail, container.repository, target) {
                        downloadTarget = null
                        downloadDetail = null
                    }
                }
            }
            DetailScreen(
                state = state,
                isFavorite = favorite,
                onBack = { navController.popBackStack() },
                downloading = preparingDownload,
                downloadAvailable = downloadAvailable,
                onWatchDownload = { target ->
                    downloadScope.launch {
                        val id = container.repository.playableDownloadId(target)
                        if (id != null) playbackNavigation.openDownload(id) else navController.navigate(Routes.DOWNLOADS)
                    }
                },
                onPlay = { target, _ ->
                    val expanding = activePlayback?.let { it.contentId == target && it.playWhenReady && !it.ended } == true
                    val replay = !expanding && state.target?.let { it.slug == target && it.action == WatchAction.Replay } == true
                    playbackNavigation.playInline(entry.id, page, episode = target, resumePaused = true, replay = replay)
                    playbackNavigation.fullscreen()
                },
                onInlinePlay = {
                    playbackNavigation.playInline(entry.id, page, episode = it, resumePaused = true,
                        replay = state.target?.action == WatchAction.Replay)
                },
                onExpandPlayer = playbackNavigation::fullscreen,
                onSelectSource = { index ->
                    val target = activePlayback?.detail?.slug ?: state.detail?.slug
                    playbackNavigation.playInline(entry.id, page, episode = target, sourceIndex = index)
                },
                onMovieClick = { navController.navigateDetail(it.slug) },
                onOpenEpisode = { playbackNavigation.playInline(entry.id, page, episode = it, resumePaused = true) },
                onToggleFavorite = vm::toggleFavorite,
                onRetry = { vm.load(forceRefresh = true) },
                onRemoveHistory = {
                    sessions.active.value?.player?.saveProgress(force = true)
                    vm.removeFromHistory()
                },
                inlinePlayer = inlinePlayer,
                onDownload = { detail, target -> downloadDetail = detail; downloadTarget = target },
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

    }
    AnimatedVisibility(
        visible = splashVisible,
        exit = fadeOut(animationSpec = tween(Motion.MediumMs)) +
            scaleOut(targetScale = 0.96f, animationSpec = tween(Motion.MediumMs)),
    ) {
        SplashScreen { splashVisible = false }
    }
    }
}

@Composable
internal fun MainNavigation(currentRoute: String?, onSelect: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    // Floating frosted-glass pill dock; content scrolls beneath its margin.
    Box(
        Modifier.fillMaxWidth()
            .windowInsetsPadding(NavigationBarDefaults.windowInsets)
            .padding(horizontal = Space.gutter, vertical = Space.sm),
    ) {
        Surface(
            color = colors.surfaceContainer.copy(alpha = 0.92f),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 2.dp,
            shadowElevation = 12.dp,
            border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = Space.xs, vertical = Space.xs).selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                navigationItems.forEach { item ->
                    val selected = currentRoute == item.route
                    val interactions = remember { MutableInteractionSource() }
                    val pillWidth by animateDpAsState(
                        targetValue = if (selected) 52.dp else 24.dp,
                        animationSpec = Motion.indicatorSpring(),
                        label = "Nav pill width",
                    )
                    val pillColor by animateColorAsState(
                        targetValue = if (selected) CinemaTealDeep else Color.Transparent,
                        animationSpec = Motion.contentTween(Motion.FastMs),
                        label = "Nav pill color",
                    )
                    val iconTint by animateColorAsState(
                        targetValue = if (selected) CinemaText else TextSecondary,
                        animationSpec = Motion.contentTween(Motion.FastMs),
                        label = "Nav icon tint",
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.08f else 1f,
                        animationSpec = Motion.indicatorSpring(),
                        label = "Nav icon scale",
                    )
                    val labelColor by animateColorAsState(
                        targetValue = if (selected) colors.primary else TextSecondary,
                        animationSpec = Motion.contentTween(Motion.FastMs),
                        label = "Nav label color",
                    )
                    Column(
                        Modifier.weight(1f).heightIn(min = 60.dp)
                            .pressScale(interactions, targetScale = 0.94f)
                            .clip(MaterialTheme.shapes.medium)
                            .selectable(
                                selected = selected,
                                interactionSource = interactions,
                                indication = ripple(bounded = true),
                                role = Role.Tab,
                                onClick = { onSelect(item.route) },
                            )
                            .padding(vertical = Space.xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.xs, Alignment.CenterVertically),
                    ) {
                        Box(
                            Modifier.size(width = pillWidth, height = 28.dp)
                                .background(pillColor, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (selected) item.active else item.icon,
                                contentDescription = null,
                                modifier = Modifier.size(Space.icon).graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                },
                                tint = iconTint,
                            )
                        }
                        Text(
                            stringResource(item.label),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = labelColor,
                        )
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
    if (navController.currentDestination?.route == route) return
    navController.navigate(route) {
        popUpTo(navController.graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun NavHostController.navigateDetail(slug: String) {
    navigate(Routes.detail(slug))
}

internal fun NavHostController.navigateContinue(progress: WatchProgressEntity) = navigate(Routes.detail(progress.titleSlug, resume = true))

@Composable
internal fun PlayOnDetailEntry(
    isCurrent: Boolean,
    resumeRequested: Boolean,
    state: StateFlow<DetailUiState>,
    allowAutoPlay: () -> Boolean,
    onPlay: (String, Boolean) -> Unit,
) {
    var handled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(isCurrent, resumeRequested, state) {
        if (!isCurrent || handled || (!resumeRequested && !allowAutoPlay())) return@LaunchedEffect
        val ready = state.first { !it.loading && !it.loadingProgress }
        handled = true
        val target = ready.target ?: return@LaunchedEffect
        val slug = target.slug ?: return@LaunchedEffect
        // `target` already resolves to the last watched episode (or the
        // first/current episode for a fresh title), which is the same
        // slug the play buttons use, so opening the detail and pressing
        // play land on the same episode. A completed episode is only
        // replayed when the user explicitly asked to resume it; a casual
        // detail open must not restart it on its own.
        val play = if (resumeRequested) {
            target.action == WatchAction.Resume || target.action == WatchAction.Replay
        } else {
            allowAutoPlay() && (target.action == WatchAction.Start || target.action == WatchAction.Resume)
        }
        if (ready.error == null && play) onPlay(slug, target.action == WatchAction.Replay)
    }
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
