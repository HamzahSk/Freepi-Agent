@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.download.DownloadLibrary
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

internal class DownloadsViewModel(repository: MovieRepository) : ViewModel() {
    // Keep observing removals while this destination is saved in a different tab's back stack.
    val library = repository.observeDownloads().stateIn(
        viewModelScope, SharingStarted.Eagerly, DownloadLibrary(loading = true),
    )
}
