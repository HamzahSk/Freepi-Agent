package com.moviro.app.ui

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.DiagnosticScreen
import com.moviro.app.ui.components.PlaybackLifecycle
import com.moviro.app.ui.components.VideoSurface
import com.moviro.app.ui.components.LocalVideoOutputEnabled
import com.moviro.app.ui.player.MiniPlayerPopup
import com.moviro.app.ui.player.PlaybackPage
import com.moviro.app.ui.player.PlaybackPresentation
import com.moviro.app.ui.screens.OfflineScreen
import com.moviro.app.ui.screens.PlayerScreen
import com.moviro.app.ui.theme.Background
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.rememberMotionEnabled
import com.moviro.app.ui.util.findActivity
import com.moviro.app.ui.viewmodel.ActivePlayback
import com.moviro.app.ui.viewmodel.PlaybackSessionViewModel
import com.moviro.app.ui.viewmodel.PlayerViewModel

private val LocalPresentedPlayback = staticCompositionLocalOf<ActivePlayback?> { null }

@Composable
internal fun inlinePlayer(destinationId: String): PlayerViewModel? = LocalPresentedPlayback.current
    ?.takeIf { it.presentation == PlaybackPresentation.Inline(destinationId) }?.player

internal class PlaybackNavigation(
    private val nav: NavHostController,
    private val sessions: PlaybackSessionViewModel,
) {
    fun playInline(
        destinationId: String,
        page: PlaybackPage,
        episode: String? = null,
        sourceIndex: Int? = null,
        resumePaused: Boolean = false,
        replay: Boolean = false,
    ) {
        if (nav.currentBackStackEntry?.id != destinationId) return
        val player = sessions.play(page, PlaybackPresentation.Inline(destinationId), episode, sourceIndex)
        val state = player.state.value
        if (replay) {
            player.replayFromBeginning()
        } else if (resumePaused && state.resolved != null && state.error == null && (state.ended || !state.playWhenReady)) {
            player.togglePlay()
        }
    }

    fun openDownload(id: String) {
        sessions.play(PlaybackPage.Download(id), PlaybackPresentation.Mini)
        fullscreen()
    }

    fun fullscreen() {
        if (sessions.active.value == null || nav.currentDestination?.route == Routes.PLAYER) return
        sessions.showFullscreen()
        nav.navigate(Routes.PLAYER) { launchSingleTop = true }
    }

    fun minimize() {
        if (nav.currentDestination?.route != Routes.PLAYER) return
        sessions.minimize()
        nav.popBackStack()
    }

    fun showDetails() {
        val page = sessions.active.value?.returnPage ?: return
        val (pattern, argument, value) = when (page) {
            is PlaybackPage.Detail -> Triple(Routes.DETAIL, "slug", page.slug)
            is PlaybackPage.Download -> Triple(Routes.OFFLINE, "id", page.id)
        }
        val current = nav.currentBackStackEntry
        if (current?.destination?.route != pattern || current.arguments?.getString(argument) != value) {
            val route = if (page is PlaybackPage.Detail) Routes.detail(value) else pattern.replace("{$argument}", Uri.encode(value))
            if (!nav.popBackStack(route, inclusive = false)) nav.navigate(route)
        }
        nav.currentBackStackEntry?.let { sessions.showInline(it.id) }
    }
}

