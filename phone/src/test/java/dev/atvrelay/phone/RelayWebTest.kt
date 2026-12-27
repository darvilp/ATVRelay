package dev.atvrelay.phone

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class RelayWebTest {
    private val master = "https://cdn.example.org/video/master.m3u8?token=private"
    private val hls = "application/vnd.apple.mpegurl"
    private fun response(body: String, mime: String = hls, status: Int = 200) =
        Response.Builder().request(Request.Builder().url(master).build())
            .protocol(Protocol.HTTP_1_1).code(status).message("fixture")
            .header("Content-Type", mime).body(body.toResponseBody()).build()

    @Test fun videosUsesLatestRequestForSamePageAndSourceOnly() {
        val page = "https://catalog.example.org/episode"
        val dom = Video(master, "Episode", "HLS", page, fromTag = true)
        val selected = Choice(dom, "exo", "ask", "https://caption.example.org/a.vtt", "720", "en")
        val request = requireNotNull(mediaRequest(page, master, mapOf(
            "Referer" to "https://player.example.org/embed?secret=1",
            "Origin" to "https://player.example.org", "User-Agent" to "WebView")))
        val latest = dom.including(request)
        val fresh = requireNotNull(selected.refreshed(listOf(latest)))
        assertEquals(selected.copy(video = latest), fresh)
        assertEquals("https://player.example.org/", fresh.video.referrer)
        assertFalse(fresh.video.allowPageCookies)
        assertNull(selected.refreshed(listOf(latest.copy(page = page + "2"))))
        assertNull(selected.refreshed(listOf(latest.copy(url = master + "2"))))
    }

    @Test fun permanentFailuresNeverMasqueradeAsTransportOutages() {
        fun expect(response: Response, expected: Int, dash: Boolean = false) {
            val result = relayWebResponse(response, !dash, dash,
                { _, _ -> error("No child expected") }, { error("No template expected") })
            assertEquals(expected, result.status)
            assertEquals(0L, result.length)
            assertEquals(-1, result.body.use { it.read() })
        }
        expect(response("<html>private</html>", "text/html; charset=UTF-8"), 415)
        expect(response("<html>private</html>"), 422)
        expect(response("#EXTM3U-invalid\nprivate"), 422)
        expect(response("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"private\""), 422)
        expect(response("#EXTM3U\nfile:///private"), 422)
        expect(response("a".repeat(2_097_153)), 422)
        expect(response("<MPD/>", "application/dash+xml"), 422, true)
        for (status in listOf(403, 410, 503)) expect(response("private", "text/html", status), status)
    }

    @Test fun byteOrderMarkAndRelativeVariantAreHandledBeforeSendingThePlaylist() {
        val origin = response("\uFEFF#EXTM3U\r\n#EXT-X-STREAM-INF:BANDWIDTH=400000\r\n720/index.m3u8")
        val result = relayWebResponse(origin, true, false, { url, playlist ->
            assertTrue(playlist)
            assertEquals("https://cdn.example.org/video/720/index.m3u8", url.toString())
            "/opaque/1"
        }, { error("No DASH template") })
        assertEquals(200, result.status)
        val rewritten = result.body.bufferedReader().use { it.readText() }
        assertEquals("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=400000\n/opaque/1", rewritten)
    }

    @Test fun partialSegmentStillStreamsAsBytes() {
        val input = response("part", "video/mp2t", 206).newBuilder()
            .header("Content-Range", "bytes 2-5/8").build()
        val result = relayWebResponse(input, false, false, { _, _ -> error("unexpected") }, { error("unexpected") })
        assertEquals(206, result.status)
        assertEquals("bytes 2-5/8", result.headers["Content-Range"])
        assertEquals("part", result.body.bufferedReader().use { it.readText() })
    }
}
