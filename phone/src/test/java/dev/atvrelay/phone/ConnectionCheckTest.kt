package dev.atvrelay.phone

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.security.cert.CertificateNotYetValidException
import javax.net.ssl.SSLHandshakeException

class ConnectionCheckTest {
    private val host = "192.168.8.25"
    private val wifi = NetworkState(true, Transport.WIFI, Subnet.SAME, true)
    private val sensitive = "https://$host:8845/v1/info?token=secret myTV 123456"

    @Test fun onlyPrivateTVAddressesAndKnownPorts() {
        for (input in listOf(host, " http://$host:8844/ ", "https://$host:8845", "$host:8844")) {
            assertEquals(host, tvAddress(input))
        }
        for (input in listOf("", "example.org", "203.0.113.24", "127.0.0.1", "::1", "$host:22", "10.0.0.999",
            "$host/path", "http://user@$host", "$host?key=token", "172.32.0.1", "192.168.08.25")) {
            assertNull(input, tvAddress(input))
        }
        assertThrows(IllegalArgumentException::class.java) { runBlocking {
            checkConnection("example.org", null, wifi, { error("unexpected request") })
        } }
    }

    @Test fun subnetUsesInterfacePrefixAndDetectsOwnAddress() {
        assertEquals(Subnet.SAME, subnetOf(host, listOf("192.168.9.30" to 23)))
        assertEquals(Subnet.DIFFERENT, subnetOf(host, listOf("192.168.9.30" to 24)))
        assertEquals(Subnet.DIFFERENT, subnetOf(host, listOf("192.168.8.240" to 25)))
        assertEquals(Subnet.SAME, subnetOf(host, listOf("172.22.0.2" to 16, "192.168.8.4" to 25)))
        assertEquals(Subnet.SELF, subnetOf(host, listOf(host to 24)))
        assertEquals(Subnet.NO_LAN, subnetOf(host, emptyList()))
    }

    @Test fun blockedOrMissingLanDoesNotOpenSockets() = runBlocking {
        for (net in listOf(wifi.copy(allowed = false), wifi.copy(subnet = Subnet.SELF),
            wifi.copy(transport = Transport.CELLULAR, subnet = Subnet.NO_LAN))) {
            val result = checkConnection(host, null, net, { fail() }, { _,_,_-> fail(); "" }, { _,_-> fail(); false })
            assertNull(result.browser)
            assertNull(result.pairing)
            assertTrue(result.advice().isNotEmpty())
        }
    }

    @Test fun savedIdentityRequiredBeforeFetchingInfo() = runBlocking {
        val mismatch = checkConnection(host, "old", wifi, {}, { _,_,opened -> opened(); "new" },
            { _,_-> fail("Do not fetch from another TV"); false })
        assertEquals(Outcome.DIFFERENT, mismatch.tls?.outcome)
        assertNull(mismatch.info)
        assertTrue(mismatch.advice().contains("identity"))
        for (saved in listOf(null, "verified")) {
            val good = checkConnection(host, saved, wifi, { assertEquals(host,it) },
                { ip,port,opened -> assertEquals(host, ip); assertEquals(8845, port); opened(); "verified" },
                { ip,pin -> assertEquals(host,ip); assertEquals("verified",pin); true })
            assertTrue(listOf(good.browser, good.pairing, good.tls, good.info).all { it?.outcome == Outcome.OK && it.ms >= 0 })
            assertEquals(saved != null, good.saved)
            assertEquals(saved != null, good.report().contains("Saved identity matched"))
            assertFalse(good.report().contains("verified"))
        }
    }

    @Test fun portFailureIsDifferentFromTlsOrApiFailure() = runBlocking {
        val refused = checkConnection(host, null, wifi, {},
            { _,_,_ -> throw ConnectException("ECONNREFUSED") })
        assertEquals(Outcome.OK, refused.browser?.outcome)
        assertEquals(Outcome.REFUSED, refused.pairing?.outcome)
        assertNull(refused.tls)
        assertTrue(refused.advice().contains("8845"))
        val wrongDate = checkConnection(host, null, wifi, {}, { _,_,opened ->
            opened()
            throw SSLHandshakeException(sensitive).apply { initCause(CertificateNotYetValidException()) }
        })
        assertEquals(Outcome.OK, wrongDate.pairing?.outcome)
        assertEquals(Outcome.CLOCK, wrongDate.tls?.outcome)
        assertNull(wrongDate.info)
        val slowTls = checkConnection(host, null, wifi, {}, { _,_,opened ->
            opened()
            throw SocketTimeoutException()
        })
        assertEquals(Outcome.OK, slowTls.pairing?.outcome)
        assertEquals(Outcome.TIMEOUT, slowTls.tls?.outcome)
        val invalid = checkConnection(host, null, wifi, {}, { _,_,opened -> opened(); "pin" }, { _,_-> false })
        assertEquals(Outcome.OK, invalid.tls?.outcome)
        assertEquals(Outcome.INVALID, invalid.info?.outcome)
        val secureOnly = checkConnection(host, null, wifi, { throw SocketTimeoutException() },
            { _,_,opened -> opened(); "pin" }, { _,_-> true })
        assertEquals(Outcome.TIMEOUT, secureOnly.browser?.outcome)
        assertTrue(secureOnly.advice().contains("browser port"))
    }

    @Test fun androidErrnosAndOverallInfoTimeout() = runBlocking {
        assertEquals(Outcome.UNREACHABLE, networkError(java.io.IOException("EHOSTUNREACH")))
        assertEquals(Outcome.BLOCKED, networkError(ConnectException("EACCES")))
        assertEquals(Outcome.TIMEOUT, networkError(ConnectException("ETIMEDOUT")))
        val slow = checkConnection(host, null, wifi, {}, { _, _, opened -> opened(); "pin" },
            { _, _ -> throw java.io.InterruptedIOException("timeout") })
        assertEquals(Outcome.OK, slow.tls?.outcome)
        assertEquals(Outcome.TIMEOUT, slow.info?.outcome)
    }

    @Test fun bothPortsFailAndReportsStayRedacted() = runBlocking {
        for (transport in listOf(Transport.WIFI, Transport.CELLULAR, Transport.VPN)) {
            val state = wifi.copy(transport = transport, discovered = false)
            val result = checkConnection(host, "private-pin", state, { throw NoRouteToHostException(sensitive) },
                { _,_,_-> throw SocketTimeoutException(sensitive) })
            assertEquals(Outcome.UNREACHABLE, result.browser?.outcome)
            assertEquals(Outcome.TIMEOUT, result.pairing?.outcome)
            assertNull(result.tls)
            assertNull(result.info)
            val report = result.report() + ConnectionIssue(host, Outcome.TIMEOUT, state).report()
            for (part in listOf(host, "secret", "myTV", "123456", "private-pin", "https://", "/v1/info")) {
                assertFalse(part, report.contains(part))
            }
            assertTrue(report.contains(transport.label))
            assertTrue(report.contains("Not seen"))
            if (transport == Transport.VPN) assertTrue(result.advice().contains("VPN"))
        }
    }
}
