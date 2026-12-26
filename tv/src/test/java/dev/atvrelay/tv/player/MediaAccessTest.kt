package dev.atvrelay.tv.player

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException

/** Use the TV's request policy with a synthetic origin in place of the network. */
class MediaAccessTest {
    private val base = "https://video.example.org"
    private val phone = "https://192.168.1.20:8846"
    private val relay = Relay("$phone/stream", "sha256/" + "a".repeat(43) + "=", "fixture", "$phone/captions")
    private val fixtures = System.getenv("ATV_SAMPLE_DIR")?.let { File(it) }
    private val clip = fixtures?.resolve("ATVRelay-check.mp4")?.readBytes() ?: ByteArray(2048) { it.toByte() }
    private val captions = fixtures?.resolve("ATVRelay-check.vtt")?.readText() ?: "WEBVTT\n\n"

    private fun fetch(url: String, route: Relay?, offset: Int? = null): ByteArray {
        val client = mediaClient(route).newBuilder().addInterceptor { chain ->
            val req = chain.request()
            val answer = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("fixture")
            assertEquals(if (route == null) null else "Bearer fixture", req.header("Authorization"))
            when (req.url.encodedPath) {
                "/redirect" -> answer.code(302).header("Location", "https://cdn.example.org/stream")
                    .body(ByteArray(0).toResponseBody()).build()
                "/captions" -> answer.code(200).body(captions.toResponseBody()).build()
                "/stream" -> {
                    val start = requireNotNull(offset)
                    assertEquals("bytes=$start-", req.header("Range"))
                    answer.code(206).header("Content-Range","bytes $start-${clip.lastIndex}/${clip.size}")
                        .body(clip.copyOfRange(start, clip.size).toResponseBody()).build()
                }
                else -> error("Unexpected resource")
            }
        }.build()
        val request = Request.Builder().url(url).apply { offset?.let { header("Range", "bytes=$it-") } }.build()
        return client.newCall(request).execute().use { response ->
            assertEquals(if (offset == null) 200 else 206, response.code)
            response.body!!.bytes()
        }
    }

    @Test fun directAndRelayKeepSeekOffsetsAndSidecar() {
        for (offset in listOf(0, clip.size / 2, clip.lastIndex)) {
            val wanted = clip.copyOfRange(offset, clip.size)
            assertArrayEquals(wanted, fetch("$base/redirect", null, offset))
            assertArrayEquals(wanted, fetch(relay.url, relay, offset))
        }
        assertTrue(captions.startsWith("WEBVTT"))
        assertArrayEquals(captions.toByteArray(), fetch("$base/captions", null))
        assertArrayEquals(captions.toByteArray(), fetch(relay.subtitle, relay))
    }

    @Test fun relayTokenNeverLeavesTheSelectedPhone() {
        for (url in listOf("$base/stream", "https://192.168.1.21:8846/stream", "https://192.168.1.20:8845/stream")) {
            assertThrows(IOException::class.java) { fetch(url, relay, 0) }
        }
        assertThrows(IOException::class.java) { fetch(relay.url, null, 0) }
    }
}
