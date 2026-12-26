package dev.atvrelay.protocol

import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class PolicyTest {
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
    @Test fun rejectBeforeOpeningSocket() {
        for (url in listOf("https://127.0.0.1", "https://[::1]/", "https://192.168.1.1/", "http://example.test/")) {
            val error=runCatching { safeGet(Request.Builder().url(url).build()).close() }.exceptionOrNull()
            assertTrue(error?.message in setOf("Public HTTPS required","Non-public address"))
        }
    }
    @Test fun releaseChoiceRequiresRoleAndPublicStable() {
        val r=JSONObject("""{"assets":[{"name":"ATVRelay-TV.apk","browser_download_url":"https://github.com/darvilp/ATVRelay/releases/download/v1/ATVRelay-TV.apk"}]}""")
        assertEquals("ATVRelay-TV.apk",newerAsset(r,true).getString("name"))
        assertTrue(runCatching { newerAsset(r,false) }.isFailure)
        assertTrue(runCatching { newerAsset(r.put("prerelease",true),true) }.isFailure)
    }
}
