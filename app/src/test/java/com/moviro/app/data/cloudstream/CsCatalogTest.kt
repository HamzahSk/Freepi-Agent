@file:Suppress("DEPRECATION_ERROR")
package com.moviro.app.data.cloudstream

import com.lagradost.cloudstream3.*
import com.moviro.app.R
import com.moviro.app.core.userMessage
import com.moviro.app.data.remote.CatalogDetailException
import com.moviro.app.data.remote.DetailFailure
import com.moviro.app.data.remote.ExtensionUnavailableException
import com.moviro.app.data.remote.NetworkUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.UnknownHostException

/** Pure API contract tests; fake provider payloads are not live playback evidence. */
class CsCatalogTest {
    private val plugin = "cs-" + "a".repeat(24)

    @Test fun `catalog collections keep distinct routes and discard unusable routes`(): Unit = runBlocking {
        val original = MovieSearchResponse("Same title", "https://fixture.test/one", "Fixture", TvType.Movie)
        val other = original.copy(url = "https://fixture.test/two")
        val results = listOf(original, original.copy(), original.copy(name = "No route", url = " "), other)
        val provider = object : MainAPI() {
            override var name = "Fixture"
            override val hasMainPage = true
            override val mainPage = listOf(MainPageData("Section", "section"))
            override suspend fun getMainPage(page: Int, request: MainPageRequest) =
                HomePageResponse(listOf(HomePageList("Shelf", results)), false)

            override suspend fun search(query: String, page: Int) = SearchResponseList(results, false)

            override suspend fun load(url: String) = MovieLoadResponse("Detail", url, name, TvType.Movie, "media")
                .apply { recommendations = results }
        }
        val catalog = CsCatalogDataSource({ listOf(provider) }, { plugin })
        val home = catalog.home()
        val firstSlug = CsIdentity(plugin, provider.name, original.url).slug()
        val expected = listOf(firstSlug, CsIdentity(plugin, provider.name, other.url).slug())
        val shelf = home.shelves.single()
        val collections = listOf(
            home.featured,
            shelf.movies,
            catalog.list(requireNotNull(shelf.path)).items,
            catalog.search("title").items,
            catalog.detail(firstSlug).related,
        )
        for (collection in collections) assertEquals(expected, collection.map { it.slug })
    }

    @Test fun legacyAndPartialFailuresKeepIndependentCursors(): Unit = runBlocking {
        val calls = mutableListOf<String>()
        var fail = true
        val legacy = object : MainAPI() {
            override var name = "Legacy"
            override suspend fun search(query: String): List<SearchResponse> {
                calls += "legacy:$query"
                return listOf(MovieSearchResponse("Old", "https://fixture.test/old", name, TvType.Movie))
            }
        }
        val paged = object : MainAPI() {
            override var name = "Paged"
            override suspend fun search(query: String, page: Int): SearchResponseList {
                calls += "$query:$page"
                if (fail) throw java.io.IOException("offline")
                return SearchResponseList(emptyList(), page < 3)
            }
        }
        val catalog = CsCatalogDataSource({ listOf(legacy, paged) }, { plugin })
        val first = catalog.search("original")
        assertTrue(first.incomplete)
        assertTrue(first.hasMore)
        assertEquals(1, first.page)
        fail = false
        val retry = catalog.list(first.nextPageUrl!!)
        assertEquals(2, retry.page)
        assertTrue(retry.hasMore) // Empty pages must still honor hasNext.
        val next = catalog.list(retry.nextPageUrl!!)
        assertEquals(3, next.page)
        val end = catalog.list(next.nextPageUrl!!)
        assertEquals(4, end.page)
        assertFalse(end.hasMore)
        assertEquals(listOf("legacy:original", "original:1", "original:1", "original:2", "original:3"), calls)
    }

