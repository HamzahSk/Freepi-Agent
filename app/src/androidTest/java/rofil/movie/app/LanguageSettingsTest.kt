package rofil.movie.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Exercises real preferences and the live navigation tree, without provider fixtures. */
class LanguageSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun languageChangesInPlaceAndSurvivesRecreation() {
        val activity = compose.activity
        val prefs = (activity.application as MovieApp).container.appearance
        compose.runOnIdle { prefs.setLanguage("en") }
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("English").performScrollTo().performClick()
        compose.onNodeWithText("Bahasa Indonesia").performClick()
        compose.onNodeWithText("Bahasa aplikasi").assertExists()
        assertSame(activity, compose.activity)
        assertEquals("id", activity.getSharedPreferences("appearance", 0).getString("language", null))
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Bahasa aplikasi").assertExists()
        compose.onNodeWithText("English").performScrollTo().performClick()
        compose.onNodeWithText("App language").assertExists()
        compose.onNodeWithText("Home").performClick()
        compose.onNodeWithText("FREEPI").assertExists()
    }
}
