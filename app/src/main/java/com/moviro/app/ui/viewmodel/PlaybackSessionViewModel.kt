package com.moviro.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.moviro.app.ui.player.PlaybackPage
import com.moviro.app.ui.player.PlaybackPresentation
import com.moviro.app.ui.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class PlaybackRequest(val page: PlaybackPage, val contentId: String, val sourceIndex: Int)

internal data class ActivePlayback(
    val page: PlaybackPage,
    val player: PlayerViewModel,
    val presentation: PlaybackPresentation,
) {
    val returnPage: PlaybackPage
        get() = when (page) {
            is PlaybackPage.Detail -> PlaybackPage.Detail(player.state.value.contentId)
            is PlaybackPage.Download -> page
        }
}

internal class PlaybackSessionViewModel(
    private val createPlayer: (PlaybackRequest, onStop: () -> Unit) -> PlayerViewModel,
) : ViewModel() {
    private val _active = MutableStateFlow<ActivePlayback?>(null)
    val active = _active.asStateFlow()
    private var playerStore: ViewModelStore? = null

    fun play(
        page: PlaybackPage,
        presentation: PlaybackPresentation,
        episodeSlug: String? = null,
        sourceIndex: Int? = null,
    ): PlayerViewModel {
        val existing = _active.value?.takeIf {
            it.page == page || it.returnPage == page ||
                (page is PlaybackPage.Detail && it.page is PlaybackPage.Detail && it.player.state.value.contentId == episodeSlug)
        }
        if (existing != null) {
            _active.value = existing.copy(presentation = presentation)
            if (episodeSlug != null) existing.player.openEpisode(episodeSlug)
            if (sourceIndex != null) existing.player.selectSource(sourceIndex)
            return existing.player
        }
        close()
        val contentId = when (page) {
            is PlaybackPage.Detail -> episodeSlug ?: page.slug
            is PlaybackPage.Download -> page.id
        }
        val store = ViewModelStore()
        playerStore = store
        val request = PlaybackRequest(page, contentId, sourceIndex ?: 0)
        val player = ViewModelProvider(store, viewModelFactory {
            createPlayer(request) { if (playerStore === store) close() }
        })[PlayerViewModel::class.java]
        _active.value = ActivePlayback(page, player, presentation)
        player.start()
        return player
    }

    fun showInline(destinationId: String) = updatePresentation { PlaybackPresentation.Inline(destinationId) }

    fun showFullscreen() = updatePresentation { it.fullscreen() }

    fun minimize() {
        _active.value?.player?.saveProgress(force = true)
        updatePresentation { PlaybackPresentation.Mini }
    }

    fun destinationChanged(destinationId: String, fullscreen: Boolean) {
        val current = _active.value ?: return
        val next = current.presentation.atDestination(destinationId, fullscreen)
        if (next == PlaybackPresentation.Mini && next != current.presentation) current.player.saveProgress(force = true)
        _active.value = current.copy(presentation = next)
    }

    private inline fun updatePresentation(transform: (PlaybackPresentation) -> PlaybackPresentation) {
        val current = _active.value ?: return
        _active.value = current.copy(presentation = transform(current.presentation))
    }

    fun close() {
        _active.value?.player?.saveProgress(force = true)
        val store = playerStore
        playerStore = null
        _active.value = null
        store?.clear()
    }

    override fun onCleared() = close()
}
