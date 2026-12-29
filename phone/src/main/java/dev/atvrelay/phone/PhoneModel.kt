package dev.atvrelay.phone

import dev.atvrelay.protocol.DpadKey
import dev.atvrelay.protocol.Event
import dev.atvrelay.protocol.record
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.atvrelay.protocol.canUseLan
import dev.atvrelay.protocol.recordFailure
import dev.atvrelay.protocol.isLan
import dev.atvrelay.protocol.probePin
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import javax.net.ssl.SSLException

internal enum class Tab { Browse, Send, Remote, Queue }
internal enum class Sheet { Devices, Settings, Videos, Tracks, Options, Methods, Favorite }
internal val routes = linkedMapOf("auto" to "Automatic", "ask" to "Ask before relay", "direct" to "Direct only", "phone" to "Through phone only")
internal val players = linkedMapOf("auto" to "Automatic", "exo" to "ExoPlayer", "mpv" to "mpv", "external" to "External player")
internal data class Choice(val video: Video, val player: String, val route: String,
    val subtitle: String = video.subtitle, val quality: String = "", val audio: String = "", val captions: String = "",
    val waitForComplete: Boolean? = null)

internal fun Choice.availablePlayers() = when {
    route == "cache" && video.kind == "HLS" -> players - "external" - "mpv"
    route in setOf("cache", "phone") -> players - "external"
    else -> players
}

internal fun Choice.switchRoute(next: String): Choice {
    val updated = copy(route = next)
    return if (next == "embedded" || player != "ask" && player !in updated.availablePlayers())
        updated.copy(player = "auto") else updated
}

// WebView can supply the actual request after the user has opened Videos.
// Keep their playback choices but use the current request for that page and URL.
internal fun Choice.refreshed(sources: List<Video>): Choice? =
    sources.firstOrNull { it.url == video.url && it.page == video.page }?.let { copy(video = it) }

internal fun Choice.offerCache(supported: Boolean, enabled: Boolean) =
    supported && enabled && route == "auto" && player == "auto" && canCacheVideo(video)

internal fun Choice.watchPage() = dev.atvrelay.protocol.sitePage(video.page)?.takeIf {
    it.mediaKind() == null && (video.page != video.url || video.kind == "Page")
}

internal fun Choice.pageForTv(supported: Boolean, automatic: Boolean) = watchPage()?.takeIf {
    supported && (route == "embedded" || automatic && route == "auto" && player == "auto")
}

internal data class Submission(val peer: Peer, val body: JSONObject, val upload: ChosenFile?,
    val ticket: RelayTicket?, var id: String = "")
internal fun failure(e: Throwable): String = when (e) {
    is ApiError, is BadSource, is Revoked -> e.message.orEmpty()
    is SSLException -> "TV identity changed. Check the TV and pair again."
    is SecurityException -> "Access denied. Check permissions or select the file again."
    else -> "Can't reach the TV. Open ATVRelay on the TV and check the connection."
}

internal class PhoneModel(private val app: Application) : AndroidViewModel(app) {
    val prefs = app.getSharedPreferences("phone", Context.MODE_PRIVATE)
    private val storage = PairStore(app)
    var tab by mutableStateOf(Tab.Browse)
    var sheet by mutableStateOf<Sheet?>(null)
    var notice by mutableStateOf("")
    var messageId by mutableLongStateOf(0L)
    var peer by mutableStateOf<Peer?>(null)
    var remembered by mutableStateOf(emptyList<Peer>())
    val nearby = mutableStateMapOf<String, String>()
    var pairCode by mutableStateOf("")
    var pairing by mutableStateOf(false)
    var state by mutableStateOf(JSONObject())
    var connected by mutableStateOf(false)
    var foreground by mutableStateOf(false)
    var lanAvailable by mutableStateOf(app.canUseLan())
        private set
    var problem by mutableStateOf("")
    var lastIssue by mutableStateOf<ConnectionIssue?>(null)
    var diagnosticHost by mutableStateOf<String?>(null)
    fun diagnostics(input: String = "") {
        diagnosticHost = if (input.isBlank()) lastIssue?.host ?: peer?.host.orEmpty() else tvAddress(input).orEmpty()
    }

