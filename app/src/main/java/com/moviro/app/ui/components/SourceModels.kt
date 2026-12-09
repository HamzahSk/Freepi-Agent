package com.moviro.app.ui.components

import com.moviro.app.data.cloudstream.CsPluginRuntime.Status

data class RemoteSourceOption(
    val id: String,
    val name: String,
    val version: String = "",
    val language: String = "",
    val contentTypes: String = "",
    val enabled: Boolean = true,
    val status: Status = Status.NOT_LOADED,
    val repository: String = "",
    val available: Boolean = true,
    val isAdult: Boolean = false,
) {
    val usable: Boolean get() = enabled && available
}
