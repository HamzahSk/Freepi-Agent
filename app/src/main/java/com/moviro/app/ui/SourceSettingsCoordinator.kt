package com.moviro.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.moviro.app.core.userMessage
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.SourceSettingsRequest
import com.moviro.app.data.remote.SourceException
import com.moviro.app.ui.util.findActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun rememberSourceSettingsCoordinator(repository: MovieRepository): SourceSettingsCoordinator? {
    val activity = LocalContext.current.findActivity() as? ComponentActivity ?: return null
    val scope = rememberCoroutineScope()
    val coordinator = remember(activity, repository, scope) { SourceSettingsCoordinator(activity, repository, scope) }
    DisposableEffect(coordinator) {
        val decor = activity.window.decorView
        val observer = decor.viewTreeObserver
        val focus = android.view.ViewTreeObserver.OnWindowFocusChangeListener { coordinator.hostChanged() }
        val lifecycle = LifecycleEventObserver { _, _ -> coordinator.hostChanged() }
        observer.addOnWindowFocusChangeListener(focus)
        activity.lifecycle.addObserver(lifecycle)
        onDispose {
            if (observer.isAlive) observer.removeOnWindowFocusChangeListener(focus)
            else decor.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
            activity.lifecycle.removeObserver(lifecycle)
        }
    }
    return coordinator
}

internal class SourceSettingsCoordinator(
    private val activity: ComponentActivity,
    private val repository: MovieRepository,
    private val scope: CoroutineScope,
) {
    private var launching by mutableStateOf(false)
    private var session by mutableStateOf<SourceSettingsRequest?>(null)
    private var hostWasAway = false
    val busy: Boolean get() = launching || session != null

    private fun hostReady(): Boolean = !activity.isDestroyed && !activity.isFinishing &&
        activity.lifecycle.currentState == Lifecycle.State.RESUMED && activity.hasWindowFocus()

    fun open(request: SourceSettingsRequest, routeReady: () -> Boolean, onError: (Int?) -> Unit) {
        if (busy || !hostReady() || !routeReady()) return
        launching = true
        onError(null)
        scope.launch {
            var invoked = false
            try {
                invoked = repository.openSourceSettings(request, activity) {
                    if (!hostReady() || !routeReady()) return@openSourceSettings false
                    hostWasAway = false
                    session = request
                    true
                }
            } catch (error: SourceException) {
                invoked = !hostReady()
                if (routeReady()) onError(error.userMessage())
            } finally {
                if (!invoked) session = null
                launching = false
                hostChanged()
            }
        }
    }

    fun hostChanged() {
        val request = session ?: return
        if (!hostReady()) {
            hostWasAway = true
        } else if (hostWasAway && !launching) {
            session = null
            repository.refreshAfterSourceSettings(request)
        }
    }

    fun acknowledgeManualRefresh() {
        if (!launching && hostReady()) session = null
    }
}
