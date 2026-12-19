package com.moviro.app.ui.player

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeControlsTest {
    @Test
    fun screenHalvesSelectBrightnessAndVolume() {
        assertEquals(SwipeSide.Left, swipeSideFromX(x = 49f, width = 100f))
        assertEquals(SwipeSide.Right, swipeSideFromX(x = 50f, width = 100f))
    }

    @Test
    fun swipesWorkOnlyWithHiddenControlsAndNoBlockingPlayerState() {
        assertTrue(canUsePlayerSwipeControls(false, locked = false, inPip = false, busy = false))
        assertFalse(canUsePlayerSwipeControls(true, locked = false, inPip = false, busy = false))
        assertFalse(canUsePlayerSwipeControls(false, locked = true, inPip = false, busy = false))
        assertFalse(canUsePlayerSwipeControls(false, locked = false, inPip = true, busy = false))
        assertFalse(canUsePlayerSwipeControls(false, locked = false, inPip = false, busy = true))
    }

    @Test
    fun upwardAndDownwardDragsAdjustBrightnessWithinBounds() {
        assertEquals(0.75f, adjustBrightnessByDrag(0.5f, -15f, 100f), 0.0001f)
        assertEquals(1f, adjustBrightnessByDrag(0.5f, -60f, 100f), 0.0001f)
        assertEquals(0f, adjustBrightnessByDrag(0.5f, 60f, 100f), 0.0001f)
    }

    @Test
    fun volumeBoostIsCappedAtOneHundredFiftyPercent() {
        assertEquals(1.5f, adjustVolumeByDrag(1f, -20f, 100f), 0.0001f)
        assertEquals(0f, adjustVolumeByDrag(1f, 90f, 100f), 0.0001f)
        assertEquals(150, volumePercent(MAX_VOLUME_FRACTION))
    }

    @Test
    fun hardwareVolumeKeysAreRecognizedWithoutTakingOverOtherKeys() {
        assertTrue(isDeviceVolumeKey(KeyEvent.KEYCODE_VOLUME_UP))
        assertTrue(isDeviceVolumeKey(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertTrue(isDeviceVolumeKey(KeyEvent.KEYCODE_VOLUME_MUTE))
        assertFalse(isDeviceVolumeKey(KeyEvent.KEYCODE_BACK))
    }

    @Test
    fun deviceVolumeStepsAndFractionsStaySynchronized() {
        assertEquals(8, deviceVolumeStep(0.5f, maxVolume = 15))
        assertEquals(8f / 15f, deviceVolumeFraction(8, maxVolume = 15), 0.0001f)
        assertEquals(0f, deviceVolumeFraction(8, maxVolume = 15, muted = true), 0.0001f)
        assertEquals(15, deviceVolumeStep(1.5f, maxVolume = 15))
    }

    @Test
    fun onlyVolumeAboveUnityIsMarkedAsBoosted() {
        assertFalse(volumeBoosted(1f))
        assertTrue(volumeBoosted(1.01f))
        assertEquals(0, volumeBoostGainMillibels(1f))
        assertEquals(352, volumeBoostGainMillibels(1.5f))
    }
}