    @Test fun upstreamCardsKeepMetadataAndDoNotInferPreviewFromTrailers(): Unit = runBlocking {
        val response = MovieSearchResponse("Title", "https://fixture.test/movie", "Fixture", TvType.Movie,
            posterUrl = "https://fixture.test/poster", year = 2025, score = null).apply {
                posterHeaders = mapOf("Referer" to "https://fixture.test/")
                quality = SearchQuality.HD
            }
        val provider = object : MainAPI() {
            override var name = "Fixture"
            override val hasMainPage = true
            override val mainPage = listOf(MainPageData("Shelf", "opaque"))
            override suspend fun getMainPage(page: Int, request: MainPageRequest) =
                HomePageResponse(listOf(HomePageList("Shelf", listOf(response))), false)
            override suspend fun search(query: String, page: Int) = SearchResponseList(listOf(response), false)
            override suspend fun load(url: String) = MovieLoadResponse("Title", url, name, TvType.Movie, "opaque")
                .apply { recommendations = listOf(response) }
        }
        val catalog = CsCatalogDataSource({ listOf(provider) }, { plugin })
        val home = catalog.home()
        val card = home.featured.single()
        val collections = listOf(home.shelves.single().movies, catalog.search("q").items,
            catalog.list(home.shelves.single().path!!).items, catalog.detail(card.slug).related)
        for (cards in collections) {
            assertEquals(card, cards.single())
            assertNull(cards.single().videoPreview)
            assertEquals("2025", cards.single().year)
            assertEquals("HD", cards.single().quality)
            assertEquals(response.posterHeaders, cards.single().posterHeaders)
        }
    }

    // Public class matches the public getter on a separately loaded extension card.
    class PreviewCard(
        private val card: SearchResponse,
        val videoPreview: String,
        val videoPreviewHeaders: Map<String, String> = emptyMap(),
        val year: Int? = 2025,
    ) : SearchResponse by card

    @Test fun optionalExtensionPreviewSurvivesAllCatalogRoutes(): Unit = runBlocking {
        val original = MovieSearchResponse("Title", "https://fixture.test/movie", "Fixture", TvType.Movie)
            .apply { posterHeaders = mapOf("Cookie" to "poster-only") }
        val url = "https://media.fixture.test/clip.webm?sig=a%2Fb%2Bc&expires=123"
        val headers = mapOf("Referer" to "https://fixture.test/", "User-Agent" to "Fixture")
        val response = PreviewCard(original, url, headers)
        val provider = object : MainAPI() {
            override var name = "Fixture"
            override val hasMainPage = true
            override val mainPage = listOf(MainPageData("Shelf", "opaque"))
            override suspend fun getMainPage(page: Int, request: MainPageRequest) =
                HomePageResponse(listOf(HomePageList("Shelf", listOf(response))), false)
            override suspend fun search(query: String, page: Int) = SearchResponseList(listOf(response), page < 2)
            override suspend fun load(url: String) = MovieLoadResponse("Title", url, name, TvType.Movie, "opaque")
                .apply { recommendations = listOf(response) }
        }
        val catalog = CsCatalogDataSource({ listOf(provider) }, { plugin })
        val home = catalog.home()
        val search = catalog.search("q")
        val card = home.featured.single()
        val collections = listOf(home.featured, home.shelves.single().movies, search.items,
            catalog.list(search.nextPageUrl!!).items,
            catalog.list(home.shelves.single().path!!).items, catalog.detail(card.slug).related)
        for (cards in collections) {
            val mapped = cards.single()
            assertEquals(url, mapped.videoPreview?.url)
            assertEquals(headers, mapped.videoPreview?.headers)
            assertEquals("2025", mapped.year)
            assertEquals(original.posterUrl, mapped.poster)
            assertFalse(mapped.videoPreview!!.headers.containsKey("Cookie"))
        }
    }

    @Test fun optionalPreviewRejectsInvalidUrlsAndNeverBorrowsPosterHeaders() {
        val original = MovieSearchResponse("Title", "https://fixture.test/movie", "Fixture", TvType.Movie)
            .apply { posterHeaders = mapOf("Cookie" to "poster-only") }
        assertNull(original.cardVideoPreview())
        for (url in listOf("", " ", "javascript:clip.mp4", "//media.test/clip", "https://bad host/clip", "https://user:pass@media.test/clip")) {
            assertNull(PreviewCard(original, url).cardVideoPreview())
        }
        val preview = PreviewCard(original, "https://media.test/opaque?id=%2F").cardVideoPreview()!!
        assertEquals("https://media.test/opaque?id=%2F", preview.url)
        assertTrue(preview.headers.isEmpty())
    }

