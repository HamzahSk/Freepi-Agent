package com.moviro.app.data.cloudstream

import org.json.JSONObject
import java.util.Base64

/** Versioned, reversible identity. Never stores signed playback data in a Room key. */
data class CsIdentity(val plugin: String, val provider: String, val url: String, val season: Int = 0, val episode: Int = 0, val variant: String = "", val isEpisode: Boolean = episode != 0) {
    internal val hasDetailRoute: Boolean get() = provider.isNotBlank() && url.isNotBlank()

    fun slug(): String = "cs1:" + Base64.getUrlEncoder().withoutPadding().encodeToString(
        JSONObject().put("p", plugin).put("a", provider).put("u", url).put("s", season).put("e", episode).put("v", variant).put("k", isEpisode).toString().toByteArray())
    companion object {
        fun parse(value: String): CsIdentity? {
            if (!value.startsWith("cs1:")) return null
            require(value.length <= 32768)
            val data = JSONObject(String(Base64.getUrlDecoder().decode(value.substring(4))))
            val id = data.getString("p")
            require(id.matches(Regex("cs-[a-f0-9]{24}")))
            return CsIdentity(id, data.getString("a"), data.getString("u"), data.optInt("s"), data.optInt("e"), data.optString("v"), data.optBoolean("k", data.optInt("e") != 0))
        }

        /** Never throws on corrupt/deleted/legacy identifiers. */
        fun parseSafe(value: String): CsIdentity? = try { parse(value) }
        catch (_: Exception) { null }
        catch (_: StackOverflowError) { null }
    }
}
