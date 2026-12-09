package com.moviro.app.ui.viewmodel

import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.remote.hasDnsProviderFailure
import com.moviro.app.data.subtitle.DownloadedSubtitle
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import com.moviro.app.data.subtitle.OnlineSubtitleResult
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
    val results: List<OnlineSubtitleResult> = emptyList(),
    val searching: Boolean = false,
    val searched: Boolean = false,
    val downloadingId: String? = null,
    val searchError: Int? = null,
    val downloadError: Int? = null,
    val failedDownload: OnlineSubtitleResult? = null,
)

internal class SubtitleSearchSession(
    private val scope: CoroutineScope,
    private val search: suspend (String, OnlineSubtitleQuery) -> List<OnlineSubtitleResult>,
    private val download: suspend (String, OnlineSubtitleResult) -> DownloadedSubtitle,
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
        if (current.query.title.isBlank()) return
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
                mutableState.value = request.copy(searching = false, searchError =
                    if (error.hasDnsProviderFailure()) R.string.error_dns_lookup else R.string.subtitle_search_failed)
            }
        }
    }

    fun select(result: OnlineSubtitleResult) {
        val current = mutableState.value ?: return
        if (current.downloadingId != null || result !in current.results) return
        val request = current.copy(downloadingId = result.id, downloadError = null, failedDownload = null)
        mutableState.value = request
        operation = scope.launch {
            try {
                val subtitle = download(current.content, result)
                ensureActive()
                if (attach(current.content, subtitle)) mutableState.value = null
                else mutableState.value = request.copy(downloadingId = null, downloadError = R.string.subtitle_load_failed, failedDownload = result)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
                mutableState.value = request.copy(downloadingId = null, failedDownload = result, downloadError =
                    if (error.hasDnsProviderFailure()) R.string.error_dns_lookup else R.string.subtitle_load_failed)
            }
        }
    }

    fun close() {
        operation?.cancel()
        operation = null
        mutableState.value = null
    }
}
