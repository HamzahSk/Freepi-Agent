package com.moviro.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.AppearancePreferences
import com.moviro.app.data.ThemeMode

@RunWith(AndroidJUnit4::class)
class AppLanguageDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun settingsUpdatesVisibleUiInPlaceAndPersistsAfterRelaunch() {
        val activity = compose.activity
        val preferences = (activity.application as MovieApp).container.appearance
        val original = preferences.language.value
        val originalTheme = preferences.theme.value
        val scroll = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        try {
            compose.runOnIdle { preferences.setLanguage(AppLanguage.ENGLISH) }
            compose.onNode(hasText("Settings") and isSelectable()).performClick()
            compose.onNodeWithText("Appearance").performClick()
            compose.onNodeWithText("Calm light").performClick().assertIsSelected()
            compose.onNode(scroll).performScrollToNode(hasText("Bahasa Indonesia"))
            compose.onNodeWithText("Bahasa Indonesia").performClick().assertIsSelected()
            compose.onNode(scroll).performScrollToIndex(0)
            compose.onNodeWithText("Tampilan").assertIsDisplayed()
            compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNode(hasText("Pengaturan") and isSelectable()).assertIsSelected()
            assertSame(activity, compose.activity)
            assertEquals(AppLanguage.INDONESIAN, AppearancePreferences(activity).language.value)
            assertEquals(ThemeMode.LIGHT, AppearancePreferences(activity).theme.value)
            saveDeviceScreenshot("id-app-settings")
            compose.activityRule.scenario.recreate()
            compose.onNode(hasText("Pengaturan") and isSelectable()).assertIsSelected()
            compose.onNodeWithText("Tampilan").performClick()
            compose.onNode(scroll).performScrollToNode(hasText("English"))
            compose.onNodeWithText("English").performClick().assertIsSelected()
            compose.onNode(scroll).performScrollToIndex(0)
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNode(hasText("Settings") and isSelectable()).assertIsSelected()
            assertEquals(AppLanguage.ENGLISH, AppearancePreferences(compose.activity).language.value)
        } finally {
            compose.runOnIdle {
                preferences.setLanguage(original)
                preferences.setTheme(originalTheme)
            }
        }
    }

    @Test fun everyCategoryOpensAnIndependentPageAndReturnsToTheIndex() {
        val preferences = (compose.activity.application as MovieApp).container.appearance
        val original = preferences.language.value
        val scroll = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        try {
            compose.runOnIdle { preferences.setLanguage(AppLanguage.ENGLISH) }
            compose.onNode(hasText("Settings") and isSelectable()).performClick()
            for (name in listOf("Appearance", "Extensions & sources", "Streaming & player", "Downloads & storage", "Network", "Credits & info")) {
                compose.onNode(scroll).performScrollToNode(hasText(name))
                compose.onNodeWithText(name).performClick()
                compose.onNodeWithText(name).assertIsDisplayed()
                compose.onNode(hasText("Settings") and isSelectable()).assertDoesNotExist()
                compose.onNodeWithContentDescription("Back").performClick()
                compose.onNode(hasText("Settings") and isSelectable()).assertIsSelected()
            }
        } finally {
            compose.runOnIdle { preferences.setLanguage(original) }
        }
    }
}
