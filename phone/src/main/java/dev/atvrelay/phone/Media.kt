package dev.atvrelay.phone

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.util.Locale

internal fun website(input: String): HttpUrl? {
    val s = input.trim()
    if (s.isEmpty() || s.length > 8192 || s.any { it.isWhitespace() || it.isISOControl() }) return null
    val address = if ("://" in s) s else "https://$s"
    return address.toHttpUrlOrNull()?.takeIf {
        it.username.isEmpty() && it.password.isEmpty() && ('.' in it.host || ':' in it.host)
    }
}

internal fun HttpUrl.sameOrigin(other: HttpUrl) =
    scheme == other.scheme && host == other.host && port == other.port

internal fun HttpUrl.mediaKind(mime: String = ""): String? {
    val ext = pathSegments.lastOrNull().orEmpty().substringAfterLast('.', "").lowercase(Locale.ROOT)
    val type = mime.substringBefore(';').trim().lowercase(Locale.ROOT)
    return when {
        ext in listOf("ts", "m4s", "cmfv", "cmfa", "aac", "vtt", "srt", "key") -> null
        ext == "m3u8" || "mpegurl" in type -> "HLS"
        ext == "mpd" || type == "application/dash+xml" -> "DASH"
        ext in listOf("mp4", "webm", "mkv", "m4v", "mov", "mp3", "flac", "ogg") ->
            ext.uppercase(Locale.ROOT)
        type.startsWith("video/") || type.startsWith("audio/") -> type.substringAfter('/').uppercase(Locale.ROOT)
        else -> null
    }
}

internal fun mediaRequest(page: String, url: String, headers: Map<String, String>): Video? {
    if (!url.startsWith("https://", true) || !page.startsWith("https://", true)) return null
    val media = website(url) ?: return null
    val kind = media.mediaKind() ?: return null
    val top = website(page) ?: return null
    fun header(key: String) = headers.entries.firstOrNull { it.key.equals(key, true) }?.value.orEmpty()
    fun secure(value: String) = value.takeIf { it.startsWith("https://", true) }
        ?.let(::website)?.takeIf { it.isHttps }

    // The WebView can see media requests from an embedded player even when the
    // top document cannot see its video element. Keep the page as the cookie boundary.
    val ref = header("Referer")
    val origin = header("Origin")
    val referring = secure(ref)
    val initiating = secure(origin)?.takeIf { it.encodedPath == "/" && it.query == null && it.fragment == null }
    val firstParty = (ref.isEmpty() || referring?.sameOrigin(top) == true) &&
        (origin.isEmpty() || initiating?.sameOrigin(top) == true)
    // Never retain an embedded document's private path, query or fragment for replay.
    val referrer = when {
        referring == null -> ""
        firstParty && ref == page.substringBefore('#') -> ref
        else -> referring.resolve("/")?.toString().orEmpty()
    }
    val safeOrigin = initiating?.takeIf { referring == null || it.sameOrigin(referring) }
        ?.toString()?.removeSuffix("/").orEmpty()
    return Video(media.toString(), media.pathSegments.last().ifBlank { media.host }.take(100),
        kind, page, userAgent = header("User-Agent").take(500), referrer = referrer,
        origin = safeOrigin, allowPageCookies = firstParty)
}

internal data class Video(
    val url: String,
    val title: String,
    val kind: String,
    val page: String = "",
    val subtitle: String = "",
    val seconds: Long = 0,
    val height: Int = 0,
    val active: Boolean = false,
    val fromTag: Boolean = false,
    val userAgent: String = "",
    val referrer: String = "",
    val origin: String = "",
    val allowPageCookies: Boolean = true
) {
    val host get() = url.toHttpUrlOrNull()?.host.orEmpty()
    val details get() = listOfNotNull(
        kind, height.takeIf { it > 0 }?.let { "${it}p" },
        seconds.takeIf { it > 0 }?.let { duration(it * 1000) }, host
    ).joinToString(" · ")
}

