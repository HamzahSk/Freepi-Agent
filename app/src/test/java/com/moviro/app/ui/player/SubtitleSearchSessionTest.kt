package com.moviro.app.ui.player

import com.moviro.app.R
import com.moviro.app.data.model.SubtitleTrack
import com.moviro.app.data.subtitle.DownloadedSubtitle
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import com.moviro.app.data.subtitle.OnlineSubtitleResult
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
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleSearchSessionTest {
    private val original = SubtitleTrack("Source", "https://fixture.test/source.vtt", "en", mapOf("Referer" to "https://fixture.test/"))
    private val result = OnlineSubtitleResult("sr1", "A release", "id", 1, 2)
    private val query = OnlineSubtitleQuery("A series", 2026, 1, 2, "id")

    @Test fun `search and download errors do not mutate source subtitles and retry adds a track`() = runTest {
        var failSearch = true
        var failDownload = true
        var downloads = 0
        val sourceTracks = listOf(original)
        val attached = mutableListOf<DownloadedSubtitle>()
        val session = SubtitleSearchSession(this, { content, request ->
            assertEquals("episode", content)
            assertEquals(query, request)
            if (failSearch) throw IOException()
            listOf(result)
        }, { _, selected ->
            downloads++
            if (failDownload) throw IOException()
            DownloadedSubtitle(selected, byteArrayOf(1))
        }, { _, subtitle -> attachFixtureSubtitle(sourceTracks, attached, subtitle) })

        session.open("episode", query)
        assertTrue(session.state.value!!.searching)
        advanceUntilIdle()
        assertEquals(R.string.subtitle_search_failed, session.state.value?.searchError)
        assertFalse(session.state.value!!.searching)
        assertEquals(listOf(original), sourceTracks)
        failSearch = false
        session.submit()
        advanceUntilIdle()
        assertEquals(listOf(result), session.state.value?.results)
        assertEquals(0, downloads)
        session.select(result)
        advanceUntilIdle()
        assertEquals(R.string.subtitle_load_failed, session.state.value?.downloadError)
        assertEquals(result, session.state.value?.failedDownload)
        assertTrue(attached.isEmpty())
        assertEquals(listOf(original), sourceTracks)
        failDownload = false
        session.select(result)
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
            listOf(result.copy(title = request.title))
        }, { _, selected ->
            withContext(NonCancellable) { delay(300) }
            DownloadedSubtitle(selected, byteArrayOf(1))
        }, { content, _ -> attachments.add(content) })

        session.open("old", query)
        runCurrent()
        session.edit { it.copy(title = "Edited", languageCode = null) }
        session.submit()
        advanceUntilIdle()
        assertEquals("Edited", session.state.value?.results?.single()?.title)
        session.select(session.state.value!!.results.single())
        runCurrent()
        session.open("new", query.copy(episode = 3))
        advanceUntilIdle()
        assertEquals(listOf("old" to query.title, "old" to "Edited", "new" to query.title), calls)
        assertEquals(3, session.state.value?.query?.episode)
        assertTrue(attachments.isEmpty())
    }

    private fun attachFixtureSubtitle(source: List<SubtitleTrack>, attached: MutableList<DownloadedSubtitle>, subtitle: DownloadedSubtitle): Boolean {
        assertEquals(listOf(original), source)
        return attached.add(subtitle)
    }
}
