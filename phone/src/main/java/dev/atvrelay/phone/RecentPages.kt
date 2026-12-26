package dev.atvrelay.phone

import org.json.JSONArray

internal const val HISTORY_LIMIT = 20
internal data class RecentPage(val title: String, val url: String)

// WebView can report a main-frame HTTP error before onPageStarted. Match it to
// the finished address, then allow a successful retry of the same page.
internal class HistoryNavigation {
    private var failedAddress: String? = null
    var loaded = false
        private set

    fun started() { loaded = false }
    fun failed(address: String) {
        loaded = false
        failedAddress = address.substringBefore('#')
    }
    fun finished(address: String) {
        loaded = failedAddress != address.substringBefore('#')
        failedAddress = null
    }
}

// Preserve common episode IDs, but don't persist arbitrary queries, fragments or media links.
private val pageParameter = Regex("""(?:id|v|ep|episode|season|page)=[A-Za-z0-9_-]{1,64}""", RegexOption.IGNORE_CASE)
private val downloadSuffix = Regex("""\.(?:apk|zip|ts|m4s|aac|vtt|srt|key)$""", RegexOption.IGNORE_CASE)

internal fun recentPage(address: String, title: String): RecentPage? {
    if (!address.startsWith("https://", true) || address.length > 2048) return null
    val url = website(address) ?: return null
    if (url.mediaKind() != null || downloadSuffix.containsMatchIn(url.pathSegments.last())) return null
    if (url.encodedQuery?.split('&')?.any { !pageParameter.matches(it) } == true) return null
    val link = url.newBuilder().fragment(null).build().toString()
    val name = title.trim().takeUnless { "://" in it }.orEmpty().take(120)
        .ifBlank { url.pathSegments.lastOrNull { it.isNotBlank() } ?: url.host }
    return RecentPage(name, link)
}

internal fun List<RecentPage>.visited(page: RecentPage) =
    listOf(page) + filterNot { it.url == page.url }.take(HISTORY_LIMIT - 1)

internal fun List<RecentPage>.encodeHistory() =
    JSONArray(map { json("title" to it.title, "url" to it.url) }).toString()

internal fun readHistory(value: String): List<RecentPage> = runCatching {
    JSONArray(value).objects().mapNotNull { recentPage(it.optString("url"), it.optString("title")) }
        .distinctBy { it.url }.take(HISTORY_LIMIT)
}.getOrDefault(emptyList())
