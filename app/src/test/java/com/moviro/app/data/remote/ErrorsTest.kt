package com.moviro.app.data.remote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException

class ErrorsTest {
    @Test fun `connect and route failures are not TLS verification failures`() {
        val connect = ConnectException("refused").apply {
            addSuppressed(SSLHandshakeException("reset"))
        }
        assertFalse(connect.isTlsFailure())
        assertTrue(connect.isConnectionRejected())
        assertTrue(connect.transportFailure() is ConnectionRejectedException)
        assertFalse(NoRouteToHostException().isTlsFailure())
        assertTrue(NoRouteToHostException().transportFailure() is ConnectionRejectedException)
    }

    @Test fun `bare handshake reset is rejected, certificate handshake is TLS`() {
        val reset = SSLHandshakeException("connection reset")
        assertFalse(reset.isTlsFailure())
        assertTrue(reset.isConnectionRejected())

        val badCert = SSLHandshakeException("bad cert").apply { initCause(CertificateException("expired")) }
        assertTrue(badCert.isTlsFailure())
        assertFalse(badCert.isConnectionRejected())
        assertTrue(badCert.transportFailure() is TlsVerificationException)
    }
}
