package com.moviro.app.ui.viewmodel

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.R
import com.moviro.app.data.AppCacheScope
import com.moviro.app.data.MovieRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class StorageSettingsState(val clearing: AppCacheScope? = null, @field:StringRes val result: Int? = null)

class StorageSettingsViewModel(private val repository: MovieRepository) : ViewModel() {
    private val _state = MutableStateFlow(StorageSettingsState())
    val state = _state.asStateFlow()

    fun clearCache(scope: AppCacheScope) {
        if (_state.value.clearing != null) return
        _state.value = StorageSettingsState(clearing = scope)
        viewModelScope.launch {
            try {
                repository.clearAppCache(scope)
                _state.value = StorageSettingsState(result = when (scope) {
                    AppCacheScope.ALL -> R.string.settings_cache_cleared
                    AppCacheScope.STREAM -> R.string.settings_stream_cache_cleared
                    AppCacheScope.IMAGES -> R.string.settings_image_cache_cleared
                })
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = StorageSettingsState(result = R.string.settings_cache_failed)
            }
        }
    }
}
