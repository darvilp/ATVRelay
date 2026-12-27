package dev.atvrelay.phone

import dev.atvrelay.protocol.sitePage
import java.io.File
import java.io.RandomAccessFile
import java.math.BigDecimal
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Response

private val cacheKinds = setOf("MP4", "M4V")

internal fun canCacheVideo(video: Video): Boolean =
    video.kind in cacheKinds && sitePage(video.url)?.mediaKind() in cacheKinds

// Decimal GB, stored as whole bytes. Keep file and quota math in Long for large videos.
internal class CacheLimit private constructor(val bytes: Long) {
    val gb: String = BigDecimal.valueOf(bytes, 9).stripTrailingZeros().toPlainString()

    companion object {
        val DEFAULT = CacheLimit(500_000_000L)
        private val amount = Regex("""\d{1,9}(?:[.,]\d{1,2})?|[.,]\d{1,2}""")

        fun parse(input: String?): CacheLimit? {
            val value = input?.trim()?.takeIf(amount::matches) ?: return null
            val bytes = value.replace(',', '.').toBigDecimal().movePointRight(9).longValueExact()
            return if (bytes > 0) CacheLimit(bytes) else null
        }
    }
}

// Only complete, explicitly requested files become relay grants. Names never contain a URL or title.
internal object PhoneCache {
    private const val RESERVE = 128L * 1024 * 1024
    private val reservations = mutableMapOf<File, Long>()
    private fun folder(cacheDir: File) = File(cacheDir, "relay-video")

    // Process death leaves no grants. A new Activity in this process may still have live ones.
    @Synchronized fun prepare(cacheDir: File) {
        folder(cacheDir).listFiles()?.forEach { if (it !in reservations) it.delete() }
    }

    @Synchronized private fun reserve(cacheDir: File, bytes: Long, limit: CacheLimit): File {
        val dir = folder(cacheDir)
        if (!dir.isDirectory && !dir.mkdirs()) throw BadSource("Can't create a temporary video file.")
        prepare(cacheDir)
        if (dir.listFiles()?.any { it !in reservations } != false)
            throw BadSource("Can't clear the phone video cache.")
        if (bytes > limit.bytes - reservations.values.sum())
            throw BadSource("This video won't fit in the ${limit.gb} GB cache. Raise the limit in Settings or stop an earlier stream.")
        val pending = reservations.entries.sumOf { (file, size) -> (size - file.length()).coerceAtLeast(0) }
        if (dir.usableSpace < bytes + pending + RESERVE)
            throw BadSource("Free up space on the phone. Keep 128 MiB free after caching.")
        return File.createTempFile("video-", ".mp4", dir).also { reservations[it] = bytes }
    }

    @Synchronized fun discard(file: File) {
        if (reservations.remove(file) != null) file.delete()
    }

    // Called on Dispatchers.IO. Cancel the current socket even when a read is blocked mid-file.
    suspend fun download(
        cacheDir: File,
        limit: CacheLimit,
        progress: (Long, Long) -> Unit,
        fetch: ((Call) -> Unit) -> Response
    ): File = suspendCancellableCoroutine { pending ->
        val active = AtomicReference<Call>()
        pending.invokeOnCancellation { active.get()?.cancel() }
        try {
            val response = fetch { call ->
                call.timeout().timeout(20, TimeUnit.MINUTES)
                active.set(call)
                pending.context.ensureActive()
            }
            val file = store(cacheDir, response, limit) { done, total ->
                pending.context.ensureActive()
                progress(done, total)
            }
            pending.resume(file) { _, unclaimed, _ -> discard(unclaimed) }
        } catch (e: Exception) {
            pending.resumeWithException(when (e) {
                is BadSource, is CancellationException -> e
                else -> BadSource("Couldn't cache this video. Check phone storage and the connection to the site.")
            })
        }
    }