@Composable
internal fun PlaybackHost(
    navController: NavHostController,
    sessions: PlaybackSessionViewModel,
    backgroundPlayback: Boolean,
    hasBottomBar: (String?) -> Boolean,
    tabIndex: (String?) -> Int = { -1 },
    bottomBar: @Composable (String?) -> Unit,
    destinations: NavGraphBuilder.(PlaybackNavigation) -> Unit,
) {
    val navigation = remember(navController, sessions) { PlaybackNavigation(navController, sessions) }
    val destination by navController.currentBackStackEntryAsState()
    val active by sessions.active.collectAsState()
    val route = destination?.destination?.route
    val fullscreen = route == Routes.PLAYER
    val presented = active?.let { session ->
        destination?.let { session.copy(presentation = session.presentation.atDestination(it.id, fullscreen)) }
    }
    val barVisible = hasBottomBar(route)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val inPip = rememberInPip()
    val popupPosition = rememberSaveable(
        stateSaver = listSaver(save = { listOf(it.x, it.y) }, restore = { Offset(it[0], it[1]) }),
    ) { mutableStateOf(Offset(1f, 1f)) }

    active?.let { PlaybackLifecycle(it.player, backgroundPlayback, onPipClosed = sessions::close) }
    DisposableEffect(navController, sessions) {
        val listener = NavController.OnDestinationChangedListener { controller, target, _ ->
            DiagnosticLog.screen = when (target.route) {
                Routes.HOME -> DiagnosticScreen.HOME
                Routes.BROWSE -> DiagnosticScreen.BROWSE
                Routes.DETAIL -> DiagnosticScreen.DETAIL
                Routes.EXTENSIONS -> DiagnosticScreen.EXTENSIONS
                Routes.FAVORITE -> DiagnosticScreen.LIBRARY
                Routes.DOWNLOADS -> DiagnosticScreen.DOWNLOADS
                Routes.SEARCH -> DiagnosticScreen.SEARCH
                Routes.PLAYER -> DiagnosticScreen.PLAYER
                Routes.OFFLINE -> DiagnosticScreen.OFFLINE
                Routes.SETTINGS, Routes.APPEARANCE, Routes.PLAYBACK_SETTINGS,
                Routes.STORAGE_SETTINGS, Routes.NETWORK_SETTINGS, Routes.ABOUT -> DiagnosticScreen.SETTINGS
                else -> null
            }
            controller.currentBackStackEntry?.let { sessions.destinationChanged(it.id, target.route == Routes.PLAYER) }
        }
        navController.addOnDestinationChangedListener(listener)
        onDispose {
            navController.removeOnDestinationChangedListener(listener)
            DiagnosticLog.screen = null
        }
    }
    LaunchedEffect(fullscreen, active == null, inPip) {
        if (fullscreen && active == null && !inPip && navController.currentDestination?.route == Routes.PLAYER) {
            navController.popBackStack()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Background,
        contentWindowInsets = if (fullscreen || inPip) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        bottomBar = { if (barVisible && !inPip) bottomBar(route) },
    ) { innerPadding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val motionEnabled = rememberMotionEnabled()
            CompositionLocalProvider(
                LocalPresentedPlayback provides presented,
                LocalVideoOutputEnabled provides (!inPip || fullscreen),
            ) {
                NavHost(
                    navController = navController,
                    startDestination = Routes.HOME,
                    enterTransition = {
                        val fromRoute = initialState.destination.route
                        val toRoute = targetState.destination.route
                        val isTabSwitch = hasBottomBar(fromRoute) && hasBottomBar(toRoute)
                        when {
                            !motionEnabled || toRoute == Routes.PLAYER -> EnterTransition.None
                            isTabSwitch -> {
                                val forward = tabIndex(toRoute) >= tabIndex(fromRoute)
                                fadeIn(Motion.contentTween(Motion.FastMs)) +
                                    slideInHorizontally(Motion.contentTween(Motion.FastMs)) { if (forward) it / 16 else -it / 16 }
                            }
                            else -> fadeIn(Motion.contentTween(Motion.MediumMs)) + slideInHorizontally(Motion.contentTween(Motion.MediumMs)) { it / 12 }
                        }
                    },
                    exitTransition = {
                        val fromRoute = initialState.destination.route
                        val toRoute = targetState.destination.route
                        val isTabSwitch = hasBottomBar(fromRoute) && hasBottomBar(toRoute)
                        when {
                            !motionEnabled || toRoute == Routes.PLAYER -> ExitTransition.None
                            isTabSwitch -> {
                                val forward = tabIndex(toRoute) >= tabIndex(fromRoute)
                                fadeOut(Motion.contentTween(Motion.FastMs)) +
                                    slideOutHorizontally(Motion.contentTween(Motion.FastMs)) { if (forward) -it / 16 else it / 16 }
                            }
                            else -> fadeOut(Motion.contentTween(Motion.FastMs))
                        }
                    },
                    popEnterTransition = {
                        val fromRoute = initialState.destination.route
                        val toRoute = targetState.destination.route
                        val isTabSwitch = hasBottomBar(fromRoute) && hasBottomBar(toRoute)
                        when {
                            !motionEnabled || fromRoute == Routes.PLAYER -> EnterTransition.None
                            isTabSwitch -> {
                                val forward = tabIndex(toRoute) >= tabIndex(fromRoute)
                                fadeIn(Motion.contentTween(Motion.FastMs)) +
                                    slideInHorizontally(Motion.contentTween(Motion.FastMs)) { if (forward) it / 16 else -it / 16 }
                            }
                            else -> fadeIn(Motion.contentTween(Motion.MediumMs))
                        }
                    },
                    popExitTransition = {
                        val fromRoute = initialState.destination.route
                        val toRoute = targetState.destination.route
                        val isTabSwitch = hasBottomBar(fromRoute) && hasBottomBar(toRoute)
                        when {
                            !motionEnabled || fromRoute == Routes.PLAYER -> ExitTransition.None
                            isTabSwitch -> {
                                val forward = tabIndex(toRoute) >= tabIndex(fromRoute)
                                fadeOut(Motion.contentTween(Motion.FastMs)) +
                                    slideOutHorizontally(Motion.contentTween(Motion.FastMs)) { if (forward) -it / 16 else it / 16 }
                            }
                            else -> fadeOut(Motion.contentTween(Motion.FastMs)) + slideOutHorizontally(Motion.contentTween(Motion.FastMs)) { it / 12 }
                        }
                    },
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (inPip && !fullscreen) 0f else 1f }.then(
                        if (fullscreen) Modifier else Modifier.padding(innerPadding).consumeWindowInsets(innerPadding),
                    ),
                ) {
                    destinations(navigation)
                    composable(
                        Routes.PLAYER,
                        enterTransition = { EnterTransition.None },
                        exitTransition = { ExitTransition.None },
                    ) { entry ->
                        val player = LocalPresentedPlayback.current
                            ?.takeIf { entry.id == destination?.id && it.presentation is PlaybackPresentation.Fullscreen }?.player
                        if (player != null) key(player) {
                            PlayerScreen(player, onBack = { navController.popBackStack() }, onMinimize = navigation::minimize)
                        }
                    }
                    composable(Routes.OFFLINE, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                        val page = PlaybackPage.Download(entry.arguments?.getString("id").orEmpty())
                        val player = inlinePlayer(entry.id)
                        OfflineScreen(
                            player,
                            onBack = { navController.popBackStack() },
                            onPlay = { navigation.playInline(entry.id, page, resumePaused = true) },
                            onFullscreen = {
                                if (player == null) navigation.playInline(entry.id, page)
                                navigation.fullscreen()
                            },
                        )
                    }
                }
            }
            if (inPip && !fullscreen && active != null) {
                Box(Modifier.fillMaxSize()) {
                    VideoSurface(active!!.player, Modifier.fillMaxSize())
                }
            }
            if (presented?.presentation == PlaybackPresentation.Mini && lifecycle.isAtLeast(Lifecycle.State.STARTED) && !inPip) {
                key(presented.player) {
                    MiniPlayerPopup(
                        presented.player,
                        windowSize = IntSize(constraints.maxWidth, constraints.maxHeight),
                        bottomBarHeight = if (barVisible) innerPadding.calculateBottomPadding() else 0.dp,
                        position = popupPosition,
                        onDetails = navigation::showDetails,
                        onFullscreen = navigation::fullscreen,
                        onClose = sessions::close,
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberInPip(): Boolean {
    val activity = LocalContext.current.findActivity() as? ComponentActivity
    var inPip by remember(activity) { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        activity?.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity?.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return inPip
}
