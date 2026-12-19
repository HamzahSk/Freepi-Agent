package com.moviro.app

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.watchKeyFromDetail
import com.moviro.app.ui.PlayOnDetailEntry
import com.moviro.app.ui.Routes
import com.moviro.app.ui.navigateContinue
import com.moviro.app.ui.screens.DetailScreen
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.theme.MoviRoTheme
import com.moviro.app.ui.viewModelFactory
import com.moviro.app.ui.viewmodel.DetailViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class WatchResumeNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun hubEntryPointsShareResumeTargetAndExplicitEpisodeStillWins() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val repository = WatchFixture.repository(database)
        val fifthKey = watchKeyFromDetail(WatchFixture.fifth)
        val secondKey = watchKeyFromDetail(WatchFixture.second)
        val recent = runBlocking {
            repository.saveProgress(secondKey, 120_000, 1_000_000, updatedAt = 1)
            repository.saveProgress(fifthKey, 754_000, 1_000_000, updatedAt = 2)
            requireNotNull(repository.getProgress(fifthKey))
        }
        val openers = listOf("Home title", "Search result", "Favorite title")
        val loaded = AtomicReference<String?>()
        var played: String? = null
        try {
            compose.setContent {
                AppLocale(AppLanguage.ENGLISH) { MoviRoTheme {
                    val nav = rememberNavController()
                    val current by nav.currentBackStackEntryAsState()
                    NavHost(nav, startDestination = "fixture") {
                        composable("fixture") {
                            Column {
                                openers.forEach { source ->
                                    Button(onClick = { nav.navigate(Routes.detail(WatchFixture.hub.slug)) }) { Text(source) }
                                }
                                Button(onClick = { nav.navigateContinue(recent) }) { Text("Resume card") }
                                Button(onClick = { nav.navigate(Routes.detail(secondKey.id)) }) { Text("Episode history") }
                            }
                        }
                        composable(Routes.DETAIL, listOf(navArgument("slug") { type = NavType.StringType },
                            navArgument("resume") { type = NavType.BoolType; defaultValue = false })) { entry ->
                            val slug = requireNotNull(entry.arguments?.getString("slug"))
                            val vm: DetailViewModel = viewModel(factory = viewModelFactory { DetailViewModel(repository, slug) })
                            val state by vm.state.collectAsStateWithLifecycle()
                            SideEffect { if (!state.loading && !state.loadingProgress) loaded.set(slug) }
                            PlayOnDetailEntry(current?.id == entry.id, entry.arguments?.getBoolean("resume") == true,
                                vm.state, allowAutoPlay = { true }, onPlay = { slug, _ -> played = slug })
                            DetailScreen(state, false, { nav.popBackStack() }, { target, _ -> played = target },
                                {}, { played = it }, {}, {}, {}, onInlinePlay = { played = it })
                        }
                    }
                } }
            }
            val details = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            openers.forEach { source ->
                loaded.set(null)
                compose.onNodeWithText(source).performClick()
                compose.waitUntil(5_000) { loaded.get() == WatchFixture.hub.slug }
                details.performScrollToNode(hasText("Continue watching"))
                // Auto-play is allowed here, so opening the hub starts the
                // last watched episode (Season 2 Episode 5), the same
                // target the Continue watching button uses below.
                compose.runOnIdle { assertEquals(fifthKey.id, played); played = null }
                compose.onNodeWithText("Continue watching").performClick()
                compose.runOnIdle { assertEquals(fifthKey.id, played); played = null }
                details.performScrollToNode(hasText("12:34", substring = true))
                compose.onNodeWithText("12:34", substring = true).assertIsDisplayed()
                details.performScrollToNode(hasText("Last watched"))
                compose.onNodeWithText("Episode 5").assertIsDisplayed()
                // The episode details button opens the all-episodes sheet;
                // its close (X) button dismisses it without playing.
                compose.onNodeWithText("Episode details").performClick()
                compose.onNodeWithContentDescription("Close").assertIsDisplayed()
                compose.runOnIdle { assertNull(played) }
                compose.onNodeWithContentDescription("Close").performClick()
                // Reopening in the same destination must show the sheet
                // again (not an invisible restored layer) and dismissing
                // it again must leave the detail screen tappable below.
                compose.onNodeWithText("Episode details").performClick()
                compose.onNodeWithContentDescription("Close").assertIsDisplayed()
                compose.onNodeWithContentDescription("Close").performClick()
                compose.onNodeWithText("Season 1").performClick()
                compose.onNodeWithText("Episode 2").performClick()
                compose.runOnIdle { assertEquals(secondKey.id, played); played = null }
                details.performScrollToIndex(0)
                compose.onNodeWithContentDescription("Back").performClick()
            }
            compose.onNodeWithText("Episode history").performClick()
            compose.waitUntil(5_000) { loaded.get() == secondKey.id }
            details.performScrollToNode(hasText("Continue watching"))
            // An explicit episode page keeps its own target: auto-play
            // starts that episode, not the series' last watched one.
            compose.runOnIdle { assertEquals(secondKey.id, played); played = null }
            compose.onNodeWithText("Continue watching").performClick()
            compose.runOnIdle { assertEquals(secondKey.id, played); played = null }
            details.performScrollToIndex(0)
            compose.onNodeWithContentDescription("Back").performClick()

            compose.onNodeWithText("Resume card").performClick()
            compose.waitUntil(5_000) { loaded.get() == WatchFixture.hub.slug }
            details.performScrollToNode(hasText("Continue watching"))
            compose.runOnIdle { assertEquals(fifthKey.id, played) }
        } finally {
            database.close()
        }
    }
}
