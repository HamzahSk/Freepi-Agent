@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.FilteringMediaSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.userMessage
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.PlaybackSettings
import com.moviro.app.data.PlaybackPreferences
import com.moviro.app.data.download.OfflinePlayback
import com.moviro.app.data.local.WatchKey
import com.moviro.app.data.local.canResume
import com.moviro.app.data.local.watchKeyFromDetail
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.SourcedStreamCandidate
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.remote.AdultExtensionBlockedException
import com.moviro.app.data.remote.PlayerMetadata
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.StreamFailure
import com.moviro.app.data.remote.SubtitleOperationException
import com.moviro.app.data.remote.error
import com.moviro.app.data.remote.hasDnsProviderFailure
import com.moviro.app.data.scrape.MAX_STREAM_PROBES
import com.moviro.app.data.scrape.preferredStreamFailure
import com.moviro.app.data.subtitle.DownloadedSubtitle
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import com.moviro.app.data.subtitle.SubtitleSearchHit
import com.moviro.app.ui.player.ManualSubtitle
import com.moviro.app.ui.player.ONLINE_SUBTITLE_TRACK_ID
import com.moviro.app.ui.player.SOURCE_SUBTITLE_TRACK_PREFIX
import com.moviro.app.ui.player.mediaClient
import com.moviro.app.ui.player.mediaSource
import com.moviro.app.ui.player.selectTextTrack
import com.moviro.app.ui.player.subtitleTrackId
import com.moviro.app.ui.player.validateForPlayback
import com.moviro.app.ui.player.playbackDataSourceFactory
import com.moviro.app.ui.player.playbackMediaItem
import com.moviro.app.ui.player.playbackMessage
import com.moviro.app.ui.player.BackgroundPlaybackConnection
import com.moviro.app.ui.player.PlaybackAttempts
import com.moviro.app.ui.player.PlaybackVolumeController
import com.moviro.app.ui.player.QualityTarget
import com.moviro.app.ui.player.StreamAttempt
import com.moviro.app.ui.player.episodeNeighbors
import com.moviro.app.ui.components.VideoOutput
import com.moviro.app.ui.player.attempt
import com.moviro.app.ui.player.awaitPlaybackStartupTimeout
import com.moviro.app.ui.player.preferredEntry
import com.moviro.app.ui.player.preferredTracks
import com.moviro.app.ui.player.qualityTargets
import com.moviro.app.ui.player.retrieveVideoHeights
import com.moviro.app.ui.player.selectedVideoQuality
import com.moviro.app.ui.player.serverEntries
import com.moviro.app.ui.player.streamResolutionMessage
import com.moviro.app.ui.player.streamServers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call

enum class SubtitleOrigin { MEDIA, SOURCE, ONLINE }

data class SubtitleOption(val id: String, val label: String?, val trackNumber: Int = 1, val origin: SubtitleOrigin = SubtitleOrigin.MEDIA) {
    val online: Boolean get() = origin == SubtitleOrigin.ONLINE
}

data class PlayerUiState(
    val title: String = "",
    val resizeMode: com.moviro.app.ui.player.VideoResizeMode = com.moviro.app.ui.player.VideoResizeMode.Fit,
    val started: Boolean = false,
    val loadingDetail: Boolean = true,
    val detail: MovieDetail? = null,
    val sourceIndex: Int = 0,
    val resolving: Boolean = false,
    val resolved: ResolvedStream? = null,
    @field:androidx.annotation.StringRes val error: Int? = null,
    val buffering: Boolean = true,
    val isPlaying: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1f,
    val seekIncrementSeconds: Int = 15,
    val volume: Float = 1f,
    val deviceVolumeRevision: Long = 0L,
    val servers: List<String> = emptyList(),
    val findingServers: Boolean = false,
    val activeServer: String? = null,
    val switchedServer: String? = null,
    val qualities: List<Int?> = emptyList(),
    val findingQualities: Boolean = false,
    val automaticQuality: Boolean = false,
    val selectedQualityHeight: Int? = null,
    val subtitleOptions: List<SubtitleOption> = emptyList(),
    val selectedSubtitleId: String? = null,
    @field:androidx.annotation.StringRes val subtitleNotice: Int? = null,
    @field:androidx.annotation.StringRes val audioWarning: Int? = null,
    val audioOptions: List<SubtitleOption> = emptyList(),
    val selectedAudioId: String? = null,
    val controlsVisible: Boolean = true,
    val offline: Boolean = false,
    val contentId: String = "",
    val offlineKey: WatchKey? = null,
    val playWhenReady: Boolean = false,
    val autoPlayNext: Boolean = true,
    @field:androidx.annotation.StringRes val progressError: Int? = null,
)

