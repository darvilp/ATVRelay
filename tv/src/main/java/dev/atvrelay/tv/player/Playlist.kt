package dev.atvrelay.tv.player

import dev.atvrelay.protocol.Event
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest
import java.util.UUID

internal data class Relay(val url: String, val pin: String, val token: String, val subtitle: String = "")

internal data class Episode(
    val id: String,
    val title: String,
    val path: String = "",
    val url: String = "",
    val mime: String = "",
    val subtitle: String = "",
    val relay: Relay? = null,
    val player: String = "auto",
    val route: String = "auto",
    val externalPackage: String = "",
    val audio: String = "",
    val captions: String = "",
    val quality: String = "",
    val position: Long = 0
) {
    val local get() = path.isNotEmpty()
    // The same saved file can be opened from Inbox again with a fresh queue ID.
    val resumeKey: String by lazy {
        val source = when {
            local -> "file:$path"
            persistable(url) -> "url:$url"
            else -> "entry:$id"
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(source.toByteArray())
        "position." + hash.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    }
    val adaptive get() = manifestMime(mime, url.ifEmpty { relay?.url.orEmpty() }) != null
    val needsPhone get() = !local && (route == "phone" || (url.isEmpty() && route == "auto"))
    val canLaunch get() = !adaptive && (local || (url.isNotEmpty() && persistable(url) &&
        route != "phone" && relay == null && subtitle.isBlank()))
    val sidecar get() = subtitle.isNotBlank() || relay?.subtitle?.isNotBlank() == true
    val localRelayOverride get() = relay != null && route == "auto"
    fun publicInfo() = JSONObject().put("id", id).put("title", title).put("needsPhone", needsPhone)
    // Relay grants and temporary URLs only live for the current process.
    fun stored(): JSONObject = publicInfo().put("url", url.takeIf(::persistable).orEmpty())
        .put("path", path).put("mime", mime).put("route", route).put("player", player)
        .put("position", position).put("externalPackage", externalPackage)
        .put("quality", quality).put("audio", audio).put("captions", captions)
        .put("subtitle", subtitle.takeIf(::persistable).orEmpty())

    companion object {
        fun from(item: JSONObject): Episode {
            val id = item.getString("id")
            val url = item.optString("url")
            val title = item.optString("title").take(180).trim().takeUnless {
                it.isBlank() || "://" in it || it.startsWith('/')
            } ?: "Video"
            return Episode(
                id, title, item.optString("path"), url, item.optString("mime"),
                item.optString("subtitle"), item.optJSONObject("relay")?.let {
                    Relay(it.getString("url"), it.getString("pin"), it.getString("token"), it.optString("subtitle"))
                },
                item.optString("player", "auto"), item.optString("route", "auto"),
                item.optString("externalPackage"), item.optString("audio"),
                item.optString("captions"), item.optString("quality"), item.optLong("position").coerceAtLeast(0)
            )
        }

        private fun persistable(url: String): Boolean = runCatching {
            val uri = URI(url)
            uri.scheme == "https" && uri.host != null && uri.rawQuery == null && uri.userInfo == null &&
                uri.rawFragment == null && uri.rawPath.split('/').none {
                    it.length > 90 || "=" in it || it.contains("token", ignoreCase = true)
                }
        }.getOrDefault(false)
    }
}

internal fun manifestMime(mime: String, url: String): String? {
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    return when {
        path.endsWith(".m3u8") || mime.contains("mpegurl", true) -> "application/x-mpegURL"
        path.endsWith(".mpd") || mime.contains("dash+xml", true) -> "application/dash+xml"
        else -> null
    }
}

/** One writer (the TV main thread). Each deliberate insertion has a unique identity. */
internal class Playlist {
    var current: Episode? = null
        private set
    var previous: Episode? = null
        private set
    private val pending = mutableListOf<Episode>()
    val upcoming: List<Episode> get() = pending
    var revision = System.currentTimeMillis()
        private set
    private var removed: Episode? = null
    fun undoId(now: Long) = removed?.id?.takeIf { now <= undoUntil }
    private var undoIndex = 0
    private var undoUntil = 0L

    fun saveProgress(position: Long) {
        current = current?.copy(position = position.coerceAtLeast(0))
    }

    fun update(entry: Episode) {
        require(current?.id == entry.id)
        current = entry
    }

    fun requireTarget(id: String) = requireNotNull(current?.takeIf { it.id == id }) {
        "The video changed. Refresh the remote."
    }

    fun requireRevision(value: Long) {
        require(value == revision) { "The queue changed. Refresh and try again." }
    }

    private fun distinct(entry: Episode): Episode =
        if (entry.id == current?.id || pending.any { it.id == entry.id }) entry.copy(id = UUID.randomUUID().toString())
        else entry

    fun add(entry: Episode, next: Boolean) {
        require(pending.size < 200) { "Queue full. Remove an item first." }
        pending.add(if (next) 0 else pending.size, distinct(entry))
        changed()
    }

    fun start(entry: Episode) {
        previous = current
        current = distinct(entry)
        changed()
    }

    fun advance(natural: Boolean) {
        require(natural || pending.isNotEmpty()) { "Nothing queued" }
        previous = if (natural) current?.copy(position = 0) else current
        current = if (pending.isEmpty()) null else pending.removeAt(0)
        changed()
    }

    fun back() {
        val entry = requireNotNull(previous) { "No previous video" }
        if (current != null) pending.add(0, current!!)
        current = entry
        previous = null
        changed()
    }

    fun edit(action: String, id: String, now: Long) {
        when (action) {
            "clear" -> pending.clear()
            "undo" -> {
                val entry = requireNotNull(removed?.takeIf { it.id == id && now <= undoUntil }) {
                    "Undo expired"
                }
                pending.add(undoIndex, entry)
            }
            else -> {
                val index = pending.indexOfFirst { it.id == id }
                require(index >= 0) { "Item no longer queued" }
                when (action) {
                    "start" -> {
                        start(pending.removeAt(index))
                        return
                    }
                    "remove" -> {
                        removed = pending.removeAt(index)
                        undoIndex = index
                        undoUntil = now + 10_000
                    }
                    "up", "down", "first" -> {
                        val target = when (action) {
                            "up" -> index - 1
                            "down" -> index + 1
                            else -> 0
                        }
                        require(target in pending.indices) { "Cannot move any farther" }
                        pending.add(target, pending.removeAt(index))
                    }
                    else -> throw IllegalArgumentException("Unknown queue action")
                }
            }
        }
        changed(keepUndo = action == "remove")
    }

    private fun changed(keepUndo: Boolean = false) {
        revision++
        if (!keepUndo) removed = null
    }

    fun stored(): JSONObject = JSONObject().put("current", current?.stored())
        .put("upcoming", JSONArray(pending.map { it.stored() }))

    companion object {
        fun restore(value: String): Playlist = runCatching {
            val json = JSONObject(value)
            Playlist().apply {
                current = json.optJSONObject("current")?.let(Episode::from)
                val items = json.optJSONArray("upcoming") ?: JSONArray()
                repeat(items.length().coerceAtMost(200)) { pending.add(Episode.from(items.getJSONObject(it))) }
            }
        }.getOrElse { Playlist() }
    }
}

internal enum class Failure(val event: Event) {
    DECODER(Event.DECODER_FAILED), SOURCE(Event.SOURCE_FAILED), NETWORK(Event.NETWORK_FAILED),
    ACCESS(Event.ACCESS_FAILED), UNSUPPORTED(Event.UNSUPPORTED),
    MANIFEST_INVALID(Event.MANIFEST_INVALID), MANIFEST_REJECTED(Event.MANIFEST_REJECTED)
}
internal enum class Recovery { SWITCH_PLAYER, SWITCH_ROUTE, ASK, RECONNECT, STOP }

internal fun recover(
    entry: Episode, engine: String, viaPhone: Boolean, kind: Failure, switched: Boolean
): Recovery = when {
    kind == Failure.DECODER && engine == "exo" && entry.player == "auto" && !switched && !entry.adaptive && !entry.sidecar ->
        Recovery.SWITCH_PLAYER
    kind == Failure.NETWORK && viaPhone -> Recovery.RECONNECT
    viaPhone || entry.local || entry.relay == null -> Recovery.STOP
    kind !in listOf(Failure.NETWORK, Failure.SOURCE, Failure.MANIFEST_INVALID) -> Recovery.STOP
    entry.route == "ask" -> Recovery.ASK
    entry.route == "auto" -> Recovery.SWITCH_ROUTE
    else -> Recovery.STOP
}
