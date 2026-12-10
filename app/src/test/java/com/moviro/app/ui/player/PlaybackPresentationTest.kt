package com.moviro.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackPresentationTest {
    private val inline = PlaybackPresentation.Inline("episode-entry")

    @Test fun backFromFullscreenReturnsInlineOnlyOnItsOwnerEntry() {
        val fullscreen = inline.fullscreen()
        assertEquals(fullscreen, fullscreen.atDestination("player-entry", fullscreen = true))
        assertEquals(inline, fullscreen.atDestination("episode-entry", fullscreen = false))
        assertEquals(PlaybackPresentation.Mini, fullscreen.atDestination("settings-entry", fullscreen = false))
    }

    @Test fun leavingInlineMinimizesAndRepeatVisitsDoNotReattachIt() {
        assertEquals(inline, inline.atDestination("episode-entry", fullscreen = false))
        val mini = inline.atDestination("other-detail-entry", fullscreen = false)
        assertEquals(PlaybackPresentation.Mini, mini)
        assertEquals(PlaybackPresentation.Mini, mini.atDestination("episode-entry", fullscreen = false))
    }

    @Test fun fullscreenFromMiniDoesNotPushOrReturnToAnInlineOwner() {
        val fullscreen = PlaybackPresentation.Mini.fullscreen()
        assertEquals(fullscreen, fullscreen.fullscreen())
        assertEquals(PlaybackPresentation.Mini, fullscreen.atDestination("episode-entry", fullscreen = false))
    }
}
