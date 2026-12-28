package dev.atvrelay.tv.player

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import dev.atvrelay.protocol.isLan
import dev.atvrelay.protocol.pinnedClient
import dev.atvrelay.protocol.publicClient
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Every manifest, segment, subtitle and byte range goes through the selected policy. */
internal fun mediaClient(relay: Relay?): OkHttpClient {
    if (relay == null) return publicClient().newBuilder().apply {
        // Restart the public client checks inside this interceptor on EVERY redirect.
        interceptors().add(0, Interceptor { chain ->
            var request = chain.request()
            repeat(6) {
                val response = chain.proceed(request)
                if (!response.isRedirect) return@Interceptor response
                response.use {
                    val url = response.header("Location")?.let(request.url::resolve)
                        ?: throw IOException("Invalid media redirect")
                    request = Request.Builder().url(url).apply {
                        for (key in listOf("Range", "Accept-Encoding", "User-Agent")) {
                            request.header(key)?.let { header(key, it) }
                        }
                    }.build()
                }
            }
            throw IOException("Media redirect limit")
        })
    }.build()

    val origin = relay.url.toHttpUrl()
    require(origin.isHttps && isLan(origin.host) && origin.port == 8846)
    require(relay.token.isNotEmpty() && relay.token.all { it.code in 33..126 })
    // A cache seek may need to wait for the phone to finish downloading a segment.
    return pinnedClient(relay.pin).newBuilder().readTimeout(if (relay.cached) 36 else 10, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val u = chain.request().url
            if (!u.isHttps || u.host != origin.host || u.port != origin.port ||
                u.username.isNotEmpty() || u.password.isNotEmpty()) throw IOException("Invalid relay resource")
            chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer ${relay.token}").build())
        }.build()
}

/** The libmpv binding receives a seekable descriptor, never an origin/phone URL.
 * A named file format prevents a playlist disguised as a video from opening a second source.
 */
internal fun container(bytes: ByteArray): String? {
    if (bytes.size < 12) return null
    fun ascii(n: Int, len: Int) = String(bytes, n, len, Charsets.US_ASCII)
    return when {
        ascii(4, 4) in setOf("ftyp", "moov", "mdat", "wide", "free") -> "mov"
        bytes.take(4).map { it.toInt() and 255 } == listOf(0x1A, 0x45, 0xDF, 0xA3) -> "matroska"
        ascii(0, 4) == "RIFF" && ascii(8, 4) == "AVI " -> "avi"
        ascii(0, 4) == "fLaC" -> "flac"
        ascii(0, 4) == "OggS" -> "ogg"
        ascii(0, 3) == "ID3" -> "mp3"
        else -> null
    }
}

internal class SourceAccessException(val status: Int) : IOException()

internal class VideoDescriptor : ProxyFileDescriptorCallback(), Closeable {
    private var client: OkHttpClient? = null
    private var source = ""
    private var offset = 0L
    private var length = 0L
    private var buffer = byteArrayOf()
    private var worker: HandlerThread? = null
    private var descriptor: ParcelFileDescriptor? = null
    @Volatile private var call: Call? = null
    @Volatile private var closed = false

    fun open(context: Context, item: Episode, viaPhone: Boolean): Pair<Int, String> {
        val format: String?
        val file = if (item.local) {
            val local = File(item.path)
            format = local.inputStream().buffered().use { stream ->
                val first = ByteArray(12)
                if (stream.read(first) == 12) container(first) else null
            }
            ParcelFileDescriptor.open(local, ParcelFileDescriptor.MODE_READ_ONLY)
        } else {
            val relay = if (viaPhone) requireNotNull(item.relay) else null
            source = relay?.url ?: item.url
            client = mediaClient(relay)
            fetch(0)
            format = container(buffer)
            val thread = HandlerThread("ATVRelay read").apply { start() }
            worker = thread
            requireNotNull(context.getSystemService(StorageManager::class.java)).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY, this, Handler(thread.looper)
            )
        }
        descriptor = file
        if (format == null) throw IOException("Unsupported container")
        return file.fd to format
    }

    private fun fetch(start: Long) {
        val last = (start + 2 * 1024 * 1024 - 1).coerceAtMost(if (length > 0) length - 1 else Long.MAX_VALUE)
        val request = Request.Builder().url(source).header("Range", "bytes=$start-$last")
            .header("Accept-Encoding", "identity").build()
        val pending = checkNotNull(client).newCall(request)
        call = pending
        if (closed) pending.cancel()
        pending.execute().use { response -> receive(response, start, last) }
    }

    private fun receive(response: Response, start: Long, last: Long) {
        if (response.code != 206) throw SourceAccessException(response.code)
        val range = Regex("""bytes (\d+)-(\d+)/(\d+)""")
            .matchEntire(response.header("Content-Range").orEmpty())?.groupValues ?: throw IOException()
        val end = range[2].toLong()
        val total = range[3].toLong()
        if (range[1].toLong() != start || end !in start..last || end >= total ||
            (length != 0L && length != total)) throw IOException()
        val block = ByteArray((end - start + 1).toInt())
        java.io.DataInputStream(requireNotNull(response.body).byteStream()).readFully(block)
        offset = start
        length = total
        buffer = block
    }

    override fun onGetSize(): Long = length

    override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
        if (offset >= length) return 0
        try {
            if (offset < this.offset || offset >= this.offset + buffer.size) fetch(offset)
            val index = (offset - this.offset).toInt()
            val n = minOf(size, buffer.size - index)
            buffer.copyInto(data, 0, index, index + n)
            return n
        } catch (_: Exception) {
            throw ErrnoException("media read", OsConstants.EIO)
        }
    }

    override fun onRelease() {
        worker?.quitSafely()
    }

    fun cancel() {
        closed = true
        call?.cancel()
    }

    override fun close() {
        cancel()
        runCatching { descriptor?.close() }
        worker?.quitSafely()
    }
}
