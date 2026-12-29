package com.moviro.app.ui.player

import org.junit.Assert.*
import org.junit.Test

class FullscreenControlsTest {
    @Test fun playingHidesControlsButPauseAndDialogsKeepThemVisible() {
        val controls = FullscreenControls()
        assertFalse(controls.timeout(playing = true, busy = false).visible)
        assertTrue(controls.timeout(playing = false, busy = false).visible)
        assertTrue(controls.timeout(playing = true, busy = true).visible)
        assertTrue(controls.timeout(true, false).touch().visible)
        assertTrue(controls.interact().interaction > controls.interaction)
    }
    @Test fun lockOnlyRevealsUnlockAndCannotRotate() {
        val locked = FullscreenControls().lock().timeout(false, true)
        assertTrue(locked.locked)
        assertFalse(locked.visible)
        assertEquals(locked, locked.rotate())
        assertTrue(locked.touch().locked)
        assertTrue(locked.touch().visible)
        assertFalse(locked.touch().unlock().locked)
    }
    @Test fun rotationDefaultsToAutoAndCyclesThroughManualOverrides() {
        val controls = FullscreenControls()
        assertEquals(PlayerRotation.Auto, controls.rotation)
        assertEquals(PlayerRotation.Landscape, controls.rotate().rotation)
        assertEquals(PlayerRotation.Portrait, controls.rotate().rotate().rotation)
        assertEquals(PlayerRotation.Auto, controls.rotate().rotate().rotate().rotation)
    }
    @Test fun autoRotationFollowsVideoOrientation() {
        assertEquals(PlayerRotation.Landscape, rotationForVideo(1920, 1080))
        assertEquals(PlayerRotation.Portrait, rotationForVideo(1080, 1920))
        assertEquals(PlayerRotation.Landscape, rotationForVideo(720, 720))
        // Unknown size defaults to landscape; most catalogue videos are horizontal.
        assertEquals(PlayerRotation.Landscape, rotationForVideo(0, 0))
        // Stored landscape frames with a 90 degree rotation display as portrait.
        assertEquals(PlayerRotation.Portrait, rotationForVideo(1920, 1080, unappliedRotationDegrees = 90))
        assertEquals(PlayerRotation.Landscape, rotationForVideo(1080, 1920, unappliedRotationDegrees = 270))
        // Anamorphic pixels count toward the displayed width.
        assertEquals(PlayerRotation.Landscape, rotationForVideo(720, 720, pixelWidthHeightRatio = 1.5f))
        // Manual choices ignore the video orientation.
        assertEquals(PlayerRotation.Landscape, PlayerRotation.Landscape.effectiveForVideo(1080, 1920))
        assertEquals(PlayerRotation.Portrait, PlayerRotation.Portrait.effectiveForVideo(1920, 1080))
        assertEquals(PlayerRotation.Portrait, PlayerRotation.Auto.effectiveForVideo(1080, 1920))
    }
    @Test fun serverRetainsExactPositionWhileEpisodeStartsAtBeginning() {
        assertEquals(4_250L, playbackSwitchPosition(4_250, true))
        assertEquals(0L, playbackSwitchPosition(140_000, false))
        assertEquals(0L, playbackSwitchPosition(-1, true))
    }
}
