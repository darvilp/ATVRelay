package dev.atvrelay.phone

import dev.atvrelay.protocol.CACHE_BEGIN
import dev.atvrelay.protocol.CACHE_CANCEL
import dev.atvrelay.protocol.CACHE_FINISH
import java.io.Closeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A grant is dormant until the paired receiver requests buffering. Polls never start a second writer. */
internal class AutomaticCache(private val scope: CoroutineScope, initial: CacheSession) : Closeable {
    @Volatile var session = initial
        private set
    @Volatile private var ready = false
    private var writer: Job? = null
    private var retried = false
    private var closed = false

    private fun start(current: CacheSession) {
        ready = false
        session = current
        writer = scope.launch {
            try {
                current.prepare {}
                ready = true
            } catch (_: BadSource) {
                // The session retains the safe failure status and releases its reservation.
            }
        }
    }

    @Synchronized fun command(path: String): Int {
        if (path == CACHE_CANCEL) {
            close()
            return 204
        }
        if (path != CACHE_BEGIN && path != CACHE_FINISH) return 404
        if (closed || writer?.isCancelled == true) return 410
        if (writer == null) {
            if (path != CACHE_BEGIN) return 409
            start(session)
        }
        if (session.failed) {
            // An interrupted transport may restart once. Never retry a refused, invalid or over-budget source.
            if (!session.interrupted || retried) return 422
            if (path == CACHE_BEGIN) return 503
            if (writer?.isCompleted != true || !session.cleanedUp) return 202
            retried = true
            start(session.retryInFull())
        }
        return when {
            ready && session.complete -> 204
            ready && path == CACHE_BEGIN -> 200
            else -> 202
        }
    }

    fun read(path: String, range: String) = if (ready) session.response(path, range) else null

    @Synchronized override fun close() {
        closed = true
        writer?.cancel()
        session.close()
    }
}
