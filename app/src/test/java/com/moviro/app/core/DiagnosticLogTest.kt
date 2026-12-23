package com.moviro.app.core

import com.moviro.app.data.network.DnsProvider
import com.moviro.app.data.remote.CatalogDetailException
import com.moviro.app.data.remote.DetailFailure
import com.moviro.app.data.remote.DnsResolutionException
import com.moviro.app.data.remote.MediaCheck
import com.moviro.app.data.remote.MediaResponseInfo
import com.moviro.app.data.remote.StreamFailure
import com.moviro.app.data.remote.StreamResolutionException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant

class DiagnosticLogTest {
    @get:Rule val temp = TemporaryFolder()
    private val timestamp = Instant.parse("2026-12-09T12:00:00Z")

    @Test fun `structured context uses bounded metadata instead of raw header values or names`() {
        val external = temp.newFolder("external")
        val files = DiagnosticFiles({ external }, { error("No fallback expected") })
        val secret = "https://fixture.test/private?token=fixture-secret"
        val plugin = "cs-" + "b".repeat(24)
        val operation = SourceDiagnostic(DiagnosticOperation.DETAIL, DiagnosticStage.LOAD_DETAIL, plugin, provider = secret)
        files.append(timestamp, DiagnosticArea.CATALOG, CatalogDetailException(DetailFailure.EMPTY_RESPONSE), source = operation)
        files.append(timestamp, DiagnosticArea.CATALOG, CatalogDetailException(DetailFailure.PROVIDER_FAILURE), source = operation.copy(pluginId = secret))
        files.append(timestamp, DiagnosticArea.DOWNLOAD, StreamResolutionException(
            secret, reason = StreamFailure.INVALID_MEDIA, httpStatus = 206,
            mediaResponse = MediaResponseInfo(MediaCheck.SIGNATURE, true, "TeXt/HTML; secret=fixture-secret"),
        ))
        files.append(timestamp, DiagnosticArea.STREAM, StreamResolutionException(
            secret, mediaResponse = MediaResponseInfo(MediaCheck.SIGNATURE, false, "application/fixture-secret"),
        ))

        val log = File(external, "logs/moviro.log").readText()
        assertTrue(log.contains("op=DETAIL stage=LOAD_DETAIL plugin=$plugin provider="))
        val providerKeys = Regex("provider=[a-f0-9]{16}").findAll(log).map { it.value }.toList()
        assertEquals(2, providerKeys.size)
        assertEquals(providerKeys.first(), providerKeys.last())
        assertTrue(log.contains("EMPTY_RESPONSE"))
        assertTrue(log.contains("INVALID_MEDIA HTTP 206 check=SIGNATURE probe=RANGE mime=text/html"))
        assertTrue(log.contains("check=SIGNATURE probe=FULL mime=other"))
        assertFalse(log.contains("fixture-secret"))
        assertFalse(log.contains("fixture.test"))
    }

    @Test fun `standard Android linkage messages retain class names but never paths or arbitrary text`() {
        val external = temp.newFolder("external")
        val files = DiagnosticFiles({ external }, { error("No fallback expected") })
        val className = "androidx.appcompat.app.AppCompatActivity"
        val cause = ClassNotFoundException("Didn't find class \"$className\" on path: DexPathList[/data/user/0/private/fixture.cs3]")
        val standard = NoClassDefFoundError("Failed resolution of: Landroidx/appcompat/app/AppCompatActivity;").apply { initCause(cause) }
        files.append(timestamp, DiagnosticArea.CRASH, standard)
        for (message in listOf("private/users/PrivateName", "https://fixture.test?token=bearer", "private.user.AccessToken", "Lfixture/Missing;\nCookie: xyz")) {
            files.append(timestamp, DiagnosticArea.CRASH, NoClassDefFoundError(message).apply { initCause(ClassNotFoundException(message)) })
        }
        val log = File(external, "logs/moviro.log").readText()
        assertEquals(listOf("missingClass=$className", "missingClass=$className"), Regex("missingClass=\\S+").findAll(log).map { it.value }.toList())
        listOf("DexPathList", "/data/user/0", "private/users", "PrivateName", "AccessToken", "fixture.test", "Cookie:").forEach { assertFalse(log.contains(it)) }
        assertTrue(log.contains("java.lang.NoClassDefFoundError"))
        assertTrue(log.contains("java.lang.ClassNotFoundException"))
    }

