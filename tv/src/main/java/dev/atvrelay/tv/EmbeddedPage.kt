package dev.atvrelay.tv

import android.graphics.Rect
import android.os.SystemClock
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import kotlin.math.min
import kotlin.math.roundToInt

/** The renderer is untrusted. Accept only bounded measurements and playback telemetry. */
internal data class PlayerRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object {
        fun read(data: JSONObject?): PlayerRect? {
            if (data == null) return null
            val vw = data.optDouble("vw")
            val vh = data.optDouble("vh")
            if (vw !in 1.0..32768.0 || vh !in 1.0..32768.0) return null
            val x = data.optDouble("x") / vw
            val y = data.optDouble("y") / vh
            val w = data.optDouble("w") / vw
            val h = data.optDouble("h") / vh
            if (w !in .4..1.01 || h !in .19..1.01 || x !in -.01..1.0 || y !in -.01..1.0 ||
                x + w > 1.01 || y + h > 1.01) return null
            return PlayerRect(x.toFloat().coerceAtLeast(0f), y.toFloat().coerceAtLeast(0f),
                (x+w).toFloat().coerceAtMost(1f), (y+h).toFloat().coerceAtMost(1f))
        }
    }
}

internal data class PageMedia(
    val sequence: Int, val playing: Boolean, val waiting: Boolean,
    val position: Long, val duration: Long, val seekable: Boolean,
    val live: Boolean, val ended: Boolean, val rate: Float, val muted: Boolean
) {
    companion object {
        fun read(data: JSONObject?): PageMedia? {
            val m = data?.optJSONObject("media") ?: return null
            val duration = m.optLong("duration", -1)
            val position = m.optLong("position", -1)
            if (duration !in 0..604_800_000L || position !in 0..604_800_000L) return null
            val rate = m.optDouble("rate", 1.0).toFloat().takeIf { it in 0.1f..16f } ?: 1f
            return PageMedia(data.optInt("sequence"), m.optBoolean("playing"), m.optBoolean("waiting"),
                position, duration, m.optBoolean("seekable"), m.optBoolean("live"),
                m.optBoolean("ended") && duration > 0L && position >= duration - 1000, rate, m.optBoolean("muted"))
        }
    }
}

internal enum class PageAction { PLAY, PAUSE, SEEK, LIVE, SPEED, VOLUME, MUTE }

/** Crop the existing WebView, preserving the site's own layout, cookies and live player. */
internal class EmbeddedPage(private val host: SitePlayer, private val web: WebView) {
    private val script = web.context.assets.open("embedded.js").bufferedReader().use { it.readText() }
    private val installed = runCatching {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            WebViewCompat.addDocumentStartJavaScript(web, script, setOf("*"))
        else null
    }.getOrNull()
    private var released = false
    private var deadline = 0L
    private var generation = 0L
    private var pending = false
    private var missing = 0
    private var rect: Rect? = null
    var focused = false
        private set
    var looking = true
        private set
    var media: PageMedia? = null
        private set
    var onSample: (PageMedia?) -> Unit = {}

    fun focus(enable: Boolean) {
        generation++
        pending = false
        missing = 0
        deadline = SystemClock.elapsedRealtime() + 12_000
        looking = enable
        clearCrop()
        host.requestLayout()
    }

    fun navigated() {
        media = null
        focus(looking || focused)
        deadline = SystemClock.elapsedRealtime() + 45_000
    }

    fun loaded() {
        if (looking) deadline = SystemClock.elapsedRealtime() + 12_000
    }

    private fun clearCrop() {
        rect = null
        focused = false
        web.clipBounds = null
        web.scaleX = 1f
        web.scaleY = 1f
        web.translationX = 0f
        web.translationY = 0f
    }

    private fun crop(box: PlayerRect) {
        val r = Rect((box.left * web.width).roundToInt(), (box.top * web.height).roundToInt(),
            (box.right * web.width).roundToInt(), (box.bottom * web.height).roundToInt())
        if (r.width() <= 0 || r.height() <= 0 || r == rect) return
        val scale = min(host.width.toFloat()/r.width(), host.height.toFloat()/r.height())
        web.pivotX = 0f
        web.pivotY = 0f
        web.clipBounds = r
        web.scaleX = scale
        web.scaleY = scale
        web.translationX = host.width/2f - r.exactCenterX()*scale
        web.translationY = host.height/2f - r.exactCenterY()*scale
        rect = r
        if (!focused) host.center()
        focused = true
        looking = false
        missing = 0
    }

    fun sample() {
        if (released || host.width == 0 || web.height == 0) return
        val now = SystemClock.elapsedRealtime()
        if (deadline == 0L) deadline = now + 45_000
        if (looking && now >= deadline) focus(false)
        if (pending) return
        pending = true
        val current = generation
        val bootstrap = if (installed == null) "if (!window.__atvPlayer) { $script; }" else ""
        val action = when {
            looking -> "'focus'"
            focused -> ""
            else -> "'page'"
        }
        web.evaluateJavascript("$bootstrap window.__atvPlayer && window.__atvPlayer($action)") { raw ->
            if (released || generation != current) return@evaluateJavascript
            pending = false
            val data = raw?.takeIf { it.length in 2..1024 }?.let { runCatching { JSONObject(it) }.getOrNull() }
            val box = PlayerRect.read(data)
            if (box != null && (looking || focused)) crop(box)
            else if (focused && !host.customView && ++missing >= 3) focus(false)
            media = if (box != null || !looking && !focused) PageMedia.read(data) else null
            onSample(media)
        }
    }

    fun command(action: PageAction, value: Number = 0) {
        if (released || media == null || !value.toDouble().isFinite()) return
        val call = "window.__atvPlayer && window.__atvPlayer('${action.name.lowercase()}', ${value.toDouble()})"
        web.evaluateJavascript(call, null)
    }

    fun release() {
        released = true
        onSample = {}
        installed?.remove()
    }
}
