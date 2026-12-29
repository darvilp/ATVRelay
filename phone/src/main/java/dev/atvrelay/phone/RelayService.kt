package dev.atvrelay.phone

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.os.SystemClock
import android.webkit.CookieManager
import dev.atvrelay.protocol.*
import java.io.ByteArrayInputStream
import java.io.FileInputStream
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.xml.sax.SAXException
import org.json.JSONObject

internal data class ChosenFile(val uri: Uri, val name: String, val length: Long, val mime: String) {
    val isApk get() = name.endsWith(".apk", true) ||
        (mime == "application/vnd.android.package-archive" && name.substringAfterLast('.').lowercase() !in setOf("xapk","apks","aab"))
    val playable get() = !isApk && (mime.startsWith("video/") || mime.startsWith("audio/") ||
        name.substringAfterLast('.').lowercase() in setOf("mp4", "webm", "mkv", "mov", "m4v", "mp3"))
}

internal data class RelayTicket(val token: String, val json: JSONObject)
private data class Child(val url: HttpUrl, val playlist: Boolean, val dash: Boolean = false)
private class Grant(val file: ChosenFile?, val web: Video?, val peer: Peer, @Volatile var allowed: Boolean,
                    val cached: CacheSession?, val automatic: AutomaticCache?) {
    val token = UUID.randomUUID().toString()
    val start = SystemClock.elapsedRealtime()
    @Volatile var itemId = ""
    @Volatile var lastRead = start
    var embeddedSince = 0L
    val streams = ConcurrentHashMap.newKeySet<InputStream>()
    val readers = AtomicInteger()
    val children = ConcurrentHashMap<String, Child>()
    val paths = LinkedHashMap<Child, String>()
    val templates = ConcurrentHashMap<String, DashPattern>()
    val root = when {
        cached != null -> cached.root
        web == null -> newPath(file?.name.orEmpty())
        else -> register(web.url.toHttpUrl(), web.kind == "HLS", web.kind == "DASH")
    }

    fun close() {
        streams.forEach { runCatching { it.close() } }
        cached?.close()
        automatic?.close()
    }

    fun dashPath(pattern: DashPattern): String {
        if (pattern.fields.isEmpty()) return register(pattern.resolve(emptyList()), false)
        if (templates.size >= 1024) throw BadSource("Too many DASH patterns.")
        val id = UUID.randomUUID().toString()
        templates[id] = pattern
        return "/dash/" + id + "/" + pattern.fields.joinToString("/")
    }

    fun child(path: String): Child? {
        if (!path.startsWith("/dash/")) return children[path]
        if (path.length > 155) return null
        val parts = path.substring(6).split("/")
        val pattern = templates[parts.first()] ?: return null
        return Child(pattern.resolve(parts.drop(1)), false)
    }

    private fun newPath(name: String): String {
        val ext = name.substringAfterLast('.', "").takeIf { it.matches(Regex("[a-zA-Z0-9]{1,8}")) }
        return "/media/" + UUID.randomUUID() + (ext?.let { ".$it" } ?: "")
    }

    @Synchronized fun register(url: HttpUrl, playlist: Boolean, dash: Boolean = false): String {
        val child = Child(url, playlist, dash)
        paths[child]?.let { return it }
        if (paths.size >= 8192) {
            val oldest = paths.entries.firstOrNull { !it.key.playlist } ?: throw BadSource("Playlist limit reached.")
            paths.remove(oldest.key)
            children.remove(oldest.value)
        }
        val path = newPath(if (playlist) "index.m3u8" else if (dash) "index.mpd" else url.pathSegments.last())
        children[path] = child
        paths[child] = path
        return path
    }
}

private const val PORT = 8846
private const val STOP = "dev.atvrelay.phone.STOP_RELAY"

class RelayService : Service() {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val grants = ConcurrentHashMap<String, Grant>()
    @Volatile private var server: RelayServer? = null
    @Volatile private var host = ""
    @Volatile private var marked = SystemClock.elapsedRealtime()
    @Volatile private var lastStart = 0
    @Volatile private var disposed = false
    private val startLock = Any()

