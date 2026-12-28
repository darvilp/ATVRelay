package dev.atvrelay.phone

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PhoneCacheTest {
    @get:Rule val temp = TemporaryFolder()
    private val url = "https://cdn.example.org/a.mp4?token=private"
    private val limit = CacheLimit.DEFAULT.bytes

    private fun box(type: String, data: ByteArray = byteArrayOf()): ByteArray =
        Buffer().writeInt(data.size + 8).writeUtf8(type).write(data).readByteArray()

    // Small synthetic sample tables and an opaque payload, no network or real media.
    private fun track(codec: String, extra: ByteArray = byteArrayOf()): ByteArray {
        val description = Buffer().writeInt(0).writeInt(1).write(box(codec, ByteArray(78) + extra)).readByteArray()
        return box("trak", box("mdia", box("minf", box("stbl", box("stsd", description)))))
    }
    private val header = box("ftyp", "isom0000mp42".toByteArray())
    private val movie = box("moov", track("avc1") + track("mp4a"))
    private val data = box("mdat", ByteArray(256) { it.toByte() })
    private val video = header + movie + data
    private fun response(content: ByteArray = video, length: Long = content.size.toLong(),
                         mime: String = "video/mp4", status: Int = 200, target: String = url) =
        Response.Builder().request(Request.Builder().url(target).build())
            .protocol(Protocol.HTTP_1_1).code(status).message("fixture").header("Content-Type", mime)
            .body(Buffer().write(content).asResponseBody(null, length)).build()

    private fun store(source: Response, budget: CacheLimit = CacheLimit.DEFAULT,
                      progress: (Long, Long) -> Unit = { _, _ -> }) =
        PhoneCache.store(temp.root, source, budget, progress)
    private fun assertClean() = assertFalse(temp.root.walkTopDown().any { it.isFile })

    @Test fun readsAndRoundTripsDecimalGigabytesWithoutRounding() {
        assertEquals(500_000_000L, CacheLimit.DEFAULT.bytes)
        for ((input, bytes) in listOf(".5" to 500_000_000L, "1" to 1_000_000_000L,
            " 2,75 " to 2_750_000_000L, "12.01" to 12_010_000_000L, "32.00" to 32_000_000_000L)) {
            val parsed = requireNotNull(CacheLimit.parse(input))
            assertEquals(bytes, parsed.bytes)
            assertEquals(bytes, CacheLimit.parse(parsed.gb)?.bytes)
        }
        assertEquals("2.5", CacheLimit.parse("2,50")?.gb)
        for (bad in listOf(null, "", "0", "0.00", "-1", "1,000", "1.2.3", "NaN", "1e4",
            "0.001", "999999999999999", "2 GB")) assertNull(CacheLimit.parse(bad))
    }

    @Test fun loweringTheLimitPreservesAnActiveFileAndRaisingItAllowsAnother() {
        val small = requireNotNull(CacheLimit.parse("0.01"))
        val large = requireNotNull(CacheLimit.parse("0.02"))
        val bytes = header + movie + box("mdat", ByteArray(10_000_000))
        val first = store(response(bytes), large)
        try {
            val error = assertThrows(BadSource::class.java) { store(response(), small) }
            assertTrue(error.message.orEmpty().contains("0.01 GB"))
            assertEquals(bytes.size.toLong(), first.length())
            val second = store(response(), large)
            PhoneCache.discard(second)
        } finally { PhoneCache.discard(first) }
        PhoneCache.discard(store(response(), small))
        assertClean()
    }

    @Test fun onlyExplicitProgressiveHttpsCandidatesQualify() {
        val item = Video(url, "Clip", "MP4")
        assertTrue(canCacheVideo(item))
        assertTrue(canCacheVideo(item.copy(kind = "M4V", url = "https://example.org/v.M4V")))
        for (kind in listOf("HLS", "DASH", "MKV", "Video", "MP3"))
            assertFalse(canCacheVideo(item.copy(kind = kind)))
        for (path in listOf("http://example.org/x.mp4", "https://user@example.org/x.mp4",
            "https://192.168.0.12/x.mp4", "https://example.local/x.mp4", "https://example.org/x.m3u8?x=.mp4",
            "https://example.org/x.mpd", "https://example.org/x.m4s", "blob:https://example.org/x.mp4"))
            assertFalse(canCacheVideo(item.copy(url = path)))
    }

    @Test fun cachedAndLiveRequestsKeepTheSameOriginAndCookieBoundary() {
        val item = Video(url, "Clip", "MP4", page = "https://catalog.example.org/page",
            userAgent = "Browser", referrer = "https://frame.example.org/",
            origin = "https://frame.example.org", allowPageCookies = false)
        val request = relayRequest(item, url.toHttpUrl()).build()
        assertEquals("Browser", request.header("User-Agent"))
        assertEquals(item.referrer, request.header("Referer"))
        assertEquals(item.origin, request.header("Origin"))
        assertNull(request.header("Cookie"))
        val sidecar = relayRequest(item, "https://other.example.org/subs.vtt".toHttpUrl()).build()
        assertEquals(0, sidecar.headers.size)
    }

    @Test fun cacheIsByteExactAndSupportsResumeSuffixAndInvalidRanges() {
        val events = mutableListOf<Pair<Long, Long>>()
        val bytes = header + data + movie // moov may follow the video data
        val file = store(response(bytes, mime = "application/octet-stream")) { n, total -> events += n to total }
        try {
            val size = bytes.size.toLong()
            assertEquals(listOf(0L to size, size to size), events)
            assertFalse(file.name.contains("private"))
            fun read(range: String) = relayFileResponse(file.inputStream(), file.length(), "video/mp4", range)
            read("").let {
                assertEquals(200, it.status)
                assertEquals("bytes", it.headers["Accept-Ranges"])
                assertArrayEquals(bytes, it.body.use { s -> s.readBytes() })
            }
            read("bytes=16-25").let {
                assertEquals(206, it.status)
                assertEquals(10L, it.length)
                assertEquals("bytes 16-25/$size", it.headers["Content-Range"])
                assertArrayEquals(bytes.sliceArray(16..25), it.body.use { s -> s.readBytes() })
            }
            assertArrayEquals(bytes.takeLast(3).toByteArray(), read("bytes=-3").body.use { it.readBytes() })
            assertArrayEquals(bytes.drop(15).toByteArray(), read("bytes=15-").body.use { it.readBytes() })
            read("bytes=$size-").let {
                assertEquals(416, it.status)
                assertEquals("bytes */$size", it.headers["Content-Range"])
                it.body.close()
            }
        } finally { PhoneCache.discard(file) }
        assertClean()
    }

    @Test fun rejectsIncompleteUnboundedOrDisallowedResponsesWithoutLeavingBytes() {
        for (source in listOf(response(status = 403), response(status = 206), response(length = -1),
            response(length = 0), response(length = limit + 1), response(length = video.size + 1L),
            response(length = video.size - 1L), response(mime = "text/html"),
            response(mime = "application/vnd.apple.mpegurl"), response(target = "https://example.org/x.m3u8"),
            response().newBuilder().header("Content-Range", "bytes 0-99/100").build(),
            response().newBuilder().header("Content-Encoding", "gzip").build(),
            response().newBuilder().header("Cache-Control", "private, no-store").build())) {
            val error = assertThrows(BadSource::class.java) { store(source) }
            assertFalse(error.message.orEmpty().contains("private"))
            assertClean()
        }
    }

    @Test fun mismatchedBytesProtectedTracksAndFragmentsFailClosed() {
        for (bytes in listOf("<html>fake video</html>".toByteArray(), "#EXTM3U\nsegment.ts".toByteArray(),
            header + movie, header + data, header + box("moov", track("mp4a")) + data,
            video + box("pssh"), video + box("moof"), video + byteArrayOf(1, 2),
            header + box("moov", track("avc1") + box("mvex")) + data,
            header + box("moov", track("avc1", box("sinf"))) + data,
            header + box("moov", track("avc1") + track("enca")) + data,
            header + box("moov", track("encv")) + data, header + box("moov", track("junk")) + data,
            video + Buffer().writeInt(1).writeUtf8("free").writeLong(Long.MAX_VALUE).readByteArray())) {
            assertThrows(BadSource::class.java) { store(response(bytes)) }
            assertClean()
        }
    }

    @Test fun cancellingTheCoroutineCancelsTheLatestCallAndDiscardsUnclaimedFiles() = runBlocking {
        // Observe both calls as if redirected, without executing either on a network.
        val client = OkHttpClient()
        val request = Request.Builder().url(url).build()
        for (cancelOnComplete in listOf(false, true)) {
            val first = client.newCall(request)
            val current = client.newCall(request)
            val worker = launch(Dispatchers.IO) {
                val session = CacheSession(temp.root, Video(url, "Clip", "MP4"), CacheLimit.DEFAULT, true) { _, observe ->
                    observe(first)
                    observe(current)
                    response()
                }
                session.prepare { update ->
                    if ((update.done == update.total) == cancelOnComplete) cancel()
                }
                fail("Cancelled cache must not transfer ownership")
            }
            worker.join()
            assertTrue(worker.isCancelled)
            assertFalse(first.isCanceled())
            assertTrue(current.isCanceled())
            assertClean()
        }
    }

    @Test fun cancellationsReleasePartialAndCompletedFilesAndTheirReservations() {
        val payload = header + movie + box("mdat", ByteArray(2 * 1024 * 1024))
        for (cancelAtEnd in listOf(false, true)) {
            assertThrows(CancellationException::class.java) {
                store(response(payload)) { n, total ->
                    if (n > 0 && (n == total) == cancelAtEnd) throw CancellationException()
                }
            }
            assertClean()
        }
    }

    @Test fun quotaIncludesActiveAndPendingGrantsAndRestartCleanupPreservesLiveFiles() {
        val first = store(response()) { n, _ ->
            if (n == 0L) {
                val error = assertThrows(BadSource::class.java) { store(response(length = limit)) }
                assertTrue(error.message.orEmpty().contains("0.5 GB"))
            }
        }
        try {
            val stale = File(first.parentFile, "leftover.mp4").apply { writeBytes(video) }
            PhoneCache.prepare(temp.root)
            assertFalse(stale.exists())
            assertTrue(first.exists())
            assertTrue(assertThrows(BadSource::class.java) { store(response(length = limit)) }
                .message.orEmpty().contains("0.5 GB"))
            val second = store(response())
            assertNotEquals(first, second)
            PhoneCache.discard(second)
            assertTrue(first.exists())
        } finally { PhoneCache.discard(first) }
        assertClean()
    }
}
