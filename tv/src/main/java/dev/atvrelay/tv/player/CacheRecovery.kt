package dev.atvrelay.tv.player

import dev.atvrelay.protocol.CACHE_BEGIN
import dev.atvrelay.protocol.CACHE_CANCEL
import dev.atvrelay.protocol.CACHE_FINISH
import dev.atvrelay.protocol.validCachePath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

internal fun Relay.forCache(): Relay {
    require(validCachePath(cachePath))
    return copy(url = url.toHttpUrl().resolve(cachePath)!!.toString(), cached = true)
}

// Each control request is empty and uses the same pinned host and bearer as media reads.
internal class CacheControl(private val relay: Relay) {
    private val client by lazy { mediaClient(relay).newBuilder().callTimeout(8, TimeUnit.SECONDS).build() }

    private suspend fun request(path: String): Int = withContext(Dispatchers.IO) {
        val url = relay.url.toHttpUrl().resolve(path)!!
        val request = Request.Builder().url(url).post(ByteArray(0).toRequestBody()).build()
        try {
            client.newCall(request).execute().use { it.code }
        } catch (_: IOException) {
            0
        }
    }

    suspend fun cancel() { request(CACHE_CANCEL) }

    suspend fun await(full: Boolean): CacheStage =
        withTimeoutOrNull(20 * 60_000L) { pollCache(full, ::request) } ?: CacheStage.FAILED
}

internal suspend fun pollCache(full: Boolean, request: suspend (String) -> Int): CacheStage {
    val path = if (full) CACHE_FINISH else CACHE_BEGIN
    var unavailable = 0
    while (true) {
        when (request(path)) {
            200 -> return if (!full) CacheStage.PROGRESSIVE else CacheStage.FAILED
            204 -> return CacheStage.COMPLETE
            202 -> unavailable = 0
            503 -> return if (!full) CacheStage.WAITING else CacheStage.FAILED
            0 -> if (++unavailable >= 2) return CacheStage.FAILED
            else -> return CacheStage.FAILED
        }
        delay(1200)
    }
}