    // Keep the network at the time of failure even if a later poll reconnects.
    // Only the explicit check opens additional sockets.
    private fun captureIssue(host: String, outcome: Outcome) {
        lastIssue = ConnectionIssue(host, outcome, networkState(app, host, host in nearby))
    }
    var sendText by mutableStateOf("")
    var file by mutableStateOf<ChosenFile?>(null)
    var uploading by mutableStateOf(false)
    var transferred by mutableLongStateOf(0)
    var receipt by mutableStateOf<JSONObject?>(null)
    var retry by mutableStateOf<Submission?>(null)
    var automaticCache by mutableStateOf(prefs.getBoolean("automaticCache", true))
    var automaticPage by mutableStateOf(prefs.getBoolean("automaticPage", true))
    var cacheLimit by mutableStateOf(CacheLimit.parse(prefs.getString("videoCacheGB", null)) ?: CacheLimit.DEFAULT)
        private set

    fun saveCacheLimit(limit: CacheLimit) {
        cacheLimit = limit
        prefs.edit().putString("videoCacheGB", limit.gb).apply()
    }

    var waitForComplete by mutableStateOf(prefs.getBoolean("waitForComplete", false))
        private set

    fun saveWaitForComplete(value: Boolean) {
        waitForComplete = value
        prefs.edit().putBoolean("waitForComplete", value).apply()
    }

    var cacheSize by mutableLongStateOf(0L)
    var preparingCache by mutableStateOf(false)
    var defaultRoute by mutableStateOf(prefs.getString("route", "auto") ?: "auto")
    var undo by mutableStateOf("")
    var progressLabel by mutableStateOf("")
    var pauseAfterCast by mutableStateOf("")
    var videos by mutableStateOf(emptyList<Video>())
    var choice by mutableStateOf<Choice?>(null)
    val busy get() = state.optBoolean("busy")
    val current get() = state.optString("current")
    val queue get() = state.rows("queue")
    val able get() = connected && !uploading
    private var pairJob: Job? = null
    private var refresh: Job? = null
    private var relocating: Job? = null
    private var transfer: Job? = null
    private var trackReceipt: Job? = null
    private var picker: Job? = null
    private var activeSubmission: Submission? = null
    @Volatile private var inFlight: Call? = null
    private val serial = Mutex()
    private val disk = Mutex()
    private var discovery: Discovery? = null
    private var stateVersion = 0L

    init {
        viewModelScope.launch(Dispatchers.IO) { runCatching { PhoneCache.prepare(app.cacheDir) } }
        viewModelScope.launch {
            val saved = runCatching { withContext(Dispatchers.IO) { storage.read() } }
            saved.onFailure { alert("Could not restore saved TVs. Pair again.") }
            if (peer == null) {
                remembered = saved.getOrDefault(emptyList())
                remembered.firstOrNull()?.let { select(it, false) }
            }
        }
    }

    fun alert(s: String) { notice = s; messageId++ }
    fun visible(active: Boolean) {
        foreground = active
        if (!active && preparingCache) cancel()
        if (active) {
            lanAvailable = app.canUseLan()
            if (!lanAvailable) {
                record(Event.PERMISSION_DENIED)
                connected = false
                nearby.clear()
            }
        }
        if (active && lanAvailable) {
            if (discovery == null) {
                nearby.clear()
                discovery = Discovery(app, lost = { name ->
                    nearby.entries.removeAll { it.value == name }
                }) { ip, name ->
                    val newlyFound = nearby.put(ip, name) == null
                    if (newlyFound && !connected && problem.isNotEmpty()) {
                        if (peer?.host == ip) poll() else checkNearby()
                    }
                }.also { it.start() }
            }
            poll()
        } else {
            discovery?.stop()
            discovery = null
            relocating?.cancel()
            refresh?.cancel()
        }
    }

