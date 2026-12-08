package rofil.movie.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import rofil.movie.app.data.AppLanguage
import rofil.movie.app.data.AppearancePreferences

@RunWith(AndroidJUnit4::class)
class AppLanguageDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun settingsUpdatesVisibleUiInPlaceAndPersistsAfterRelaunch() {
        val activity = compose.activity
        val preferences = (activity.application as MovieApp).container.appearance
        val original = preferences.language.value
        val scroll = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        try {
            compose.runOnIdle { preferences.setLanguage(AppLanguage.ENGLISH) }
            compose.onNode(hasText("Settings") and isSelectable()).performClick()
            compose.onNode(scroll).performScrollToNode(hasText("Bahasa Indonesia"))
            compose.onNodeWithText("Bahasa Indonesia").performClick().assertIsSelected()
            compose.onNode(hasText("Pengaturan") and isSelectable()).assertIsSelected()
            assertSame(activity, compose.activity)
            assertEquals(AppLanguage.INDONESIAN, AppearancePreferences(activity).language.value)
            saveDeviceScreenshot("id-app-settings")
            compose.activityRule.scenario.recreate()
            compose.onNode(hasText("Pengaturan") and isSelectable()).assertIsSelected()
            compose.onNode(scroll).performScrollToNode(hasText("English"))
            compose.onNodeWithText("English").performClick().assertIsSelected()
            compose.onNode(hasText("Settings") and isSelectable()).assertIsSelected()
            assertEquals(AppLanguage.ENGLISH, AppearancePreferences(compose.activity).language.value)
        } finally {
            compose.runOnIdle { preferences.setLanguage(original) }
        }
    }
}
