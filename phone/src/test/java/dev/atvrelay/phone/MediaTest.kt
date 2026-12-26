package dev.atvrelay.phone

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class MediaTest {
    @Test fun rejectsInvalidWebPages() {
        assertEquals("https://example.org/", website("example.org").toString())
        listOf("file:///storage/emulated/0/a", "content://item/input", "javascript:alert(1)",
            "https://joe:pass@example.org", "a message", "https://example.org/ url").forEach {
            assertNull(it, website(it))
        }
    }

    @Test fun detectsMediaWithoutFetchingIt() {
        assertEquals("HLS", website("https://a.example.org/live.M3U8?token=fixture")!!.mediaKind())
        assertEquals("DASH", website("https://a.example.org/show")!!.mediaKind("application/dash+xml; charset=utf-8"))
        assertEquals("MP4", website("https://a.example.org/X.mp4")!!.mediaKind())
        listOf("chunk.ts","part.m4s","cc.vtt","audio.aac","file").forEach {
            assertNull(website("https://a.example.org/$it")!!.mediaKind())
        }
    }

    @Test fun embeddedPlayerManifestIsDiscoveredWithoutSharingFrameCredentials() {
        val page = "https://catalog.example.org/shows/episode"
        val url = "https://cdn.example.org/_v8/Mix-Case_123/master.m3u8?sig=a%2Fb%3Dc&n=2"
        val headers = mapOf(
            "referer" to "https://player.example.org/embed/private?session=private",
            "ORIGIN" to "https://player.example.org",
            "User-Agent" to "WebView",
            "Cookie" to "private-cookie", "Authorization" to "private-auth"
        )
        val master = requireNotNull(mediaRequest(page, url, headers))
        assertEquals("HLS", master.kind)
        assertEquals(url, master.url)
        assertEquals(page, master.page)
        assertEquals("https://player.example.org/", master.referrer)
        assertEquals("https://player.example.org", master.origin)
        assertEquals("WebView", master.userAgent)
        assertFalse(master.toString().contains("private"))
        assertFalse(master.allowPageCookies)
        val dom = Video(url, "Episode", "HLS", page, fromTag = true)
        assertFalse(master.including(dom).allowPageCookies)
        assertFalse(dom.including(master).allowPageCookies)
        assertEquals(master.referrer, master.including(dom).referrer)
        assertEquals(master.origin, master.including(dom).origin)
        val second = requireNotNull(mediaRequest(page, url, mapOf("Referer" to "https://second.example.org/")))
        assertEquals("https://second.example.org/", master.including(second).referrer)
        assertEquals("", master.including(second).origin)
        val third = requireNotNull(mediaRequest(page, url, mapOf("Origin" to "https://third.example.org")))
        assertEquals("", master.including(third).referrer)
        assertEquals("https://third.example.org", master.including(third).origin)
        val child = requireNotNull(mediaRequest(page, url.substringBefore("master") + "720p/variant.m3u8", headers))
        assertEquals(listOf(master), groupSources(listOf(child, master)))
        assertNull(mediaRequest(page, url.substringBefore("master") + "chunk.ts", headers))
    }

    @Test fun requestHintsAreScopedToThePageAndNeverRequiredForDetection() {
        val page = "https://site.example.org/watch"
        val url = "https://site.example.org/master.m3u8"
        val same = requireNotNull(mediaRequest(page, url, mapOf("Referer" to page)))
        assertEquals(page, same.referrer)
        assertTrue(same.allowPageCookies)
        val cross = requireNotNull(mediaRequest(page, url, mapOf("Referer" to "https://embed.example.org/")))
        assertFalse(cross.allowPageCookies)
        assertTrue(cross.origin.isEmpty())
        val invalid = requireNotNull(mediaRequest(page, url, mapOf(
            "Referer" to "https://name:pass@site.example.org/watch", "Origin" to "null")))
        assertTrue(invalid.referrer.isEmpty())
        assertTrue(invalid.origin.isEmpty())
        assertFalse(invalid.allowPageCookies)
        assertEquals("HLS", mediaRequest(page, url, emptyMap())?.kind)
        assertNull(mediaRequest("about:blank", url, emptyMap()))
        assertNull(mediaRequest(page, "blob:https://site.example.org/a", emptyMap()))
        assertNull(mediaRequest(page, "http://site.example.org/unsafe.m3u8", emptyMap()))
        assertNull(mediaRequest(page, "https://person:pass@site.example.org/unsafe.m3u8", emptyMap()))
    }

    @Test fun mergesHeaderHintsAndRanksActiveManifestAbovePreview() {
        val root = "https://cdn.example.org/"
        val master = Video(root+"master.m3u8", "Episode", "HLS", active=true, fromTag=true)
        val ref = "https://www.example.org/"
        val updated = master.including(Video(master.url, "index", "HLS", referrer=ref))
        assertEquals(ref,updated.referrer)
        assertEquals("Episode",updated.title)
        assertTrue(updated.active)
        val sub = Video(root+"video/720p.m3u8", "720", "HLS")
        val preview = Video(root+"preview.mp4","Preview","MP4")
        assertEquals(listOf(updated,preview),groupSources(listOf(sub,preview,updated)))
    }

    @Test fun preciseRangesIncludingLastByteAndInvalidOffsets() {
        assertEquals(0L..99, byteRange(null,100))
        assertEquals(99L..99,byteRange("bytes=99-",100))
        assertEquals(89L..99,byteRange("bytes=89-222",100))
        assertEquals(95L..99,byteRange("bytes=-5",100))
        assertEquals(0L..99,byteRange("bytes=-500",100))
        assertEquals(13L..20,byteRange("bytes=13-20",100))
        for (bad in listOf("bytes=100-", "bytes=-", "bytes=8-2","bytes=-0", "bytes=1-3,5-6",
            "bytes=1-9999999999999999999999","foo")) assertNull(bad,byteRange(bad,100))
        assertNull(byteRange(null,0))
    }

    @Test fun hlsResolvesAfterRedirectAndHidesOrigin() {
        val input = """#EXTM3U
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",URI="../audio/list"
#EXT-X-STREAM-INF:BANDWIDTH=1280000
high/master.m3u8?token=fixture
#EXT-X-MAP:URI="/init.mp4"
#EXT-X-BYTERANGE:360@0
segment.m4s"""
        val base = "https://cdn.example.org/video/redirect.m3u8".toHttpUrl()
        val seen = mutableListOf<Pair<String,Boolean>>()
        val out = rewritePlaylist(input,base) { url, manifest ->
            seen += url.toString() to manifest
            "/opaque/${seen.size}"
        }
        assertEquals(listOf("https://cdn.example.org/audio/list" to true,
            "https://cdn.example.org/video/high/master.m3u8?token=fixture" to true,
            "https://cdn.example.org/init.mp4" to false,
            "https://cdn.example.org/video/segment.m4s" to false),seen)
        assertTrue("URI=\"/opaque/1\"" in out)
        assertTrue("#EXT-X-BYTERANGE:360@0" in out)
        assertFalse("fixture" in out)
        assertFalse("cdn.example" in out)
    }

    @Test fun declinesDrmAndUnsafePlaylistLinks() {
        for (child in listOf("#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"key\"", "file:///path",
            "http://bad.example/media", "https://foo:bar@bad.example/media")) {
            assertThrows(BadSource::class.java) {
                rewritePlaylist("#EXTM3U\n$child","https://example.org/v".toHttpUrl()) { _,_->"forbidden" }
            }
        }
    }
}
