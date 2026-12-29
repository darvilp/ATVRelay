package dev.atvrelay.phone

import dev.atvrelay.protocol.CACHE_BEGIN
import dev.atvrelay.protocol.CACHE_FINISH
import dev.atvrelay.protocol.CACHE_CANCEL
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CacheSessionTest {
    @get:Rule val temp = TemporaryFolder()
    private val movie = Video("https://cdn.example.org/a.mp4", "Example", "MP4")
    private val hls = Video("https://cdn.example.org/playlist.m3u8?token=original", "Example", "HLS")
    private val ts = ByteArray(188 * 400) { if (it % 188 == 0) 0x47 else 0x10 }
    private val playlist = """
        #EXTM3U
        #EXT-X-TARGETDURATION:6
        #EXTINF:6,Private
        0.ts?token=secret
        #EXTINF:6,
        1.ts
        #EXTINF:6,
        2.ts
        #EXTINF:6,
        3.ts
        #EXTINF:6,
        4.ts
        #EXT-X-ENDLIST
    """.trimIndent()

    private fun box(name: String, bytes: ByteArray) =
        Buffer().writeInt(bytes.size + 8).writeUtf8(name).write(bytes).readByteArray()
    private val ftyp = box("ftyp", "isom0000mp42".toByteArray())
    private val data = box("mdat", ByteArray(1024 * 1024) { (it % 251).toByte() })
    private val mvhd = box("mvhd", Buffer().write(ByteArray(12)).writeInt(1000).writeInt(60000).write(ByteArray(12)).readByteArray())
    private val moov = box("moov", mvhd + box("trak", box("mdia", box("minf", box("stbl",
        box("stsd", Buffer().writeInt(0).writeInt(1).write(box("avc1", ByteArray(78))).readByteArray()))))))
    private val fast = ftyp + moov + data
    private val slow = ftyp + data + moov

    private class Stall(val after: Int) {
        val waiting = CountDownLatch(1)
        val release = CountDownLatch(1)
        fun pause() {
            waiting.countDown()
            check(release.await(8, TimeUnit.SECONDS))
        }
        fun reached() = assertTrue(waiting.await(4, TimeUnit.SECONDS))
    }

    private fun response(request: Request, content: ByteArray, mime: String = "video/mp4",
                         stall: Stall? = null, etag: String = "\"v1\"", size: Int = content.size): Response {
        val source = object : Source {
            var offset = 0
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (offset == stall?.after) stall.pause()
                if (offset == content.size) return -1
                val count = minOf(content.size - offset, byteCount.toInt())
                sink.write(content, offset, count)
                offset += count
                return count.toLong()
            }
            override fun timeout() = Timeout.NONE
            override fun close() = Unit
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("fixture")
            .header("Content-Type", mime).header("ETag", etag).code(200)
            .body(source.buffer().asResponseBody(null, size.toLong())).build()
    }

    private fun CacheSession.read(path: String = root, range: String = ""): ByteArray =
        requireNotNull(response(path, range)).body.use { it.readBytes() }

    private fun clean() = runBlocking {
        withTimeout(3000) { while (temp.root.walkTopDown().any { it.isFile }) delay(10) }
    }

    @Test fun fastStartBuffersByDurationAndReadsAcrossTheMovingBoundary() = runBlocking {
        val stall = Stall(256 * 1024)
        val cache = CacheSession(temp.root, movie, CacheLimit.DEFAULT, false) { req, _ ->
            check(req.header("Range") == null)
            response(req, fast, stall = stall)
        }
        cache.use {
            withTimeout(3000) { it.prepare {} }
            stall.reached()
            val prefix = it.response(it.root, "bytes=0-4095")!!
            assertEquals(206, prefix.status)
            assertEquals("bytes 0-4095/${fast.size}", prefix.headers["Content-Range"])
            assertArrayEquals(fast.copyOf(4096), prefix.body.use { b -> b.readBytes() })
            assertEquals(416, it.response(it.root, "bytes=${fast.size}-")!!.status)
            assertNull(it.response("/unrelated", ""))
            val reading = async(Dispatchers.IO) { cache.read() }
            delay(60)
            assertFalse(reading.isCompleted)
            stall.release.countDown()
            assertArrayEquals(fast, withTimeout(3000) { reading.await() })
            assertArrayEquals(fast.takeLast(19).toByteArray(), it.read(range = "bytes=-19"))
        }
        clean()
    }

    @Test fun fullSettingAndTailMetadataAndTrailingBoxesWaitForTheEntireFile() = runBlocking {
        for ((bytes, full) in listOf(fast to true, slow to false, (fast + box("free", ByteArray(4))) to false)) {
            val stall = Stall(256 * 1024)
            CacheSession(temp.root, movie, CacheLimit.DEFAULT, full) { req, _ ->
                response(req, bytes, stall = stall)
            }.use { cache ->
                val start = async(Dispatchers.IO) { cache.prepare {} }
                stall.reached()
                assertFalse(start.isCompleted)
                stall.release.countDown()
                start.await()
                assertArrayEquals(bytes, cache.read())
            }
            clean()
        }
    }

    @Test fun forwardSeekUsesValidatedRangeOrWaitsForTheOriginalBytes() = runBlocking {
        for (changed in listOf(false, true)) {
            val stall = Stall(256 * 1024)
            val sought = CountDownLatch(1)
            val expected = fast.takeLast(32).toByteArray()
            val first = fast.size - 32
            CacheSession(temp.root, movie, CacheLimit.DEFAULT, false) { req, _ ->
                if (req.header("Range") == null) response(req, fast, stall = stall)
                else {
                    assertEquals("bytes=$first-${fast.lastIndex}", req.header("Range"))
                    assertEquals("\"v1\"", req.header("If-Range"))
                    sought.countDown()
                    val r = if (changed) response(req, ByteArray(32), etag = "\"v2\"") else response(req, expected)
                    r.newBuilder().code(206).header("Content-Range", "bytes $first-${fast.lastIndex}/${fast.size}").build()
                }
            }.use { cache ->
                cache.prepare {}
                stall.reached()
                val seeking = async(Dispatchers.IO) { cache.read(range = "bytes=-32") }
                assertTrue(sought.await(3, TimeUnit.SECONDS))
                if (changed) {
                    delay(50)
                    assertFalse(seeking.isCompleted)
                    stall.release.countDown()
                }
                assertArrayEquals(expected, withTimeout(2000) { seeking.await() })
                stall.release.countDown()
                assertArrayEquals(fast, cache.read())
            }
            clean()
        }
    }

    @Test fun revokeAfterHandoffWakesReadersAndCancelsTheActiveDownload() = runBlocking {
        val stall = Stall(256 * 1024)
        val client = okhttp3.OkHttpClient()
        val active = client.newCall(Request.Builder().url(movie.url).build())
        val cache = CacheSession(temp.root, movie, CacheLimit.DEFAULT, false) { req, observe ->
            observe(active)
            response(req, fast, stall = stall, etag = "W/\"v1\"")
        }
        cache.prepare {}
        stall.reached()
        val reader = cache.response(cache.root, "bytes=-10")!!.body
        val pending = async(Dispatchers.IO) {
            assertThrows(IOException::class.java) { reader.use { it.readBytes() } }
        }
        try {
            delay(50)
            assertFalse(pending.isCompleted)
            cache.close()
            withTimeout(2000) { pending.await() }
            assertTrue(active.isCanceled())
            assertThrows(IOException::class.java) { cache.response(cache.root, "") }
        } finally {
            stall.release.countDown()
        }
        clean()
    }

    @Test fun interruptedWriterFailsTheReaderAndFreesTheBudget() = runBlocking {
        val stall = Stall(256 * 1024)
        CacheSession(temp.root, movie, CacheLimit.DEFAULT, false) { req, _ ->
            response(req, fast, stall = stall, size = fast.size + 1)
        }.use { cache ->
            // Advertise a final mdat matching the larger total, but end the body early.
            fast[ftyp.size + moov.size + 3]++
            cache.prepare {}
            stall.reached()
            val reader = cache.response(cache.root, "")!!.body
            stall.release.countDown()
            assertThrows(IOException::class.java) { reader.use { it.readBytes() } }
        }
        clean()
    }

    @Test fun hlsUsesOneQualityAndPrioritizesSeeksWithoutExposingSourceLinks() = runBlocking {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=20000,RESOLUTION=1920x1080
            high.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=10000,RESOLUTION=1280x720
            mid/index.m3u8
        """.trimIndent()
        val stall = Stall(0)
        val order = mutableListOf<Int>()
        CacheSession(temp.root, hls, CacheLimit.DEFAULT, false, 720) { req, _ ->
            when (val url = req.url.encodedPath) {
                "/playlist.m3u8" -> response(req, master.toByteArray())
                "/mid/index.m3u8" -> response(req, playlist.toByteArray())
                else -> {
                    val index = url.removePrefix("/mid/").removeSuffix(".ts").toInt()
                    order.add(index)
                    response(req, ts.clone().apply { this[10] = index.toByte() }, "video/mp2t",
                        if (index == 2) stall else null, size = -1)
                }
            }
        }.use { cache ->
            cache.prepare {}
            stall.reached()
            val manifest = cache.read().decodeToString()
            assertTrue(manifest.contains("#EXTINF:6,\n0.ts"))
            assertFalse(manifest.contains("token") || manifest.contains("Private") || manifest.contains("https"))
            fun path(index: Int) = cache.root.replace("index.m3u8", "$index.ts")
            assertNull(cache.response(path(5), ""))
            assertNull(cache.response(path(-1), ""))
            assertArrayEquals(ts.clone().apply { this[10] = 0 }, cache.read(path(0)))
            val seek = async(Dispatchers.IO) { cache.read(path(4), "bytes=10-10") }
            delay(80)
            assertFalse(seek.isCompleted)
            stall.release.countDown()
            assertArrayEquals(byteArrayOf(4), seek.await())
            assertArrayEquals(byteArrayOf(3), cache.read(path(3), "bytes=10-10"))
            assertEquals(listOf(0, 1, 2, 4, 3), order)
        }
        clean()
    }

    @Test fun hlsFullDownloadWaitsForAllSegments() = runBlocking {
        val stall = Stall(0)
        CacheSession(temp.root, hls, CacheLimit.DEFAULT, true) { req, _ ->
            if (req.url.encodedPath.endsWith(".m3u8")) response(req, playlist.toByteArray())
            else response(req, ts, "video/mp2t", if (req.url.encodedPath.endsWith("4.ts")) stall else null)
        }.use { cache ->
            val start = async(Dispatchers.IO) { cache.prepare {} }
            stall.reached()
            assertFalse(start.isCompleted)
            stall.release.countDown()
            start.await()
            assertEquals("Download complete", cache.status.value)
            assertArrayEquals(ts, cache.read(cache.root.replace("index.m3u8", "4.ts")))
        }
        clean()
    }

    @Test fun postStartupQuotaFailureStopsHlsAndReleasesTheReservation() = runBlocking {
        val stall = Stall(0)
        CacheSession(temp.root, hls, CacheLimit.DEFAULT, false) { req, _ ->
            when (req.url.pathSegments.last()) {
                "playlist.m3u8" -> response(req, playlist.toByteArray())
                "2.ts" -> {
                    stall.pause()
                    response(req, ts, size = 500_000_000)
                }
                else -> response(req, ts)
            }
        }.use { cache ->
            cache.prepare {}
            stall.reached()
            assertArrayEquals(ts, cache.read(cache.root.replace("index.m3u8", "0.ts")))
            stall.release.countDown()
            assertThrows(IOException::class.java) { cache.read(cache.root.replace("index.m3u8", "2.ts")) }
            assertTrue(cache.status.value.contains("0.5 GB"))
        }
        clean()
    }

    @Test fun rejectsLiveEncryptedExternalAndUnboundedSegmentsBeforeHandoff() {
        for (bad in listOf(playlist.substringBefore("#EXT-X-ENDLIST"),
            playlist.replace("#EXTINF:6,Private", "#EXT-X-KEY:METHOD=AES-128,URI=\"a.key\"\n#EXTINF:6,"),
            playlist.replace("1.ts", "https://192.168.0.1/local"),
            playlist.replace("1.ts", "http://cdn.example.org/1.ts"),
            playlist.replace("1.ts", "#EXT-X-BYTERANGE:188\n1.ts"),
            playlist.replace("1.ts", "#EXT-X-MAP:URI=\"a.mp4\"\n1.ts"))) {
            assertThrows(BadSource::class.java) {
                runBlocking {
                    CacheSession(temp.root, hls, CacheLimit.DEFAULT, false) { req, _ ->
                        require(req.url.encodedPath.endsWith(".m3u8"))
                        response(req, bad.toByteArray())
                    }.prepare {}
                }
            }
        }
        for (bad in listOf("quota","nostore","scrambled","html","short")) {
            assertThrows(BadSource::class.java) {
                runBlocking {
                    CacheSession(temp.root, hls, CacheLimit.DEFAULT, false) { req, _ ->
                        if (req.url.encodedPath.endsWith(".m3u8")) response(req, playlist.toByteArray())
                        else when (bad) {
                            "quota" -> response(req, ts, size = 600_000_000)
                            "nostore" -> response(req, ts).newBuilder().header("Cache-Control", "no-store").build()
                            "scrambled" -> response(req, ts.clone().apply { this[3] = 0xd0.toByte() })
                            "html" -> response(req, "<html>blocked</html>".toByteArray())
                            else -> response(req, ts.copyOf(ts.size - 1))
                        }
                    }.prepare {}
                }
            }
            clean()
        }
    }

    private suspend fun AutomaticCache.poll(path: String): Int = withTimeout(4000) {
        var code = command(path)
        while (code == 202) { delay(10); code = command(path) }
        code
    }

    @Test fun automaticIsLazyAndWaitsForTheSameWriterThroughTheLastByte() = runBlocking {
        val stall = Stall(256 * 1024)
        val calls = AtomicInteger()
        val session = CacheSession(temp.root, movie, CacheLimit.DEFAULT, false) { req, _ ->
            calls.incrementAndGet()
            response(req, fast, stall = stall)
        }
        AutomaticCache(this, session).use { auto ->
            assertEquals(409, auto.command(CACHE_FINISH))
            assertNull(auto.read(session.root, ""))
            assertEquals(0, calls.get())
            assertEquals(200, auto.poll(CACHE_BEGIN))
            stall.reached()
            repeat(5) {
                assertEquals(200, auto.command(CACHE_BEGIN))
                assertEquals(202, auto.command(CACHE_FINISH))
            }
            val prefix = auto.read(session.root, "bytes=0-127")!!
            assertArrayEquals(fast.copyOf(128), prefix.body.use { it.readBytes() })
            stall.release.countDown()
            assertEquals(204, auto.poll(CACHE_FINISH))
            assertEquals(1, calls.get())
            assertArrayEquals(fast, auto.read(session.root, "")!!.body.use { it.readBytes() })
            assertEquals(204, auto.command(CACHE_CANCEL))
            assertEquals(410, auto.command(CACHE_BEGIN))
        }
        clean()
    }

    @Test fun interruptedTransportPermitsOnlyOneFreshCompleteDownload() = runBlocking {
        for (repeatFailure in listOf(false,true)) {
            val calls = AtomicInteger()
            val session = CacheSession(temp.root, movie, CacheLimit.DEFAULT, false) { req, _ ->
                if (calls.incrementAndGet() == 1 || repeatFailure) throw IOException("interrupted")
                response(req, fast)
            }
            AutomaticCache(this,session).use { auto ->
                assertEquals(503,auto.poll(CACHE_BEGIN))
                val expected = if (repeatFailure) 422 else 204
                repeat(3) { assertEquals(expected,auto.poll(CACHE_FINISH)) }
                assertEquals(2,calls.get())
                if (!repeatFailure)
                    assertArrayEquals(fast,auto.read(session.root,"")!!.body.use { it.readBytes() })
            }
            clean()
        }
    }

    @Test fun muxStyleLegacyPermissionAllowsCacheButNoAndNoStoreCannotRetry() = runBlocking {
        for (permission in listOf("YES","NO","no-store")) {
            val calls = AtomicInteger()
            val original = playlist.replace("#EXTM3U", "#EXTM3U\n#EXT-X-ALLOW-CACHE:" +
                if (permission=="NO") "NO" else "YES")
            val session = CacheSession(temp.root,hls,CacheLimit.DEFAULT,false) { req,_ ->
                calls.incrementAndGet()
                if (req.url.encodedPath.endsWith(".m3u8")) {
                    val document = response(req,original.toByteArray(),"audio/mpegurl")
                    if (permission=="no-store") document.newBuilder().header("Cache-Control","no-store").build()
                    else document
                } else response(req,ts,"application/octet-stream")
            }
            AutomaticCache(this,session).use { auto ->
                if (permission == "YES") {
                    assertTrue(auto.poll(CACHE_BEGIN) in listOf(200,204))
                    assertEquals(204,auto.poll(CACHE_FINISH))
                    assertFalse(session.read().decodeToString().contains("ALLOW-CACHE"))
                } else {
                    assertEquals(422,auto.poll(CACHE_BEGIN))
                    assertEquals(422,auto.command(CACHE_FINISH))
                    assertEquals(1,calls.get())
                }
            }
            clean()
        }
    }
}