class PlayerViewModel(
    context: Context,
    private val repository: MovieRepository,
    private val okHttpClient: Call.Factory,
    private val appScope: CoroutineScope,
    private val slug: String,
    initialSourceIndex: Int,
    private val autoPlay: Boolean = true,
    private val onAutoPlayNextChange: ((Boolean) -> Unit)? = null,
    private val offline: Boolean = false,
    private val playbackSettings: () -> PlaybackSettings = { PlaybackSettings() },
    val subtitlePreferences: PlaybackPreferences? = null,
    private val onSessionStop: (() -> Unit)? = null,
) : ViewModel() {

    private val appContext = context.applicationContext
    private val initialDefaults = playbackSettings()

    val player: ExoPlayer = ExoPlayer.Builder(appContext, androidx.media3.exoplayer.DefaultRenderersFactory(appContext)
        .setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
        .setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setDeviceVolumeControlEnabled(true)
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(initialDefaults.seekIncrementSeconds * 1000L)
        .setSeekForwardIncrementMs(initialDefaults.seekIncrementSeconds * 1000L)
        .setWakeMode(if (initialDefaults.backgroundPlayback) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NONE)
        .build()

    private val volumeController = PlaybackVolumeController(appContext, player)
    val playbackVolume: Float get() = volumeController.volume

    internal val videoOutput = VideoOutput(player)
    private val backgroundSession = BackgroundPlaybackConnection(appContext, player, ::stopFromSession)
    private val playbackVisible = MutableStateFlow(true)
    private var resumeOnStart = false
    private var streamDefaults = PlaybackSettings()
    private var manualQuality = false
    private var manualVideoHeight: Int? = null
    private var manualAudio = false
    private var manualSubtitle: ManualSubtitle? = null
    private var onlineSubtitle: DownloadedSubtitle? = null
    private data class SubtitleAttachment(val previous: DownloadedSubtitle?, val choice: ManualSubtitle?, val save: Boolean)
    private var subtitleAttachment: SubtitleAttachment? = null
    private var subtitleSaveJob: Job? = null
    private var offlinePlayback: OfflinePlayback? = null
    private var playbackSources: ((String) -> List<MediaSource>)? = null
    private val desiredHeight get() = if (manualQuality) manualVideoHeight else streamDefaults.videoHeight

    private val _state = MutableStateFlow(
        PlayerUiState(
            sourceIndex = initialSourceIndex,
            offline = offline,
            contentId = slug,
            speed = initialDefaults.defaultSpeed,
            resizeMode = initialDefaults.defaultResizeMode.toVideoResizeMode(),
            seekIncrementSeconds = initialDefaults.seekIncrementSeconds,
            volume = playbackVolume,
            autoPlayNext = initialDefaults.autoPlayNext,
        ),
    )
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var currentSlug = slug
    private data class StreamDiscovery(
        val pending: Set<StreamSource> = emptySet(),
        val entries: List<SourcedStreamCandidate> = emptyList(),
        val failures: Map<StreamSource, SourceException> = emptyMap(),
    )
    private data class StreamRequest(
        val source: StreamSource,
        val server: String? = null,
        val entry: SourcedStreamCandidate? = null,
    )
    private val discovery = MutableStateFlow(StreamDiscovery())
    private var discoveryJob: Job? = null
    private var retryRequest: StreamRequest? = null
    private var attempts = PlaybackAttempts()
    private var currentAttempt: StreamAttempt? = null
    private var inspectedHeights = emptyMap<SourcedStreamCandidate, Set<Int>>()
    private var automaticSwitch = false
    private var lastPlaybackFailure: Int? = null
    private var resolveJob: Job? = null
    private var loadJob: Job? = null
    private var mediaSequence = 0L
    private var preparedMediaId: String? = null
    private var startupJob: Job? = null
    private val startupActive = MutableStateFlow(false)
    private var startupProgress = false
    private data class MediaStart(val positionMs: Long, val shouldPlay: Boolean)
    private var pendingStart: MediaStart? = null
    private var replayRequested = false
    private var playAfterPrepare = true
    private var stoppedForLifecycle = false

    private var history: PlaybackHistory? = null
    private val subtitleSearch = SubtitleSearchSession(
        viewModelScope, repository::searchSubtitles,
        { hit -> repository.downloadSubtitle(hit).also { it.validateForPlayback() } },
        ::attachSubtitle,
    )
    internal val onlineSubtitleSearch = subtitleSearch.state

    private fun hasCurrentMedia() = preparedMediaId?.let { it == player.currentMediaItem?.mediaId } == true

    private val loadListener = object : AnalyticsListener {
        override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) {
            if (startupJob == null || loadEventInfo.bytesLoaded <= 0 || eventTime.windowIndex !in 0 until eventTime.timeline.windowCount) return
            if (mediaLoadData.trackType == C.TRACK_TYPE_TEXT || mediaLoadData.dataType !in MEDIA_STARTUP_LOAD_TYPES) return
            if (eventTime.timeline.getWindow(eventTime.windowIndex, Timeline.Window()).mediaItem.mediaId == preparedMediaId) {
                startupProgress = true
            }
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!hasCurrentMedia() || player.playbackState != playbackState) return
            val buffering = playbackState == Player.STATE_BUFFERING
            _state.value = _state.value.copy(
                buffering = buffering,
                ended = playbackState == Player.STATE_ENDED,
            )
            if (playbackState == Player.STATE_READY) {
                startupJob?.cancel()
                startupJob = null
                subtitleAttachment?.let { pending ->
                    val available = player.currentTracks.groups.any { group ->
                        group.type == C.TRACK_TYPE_TEXT && (0 until group.length).any {
                            group.isTrackSupported(it) && group.getTrackFormat(it).subtitleTrackId() == ONLINE_SUBTITLE_TRACK_ID
                        }
                    }
                    if (!available) {
                        DiagnosticLog.record(DiagnosticArea.SUBTITLE, SubtitleOperationException("Online subtitle track was not available in Media3"))
                        if (restoreSubtitleSource()) return
                        _state.value = _state.value.copy(subtitleNotice = R.string.subtitle_load_failed)
                    }
                    subtitleAttachment = null
                    if (available && pending.save && manualSubtitle == ManualSubtitle.Online) saveOfflineSubtitle()
                }
                val current = _state.value
                val attempt = currentAttempt
                if (attempt != null && current.activeServer == null) {
                    val server = attempt.server ?: current.resolved?.provider
                    _state.value = current.copy(
                        sourceIndex = current.detail?.sources?.indexOf(attempt.source)?.takeIf { it >= 0 } ?: current.sourceIndex,
                        activeServer = server,
                        switchedServer = server.takeIf { automaticSwitch },
                    )
                }
                lastPlaybackFailure = null
                startPreparedMedia()
                updateTracks(player.currentTracks)
                _state.value = _state.value.copy(
                    durationMs = player.duration.takeIf { it > 0 } ?: _state.value.durationMs,
                    positionMs = player.currentPosition,
                )
            }
            if (playbackState == Player.STATE_ENDED) {
                saveProgress(force = true)
                backgroundSession.release()
                autoAdvanceEpisode()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!hasCurrentMedia() || player.isPlaying != isPlaying) return
            _state.value = _state.value.copy(isPlaying = isPlaying)
            if (isPlaying) {
                history?.playing()
                connectBackgroundSession()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            _state.value = _state.value.copy(playWhenReady = pendingStart?.shouldPlay ?: playWhenReady)
            if (pendingStart == null && hasCurrentMedia() && !stoppedForLifecycle && player.playerError == null) {
                playAfterPrepare = playWhenReady
            }
            if (!playWhenReady) saveProgress(force = true)
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!hasCurrentMedia() || player.playerError !== error) return
            if (restoreSubtitleSource()) {
                DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
                return
            }
            DiagnosticLog.record(DiagnosticArea.PLAYBACK, error)
            val httpStatus = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            handlePlaybackFailure(error.playbackMessage(httpStatus))
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (hasCurrentMedia() && player.currentTracks == tracks) {
                if (startupJob != null && tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO || it.type == C.TRACK_TYPE_AUDIO }) {
                    startupProgress = true
                }
                updateTracks(tracks)
            }
        }
    }

    init {
        volumeController.onDeviceVolumeChanged = { volume ->
            val current = _state.value
            _state.value = current.copy(
                volume = volume,
                deviceVolumeRevision = current.deviceVolumeRevision + 1,
            )
        }
        player.setPlaybackSpeed(initialDefaults.defaultSpeed)
        player.addListener(listener)
        player.addAnalyticsListener(loadListener)
        startPositionTicker()
        if (autoPlay) start()
    }

    private fun handlePlaybackFailure(@androidx.annotation.StringRes message: Int) {
        val failed = currentAttempt
        recordProgress(force = true, failedMedia = true)
        if (offline) {
            backgroundSession.release()
            _state.value = _state.value.copy(buffering = false, isPlaying = false, error = message)
        } else if (failed != null && message !in setOf(R.string.error_dns_init, R.string.error_dns_lookup, R.string.error_tls)) {
            lastPlaybackFailure = message
            attempts.failed(failed)
            resolveAndPlay(null, message)
        } else {
            clearForStreamSelection()
            _state.value = _state.value.copy(resolving = false, buffering = false, error = message)
        }
    }

    fun start() {
        if (_state.value.started) return
        val defaults = playbackSettings()
        streamDefaults = if (!offline) defaults else
            PlaybackSettings(subtitleMode = defaults.subtitleMode, subtitleLanguage = defaults.subtitleLanguage)
        _state.value = _state.value.copy(started = true)
        if (offline) loadOffline() else load(_state.value.sourceIndex)
    }

    private fun loadOffline() {
        subtitleSearch.close()
        rollbackSubtitleAttachment()
        backgroundSession.release()
        loadJob?.cancel()
        saveProgress(force = true)
        clearPreparedMedia()
        _state.value = _state.value.copy(loadingDetail = true, error = null, resolved = null)
        loadJob = viewModelScope.launch {
            try {
                val download = repository.prepareDownload(slug)
                val key = download.key
                if (history?.key != key) loadHistory(key)
                val saved = if (offlinePlayback == null) validatedSavedSubtitle(download) else null
                playbackVisible.first { it }
                offlinePlayback = download
                playbackSources = { listOf(download.createSource()) }
                if (saved != null) {
                    subtitleAttachment = SubtitleAttachment(null, manualSubtitle, save = false)
                    onlineSubtitle = saved
                }
                _state.value = _state.value.copy(title = key.title, contentId = key.id, offlineKey = key,
                    loadingDetail = false, error = null,
                    resolved = ResolvedStream("Offline", download.item.localConfiguration?.uri.toString(),
                        download.item.localConfiguration?.mimeType, emptyMap(), emptyList(), "Offline"))
                resetSourceTracks()
                prepareMedia(history?.checkpointMs ?: 0L, playAfterPrepare)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                DiagnosticLog.record(DiagnosticArea.PLAYBACK, error)
                _state.value = _state.value.copy(loadingDetail = false, buffering = false, resolved = null, error = R.string.download_missing)
            }
        }
    }

    private fun resetSourceTracks() {
        manualAudio = false
        // Overrides reference TrackGroups from the previous manifest, including external audio.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO).setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, selectTextTrack(Tracks.EMPTY, streamDefaults.subtitleMode, streamDefaults.subtitleLanguage, manualSubtitle).disabled)
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE).setMinVideoSize(0, 0).build()
    }

    fun cycleResizeMode() {
        _state.value = _state.value.copy(resizeMode = _state.value.resizeMode.next())
    }

    fun setPlaybackVolume(volume: Float) {
        val applied = volumeController.setVolume(volume)
        if (_state.value.volume != applied) {
            _state.value = _state.value.copy(volume = applied)
        }
    }

    fun notifyDeviceVolumeKeyPressed() {
        val current = _state.value
        _state.value = current.copy(deviceVolumeRevision = current.deviceVolumeRevision + 1)
    }

    private fun load(index: Int, episodeSlug: String = currentSlug, forceRefresh: Boolean = false) {
        subtitleSearch.close()
        loadJob?.cancel()
        resolveJob?.cancel()
        discoveryJob?.cancel()
        _state.value = _state.value.copy(loadingDetail = true, error = null)
        loadJob = viewModelScope.launch {
            try {
                val detail = repository.playableDetail(repository.detail(episodeSlug, forceRefresh))
                ensureActive()
                val key = watchKeyFromDetail(detail)
                if (history?.key != key) loadHistory(key)
                _state.value = _state.value.copy(
                    loadingDetail = false,
                    detail = detail, title = detail.title,
                    contentId = key.id,
                    durationMs = detail.durationMs ?: 0L,
                )
                if (detail.sources.isEmpty()) {
                    _state.value = _state.value.copy(
                        error = R.string.no_stream_providers,
                        buffering = false,
                    )
                } else {
                    val source = detail.sources[index.coerceIn(0, detail.sources.lastIndex)]
                    discoverStreams(detail, source)
                    resolveAndPlay(StreamRequest(source))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                DiagnosticLog.record(DiagnosticArea.PLAYBACK, error)
                _state.value = _state.value.copy(
                    loadingDetail = false,
                    buffering = false,
                    error = error.userMessage(),
                )
            }
        }
    }

    private fun discoverStreams(detail: MovieDetail, first: StreamSource) {
        discoveryJob?.cancel()
        val sources = (listOf(first) + detail.sources).distinct().take(MAX_STREAM_PROBES)
        discovery.value = StreamDiscovery(pending = sources.toSet())
        _state.value = _state.value.copy(servers = emptyList(), findingServers = true)
        discoveryJob = viewModelScope.launch {
            for (source in sources) {
                playbackVisible.first { it }
                val previous = discovery.value
                val found = try {
                    val entries = repository.playbackCandidates(detail, source)
                    previous.copy(entries = previous.entries + entries)
                } catch (failure: SourceException) {
                    previous.copy(failures = previous.failures + (source to failure))
                }
                ensureActive()
                val updated = found.copy(pending = found.pending - source)
                discovery.value = updated
                _state.value = _state.value.copy(servers = streamServers(updated.entries), findingServers = updated.pending.isNotEmpty())
                if (hasCurrentMedia()) refreshVideoQualities(player.currentTracks)
            }
        }
    }

    private suspend fun requestedAttempt(request: StreamRequest): StreamAttempt {
        request.entry?.let { return it.attempt() }
        val found = discovery.first { request.source !in it.pending }
        val entries = if (request.server == null) found.entries.filter { it.source == request.source }
            else serverEntries(found.entries, request.server)
        preferredEntry(entries, desiredHeight)?.let { return it.attempt() }
        found.failures[request.source]?.let { throw it }
        if (request.server != null) throw StreamFailure.NO_LINKS.error()
        return StreamAttempt(request.source)
    }

    private suspend fun nextAttempt(): StreamAttempt? {
        if (attempts.exhausted) return null
        val found = discovery.first { it.pending.isEmpty() || attempts.next(it.entries, desiredHeight, discovering = true) != null }
        return attempts.next(found.entries, desiredHeight, discovering = found.pending.isNotEmpty())
    }

    private fun clearForStreamSelection() {
        val start = pendingStart ?: MediaStart(
            if (history?.isPrepared == true) {
                if (player.playerError == null) player.currentPosition else _state.value.positionMs
            } else history?.checkpointMs ?: 0L,
            playAfterPrepare,
        )
        saveProgress(force = true)
        backgroundSession.release()
        subtitleSearch.close()
        rollbackSubtitleAttachment()
        playbackSources = null
        clearPreparedMedia()
        resetSourceTracks()
        pendingStart = start
        currentAttempt = null
        inspectedHeights = emptyMap()
        _state.value = _state.value.copy(
            resolved = null,
            positionMs = start.positionMs,
            playWhenReady = start.shouldPlay,
            isPlaying = false,
            ended = false,
            activeServer = null,
            switchedServer = null,
            selectedQualityHeight = null,
            automaticQuality = false,
            qualities = emptyList(),
            findingQualities = false,
            subtitleOptions = emptyList(),
            selectedSubtitleId = null,
            subtitleNotice = null,
            audioWarning = null, audioOptions = emptyList(), selectedAudioId = null,
        )
    }

    private fun resolveAndPlay(request: StreamRequest?, @androidx.annotation.StringRes playbackFailure: Int? = null) {
        val detail = _state.value.detail ?: return
        val previousServer = _state.value.activeServer ?: currentAttempt?.server
        if (request != null) {
            retryRequest = request
            attempts = PlaybackAttempts()
            lastPlaybackFailure = null
        }
        resolveJob?.cancel()
        clearForStreamSelection()
        _state.value = _state.value.copy(resolving = true, buffering = true, error = null)
        resolveJob = viewModelScope.launch {
            var reported = playbackFailure ?: R.string.player_stream_unavailable
            var automatic = request == null
            var attempt: StreamAttempt? = null
            var failedServer = previousServer
            var failures = emptyList<SourceException>()
            while (true) {
                try {
                    playbackVisible.first { it }
                    attempt = if (!automatic && request != null) requestedAttempt(request) else nextAttempt()
                    ensureActive()
                    if (attempt == null) break
                    attempts.started()
                    val source = attempt.sourceForResolution().copy(preferredVideoHeight = desiredHeight)
                    val resolved = repository.resolve(detail, source)
                    playbackVisible.first { it }
                    ensureActive()
                    currentAttempt = attempt
                    automaticSwitch = automatic && attempt.server != failedServer
                    _state.value = _state.value.copy(resolving = false, resolved = resolved)
                    prepare(resolved)
                    return@launch
                } catch (failure: Exception) {
                    if (failure is CancellationException) throw failure
                    ensureActive()
                    DiagnosticLog.record(DiagnosticArea.PLAYBACK, failure)
                    if (failure is SourceException) failures = failures + failure
                    val fatal = failure is AdultExtensionBlockedException || failure.hasDnsProviderFailure()
                    val preferred = if (!fatal && failures.size > 1) preferredStreamFailure(failures) else failure
                    reported = streamResolutionMessage(preferred, lastPlaybackFailure)
                    attempt?.let(attempts::failed)
                    if (failedServer == null) failedServer = attempt?.server
                    if (currentAttempt != null) clearForStreamSelection()
                    if (fatal) break
                    automatic = true
                }
            }
            ensureActive()
            _state.value = _state.value.copy(resolving = false, buffering = false, error = reported)
        }
    }

    private fun mediaSourceFactory(
        client: Call.Factory,
        headers: Map<String, String>,
        subtitleHeaders: Map<String, Map<String, String>> = emptyMap(),
    ) = DefaultMediaSourceFactory(playbackDataSourceFactory(appContext, client, headers, subtitleHeaders))

    private fun prepare(resolved: ResolvedStream) {
        val externalSubtitles = resolved.subtitles.distinctBy { it.url }
            .filterNot { it.url == resolved.url || PlayerMetadata.isManifestUrl(it.url) }
        val subtitles = externalSubtitles.mapIndexed { index, track ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
                .setId("$SOURCE_SUBTITLE_TRACK_PREFIX$index")
                .setMimeType(
                    when {
                        track.url.substringBefore('?').endsWith(".srt", true) -> MimeTypes.APPLICATION_SUBRIP
                        track.url.substringBefore('?').endsWith(".ttml", true) -> MimeTypes.APPLICATION_TTML
                        else -> MimeTypes.TEXT_VTT
                    }
                )
                .setLanguage(track.language ?: "und")
                .setLabel(track.label)
                .setSelectionFlags(if (index == 0) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
        val item = resolved.playbackMediaItem(_state.value.title, subtitles)
        // Everything of this stream (manifest, variants, segments, audio) travels
        // through the client that carries the extension's media interceptor.
        val client = mediaClient(okHttpClient, resolved.url)

        playbackSources = { mediaId ->
            val primary = mediaSourceFactory(client, resolved.headers, externalSubtitles.associate { it.url to it.headers })
                .createMediaSource(item.buildUpon().setMediaId(mediaId).build())
            val audio = resolved.audioTracks.map { track ->
                val audioItem = MediaItem.Builder().setUri(track.url).setMimeType(track.mimeType).build()
                FilteringMediaSource(mediaSourceFactory(client, track.headers).createMediaSource(audioItem), C.TRACK_TYPE_AUDIO)
            }
            listOf(primary) + audio
        }
        val start = pendingStart ?: MediaStart(history?.checkpointMs ?: 0L, playAfterPrepare)
        prepareMedia(start.positionMs, start.shouldPlay)
    }

    private fun clearPreparedMedia() {
        preparedMediaId = null
        startupJob?.cancel()
        startupJob = null
        pendingStart = null
        history?.preparing()
        player.pause()
        player.stop()
        player.clearMediaItems()
    }

    private fun prepareMedia(positionMs: Long, shouldPlay: Boolean) {
        val live = _state.value.resolved?.isLive == true
        val extra = onlineSubtitle?.takeUnless { live }
        if (extra != null && subtitleAttachment == null) {
            subtitleAttachment = SubtitleAttachment(null, manualSubtitle.takeUnless { it == ManualSubtitle.Online }, save = false)
        }
        val sources = checkNotNull(playbackSources).invoke((++mediaSequence).toString()) + listOfNotNull(extra?.mediaSource())
        val mediaSource = if (live && sources.size == 1) sources.single() else MergingMediaSource(*sources.toTypedArray())
        saveProgress(force = true)
        history?.preparing()
        playAfterPrepare = shouldPlay
        pendingStart = MediaStart(positionMs, shouldPlay)
        _state.value = _state.value.copy(
            buffering = true,
            positionMs = positionMs,
            playWhenReady = shouldPlay,
        )
        player.pause()
        preparedMediaId = mediaSource.mediaItem.mediaId
        player.setMediaSource(mediaSource)
        if (!offline) {
            startupJob?.cancel()
            startupProgress = false
            syncStartupActivity()
            val mediaId = preparedMediaId
            startupJob = viewModelScope.launch {
                awaitPlaybackStartupTimeout(startupActive, { startupProgress })
                if (preparedMediaId == mediaId && pendingStart != null && hasCurrentMedia()) {
                    handlePlaybackFailure(R.string.error_operation_timeout)
                }
            }
        }
        player.prepare()
    }

    private fun syncStartupActivity() {
        startupActive.value = playbackVisible.value && pendingStart?.shouldPlay == true
    }

    private fun startPreparedMedia() {
        val start = pendingStart ?: return
        pendingStart = null
        replayRequested = false
        val seekable = _state.value.resolved?.isLive != true && player.isCurrentMediaItemSeekable
        val position = if (seekable) resumeSeekPosition(start.positionMs, player.duration) else player.currentPosition
        if (seekable) history?.ready(position)
        else if (start.positionMs > 0) _state.value = _state.value.copy(progressError = R.string.progress_unavailable)
        if (seekable && position != player.currentPosition) player.seekTo(position)
        player.playWhenReady = start.shouldPlay && !stoppedForLifecycle
        _state.value = _state.value.copy(playWhenReady = player.playWhenReady)
    }

    private fun updateTracks(tracks: Tracks) {
        applyTrackPreferences(tracks)
        val texts = ArrayList<SubtitleOption>()
        val audio = ArrayList<SubtitleOption>()
        var selectedText: String? = null
        var selectedAudio: String? = null
        tracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type == C.TRACK_TYPE_TEXT || group.type == C.TRACK_TYPE_AUDIO) {
                for (i in 0 until group.length) if (group.isTrackSupported(i)) {
                    val format = group.getTrackFormat(i)
                    val trackId = format.subtitleTrackId()
                    val origin = when {
                        trackId == ONLINE_SUBTITLE_TRACK_ID -> SubtitleOrigin.ONLINE
                        trackId?.startsWith(SOURCE_SUBTITLE_TRACK_PREFIX) == true -> SubtitleOrigin.SOURCE
                        else -> SubtitleOrigin.MEDIA
                    }
                    val option = SubtitleOption("$groupIndex:$i", format.label ?: format.language, i + 1, origin)
                    if (group.type == C.TRACK_TYPE_TEXT) {
                        texts.add(option)
                        if (group.isTrackSelected(i)) selectedText = option.id
                    } else {
                        audio.add(option)
                        if (group.isTrackSelected(i)) selectedAudio = option.id
                    }
                }
            }
        }
        _state.value = _state.value.copy(
            subtitleOptions = texts,
            audioWarning = if (pendingStart == null && tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO } && audio.isEmpty())
                R.string.player_audio_warning else null,
            audioOptions = audio,
            selectedSubtitleId = selectedText,
            selectedAudioId = selectedAudio,
        )
        refreshVideoQualities(tracks)
    }

    private fun videoQualities(tracks: Tracks) = qualityTargets(
        discovery.value.entries, _state.value.activeServer, currentAttempt?.entry, tracks, streamDefaults.videoCodec.mimeType,
        inspectedHeights,
    )

    private fun refreshVideoQualities(tracks: Tracks) {
        if (pendingStart != null) return
        val options = videoQualities(tracks)
        val (automatic, height) = selectedVideoQuality(tracks, currentAttempt?.entry, desiredHeight)
        _state.value = _state.value.copy(
            qualities = options.keys.toList(),
            automaticQuality = automatic && options.containsKey(null),
            selectedQualityHeight = height?.takeIf { options[it] == QualityTarget.Track },
        )
    }

    internal suspend fun discoverQualities(server: String?) {
        val current = _state.value
        val attempt = currentAttempt ?: return
        val detail = current.detail ?: return
        if (server != current.activeServer || pendingStart != null) return
        val unknown = serverEntries(discovery.value.entries, server)
            .filter { it != attempt.entry && it.candidate.quality <= 0 }.take(3).filterNot { it in inspectedHeights }
        if (unknown.isEmpty()) return
        _state.value = current.copy(findingQualities = true)
        try {
            for (entry in unknown) {
                val heights = try {
                    val stream = repository.resolve(detail, entry.sourceForResolution())
                    withTimeoutOrNull(90_000L) { retrieveVideoHeights(appContext, okHttpClient, stream) }.orEmpty()
                } catch (failure: Exception) {
                    if (failure is CancellationException) throw failure
                    DiagnosticLog.record(DiagnosticArea.STREAM, failure)
                    emptySet()
                }
                currentCoroutineContext().ensureActive()
                if (currentAttempt !== attempt) return
                inspectedHeights = inspectedHeights + (entry to heights)
                if (hasCurrentMedia()) refreshVideoQualities(player.currentTracks)
            }
        } finally {
            if (currentAttempt === attempt) _state.value = _state.value.copy(findingQualities = false)
        }
    }

    fun refreshSubtitlePreferences() {
        streamDefaults = playbackSettings()
        applyTrackPreferences(player.currentTracks)
    }

    private fun applyTrackPreferences(tracks: Tracks) {
        val current = player.trackSelectionParameters
        val builder = current.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        preferredTracks(tracks, C.TRACK_TYPE_VIDEO, desiredHeight, streamDefaults.videoCodec.mimeType)
            ?.let(builder::setOverrideForType)
        if (!manualAudio) {
            builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            preferredTracks(tracks, C.TRACK_TYPE_AUDIO, mimeType = streamDefaults.audioCodec.mimeType)
                ?.let(builder::setOverrideForType)
        }
        val subtitles = selectTextTrack(
            tracks, streamDefaults.subtitleMode, streamDefaults.subtitleLanguage, manualSubtitle,
            includeSaved = offline,
            secondaryLanguage = streamDefaults.secondarySubtitleLanguage,
            bilingual = streamDefaults.subtitleBilingual,
        )
        builder.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitles.disabled)
        subtitles.override?.let(builder::addOverride)
        subtitles.secondaryOverride?.let(builder::addOverride)
        val updated = builder.build()
        if (updated != current) player.trackSelectionParameters = updated
    }

    private fun startPositionTicker() {
        viewModelScope.launch {
            var saveTick = 0
            while (isActive) {
                val state = _state.value
                if (state.resolved != null) {
                    val position = (pendingStart?.positionMs ?: player.currentPosition).coerceAtLeast(0)
                    val duration = player.duration.takeIf { it > 0 } ?: state.durationMs
                    val playing = player.isPlaying
                    val buffering = player.playbackState == Player.STATE_BUFFERING
                    // Only publish when something actually changed, so a
                    // paused/static player does not recompose every
                    // collector twice a second for identical values.
                    if (position != state.positionMs || duration != state.durationMs ||
                        playing != state.isPlaying || buffering != state.buffering
                    ) {
                        _state.value = state.copy(
                            positionMs = position,
                            durationMs = duration,
                            isPlaying = playing,
                            buffering = buffering,
                        )
                    }
                    if (player.isPlaying && player.playerError == null) {
                        saveTick++
                        if (saveTick >= 4) {
                            saveTick = 0
                            saveProgress()
                        } else history?.capture(position, player.duration, ended = false, write = false)
                    }
                }
                delay(500)
            }
        }
    }

    fun saveProgress(force: Boolean = false) = recordProgress(force)

    private fun recordProgress(force: Boolean, failedMedia: Boolean = false) {
        val playback = history ?: return
        val current = _state.value
        val playbackState = player.playbackState
        if (stoppedForLifecycle || current.error != null) return
        if (!failedMedia && (player.playerError != null || playbackState == Player.STATE_IDLE)) return
        if (!force && !player.isPlaying) return
        val sample = if (failedMedia) playback.capture(current.positionMs, current.durationMs, ended = false)
            else playback.capture(player.currentPosition, player.duration, playbackState == Player.STATE_ENDED)
        if (sample == null) return
        val watchedAt = repository.watchEventTime()
        appScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                repository.saveProgress(sample.key, sample.positionMs, sample.durationMs, watchedAt)
                viewModelScope.launch {
                    if (history === playback && playback.isLatest(sample)) _state.value = _state.value.copy(progressError = null)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
                viewModelScope.launch {
                    if (playback.writeFailed(sample) && history === playback) {
                        _state.value = _state.value.copy(progressError = R.string.progress_save_failed)
                    }
                }
            }
        }
    }

    private suspend fun loadHistory(key: WatchKey) {
        try {
            val saved = repository.getProgress(key)
            currentCoroutineContext().ensureActive()
            val position = saved?.takeIf { !replayRequested && it.canResume }?.positionMs ?: 0L
            history = PlaybackHistory(key, position, canWrite = true)
            _state.value = _state.value.copy(progressError = null)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
            history = PlaybackHistory(key, 0L, canWrite = false)
            _state.value = _state.value.copy(progressError = R.string.progress_unavailable)
        }
    }

    fun onPlaybackHidden(inBackground: Boolean) {
        playbackVisible.value = false
        syncStartupActivity()
        if (inBackground && playbackSettings().backgroundPlayback && backgroundSession.ongoing &&
            player.playWhenReady && player.playbackState in setOf(Player.STATE_READY, Player.STATE_BUFFERING)
        ) {
            saveProgress(force = true)
            return
        }
        backgroundSession.release()
        if (stoppedForLifecycle) return
        val current = _state.value
        resumeOnStart = pendingStart?.shouldPlay ?: (player.playWhenReady ||
            (current.started && (current.loadingDetail || current.resolving) && playAfterPrepare))
        saveProgress(force = true)
        stoppedForLifecycle = true
        player.pause()
    }

    fun onPlaybackVisible() {
        stoppedForLifecycle = false
        playbackVisible.value = true
        syncStartupActivity()
        if (resumeOnStart && pendingStart == null && player.currentMediaItem != null) player.play()
        resumeOnStart = false
        connectBackgroundSession()
    }

    private fun connectBackgroundSession() {
        if (playbackVisible.value && playbackSettings().backgroundPlayback) {
            player.setWakeMode(C.WAKE_MODE_LOCAL)
            backgroundSession.connect()
        }
    }

    internal fun backgroundPlaybackChanged() {
        if (playbackSettings().backgroundPlayback) connectBackgroundSession()
        else {
            backgroundSession.release()
            player.setWakeMode(C.WAKE_MODE_NONE)
        }
    }

    private fun stopFromSession() {
        if (onSessionStop != null) {
            onSessionStop.invoke()
            return
        }
        subtitleSearch.close()
        resumeOnStart = false
        playAfterPrepare = false
        resolveJob?.cancel()
        discoveryJob?.cancel()
        startupJob?.cancel()
        loadJob?.cancel()
        saveProgress(force = true)
        clearPreparedMedia()
        backgroundSession.release()
    }

    fun togglePlay() {
        pendingStart?.let { pending ->
            playAfterPrepare = !pending.shouldPlay
            pendingStart = pending.copy(shouldPlay = playAfterPrepare)
            syncStartupActivity()
            _state.value = _state.value.copy(playWhenReady = playAfterPrepare)
            return
        }
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0)
            player.play()
        } else if (player.playWhenReady) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE && player.currentMediaItem != null) player.prepare()
            player.play()
        }
    }

    internal fun replayFromBeginning() {
        saveProgress(force = true)
        replayRequested = true
        playAfterPrepare = true
        history?.rewind()
        if (pendingStart != null) {
            pendingStart = MediaStart(0L, shouldPlay = true)
            syncStartupActivity()
            _state.value = _state.value.copy(playWhenReady = true, positionMs = 0L)
        } else if (player.currentMediaItem != null && player.playerError == null && player.isCurrentMediaItemSeekable) {
            replayRequested = false
            player.seekTo(0L)
            player.play()
        } else if (_state.value.error != null || player.currentMediaItem != null) retry()
    }

    fun seekTo(positionMs: Long) {
        if (pendingStart != null || player.duration <= 0) return
        val position = positionMs.coerceIn(0, player.duration)
        history?.seeked(position)
        _state.value = _state.value.copy(positionMs = position)
        player.seekTo(position)
    }

    fun seekBy(deltaMs: Long) {
        val duration = player.duration.takeIf { it > 0 } ?: _state.value.durationMs
        seekTo((player.currentPosition + deltaMs).coerceIn(0, duration.coerceAtLeast(0)))
    }

    fun setSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        _state.value = _state.value.copy(speed = speed)
    }

    fun selectSource(index: Int) {
        if (!_state.value.started) {
            _state.value = _state.value.copy(sourceIndex = index)
            start()
            return
        }
        val current = _state.value
        val detail = current.detail ?: return
        val source = detail.sources.getOrNull(index) ?: return
        if (index == current.sourceIndex && current.activeServer != null) return
        if (source !in discovery.value.pending && source !in discovery.value.failures &&
            discovery.value.entries.none { it.source == source }
        ) discoverStreams(detail, source)
        resolveAndPlay(StreamRequest(source))
    }

    fun selectServer(server: String) {
        if (server == _state.value.activeServer) return
        val entry = preferredEntry(serverEntries(discovery.value.entries, server), desiredHeight) ?: return
        resolveAndPlay(StreamRequest(entry.source, server, entry))
    }

    fun retry() {
        if (offline) { loadOffline(); return }
        repository.invalidateStreamResolution()
        val current = _state.value
        val detail = current.detail
        val request = retryRequest ?: detail?.sources?.getOrNull(current.sourceIndex)?.let { StreamRequest(it) }
        if (detail == null || request == null) load(current.sourceIndex, forceRefresh = true)
        else {
            discoverStreams(detail, request.source)
            resolveAndPlay(request.copy(entry = null))
        }
    }

    fun cancelStreamLoading() {
        if (offline) return
        val current = _state.value
        if (current.error != null || (!current.loadingDetail && !current.resolving && pendingStart == null)) return
        loadJob?.cancel()
        resolveJob?.cancel()
        discoveryJob?.cancel()
        discovery.value = discovery.value.copy(pending = emptySet())
        clearForStreamSelection()
        _state.value = _state.value.copy(
            loadingDetail = false, findingServers = false, resolving = false, buffering = false,
            error = R.string.player_loading_cancelled,
        )
    }

    fun dismissServerNotice(server: String) {
        val current = _state.value
        if (current.switchedServer == server) _state.value = current.copy(switchedServer = null)
    }

    fun selectQuality(height: Int?, server: String?) {
        if (pendingStart != null || !hasCurrentMedia() || server != _state.value.activeServer) return
        val tracks = player.currentTracks
        val target = videoQualities(tracks)[height] ?: return
        manualQuality = true
        manualVideoHeight = height
        when (target) {
            QualityTarget.Track -> updateTracks(tracks)
            is QualityTarget.Candidate -> resolveAndPlay(StreamRequest(target.entry.source, target.entry.candidate.server, target.entry))
        }
    }

    fun selectSubtitle(id: String?) {
        manualSubtitle = if (id == null) ManualSubtitle.Off else {
            val groupIndex = id.substringBefore(':').toIntOrNull() ?: return
            val trackIndex = id.substringAfter(':').toIntOrNull() ?: return
            val group = player.currentTracks.groups.getOrNull(groupIndex) ?: return
            if (group.type != C.TRACK_TYPE_TEXT || trackIndex !in 0 until group.length || !group.isTrackSupported(trackIndex)) return
            val format = group.getTrackFormat(trackIndex)
            if (format.subtitleTrackId() == ONLINE_SUBTITLE_TRACK_ID) ManualSubtitle.Online
            else ManualSubtitle.Track(format, group.mediaTrackGroup.id, trackIndex)
        }
        subtitleSearch.close()
        applyTrackPreferences(player.currentTracks)
        _state.value = _state.value.copy(selectedSubtitleId = id)
    }

    internal fun openSubtitleSearch() {
        val current = _state.value
        val detail = current.detail
        val download = offlinePlayback
        val query = download?.subtitleQuery ?: OnlineSubtitleQuery(
            title = (detail?.series?.seriesTitle?.takeIf(String::isNotBlank) ?: current.title).take(OnlineSubtitleQuery.MAX_TITLE_LENGTH),
            year = detail?.year?.toIntOrNull(), season = history?.key?.season, episode = history?.key?.episode,
        )
        val identity = download?.subtitleIdentity ?: detail?.slug ?: currentSlug
        subtitleSearch.open(subtitleContentId(), query.copy(languageCode = streamDefaults.subtitleLanguage?.code), identity)
    }

    private fun subtitleContentId() = offlinePlayback?.key?.let { it.downloadId ?: it.id } ?: _state.value.detail?.slug ?: currentSlug

    internal fun editSubtitleQuery(change: (OnlineSubtitleQuery) -> OnlineSubtitleQuery) = subtitleSearch.edit {
        val edited = change(it)
        edited.copy(title = edited.title.take(OnlineSubtitleQuery.MAX_TITLE_LENGTH))
    }
    internal fun searchSubtitles() = subtitleSearch.submit()
    internal fun selectOnlineSubtitle(result: SubtitleSearchHit) = subtitleSearch.select(result)
    internal fun closeSubtitleSearch() = subtitleSearch.close()
    internal fun dismissSubtitleNotice() { _state.value = _state.value.copy(subtitleNotice = null) }

    @VisibleForTesting
    internal fun attachSubtitle(content: String, subtitle: DownloadedSubtitle): Boolean {
        val current = _state.value
        val resolved = current.resolved ?: return false
        if (subtitleContentId() != content || current.resolving || current.error != null || resolved.isLive ||
            playbackSources == null || player.currentMediaItem == null || subtitleAttachment != null) return false
        val timeline = player.currentTimeline
        if (!timeline.isEmpty) {
            val window = timeline.getWindow(player.currentMediaItemIndex, Timeline.Window())
            if (window.firstPeriodIndex != window.lastPeriodIndex) return false
        }
        val position = pendingStart?.positionMs ?: player.currentPosition
        val keepPlaying = pendingStart?.shouldPlay ?: (player.playWhenReady && player.playbackState != Player.STATE_ENDED)
        val previous = SubtitleAttachment(onlineSubtitle, manualSubtitle, save = offline)
        return try {
            onlineSubtitle = subtitle
            manualSubtitle = ManualSubtitle.Online
            subtitleAttachment = previous
            _state.value = current.copy(subtitleNotice = null)
            prepareMedia(position, keepPlaying)
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
            restoreSubtitleSource(position, keepPlaying)
            false
        }
    }

    private fun rollbackSubtitleAttachment() {
        val previous = subtitleAttachment ?: return
        subtitleAttachment = null
        onlineSubtitle = previous.previous
        if (manualSubtitle == ManualSubtitle.Online) manualSubtitle = previous.choice
    }

    private fun restoreSubtitleSource(
        position: Long = pendingStart?.positionMs ?: player.currentPosition,
        shouldPlay: Boolean = pendingStart?.shouldPlay ?: playAfterPrepare,
    ): Boolean {
        if (subtitleAttachment == null) return false
        if (playbackSources == null) return false
        rollbackSubtitleAttachment()
        return try {
            prepareMedia(position, shouldPlay)
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
            false
        }
    }

    private suspend fun validatedSavedSubtitle(download: OfflinePlayback): DownloadedSubtitle? = try {
        download.savedSubtitle?.also { it.validateForPlayback() }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
        null
    }

    private fun saveOfflineSubtitle() {
        val download = offlinePlayback ?: return
        val subtitle = onlineSubtitle ?: return
        subtitleSaveJob?.cancel()
        subtitleSaveJob = appScope.launch {
            try {
                repository.saveDownloadSubtitle(download, subtitle)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
            }
        }
    }

    fun selectAudio(id: String) {
        val parts = id.split(":").mapNotNull { it.toIntOrNull() }
        val group = parts.firstOrNull()?.let { player.currentTracks.groups.getOrNull(it) } ?: return
        if (parts.size != 2 || group.type != C.TRACK_TYPE_AUDIO ||
            parts[1] !in 0 until group.length || !group.isTrackSupported(parts[1])) return
        manualAudio = true
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, parts[1])).build()
        _state.value = _state.value.copy(selectedAudioId = id)
    }

    /** Toggles auto-advance to the next episode; movies keep their ended state. */
    fun setAutoPlayNext(enabled: Boolean) {
        if (_state.value.autoPlayNext == enabled) return
        _state.value = _state.value.copy(autoPlayNext = enabled)
        onAutoPlayNextChange?.invoke(enabled)
    }

    private fun autoAdvanceEpisode() {
        val current = _state.value
        if (!current.autoPlayNext || current.offline) return
        val next = episodeNeighbors(current.detail?.series, current.detail?.slug).second ?: return
        openEpisode(next)
    }

    fun openEpisode(episodeSlug: String) {
        if (offline || episodeSlug == _state.value.contentId && _state.value.started) return
        if (!_state.value.started) streamDefaults = playbackSettings()
        saveProgress(force = true)
        history = null
        replayRequested = false
        currentSlug = episodeSlug
        subtitleSearch.close()
        onlineSubtitle = null
        manualSubtitle = null
        subtitleAttachment = null
        playbackSources = null
        loadJob?.cancel()
        resolveJob?.cancel()
        discoveryJob?.cancel()
        discovery.value = StreamDiscovery()
        retryRequest = null
        currentAttempt = null
        backgroundSession.release()
        clearPreparedMedia()
        playAfterPrepare = true
        _state.value = PlayerUiState(
            started = true,
            speed = _state.value.speed,
            resizeMode = _state.value.resizeMode,
            seekIncrementSeconds = _state.value.seekIncrementSeconds,
            volume = playbackVolume,
            autoPlayNext = _state.value.autoPlayNext,
            deviceVolumeRevision = _state.value.deviceVolumeRevision,
            contentId = episodeSlug,
        )
        load(0, episodeSlug)
    }

    fun setControlsVisible(visible: Boolean) {
        _state.value = _state.value.copy(controlsVisible = visible)
    }

    override fun onCleared() {
        saveProgress(force = true)
        resolveJob?.cancel()
        discoveryJob?.cancel()
        startupJob?.cancel()
        subtitleSearch.close()
        backgroundSession.release()
        videoOutput.close()
        volumeController.close()
        player.removeListener(listener)
        player.removeAnalyticsListener(loadListener)
        player.release()
        super.onCleared()
    }

    private companion object {
        val MEDIA_STARTUP_LOAD_TYPES = setOf(C.DATA_TYPE_MEDIA, C.DATA_TYPE_MEDIA_INITIALIZATION, C.DATA_TYPE_MANIFEST)

        fun com.moviro.app.data.DefaultResizeMode.toVideoResizeMode() = when (this) {
            com.moviro.app.data.DefaultResizeMode.FIT -> com.moviro.app.ui.player.VideoResizeMode.Fit
            com.moviro.app.data.DefaultResizeMode.FILL -> com.moviro.app.ui.player.VideoResizeMode.Fill
            com.moviro.app.data.DefaultResizeMode.ZOOM -> com.moviro.app.ui.player.VideoResizeMode.Zoom
        }
    }
}
