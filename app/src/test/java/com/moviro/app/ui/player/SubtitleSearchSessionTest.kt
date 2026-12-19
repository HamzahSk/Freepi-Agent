package com.moviro.app.ui.player

import com.moviro.app.R
import com.moviro.app.data.model.SubtitleTrack
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SubtitleOperationException
import com.moviro.app.data.remote.SubtitleProviderUnavailableException
import com.moviro.app.data.subtitle.DownloadedSubtitle
import com.moviro.app.data.subtitle.OnlineSubtitleProvider
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import com.moviro.app.data.subtitle.OnlineSubtitleResult
import com.moviro.app.data.subtitle.SubtitleSearchHit
import com.moviro.app.ui.viewmodel.SubtitleSearchSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleSearchSessionTest {
    private val original = SubtitleTrack("Source", "https://fixture.test/source.vtt", "en", mapOf("Referer" to "https://fixture.test/"))
    private val result = OnlineSubtitleResult("sr1", "A release", "id", 1, 2)
    private val query = OnlineSubtitleQuery("A series", 2026, 1, 2, "id")
    private val provider = object : OnlineSubtitleProvider {
        override suspend fun searchSubtitles(query: OnlineSubtitleQuery) = error("Unused fixture")
        override suspend fun subtitleFile(id: String) = error("Unused fixture")
    }
    private val hit = SubtitleSearchHit(result, provider)

    @Test fun `search and download errors do not mutate source subtitles and retry adds a track`() = runTest {
        var failSearch = true
        var failDownload = true
        var downloads = 0
        val sourceTracks = listOf(original)
        val attached = mutableListOf<DownloadedSubtitle>()
        val session = SubtitleSearchSession(this, { content, request ->
            assertEquals("episode", content)
            assertEquals(query, request)
            if (failSearch) throw SubtitleOperationException("Fixture extension error")
            listOf(hit)
        }, { selected ->
            downloads++
            if (failDownload) throw SubtitleOperationException("Fixture subtitle error")
            DownloadedSubtitle(selected.result, byteArrayOf(1))
        }, { _, subtitle -> attachFixtureSubtitle(sourceTracks, attached, subtitle) })

        session.open("episode", query)
        assertFalse(session.state.value!!.searching)
        session.submit()
        assertTrue(session.state.value!!.searching)
        advanceUntilIdle()
        assertEquals(R.string.subtitle_search_failed, session.state.value?.searchError)
        assertFalse(session.state.value!!.searching)
        assertEquals(listOf(original), sourceTracks)
        failSearch = false
        session.submit()
        advanceUntilIdle()
        assertEquals(listOf(hit), session.state.value?.results)
        assertEquals(0, downloads)
        session.select(hit)
        advanceUntilIdle()
        assertEquals(R.string.subtitle_load_failed, session.state.value?.downloadError)
        assertEquals(hit, session.state.value?.failedDownload)
        assertTrue(attached.isEmpty())
        assertEquals(listOf(original), sourceTracks)
        failDownload = false
        session.select(hit)
        advanceUntilIdle()
        assertNull(session.state.value)
        assertEquals(listOf(result), attached.map { it.result })
        assertEquals(listOf(original), sourceTracks)
    }

    @Test fun `editing and changing episode discard late results and late downloads`() = runTest {
        val calls = mutableListOf<Pair<String, String>>()
        val attachments = mutableListOf<String>()
        val session = SubtitleSearchSession(this, { content, request ->
            calls += content to request.title
            if (content == "old" && request.title == query.title) withContext(NonCancellable) { delay(200) }
            listOf(hit.copy(result = result.copy(title = request.title)))
        }, { selected ->
            withContext(NonCancellable) { delay(300) }
            DownloadedSubtitle(selected.result, byteArrayOf(1))
        }, { content, _ -> attachments.add(content) })

        session.open("old", query)
        session.submit()
        runCurrent()
        session.edit { it.copy(title = "Edited", languageCode = null) }
        session.submit()
        advanceUntilIdle()
        assertEquals("Edited", session.state.value?.results?.single()?.result?.title)
        session.select(session.state.value!!.results.single())
        runCurrent()
        session.open("new", query.copy(episode = 3))
        session.submit()
        advanceUntilIdle()
        assertEquals(listOf("old" to query.title, "old" to "Edited", "new" to query.title), calls)
        assertEquals(3, session.state.value?.query?.episode)
        assertTrue(attachments.isEmpty())
    }

    @Test fun `valid subtitle blocked by playback state remains retryable without a load failure`() = runTest {
        var playbackReady = false
        val sourceTracks = listOf(original)
        val attached = mutableListOf<DownloadedSubtitle>()
        val session = SubtitleSearchSession(this, { _, _ -> listOf(hit) }, {
            DownloadedSubtitle(it.result, byteArrayOf(1))
        }, { _, subtitle -> playbackReady && attachFixtureSubtitle(sourceTracks, attached, subtitle) })
        session.open("episode", query)
        session.submit()
        advanceUntilIdle()
        session.select(hit)
        advanceUntilIdle()
        assertEquals(R.string.subtitle_attach_unavailable, session.state.value?.downloadError)
        assertEquals(hit, session.state.value?.failedDownload)
        assertTrue(attached.isEmpty())

        playbackReady = true
        session.select(hit)
        advanceUntilIdle()
        assertNull(session.state.value)
        assertEquals(listOf(result), attached.map { it.result })
    }

    @Test fun `opening and reopening are passive and rapid submits share one search`() = runTest {
        var requests = 0
        val session = SubtitleSearchSession(this, { identity, request ->
            assertEquals("saved-episode", identity)
            assertEquals(query, request)
            requests++
            delay(100)
            emptyList()
        }, { error("No results to fetch") }, { _, _ -> error("Nothing to attach") })
        session.open("download-id", query, "saved-episode")
        repeat(10) { session.open("download-id", query, "saved-episode") }
        advanceUntilIdle()
        assertEquals(0, requests)
        session.submit()
        runCurrent()
        repeat(10) { session.submit() }
        advanceUntilIdle()
        assertEquals(1, requests)
        assertTrue(session.state.value!!.searched)
        assertTrue(session.state.value!!.results.isEmpty())
        assertNull(session.state.value?.searchError)
        session.close()
        session.open("download-id", query, "saved-episode")
        advanceUntilIdle()
        assertEquals(1, requests)
    }

    private fun attachFixtureSubtitle(source: List<SubtitleTrack>, attached: MutableList<DownloadedSubtitle>, subtitle: DownloadedSubtitle): Boolean {
        assertEquals(listOf(original), source)
        return attached.add(subtitle)
    }

    @Test fun `missing metadata can be edited and offline and missing provider are retryable`() = runTest {
        var online = false
        var configured = false
        val session = SubtitleSearchSession(this, { _, request ->
            assertEquals("Manual title", request.title)
            assertEquals("id", request.languageCode)
            if (!online) throw NetworkUnavailableException()
            if (!configured) throw SubtitleProviderUnavailableException()
            listOf(hit)
        }, { throw NetworkUnavailableException() }, { _, _ -> error("Unexpected attach") })
        session.open("download-without-title", query.copy(title = ""))
        assertFalse(session.state.value!!.searching)
        session.edit { it.copy(title = "Manual title") }
        session.submit()
        advanceUntilIdle()
        assertEquals(R.string.subtitle_network_required, session.state.value?.searchError)
        online = true
        session.submit()
        advanceUntilIdle()
        assertEquals(R.string.subtitle_provider_unavailable, session.state.value?.searchError)
        configured = true
        session.submit()
        advanceUntilIdle()
        session.select(hit)
        advanceUntilIdle()
        assertEquals(R.string.subtitle_network_required, session.state.value?.downloadError)
        assertEquals(hit, session.state.value?.failedDownload)
    }
}
