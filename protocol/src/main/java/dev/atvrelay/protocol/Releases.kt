package dev.atvrelay.protocol

import org.json.JSONArray
import org.json.JSONObject

internal const val REPOSITORY = "darvilp/ATVRelay"
internal enum class Channel(val label: String) {
    STABLE("Stable"), DEVELOPMENT("Development");

    val url: String get() = "https://api.github.com/repos/$REPOSITORY/releases" +
        if (this == STABLE) "/latest" else "?per_page=30"

    companion object {
        fun selected(saved: String?, installed: String?): Channel =
            entries.firstOrNull { it.name == saved }
                ?: if (installed?.endsWith("-dev") == true) DEVELOPMENT else STABLE
    }
}

internal data class Update(
    val version: String, val code: Long, val notes: String, val url: String,
    val size: Long, val digest: String, val preview: Boolean
)

private val tagPattern = Regex("""v[0-9]+\.[0-9]+\.[0-9]+(-dev)?""")
private val codeMarker = Regex("""(?m)^<!-- atvrelay-version-code: ([1-9][0-9]{0,9}) -->\r?$""")

// GitHub orders releases by time. Use Android's monotonic version code even
// when an old tag was published later or a user switched back to Stable.
internal fun selectUpdate(releases: JSONArray, channel: Channel, tv: Boolean, installed: Long): Update? {
    val candidates = (0 until releases.length()).mapNotNull { index ->
        val r = releases.getJSONObject(index)
        if (r.getBoolean("draft")) return@mapNotNull null
        val preview = r.getBoolean("prerelease")
        if (preview && channel == Channel.STABLE) return@mapNotNull null
        val tag = r.getString("tag_name")
        if (!tagPattern.matches(tag) || preview != tag.endsWith("-dev")) return@mapNotNull null
        // The first two private test tags predate the updater metadata.
        if (tag == "v0.1.0-dev" || tag == "v0.1.1-dev") return@mapNotNull null
        val code = codeMarker.findAll(r.getString("body")).single().groupValues[1].toLong()
        require(code in 1..2_100_000_000L)
        code to r
    }
    val (code, release) = candidates.maxByOrNull { it.first } ?: return null
    if (code <= installed) return null
    val assets = release.getJSONArray("assets")
    val name = if (tv) "ATVRelay-TV.apk" else "ATVRelay-Phone.apk"
    val asset = (0 until assets.length()).map { assets.getJSONObject(it) }.single { it.getString("name") == name }
    val tag = release.getString("tag_name")
    val url = "https://github.com/$REPOSITORY/releases/download/$tag/$name"
    require(asset.getString("browser_download_url") == url && asset.getString("state") == "uploaded")
    val digest = asset.getString("digest")
    require(digest.matches(Regex("sha256:[0-9a-f]{64}")))
    val size = asset.getLong("size")
    require(size in 1..300_000_000L)
    return Update(tag.drop(1), code, codeMarker.replace(release.getString("body"), "").trim().take(300),
        url, size, digest, release.getBoolean("prerelease"))
}
