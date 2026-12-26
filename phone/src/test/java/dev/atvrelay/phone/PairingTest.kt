package dev.atvrelay.phone

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.security.cert.CertificateNotYetValidException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PairingTest {
    private val host = "192.168.1.101"

    @Test fun retryIsBoundedToOneTransientFailure() = runBlocking {
        var attempts = 0
        val result = pairingRequest {
            if (++attempts == 1) throw SocketTimeoutException()
            "pending"
        }
        assertEquals("pending", result)
        assertEquals(2, attempts)
        for (error in listOf(SocketTimeoutException(), ApiError("Connection declined"), SSLHandshakeException("pin"))) {
            attempts = 0
            val thrown = runCatching { pairingRequest { attempts++; throw error } }.exceptionOrNull()
            assertEquals(error.javaClass, thrown?.javaClass)
            assertEquals(error.message, thrown?.message)
            assertEquals(if (error is SocketTimeoutException) 2 else 1, attempts)
        }
    }

    @Test fun explainsNativePortAndKeepsApprovalErrors() {
        val refused = pairingFailure(ConnectException(), host, false)
        assertTrue(refused.contains("$host:8845"))
        assertTrue(refused.contains("Browser"))
        assertTrue(pairingFailure(SocketTimeoutException(), host, false).contains("Timed out"))
        assertTrue(pairingFailure(IOException(), host, true).contains("approval"))
        assertEquals("Connection declined", pairingFailure(ApiError("Connection declined"), host, true))
    }

    @Test fun identifiesClockProblemsWithoutExposingTransportDetails() {
        val error = SSLHandshakeException("sensitive details")
        assertTrue(pairingFailure(error, host, false).contains("secure connection"))
        error.initCause(CertificateNotYetValidException())
        assertTrue(pairingFailure(error, host, false).contains("date and time"))
        assertFalse(pairingFailure(IOException("sensitive details"), host, false).contains("sensitive details"))
    }
}
