@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app

import android.content.Context
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.moviro.app.data.download.OfflinePlayback
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.watchKeyFromDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import com.moviro.app.ui.viewModelFactory
import com.moviro.app.ui.viewmodel.PlayerUiState
import com.moviro.app.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class PlayerWatchProgressTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)

    @Test fun waitsForRoomAndResumesCorrectMediaThroughRetryBackgroundAndOffline() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val file = wavFixture(context)
        val uri = Uri.fromFile(file)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val onlineStore = ViewModelStore()
        val offlineStore = ViewModelStore()
        val movieStore = ViewModelStore()
        val fifthDetail = CompletableDeferred<Unit>()
        val secondDetail = CompletableDeferred<Unit>()
        val transactionStarted = CompletableDeferred<Unit>()
        val releaseWrite = CompletableDeferred<Unit>()
        val alternateFailed = AtomicBoolean(false)
        val fifth = WatchFixture.fifth
        val second = WatchFixture.second
        val movie = WatchFixture.movie
        val fifthKey = watchKeyFromDetail(fifth)
        val secondKey = watchKeyFromDetail(second)
        val movieKey = watchKeyFromDetail(movie)
        val downloadId = "cached-episode-two"
        val repository = WatchFixture.repository(database, onDetail = { slug ->
            when (slug) {
                fifth.slug -> fifth.also { fifthDetail.complete(Unit) }
                second.slug -> second.also { secondDetail.complete(Unit) }
                movie.slug -> movie
                else -> error("Unexpected title")
            }
        }, resolve = { _, source ->
            if (source.provider == "Alternate" && alternateFailed.get()) throw SourceException("Unavailable fixture server")
            ResolvedStream(source.provider, uri.toString(), "audio/wav", emptyMap(), emptyList(), source.label)
        }, offline = { request ->
            assertEquals(downloadId, request)
            val item = MediaItem.fromUri(uri)
            OfflinePlayback(secondKey.copy(downloadId = request), item,
                { DefaultMediaSourceFactory(context).createMediaSource(item) }, OnlineSubtitleQuery(second.title, null, 1, 2))
        })
        fun create(store: ViewModelStore, slug: String, offline: Boolean = false): PlayerViewModel {
            lateinit var vm: PlayerViewModel
            onMain {
                vm = ViewModelProvider(store, viewModelFactory {
                    PlayerViewModel(context, repository, OkHttpClient(), scope, slug, 0, offline = offline)
                })[PlayerViewModel::class.java]
            }
            return vm
        }
        try {
            repository.saveProgress(secondKey, 120_000, DURATION, updatedAt = 1)
            scope.launch {
                database.withTransaction {
                    transactionStarted.complete(Unit)
                    releaseWrite.await()
                }
            }
            withTimeout(10_000) { transactionStarted.await() }
            val write = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                repository.saveProgress(fifthKey, 754_000, DURATION, updatedAt = 2)
            }
            val online = create(onlineStore, secondKey.id)
            withTimeout(10_000) { secondDetail.await() }
            onMain { online.openEpisode(fifthKey.id) }
            withTimeout(10_000) { fifthDetail.await() }
            onMain {
                assertTrue(online.state.value.loadingDetail)
                assertEquals(fifthKey.id, online.state.value.contentId)
                assertNull(online.player.currentMediaItem)
            }
            releaseWrite.complete(Unit)
            write.join()
            online.await { it.isPlaying && it.contentId == fifthKey.id && it.positionMs in 754_000L..756_000L }

            onMain {
                online.player.pause()
                online.seekTo(760_000)
                alternateFailed.set(true)
                online.selectSource(1)
            }
            online.await { it.error != null }
            assertEquals(760_000L, repository.getProgress(fifthKey)?.positionMs)
            alternateFailed.set(false)
            onMain { online.retry() }
            online.await { it.resolved?.provider == "Alternate" && !it.buffering && it.positionMs == 760_000L }
            onMain { assertFalse(online.player.playWhenReady); online.togglePlay() }
            val periodic = withTimeout(10_000) {
                repository.observeProgress(fifthKey).first { it != null && it.positionMs > 760_000 }
            }
            onMain {
                online.onPlaybackHidden(inBackground = true)
                assertFalse(online.player.isPlaying)
            }
            assertTrue(requireNotNull(repository.getProgress(fifthKey)).positionMs >= requireNotNull(periodic).positionMs)
            onMain { online.onPlaybackVisible() }
            online.await { it.isPlaying }

            onMain { online.openEpisode(secondKey.id) }
            online.await { it.contentId == secondKey.id && it.isPlaying && it.positionMs in 120_000L..122_000L }
            withTimeout(12_000) { repository.observeProgress(WatchFixture.hub).first { it?.id == secondKey.id } }
            assertTrue(requireNotNull(repository.getProgress(fifthKey)).positionMs >= 760_000)
            onMain { onlineStore.clear() }
            val offlineStart = requireNotNull(repository.getProgress(secondKey)).positionMs
            val offline = create(offlineStore, downloadId, offline = true)
            offline.await { it.offlineKey?.id == secondKey.id && it.isPlaying && it.positionMs in offlineStart..(offlineStart + 2_000) }
            onMain { offline.seekTo(DURATION - 250) }
            withTimeout(12_000) {
                repository.observeProgress(secondKey).first { it?.completed == true && it.positionMs == DURATION }
            }
            assertEquals(downloadId, repository.getProgress(secondKey)?.downloadId)
            onMain { offline.replayFromBeginning() }
            offline.await { it.isPlaying && it.positionMs in 0L..2_000L }
            onMain { offlineStore.clear() }

            repository.saveProgress(movieKey, 315_000, DURATION)
            val film = create(movieStore, movieKey.id)
            film.await { it.isPlaying && it.contentId == movieKey.id && it.positionMs in 315_000L..317_000L }
            assertNull(repository.getProgress(movieKey)?.seriesSlug)
        } finally {
            releaseWrite.complete(Unit)
            onMain { onlineStore.clear(); offlineStore.clear(); movieStore.clear() }
            scope.coroutineContext[Job]?.children?.toList()?.joinAll()
            scope.cancel()
            database.close()
            file.delete()
        }
        Unit
    }

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync { block() }

    private suspend fun PlayerViewModel.await(predicate: (PlayerUiState) -> Boolean) = withTimeout(20_000) { state.first(predicate) }

    private fun wavFixture(context: Context): File {
        val bytes = (DURATION / 1000 * 8_000 * 2).toInt()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + bytes); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(8_000); putInt(16_000); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(bytes)
        }.array()
        return File.createTempFile("watch-progress", ".wav", context.cacheDir).also { file ->
            RandomAccessFile(file, "rw").use { media -> media.write(header); media.setLength(44L + bytes) }
        }
    }

    private companion object {
        const val DURATION = 1_000_000L
    }
}
