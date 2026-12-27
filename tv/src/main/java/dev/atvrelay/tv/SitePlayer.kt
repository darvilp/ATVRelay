package dev.atvrelay.tv

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.webkit.*
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.atvrelay.protocol.publicClient
import dev.atvrelay.protocol.sitePage
import kotlinx.coroutines.delay
import okhttp3.HttpUrl

/** A foreground website, never a media source or a bridge into the receiver. */
@Composable
internal fun SiteScreen(page: HttpUrl, tv: Tv) {
    var player by remember { mutableStateOf<SitePlayer?>(null) }
    var error by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(5500); hint = false }
    // A stopped activity can suspend recomposition before AndroidView is disposed.
    DisposableEffect(tv) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player?.release()
        }
        tv.activity.lifecycle.addObserver(observer)
        onDispose { tv.activity.lifecycle.removeObserver(observer) }
    }
    BackHandler { if (player?.exitFullscreen() != true) tv.closeSite() }
    Box(Modifier.fillMaxSize().background(ComposeColor.Black)) {
        if (error.isEmpty()) {
            AndroidView(factory = { context ->
                try {
                    SitePlayer(context, page) { error = it }.also { player = it }
                } catch (_: RuntimeException) {
                    error = "Site player unavailable. Check Android System WebView on this TV."
                    FrameLayout(context)
                }
            }, modifier = Modifier.fillMaxSize(), onRelease = { (it as? SitePlayer)?.release() })
        }
        if (hint || error.isNotEmpty()) {
            val text = if (error.isEmpty()) "${page.host}   ·   Arrows move   ·   OK taps   ·   Back exits"
                else "$error   Press Back to exit."
            Text(text, color = ComposeColor.White, modifier = Modifier
                .align(if (error.isEmpty()) Alignment.TopCenter else Alignment.Center)
                .padding(12.dp).background(ComposeColor(0xe6071a24)).padding(12.dp))
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
internal class SitePlayer(context: Context, private val page: HttpUrl, embed: Boolean = false,
                          private val fail: (String) -> Unit) :
    FrameLayout(context) {
    private val web = WebView(context)
    val embedded = if (embed) EmbeddedPage(this, web) else null
    val customView get() = fullscreen != null
    private var fullscreen: View? = null
    private var callback: WebChromeClient.CustomViewCallback? = null
    private var released = false
    private var pointerX = 0f
    private var pointerY = 0f
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dp = resources.displayMetrics.density
    private var pointerVisible = false
    private val hide = Runnable { pointerVisible = false; invalidate() }

    init {
        setBackgroundColor(Color.BLACK)
        isFocusableInTouchMode = true
        keepScreenOn = true
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowContentAccess = false
            allowFileAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setGeolocationEnabled(false)
            cacheMode = WebSettings.LOAD_NO_CACHE
            setSupportMultipleWindows(true) // New windows are denied by WebChromeClient.
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        web.setDownloadListener { _, _, _, _, _ -> }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                if (fullscreen != null || released) return cb.onCustomViewHidden()
                fullscreen = view
                callback = cb
                addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                web.visibility = INVISIBLE
                center()
            }
            override fun onHideCustomView() { exitFullscreen() }
            override fun onConsoleMessage(consoleMessage: ConsoleMessage) = true
            override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
            override fun onJsAlert(v: WebView, url: String, text: String, result: JsResult) = dismiss(result)
            override fun onJsConfirm(v: WebView, url: String, text: String, result: JsResult) = dismiss(result)
            override fun onJsPrompt(v: WebView, url: String, text: String, value: String?, result: JsPromptResult) =
                dismiss(result)
            private fun dismiss(result: JsResult): Boolean {
                result.cancel()
                return true
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                if (!released) embedded?.navigated()
            }
            override fun onPageFinished(view: WebView, url: String) {
                if (!released) embedded?.loaded()
            }
            private fun allowed(request: WebResourceRequest): HttpUrl? =
                sitePage(request.url.toString())?.takeIf { !request.isForMainFrame || it.host == page.host }

            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest) =
                allowed(request) == null

            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = allowed(request)
                if (url != null && runCatching { publicClient().dns.lookup(url.host) }.isSuccess) return null
                return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), null)
            }
            override fun onReceivedError(v: WebView, request: WebResourceRequest, issue: WebResourceError) {
                if (request.isForMainFrame) fail("This TV couldn’t load the page.")
            }
            override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) fail("Site unavailable on TV (${response.statusCode}).")
            }
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                fail("The site player stopped.")
                return true
            }
        }
        addView(web, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        web.loadUrl(page.toString())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestFocus()
    }

    fun exitFullscreen(): Boolean {
        val view = fullscreen ?: return false
        fullscreen = null
        removeView(view)
        web.visibility = VISIBLE
        val cb = callback
        callback = null
        cb?.onCustomViewHidden()
        center()
        return true
    }

    fun release() {
        if (released) return
        released = true
        exitFullscreen()
        removeCallbacks(hide)
        embedded?.release()
        removeView(web)
        web.destroy()
    }

    internal fun center() {
        pointerX = width / 2f
        pointerY = height / 2f
        point()
    }

    // Set the child height before its first measure. A layout request inside
    // onSizeChanged can be swallowed by the Compose AndroidView host.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (embedded != null && web.parent === this) {
            val height = MeasureSpec.getSize(heightMeasureSpec)
            web.layoutParams.height = if (height > 0 && (embedded.looking || embedded.focused))
                height * 3 / 2 else LayoutParams.MATCH_PARENT
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        center()
    }

    private fun point() {
        pointerVisible = true
        removeCallbacks(hide)
        postDelayed(hide, 2600)
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (pointerVisible) {
            dot.color = Color.BLACK
            canvas.drawCircle(pointerX, pointerY, 7 * dp, dot)
            dot.color = Color.rgb(117, 240, 209)
            canvas.drawCircle(pointerX, pointerY, 5 * dp, dot)
        }
    }

    // Both remotes send the same six keys. Keep all touch events inside this view.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val step = dp * if (event.repeatCount > 4) 32 else 14
        val down = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_MENU -> {
                val page = embedded ?: return super.dispatchKeyEvent(event)
                if (down && event.repeatCount == 0 && !exitFullscreen()) page.focus(!page.focused && !page.looking)
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (down) pointerX -= step
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) pointerX += step
            KeyEvent.KEYCODE_DPAD_UP -> if (down) pointerY -= step
            KeyEvent.KEYCODE_DPAD_DOWN -> if (down) pointerY += step
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (down && event.repeatCount == 0) {
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val tap = MotionEvent.obtain(now, now, action, pointerX, pointerY, 0)
                        try { dispatchTouchEvent(tap) } finally { tap.recycle() }
                    }
                }
            }
            else -> return super.dispatchKeyEvent(event)
        }
        if (down) {
            if (fullscreen == null && embedded?.focused != true && (pointerY < 0 || pointerY >= height))
                web.scrollBy(0, if (pointerY < 0) -height / 4 else height / 4)
            pointerX = pointerX.coerceIn(0f, (width - 1).coerceAtLeast(0).toFloat())
            pointerY = pointerY.coerceIn(0f, (height - 1).coerceAtLeast(0).toFloat())
            point()
        }
        return true
    }
}
