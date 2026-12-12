package com.moviro.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.moviro.app.data.AppUpdate
import com.moviro.app.data.MovieRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppUpdateViewModel(private val repository: MovieRepository) : ViewModel() {
    private val _update = MutableStateFlow<AppUpdate?>(null)
    val update = _update.asStateFlow()

    suspend fun check() {
        repository.checkAppUpdate()?.let { _update.value = it }
    }

    fun dismiss() { _update.value = null }
}