    companion object {
        @Volatile private var active: RelayService? = null
        private val preparing = ConcurrentHashMap.newKeySet<Job>()
        internal fun inUse() = active?.grants?.isNotEmpty() == true
        internal fun owns(id: String) = id.isNotBlank() && active?.grants?.values?.any { it.itemId == id } == true
        internal fun cacheStatus(id: String) =
            active?.grants?.values?.firstOrNull { id.isNotBlank() && it.itemId == id }?.let { it.cached?.status ?: it.automatic?.session?.status }
        internal fun approve(id: String) {
            active?.grants?.values?.firstOrNull { it.itemId == id && id.isNotBlank() }?.allowed = true
        }
        internal fun revoke(token: String) { active?.remove(token) }
        internal fun revokePeer(pin: String) {
            active?.let { service -> service.grants.values.filter { it.peer.pin == pin }.forEach { service.remove(it.token) } }
        }
        internal fun bind(ticket: RelayTicket, id: String) {
            active?.grants?.get(ticket.token)?.itemId = id
        }
        internal fun stopAll(context: Context) {
            preparing.forEach { it.cancel() }
            context.stopService(Intent(context, RelayService::class.java))
        }
        internal suspend fun open(context: Context, peer: Peer, file: ChosenFile?, source: Video?, ask: Boolean,
                                  cacheLimit: CacheLimit, waitForComplete: Boolean, quality: Int?, autoCache: Boolean,
                                  cacheProgress: ((CacheProgress) -> Unit)?): RelayTicket {
            check((source == null) != (file == null))
            var cached: CacheSession? = null
            var ticket: RelayTicket? = null
            val job = currentCoroutineContext().job
            if (cacheProgress != null) preparing.add(job)
            try {
                return withContext(Dispatchers.IO) {
                    // Only the initial buffer (or explicit full download) belongs to the send.
                    // The foreground service owns the rest for as long as the grant is valid.
                    if (cacheProgress != null) {
                        val video = source?.takeIf { !ask && canCacheVideo(it) }
                            ?: throw BadSource("Choose an HTTPS MP4, M4V or HLS video to cache.")
                        cached = CacheSession(context.cacheDir, video, cacheLimit, waitForComplete, quality)
                        cached!!.prepare(cacheProgress)
                        ensureActive()
                    }
                    context.startForegroundService(Intent(context, RelayService::class.java))
                    val service = withTimeout(5000) {
                        var instance = active
                        while (instance == null || instance.disposed) {
                            delay(40)
                            instance = active
                        }
                        instance
                    }
                    val fallback = if (autoCache && !ask && cached == null && source != null && canCacheVideo(source))
                        CacheSession(context.cacheDir, source, cacheLimit, false, quality) else null
                    service.openGrant(peer, file, source, ask, cached, fallback).also { ticket = it }
                }
            } catch (failure: Throwable) {
                // Cancellation can also win the dispatch back to the UI after grant creation.
                val opened = ticket
                if (opened != null) revoke(opened.token) else cached?.close()
                throw failure
            } finally {
                if (cacheProgress != null) preparing.remove(job)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            preparing.forEach { it.cancel() }
            stopSelf()
            return START_NOT_STICKY
        }
        marked = SystemClock.elapsedRealtime()
        lastStart = startId
        return START_NOT_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        val channel = "relay"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "TV streaming", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(this, 0,
            Intent(this, RelayService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("ATVRelay · Phone streaming ready")
            .setContentText("Keep this phone connected for TV playback.")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop sharing", stop).build())
            .build()
        startForeground(84, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        active = this
        scope.launch {
            var failures = 0
            while (isActive) {
                delay(4500)
                val now = SystemClock.elapsedRealtime()
                if (grants.isEmpty()) {
                    // An incoming start can race the idle check before onStartCommand runs.
                    synchronized(startLock) {
                        val id = lastStart
                        if (grants.isEmpty() && now - marked > 6000 && id > 0 && stopSelfResult(id)) {
                            disposed = true
                            return@launch
                        }
                    }
                    continue
                }
                if (lanIp(this@RelayService) != host) { stopSelf(); return@launch }
                // A queue edit, device revocation or stopped session retires the capability.
                for ((peer, owned) in grants.values.groupBy { it.peer }) {
                    val state = runCatching { peer.request("state") }
                    val activeIds = state.getOrNull()?.let { s ->
                        s.rows("queue").map { it.optString("id") }.toSet() + s.optString("current")
                    }
                    if (activeIds != null) failures = 0 else failures++
                    for (g in owned) {
                        val current = state.getOrNull()
                        // Leave a short window for the source phone's player picker.
                        // A site running independently on TV doesn't need a long-lived relay.
                        if (current != null) {
                            if (current.optString("current") != g.itemId || current.optString("player") != "embedded")
                                g.embeddedSince = 0L
                            else if (g.embeddedSince == 0L) g.embeddedSince = now
                        }
                        val expired = if (g.itemId.isEmpty()) now - g.start > 120000
                            else activeIds != null && (g.itemId !in activeIds ||
                                (g.itemId == state.getOrNull()?.optString("current") &&
                                    !state.getOrThrow().optBoolean("busy") && !state.getOrThrow().optBoolean("needsPhone")))
                        if (expired || g.embeddedSince > 0L && now - g.embeddedSince >= 120_000 ||
                            state.exceptionOrNull() is Revoked || failures >= 6 ||
                            now - g.lastRead > 6 * 3600_000L) remove(g.token)
                    }
                }
            }
        }
    }

    private fun remove(token: String) {
        val item = grants.remove(token) ?: return
        // A removed grant is no longer visible to onDestroy. Its cleanup must survive scope.cancel().
        CoroutineScope(Dispatchers.IO).launch { item.close() }
    }

    private fun openGrant(peer: Peer, file: ChosenFile?, video: Video?, ask: Boolean,
                          cached: CacheSession?, fallback: CacheSession?): RelayTicket {
        val ip = lanIp(this)
        if (ip.isEmpty()) throw BadSource("Connect the phone to the TV network.")
        if (file != null) {
            val seekable = contentResolver.openFileDescriptor(file.uri, "r")?.use { it.statSize > 0 } == true
            if (!seekable) throw BadSource("This file can't seek. Choose Copy to TV instead.")
        }
        val sidecar = video?.subtitle?.takeIf { it.isNotBlank() }?.let {
            val url = website(it)?.takeIf { u -> u.isHttps } ?: throw BadSource("Use a public HTTPS subtitle link.")
            url
        }
        synchronized(startLock) {
            check(!disposed)
            if (grants.size >= 32) throw BadSource("Too many queued phone videos.")
            if (server == null) {
                host = ip
                server = RelayServer(this, host, PORT, ::handle).apply { start() }
            }
            check(host == ip)
            val grant = Grant(file, video, peer, !ask, cached, fallback?.let { AutomaticCache(scope, it) })
            record(if (file != null || cached != null) Event.PHONE_FILE else Event.PHONE_WEB)
            grants[grant.token] = grant
            return RelayTicket(grant.token, json(
                "cached" to (cached != null),
                "cachePath" to fallback?.root,
                "subtitle" to sidecar?.let { "https://$host:$PORT${grant.register(it, false)}" },
                "pin" to server!!.pin, "token" to grant.token, "url" to "https://$host:$PORT${grant.root}"
            ))
        }
    }

    override fun onDestroy() {
        if (active === this) active = null
        disposed = true
        scope.cancel()
        Thread {
            synchronized(startLock) {
                grants.keys.forEach { grants.remove(it)?.close() }
                server?.stop()
            }
        }.start()
        super.onDestroy()
    }

    private fun handle(req: RelayRequest): RelayResponse {
        if (!req.authorization.startsWith("Bearer ")) return empty(403)
        val g = grants[req.authorization.removePrefix("Bearer ")] ?: return empty(403)
        if (!g.allowed || disposed) return empty(403)
        if (req.method == "POST" && req.path in cacheCommands) {
            val auto = g.automatic ?: return empty(403)
            g.lastRead = SystemClock.elapsedRealtime()
            return empty(auto.command(req.path))
        }
        if (req.method != "GET" && req.method != "HEAD") return empty(405)
        if (g.readers.incrementAndGet() > 8) { g.readers.decrementAndGet(); return empty(429) }
        var opened = false
        try {
            val result = when {
                g.cached != null && g.child(req.path) == null ->
                    g.cached.response(req.path, req.range) ?: return empty(404)
                g.automatic != null && g.child(req.path) == null ->
                    g.automatic.read(req.path, req.range) ?: return empty(404)
                g.file != null && req.path == g.root -> readFile(g.file, req.range)
                g.web != null -> readWeb(g, g.child(req.path) ?: return empty(404), req.range)
                else -> return empty(404)
            }
            g.lastRead = SystemClock.elapsedRealtime()
            val stream = object : java.io.FilterInputStream(result.body) {
                override fun close() {
                    if (g.streams.remove(this)) {
                        g.readers.decrementAndGet()
                        super.close()
                    }
                }
            }
            g.streams.add(stream)
            opened = true
            if (disposed || g.token !in grants.keys) { stream.close(); return empty(403) }
            return RelayResponse(result.status, result.mime, result.length, stream, result.headers)
        } catch (_: Exception) {
            record(Event.RELAY_READ_FAILED)
            return empty(502)
        } finally {
            if (!opened) g.readers.decrementAndGet()
        }
    }

    private fun readFile(file: ChosenFile, range: String): RelayResponse {
        val descriptor = contentResolver.openFileDescriptor(file.uri, "r") ?: return empty(410)
        return relayFileResponse(android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor),
            descriptor.statSize, file.mime, range)
    }

    private fun readWeb(g: Grant, child: Child, range: String): RelayResponse {
        val url = child.url
        val video = g.web!!
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return empty(403)
        val builder = relayRequest(video, url)
        // Let OkHttp decompress manifests before the size check. Preserve byte offsets for media.
        if (!child.playlist && !child.dash) {
            builder.header("Accept-Encoding", "identity")
            if (range.isNotEmpty()) {
                if (!range.matches(Regex("bytes=[0-9]{0,19}-[0-9]{0,19}"))) return empty(416)
                builder.header("Range", range)
            }
        }
        return relayWebResponse(safeGet(builder.build()), child.playlist, child.dash,
            { u, playlist -> "https://$host:$PORT${g.register(u, playlist)}" },
            { pattern -> "https://$host:$PORT${g.dashPath(pattern)}" })
    }
}

internal fun relayRequest(video: Video, url: HttpUrl): Request.Builder {
    val builder = Request.Builder().url(url)
    if (video.page.isNotBlank() && url.sameOrigin(video.url.toHttpUrl())) {
        if (video.userAgent.isNotBlank()) builder.header("User-Agent", video.userAgent)
        if (video.origin.isNotBlank()) builder.header("Origin", video.origin)
        if (video.referrer.isNotBlank()) builder.header("Referer", video.referrer)
        if (video.allowPageCookies && url.sameOrigin(video.page.toHttpUrl())) {
            CookieManager.getInstance().getCookie(url.toString())?.takeIf { it.isNotEmpty() }
                ?.let { builder.header("Cookie", it) }
        }
    }
    return builder
}

internal fun relayFileResponse(stream: FileInputStream, length: Long, mime: String, range: String): RelayResponse {
    return try {
        rangedResponse(length, mime, range) { stream.apply { channel.position(it.first) } }
            .also { if (it.status == 416) stream.close() }
    } catch (e: Throwable) {
        stream.close()
        throw e
    }
}

// Ranges always refer to the complete resource, never the current length of a growing file.
internal fun rangedResponse(
    length: Long, mime: String, range: String, open: (LongRange) -> InputStream
): RelayResponse {
    val part = byteRange(range.ifBlank { null }, length)
        ?: return empty(416, mapOf("Content-Range" to "bytes */$length"))
    val headers = mutableMapOf("Accept-Ranges" to "bytes")
    if (range.isNotEmpty()) headers["Content-Range"] = "bytes ${part.first}-${part.last}/$length"
    val count = part.last - part.first + 1
    return RelayResponse(if (range.isEmpty()) 200 else 206, mime, count,
        object : java.io.FilterInputStream(open(part)) {
            var remaining = count
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                if (remaining == 0L) return -1
                return super.read(b, off, minOf(len.toLong(), remaining).toInt()).also { if (it > 0) remaining -= it }
            }
            override fun read(): Int {
                if (remaining == 0L) return -1
                return super.read().also { if (it >= 0) remaining-- }
            }
        }, headers)
}

private fun empty(status: Int, headers: Map<String, String> = emptyMap()) =
    RelayResponse(status, "text/plain", 0, ByteArrayInputStream(ByteArray(0)), headers)

// A rejected playlist is a source error. Let read failures propagate as transport errors.
internal fun relayWebResponse(
    response: Response, playlist: Boolean, dash: Boolean,
    register: (HttpUrl, Boolean) -> String, dashPath: (DashPattern) -> String
): RelayResponse {
    val type = response.header("Content-Type").orEmpty().substringBefore(';').trim()
    val fields = listOf("Accept-Ranges", "Content-Range").mapNotNull { key ->
        response.header(key)?.let { key to it }
    }.toMap()
    val body = response.body
    if (!response.isSuccessful) {
        if (response.code in listOf(401, 403, 410)) record(Event.RELAY_ACCESS_DENIED)
        body?.close()
        return empty(response.code, fields)
    }
    if (body == null || type.equals("text/html", true) || type.equals("application/xhtml+xml", true)) {
        if (body != null) record(Event.RELAY_HTML)
        body?.close()
        return empty(415)
    }
    val mpd = dash || type.contains("dash+xml", true)
    if (!playlist && !mpd && !type.contains("mpegurl", true)) {
        return RelayResponse(response.code, type.ifBlank { "application/octet-stream" },
            body.contentLength(), body.byteStream(), fields)
    }
    return try {
        val text = body.use {
            val src = it.source()
            if (src.request(2_097_153L)) throw BadSource("Playlist is too large.")
            src.readUtf8()
        }
        val base = response.request.url
        val document = if (mpd) rewriteDash(text, base, dashPath) else rewritePlaylist(text, base, register)
        val bytes = document.toByteArray()
        val mime = if (mpd) "application/dash+xml" else "application/vnd.apple.mpegurl"
        RelayResponse(200, mime, bytes.size.toLong(), bytes.inputStream())
    } catch (error: Exception) {
        if (error !is BadSource && error !is SAXException) throw error
        record(Event.MANIFEST_REJECTED)
        empty(422)
    }
}
