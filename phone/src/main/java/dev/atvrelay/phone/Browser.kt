package dev.atvrelay.phone

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.*
import androidx.compose.runtime.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray

private val inspectMedia = """
(function () {
  return Array.from(document.querySelectorAll("video,audio")).slice(0,18).flatMap(v => {
    if (v.mediaKeys) return [];
    const track = v.querySelector('track[kind="subtitles"],track[kind="captions"]');
    const sources = Array.from(v.querySelectorAll('source')).slice(0,5);
    return [v, ...sources].map(node => {
      const src = node === v ? v.currentSrc || v.src : node.src;
      if (!src || !src.startsWith("https://") || src.length > 8192) return null;
      return [src, node.type || "", v.videoHeight || 0,
        Number.isFinite(v.duration) ? Math.floor(v.duration) : 0,
        !v.paused && v.currentSrc === src, track && track.src || ""];
    }).filter(Boolean);
  });
})()
""".trimIndent()

internal data class Favorite(val label: String, val url: String)

@SuppressLint("SetJavaScriptEnabled")
internal class Browser(private val activity: MainActivity, private val model: PhoneModel) {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0
    @Volatile private var page = ""
    private var captured = linkedMapOf<String, Video>()
    var watchPage by mutableStateOf<okhttp3.HttpUrl?>(null)
        private set
    var address by mutableStateOf("")
    var title by mutableStateOf("")
    var visible by mutableStateOf(false)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
    var progress by mutableIntStateOf(100)
    var error by mutableStateOf("")
    var favorites by mutableStateOf(runCatching {
        JSONArray(model.prefs.getString("favorites", "[]")).objects().map { Favorite(it.getString("label"), it.getString("url")) }
    }.getOrDefault(emptyList()))
    var edit by mutableStateOf<Favorite?>(null)
    var rememberPages by mutableStateOf(model.prefs.getBoolean("rememberPages", true))
        private set
    var recent by mutableStateOf(
        if (rememberPages) readHistory(model.prefs.getString("recentPages", "[]").orEmpty()) else emptyList()
    )
        private set
    private val navigation = HistoryNavigation()

