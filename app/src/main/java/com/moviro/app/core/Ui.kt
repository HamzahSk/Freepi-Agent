package com.moviro.app.core

import androidx.annotation.StringRes
import com.moviro.app.R
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.AdultExtensionBlockedException
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SourceException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@StringRes
fun Throwable.userMessage(): Int = when (this) {
    is AdultExtensionBlockedException -> R.string.error_adult_extension_blocked
    is AccessBlockedException -> R.string.error_blocked
    is NetworkUnavailableException, is UnknownHostException, is SocketTimeoutException -> R.string.error_network
    is SourceException, is IllegalStateException -> R.string.error_source
    else -> R.string.error_unexpected
}