    @Test fun `extension settings errors do not include fields even if shaped like class names`() {
        val directory = temp.newFolder("settings")
        val files = DiagnosticFiles({ directory }, { error("No fallback expected") })
        val error = NoClassDefFoundError("Failed resolution of: Lprivate/FixtureToken;")
            .apply { addSuppressed(NoClassDefFoundError("Lprivate/FixtureKey;")) }
        files.append(timestamp, DiagnosticArea.EXTENSIONS, error,
            source = SourceDiagnostic(DiagnosticOperation.OPEN_EXTENSION_SETTINGS))
        val log = File(directory, "logs/moviro.log").readText()
        assertTrue(log.contains("OPEN_EXTENSION_SETTINGS"))
        assertTrue(log.contains("NoClassDefFoundError"))
        assertFalse(log.contains("FixtureToken"))
        assertFalse(log.contains("FixtureKey"))
    }

    @Test fun `Compose failure keeps screen and reason without recording the key or other free text`() {
        val directory = temp.newFolder("crash")
        val files = DiagnosticFiles({ directory }, { error("No fallback expected") })
        val privateKey = "https://fixture.test/private?token=fixture-token\nCookie: fixture-session"
        val frames = listOf(
            StackTraceElement("androidx.compose.ui.internal.InlineClassHelperKt", "throwIllegalArgumentException", "Compose.kt", 36),
            StackTraceElement("androidx.compose.ui.layout.LayoutNodeSubcompositionsState", "subcompose", "Compose.kt", 1366),
            StackTraceElement("androidx.compose.foundation.lazy.LazyListMeasuredItemProvider", "getAndMeasure", "Compose.kt", 53),
        ) + List(8) { depth -> StackTraceElement("fixture.Layout", "measure", "Fixture.kt", depth + 1) } +
            StackTraceElement("com.moviro.app.ui.screens.HomeScreenKt", "render", "HomeScreen.kt", 70)
        val duplicate = IllegalArgumentException(
            "Key \"$privateKey\" was already used. If you are using LazyColumn/Row please make sure you provide a unique key for each item.",
            IOException(privateKey),
        ).apply { stackTrace = frames.toTypedArray() }
        val unknown = IllegalArgumentException("Authorization: Bearer fixture-secret").apply { stackTrace = frames.toTypedArray() }

        files.append(timestamp, DiagnosticArea.CRASH, duplicate, screen = DiagnosticScreen.HOME)
        files.append(timestamp, DiagnosticArea.CRASH, unknown, screen = DiagnosticScreen.DETAIL)

        val log = File(directory, "logs/moviro.log").readText()
        assertTrue(log.contains("CRASH screen=HOME java.lang.IllegalArgumentException layout=LAZY_LIST reason=DUPLICATE_KEY"))
        assertTrue(log.contains("CRASH screen=DETAIL java.lang.IllegalArgumentException layout=LAZY_LIST reason=SUBCOMPOSE"))
        assertTrue(log.contains("java.io.IOException"))
        assertTrue(log.contains("HomeScreenKt.render:70"))
        listOf("fixture.test", "fixture-token", "fixture-session", "fixture-secret", "was already used").forEach {
            assertFalse(log.contains(it))
        }
    }

    @Test fun `entries keep diagnostic metadata but discard free text and URL frames`() {
        val external = temp.newFolder("external")
        val internal = temp.newFolder("internal")
        val secrets = listOf("token=secret123", "Cookie: session=sensitive", "Authorization: Bearer private", "https://fixture.test/secret")
        val cause = IOException(secrets.joinToString("\n"))
        cause.stackTrace = arrayOf(
            StackTraceElement(secrets.last(), "execute", "unsafe", 41),
            StackTraceElement("fixture.Client", "connect", secrets[1], 42),
        )
        val error = IllegalStateException(secrets[0], cause)
        DiagnosticFiles({ external }, { internal }).append(timestamp, DiagnosticArea.CATALOG, error)
        val log = File(external, "logs/moviro.log").readText()
        assertTrue(log.contains("$timestamp CATALOG java.lang.IllegalStateException"))
        assertTrue(log.contains("java.io.IOException"))
        assertTrue(log.contains("fixture.Client.connect:42"))
        assertTrue(log.contains("[redacted]"))
        secrets.forEach { assertFalse(log.contains(it)) }
        assertFalse(File(internal, "logs").exists())
    }

    @Test fun `missing and unwritable external storage fall back and failure of both is harmless`() {
        val internal = temp.newFolder("internal")
        val external = temp.newFile("unwritable")
        DiagnosticFiles({ null }, { internal }).append(timestamp, DiagnosticArea.STARTUP, IOException())
        DiagnosticFiles({ external }, { internal }).append(timestamp, DiagnosticArea.DOWNLOAD, IOException())
        val log = File(internal, "logs/moviro.log").readText()
        assertTrue(log.contains("STARTUP"))
        assertTrue(log.contains("DOWNLOAD"))
        DiagnosticFiles({ throw SecurityException() }, { external }).append(timestamp, DiagnosticArea.CRASH, IOException())
    }

