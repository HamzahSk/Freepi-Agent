@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.player

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.moviro.app.MainActivity
import com.moviro.app.MovieApp
import com.moviro.app.R
import com.moviro.app.data.localizedContext

class BackgroundPlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var activePlayer: Player? = null
    private val binder = LocalBinder()

    internal inner class LocalBinder : Binder() {
        fun attach(player: Player, onStop: () -> Unit): Boolean {
            if (activePlayer === player) return true
            if (!player.isPlaying) return false
            closeSession()
            val onPlayerThread = Handler(player.applicationLooper)
            val stop = { onPlayerThread.post { if (activePlayer === player) onStop() }; Unit }
            val stopCommand = SessionCommand(STOP_PLAYBACK, Bundle.EMPTY)
            val controlledPlayer = object : ForwardingPlayer(player) {
                override fun stop() = stop.invoke()
            }
            val appearance = (application as MovieApp).container.appearance
            val stopButton = CommandButton.Builder(CommandButton.ICON_STOP)
                .setDisplayName(localizedContext(appearance.language.value).getString(R.string.settings_stop_playback))
                .setSessionCommand(stopCommand)
                .setSlots(CommandButton.SLOT_FORWARD, CommandButton.SLOT_OVERFLOW)
                .build()
            val activity = PendingIntent.getActivity(
                this@BackgroundPlaybackService, 0,
                Intent(this@BackgroundPlaybackService, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val mediaSession = MediaSession.Builder(this@BackgroundPlaybackService, controlledPlayer)
                .setSessionActivity(activity)
                .setMediaButtonPreferences(listOf(stopButton))
                .setCallback(object : MediaSession.Callback {
                    override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                        if (controller.packageName != packageName && !controller.isTrusted) return MediaSession.ConnectionResult.reject()
                        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                            .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(stopCommand).build())
                            .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                                .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                                .remove(Player.COMMAND_SET_MEDIA_ITEM)
                                .remove(Player.COMMAND_PREPARE)
                                .build())
                            .build()
                    }

                    override fun onCustomCommand(
                        session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
                    ): ListenableFuture<SessionResult> {
                        if (customCommand != stopCommand) return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
                        stop()
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                })
                .build()
            activePlayer = player
            session = mediaSession
            addSession(mediaSession)
            return true
        }

        fun isOngoing(player: Player): Boolean = activePlayer === player && isPlaybackOngoing()

        fun detach(player: Player) {
            if (activePlayer === player) {
                closeSession()
                stopSelf()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = if (intent?.action == BIND_PLAYER) binder else super.onBind(intent)

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (session == null) stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun closeSession() {
        activePlayer = null
        session?.release()
        session = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        closeSession()
        super.onDestroy()
    }

    internal companion object {
        const val BIND_PLAYER = "com.moviro.app.action.BIND_PLAYER"
        private const val STOP_PLAYBACK = "com.moviro.app.action.STOP_PLAYBACK"
    }
}

internal class BackgroundPlaybackConnection(
    private val context: Context,
    private val player: ExoPlayer,
    private val onStop: () -> Unit,
) : ServiceConnection {
    private var binding = false
    private var service: BackgroundPlaybackService.LocalBinder? = null
    val ongoing: Boolean get() = service?.isOngoing(player) == true

    fun connect() {
        if (binding || !player.isPlaying) return
        val intent = Intent(context, BackgroundPlaybackService::class.java).setAction(BackgroundPlaybackService.BIND_PLAYER)
        binding = context.bindService(intent, this, Context.BIND_AUTO_CREATE)
        if (!binding) context.unbindService(this)
    }

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        if (!binding) return
        service = binder as BackgroundPlaybackService.LocalBinder
        if (service?.attach(player, onStop) != true) release()
    }

    override fun onServiceDisconnected(name: ComponentName) { release() }
    override fun onBindingDied(name: ComponentName) { release() }
    override fun onNullBinding(name: ComponentName) { release() }

    fun release() {
        service?.detach(player)
        service = null
        if (binding) context.unbindService(this)
        binding = false
    }
}
