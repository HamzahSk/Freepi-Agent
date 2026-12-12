package com.moviro.app.data

import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.ParseException
import com.moviro.app.data.remote.SourceException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AppUpdatesTest {
    private val metadata = """{"version":"3.22.0","versionCode":3220099,"notes":"- Better playback"}"""

    @Test fun dailyLimitSurvivesRestartAndExpiresAtExactly24Hours() = runBlocking {
        var timestamp = 100L
        var saved: Long? = null
        val requests = AtomicInteger()
        fun checker() = AppUpdates(3210099, { saved }, { saved = it; true }, { requests.incrementAndGet(); metadata }, { timestamp })
        assertEquals("3.22.0", checker().check()?.version)
        timestamp += AppUpdates.INTERVAL_MS - 1
        assertNull(checker().check())
        assertEquals(1, requests.get())
        timestamp++
        assertEquals("3.22.0", checker().check()?.version)
        assertEquals(2, requests.get())
    }

    @Test fun failureStillConsumesDailyAttemptAndUnwritablePreferencesPreventNetwork() = runBlocking {
        var saved: Long? = null
        val requests = AtomicInteger()
        val checker = AppUpdates(3210099, { saved }, { saved = it; true }, {
            requests.incrementAndGet()
            throw NetworkUnavailableException()
        }, { 100L })
        assertNull(checker.check())
        assertNull(checker.check())
        assertEquals(1, requests.get())
        val unwritable = AppUpdates(3210099, { null }, { false }, { error("Must not fetch") })
        assertNull(unwritable.check())
    }

    @Test fun concurrentChecksShareOneRequest() = runBlocking {
        var saved: Long? = null
        val requests = AtomicInteger()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val checker = AppUpdates(3210099, { saved }, { saved = it; true }, {
            requests.incrementAndGet()
            entered.complete(Unit)
            release.await()
            metadata
        })
        val checks = List(8) { async { checker.check() } }
        entered.await()
        release.complete(Unit)
        checks.awaitAll()
        assertEquals(1, requests.get())
    }

    @Test fun clockRollbackRebasesThrottleWithoutRequesting() = runBlocking {
        var saved: Long? = 1000L
        val checker = AppUpdates(3210099, { saved }, { saved = it; true }, { error("Must not fetch") }, { 100L })
        assertNull(checker.check())
        assertEquals(100L, saved)
        assertNull(checker.check())
    }

    @Test fun onlyNewerStableVersionsWithMatchingVersionCodeAreAccepted() {
        assertNull(AppUpdates.parseUpdate(metadata, 3220099))
        assertNull(AppUpdates.parseUpdate(metadata, 4000099))
        assertEquals("- Better playback", AppUpdates.parseUpdate(metadata, 3210099)?.notes)
        assertEquals("3.22.0", AppUpdates.parseUpdate(metadata, 3220001)?.version)
        for (invalid in listOf(metadata.replace("3.22.0", "3.22.0-beta.1"),
            metadata.replace("3220099", "9999999"), metadata.replace("3220099", "3220099.5"),
            metadata.replace("3.22.0", "3.100.0"), "<html>Unavailable</html>")) {
            assertThrows(ParseException::class.java) { AppUpdates.parseUpdate(invalid, 3210099) }
        }
    }

    @Test fun mirrorIsUsedOnlyWhenPrimaryFailsAndResponsesAreBounded() = runBlocking {
        val requests = mutableListOf<String>()
        var primary = "<html>Unavailable</html>"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request.url.host
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body((if (request.url.host == "primary.test") primary else metadata).toResponseBody()).build()
        }.build()
        val endpoints = listOf("https://primary.test/api/latest", "https://mirror.test/api/latest")
        assertEquals(metadata, AppUpdates.fetchLatest(client, endpoints))
        assertEquals(listOf("primary.test", "mirror.test"), requests)
        requests.clear()
        primary = metadata
        assertEquals(metadata, AppUpdates.fetchLatest(client, endpoints))
        assertEquals(listOf("primary.test"), requests)
        primary = "x".repeat(128 * 1024 + 1)
        assertEquals(metadata, AppUpdates.fetchLatest(client, endpoints))
        val failure = runCatching { AppUpdates.fetchLatest(client, endpoints.take(1)) }.exceptionOrNull()
        assertTrue(failure is SourceException)
    }
}
