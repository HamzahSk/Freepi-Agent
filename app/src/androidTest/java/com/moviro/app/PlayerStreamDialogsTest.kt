package com.moviro.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.moviro.app.ui.screens.PlayerQualityDialog
import com.moviro.app.ui.screens.PlayerStreamDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerStreamDialogsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun serverRowsDoNotRepeatQualityAndQualityRowsAreResolutionOnly() {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        var active by mutableStateOf("Dailymotion")
        var selectedQuality by mutableStateOf<Int?>(null)
        var loading by mutableStateOf(false)
        var showStream by mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                if (showStream) {
                    PlayerStreamDialog(listOf("Dailymotion", "Okru"), active, false,
                        onSelect = { active = it; showStream = false; loading = true }, onDismiss = {})
                } else {
                    PlayerQualityDialog(if (loading) emptyList() else listOf(1080, 720, 480), selectedQuality, false, loading,
                        onSelect = { selectedQuality = it }, onDismiss = {})
                }
            }
        }
        compose.onAllNodesWithText("Dailymotion").assertCountEquals(1)
        compose.onAllNodesWithText("Okru").assertCountEquals(1)
        compose.onNodeWithText("Dailymotion").assertIsSelected()
        compose.onNodeWithText("Okru").performClick()
        compose.onNodeWithText(resources.getString(R.string.player_finding_qualities)).assertExists()
        compose.runOnIdle { loading = false }
        compose.onAllNodesWithText("Okru", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText(resources.getString(R.string.automatic)).assertCountEquals(0)
        compose.onAllNodesWithText(resources.getString(R.string.player_resolution, 720)).assertCountEquals(1)
        compose.onNodeWithText(resources.getString(R.string.player_resolution, 480)).assertExists()
        compose.onNodeWithText(resources.getString(R.string.player_resolution, 720)).performClick().assertIsSelected()
        compose.runOnIdle { assertEquals(720, selectedQuality) }
    }
}
