package dev.atvrelay.phone

import dev.atvrelay.protocol.sitePage
import okhttp3.HttpUrl
import okhttp3.Response

internal data class HlsPart(val url: HttpUrl, val seconds: Double)
internal data class CachedPlaylist(val document: ByteArray, val parts: List<HlsPart>)

private fun unsupportedPlaylist(): Nothing =
    throw BadSource("Caching needs an unencrypted, finite HLS playlist with self-contained MPEG-TS segments. Try Through phone.")

// Only copy understood timing tags. Never send arbitrary attributes, upstream URLs,
// query strings or titles to the receiver, even if they appear inside a comment.
internal fun cachePlaylist(maxHeight: Int?, load: (HttpUrl) -> Response, source: HttpUrl): CachedPlaylist {
    fun read(url: HttpUrl): Pair<HttpUrl, List<String>> = load(url).use { r ->
        val body = r.cacheBody()
        if (body.source().request(2_097_153)) throw BadSource("Playlist is too large.")
        val lines = body.string().removePrefix("\uFEFF").lineSequence().map(String::trim)
            .filter { it.isNotEmpty() && (!it.startsWith("#") || it.startsWith("#EXT")) }.toList()
        if (lines.firstOrNull() != "#EXTM3U") unsupportedPlaylist()
        r.request.url to lines.drop(1)
    }
    fun link(base: HttpUrl, value: String): HttpUrl {
        if (value.startsWith("#") || "{$" in value || '\\' in value) unsupportedPlaylist()
        return base.resolve(value)?.let { sitePage(it.toString()) } ?: unsupportedPlaylist()
    }

    var (base, lines) = read(source)
    if (lines.any { it.startsWith("#EXT-X-STREAM-INF:") }) {
        data class Variant(val url: HttpUrl, val height: Int?, val bandwidth: Long)
        val variants = mutableListOf<Variant>()
        val input = lines.iterator()
        while (input.hasNext()) {
            val line = input.next()
            if (line == "#EXT-X-ALLOW-CACHE:YES" || line == "#EXT-X-INDEPENDENT-SEGMENTS" || line.startsWith("#EXT-X-VERSION:")) continue
            if (!line.startsWith("#EXT-X-STREAM-INF:") || !input.hasNext() ||
                Regex("""(?:^|,)\s*(AUDIO|VIDEO|SUBTITLES)=""").containsMatchIn(line.substringAfter(':'))) unsupportedPlaylist()
            val attrs = line.substringAfter(':')
            val height = Regex("""(?:^|,)\s*RESOLUTION=\d+x(\d+)""").find(attrs)?.groupValues?.get(1)?.toIntOrNull()
            val rate = Regex("""(?:^|,)\s*BANDWIDTH=(\d+)""").find(attrs)?.groupValues?.get(1)?.toLongOrNull()
                ?: unsupportedPlaylist()
            variants += Variant(link(base, input.next()), height, rate)
        }
        val selected = variants.filter { maxHeight == null || it.height != null && it.height <= maxHeight }
            .maxByOrNull { it.bandwidth } ?: throw BadSource("No HLS variant matches the selected maximum quality.")
        val media = read(selected.url)
        base = media.first
        lines = media.second
    }
    if (lines.lastOrNull() != "#EXT-X-ENDLIST") unsupportedPlaylist()
    val parts = mutableListOf<HlsPart>()
    val text = StringBuilder("#EXTM3U\n")
    var pending: String? = null
    var target = false
    val timing = Regex("""#EXT-X-(?:VERSION|TARGETDURATION|MEDIA-SEQUENCE|DISCONTINUITY-SEQUENCE):\d{1,15}""")
    for (line in lines) {
        when {
            line.startsWith("#EXTINF:") -> {
                if (pending != null) unsupportedPlaylist()
                pending = line.substringAfter(':').substringBefore(',').trim()
                if (!pending.matches(Regex("""\d{1,6}(?:\.\d{1,12})?""")) || pending.toDouble() <= 0) unsupportedPlaylist()
            }
            line == "#EXT-X-KEY:METHOD=NONE" || line == "#EXT-X-ALLOW-CACHE:YES" -> Unit
            line == "#EXT-X-ALLOW-CACHE:NO" -> throw BadSource("This site disallows caching.")
            line == "#EXT-X-INDEPENDENT-SEGMENTS" || line == "#EXT-X-DISCONTINUITY" ||
                line == "#EXT-X-PLAYLIST-TYPE:VOD" || line == "#EXT-X-ENDLIST" || timing.matches(line) -> {
                if (line.startsWith("#EXT-X-TARGETDURATION:")) target = true
                text.appendLine(line)
            }
            line.startsWith("#") -> unsupportedPlaylist()
            else -> {
                val duration = pending ?: unsupportedPlaylist()
                if (parts.size >= 8192) throw BadSource("Too many HLS segments.")
                text.appendLine("#EXTINF:$duration,").appendLine("${parts.size}.ts")
                parts += HlsPart(link(base, line), duration.toDouble())
                pending = null
            }
        }
    }
    if (parts.isEmpty() || pending != null || !target) unsupportedPlaylist()
    return CachedPlaylist(text.toString().toByteArray(), parts)
}

internal fun Response.cacheBody(): okhttp3.ResponseBody {
    if (cacheControl.noStore) throw BadSource("This site disallows caching.")
    if (code != 200 || header("Content-Range") != null || sitePage(request.url.toString()) == null ||
        !header("Content-Encoding", "identity").equals("identity", true) ||
        header("Content-Type").orEmpty().contains("html", true)) unsupportedPlaylist()
    return body ?: unsupportedPlaylist()
}

// Require whole unscrambled 188-byte packets. Never publish HTML, keys, or partial segments.
internal fun checkPackets(bytes: ByteArray, count: Int, offset: Long) {
    for (index in listOf(0, 3)) {
        var pos = ((index + 188 - offset % 188) % 188).toInt()
        while (pos < count) {
            val value = bytes[pos].toInt() and 255
            if (if (index == 0) value != 0x47 else value and 0xc0 != 0 || value and 0x30 == 0)
                unsupportedPlaylist()
            pos += 188
        }
    }
}
