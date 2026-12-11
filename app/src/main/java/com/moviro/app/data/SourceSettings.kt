package com.moviro.app.data

import com.moviro.app.data.cloudstream.CsRegisteredPlugin
import com.moviro.app.data.cloudstream.https

internal sealed interface SourceSettingsCapability {
    data object Pending : SourceSettingsCapability
    data object Unsupported : SourceSettingsCapability
    data object LoadFailed : SourceSettingsCapability
    data class Available(val loadToken: Any) : SourceSettingsCapability
}

internal data class SourceSettingsRequest(
    val registration: CsRegisteredPlugin,
    val catalogRevision: Int,
    val loadToken: Any,
) {
    fun matches(catalog: ExtensionCatalogState): Boolean =
        catalog.catalogRevision == catalogRevision && catalog.settingsSource == registration
}

internal val ExtensionCatalogState.settingsSource: CsRegisteredPlugin?
    get() = activeSource?.takeIf { initialized && (allowAdultExtensions || !it.isAdult) }?.registration

internal data class ActiveSourceHeader(
    val registration: CsRegisteredPlugin,
    val catalogRevision: Int,
    val capability: SourceSettingsCapability,
) {
    val name get() = registration.plugin.name
    // CloudStream registries use a size template, not a directly loadable image URL.
    val iconUrl = runCatching {
        https(registration.plugin.iconUrl.replace("%size%", "128"))
    }.getOrNull()
    val settings = (capability as? SourceSettingsCapability.Available)?.let {
        SourceSettingsRequest(registration, catalogRevision, it.loadToken)
    }
}
