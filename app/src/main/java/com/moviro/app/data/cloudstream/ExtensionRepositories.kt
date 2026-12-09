package com.moviro.app.data.cloudstream

import android.content.Context
import android.content.SharedPreferences
import com.moviro.app.data.remote.SourceException
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import java.io.File

data class ExtensionRepository(val url: String, val name: String, val builtIn: Boolean) {
    val id: String = "repo-" + sha256(url.toByteArray()).take(24)
    val displayAddress: String get() = url.substringBefore('?').removePrefix("https://")

    companion object {
        internal fun fromUrl(value: String): ExtensionRepository {
            require(value.length <= 2048)
            val trimmed = value.trim()
            require(trimmed.startsWith("https://", ignoreCase = true))
            val authority = trimmed.drop("https://".length).takeWhile { it !in "/\\?#" }
            require(authority.isNotEmpty() && '@' !in authority)
            val normalized = https(trimmed).toHttpUrl()
            val url = normalized.toString()
            require(normalized.host.isNotEmpty() && url.length <= 2048)
            return ExtensionRepository(url, normalized.host, url == CsPluginStore.REPOSITORY)
        }
    }
}

enum class RepositoryInputError { INVALID_URL, DUPLICATE, LIMIT }

internal class RepositoryInputException(val reason: RepositoryInputError) : SourceException(reason.name)

class ExtensionRepositories internal constructor(
    private val legacyMarker: File,
    private val read: () -> String?,
    private val write: (String) -> Unit,
) {
    constructor(context: Context) : this(
        File(context.filesDir, "cloudstream/repository.txt"),
        context.getSharedPreferences("extension_repositories", Context.MODE_PRIVATE),
    )

    private constructor(legacyMarker: File, preferences: SharedPreferences) : this(
        legacyMarker,
        { preferences.getString(KEY, null) },
        { check(preferences.edit().putString(KEY, it).commit()) { "Cannot save extension repositories" } },
    )

    @Synchronized
    fun repositories(): List<ExtensionRepository> {
        val stored = read()?.let { runCatching { JSONArray(it).strings() }.getOrNull() }.orEmpty()
        val configured = stored.mapNotNull { runCatching { ExtensionRepository.fromUrl(it) }.getOrNull() }
        if (stored.isNotEmpty()) return withBuiltIn(configured.distinctBy { it.url })

        val migrated = withBuiltIn(listOfNotNull(readLegacyRepository(legacyMarker)))
        persist(migrated)
        return migrated
    }

    @Synchronized
    fun add(url: String): Result<ExtensionRepository> = runCatching {
        val existing = repositories()
        candidate(url, existing).also { persist(existing + it) }
    }

    @Synchronized
    fun remove(id: String): Boolean {
        val existing = repositories()
        val repository = existing.firstOrNull { it.id == id && !it.builtIn } ?: return false
        persist(existing - repository)
        return true
    }

    @Synchronized
    fun replaceAll(list: List<ExtensionRepository>) {
        val normalized = list.map { ExtensionRepository.fromUrl(it.url) }
        require(normalized.distinctBy { it.url }.size == normalized.size)
        persist(withBuiltIn(normalized))
    }

    fun contains(url: String): Boolean {
        val normalized = runCatching { ExtensionRepository.fromUrl(url).url }.getOrNull() ?: return false
        return repositories().any { it.url == normalized }
    }

    private fun persist(repositories: List<ExtensionRepository>) {
        require(repositories.size <= MAX_COUNT)
        write(JSONArray(repositories.map { it.url }).toString())
    }

    private fun withBuiltIn(repositories: List<ExtensionRepository>): List<ExtensionRepository> =
        if (repositories.any { it.builtIn }) repositories else repositories + ExtensionRepository.fromUrl(CsPluginStore.REPOSITORY)

    companion object {
        const val MAX_COUNT = 10
        private const val KEY = "repositories"

        internal fun candidate(url: String, existing: List<ExtensionRepository>): ExtensionRepository {
            val repository = runCatching { ExtensionRepository.fromUrl(url) }
                .getOrElse { throw RepositoryInputException(RepositoryInputError.INVALID_URL) }
            if (existing.any { it.url == repository.url }) throw RepositoryInputException(RepositoryInputError.DUPLICATE)
            if (existing.size >= MAX_COUNT) throw RepositoryInputException(RepositoryInputError.LIMIT)
            return repository
        }
    }
}

internal fun readLegacyRepository(marker: File): ExtensionRepository? = runCatching {
    if (marker.isFile && marker.length() <= 8192) ExtensionRepository.fromUrl(marker.readText()) else null
}.getOrNull()