    @Test fun `stream diagnostics include bounded reasons and status instead of exception messages`() {
        val external = temp.newFolder("external")
        val secret = "https://fixture.test/media?token=fixture-secret"
        val failure = StreamResolutionException(secret, reason = StreamFailure.HTTP_STATUS, httpStatus = 404)
        failure.addSuppressed(StreamResolutionException(secret, reason = StreamFailure.UNSUPPORTED_MANIFEST))
        DiagnosticFiles({ external }, { error("No fallback expected") }).append(timestamp, DiagnosticArea.STREAM, failure)
        val log = File(external, "logs/moviro.log").readText()
        assertTrue(log.contains("HTTP_STATUS HTTP 404"))
        assertTrue(log.contains("UNSUPPORTED_MANIFEST"))
        assertFalse(log.contains(secret))
    }

    @Test fun `rotation keeps the latest entry and at most three size bounded files`() {
        val external = temp.newFolder("external")
        val files = DiagnosticFiles({ external }, { error("Should not fall back") }, maxBytes = 140)
        repeat(20) { index -> files.append(timestamp.plusSeconds(index.toLong()), DiagnosticArea.CLOUDFLARE_DNS_LOOKUP, IOException()) }
        val logs = File(external, "logs").listFiles().orEmpty()
        assertEquals(setOf("moviro.log", "moviro.log.1", "moviro.log.2"), logs.map { it.name }.toSet())
        assertTrue(logs.all { it.length() <= 140 })
        assertTrue(File(external, "logs/moviro.log").readText().startsWith(timestamp.plusSeconds(19).toString()))
    }

    @Test fun `same throwable instance is recorded once within the window`() {
        var now = 0L
        val suppressor = DiagnosticSuppressor({ now })
        val error = IOException("fixture")
        assertTrue(suppressor.shouldRecord(DiagnosticArea.STREAM, error, null))
        // The next layer re-records the same instance (e.g. PLAYBACK after
        // STREAM); that duplicate must not reach the bounded log file.
        assertFalse(suppressor.shouldRecord(DiagnosticArea.PLAYBACK, error, null))
        assertTrue(suppressor.shouldRecord(DiagnosticArea.PLAYBACK, IOException("other instance"), null))
        now += 61_000
        assertTrue(suppressor.shouldRecord(DiagnosticArea.PLAYBACK, error, null))
    }

    @Test fun `repeated DNS failures for one host are suppressed until the window passes`() {
        var now = 0L
        val suppressor = DiagnosticSuppressor({ now })
        val deadHost = NetworkDiagnostic("dead.example", DnsProvider.CLOUDFLARE)
        fun failure() = DnsResolutionException(DnsProvider.CLOUDFLARE, false, 0, UnknownHostException("dead.example"))
        assertTrue(suppressor.shouldRecord(DiagnosticArea.CLOUDFLARE_DNS_LOOKUP, failure(), deadHost))
        repeat(5) {
            assertFalse(suppressor.shouldRecord(DiagnosticArea.CLOUDFLARE_DNS_LOOKUP, failure(), deadHost))
        }
        assertTrue(
            suppressor.shouldRecord(
                DiagnosticArea.CLOUDFLARE_DNS_LOOKUP, failure(),
                NetworkDiagnostic("other.example", DnsProvider.CLOUDFLARE),
            )
        )
        now += 5 * 60_000L
        assertTrue(suppressor.shouldRecord(DiagnosticArea.CLOUDFLARE_DNS_LOOKUP, failure(), deadHost))
    }

    @Test fun `timeout diagnostics keep only operation host and DNS provider`() {
        val external = temp.newFolder("external")
        val files = DiagnosticFiles({ external }, { error("No fallback expected") })
        val secretUrl = "https://fixture.test/track.srt?token=fixture-secret"
        val error = SocketTimeoutException(secretUrl)
        files.append(timestamp, DiagnosticArea.SUBTITLE_DOWNLOAD, error, NetworkDiagnostic("fixture.test", DnsProvider.QUAD9))
        files.append(timestamp, DiagnosticArea.SUBTITLE_DOWNLOAD, error, NetworkDiagnostic(secretUrl, DnsProvider.QUAD9))
        val log = File(external, "logs/moviro.log").readText()
        assertTrue(log.contains("SUBTITLE_DOWNLOAD host=fixture.test dns=QUAD9"))
        assertTrue(log.contains("SUBTITLE_DOWNLOAD host=[redacted] dns=QUAD9"))
        assertFalse(log.contains("fixture-secret"))
        assertFalse(log.contains("track.srt"))
    }
}