internal fun Video.including(other: Video) = other.copy(
    title = if (fromTag && !other.fromTag) title else other.title,
    fromTag = fromTag || other.fromTag,
    active = other.active || (!other.fromTag && active),
    subtitle = other.subtitle.ifBlank { subtitle },
    height = other.height.takeIf { it > 0 } ?: height,
    seconds = other.seconds.takeIf { it > 0 } ?: seconds,
    // One URL can appear in different frames. Keep its two request hints together.
    referrer = if (other.origin.isBlank() && other.referrer.isBlank()) referrer else other.referrer,
    userAgent = other.userAgent.ifBlank { userAgent },
    origin = if (other.origin.isBlank() && other.referrer.isBlank()) origin else other.origin,
    allowPageCookies = allowPageCookies && other.allowPageCookies
)

// Keep top-level manifests and distinct previews. Never fetch a playlist just to classify it.
internal fun groupSources(candidates: List<Video>): List<Video> {
    val manifests = candidates.filter { it.kind == "HLS" && (it.fromTag ||
        it.url.substringBefore('?').endsWith("master.m3u8", ignoreCase = true)) }
    return candidates.filterNot { item ->
        !item.fromTag && item.kind == "HLS" && manifests.any { master ->
            item.url != master.url && item.host == master.host &&
                item.url.startsWith(master.url.substringBefore('?').substringBeforeLast('/') + "/") &&
                Regex("""(\d{3,4}p|audio|variant|chunklist|[_/-]subtitles?)""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(item.url.substringBefore('?'))
        }
    }.sortedWith(compareByDescending<Video> { it.active }.thenByDescending { it.fromTag })
}

internal fun duration(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}

internal fun sizeLabel(bytes: Long): String = when {
    bytes < 0 -> "Unknown size"
    bytes < 1024 -> "$bytes bytes"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)
}

internal fun byteRange(header: String?, length: Long): LongRange? {
    if (length <= 0) return null
    if (header == null) return 0L until length
    val match = Regex("""bytes=(\d*)-(\d*)""").matchEntire(header.trim()) ?: return null
    val (left, right) = match.destructured
    if (left.isEmpty()) {
        val count = right.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return (length - count).coerceAtLeast(0) until length
    }
    val start = left.toLongOrNull()?.takeIf { it < length } ?: return null
    val end = if (right.isEmpty()) length - 1 else right.toLongOrNull() ?: return null
    if (end < start) return null
    return start..minOf(end, length - 1)
}

internal class BadSource(message: String) : IOException(message)

// Only the manifest names resources. A TV cannot supply an origin or path.
internal fun rewritePlaylist(text: String, base: HttpUrl, register: (HttpUrl, Boolean) -> String): String {
    // Some otherwise valid UTF-8 playlists include a byte order mark.
    val playlistText = text.removePrefix("\uFEFF").trimStart()
    if (playlistText.lineSequence().first().trimEnd() != "#EXTM3U")
        throw BadSource("This isn't an HLS playlist.")
    var variant = false
    val uri = Regex("""(?<![\w-])URI="([^"]+)"""")
    fun child(raw: String, playlist: Boolean): String {
        if ("{$" in raw) throw BadSource("Playlist variables are unsupported.")
        val url = base.resolve(raw)?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
            ?: throw BadSource("Unsupported playlist resource.")
        return register(url, playlist || url.mediaKind() == "HLS")
    }
    return playlistText.lineSequence().joinToString("\n") { line ->
        val value = line.trim()
        when {
            value.isEmpty() -> line
            value.startsWith("#EXT-X-KEY:") && value.substringAfter(':') == "METHOD=NONE" -> line
            value.startsWith("#EXT-X-KEY:") || value.startsWith("#EXT-X-SESSION-KEY:") ->
                throw BadSource("Encrypted playlists cannot be relayed.")
            value.startsWith("#EXT-X-STREAM-INF:") -> { variant = true; line }
            value.startsWith("#") && "URI=" in value -> {
                val playlist = listOf("MEDIA:", "I-FRAME-STREAM-INF:", "RENDITION-REPORT:")
                    .any { value.startsWith("#EXT-X-$it") }
                if (!uri.containsMatchIn(value)) throw BadSource("Unsupported playlist link.")
                uri.replace(value) { match -> "URI=\"${child(match.groupValues[1], playlist)}\"" }
            }
            value.startsWith("#") -> line
            else -> child(value, variant).also { variant = false }
        }
    }
}
