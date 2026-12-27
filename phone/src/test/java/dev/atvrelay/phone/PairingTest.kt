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
    private val host = "192.0.2.42"

    @Test fun rediscoveryUsesCachedAddressesOnlyAfterCheckingTheSavedPin() = runBlocking {
        val saved = Peer("192.168.0.5", "saved-pin", "TV", "saved-token")
        val cached = listOf(saved.host, "203.0.113.9", "192.168.0.6", "192.168.0.6", "192.168.0.7")
        val probes = mutableListOf<String>()
        val moved = saved.rediscover(cached) {
            probes.add(it)
            if (it == "192.168.0.7") "saved-pin" else "different-pin"
        }
        assertEquals(listOf("192.168.0.6", "192.168.0.7"), probes)
        assertEquals(saved.copy(host = "192.168.0.7"), moved)
        assertNull(saved.rediscover(cached) { null })
        assertNull(saved.rediscover(cached) { "different-pin" })
        assertNull(saved.rediscover(listOf(saved.host)) { error("Already polling this address") })
    }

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
        assertTrue(refused.contains("Connection diagnostics"))
        val timeout = pairingFailure(SocketTimeoutException(), host, false)
        assertTrue(timeout.contains("Timed out"))
        assertTrue(timeout.contains("$host:8845"))
        assertTrue(timeout.contains("Connection diagnostics"))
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
