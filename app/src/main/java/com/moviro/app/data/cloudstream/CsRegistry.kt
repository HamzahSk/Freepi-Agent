package com.moviro.app.data.cloudstream

import com.moviro.app.data.remote.ExtensionUnavailableException
import com.moviro.app.data.remote.SourceException

data class CsRepositorySnapshot(
    val repository: ExtensionRepository,
    val plugins: List<CsPlugin>? = null,
    val error: SourceException? = null,
    val fromCache: Boolean = false,
    val title: String = repository.name,
)

data class CsRegisteredPlugin(val plugin: CsPlugin, val repository: ExtensionRepository) {
    val key: String get() = "${repository.id}.${plugin.id}"

    internal fun sameBundle(other: CsRegisteredPlugin): Boolean =
        key == other.key && plugin.version == other.plugin.version && plugin.fileHash == other.plugin.fileHash &&
            plugin.fileSize == other.plugin.fileSize && plugin.name == other.plugin.name
}

class CsRegistry(val repositories: List<CsRepositorySnapshot>) {
    val registrations = repositories.flatMap { snapshot ->
        snapshot.plugins.orEmpty().map { CsRegisteredPlugin(it, snapshot.repository) }
    }
    val entries: List<CsRegisteredPlugin>
    private val winners: Map<String, CsRegisteredPlugin>
    val conflictCount: Int
    val lastRefreshError: SourceException? = repositories.firstNotNullOfOrNull { it.error }

    fun winner(id: String): CsRegisteredPlugin? = winners[id]

    internal fun registration(id: String): CsRegisteredPlugin = winner(id)
        ?: throw (repositories.firstNotNullOfOrNull { if (it.plugins == null) it.error else null }
            ?: ExtensionUnavailableException())

    init {
        val merged = LinkedHashMap<String, CsRegisteredPlugin>()
        var conflicts = 0
        registrations.forEach { registration ->
            val plugin = registration.plugin
            val previous = merged[plugin.internalName]
            if (previous != null) conflicts++
            if (previous == null || plugin.version > previous.plugin.version) {
                merged[plugin.internalName] = registration
            }
        }
        entries = merged.values.take(MAX_PLUGINS)
        winners = entries.associateBy { it.plugin.id }
        conflictCount = conflicts
    }

    private companion object {
        const val MAX_PLUGINS = 2000
    }
}
