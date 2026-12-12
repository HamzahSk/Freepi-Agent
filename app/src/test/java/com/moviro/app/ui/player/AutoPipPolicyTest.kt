package com.moviro.app.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoPipPolicyTest {
    private fun eligible(
        sdk: Int = 31,
        supported: Boolean = true,
        background: Boolean = true,
        video: Boolean = true,
        playing: Boolean = true,
        ready: Boolean = true,
        finishing: Boolean = false,
    ) = shouldAutoEnterPip(sdk, supported, background, video, playing, ready, finishing)

    @Test fun activeVideoSupportsLegacyAndAutoEnterVersions() {
        listOf(26, 30, 31, 36).forEach { assertTrue(eligible(sdk = it)) }
    }

    @Test fun requiresPreferenceAndDeviceSupport() {
        assertFalse(eligible(background = false))
        assertFalse(eligible(supported = false))
        listOf(24, 25).forEach { assertFalse(eligible(sdk = it)) }
    }

    @Test fun userPausedEndedAndIdleSessionsDoNotEnter() {
        assertFalse(eligible(playing = false))
        assertFalse(eligible(ready = false)) // STATE_ENDED and STATE_IDLE
        assertFalse(eligible(video = false)) // closed session or audio-only item
    }

    @Test fun explicitActivityExitDoesNotEnter() {
        assertFalse(eligible(finishing = true))
    }
}