    // A discovery can precede restoration from storage or the first failed poll.
    // Check the cached addresses on failure too, without blocking the saved address.
    private fun checkNearby() {
        val saved = peer ?: return
        if (!foreground || !lanAvailable || connected || relocating?.isActive == true) return
        val addresses = nearby.keys.filter { it != saved.host }
        if (addresses.isEmpty()) return
        relocating = viewModelScope.launch {
            val moved = saved.rediscover(addresses) { ip ->
                withContext(Dispatchers.IO) { runCatching { probePin(ip, 8845) }.getOrNull() }
            } ?: return@launch
            if (peer == saved && !connected && moved.host in nearby) select(moved)
        }
    }

    private fun persist() {
        val list = remembered
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { disk.withLock { storage.save(list) } } }
                .onFailure { record(Event.SAVE_FAILED); alert("Pairing could not be saved on this phone.") }
        }
    }

    fun select(target: Peer?, save: Boolean = true) {
        if (target == peer && target != null) { poll(); return }
        if (target?.pin != peer?.pin) {
            if (uploading) { alert("Finish or cancel this transfer before switching TVs."); return }
            peer?.let { RelayService.revokePeer(it.pin) }
            trackReceipt?.cancel()
            retry = null
            receipt = null
            undo = ""
        }
        relocating?.cancel()
        problem = if (target != null && target.pin == peer?.pin && problem.isNotEmpty()) {
            "Reconnecting to ${target.host}:8845…"
        } else ""
        peer = target
        connected = false
        state = JSONObject()
        if (target != null && save) {
            remembered = listOf(target) + remembered.filterNot { it.pin == target.pin }
            persist()
        }
        poll()
    }

    private fun receive(target: Peer, data: JSONObject) {
        if (target != peer) return
        if (!connected) {
            relocating?.cancel()
            if (problem.isNotEmpty()) record(Event.RECONNECTED)
        }
        stateVersion++
        state = data
        connected = true
        problem = ""
        val name = data.optString("name")
        if (name.isNotBlank() && name != target.name) {
            remembered = remembered.map { if (it.pin == target.pin) it.copy(name = name) else it }
            if (remembered.firstOrNull { it.pin == target.pin }?.name == name && prefs.getString("lastName", "") != name) {
                prefs.edit().putString("lastName", name).apply()
                persist()
            }
        }
    }

    private fun poll() {
        refresh?.cancel()
        val target = peer ?: return
        if (!foreground || !app.canUseLan()) return
        refresh = viewModelScope.launch {
            var failures = 0
            while (isActive && target == peer) {
                val readAt = stateVersion
                try {
                    val result = withContext(Dispatchers.IO) { target.request("state") }
                    if (readAt == stateVersion) receive(target, result)
                    failures = 0
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (readAt == stateVersion && target == peer) {
                        if (connected) record(Event.CONNECTION_LOST)
                        if (failures == 0) {
                            recordFailure(e)
                            if (e !is Revoked && e !is ApiError) captureIssue(target.host, networkError(e))
                        }
                        connected = false
                        problem = if (e is java.net.ConnectException || e is java.net.NoRouteToHostException ||
                            e is java.net.SocketTimeoutException) {
                            "Can't reach ${target.host}:8845. Retrying automatically. Open Connection diagnostics to test both TV ports."
                        } else failure(e)
                        if (e is Revoked) {
                            if (uploading) cancel()
                            forget(target, false)
                            alert(failure(e))
                            break
                        }
                        if (failures++ % 5 == 0) checkNearby()
                    }
                }
                delay(if (!connected) 3500L else if (busy || sheet == Sheet.Devices) 950L else 2200L)
            }
        }
    }

    fun forget(target: Peer, notifyTV: Boolean = true) {
        if (uploading && notifyTV) return
        if (notifyTV) viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { target.request("access", json("command" to "forget")) } }
                .onFailure { alert("Removed on this phone. Use Devices on the TV to revoke access there.") }
        }
        if (lastIssue?.host == target.host) lastIssue = null
        remembered = remembered.filterNot { it.pin == target.pin }
        persist()
        if (peer?.pin == target.pin) select(null, false)
    }

    fun stopPairing() { pairJob?.cancel(); pairing = false; pairCode = "" }

    fun connect(input: String, qr: Boolean = false) {
        if (uploading || pairing) return
        val uri = Uri.parse(input.trim().let { if ("://" in it) it else "https://$it" })
        val ip = uri.host.orEmpty()
        val pin = if (qr && uri.isHierarchical) uri.getQueryParameter("pin") else null
        if (!isLan(ip) || uri.port !in listOf(-1, 8844, 8845) || (qr &&
                (uri.scheme != "atvrelay" || pin?.length != 51 || !pin.startsWith("sha256/")))) {
            alert(if (qr) "Use Pair phone in TV Devices, not the guest QR." else "Enter the local IPv4 address shown on the TV.")
            return
        }
        lanAvailable = app.canUseLan()
        if (!lanAvailable) {
            record(Event.PERMISSION_DENIED)
            captureIssue(ip, Outcome.BLOCKED)
            alert("Allow Nearby devices in Android settings to connect to the TV.")
            return
        }
        record(if (qr) Event.PAIR_QR else Event.PAIR_PROBE)
        pairing = true
        pairCode = ""
        pairJob = viewModelScope.launch {
            try {
                val key = pin ?: pairingRequest { probePin(ip, 8845) }
                val saved = remembered.firstOrNull { it.pin == key }
                if (saved != null) {
                    record(Event.PAIR_RESTORED)
                    select(saved.copy(host = ip))
                    sheet = null
                    return@launch
                }
                if (pin == null && remembered.any { it.host == ip && it.pin != key })
                    throw BadSource("New identity at this address. Scan Pair phone on the TV to verify it.")
                val candidate = Peer(ip, key, "TV")
                val request = json("name" to Build.MODEL.take(42), "operationId" to operation())
                record(Event.PAIR_REQUEST)
                var result = pairingRequest { candidate.request("pair", request) }
                val expected = dev.atvrelay.protocol.pairCode(key, request.getString("operationId"))
                if (result.optString("code") != expected) throw BadSource("The TV identity did not match. Scan Pair phone again.")
                while (result.has("pending") && !result.has("token")) {
                    if (pairCode.isEmpty()) record(Event.PAIR_PENDING)
                    pairCode = expected
                    delay(1000)
                    val pending = result.getString("pending")
                    result = pairingRequest { candidate.request("poll", json("pending" to pending)) }
                }
                record(Event.PAIR_APPROVED)
                select(candidate.copy(token = result.getString("token"), name = result.optString("name", "TV")))
                sheet = null
                alert("TV paired. This phone will reconnect automatically.")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                recordFailure(e)
                if (e !is ApiError && e !is BadSource && e !is Revoked) captureIssue(ip, networkError(e))
                alert(pairingFailure(e, ip, pairCode.isNotEmpty()))
            }
            finally { if (isActive) { pairing = false; pairCode = "" } }
        }
    }

    fun access(command: String, id: String? = null) {
        val target = peer?.takeIf { connected } ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { target.request("access", json("command" to command, "id" to id)) }
                poll()
            } catch (e: Exception) { alert(failure(e)) }
        }
    }

    fun navigate(key: DpadKey) {
        if (state.optBoolean("dpad")) control("dpad", key.wire, id = "")
    }

    fun control(command: String, value: Any? = null, id: String = current,
                revision: Long? = null) {
        val target = peer?.takeIf { connected } ?: return
        // Preserve tap order, but don't replay a backlog after a slow request.
        val deadline = if (command == "dpad") android.os.SystemClock.elapsedRealtime() + 1000 else null
        val payload = json("operationId" to operation(), "command" to command, "id" to id,
            "value" to value, "revision" to revision)
        viewModelScope.launch {
            serial.withLock {
                if (peer != target || !connected) return@withLock
                if (deadline != null && (!foreground || tab != Tab.Remote || sheet != null ||
                        android.os.SystemClock.elapsedRealtime() >= deadline)) return@withLock
                try {
                    val result = withContext(Dispatchers.IO) {
                        target.request("control", payload) { call ->
                            if (deadline != null) call.timeout().timeout(2, java.util.concurrent.TimeUnit.SECONDS)
                        }
                    }
                    receive(target, result)
                    if (command == "site" && target == peer && result.optString("player") == "site") {
                        pauseAfterCast = "site"
                        sheet = null
                        tab = Tab.Remote
                    }
                    if (command == "remove") {
                        undo = id
                        viewModelScope.launch { delay(7500); if (undo == id) undo = "" }
                    } else if (command == "undo") undo = ""
                } catch (e: Exception) { alert(failure(e)); poll() }
            }
        }
    }

    fun share(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        stopPairing()
        picker?.cancel()
        sheet = null
        tab = Tab.Send
        @Suppress("DEPRECATION")
        val uri = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        if (uri != null) pick(uri) else {
            file = null
            sendText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().take(16000)
        }
    }

    fun pick(uri: Uri?) {
        if (uri == null) return
        if (uri.scheme != "content") { alert("Use a file shared by an Android app."); return }
        picker?.cancel()
        file = null
        picker = viewModelScope.launch {
            try {
                file = withContext(Dispatchers.IO) {
                    val cr = app.contentResolver
                    val mime = cr.getType(uri)?.takeIf { it.matches(Regex("[A-Za-z0-9.+-]+/[A-Za-z0-9.+-]+")) } ?: "application/octet-stream"
                    var name = "Shared file"
                    var size = -1L
                    cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                        if (it.moveToFirst()) {
                            it.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { i -> i >= 0 }?.let { i ->
                                name = it.getString(i)?.substringAfterLast('/')?.take(160) ?: name
                            }
                            it.getColumnIndex(OpenableColumns.SIZE).takeIf { i -> i >= 0 && !it.isNull(i) }?.let { i ->
                                size = it.getLong(i)
                            }
                        }
                    }
                    if (size < 0) size = cr.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
                    ChosenFile(uri, name, size, mime)
                }
            } catch (e: Exception) { if (isActive) alert("Couldn't read that file. Pick it again.") }
        }
    }

    fun choose(v: Video): Choice {
        val player = state.optString("playerDefault", "auto")
        return Choice(v, if (defaultRoute == "phone" && player == "external") "auto" else player, defaultRoute)
    }
    fun send(action: String, choice: Choice? = null, local: ChosenFile? = null,
             input: String = "", onlyIdle: Boolean = false) {
        val tv = peer?.takeIf { connected } ?: run { sheet = Sheet.Devices; return }
        if (uploading) return
        val playback = action in listOf("play", "queue", "next")
        val source = choice?.video
        val page = if (playback) choice?.pageForTv(state.optBoolean("embeddedPlayer"), automaticPage) else null
        if (playback && choice?.route == "embedded") {
            if (page == null) { alert("Choose an HTTPS page and a TV that supports Embedded player."); return }
            // A deliberate site launch needs no captured media URL, grant or header hints.
            val item = json("operationId" to operation(), "action" to action, "kind" to "page",
                "title" to page.host, "route" to "embedded", "player" to "auto",
                "page" to page.toString(), "ifIdle" to onlyIdle)
            begin(tv) { Submission(tv, item, null, null) }
            return
        }
        val cache = playback && choice?.route == "cache"
        val fallback = playback && choice?.offerCache(state.optBoolean("cacheRecovery"), automaticCache) == true
        if (cache && (source == null || !canCacheVideo(source) || choice?.player == "external")) {
            alert("Choose an HTTPS MP4, M4V or HLS video and a built-in player to cache on this phone.")
            return
        }
        val linkText = source?.url ?: input.trim()
        val link = linkText.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() &&
            linkText.none { c -> c.isWhitespace() } }
        val copy = local != null && !playback
        if (copy && local!!.length < 0) { alert("The file provider did not give a size. Select a local copy."); return }
        val kind = when { copy -> "file"; local != null -> "stream"; link != null -> "url"; else -> "text" }
        val title = local?.name ?: source?.title ?: link?.pathSegments?.lastOrNull()?.ifBlank { link.host }
            ?: link?.host ?: input.trim().take(60)
        val body = json("kind" to kind, "operationId" to operation(), "action" to action, "title" to title.take(150))
        if (kind == "text") body.put("text", input)
        if (local != null && local.name.length > 148) {
            val ext = local.name.substringAfterLast('.', "").takeLast(10)
            body.put("title", local.name.take(130) + if (ext.isEmpty()) "" else ".$ext")
        }
        if (local?.isApk == true && !title.endsWith(".apk", true)) body.put("title",title.take(140)+".apk")
        if (local != null) body.put("size", local.length).put("mime", local.mime)
        if (link != null) body.put("url", link.toString())
        if (onlyIdle) body.put("ifIdle", true)
        if (playback && local != null && state.optString("playerDefault") == "external") body.put("player","auto")
        if (playback && choice != null) {
            if (choice.player != state.optString("playerDefault")) body.put("player", choice.player)
            body.put("route", if (cache) "phone" else choice.route)
            if (page != null) body.put("page", page.toString())
            listOf("subtitle" to choice.subtitle.trim(), "quality" to choice.quality,
                "audio" to choice.audio.trim(), "captions" to choice.captions.trim()).forEach { (k,v) ->
                if (v.isNotEmpty()) body.put(k,v)
            }
            val mime = when (choice.video.kind) {
                "HLS" -> "application/x-mpegURL"
                "DASH" -> "application/dash+xml"
                "MP4" -> "video/mp4"
                else -> ""
            }
            if (mime.isNotEmpty()) body.put("mime", mime)
        }
        if (local != null && playback) body.put("route", "phone")
        begin(tv) {
            val route = body.optString("route")
            val relay = if (playback && route != "direct" && choice?.player != "external" &&
                (local != null || source != null && (source.page.isNotEmpty() || route == "phone" || fallback))) {
                try {
                    val progress: ((CacheProgress) -> Unit)? = if (!cache) null else {
                        preparingCache = true
                        progressLabel = "Caching on phone…"
                        { update: CacheProgress ->
                            cacheSize = update.total
                            transferred = update.done
                            progressLabel = update.label
                        }
                    }
                    RelayService.open(app, tv, local, source?.copy(subtitle = choice?.subtitle.orEmpty()),
                        route == "ask", cacheLimit, choice?.waitForComplete ?: waitForComplete,
                        choice?.quality?.toIntOrNull(), fallback, progress)
                }
                catch (e: Exception) {
                    if (route == "phone" || e is CancellationException) throw e
                    alert("Phone relay unavailable. Trying Direct.")
                    null
                } finally {
                    if (cache) {
                        preparingCache = false
                        progressLabel = "Sending to ${tv.name}…"
                    }
                }
            } else null
            if (route == "phone" && relay == null) throw BadSource("Choose a built-in player for phone streaming.")
            if (relay != null) {
                body.put("relay", relay.json)
                if (route == "phone") {
                    body.remove("url")
                    body.remove("subtitle")
                    body.put("kind", "stream")
                }
            }
            Submission(tv, body, if (copy) local else null, relay)
        }
    }

    fun retrySend() {
        val item = retry ?: return
        if (item.peer.pin != peer?.pin || !able) return
        begin(peer!!) { item.copy(peer = peer!!) }
    }

    private fun begin(tv: Peer, make: suspend () -> Submission) {
        uploading = true
        transferred = 0
        cacheSize = 0
        progressLabel = "Sending to ${tv.name}…"
        receipt = null
        trackReceipt?.cancel()
        retry = null
        transfer = viewModelScope.launch {
            try {
                val item = make()
                activeSubmission = item
                val response = withContext(Dispatchers.IO) {
                    fun watch(call: Call) { inFlight = call }
                    var result = tv.request("items", item.body, onCall = ::watch)
                    item.id = result.getString("id")
                    item.ticket?.let { RelayService.bind(it, item.id) }
                    val upload = item.upload
                    if (upload != null && result.optString("status") in setOf("upload", "failed")) {
                        var updated = 0L
                        val body = uploadBody(app, upload) { n ->
                            if (n == upload.length || n - updated > 1024L * 256) {
                                transferred = n
                                updated = n
                            }
                        }
                        result = tv.request("items/${item.id}/content", content = body, onCall = ::watch)
                    }
                    result
                }
                receipt = response
                if (response.optString("status") == "failed") {
                    item.ticket?.let { RelayService.revoke(it.token) }
                    if (item.upload != null) retry = item
                } else {
                    val page = item.body.optString("route") == "embedded"
                    if (item.body.optString("action") == "play" && (sheet == Sheet.Videos || page)) {
                        pauseAfterCast = item.id
                        if (page) tab = Tab.Remote
                    }
                    if (sheet == Sheet.Videos) sheet = null
                }
                if (item.upload != null && file == item.upload && retry == null) file = null
                alert(receiptText(response))
                monitor(item)
                poll()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (e is ApiError || e is Revoked || e is BadSource) activeSubmission?.ticket?.let { RelayService.revoke(it.token) }
                else retry = activeSubmission
                alert(failure(e))
            } finally {
                activeSubmission = null
                inFlight = null
                uploading = false
                preparingCache = false
                cacheSize = 0
            }
        }
    }

    private fun monitor(item: Submission) {
        trackReceipt = viewModelScope.launch {
            while (isActive && receipt?.optString("status") in setOf("starting","receiving","downloading","waiting")) {
                delay(1500)
                val response = runCatching {
                    withContext(Dispatchers.IO) { item.peer.request("items/${item.id}") }
                }.getOrNull() ?: break
                receipt = response
            }
        }
    }

    fun cancelDownload() {
        val id = receipt?.optString("id") ?: return
        val tv = peer ?: return
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { tv.request("items/$id/cancel", json()) }
                if (peer == tv && receipt?.optString("id") == id) receipt = result
            } catch (e: Exception) { alert(failure(e)) }
        }
    }

    fun cancel() {
        transfer?.cancel()
        inFlight?.cancel()
        activeSubmission?.let { item ->
            item.ticket?.let { RelayService.revoke(it.token) }
            if (item.id.isNotBlank()) viewModelScope.launch {
                runCatching { withContext(Dispatchers.IO) { item.peer.request("items/${item.id}/cancel", json()) } }
                    .onSuccess { receipt = it }
            }
        }
        alert("Transfer stopped. Check the TV for completed items.")
    }

    override fun onCleared() {
        discovery?.stop()
        inFlight?.cancel()
        super.onCleared()
    }
}

internal fun receiptText(r: JSONObject) = r.optString("message").ifBlank {
    when (r.optString("status")) {
        "playing" -> "Playing on TV"
        "queued" -> "Added to queue"
        "installed" -> "Installed"
        "waiting" -> "Waiting for TV approval"
        "opened" -> "Opened on TV"
        "received" -> "Saved in TV Inbox"
        "downloading" -> "Downloading on TV"
        "cancelled" -> "Cancelled"
        "failed" -> "Transfer failed"
        else -> "Receiving…"
    }
}
