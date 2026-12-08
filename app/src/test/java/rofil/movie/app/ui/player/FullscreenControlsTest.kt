package rofil.movie.app.ui.player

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
    @Test fun rotationCyclesLandscapePortraitSensor() {
        val controls = FullscreenControls()
        assertEquals(PlayerRotation.Portrait, controls.rotate().rotation)
        assertEquals(PlayerRotation.Auto, controls.rotate().rotate().rotation)
        assertEquals(PlayerRotation.Landscape, controls.rotate().rotate().rotate().rotation)
    }
    @Test fun serverRetainsExactPositionWhileEpisodeStartsAtBeginning() {
        assertEquals(4_250L, playbackSwitchPosition(4_250, true))
        assertEquals(0L, playbackSwitchPosition(140_000, false))
        assertEquals(0L, playbackSwitchPosition(-1, true))
    }
}
