package com.moviro.app.core

import com.moviro.app.data.network.DnsProvider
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
import java.time.Instant

class DiagnosticLogTest {
    @get:Rule val temp = TemporaryFolder()
    private val timestamp = Instant.parse("2026-12-09T12:00:00Z")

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
