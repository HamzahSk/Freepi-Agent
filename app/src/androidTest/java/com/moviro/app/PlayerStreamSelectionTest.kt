package com.moviro.app

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.download.DownloadChoice
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.model.StreamSource
import com.moviro.app.ui.viewModelFactory
import com.moviro.app.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class PlayerStreamSelectionTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val detail = WatchFixture.movie
    private val daily = detail.sources[0]
    private val okru = detail.sources[1]

    @Test fun separateQualityUrlUsesItsOriginAndLateResolveCannotReplaceNewServer() = runBlocking {
        val movie = mediaFixture(context)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val returned = CompletableDeferred<Unit>()
        val requests = CopyOnWriteArrayList<StreamSource>()
        val dailyHigh = candidate("Dailymotion", 720)
        val dailyLow = candidate("Dailymotion", 360)
        val okruLow = candidate("Okru", 480)
        val okruHigh = candidate("Okru", 720)
        try {
            withPlayer(
                candidates = { source -> if (source == daily) listOf(dailyHigh, dailyLow) else listOf(okruHigh, okruLow) },
                resolve = { source ->
                    requests += source
                    val variant = requireNotNull(source.candidate)
                    assertEquals(if (variant.server == "Okru") okru.provider else daily.provider, source.provider)
                    if (variant == dailyLow) {
                        withContext(NonCancellable) {
                            entered.complete(Unit)
                            release.await()
                            returned.complete(Unit)
                        }
                    }
                    variant.resolveTo(movie)
                },
            ) { viewModel, repository ->
                withTimeout(10_000L) { viewModel.state.first { it.activeServer == "Dailymotion" && it.isPlaying && !it.findingServers } }
                onMain {
                    viewModel.player.pause()
                    viewModel.seekTo(4_000L)
                    viewModel.setSpeed(1.25f)
                    viewModel.selectQuality(360, "Dailymotion")
                }
                withTimeout(10_000L) { entered.await() }
                assertNull(viewModel.state.value.activeServer)
                assertTrue(viewModel.state.value.qualities.isEmpty())
                onMain { viewModel.selectServer("Okru") }
                val accepted = withTimeout(10_000L) { viewModel.state.first { it.activeServer == "Okru" && !it.buffering } }
                assertEquals(okruLow.url, accepted.resolved?.candidateUrl)
                release.complete(Unit)
                withTimeout(10_000L) { returned.await() }
                onMain {
                    assertEquals("Okru", viewModel.state.value.activeServer)
                    assertEquals(4_000L, viewModel.player.currentPosition)
                    assertFalse(viewModel.player.playWhenReady)
                    assertEquals(1.25f, viewModel.player.playbackParameters.speed)
                }
                assertEquals(listOf(dailyHigh, dailyLow, okruLow), requests.map { it.candidate })
                val downloads = repository.downloadCandidates(detail)
                val choice = repository.downloadChoices(detail, downloads.filter { it.candidate == okruHigh }).single()
                assertEquals(okruHigh.url, choice.stream.candidateUrl)
                assertEquals(okruHigh.headers, choice.stream.headers)
                assertEquals(okru.provider, requests.last().provider)
            }
        } finally {
            release.complete(Unit)
            movie.delete()
        }
    }

    @Test fun definitiveMediaErrorSwitchesServerWithoutWaitingAndAllFailuresAreTerminal() = runBlocking {
        val movie = mediaFixture(context)
        val missing = File(context.cacheDir, "missing-${movie.name}")
        val alternateFails = AtomicBoolean(false)
        val dailyOption = candidate("Dailymotion", 720)
        val okruOption = candidate("Okru", 480)
        val requests = CopyOnWriteArrayList<StreamCandidate>()
        try {
            withPlayer(
                candidates = { source -> listOf(if (source == daily) dailyOption else okruOption) },
                resolve = { source ->
                    val variant = requireNotNull(source.candidate)
                    requests += variant
                    variant.resolveTo(if (variant == dailyOption || alternateFails.get()) missing else movie)
                },
            ) { viewModel, _ ->
                val switched = withTimeout(10_000L) { viewModel.state.first { it.activeServer == "Okru" && !it.buffering } }
                assertEquals("Okru", switched.switchedServer)
                assertEquals(listOf(dailyOption, okruOption), requests.toList())
                alternateFails.set(true)
                onMain { viewModel.retry() }
                val failed = withTimeout(10_000L) { viewModel.state.first { it.error != null } }
                assertNull(failed.activeServer)
                assertNull(failed.selectedQualityHeight)
                assertNull(failed.resolved)
                assertFalse(failed.resolving || failed.buffering)
                assertNotNull(failed.error)
                assertEquals(listOf(dailyOption, okruOption, dailyOption, okruOption), requests.toList())
            }
        } finally {
            movie.delete()
        }
    }

    private suspend fun withPlayer(
        candidates: suspend (StreamSource) -> List<StreamCandidate>,
        resolve: suspend (StreamSource) -> ResolvedStream,
        block: suspend (PlayerViewModel, MovieRepository) -> Unit,
    ) {
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val repository = WatchFixture.repository(database, onDetail = { detail }, resolve = { _, source -> resolve(source) },
            candidates = candidates, downloadChoices = { listOf(DownloadChoice(it.label, it)) })
        val store = ViewModelStore()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        lateinit var viewModel: PlayerViewModel
        try {
            onMain {
                viewModel = ViewModelProvider(store, viewModelFactory {
                    PlayerViewModel(context, repository, OkHttpClient(), scope, detail.slug, 0)
                })[PlayerViewModel::class.java]
            }
            block(viewModel, repository)
        } finally {
            onMain { store.clear() }
            scope.cancel()
            database.close()
        }
    }

    private fun candidate(server: String, height: Int) =
        StreamCandidate(server, "$server - ${height}p", "https://fixture.test/$server/$height", height, "audio/wav", mapOf("X-Fixture" to server))

    private fun StreamCandidate.resolveTo(file: File) =
        ResolvedStream(server, Uri.fromFile(file).toString(), mimeType, headers, subtitles, name, candidateUrl = url)

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync { block() }

    private fun mediaFixture(context: Context): File {
        val bytes = 20 * 8_000 * 2
        val wav = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + bytes); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(8_000); putInt(16_000); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(bytes)
        }.array()
        return File.createTempFile("server-selection", ".wav", context.cacheDir).also { it.writeBytes(wav) }
    }
}
