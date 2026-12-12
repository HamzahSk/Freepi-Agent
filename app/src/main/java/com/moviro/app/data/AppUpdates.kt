package com.moviro.app.data

import android.content.Context
import com.moviro.app.core.SingleFlight
import com.moviro.app.data.remote.HttpResponseException
import com.moviro.app.data.remote.ParseException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.transportFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppUpdate(val version: String, val notes: String)

/** Persists attempts before I/O so restarts and failed requests obey the daily limit. */
class AppUpdates internal constructor(
    private val currentVersionCode: Int,
    private val lastAttempt: () -> Long?,
    private val saveAttempt: (Long) -> Boolean,
    private val fetchLatest: suspend () -> String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context, http: OkHttpClient, currentVersionCode: Int) : this(
        currentVersionCode,
        context.getSharedPreferences("app_updates", Context.MODE_PRIVATE).let { prefs ->
            { if (prefs.contains("last_attempt")) prefs.getLong("last_attempt", 0L) else null }
        },
        context.getSharedPreferences("app_updates", Context.MODE_PRIVATE).let { prefs ->
            { timestamp -> prefs.edit().putLong("last_attempt", timestamp).commit() }
        },
        { fetchLatest(http) },
    )

    private val flight = SingleFlight<Unit, AppUpdate?>()

    suspend fun check(): AppUpdate? = flight.run(Unit) {
        withContext(Dispatchers.IO) {
            val timestamp = now()
            val previous = lastAttempt()
            if (previous != null) {
                if (timestamp < previous) {
                    saveAttempt(timestamp)
                    return@withContext null
                }
                if (timestamp - previous < INTERVAL_MS) return@withContext null
            }
            if (!saveAttempt(timestamp)) return@withContext null
            try {
                parseUpdate(fetchLatest(), currentVersionCode)
            } catch (error: CancellationException) {
                throw error
            } catch (_: SourceException) {
                currentCoroutineContext().ensureActive()
                null
            }
        }
    }

    companion object {
        internal const val INTERVAL_MS = 24 * 60 * 60 * 1000L
        const val DOWNLOAD_PAGE = "https://moviro.vercel.app/#rilis"
        private val ENDPOINTS = listOf(
            "https://moviro.vercel.app/api/latest",
            "https://moviro.rikorec.my.id/api/latest",
        )
        private const val MAX_BYTES = 128 * 1024L

        internal suspend fun fetchLatest(http: OkHttpClient, endpoints: List<String> = ENDPOINTS): String {
            val client = http.newBuilder().retryOnConnectionFailure(false)
                .followRedirects(false).followSslRedirects(false)
                .connectTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build()
            var failure: SourceException? = null
            for (url in endpoints) {
                currentCoroutineContext().ensureActive()
                try {
                    val body = client.newCall(Request.Builder().url(url).header("Accept", "application/json").build())
                        .execute().use { response ->
                            if (!response.isSuccessful) throw HttpResponseException(response.code)
                            val body = response.body ?: throw ParseException("Missing update response")
                            if (body.contentLength() > MAX_BYTES) throw ParseException("Update response too large")
                            val source = body.source()
                            source.request(MAX_BYTES + 1)
                            val bytes = source.buffer.readByteArray()
                            if (bytes.size > MAX_BYTES) throw ParseException("Update response too large")
                            bytes.toString(Charsets.UTF_8)
                        }
                    parseUpdate(body, 0)
                    return body
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    failure = error.transportFailure() ?: error as? SourceException
                        ?: ParseException("Invalid update response", error)
                }
            }
            throw failure ?: SourceException("Update information unavailable")
        }

        internal fun parseUpdate(body: String, currentVersionCode: Int): AppUpdate? = try {
            val json = JSONObject(body)
            val version = json.getString("version")
            val match = Regex("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)").matchEntire(version)
                ?: throw ParseException("Invalid stable version")
            val major = match.groupValues[1].toLong()
            val minor = match.groupValues[2].toLong()
            val patch = match.groupValues[3].toLong()
            if (major > 2100 || minor > 99 || patch > 99) throw ParseException("Invalid version range")
            val code = major * 1_000_000 + minor * 10_000 + patch * 100 + 99
            if (code > 2_100_000_000 || (json.get("versionCode") !is Number || json.get("versionCode").toString() != code.toString())) throw ParseException("Invalid version code")
            val notes = json.getString("notes")
            if (notes.length > 24_000) throw ParseException("Release notes too large")
            if (code > currentVersionCode) AppUpdate(version, notes.trim()) else null
        } catch (error: ParseException) {
            throw error
        } catch (error: Exception) {
            throw ParseException("Invalid update metadata", error)
        }
    }
}
