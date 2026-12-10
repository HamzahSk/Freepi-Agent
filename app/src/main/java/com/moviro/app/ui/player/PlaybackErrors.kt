package com.moviro.app.ui.player

import androidx.annotation.StringRes
import androidx.media3.common.PlaybackException
import com.moviro.app.R
import com.moviro.app.core.userMessage
import com.moviro.app.data.remote.StreamFailure
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.remote.dnsProviderFailure
import com.moviro.app.data.remote.isNetworkTimeout
import com.moviro.app.data.remote.isTlsFailure
import com.moviro.app.data.remote.mediaHttpFailure

@StringRes
internal fun streamResolutionMessage(failure: Throwable, @StringRes playbackFailure: Int? = null): Int = when {
    playbackFailure != null && failure is StreamResolutionException &&
        failure.reason in setOf(StreamFailure.NO_LINKS, StreamFailure.INVALID_MEDIA) -> playbackFailure
    else -> failure.userMessage()
}

@StringRes
internal fun PlaybackException.playbackMessage(httpStatus: Int?): Int =
    if (isTlsFailure() || dnsProviderFailure() != null || isNetworkTimeout()) userMessage() else playbackErrorMessage(errorCode, httpStatus)

@StringRes
internal fun playbackErrorMessage(errorCode: Int, httpStatus: Int? = null): Int = when (errorCode) {
    PlaybackException.ERROR_CODE_TIMEOUT -> R.string.error_operation_timeout
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> R.string.error_network_timeout
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> R.string.error_network

    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> httpStatus?.let { mediaHttpFailure(it).userMessage() } ?: R.string.error_http

    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> R.string.player_stream_unavailable

    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> R.string.error_stream_manifest

    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> R.string.player_format_unsupported

    PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR -> R.string.error_stream_drm

    else -> R.string.player_error
}
