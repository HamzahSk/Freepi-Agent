package com.moviro.app.ui.player

import androidx.annotation.StringRes
import androidx.media3.common.PlaybackException
import com.moviro.app.R
import com.moviro.app.core.userMessage
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.remote.hasDnsProviderFailure

@StringRes
internal fun streamResolutionMessage(failure: Throwable, @StringRes playbackFailure: Int? = null): Int =
    if (failure.hasDnsProviderFailure()) R.string.error_dns_lookup else
        playbackFailure ?: if (failure is StreamResolutionException) R.string.player_stream_unavailable else failure.userMessage()

@StringRes
internal fun playbackErrorMessage(errorCode: Int, httpStatus: Int? = null): Int = when (errorCode) {
    PlaybackException.ERROR_CODE_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> R.string.error_network

    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> when (httpStatus) {
        401, 403 -> R.string.error_blocked
        else -> R.string.player_stream_unavailable
    }

    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> R.string.player_stream_unavailable

    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR -> R.string.player_format_unsupported

    else -> R.string.player_error
}
