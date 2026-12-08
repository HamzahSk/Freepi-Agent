package rofil.movie.app.core

import androidx.annotation.StringRes
import rofil.movie.app.R
import rofil.movie.app.data.remote.AccessBlockedException
import rofil.movie.app.data.remote.NetworkUnavailableException
import rofil.movie.app.data.remote.SourceException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@StringRes
fun Throwable.userMessage(): Int = when (this) {
    is AccessBlockedException -> R.string.error_blocked
    is NetworkUnavailableException, is UnknownHostException, is SocketTimeoutException -> R.string.error_network
    is SourceException, is IllegalStateException -> R.string.error_source
    else -> R.string.error_unexpected
}
