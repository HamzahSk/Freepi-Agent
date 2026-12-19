package com.moviro.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.moviro.app.data.GLOBAL_SEARCH_MAX_SOURCES
import com.moviro.app.data.GlobalSearchPhase
import com.moviro.app.data.GlobalSearchProgress
import com.moviro.app.data.GlobalSearchRow
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.model.MovieCard
import com.moviro.app.ui.screens.SearchScreen
import com.moviro.app.ui.theme.MoviRoTheme
import com.moviro.app.ui.viewmodel.GlobalSearchUiState
import com.moviro.app.ui.viewmodel.SearchUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GlobalSearchUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun toggleIsAtTheTopRightAndAnnouncesItsState() {
        var state by mutableStateOf(SearchUiState())
        compose.setContent {
            MoviRoTheme {
                SearchScreen(
                    state, {}, {}, {}, {},
                    sourceId = "active", sourceOptions = listOf("active" to "Active catalog"),
                    onGlobalSearchChange = { enabled -> state = state.copy(global = if (enabled) GlobalSearchUiState(null) else null) },
                )
            }
        }

        val toggle = compose.onNodeWithContentDescription(text(R.string.search_global))
        toggle.assertIsDisplayed().assertIsOff()
        val bounds = toggle.fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.left > compose.onNodeWithText(text(R.string.search)).fetchSemanticsNode().boundsInRoot.left)
        assertTrue(bounds.center.y < compose.onNodeWithText(text(R.string.search_catalog)).fetchSemanticsNode().boundsInRoot.top)
        compose.onNodeWithText("Active catalog").assertIsDisplayed()

        toggle.performClick().assertIsOn()
        compose.onNodeWithText("Active catalog").assertDoesNotExist()
        compose.onNodeWithText(text(R.string.search_global_scope, text(R.string.all_source_languages), GLOBAL_SEARCH_MAX_SOURCES)).assertIsDisplayed()
        toggle.performClick().assertIsOff()
        compose.onNodeWithText("Active catalog").assertIsDisplayed()
    }

    @Test fun partialRowsAreClickableWithTheirOwnSourceWhileSearchContinues() {
        val fast = "cs-" + "b".repeat(24)
        val identity = CsIdentity(fast, "Provider B", "https://fixture.test/title")
        val card = MovieCard(identity.slug(), "Movie from B", identity.url, null, null, null, null, emptyList(), null)
        var clicked: String? = null
        compose.setContent {
            MoviRoTheme {
                SearchScreen(
                    SearchUiState(query = "Movie", global = GlobalSearchUiState(
                        "id", GlobalSearchProgress(GlobalSearchPhase.SEARCHING, listOf(GlobalSearchRow(fast, "Source B", listOf(card)))),
                    )),
                    onQueryChange = {}, onSubmit = {}, onMovieClick = { clicked = it.slug }, onLoadMore = {},
                )
            }
        }
        compose.onNodeWithText(text(R.string.search_global_loading_more)).assertIsDisplayed()
        compose.onNodeWithText("Source B").assertIsDisplayed()
        compose.onNode(hasText(card.title) and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(identity, CsIdentity.parseSafe(checkNotNull(clicked))) }
    }

    private fun text(id: Int, vararg args: Any) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)
}
