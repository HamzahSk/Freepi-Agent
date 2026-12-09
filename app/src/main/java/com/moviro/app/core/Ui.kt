package com.moviro.app.core

import androidx.annotation.StringRes
import com.moviro.app.R
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.AdultExtensionBlockedException
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.hasDnsProviderFailure
import java.io.IOException

@StringRes
fun Throwable.userMessage(): Int = when {
    hasDnsProviderFailure() -> R.string.error_dns_lookup
    this is AdultExtensionBlockedException -> R.string.error_adult_extension_blocked
    this is AccessBlockedException -> R.string.error_blocked
    this is NetworkUnavailableException || this is IOException -> R.string.error_network
    this is SourceException || this is IllegalStateException -> R.string.error_source
    else -> R.string.error_unexpected
}