    private class Provider(override var name: String) : MainAPI() {
        override val hasMainPage = true
        override val mainPage = listOf(MainPageData("Original category", "opaque-category"))
        override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
            check(request.data == "opaque-category")
            return HomePageResponse(listOf(HomePageList("Original shelf", listOf(MovieSearchResponse("Title", "https://example.com/$page", name, TvType.Movie)))), page < 2)
        }
        override suspend fun search(query: String, page: Int): SearchResponseList = SearchResponseList(
            listOf(MovieSearchResponse(query, "https://example.com/$page", name, TvType.Movie)), page < 2)
        override suspend fun load(url: String): LoadResponse = when {
            url.endsWith("movie") -> MovieLoadResponse("Movie", url, name, TvType.Movie, "opaque-movie-data", plot = "Plot", duration = 90)
            url.endsWith("live") -> LiveStreamLoadResponse("Live", url, name, "opaque-live-data")
            url.endsWith("anime") -> newAnimeLoadResponse("Anime", url, TvType.Anime) {
                episodes = mutableMapOf(
                    DubStatus.Subbed to listOf(Episode("sub-1", "Sub 1", 1, 1)),
                    DubStatus.Dubbed to listOf(Episode("dub-1", "Dub 1", 1, 1)),
                )
            }
            else -> TvSeriesLoadResponse("Series", url, name, TvType.TvSeries, listOf(
                Episode("special-zero", "Special", 0, 0), Episode("second-season", "Second", 2, 3)))
        }
    }
    private fun catalog(): CsCatalogDataSource = CsCatalogDataSource(object : CsProviderRegistry {
        override suspend fun providers(id: String): List<MainAPI> { assertEquals(plugin, id); return listOf(Provider("A"), Provider("B")) }
    }, { plugin })

    @Test fun `invalid identities do not load an extension and unavailable providers are never replaced`(): Unit = runBlocking {
        var lookedUp = 0
        val catalog = CsCatalogDataSource({ id ->
            assertEquals(plugin, id)
            lookedUp++
            listOf(Provider("Other"))
        }, { error("Detail must not fall back to the selected extension") })

        for (slug in listOf("legacy-slug", "cs1:broken", CsIdentity(plugin, "", "opaque").slug(), CsIdentity(plugin, "Other", " ").slug())) {
            val failure = runCatching { catalog.detail(slug, false) }.exceptionOrNull() as CatalogDetailException
            assertEquals(DetailFailure.INVALID_IDENTITY, failure.reason)
            assertEquals(R.string.error_detail_identity, failure.userMessage())
        }
        assertEquals(0, lookedUp)
        val missing = runCatching { catalog.detail(CsIdentity(plugin, "Missing", "opaque").slug(), true) }.exceptionOrNull()
        assertTrue(missing is ExtensionUnavailableException)
        assertEquals(R.string.error_source, missing!!.userMessage())
        assertEquals(1, lookedUp)
    }

    @Test fun `empty detail is not retried automatically and a forced retry sends the same opaque data`(): Unit = runBlocking {
        val route = CsIdentity(plugin, "Bound", "{\"id\":\"opaque\"} ")
        var loads = 0
        val provider = object : MainAPI() {
            override var name = route.provider
            override suspend fun load(url: String): LoadResponse? {
                assertEquals(route.url, url)
                return if (++loads == 1) null else MovieLoadResponse("Title", url, name, TvType.Movie, "opaque-playback-data")
            }
        }
        val catalog = CsCatalogDataSource({ listOf(Provider("Other"), provider) }, { error("Unexpected selection") })
        val failure = runCatching { catalog.detail(route.slug(), false) }.exceptionOrNull() as CatalogDetailException
        assertEquals(DetailFailure.EMPTY_RESPONSE, failure.reason)
        assertEquals(R.string.details_unavailable, failure.userMessage())
        assertEquals(1, loads)
        assertEquals("Title", catalog.detail(route.slug(), true).title)
        assertEquals(2, loads)
    }

    @Test fun `provider exception transport error and cancellation keep their separate meanings`(): Unit = runBlocking {
        val route = CsIdentity(plugin, "Bound", "opaque")
        val cancelled = CancellationException("Cancelled by caller")
        val bugs = listOf(IllegalStateException("Provider bug"), UnknownHostException("Fixture host"), IllegalStateException(cancelled))
        val errors = bugs.iterator()
        val provider = object : MainAPI() {
            override var name = route.provider
            override suspend fun load(url: String): LoadResponse? = throw errors.next()
        }
        val catalog = CsCatalogDataSource({ listOf(provider) }, { plugin })
        val providerError = runCatching { catalog.detail(route.slug(), false) }.exceptionOrNull() as CatalogDetailException
        assertEquals(DetailFailure.PROVIDER_FAILURE, providerError.reason)
        assertEquals(R.string.error_detail_provider, providerError.userMessage())
        assertSame(bugs[0], providerError.cause)
        val networkError = runCatching { catalog.detail(route.slug(), false) }.exceptionOrNull() as NetworkUnavailableException
        assertEquals(R.string.error_network, networkError.userMessage())
        assertSame(bugs[1], networkError.cause)
        assertTrue(runCatching { catalog.detail(route.slug(), false) }.exceptionOrNull() is CancellationException)
    }

    @Test fun shelvesAndNativePaginationRetainCategoryAndProvider(): Unit = runBlocking {
        val catalog = catalog()
        val home = catalog.home()
        assertEquals(listOf("Original shelf", "Original shelf"), home.shelves.map { it.title })
        val page1 = catalog.list(home.filters.genres.first().path)
        assertTrue(page1.hasMore)
        assertEquals("A", CsIdentity.parse(page1.items.first().slug)!!.provider)
        val page2 = catalog.list(page1.nextPageUrl!!)
        assertEquals(2, page2.page)
        assertFalse(page2.hasMore)
    }
    @Test fun searchPagesStayBoundToEachProvider(): Unit = runBlocking {
        val catalog = catalog()
        val first = catalog.search("same title")
        assertEquals(2, first.items.map { it.slug }.distinct().size)
        assertTrue(first.hasMore)
        val second = catalog.list(first.nextPageUrl!!)
        assertEquals(2, second.page)
        assertEquals(2, second.totalPages)
        assertFalse(second.hasMore)
        assertEquals(setOf("A", "B"), second.items.map { CsIdentity.parse(it.slug)!!.provider }.toSet())
    }
    @Test fun specialEpisodeZeroAndSeasonTwoHaveIndependentPlaybackIdentity(): Unit = runBlocking {
        val catalog = catalog()
        val hub = catalog.detail(CsIdentity(plugin, "A", "https://example.com/series").slug())
        assertTrue(hub.sources.isEmpty())
        val episodes = hub.series!!.episodes
        val special = catalog.detail(episodes[0].slug)
        assertEquals(0, special.sources.single().season)
        assertEquals(0, special.sources.single().episode)
        assertEquals("special-zero", special.sources.single().decodedUrl)
        val second = catalog.detail(episodes[1].slug)
        assertEquals(2, second.sources.single().season)
        assertEquals(3, second.sources.single().episode)
        assertEquals(plugin, second.sources.single().sourceId)
        assertEquals("A", second.sources.single().externalId)
        assertNotEquals(special.slug, second.slug)
    }

    @Test fun `repeated episode routes share one row but keep each playback payload`(): Unit = runBlocking {
        val provider = object : MainAPI() {
            override var name = "Fixture"
            override suspend fun load(url: String) = TvSeriesLoadResponse("Series", url, name, TvType.TvSeries, listOf(
                Episode("first", "Same name", 1, 1),
                Episode("alternate", "Same name", 1, 1),
                Episode("second", "Same name", 1, 2),
            ))
        }
        val catalog = CsCatalogDataSource({ listOf(provider) }, { plugin })
        val identity = CsIdentity(plugin, provider.name, "https://fixture.test/show")
        val first = identity.copy(season = 1, episode = 1, isEpisode = true).slug()
        val second = identity.copy(season = 1, episode = 2, isEpisode = true).slug()
        val series = requireNotNull(catalog.detail(identity.slug()).series)
        assertEquals(2, series.totalEpisodes)
        assertEquals(listOf(first, second), series.episodes.map { it.slug })
        val detail = catalog.detail(first)
        assertEquals(second, detail.series?.nextSlug)
        assertEquals(listOf("first", "alternate"), detail.sources.map { it.decodedUrl })
    }

    @Test fun incompleteSeasonUsesADistinctReorderSafeKeyWithoutInventingEpisodeNumbers(): Unit = runBlocking {
        var episodes = listOf(
            Episode("one", "Explicit season", 1, 1),
            Episode("unknown-season", "Unknown season", null, 1),
            Episode("unknown-number", "Unknown number", 1, null),
        )
        val provider = object : MainAPI() {
            override var name = "Fixture"
            override suspend fun load(url: String) = TvSeriesLoadResponse("Series", url, name, TvType.TvSeries, episodes)
        }
        val catalog = CsCatalogDataSource({ listOf(provider) }, { plugin })
        val hub = CsIdentity(plugin, provider.name, "https://fixture.test/show").slug()
        val before = requireNotNull(catalog.detail(hub).series)
        val unknown = before.seasons.single { it.number == null }.episodes.single()
        val known = before.seasons.single { it.number == 1 }.episodes.single()
        assertNotEquals(known.slug, unknown.slug)
        assertTrue(before.hasUnidentifiedEpisodes)
        val episodeBefore = catalog.detail(unknown.slug)
        assertEquals(null, episodeBefore.series?.currentSeason)
        assertEquals(1, episodeBefore.series?.currentEpisode)

        episodes = episodes.reversed()
        assertEquals(before.episodes.map { it.slug }, catalog.detail(hub).series?.episodes?.map { it.slug })
        assertEquals("unknown-season", catalog.detail(unknown.slug).sources.single().decodedUrl)
        assertEquals("one", catalog.detail(known.slug).sources.single().decodedUrl)
    }

    @Test fun moviesKeepZeroZeroAndOpaqueLoadLinksPayload(): Unit = runBlocking {
        val detail = catalog().detail(CsIdentity(plugin, "B", "https://example.com/movie").slug())
        assertEquals(0, detail.sources.single().season)
        assertEquals(0, detail.sources.single().episode)
        assertEquals("opaque-movie-data", detail.sources.single().decodedUrl)
        assertEquals(5_400_000L, detail.durationMs)
        assertEquals("Plot", detail.synopsis)
    }
    @Test fun liveStreamUsesOpaqueDataAndIsNotDownloadable(): Unit = runBlocking {
        val detail = catalog().detail(CsIdentity(plugin, "A", "https://example.com/live").slug())
        assertEquals("opaque-live-data", detail.sources.single().decodedUrl)
        assertEquals("Live", detail.contentType)
        assertFalse(detail.downloadSupported)
        assertTrue(detail.series == null)
    }
    @Test fun animeDubVariantsKeepDistinctEpisodeIdentities(): Unit = runBlocking {
        val hub = catalog().detail(CsIdentity(plugin, "A", "https://example.com/anime").slug())
        assertEquals(2, hub.series!!.episodes.size)
        val slugs = hub.series!!.episodes.map { it.slug }
        assertEquals(2, slugs.distinct().size)
        val sub = catalog().detail(slugs[0])
        val dub = catalog().detail(slugs[1])
        assertEquals("sub-1", sub.sources.single().decodedUrl)
        assertEquals("dub-1", dub.sources.single().decodedUrl)
    }
    private class PosterProvider(override var name: String) : MainAPI() {
        override var mainUrl = "https://nonton.example/"
        override val hasMainPage = true
        override val mainPage = listOf(MainPageData("Category", "opaque-category"))
        override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse =
            HomePageResponse(listOf(HomePageList("Shelf", listOf(MovieSearchResponse("P", "https://example.com/1", name, TvType.Movie)))), false)
        override suspend fun search(query: String, page: Int): SearchResponseList = SearchResponseList(
            listOf(MovieSearchResponse(query, "https://example.com/$page", name, TvType.Movie)), false)
        override suspend fun load(url: String): LoadResponse = MovieLoadResponse("P", url, name, TvType.Movie, "opaque-movie-data")
    }

    @Test fun posterHeadersFallBackToMainUrlRefererWhenExtensionOmitsThem(): Unit = runBlocking {
        val catalog = CsCatalogDataSource(object : CsProviderRegistry {
            override suspend fun providers(id: String): List<MainAPI> = listOf(PosterProvider("P"))
        }, { plugin })
        val home = catalog.home()
        assertEquals("https://nonton.example/", home.shelves.flatMap { it.movies }.single().posterHeaders["Referer"])
        val list = catalog.search("x")
        assertEquals("https://nonton.example/", list.items.single().posterHeaders["Referer"])
        val detail = catalog.detail(CsIdentity(plugin, "P", "https://example.com/movie").slug())
        assertEquals("https://nonton.example/", detail.posterHeaders["Referer"])
    }

    @Test fun homeShelfCarriesOriginalSectionRouteForSeeAll(): Unit = runBlocking {
        val catalog = catalog()
        val home = catalog.home()
        val route = home.shelves.first().path!!
        val first = catalog.list(route)
        assertTrue(first.items.isNotEmpty())
        assertNotNull(first.nextPageUrl)
        val next = catalog.list(first.nextPageUrl!!)
        assertEquals(2, next.page)
    }

    private class FailingProvider(override var name: String) : MainAPI() {
        override val hasMainPage = true
        override val mainPage = listOf(MainPageData("Broken", "broken"))
        override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse =
            throw IllegalStateException("provider down")
    }

    @Test fun oneFailingProviderDoesNotHideAnotherProvidersShelves(): Unit = runBlocking {
        val provider = Provider("Healthy")
        val catalog = CsCatalogDataSource(object : CsProviderRegistry {
            override suspend fun providers(id: String): List<MainAPI> = listOf(FailingProvider("Broken"), provider)
        }, { plugin })
        val home = catalog.home()
        assertEquals(listOf("Original shelf"), home.shelves.map { it.title })
        assertTrue(home.filters.genres.any { it.name.contains("Healthy") })
    }

    @Test fun `provider stack overflow on detail is a provider failure not a crash`(): Unit = runBlocking {
        // Regression: an extension recursing inside load() (NiceResponse
        // text/textLarge in moviro.log) threw StackOverflowError, which is
        // neither Exception nor LinkageError and crashed the DETAIL screen.
        val route = CsIdentity(plugin, "Bound", "opaque")
        val overflow = StackOverflowError("Fixture recursion")
        val provider = object : MainAPI() {
            override var name = route.provider
            override suspend fun load(url: String): LoadResponse? = throw overflow
        }
        val catalog = CsCatalogDataSource({ listOf(provider) }, { plugin })
        val failure = runCatching { catalog.detail(route.slug(), false) }.exceptionOrNull() as CatalogDetailException
        assertEquals(DetailFailure.PROVIDER_FAILURE, failure.reason)
        assertSame(overflow, failure.cause)
        assertEquals(R.string.error_detail_provider, failure.userMessage())
    }

    @Test fun `provider stack overflow on home does not hide another providers shelves`(): Unit = runBlocking {
        val broken = object : MainAPI() {
            override var name = "Broken"
            override val hasMainPage = true
            override val mainPage = listOf(MainPageData("Broken", "broken"))
            override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse =
                throw StackOverflowError("Fixture recursion")
        }
        val catalog = CsCatalogDataSource(object : CsProviderRegistry {
            override suspend fun providers(id: String): List<MainAPI> = listOf(broken, Provider("Healthy"))
        }, { plugin })
        val home = catalog.home()
        assertEquals(listOf("Original shelf"), home.shelves.map { it.title })
        assertTrue(home.filters.genres.any { it.name.contains("Healthy") })
    }
}
