package dev.atvrelay.protocol

import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import java.security.cert.CertificateExpiredException
import javax.net.ssl.SSLException

class DiagnosticsTest {
    @Test fun reportIsBoundedRelativeAndClearable() {
        var clock = 12345678L
        val history = EventHistory { clock++ }
        history.add(Event.PAIR_QR)
        repeat(16) { history.add(Event.PAIR_REQUEST) }
        val lines = history.report().lines()
        assertEquals(16, lines.size)
        assertEquals("+0s PAIR_REQUEST", lines.first())
        assertEquals("+15s PAIR_REQUEST", lines.last())
        history.clear()
        assertEquals("No events yet", history.report())
    }

    @Test fun failuresRetainOnlyAllowlistedCategories() {
        val privateData = "https://example.invalid/file.apk?token=secret 192.0.2.5 123456"
        val history = EventHistory { 10L }
        val tls = SSLException(privateData).apply { initCause(CertificateExpiredException(privateData)) }
        listOf(tls, SocketTimeoutException(privateData), Exception(privateData)).forEach {
            history.add(failureEvent(it))
        }
        assertEquals("+0s CHECK_CLOCK\n+0s TIMEOUT\n+0s REQUEST_FAILED", history.report())
    }
}
