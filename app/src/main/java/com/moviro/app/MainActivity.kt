package com.moviro.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.moviro.app.data.download.DownloadNavigation
import com.moviro.app.ui.AppRoot
import com.moviro.app.ui.components.LocalImageCacheRevision
import com.moviro.app.ui.player.DeviceVolumeKeyHost
import com.moviro.app.ui.player.isDeviceVolumeKey
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.theme.LocalMotionEnabled
import com.moviro.app.ui.theme.MoviRoTheme
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

class MainActivity : AppCompatActivity(), DeviceVolumeKeyHost {
    private val deviceVolumeKeyListeners = linkedSetOf<() -> Unit>()
    private val downloadDetailRequests = Channel<String>(Channel.BUFFERED)
    private val downloadDetailFlow = downloadDetailRequests.receiveAsFlow()

    override fun addDeviceVolumeKeyListener(listener: () -> Unit) {
        deviceVolumeKeyListeners += listener
    }

    override fun removeDeviceVolumeKeyListener(listener: () -> Unit) {
        deviceVolumeKeyListeners -= listener
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && isDeviceVolumeKey(event.keyCode)) {
            deviceVolumeKeyListeners.toList().forEach { it() }
        }
        // The system still owns the key, changes the media stream, and emits the Media3 callback.
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        com.lagradost.cloudstream3.CommonActivity.setActivityInstance(this)
    }
    override fun onStop() {
        if (com.lagradost.cloudstream3.CommonActivity.activity === this) com.lagradost.cloudstream3.CommonActivity.setActivityInstance(null)
        super.onStop()
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        queueDownloadDetails(intent)
    }

    private fun queueDownloadDetails(intent: Intent?) {
        DownloadNavigation.detailsId(intent)?.let { downloadDetailRequests.trySend(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        queueDownloadDetails(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            val container = (application as MovieApp).container
            val appearance = container.appearance
            val theme by appearance.theme.collectAsStateWithLifecycle()
            val language by appearance.language.collectAsStateWithLifecycle()
            val animationsEnabled by appearance.animationsEnabled.collectAsStateWithLifecycle()
            val imageCacheRevision by container.repository.imageCacheRevision.collectAsStateWithLifecycle()
            AppLocale(language) {
                MoviRoTheme(theme) {
                    CompositionLocalProvider(
                        LocalImageCacheRevision provides imageCacheRevision,
                        LocalMotionEnabled provides animationsEnabled,
                    ) { AppRoot(downloadDetailFlow) }
                }
            }
        }
    }
}
