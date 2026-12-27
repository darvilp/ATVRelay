package dev.atvrelay.protocol

import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class PolicyTest {
    @Test fun newIdentityToleratesSmallClockSkewWithoutChangingThePin() {
        val identity = Identity.temporary()
        val cert = identity.store.getCertificate("relay") as java.security.cert.X509Certificate
        val now = System.currentTimeMillis()
        cert.checkValidity(java.util.Date(now - 240_000))
        assertThrows(java.security.cert.CertificateNotYetValidException::class.java) {
            cert.checkValidity(java.util.Date(now - 360_000))
        }
        assertEquals(identity.pin, okhttp3.CertificatePinner.pin(cert))
    }

    @Test fun handleLanAndPublicSeparately() {
        listOf("192.168.2.3","172.20.1.8","10.2.3.4").forEach { assertTrue(isLan(it)) }
        listOf("127.0.0.1","192.168.2.256","10.0.1","172.32.0.1","10.00.0.3","google.com").forEach { assertFalse(isLan(it)) }
        listOf("0.0.0.0","127.0.0.1","10.1.1.1","::1","fe80::123","100.72.1.1","224.0.0.1",
            "192.0.2.2","169.254.1.1","198.18.1.1","fc00::7","::ffff:192.168.1.1","2001:db8::1").forEach {
            assertFalse(it,publicAddress(InetAddress.getByName(it)))
        }
        assertTrue(publicAddress(InetAddress.getByName("8.8.8.8")))
        assertTrue(publicAddress(InetAddress.getByName("2606:4700:4700::1111")))
    }
    @Test fun sitePlayerOnlyAcceptsHttpsWebPages() {
        val page="https://video.example/watch?ep=2&lang=sub#player"
        assertEquals(page,sitePage(page).toString())
        for (input in listOf("http://video.example/", "https://video.example:8845/",
            "https://user:pass@video.example/", "https://@video.example/", "https://video.example/ line",
            "https://localhost/", "https://router.local/", "https://tv.home.arpa/", "https://tv.lan/",
            "https://[::1]/", "https://127.0.0.1/", "https://0x7f000001/", "https://127.1/",
            "https://video.example/" + "a".repeat(8200), "intent://video.example/", "file:///private",
            "javascript:alert(1)", "data:text/html,ok", "https://single/")) {
            assertNull(input.take(50),sitePage(input))
        }
    }

    @Test fun rejectBeforeOpeningSocket() {
        for (url in listOf("https://127.0.0.1", "https://[::1]/", "https://192.168.1.1/", "http://example.test/")) {
            val error=runCatching { safeGet(Request.Builder().url(url).build()).close() }.exceptionOrNull()
            assertTrue(error?.message in setOf("Public HTTPS required","Non-public address"))
        }
    }
}
