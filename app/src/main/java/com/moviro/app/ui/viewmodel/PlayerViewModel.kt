@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.FilteringMediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.userMessage
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.PlaybackSettings
import com.moviro.app.data.local.WatchKey
import com.moviro.app.data.local.watchKeyFromDetail
import com.moviro.app.data.local.watchKeyFromDownloadMetadata
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.remote.AdultExtensionBlockedException
import com.moviro.app.data.remote.PlayerMetadata
import com.moviro.app.data.remote.SubtitleOperationException
import com.moviro.app.data.remote.hasDnsProviderFailure
import com.moviro.app.data.scrape.StreamRequestHeaders
import com.moviro.app.data.subtitle.DownloadedSubtitle
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import com.moviro.app.data.subtitle.SubtitleLanguage
import com.moviro.app.ui.player.ManualSubtitle
import com.moviro.app.ui.player.ONLINE_SUBTITLE_TRACK_ID
import com.moviro.app.ui.player.mediaSource
import com.moviro.app.ui.player.selectTextTrack
import com.moviro.app.ui.player.validateForPlayback
import com.moviro.app.ui.player.playbackErrorMessage
import com.moviro.app.ui.player.BackgroundPlaybackConnection
import com.moviro.app.ui.player.preferredTracks
import com.moviro.app.ui.player.streamResolutionMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

data class VideoQuality(val label: String, val height: Int)

data class SubtitleOption(val id: String, val label: String?, val trackNumber: Int = 1, val online: Boolean = false)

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
    val candidates: List<com.moviro.app.data.model.StreamCandidate> = emptyList(),
    val qualities: List<VideoQuality> = emptyList(),
    val selectedQualityHeight: Int? = null,
    val subtitleOptions: List<SubtitleOption> = emptyList(),
    val selectedSubtitleId: String? = null,
    val onlineSubtitlesAvailable: Boolean = false,
    @field:androidx.annotation.StringRes val subtitleNotice: Int? = null,
    @field:androidx.annotation.StringRes val audioWarning: Int? = null,
    val audioOptions: List<SubtitleOption> = emptyList(),
    val selectedAudioId: String? = null,
    val controlsVisible: Boolean = true,
    val offline: Boolean = false,
)

