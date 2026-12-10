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
        val existing = _active.value?.takeIf { it.page == page || it.returnPage == page }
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

    fun minimize() = updatePresentation { PlaybackPresentation.Mini }

    fun destinationChanged(destinationId: String, fullscreen: Boolean) = updatePresentation {
        it.atDestination(destinationId, fullscreen)
    }

    private inline fun updatePresentation(transform: (PlaybackPresentation) -> PlaybackPresentation) {
        val current = _active.value ?: return
        _active.value = current.copy(presentation = transform(current.presentation))
    }

    fun close() {
        val store = playerStore
        playerStore = null
        _active.value = null
        store?.clear()
    }

    override fun onCleared() = close()
}
