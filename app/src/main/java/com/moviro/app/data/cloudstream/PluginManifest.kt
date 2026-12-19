package com.moviro.app.data.cloudstream

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest

/** Registry metadata describes a bundle, not necessarily a single registered MainAPI. */
data class CsPlugin(
    val internalName: String,
    val name: String,
    val apiVersion: Int,
    val version: Int,
    val url: String,
    val fileHash: String,
    val fileSize: Long,
    val status: Int,
    val tvTypes: List<String>,
    val language: String,
    val description: String,
    val iconUrl: String,
) {
    val id: String = "cs-" + sha256(internalName.toByteArray()).take(24)
    val isAdult: Boolean get() = tvTypes.any { it.trim().equals("NSFW", ignoreCase = true) }

    companion object {
        fun parse(item: JSONObject): CsPlugin {
            val hash = item.getString("fileHash").removePrefix("sha256-").lowercase()
            require(hash.matches(Regex("[a-f0-9]{64}"))) { "Missing/invalid SHA-256" }
            val size = item.getLong("fileSize")
            require(size in 1..MAX_PLUGIN_BYTES) { "Invalid plugin size" }
            val internal = item.getString("internalName")
            require(internal.isNotBlank() && internal.length <= 200)
            return CsPlugin(internal, item.getString("name"), item.optInt("apiVersion", 1), item.getInt("version"),
                https(item.getString("url")), hash, size, item.optInt("status", 1),
                item.optJSONArray("tvTypes").strings(), item.optString("language"),
                item.optString("description"), item.optString("iconUrl"))
        }
    }
}

internal const val MAX_PLUGIN_BYTES = 32L * 1024 * 1024
internal fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
internal fun https(value: String): String {
    val url = value.toHttpUrl()
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null) throw IOException("HTTPS URL required")
    return url.toString()
}
