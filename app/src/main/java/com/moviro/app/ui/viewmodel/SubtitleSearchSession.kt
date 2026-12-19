package com.moviro.app.ui.viewmodel

import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.userMessage
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SubtitleProviderUnavailableException
import com.moviro.app.data.remote.SubtitleLanguageUnsupportedException
import com.moviro.app.data.subtitle.DownloadedSubtitle
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import com.moviro.app.data.subtitle.SubtitleSearchHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class SubtitleSearchState(
    val content: String,
    val query: OnlineSubtitleQuery,
    val identity: String = content,
    val results: List<SubtitleSearchHit> = emptyList(),
    val searching: Boolean = false,
    val searched: Boolean = false,
    val downloadingId: String? = null,
    val searchError: Int? = null,
    val downloadError: Int? = null,
    val failedDownload: SubtitleSearchHit? = null,
)

internal class SubtitleSearchSession(
    private val scope: CoroutineScope,
    private val search: suspend (String, OnlineSubtitleQuery) -> List<SubtitleSearchHit>,
    private val download: suspend (SubtitleSearchHit) -> DownloadedSubtitle,
    private val attach: (String, DownloadedSubtitle) -> Boolean,
) {
    private val mutableState = MutableStateFlow<SubtitleSearchState?>(null)
    val state = mutableState.asStateFlow()
    private var operation: Job? = null

    fun open(content: String, query: OnlineSubtitleQuery, identity: String = content) {
        if (mutableState.value?.let { it.content == content && it.identity == identity } == true) return
        close()
        mutableState.value = SubtitleSearchState(content, query, identity)
    }

    fun edit(change: (OnlineSubtitleQuery) -> OnlineSubtitleQuery) {
        val current = mutableState.value ?: return
        val edited = change(current.query)
        if (edited == current.query) return
        operation?.cancel()
        operation = null
        mutableState.value = SubtitleSearchState(current.content, edited, current.identity)
    }

    fun submit() {
        val current = mutableState.value ?: return
        if (current.query.title.isBlank() || current.searching || current.downloadingId != null) return
        operation?.cancel()
        val request = SubtitleSearchState(current.content, current.query, current.identity, searching = true)
        mutableState.value = request
        operation = scope.launch {
            try {
                val results = search(request.identity, request.query)
                ensureActive()
                if (mutableState.value !== request) return@launch
                mutableState.value = request.copy(results = results, searching = false, searched = true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                if (mutableState.value !== request) return@launch
                recordFailure(error)
                mutableState.value = request.copy(searching = false, searchError = error.messageFor(R.string.subtitle_search_failed))
            }
        }
    }

    fun select(result: SubtitleSearchHit) {
        val current = mutableState.value ?: return
        if (current.downloadingId != null || current.results.none { it === result }) return
        val request = current.copy(downloadingId = result.result.id, downloadError = null, failedDownload = null)
        mutableState.value = request
        operation = scope.launch {
            try {
                val subtitle = download(result)
                ensureActive()
                if (mutableState.value !== request) return@launch
                if (attach(current.content, subtitle)) mutableState.value = null
                else mutableState.value = request.copy(downloadingId = null, downloadError = R.string.subtitle_attach_unavailable, failedDownload = result)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                if (mutableState.value !== request) return@launch
                recordFailure(error)
                mutableState.value = request.copy(downloadingId = null, failedDownload = result, downloadError =
                    error.messageFor(R.string.subtitle_load_failed))
            }
        }
    }

    fun close() {
        operation?.cancel()
        operation = null
        mutableState.value = null
    }

    private fun Throwable.messageFor(default: Int): Int = when {
        this is SubtitleProviderUnavailableException -> R.string.subtitle_provider_unavailable
        this is SubtitleLanguageUnsupportedException -> R.string.subtitle_language_unsupported
        else -> when (val message = userMessage()) {
            R.string.error_network -> R.string.subtitle_network_required
            R.string.error_source, R.string.error_unexpected -> default
            else -> message
        }
    }

    private fun recordFailure(error: Exception) {
        if (error !is SubtitleProviderUnavailableException && !(error is NetworkUnavailableException && error.cause == null)) {
            DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
        }
    }
}
