package com.moviro.app.data.download

import androidx.media3.common.MimeTypes
import com.moviro.app.data.model.SubtitleTrack
import com.moviro.app.data.subtitle.MAX_SUBTITLE_BYTES
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class OfflineSubtitleTracksTest {
    @Test fun emptyPlanAndAlternateLanguageOrVariantRoundTripWithoutDuplicateTracks() {
        assertTrue(OfflineSubtitlePlan.build(emptyList(), emptyList()).tracks.isEmpty())
        val track = SubtitleTrack("English", "https://fixture.test/track?signature=test", "EN", mapOf("X-Track" to "only"))
        val plan = OfflineSubtitlePlan.build(listOf(track, track.copy(url = track.url + "#cue", headers = mapOf("x-track" to "only")),
            track.copy(label = "English SDH"), track.copy(label = "Indonesian", language = "id")),
            listOf(OfflineSubtitleTrack("https://fixture.test/subs.m3u8", "Spanish", "es", manifestIndex = 2)))
        assertEquals(listOf("en", "en", "id", "es"), plan.tracks.map { it.language })
        assertEquals(2, plan.tracks.last().manifestIndex)
        assertEquals(plan, OfflineSubtitlePlan.read(plan.toJson()))
        assertFalse(plan.limited)
        val many = OfflineSubtitlePlan.build(List(MAX_OFFLINE_SUBTITLES + 5) { track.copy(url = "https://fixture.test/$it") }, emptyList())
        assertEquals(MAX_OFFLINE_SUBTITLES, many.tracks.size)
        assertTrue(many.limited)
    }

    @Test fun mimeAndExtensionFollowTheBytesNotTheRemoteFilename() {
        MockWebServer().use { server ->
            val cases = listOf(
                Triple("1\n00:00:00,000 --> 00:00:04,000\nSample\n", "srt", MimeTypes.APPLICATION_SUBRIP),
                Triple("WEBVTT\n\n00:00.000 --> 00:04.000\nSample\n", "vtt", MimeTypes.TEXT_VTT),
                Triple("<?xml version=\"1.0\"?><tt xmlns=\"http://www.w3.org/ns/ttml\"><body/></tt>", "ttml", MimeTypes.APPLICATION_TTML),
                Triple("[Script Info]\nScriptType: v4.00+\n[Events]\n", "ass", MimeTypes.TEXT_SSA),
            )
            val transfer = SidecarSubtitleTransfer(OkHttpClient())
            for ((fixture, extension, mime) in cases) {
                server.enqueue(MockResponse().setBody(fixture))
                val result = transfer.fetch(OfflineSubtitleTrack(server.url("/label.srt").toString(), "English", "en"), TransferCancellation())
                assertEquals(extension, result.extension)
                assertEquals(mime, result.mime)
                assertArrayEquals(fixture.encodeToByteArray(), result.bytes)
            }
        }
    }

    @Test fun crossOriginRedirectDoesNotPropagateCustomSubtitleHeaders() {
        MockWebServer().use { origin -> MockWebServer().use { cdn ->
            origin.enqueue(MockResponse().setResponseCode(302).setHeader("Location", cdn.url("/track")))
            cdn.enqueue(MockResponse().setBody("WEBVTT\n\n00:00.000 --> 00:02.000\nSample\n"))
            val track = OfflineSubtitleTrack(origin.url("/track").toString(), "English", "en", mapOf("X-Track-Credential" to "fixture"))
            assertEquals("vtt", SidecarSubtitleTransfer(OkHttpClient()).fetch(track, TransferCancellation()).extension)
            assertEquals("fixture", origin.takeRequest().getHeader("X-Track-Credential"))
            assertNull(cdn.takeRequest().getHeader("X-Track-Credential"))
        } }
    }

    @Test fun boundedAndUnsuccessfulResponsesAreNotSaved() {
        MockWebServer().use { server ->
            val track = OfflineSubtitleTrack(server.url("/track").toString(), "English", "en")
            val transfer = SidecarSubtitleTransfer(OkHttpClient())
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setBody("WEBVTT\n" + "x".repeat(MAX_SUBTITLE_BYTES)))
            assertThrows(IOException::class.java) { transfer.fetch(track, TransferCancellation()) }
            assertThrows(IllegalArgumentException::class.java) { transfer.fetch(track, TransferCancellation()) }
            val cancelled = TransferCancellation().apply { cancel() }
            assertThrows(InterruptedException::class.java) { transfer.fetch(track, cancelled) }
            assertEquals(2, server.requestCount)
        }
    }
}
