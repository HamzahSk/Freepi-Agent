package com.moviro.app.ui.viewmodel

import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SubtitleProviderUnavailableException
import com.moviro.app.data.remote.hasDnsProviderFailure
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

    fun open(content: String, query: OnlineSubtitleQuery) {
        close()
        mutableState.value = SubtitleSearchState(content, query)
        submit()
    }

    fun edit(change: (OnlineSubtitleQuery) -> OnlineSubtitleQuery) {
        val current = mutableState.value ?: return
        val edited = change(current.query)
        if (edited == current.query) return
        operation?.cancel()
        mutableState.value = SubtitleSearchState(current.content, edited)
    }

    fun submit() {
        val current = mutableState.value ?: return
        if (current.query.title.isBlank() || current.searching || current.downloadingId != null) return
        operation?.cancel()
        val request = SubtitleSearchState(current.content, current.query, searching = true)
        mutableState.value = request
        operation = scope.launch {
            try {
                val results = search(request.content, request.query)
                ensureActive()
                mutableState.value = request.copy(results = results, searching = false, searched = true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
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
                if (attach(current.content, subtitle)) mutableState.value = null
                else mutableState.value = request.copy(downloadingId = null, downloadError = R.string.subtitle_load_failed, failedDownload = result)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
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
        this is NetworkUnavailableException && !hasDnsProviderFailure() -> R.string.subtitle_network_required
        hasDnsProviderFailure() -> R.string.error_dns_lookup
        else -> default
    }
}
