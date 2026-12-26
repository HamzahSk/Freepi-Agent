package com.moviro.app.core

import androidx.annotation.StringRes
import com.moviro.app.BuildConfig
import com.moviro.app.R
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.AdultExtensionBlockedException
import com.moviro.app.data.remote.CatalogDetailException
import com.moviro.app.data.remote.DetailFailure
import com.moviro.app.data.remote.ExtensionIncompatibleException
import com.moviro.app.data.remote.ExtensionSettingsException
import com.moviro.app.data.remote.HttpResponseException
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.SourceOperationTimeoutException
import com.moviro.app.data.remote.StreamFailure
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.remote.cancellationCause
import com.moviro.app.data.remote.dnsProviderFailure
import com.moviro.app.data.remote.isConnectionRejected
import com.moviro.app.data.remote.isNetworkTimeout
import com.moviro.app.data.remote.isTlsFailure
import com.moviro.app.data.remote.transportFailure
import java.io.IOException

@StringRes
fun Throwable.userMessage(): Int {
    cancellationCause()?.let { throw it }
    val dnsFailure = dnsProviderFailure()
    return when {
        this is AdultExtensionBlockedException -> if (BuildConfig.ADULT_EXTENSIONS_SUPPORTED) {
            R.string.error_adult_extension_blocked
        } else {
            R.string.error_extension_unsupported_build
        }
        this is ExtensionSettingsException -> R.string.source_settings_open_failed
        isTlsFailure() -> R.string.error_tls
        dnsFailure?.initializing == true -> R.string.error_dns_init
        dnsFailure != null -> R.string.error_dns_lookup
        isNetworkTimeout() -> R.string.error_network_timeout
        isConnectionRejected() -> R.string.error_connection_rejected
        this is SourceOperationTimeoutException -> R.string.error_operation_timeout
        this is ExtensionIncompatibleException -> R.string.error_extension_incompatible
        this is AccessBlockedException -> if (httpStatus != null) R.string.error_stream_denied else R.string.error_blocked
        this is HttpResponseException -> R.string.error_http
        this is CatalogDetailException -> when (reason) {
            DetailFailure.INVALID_IDENTITY -> R.string.error_detail_identity
            DetailFailure.EMPTY_RESPONSE -> R.string.details_unavailable
            DetailFailure.PROVIDER_FAILURE -> R.string.error_detail_provider
        }
        this is StreamResolutionException -> when (reason) {
            StreamFailure.NO_LINKS -> R.string.error_stream_no_links
            StreamFailure.INVALID_URL -> R.string.error_stream_link
            StreamFailure.HTTP_STATUS -> R.string.error_http
            StreamFailure.INVALID_MEDIA -> R.string.player_stream_unavailable
            StreamFailure.UNSUPPORTED_MANIFEST -> R.string.error_stream_manifest
            StreamFailure.DRM -> R.string.error_stream_drm
            StreamFailure.OFFLINE_FORMAT -> R.string.error_stream_offline_format
        }
        this is NetworkUnavailableException || this is IOException || (this is Exception && transportFailure() != null) -> R.string.error_network
        this is SourceException || this is IllegalStateException -> R.string.error_source
        else -> R.string.error_unexpected
    }
}