    internal fun store(cacheDir: File, response: Response, limit: CacheLimit, progress: (Long, Long) -> Unit): File {
        val body = response.body ?: unsupported()
        var allocated: File? = null
        try {
            return body.use {
                if (response.code != 200 || response.header("Content-Range") != null)
                    throw BadSource("The site didn't return a complete file (HTTP ${response.code}).")
                if (response.cacheControl.noStore) throw BadSource("This site disallows caching.")
                val mime = response.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
                val encoding = response.header("Content-Encoding") ?: "identity"
                if (mime !in setOf("video/mp4", "video/x-m4v", "application/octet-stream") ||
                    !encoding.equals("identity", true) ||
                    response.request.url.mediaKind() in setOf("HLS", "DASH")) unsupported()
                val total = body.contentLength()
                if (total <= 0) throw BadSource("The site didn't provide a video size.")
                val prefix = body.source().peek()
                if (!prefix.request(16) || prefix.readInt() !in 16..4096 || prefix.readUtf8(4) != "ftyp" ||
                    prefix.readUtf8(4) !in setOf("isom", "iso2", "iso3", "iso4", "iso5", "iso6", "mp41", "mp42", "avc1", "M4V "))
                    unsupported()
                val file = reserve(cacheDir, total, limit)
                allocated = file
                progress(0, total)
                val input = body.byteStream()
                val buffer = ByteArray(65536)
                var done = 0L
                var reported = 0L
                file.outputStream().use { output ->
                    while (done < total) {
                        val count = input.read(buffer)
                        if (count <= 0 || count > total - done) throw BadSource("The video size changed during download.")
                        output.write(buffer, 0, count)
                        done += count
                        if (done - reported >= 1024 * 1024) {
                            if (file.usableSpace < RESERVE) throw BadSource("Phone storage is low. Caching stopped.")
                            if (done < total) progress(done, total)
                            reported = done
                        }
                    }
                    if (input.read() != -1) throw BadSource("The video exceeded its announced size.")
                }
                if (file.length() != total) throw BadSource("The temporary video file is unavailable.")
                verifyMp4(file)
                progress(total, total)
                file
            }
        } catch (failure: Throwable) {
            allocated?.let(::discard)
            throw failure
        }
    }
}

private fun unsupported(): Nothing = throw BadSource("Caching requires a single unencrypted MP4 or M4V video.")

// Check container structure without loading the media into memory. Follow just the fixed MP4
// sample-description path. Skip the payload by size and fail closed on fragments and protected tracks.
private fun verifyMp4(file: File) = RandomAccessFile(file, "r").use { input ->
    val path = listOf("moov", "trak", "mdia", "minf", "stbl", "stsd")
    var remaining = 8192
    var video = false
    var data = false
    fun boxes(level: Int, end: Long) {
        var entries = 0
        if (level == path.size) {
            if (end - input.filePointer < 8 || input.readInt() != 0) unsupported()
            entries = input.readInt().takeIf { it in 1..64 } ?: unsupported()
        }
        while (input.filePointer < end) {
            val start = input.filePointer
            if (end - start < 8 || --remaining < 0) unsupported()
            val length = input.readInt().toLong() and 0xffffffffL
            val type = String(ByteArray(4).also { input.readFully(it) }, Charsets.US_ASCII)
            val size = when (length) {
                0L -> end - start
                1L -> if (end - start >= 16) input.readLong() else unsupported()
                else -> length
            }
            if (size < input.filePointer - start || size > end - start) unsupported()
            when (type) {
                "pssh", "senc", "sinf", "tenc", "moof", "mvex" -> unsupported()
                "mdat" -> if (level == 0 && start + size > input.filePointer) data = true
            }
            if (level == path.size) {
                entries--
                when (type) {
                    "avc1", "avc3", "hvc1", "hev1", "av01", "vp09", "mp4v" -> {
                        // The visual sample header is 78 bytes. Its extension boxes may signal protection.
                        if (start + size - input.filePointer < 78) unsupported()
                        input.skipBytes(78)
                        boxes(level + 1, start + size)
                        video = true
                    }
                    "mp4a", "ac-3", "ec-3", "Opus", "fLaC", "tx3g", "wvtt", "stpp" -> Unit
                    else -> unsupported()
                }
            } else if (level < path.size && type == path[level]) boxes(level + 1, start + size)
            input.seek(start + size)
        }
        if (entries != 0) unsupported()
    }
    boxes(0, input.length())
    if (!video || !data) unsupported()
}
