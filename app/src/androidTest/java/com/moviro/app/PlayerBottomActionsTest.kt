package com.moviro.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.moviro.app.ui.screens.PlayerBottomActions
import com.moviro.app.ui.theme.Space
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PlayerBottomActionsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fullClusterFitsOnRightInPortrait() {
        assertRightAligned(DpSize(760.dp, 960.dp))
    }

    @Test fun fullClusterFitsOnRightInLandscape() {
        assertRightAligned(DpSize(960.dp, 480.dp))
    }

    @Test fun narrowClusterScrollsWithoutMovingExit() {
        setActions(DpSize(280.dp, 560.dp))
        exitButton().assertIsDisplayed()
        val exitBounds = exitButton().fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("action-0").performScrollTo().assertIsDisplayed()
        assertTrue(exitButton().fetchSemanticsNode().boundsInRoot == exitBounds)
    }

    private fun assertRightAligned(size: DpSize) {
        setActions(size)
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode().boundsInRoot
        val first = compose.onNodeWithTag("action-0").fetchSemanticsNode().boundsInRoot
        val last = compose.onNodeWithTag("action-5").fetchSemanticsNode().boundsInRoot
        val exit = exitButton().fetchSemanticsNode().boundsInRoot
        assertTrue(first.left >= viewport.center.x)
        assertTrue(last.right < exit.left)
        assertTrue(exit.right >= viewport.right - exit.width)
        assertTrue(exit.bottom >= viewport.bottom - exit.height)
    }

    private fun exitButton() = compose.onNodeWithContentDescription(
        InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.player_exit_fullscreen),
    )

    private fun setActions(size: DpSize) = compose.setContent {
        MaterialTheme {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
                Box(Modifier.fillMaxSize().testTag("viewport"), contentAlignment = Alignment.BottomEnd) {
                    PlayerBottomActions(onExit = {}) {
                        repeat(6) { index -> Box(Modifier.size(Space.target).testTag("action-$index")) }
                    }
                }
            }
        }
    }
}