    private val web = lazy {
        WebView(activity).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                mediaPlaybackRequiresUserGesture = true
                setSupportMultipleWindows(false)
                builtInZoomControls = true
                displayZoomControls = false
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) { this@Browser.progress = newProgress }
                override fun onReceivedTitle(view: WebView, value: String?) { this@Browser.title = value.orEmpty().take(128) }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    return website(request.url.toString())?.isHttps != true
                }
                override fun onPageStarted(view: WebView, url: String, icon: Bitmap?) {
                    navigation.started()
                    reset(url)
                }
                override fun doUpdateVisitedHistory(view: WebView, url: String, reload: Boolean) {
                    if (url != page) {
                        reset(url)
                        // Single-page sites can change episodes without another page load.
                        if (navigation.loaded) remember(view, url)
                    }
                    history(view)
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (view.url == url) {
                        history(view)
                        navigation.finished(url)
                        if (navigation.loaded) remember(view, url)
                        inspect()
                    }
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame) navigation.failed(request.url.toString())
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, issue: WebResourceError) {
                    if (request.isForMainFrame) {
                        navigation.failed(request.url.toString())
                        error = "Couldn’t load this page. Check the address or try your browser."
                    }
                }
                override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                    val seen = generation
                    val source = page
                    if (req.method != "GET") return null
                    val video = mediaRequest(source, req.url.toString(), req.requestHeaders.orEmpty()) ?: return null
                    handler.post {
                        if (seen == generation && visible) add(video)
                    }
                    return null
                }
            }
            setDownloadListener { url, _, _, mime, _ ->
                val u = website(url)
                if (u?.isHttps == true) {
                    val kind = u.mediaKind(mime)
                    if (kind != null) add(Video(url, this@Browser.title.ifBlank { u.host }, kind, page))
                    else { model.sendText = url; model.file = null; model.tab = Tab.Send }
                }
            }
        }
    }
    val view get() = web.value

    private fun remember(view: WebView, url: String) {
        if (!rememberPages || !visible || url != page || view.url != url) return
        val entry = recentPage(url, view.title.orEmpty()) ?: return
        if (recent.firstOrNull() != entry) saveHistory(recent.visited(entry))
    }
    private fun saveHistory(pages: List<RecentPage>) {
        recent = pages
        model.prefs.edit().putString("recentPages", pages.takeIf { it.isNotEmpty() }?.encodeHistory()).apply()
    }
    fun removeRecent(entry: RecentPage) = saveHistory(recent - entry)
    fun clearRecent() = saveHistory(emptyList())
    fun rememberVisits(enabled: Boolean) {
        rememberPages = enabled
        model.prefs.edit().putBoolean("rememberPages", enabled).apply()
        if (!enabled) clearRecent()
    }

    private fun history(view: WebView) {
        canBack = view.canGoBack()
        canForward = view.canGoForward()
    }
    private fun reset(url: String) {
        generation++
        page = url
        watchPage = dev.atvrelay.protocol.sitePage(url)?.takeIf { it.mediaKind() == null }
        if (url != "about:blank") address = url
        captured.clear()
        model.videos = emptyList()
        error = ""
    }
    private fun add(source: Video) {
        if (captured.size >= 64 && source.url !in captured) return
        val old = captured[source.url]
        val merged = old?.including(source) ?: source
        if (merged == old) return
        captured[source.url] = merged
        model.videos = groupSources(captured.values.toList())
    }

    fun inspect() {
        if (!visible || page.isEmpty()) return
        val seen = generation
        view.evaluateJavascript(inspectMedia) { raw ->
            if (seen != generation || !visible || raw == null || raw.length > 256_000) return@evaluateJavascript
            val rows = runCatching { JSONArray(raw) }.getOrNull() ?: return@evaluateJavascript
            for (i in 0 until rows.length()) {
                val data = rows.optJSONArray(i) ?: continue
                val link = website(data.optString(0))?.takeIf { it.isHttps } ?: continue
                val cc = website(data.optString(5))?.takeIf { it.isHttps }?.toString().orEmpty()
                add(Video(link.toString(), title.ifBlank { link.host },
                    link.mediaKind(data.optString(1)) ?: "Video", page, cc,
                    data.optLong(3), data.optInt(2), data.optBoolean(4), fromTag = true,
                    userAgent = view.settings.userAgentString))
            }
        }
    }

    fun browse(input: String) {
        val url = website(input)?.takeIf { it.isHttps } ?: run {
            model.alert("Enter an HTTPS website address."); return
        }
        model.tab = Tab.Browse
        val kind = url.mediaKind()
        if (kind != null) {
            model.videos = listOf(Video(url.toString(), url.pathSegments.last().ifBlank { url.host }, kind))
            picker()
        } else {
            visible = true
            reset(url.toString())
            view.loadUrl(url.toString())
        }
    }
    fun picker() {
        model.choice = model.videos.firstOrNull()?.let(model::choose)
        model.sheet = Sheet.Videos
    }
    fun home() {
        if (web.isInitialized()) {
            view.stopLoading()
            view.evaluateJavascript("document.querySelectorAll('video,audio').forEach(v=>v.pause())", null)
            view.loadUrl("about:blank")
            view.clearHistory()
        }
        visible = false
        address = ""
        reset("")
    }
    fun back() {
        if (visible && canBack) view.goBack() else home()
    }

    fun external() {
        val url = website(address)?.takeIf { it.isHttps } ?: return
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.toString()))) }
            .onFailure { model.alert("No browser is available.") }
    }
    fun clear() {
        home()
        clearRecent()
        if (web.isInitialized()) {
            view.clearCache(true)
            view.clearFormData()
            view.clearHistory()
        }
        WebStorage.getInstance().deleteAllData()
        WebViewDatabase.getInstance(activity).clearHttpAuthUsernamePassword()
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            model.alert("Website data cleared.")
        }
    }
    fun editSite(fav: Favorite? = null) {
        edit = fav
        model.sheet = Sheet.Favorite
    }
    fun saveFavorite(label: String, url: String) {
        val site = website(url)?.takeIf { it.isHttps && it.mediaKind() == null && it.query == null && it.fragment == null }
            ?: run { model.alert("Use a website address without a query, fragment or video link."); return }
        favorites = favorites.filterNot { it == edit || it.url == site.toString() } +
            Favorite(label.trim().ifBlank { site.host }.take(48), site.toString())
        persist()
    }
    fun deleteFavorite() { favorites = favorites - listOfNotNull(edit).toSet(); persist() }
    private fun persist() {
        model.prefs.edit().putString("favorites", JSONArray(favorites.map {
            json("label" to it.label, "url" to it.url)
        }).toString()).apply()
        model.sheet = null
    }
    fun pause() { if (web.isInitialized()) view.onPause() }
    fun resume() { if (web.isInitialized()) view.onResume() }
    fun destroy() { visible = false; generation++; if (web.isInitialized()) view.destroy() }
}