class PlayerViewModel(
    context: Context,
    private val repository: MovieRepository,
    private val okHttpClient: OkHttpClient,
    private val appScope: CoroutineScope,
    private val slug: String,
    initialSourceIndex: Int,
    private val autoPlay: Boolean = true,
    private val offlineDownloads: com.moviro.app.data.download.OfflineDownloads? = null,
    private val playbackSettings: () -> PlaybackSettings = { PlaybackSettings() },
) : ViewModel() {

    private val appContext = context.applicationContext

    val player: ExoPlayer = ExoPlayer.Builder(appContext, androidx.media3.exoplayer.DefaultRenderersFactory(appContext)
        .setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
        .setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(15_000)
        .setSeekForwardIncrementMs(15_000)
        .setWakeMode(if (playbackSettings().backgroundPlayback) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NONE)
        .build()

    private val backgroundSession = BackgroundPlaybackConnection(appContext, player, ::stopFromSession)
    private val playbackVisible = MutableStateFlow(true)
    private var resumeOnStart = false
    private var streamDefaults = PlaybackSettings()
    private var manualQuality = false
    private var manualVideoHeight: Int? = null
    private var manualAudio = false
    private var manualSubtitle: ManualSubtitle? = null
    private var onlineSubtitle: DownloadedSubtitle? = null
    private data class SubtitleAttachment(val previous: DownloadedSubtitle?, val choice: ManualSubtitle?)
    private var subtitleAttachment: SubtitleAttachment? = null
    private val desiredHeight get() = if (manualQuality) manualVideoHeight else streamDefaults.videoHeight

    private val _state = MutableStateFlow(PlayerUiState(sourceIndex = initialSourceIndex, offline = offlineDownloads != null))
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var currentSlug = slug
    private val rejectedUrls = mutableSetOf<String>()
    private var fallbackCount = 0
    private var lastPlaybackFailure: Int? = null
    private var resolveJob: Job? = null
    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var resumePositionMs: Long = 0L
    private var resumeApplied = false
    private var playAfterPrepare = true
    private var lastSaveAt = 0L
    private var stoppedForLifecycle = false

    private var watchKey: WatchKey? = null
    private val subtitleSearch = SubtitleSearchSession(
        viewModelScope, repository::searchSubtitles,
        { content, result -> repository.downloadSubtitle(content, result).also { it.validateForPlayback() } },
        ::attachSubtitle,
    )
    internal val onlineSubtitleSearch = subtitleSearch.state

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                _state.value = _state.value.copy(
                    buffering = buffering,
                    ended = playbackState == Player.STATE_ENDED,
                )
                if (playbackState == Player.STATE_READY) {
                    if (subtitleAttachment != null) {
                        val available = player.currentTracks.groups.any { group ->
                            group.type == C.TRACK_TYPE_TEXT && (0 until group.length).any {
                                group.isTrackSupported(it) && group.getTrackFormat(it).id == ONLINE_SUBTITLE_TRACK_ID
                            }
                        }
                        if (!available) {
                            DiagnosticLog.record(DiagnosticArea.SUBTITLE, SubtitleOperationException("Online subtitle track was not available in Media3"))
                            if (restoreSubtitleSource()) return
                        }
                        subtitleAttachment = null
                    }
                    if (_state.value.resolved?.audioTracks?.isNotEmpty() == true &&
                        !player.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO, true)
                    ) {
                        handlePlaybackFailure(R.string.player_format_unsupported)
                        if (_state.value.error != null) player.stop()
                        return
                    }
                    lastPlaybackFailure = null
                    val duration = player.duration.takeIf { it > 0 } ?: _state.value.durationMs
                    if (!resumeApplied) {
                        resumeApplied = true
                        if (resumePositionMs > 0 && duration > 0 &&
                            resumePositionMs < duration
                        ) {
                            player.seekTo(resumePositionMs)
                        }
                    }
                    _state.value = _state.value.copy(
                        durationMs = duration,
                        positionMs = player.currentPosition,
                    )
                }
                if (playbackState == Player.STATE_ENDED) {
                    saveProgress(force = true)
                    backgroundSession.release()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.value = _state.value.copy(isPlaying = isPlaying)
                if (isPlaying) connectBackgroundSession()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) saveProgress(force = true)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (restoreSubtitleSource()) {
                    DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
                    return
                }
                DiagnosticLog.record(DiagnosticArea.PLAYBACK, error)
                val httpStatus = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                handlePlaybackFailure(if (error.hasDnsProviderFailure()) R.string.error_dns_lookup else playbackErrorMessage(error.errorCode, httpStatus))
            }

            override fun onTracksChanged(tracks: Tracks) {
                updateTracks(tracks)
            }
        })

        startPositionTicker()
        if (autoPlay) start()
    }

    private fun handlePlaybackFailure(@androidx.annotation.StringRes message: Int) {
        val current = _state.value
        val failed = current.resolved
        val source = current.detail?.sources?.getOrNull(current.sourceIndex)
        if (message != R.string.error_dns_lookup && playbackVisible.value && failed != null && source?.sourceId?.startsWith("cs-") == true && fallbackCount < 3) {
            lastPlaybackFailure = message
            rejectedUrls += failed.url
            failed.candidateUrl?.let { rejectedUrls += it }
            fallbackCount++
            resumePositionMs = com.moviro.app.ui.player.playbackSwitchPosition(player.currentPosition, true)
            playAfterPrepare = player.playWhenReady
            resolveAndPlay(current.sourceIndex, preserveFallback = true)
        } else {
            backgroundSession.release()
            _state.value = current.copy(buffering = false, isPlaying = false, error = message)
        }
    }

    fun start() {
        if (_state.value.started) return
        val defaults = playbackSettings()
        streamDefaults = if (offlineDownloads == null) defaults else
            PlaybackSettings(subtitleMode = defaults.subtitleMode, subtitleLanguage = defaults.subtitleLanguage)
        _state.value = _state.value.copy(started = true)
        if (offlineDownloads != null) loadOffline() else load(_state.value.sourceIndex)
    }

    private fun loadOffline() {
        val downloads = offlineDownloads ?: return
        backgroundSession.release()
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                val download = downloads.snapshot().firstOrNull { it.request.id == slug && downloads.canPlay(it) }
                    ?: error("Cached video data is not available")
                val metadata = org.json.JSONObject(String(download.request.data, Charsets.UTF_8))
                val key = watchKeyFromDownloadMetadata(metadata, download.request.id)
                val resume = readSavedProgress(key)?.takeUnless { it.completed }?.positionMs ?: 0L
                val factory = DefaultMediaSourceFactory(downloads.offlineSourceFactory(slug))
                    .setLoadErrorHandlingPolicy(object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
                        override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                            if (downloads.snapshot().any { it.request.id == slug && it.state in setOf(
                                androidx.media3.exoplayer.offline.Download.STATE_DOWNLOADING,
                                androidx.media3.exoplayer.offline.Download.STATE_QUEUED) }) {
                                if (info.errorCount <= 3) 1000L else C.TIME_UNSET
                            } else super.getRetryDelayMsFor(info)
                    })
                playbackVisible.first { it }
                val item = download.request.toMediaItem().buildUpon()
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(key.title).build()).build()
                _state.value = _state.value.copy(title = key.title, loadingDetail = false, error = null,
                    resolved = ResolvedStream("Offline", item.localConfiguration?.uri.toString(),
                        item.localConfiguration?.mimeType, emptyMap(), emptyList(), "Offline"))
                resetSourceTracks()
                watchKey = key
                resumeApplied = false
                resumePositionMs = 0L
                player.setMediaSource(factory.createMediaSource(item), resume)
                player.prepare()
                player.playWhenReady = playAfterPrepare && !stoppedForLifecycle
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

    private fun load(index: Int, episodeSlug: String = currentSlug, forceRefresh: Boolean = false) {
        loadJob?.cancel()
        progressJob?.cancel()
        _state.value = _state.value.copy(loadingDetail = true, error = null)
        loadJob = viewModelScope.launch {
            try {
                val detail = repository.playableDetail(repository.detail(episodeSlug, forceRefresh))
                ensureActive()
                val key = watchKeyFromDetail(detail)
                watchKey = key
                lastSaveAt = 0L
                _state.value = _state.value.copy(
                    loadingDetail = false,
                    detail = detail, title = detail.title,
                    durationMs = detail.durationMs ?: 0L,
                )
                // Resolve the essential source while Room independently loads optional resume metadata.
                resumePositionMs = 0L
                progressJob = viewModelScope.launch {
                    resumePositionMs = readSavedProgress(key)?.takeUnless { it.completed }?.positionMs ?: 0L
                }
                if (detail.sources.isEmpty()) {
                    _state.value = _state.value.copy(
                        error = R.string.no_stream_providers,
                        buffering = false,
                    )
                } else {
                    resolveAndPlay(index.coerceIn(0, detail.sources.lastIndex))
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

    private fun resolveAndPlay(index: Int, preserveFallback: Boolean = false, candidate: StreamCandidate? = null) {
        val detail = _state.value.detail ?: return
        if (index !in detail.sources.indices) return
        if (!preserveFallback) {
            rejectedUrls.clear()
            fallbackCount = 0
            lastPlaybackFailure = null
        }
        val retainCandidates = candidate != null || (preserveFallback && index == _state.value.sourceIndex)
        backgroundSession.release()
        resolveJob?.cancel()
        rollbackSubtitleAttachment()
        resumeApplied = false
        player.pause()
        player.stop()
        resetSourceTracks()
        player.clearMediaItems()
        _state.value = _state.value.copy(
            sourceIndex = index,
            resolving = true,
            buffering = true,
            error = null,
            resolved = null,
            candidates = if (retainCandidates) _state.value.candidates else emptyList(),
            selectedQualityHeight = null,
            qualities = emptyList(),
            subtitleOptions = emptyList(),
            selectedSubtitleId = null,
            audioWarning = null, audioOptions = emptyList(), selectedAudioId = null,
        )
        resolveJob = viewModelScope.launch {
            try {
                playbackVisible.first { it }
                val source = detail.sources[index].copy(
                    excludedUrls = rejectedUrls.toSet(), candidate = candidate, preferredVideoHeight = desiredHeight,
                )
                val resolved = repository.resolve(detail, source)
                progressJob?.join()
                playbackVisible.first { it }
                if (!isActive) return@launch
                _state.value = _state.value.copy(resolving = false, resolved = resolved,
                    onlineSubtitlesAvailable = !resolved.isLive && repository.canSearchSubtitles(detail.slug),
                    candidates = if (candidate != null) _state.value.candidates else resolved.candidates)
                prepare(resolved)
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                ensureActive()
                DiagnosticLog.record(DiagnosticArea.PLAYBACK, failure)
                // A provider may expose several sources; a failed extractor must
                // not stop playback when another source is still resolvable.
                val next = index + 1
                if (playbackVisible.value && failure !is AdultExtensionBlockedException && !failure.hasDnsProviderFailure() &&
                    detail.sources.getOrNull(next)?.sourceId?.startsWith("cs-") == true && fallbackCount < 3
                ) {
                    fallbackCount++
                    resolveAndPlay(next, preserveFallback = true)
                    return@launch
                }
                _state.value = _state.value.copy(
                    resolving = false,
                    buffering = false,
                    resolved = null,
                    error = streamResolutionMessage(failure, lastPlaybackFailure),
                )
            }
        }
    }

    private fun mediaSourceFactory(
        headers: Map<String, String>,
        subtitleHeaders: Map<String, Map<String, String>> = emptyMap(),
    ) = DefaultMediaSourceFactory(DefaultDataSource.Factory(
        appContext,
        ResolvingDataSource.Factory(OkHttpDataSource.Factory(okHttpClient)) { spec ->
            val requestHeaders = subtitleHeaders[spec.uri.toString()] ?: headers
            spec.withRequestHeaders(StreamRequestHeaders.merge(requestHeaders, spec.httpRequestHeaders))
        },
    ))

    private fun prepare(resolved: ResolvedStream, positionMs: Long = resumePositionMs, shouldPlay: Boolean = playAfterPrepare) {
        val externalSubtitles = resolved.subtitles.distinctBy { it.url }
            .filterNot { it.url == resolved.url || PlayerMetadata.isManifestUrl(it.url) }
        val subtitles = externalSubtitles.mapIndexed { index, track ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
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
        val item = MediaItem.Builder()
            .setUri(resolved.url)
            .setMimeType(resolved.mimeType)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(_state.value.title).build())
            .setSubtitleConfigurations(subtitles)
            .build()

        val primary = mediaSourceFactory(resolved.headers, externalSubtitles.associate { it.url to it.headers })
            .createMediaSource(item)
        val audio = resolved.audioTracks.map { track ->
            val audioItem = MediaItem.Builder().setUri(track.url).setMimeType(track.mimeType).build()
            FilteringMediaSource(mediaSourceFactory(track.headers).createMediaSource(audioItem), C.TRACK_TYPE_AUDIO)
        }
        val extras = audio + listOfNotNull(onlineSubtitle?.takeUnless { resolved.isLive }?.mediaSource())
        val mediaSource = if (extras.isEmpty() && !_state.value.onlineSubtitlesAvailable) primary
            else MergingMediaSource(primary, *extras.toTypedArray())
        player.setMediaSource(mediaSource, positionMs.coerceAtLeast(0))
        player.prepare()
        player.playWhenReady = shouldPlay && !stoppedForLifecycle
        _state.value = _state.value.copy(
            buffering = true,
            positionMs = positionMs,
        )
    }

    private fun updateTracks(tracks: Tracks) {
        applyTrackPreferences(tracks)
        val qualities = LinkedHashMap<Int, VideoQuality>()
        val texts = ArrayList<SubtitleOption>()
        tracks.groups.forEach { group ->
            if (group.type == C.TRACK_TYPE_VIDEO) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val height = format.height
                    if (height > 0 && group.isTrackSupported(i)) {
                        qualities[height] = VideoQuality("${height}p", height)
                    }
                }
            }
        }
        val audio = ArrayList<SubtitleOption>()
        var selectedText: String? = null
        var selectedAudio: String? = null
        tracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type == C.TRACK_TYPE_TEXT || group.type == C.TRACK_TYPE_AUDIO) {
                for (i in 0 until group.length) if (group.isTrackSupported(i)) {
                    val format = group.getTrackFormat(i)
                    val option = SubtitleOption("$groupIndex:$i", format.label ?: format.language, i + 1, format.id == ONLINE_SUBTITLE_TRACK_ID)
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
            qualities = qualities.values.sortedByDescending { it.height },
            selectedQualityHeight = desiredHeight?.takeIf { it in qualities },
            subtitleOptions = texts,
            audioWarning = if (tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO } && audio.isEmpty())
                R.string.player_audio_warning else null,
            audioOptions = audio,
            selectedSubtitleId = selectedText,
            selectedAudioId = selectedAudio,
        )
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
        val subtitles = selectTextTrack(tracks, streamDefaults.subtitleMode, streamDefaults.subtitleLanguage, manualSubtitle)
        builder.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitles.disabled)
        subtitles.override?.let(builder::setOverrideForType)
        val updated = builder.build()
        if (updated != current) player.trackSelectionParameters = updated
    }

    private fun startPositionTicker() {
        viewModelScope.launch {
            var saveTick = 0
            while (isActive) {
                val state = _state.value
                if (state.resolved != null) {
                    val position = player.currentPosition.coerceAtLeast(0)
                    val duration = player.duration.takeIf { it > 0 } ?: state.durationMs
                    _state.value = state.copy(
                        positionMs = position,
                        durationMs = duration,
                        isPlaying = player.isPlaying,
                        buffering = player.playbackState == Player.STATE_BUFFERING,
                    )
                    saveTick++
                    if (saveTick >= 4 && player.isPlaying) { // every ~2s
                        saveTick = 0
                        saveProgress()
                    }
                }
                delay(500)
            }
        }
    }

    fun saveProgress(force: Boolean = false) {
        val key = watchKey ?: return
        if (!resumeApplied || stoppedForLifecycle) return
        val position = player.currentPosition
        val duration = if (player.duration > 0) player.duration else _state.value.durationMs
        if (duration <= 0) return
        if (!force && position < 2_000) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSaveAt < 1_500) return
        lastSaveAt = now
        val safePosition = if (player.playbackState == Player.STATE_ENDED) duration else position
        appScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                repository.saveProgress(key, safePosition, duration, now)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
            }
        }
    }

    private suspend fun readSavedProgress(key: WatchKey) = try {
        repository.getProgress(key)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
        null
    }

    fun onPlaybackHidden(inBackground: Boolean) {
        playbackVisible.value = false
        if (inBackground && playbackSettings().backgroundPlayback && backgroundSession.ongoing &&
            player.playWhenReady && player.playbackState in setOf(Player.STATE_READY, Player.STATE_BUFFERING)
        ) {
            saveProgress(force = true)
            return
        }
        backgroundSession.release()
        if (stoppedForLifecycle) return
        val current = _state.value
        resumeOnStart = player.playWhenReady ||
            (current.started && (current.loadingDetail || current.resolving) && playAfterPrepare)
        saveProgress(force = true)
        stoppedForLifecycle = true
        player.pause()
    }

    suspend fun onPlaybackVisible() {
        syncProgressOnStart()
        playbackVisible.value = true
        if (resumeOnStart && player.currentMediaItem != null) player.play()
        resumeOnStart = false
        connectBackgroundSession()
    }

    private fun connectBackgroundSession() {
        if (playbackVisible.value && playbackSettings().backgroundPlayback) {
            player.setWakeMode(C.WAKE_MODE_LOCAL)
            backgroundSession.connect()
        }
    }

    private fun stopFromSession() {
        subtitleSearch.close()
        resumeOnStart = false
        playAfterPrepare = false
        resolveJob?.cancel()
        loadJob?.cancel()
        saveProgress(force = true)
        player.pause()
        player.stop()
        backgroundSession.release()
    }

    private suspend fun syncProgressOnStart() {
        if (!stoppedForLifecycle) return
        val key = watchKey
        val position = player.currentPosition
        val saved = if (key != null && resumeApplied && !player.playWhenReady) readSavedProgress(key) else null
        if (saved != null && saved.updatedAt > lastSaveAt && watchKey == key && resumeApplied &&
            !player.playWhenReady && player.currentPosition == position) {
            seekTo(saved.positionMs)
            lastSaveAt = saved.updatedAt
        }
        stoppedForLifecycle = false
    }

    fun togglePlay() {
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

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs.coerceIn(0, player.duration.coerceAtLeast(0)))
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
        if (index == _state.value.sourceIndex && _state.value.resolved != null) return
        resumePositionMs = com.moviro.app.ui.player.playbackSwitchPosition(player.currentPosition, true)
        playAfterPrepare = player.playWhenReady
        resolveAndPlay(index)
    }

    fun selectCandidate(candidate: StreamCandidate) {
        manualQuality = true
        manualVideoHeight = candidate.quality.takeIf { it > 0 }
        resumePositionMs = com.moviro.app.ui.player.playbackSwitchPosition(player.currentPosition, true)
        playAfterPrepare = player.playWhenReady
        resolveAndPlay(_state.value.sourceIndex, candidate = candidate)
    }

    fun retry() {
        if (offlineDownloads != null) { playAfterPrepare = player.playWhenReady; loadOffline(); return }
        if (_state.value.detail?.sources.isNullOrEmpty()) load(_state.value.sourceIndex, forceRefresh = true)
        else {
            resumePositionMs = com.moviro.app.ui.player.playbackSwitchPosition(player.currentPosition, true)
            resolveAndPlay(_state.value.sourceIndex)
        }
    }

    fun selectQuality(height: Int?) {
        manualQuality = true
        manualVideoHeight = height
        updateTracks(player.currentTracks)
    }

    fun selectSubtitle(id: String?) {
        manualSubtitle = if (id == null) ManualSubtitle.Off else {
            val groupIndex = id.substringBefore(':').toIntOrNull() ?: return
            val trackIndex = id.substringAfter(':').toIntOrNull() ?: return
            val group = player.currentTracks.groups.getOrNull(groupIndex) ?: return
            if (group.type != C.TRACK_TYPE_TEXT || trackIndex !in 0 until group.length || !group.isTrackSupported(trackIndex)) return
            val format = group.getTrackFormat(trackIndex)
            if (format.id == ONLINE_SUBTITLE_TRACK_ID) ManualSubtitle.Online
            else ManualSubtitle.Track(format, group.mediaTrackGroup.id, trackIndex)
        }
        applyTrackPreferences(player.currentTracks)
        _state.value = _state.value.copy(selectedSubtitleId = id)
    }

    internal fun openSubtitleSearch() {
        val current = _state.value
        val detail = current.detail ?: return
        if (!current.onlineSubtitlesAvailable || current.resolved == null) return
        if (!repository.canSearchSubtitles(detail.slug)) {
            _state.value = current.copy(onlineSubtitlesAvailable = false)
            return
        }
        val series = detail.series
        subtitleSearch.open(detail.slug, OnlineSubtitleQuery(
            title = (series?.seriesTitle?.takeIf(String::isNotBlank) ?: detail.title).take(OnlineSubtitleQuery.MAX_TITLE_LENGTH),
            year = detail.year?.toIntOrNull(), season = series?.currentSeason, episode = series?.currentEpisode,
            languageCode = streamDefaults.subtitleLanguage?.code,
        ))
    }

    internal fun editSubtitleQuery(title: String) = subtitleSearch.edit { it.copy(title = title.take(OnlineSubtitleQuery.MAX_TITLE_LENGTH)) }
    internal fun filterSubtitles(language: SubtitleLanguage?) = subtitleSearch.edit { it.copy(languageCode = language?.code) }
    internal fun searchSubtitles() = subtitleSearch.submit()
    internal fun selectOnlineSubtitle(result: com.moviro.app.data.subtitle.OnlineSubtitleResult) = subtitleSearch.select(result)
    internal fun closeSubtitleSearch() = subtitleSearch.close()
    internal fun dismissSubtitleNotice() { _state.value = _state.value.copy(subtitleNotice = null) }

    @VisibleForTesting
    internal fun attachSubtitle(content: String, subtitle: DownloadedSubtitle): Boolean {
        val current = _state.value
        val resolved = current.resolved ?: return false
        if (current.detail?.slug != content || current.resolving || current.error != null ||
            resolved.isLive || player.currentMediaItem == null || subtitleAttachment != null) return false
        val position = player.currentPosition
        val keepPlaying = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        val previousItem = player.currentMediaItem
        val previous = SubtitleAttachment(onlineSubtitle, manualSubtitle)
        return try {
            onlineSubtitle = subtitle
            manualSubtitle = ManualSubtitle.Online
            subtitleAttachment = previous
            prepare(resolved, position, keepPlaying)
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
            if (player.currentMediaItem !== previousItem) restoreSubtitleSource(position, keepPlaying, showNotice = false)
            else rollbackSubtitleAttachment()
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
        position: Long = player.currentPosition,
        shouldPlay: Boolean = player.playWhenReady,
        showNotice: Boolean = true,
    ): Boolean {
        if (subtitleAttachment == null) return false
        val resolved = _state.value.resolved ?: return false
        rollbackSubtitleAttachment()
        return try {
            prepare(resolved, position, shouldPlay)
            if (showNotice) _state.value = _state.value.copy(subtitleNotice = R.string.subtitle_load_failed)
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
            false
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

    fun openEpisode(episodeSlug: String) {
        if (episodeSlug == _state.value.detail?.slug) return
        if (!_state.value.started) streamDefaults = playbackSettings()
        saveProgress(force = true)
        watchKey = null
        resumeApplied = false
        currentSlug = episodeSlug
        subtitleSearch.close()
        onlineSubtitle = null
        manualSubtitle = null
        subtitleAttachment = null
        resolveJob?.cancel()
        backgroundSession.release()
        player.stop()
        player.clearMediaItems()
        resumePositionMs = com.moviro.app.ui.player.playbackSwitchPosition(player.currentPosition, false)
        playAfterPrepare = true
        _state.value = PlayerUiState(started = true, speed = _state.value.speed, resizeMode = _state.value.resizeMode)
        load(0, episodeSlug)
    }

    fun setControlsVisible(visible: Boolean) {
        _state.value = _state.value.copy(controlsVisible = visible)
    }

    override fun onCleared() {
        saveProgress(force = true)
        resolveJob?.cancel()
        subtitleSearch.close()
        backgroundSession.release()
        player.release()
        super.onCleared()
    }
}
