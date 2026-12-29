package dev.atvrelay.phone

import dev.atvrelay.protocol.RelayResponse
import dev.atvrelay.protocol.safeGet
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response

internal data class CacheProgress(val done: Long, val total: Long, val label: String)

internal typealias CacheFetch = (Request, (Call) -> Unit) -> Response

// Owned by the sending coroutine until startup, then by one revocable relay grant.
// The writer always runs on IO, even when a slow origin stalls after playback starts.
internal class CacheSession(
    private val dir: File,
    private val video: Video,
    private val limit: CacheLimit,
    private val waitForComplete: Boolean,
    private val quality: Int? = null,
    private val base: String = "/media/${UUID.randomUUID()}/",
    private val fetch: CacheFetch = ::safeGet
) : Closeable {
    private val hls = video.kind == "HLS"
    fun retryInFull() = CacheSession(dir, video, limit, true, quality, base, fetch)
    @Volatile var interrupted = false
        private set
    val root = base + if (hls) "index.m3u8" else "video.mp4"
    val status = MutableStateFlow("Preparing video…")
    private val ready = CompletableDeferred<Unit>()
    private val gate = Object()
    @Volatile private var closed = false
    @Volatile private var failure: BadSource? = null
    @Volatile private var call: Call? = null
    @Volatile private var finished = false
    val cleanedUp get() = finished && failed
    @Volatile private var downloaded = false
    val complete get() = downloaded && !failed
    val failed get() = failure != null || closed
    private var file: File? = null
    private var notifyProgress: ((CacheProgress) -> Unit)? = null
    private var available = 0L
    private var length = 0L
    private var seekRequest: Request? = null
    private var playlist: CachedPlaylist? = null
    private val segments = mutableMapOf<Int, LongRange>()
    private val priority = linkedSetOf<Int>()
    private val seeks = mutableSetOf<Call>()

    suspend fun prepare(progress: (CacheProgress) -> Unit) {
        val owner = currentCoroutineContext()
        notifyProgress = {
            owner.ensureActive()
            progress(it)
            if (!owner.isActive) call?.cancel()
            owner.ensureActive()
        }
        // The job must outlive the send action, but a cancelled send cannot leak a download.
        val writer = CoroutineScope(Dispatchers.IO).launch {
            try {
                if (hls) downloadPlaylist() else downloadMovie()
                downloaded = true
                status.value = "Download complete"
                publish()
            } catch (e: Exception) {
                interrupted = !closed && e is IOException && e !is BadSource
                val problem = e as? BadSource ?: BadSource("Couldn't cache this video. Check phone storage and the connection to the site.")
                failure = problem
                status.value = problem.message.orEmpty()
                ready.completeExceptionally(problem)
            } finally {
                notifyProgress = null
                call = null
                synchronized(gate) {
                    gate.notifyAll()
                    if (closed || failure != null) file?.let(PhoneCache::discard)
                    if (failure != null) seeks.forEach { it.cancel() }
                    finished = true
                }
            }
        }
        try {
            ready.await()
            failure?.let { throw it }
        } catch (e: Throwable) {
            close()
            withContext(NonCancellable) { writer.join() }
            throw e
        }
    }

    override fun close() {
        synchronized(gate) {
            closed = true
            seeks.forEach { it.cancel() }
            gate.notifyAll()
            if (finished) file?.let(PhoneCache::discard)
        }
        call?.cancel()
    }

    private fun checkActive() {
        if (closed) throw IOException("Phone cache closed")
        failure?.let { throw it }
    }

    private fun get(url: HttpUrl): Response {
        checkActive()
        val request = relayRequest(video, url).header("Accept-Encoding", "identity").build()
        return fetch(request) {
            call = it
            it.timeout().timeout(20, TimeUnit.MINUTES)
            if (closed) it.cancel()
            checkActive()
        }
    }

    private fun report(done: Long, total: Long, label: String) {
        checkActive()
        status.value = label
        notifyProgress?.invoke(CacheProgress(done, total, label))
    }

    private fun publish() {
        checkActive()
        notifyProgress = null // Do not retain the phone screen after handoff.
        ready.complete(Unit)
    }

    private fun downloadMovie() {
        val response = get(video.url.toHttpUrl())
        // Never splice bytes from distinct revisions or forward validators across origins.
        val etag = response.header("ETag")
        if (!waitForComplete && etag != null && etag.matches(Regex("\"[^\"]+\"")) &&
            response.request.url == video.url.toHttpUrl() && !response.header("Accept-Ranges").equals("none", true)) {
            seekRequest = response.request.newBuilder().header("If-Range", etag).build()
        }
        var probeAt = 64L * 1024
        var startAt: Long? = null
        val saved = PhoneCache.store(dir, response, limit, { done, total ->
            if (done == 0L) length = total
            val action = if (waitForComplete || startAt == total) "Downloading in full" else "Caching on phone"
            report(done, total, "$action · ${(100.0 * done / total).toInt()}%")
        }) { growing, done, total ->
            checkActive()
            if (!waitForComplete) {
                if (startAt == null && done >= probeAt) {
                    startAt = mp4Start(growing, total)
                    probeAt = done * 2
                }
                synchronized(gate) {
                    available = done
                    gate.notifyAll()
                }
                if (!ready.isCompleted && done < total && done >= (startAt ?: total)) {
                    file = growing
                    publish()
                }
            }
        }
        if (file == null) file = saved
        synchronized(gate) {
            available = length
            gate.notifyAll()
        }
    }

    fun response(path: String, range: String): RelayResponse? {
        checkActive()
        if (path == root) {
            val manifest = playlist?.document
            if (manifest != null) return rangedResponse(manifest.size.toLong(), "application/vnd.apple.mpegurl", range) {
                manifest.inputStream(it.first.toInt(), (it.last - it.first + 1).toInt())
            }
            return rangedResponse(length, "video/mp4", range) { movieReader(it) }
        }
        val count = playlist?.parts?.size ?: return null
        if (!path.startsWith(base) || !path.endsWith(".ts")) return null
        val index = path.removePrefix(base).removeSuffix(".ts").toIntOrNull() ?: return null
        if (index !in 0 until count || path != "$base$index.ts") return null
        val location = synchronized(gate) {
            if (index !in segments) priority.add(index)
            awaitBytes { index in segments }
            segments.getValue(index)
        }
        return rangedResponse(location.last - location.first + 1, "video/mp2t", range) {
            file!!.inputStream().apply { channel.position(location.first + it.first) }
        }
    }

    // Wait for the writer, not for filesystem EOF. Release waiters on failure or revocation.
    private fun awaitBytes(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(32)
        while (!condition()) {
            checkActive()
            val left = deadline - System.nanoTime()
            if (finished || left <= 0) throw IOException("Cache data unavailable")
            TimeUnit.NANOSECONDS.timedWait(gate, left)
        }
        checkActive()
    }

    private fun movieReader(part: LongRange) = object : InputStream() {
        val input = file!!.inputStream()
        var position = part.first
        var attemptedSeek = false
        @Volatile var stopped = false
        @Volatile var seekCall: Call? = null
        var ahead: Response? = null

        override fun read(): Int {
            val b = ByteArray(1)
            return if (read(b, 0, 1) == 1) b[0].toInt() and 255 else -1
        }

        override fun read(bytes: ByteArray, off: Int, len: Int): Int {
            checkActive()
            if (stopped) throw IOException("Reader closed")
            if (len == 0) return 0
            if (position > part.last) return -1
            // Only an actual forward seek needs a second request. A normal GET follows
            // the writer, and a HEAD never reads or opens an upstream range.
            if (!attemptedSeek) {
                attemptedSeek = true
                if (synchronized(gate) { position > available }) {
                    ahead = seekRequest?.let { request ->
                        openSeek(request, part) {
                            synchronized(gate) {
                                seekCall?.let(seeks::remove)
                                seekCall = it
                                if (closed || stopped || failure != null) it.cancel() else seeks.add(it)
                            }
                        }
                    }
                }
            }
            ahead?.let { response ->
                if (synchronized(gate) { position >= available }) {
                    val n = try { response.body!!.byteStream().read(bytes, off, len) } catch (_: IOException) { -1 }
                    if (n > 0) {
                        checkActive()
                        position += n
                        return n
                    }
                }
                response.close()
                ahead = null
            }
            val count = synchronized(gate) {
                awaitBytes { stopped || available > position }
                if (stopped) throw IOException("Reader closed")
                minOf(available - position, len.toLong()).toInt()
            }
            input.channel.position(position)
            val n = input.read(bytes, off, count)
            if (n <= 0) throw IOException("Temporary video file disappeared")
            position += n
            return n
        }

        override fun close() {
            stopped = true
            synchronized(gate) {
                seekCall?.let(seeks::remove)
                gate.notifyAll()
            }
            seekCall?.cancel()
            ahead?.close()
            input.close()
        }
    }

    private fun openSeek(request: Request, part: LongRange, onCall: (Call) -> Unit): Response? {
        val span = "${part.first}-${part.last}"
        val r = try { fetch(request.newBuilder().header("Range", "bytes=$span").build(), onCall) }
            catch (_: IOException) { return null }
        if (r.code == 206 && r.request.url == request.url && !r.cacheControl.noStore &&
            r.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase() in mp4Types &&
            r.header("Content-Encoding", "identity").equals("identity", true) &&
            r.header("Content-Range") == "bytes $span/$length" && r.header("ETag") == request.header("If-Range") &&
            r.body?.contentLength() == part.last - part.first + 1) return r
        r.body?.close()
        return null // Validator changed or Range ignored. Stay with the original download.
    }

    private fun downloadPlaylist() {
        val media = cachePlaylist(quality, ::get, video.url.toHttpUrl())
        playlist = media
        val saved = PhoneCache.reserve(dir, 0, limit)
        file = saved
        val pending = media.parts.indices.toMutableSet()
        val total = pending.size.toLong()
        var buffered = 0.0
        var offset = 0L
        val buffer = ByteArray(64 * 1024)
        report(0, total, "Buffering HLS · 0 of $total segments")
        saved.outputStream().buffered().use { output ->
            while (pending.isNotEmpty()) {
                // A seek gets the next slot. Store out-of-order segments by logical index.
                val index = synchronized(gate) {
                    priority.firstOrNull()?.also { priority.remove(it) } ?: pending.first()
                }
                val part = media.parts[index]
                val start = offset
                get(part.url).use { response ->
                    val body = response.cacheBody()
                    val expected = body.contentLength()
                    if (expected > 0) {
                        if (expected > limit.bytes - offset) throw BadSource("HLS video exceeds the ${limit.gb} GB cache.")
                        PhoneCache.grow(saved, offset + expected, limit)
                    }
                    val input = body.byteStream()
                    while (true) {
                        checkActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        checkPackets(buffer, count, offset - start)
                        if (expected < 0) PhoneCache.grow(saved, offset + count, limit)
                        else if (offset - start + count > expected) throw BadSource("HLS segment size changed.")
                        output.write(buffer, 0, count)
                        offset += count
                    }
                    val size = offset - start
                    if (size < 188 || size % 188 != 0L || expected >= 0 && size != expected)
                        throw BadSource("Incomplete HLS segment.")
                }
                output.flush()
                synchronized(gate) {
                    segments[index] = start until offset
                    priority.remove(index)
                    gate.notifyAll()
                }
                pending.remove(index)
                buffered += part.seconds
                val done = total - pending.size
                report(done, total, "Caching on phone · $done of $total segments")
                if (!waitForComplete && !ready.isCompleted && buffered >= 12 && pending.isNotEmpty()) publish()
            }
        }
    }
}
