package com.moviro.app.ui.player

internal sealed interface PlaybackPage {
    data class Detail(val slug: String) : PlaybackPage
    data class Download(val id: String) : PlaybackPage
}

internal sealed interface PlaybackPresentation {
    data class Inline(val destinationId: String) : PlaybackPresentation
    data object Mini : PlaybackPresentation
    data class Fullscreen(val returnTo: Inline?) : PlaybackPresentation

    fun fullscreen(): Fullscreen = when (this) {
        is Fullscreen -> this
        is Inline -> Fullscreen(this)
        Mini -> Fullscreen(null)
    }

    fun atDestination(destinationId: String, fullscreen: Boolean): PlaybackPresentation = when (this) {
        is Inline -> if (destinationId == this.destinationId) this else Mini
        Mini -> Mini
        is Fullscreen -> if (fullscreen) this else returnTo?.takeIf { it.destinationId == destinationId } ?: Mini
    }
}
