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
