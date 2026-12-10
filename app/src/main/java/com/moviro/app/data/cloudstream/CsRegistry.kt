package com.moviro.app.data.cloudstream

import com.moviro.app.data.remote.ExtensionUnavailableException
import com.moviro.app.data.remote.SourceException

data class CsRepositorySnapshot(
    val repository: ExtensionRepository,
    val plugins: List<CsPlugin>? = null,
    val error: SourceException? = null,
)

data class CsRegisteredPlugin(val plugin: CsPlugin, val repository: ExtensionRepository)

class CsRegistry(val repositories: List<CsRepositorySnapshot>) {
    val entries: List<CsRegisteredPlugin>
    val conflictCount: Int
    val lastRefreshError: SourceException? = repositories.firstNotNullOfOrNull { it.error }

    internal fun registration(id: String): CsRegisteredPlugin = entries.firstOrNull { it.plugin.id == id }
        ?: throw (repositories.firstNotNullOfOrNull { if (it.plugins == null) it.error else null }
            ?: ExtensionUnavailableException())

    init {
        val merged = LinkedHashMap<String, CsRegisteredPlugin>()
        var conflicts = 0
        repositories.forEach { snapshot ->
            snapshot.plugins.orEmpty().forEach { plugin ->
                val previous = merged[plugin.internalName]
                if (previous != null) conflicts++
                if (previous == null || plugin.version > previous.plugin.version) {
                    merged[plugin.internalName] = CsRegisteredPlugin(plugin, snapshot.repository)
                }
            }
        }
        entries = merged.values.take(MAX_PLUGINS)
        conflictCount = conflicts
    }

    private companion object {
        const val MAX_PLUGINS = 2000
    }
}
