package com.moviro.app.ui.player

import androidx.media3.common.PlaybackException
import com.moviro.app.R
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.StreamResolutionException
import org.junit.Assert.assertEquals
import org.junit.Test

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
        assertEquals(R.string.error_stream_manifest, playbackErrorMessage(PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED))
        assertEquals(R.string.error_stream_drm, playbackErrorMessage(PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED))
        assertEquals(R.string.player_format_unsupported, playbackErrorMessage(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))
    }

    @Test fun exhaustedFallbackKeepsThePlaybackFailure() {
        val playbackFailure = playbackErrorMessage(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)
        assertEquals(R.string.player_format_unsupported,
            streamResolutionMessage(StreamResolutionException("No remaining candidates"), playbackFailure))
    }
}
