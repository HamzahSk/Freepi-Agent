package com.moviro.app.ui.viewmodel

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.R
import com.moviro.app.data.MovieRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class StorageSettingsState(val clearing: Boolean = false, @field:StringRes val result: Int? = null)

class StorageSettingsViewModel(private val repository: MovieRepository) : ViewModel() {
    private val _state = MutableStateFlow(StorageSettingsState())
    val state = _state.asStateFlow()

    fun clearCache() {
        if (_state.value.clearing) return
        _state.value = StorageSettingsState(clearing = true)
        viewModelScope.launch {
            try {
                repository.clearAppCache()
                _state.value = StorageSettingsState(result = R.string.settings_cache_cleared)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = StorageSettingsState(result = R.string.settings_cache_failed)
            }
        }
    }
}
