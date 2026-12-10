@file:Suppress("DEPRECATION_ERROR")

package com.moviro.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageData
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.TvType
import com.moviro.app.data.cloudstream.CsCatalogDataSource
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.model.MovieCard
import com.moviro.app.ui.components.MovieRowSection
import com.moviro.app.ui.theme.MoviRoTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CatalogShelfTest {
    @get:Rule val compose = createComposeRule()

    @Test fun repeatedExtensionResultsKeepDistinctRoutesAndScrollAnchorOnRefresh() {
        val plugin = "cs-" + "a".repeat(24)
        val provider = ShelfProvider()
        val catalog = CsCatalogDataSource({ listOf(provider) }, { plugin })
        val original = provider.movie("Same title", "original", 2024)
        val other = provider.movie("Same title", "other", 2025)
        val anchor = provider.movie("Scroll anchor", "anchor")
        val tail = (1..12).map { provider.movie("Extra $it", "extra-$it") }
        provider.movies = listOf(original, original.copy(), other, anchor) + tail
        fun loadShelf() = runBlocking { catalog.home().shelves.single().movies }
        val movies = mutableStateOf(loadShelf())
        val clicks = mutableListOf<MovieCard>()
        compose.setContent {
            MoviRoTheme { MovieRowSection("Extension shelf", movies.value, { clicks.add(it) }) }
        }

        val row = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
        compose.onNode(hasText("Same title") and hasText("2024") and hasClickAction()).performClick()
        compose.onNode(hasText("Same title") and hasText("2025") and hasClickAction()).performClick()
        compose.runOnIdle {
            assertEquals(listOf(original.url, other.url), clicks.map { CsIdentity.parse(it.slug)?.url })
        }

        row.performScrollToIndex(2)
        val anchorNode = compose.onNodeWithText(anchor.name).assertIsDisplayed()
        val before = anchorNode.fetchSemanticsNode().boundsInRoot.left
        provider.movies = listOf(provider.movie("New release", "new"), original, other, anchor, anchor.copy()) + tail
        val refreshed = loadShelf()
        compose.runOnIdle { movies.value = refreshed }
        anchorNode.assertIsDisplayed()
        assertEquals(before, anchorNode.fetchSemanticsNode().boundsInRoot.left, 1f)
    }

    private class ShelfProvider : MainAPI() {
        override var name = "Fixture"
        override val hasMainPage = true
        override val mainPage = listOf(MainPageData("Home", "fixture"))
        var movies = emptyList<MovieSearchResponse>()

        fun movie(title: String, path: String, year: Int? = null) =
            MovieSearchResponse(title, "https://catalog.test/$path", name, TvType.Movie).apply { this.year = year }

        override suspend fun getMainPage(page: Int, request: MainPageRequest) =
            HomePageResponse(listOf(HomePageList("Extension shelf", movies)), false)
    }
}
