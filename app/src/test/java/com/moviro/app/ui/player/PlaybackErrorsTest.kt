package com.moviro.app.ui.player

import androidx.media3.common.PlaybackException
import com.moviro.app.R
import com.moviro.app.core.userMessage
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.NetworkTimeoutException
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SourceOperationTimeoutException
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.remote.isNetworkTimeout
import com.moviro.app.data.remote.transportFailure
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.nio.channels.ClosedByInterruptException

class PlaybackErrorsTest {
    @Test fun mapsStreamFailuresWithoutUsingExceptionText() {
        assertEquals(R.string.error_blocked, streamResolutionMessage(AccessBlockedException()))
        assertEquals(R.string.error_network, streamResolutionMessage(NetworkUnavailableException()))
        assertEquals(R.string.player_stream_unavailable, streamResolutionMessage(StreamResolutionException("Invalid media")))
    }

    @Test fun distinguishesPlaybackTransportAndFormatFailures() {
        assertEquals(R.string.error_stream_denied, playbackErrorMessage(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 403))
        assertEquals(R.string.error_http, playbackErrorMessage(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 404))
        assertEquals(R.string.error_network_timeout, playbackErrorMessage(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertEquals(R.string.error_operation_timeout, playbackErrorMessage(PlaybackException.ERROR_CODE_TIMEOUT))
        assertEquals(R.string.error_stream_manifest, playbackErrorMessage(PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED))
        assertEquals(R.string.error_stream_drm, playbackErrorMessage(PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED))
        assertEquals(R.string.player_format_unsupported, playbackErrorMessage(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))
    }

    @Test fun `only socket and HTTP timeouts map to the connection timeout message`() {
        for (cause in listOf(SocketTimeoutException("connect timed out"), SocketTimeoutException("Read timed out"), InterruptedIOException("timeout"))) {
            val error = IOException("Fixture wrapper", cause)
            assertTrue(error.transportFailure() is NetworkTimeoutException)
            assertEquals(R.string.error_network_timeout, error.userMessage())
        }
        for (error in listOf(InterruptedIOException(), InterruptedIOException("interrupted"), ClosedByInterruptException(),
            IOException("stream closed"), IOException("Canceled"), IOException("timeout"), FileNotFoundException("Permission denied"))) {
            assertFalse(error.isNetworkTimeout())
            assertFalse(error.transportFailure() is NetworkTimeoutException)
            assertTrue(error.userMessage() != R.string.error_network_timeout)
        }
        assertEquals(R.string.error_operation_timeout, SourceOperationTimeoutException().userMessage())
    }

    @Test fun `wrapped coroutine cancellation is rethrown rather than classified as transport failure`() {
        val cancelled = CancellationException("Fixture cancelled").apply { initCause(SocketTimeoutException()) }
        val wrapped = IOException(cancelled)
        assertFalse(wrapped.isNetworkTimeout())
        assertSame(cancelled, assertThrows(CancellationException::class.java) { wrapped.transportFailure() })
        assertSame(cancelled, assertThrows(CancellationException::class.java) { wrapped.userMessage() })
    }

    @Test fun `socket timeout wrapped by the playback data source retains its timeout classification`() {
        val failure = PlaybackException(null, IOException(SocketTimeoutException()), PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        assertEquals(R.string.error_network_timeout, failure.playbackMessage(null))
    }

    @Test fun exhaustedFallbackKeepsThePlaybackFailure() {
        val playbackFailure = playbackErrorMessage(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)
        assertEquals(R.string.player_format_unsupported,
            streamResolutionMessage(StreamResolutionException("No remaining candidates"), playbackFailure))
    }
}
