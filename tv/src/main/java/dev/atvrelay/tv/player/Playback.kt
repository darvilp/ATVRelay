package dev.atvrelay.tv.player

import dev.atvrelay.protocol.Event
import dev.atvrelay.protocol.record
import dev.atvrelay.tv.PageAction
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import org.json.JSONArray
import dev.atvrelay.protocol.publicClient
import okhttp3.Request
import java.io.DataInputStream
import java.util.concurrent.Executors
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Main-thread authority shared by D-pad, MediaSession and authorized HTTP clients. */
class Playback(private val activity: ComponentActivity) {
    private companion object {
        val validateLaunch = Executors.newSingleThreadExecutor { Thread(it, "ATVRelay external") }
    }
    private val main = Handler(Looper.getMainLooper())
    private val prefs = activity.getSharedPreferences("playback", Context.MODE_PRIVATE)
    internal val list = Playlist.restore(prefs.getString("queue", null).orEmpty())
    private val audio = requireNotNull(activity.getSystemService(AudioManager::class.java))
    private val media = SessionBridge(this)
    private var generation = 0L
    private var startup: StartupGuard? = null
    private var cacheStage by mutableStateOf(CacheStage.NONE)
    private var cacheControl: CacheControl? = null
    private var cacheJob: Job? = null
    internal val preparingCache get() = cacheStage == CacheStage.BUFFERING || cacheStage == CacheStage.WAITING
    internal val usingCache get() = viaPhone && (active?.relay?.cached == true || preparingCache ||
        cacheStage == CacheStage.PROGRESSIVE || cacheStage == CacheStage.COMPLETE)
    private var switched = false
    private var retryDeadline = 0L
    private var retryNumber = 0
    private var lastSaved = 0L
    private var paused = false
    private var needsPhone = false
    private var external = false
    private var speed = 1f
    private var attenuation = 100
    private var noticeDeadline = 0L
    private var keepingAwake = false
    private var healthySince = 0L

    var visible by mutableStateOf(false)
        private set
    internal var showQueue by mutableStateOf(false)
    internal var engine by mutableStateOf<Engine?>(null)
        private set
    internal var message by mutableStateOf("")
        private set
    internal var viaPhone by mutableStateOf(false)
        private set
    internal var tick by mutableStateOf(0L)
        private set
    internal val active get() = list.current
    internal val position get() = engine?.position ?: active?.position ?: 0L
    internal val duration get() = engine?.duration ?: 0L
    internal val playing get() = engine?.playing == true
    internal val busy get() = visible && active != null && (engine != null || preparingCache || !showQueue)
    internal val route get() = when {
        engine is EmbeddedEngine || active?.route == "embedded" -> "embedded"
        active?.local == true -> "local"
        viaPhone -> "phone"
        else -> "direct"
    }
    internal val engineName get() = engine?.name ?: if (external) "external" else ""
    internal val rate get() = (engine as? EmbeddedEngine)?.page?.media?.rate ?: speed
    internal val volumeTarget get() = if (audio.isVolumeFixed) "Player volume" else "TV volume"
    internal val level: Int get() = if (audio.isVolumeFixed) {
        if ((engine as? EmbeddedEngine)?.canControl == false) -1 else attenuation
    } else runCatching {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max.coerceAtLeast(1)
    }.getOrDefault(-1)

    private val pulse = object : Runnable {
        override fun run() {
            if (!visible) return
            val now = SystemClock.elapsedRealtime()
            if (noticeDeadline in 1..now && engine != null) {
                message = ""
                noticeDeadline = 0
            }
            val player = engine
            if (startup != null && player != null && startup?.expired(now,
                    !paused && player.playing && player.buffering, player.outputActive) == true)
                handleFailure(Failure.STALLED, "Playback did not start.")
            (engine as? EmbeddedEngine)?.page?.sample()
            if (now - lastSaved > 5000 && engine != null) save()
            if (engine?.buffering == false && playing) {
                if (healthySince == 0L) healthySince = now
                if (now - healthySince >= 10_000) {
                    retryDeadline = 0
                    retryNumber = 0
                }
            } else healthySince = 0
            val keepAwake = playing || preparingCache
            if (keepAwake != keepingAwake) {
                keepingAwake = keepAwake
                if (keepAwake) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            media.refresh()
            tick++
            main.postDelayed(this, 500)
        }
    }

    private fun show(queue: Boolean) {
        showQueue = queue
        visible = true
        tick++
        main.removeCallbacks(pulse)
        main.post(pulse)
    }

    fun openQueue() = show(true)

    fun uses(path: String): Boolean = path.isNotEmpty() &&
        (active?.path == path && busy || list.upcoming.any { it.path == path })

    fun submit(item: JSONObject) {
        val e = Episode.from(item)
        require(e.local || e.url.isNotEmpty() || e.relay != null || e.route == "embedded" && e.canEmbed) { "Missing media" }
        if (e.local) {
            val file = File(e.path).canonicalFile
            require(file.toPath().startsWith(File(activity.filesDir, "inbox").canonicalFile.toPath()) &&
                file.isFile) { "File no longer available" }
            require(!e.adaptive) { "Use a direct HTTPS link for playlists" }
        }
        if (item.optBoolean("ifIdle")) require(!busy) { "Already playing. Choose Play now or Add to queue." }
        when (val action = item.getString("action")) {
            "queue", "next" -> {
                list.add(e, action == "next")
                save()
            }
            "play" -> {
                val canResume = !busy
                halt()
                val remembered = prefs.getLong(e.resumeKey, 0L)
                list.start(if (remembered > 0L && canResume) e.copy(position = remembered) else e)
                begin()
            }
            else -> throw IllegalArgumentException("Unsupported playback action")
        }
        tick++
    }

    private fun save() {
        engine?.let { player ->
            if (player is EmbeddedEngine && !player.canControl) return@let
            if (player.live) list.saveProgress(0)
            else if (position > 0 || !player.buffering) list.saveProgress(position)
        }
        lastSaved = SystemClock.elapsedRealtime()
        val editor = prefs.edit().putString("queue", list.stored().toString())
        active?.let {
            if (it.position == 0L) editor.remove(it.resumeKey) else editor.putLong(it.resumeKey, it.position)
        }
        editor.apply()
    }

    private fun halt() {
        save()
        detach()
        retireCache()
        needsPhone = false
        retryDeadline = 0
        retryNumber = 0
        message = ""
        noticeDeadline = 0
    }

    private fun detach() {
        generation++
        cacheJob?.cancel()
        cacheJob = null
        startup = null
        val old = engine
        engine = null
        old?.release()
        media.disconnect()
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        keepingAwake = false
        healthySince = 0
    }

    private fun begin(resumePaused: Boolean = false) {
        val entry = active ?: return background()
        speed = 1f
        paused = resumePaused
        switched = false
        external = false
        viaPhone = entry.needsPhone
        save()
        show(false)
        launch(if (entry.route == "embedded") "embedded" else entry.player)
    }

    private fun launch(request: String, notice: String = "") {
        val original = active ?: return
        // Keep the original relay on the queue entry for manual overrides and Retry.
        val e = if (usingCache && cacheControl != null && request != "embedded")
            original.copy(relay = original.relay!!.forCache()) else original
        noticeDeadline = 0
        message = ""
        val embedded = request == "embedded"
        if (embedded) {
            if (!e.canEmbed) return errorState("Open Videos on your phone and send the page again.")
            viaPhone = false
            retireCache()
            record(Event.EMBEDDED)
        } else if (e.local && !File(e.path).isFile) return errorState("File unavailable. Send it again.")
        if (!viaPhone && !e.local && e.url.isBlank() && e.route == "ask" && e.relay != null) {
            needsPhone = true
            return errorState("Approve playback on the source phone.")
        }
        if (viaPhone && e.relay == null) return errorState("Reselect the source on your phone to continue.")
        if (!embedded && !viaPhone && !e.local && e.url.isBlank()) return errorState("This link needs to be sent again.")
        if (request == "ask") return errorState("Choose a player for this video")
        if (request == "external") return openExternal(e)
        if (request == "mpv" && e.adaptive) return errorState("Adaptive video needs ExoPlayer. Choose Play here.")
        if (request == "mpv" && e.sidecar)
            return errorState("External captions need ExoPlayer. Choose Play here.")

        if (!embedded) {
            record(when { viaPhone -> Event.RELAY; e.local -> Event.LOCAL; else -> Event.DIRECT })
            record(if (request == "mpv") Event.MPV else Event.EXO)
        }
        val expected = ++generation
        val events = object : Events {
            override fun end() {
                main.post {
                    if (generation != expected) return@post
                    halt()
                    prefs.edit().remove(e.resumeKey).apply()
                    list.advance(natural = true)
                    begin()
                }
            }
            override fun failed(kind: Failure, reason: String) {
                main.post { if (generation == expected) handleFailure(kind, reason) }
            }
        }
        try {
            val current = when (request) {
                "embedded" -> EmbeddedEngine(activity, e, events, !paused)
                "mpv" -> MpvEngine(activity, e, viaPhone, events, !paused)
                else -> ExoEngine(activity, e, viaPhone, events, !paused)
            }
            engine = current
            if ((e.automaticPage || e.automaticCache) && !embedded) startup = StartupGuard()
            current.start()
            if (speed != 1f) current.speed(speed)
            if (audio.isVolumeFixed) current.volume(attenuation / 100f)
            // Chromium owns the website media session. Avoid competing for its keys.
            if (!embedded) media.connect(activity)
            if (notice.isNotBlank()) flash(notice)
        } catch (_: Exception) {
            detach()
            errorState("Cannot open this source. Check the video or choose another player.")
        } catch (_: LinkageError) {
            detach()
            errorState("This player is unavailable on this TV.")
        }
    }

    private fun handleFailure(kind: Failure, reason: String) {
        val e = active ?: return
        val name = engineName
        record(kind.event)
        val recovery = recover(e, name, viaPhone, kind, switched, cacheStage)
        if (name != "embedded" && playing) paused = false
        save()
        detach()
        when (recovery) {
            Recovery.SWITCH_PLAYER -> {
                switched = true
                launch("mpv", "Switched to mpv · decoder error")
            }
            Recovery.SWITCH_ROUTE -> {
                viaPhone = true
                launch(name, "Playing through phone · source unavailable on TV")
            }
            Recovery.START_CACHE -> prepareCache(name, false)
            Recovery.FINISH_CACHE -> prepareCache(name, true)
            Recovery.SWITCH_EMBEDDED -> launch("embedded", "Trying the original page on TV")
            Recovery.ASK -> {
                needsPhone = true
                showProblem("Continue on your phone to use its connection.")
            }
            Recovery.RECONNECT -> {
                val now = SystemClock.elapsedRealtime()
                if (retryDeadline == 0L) retryDeadline = now + 30_000
                if (now >= retryDeadline || ++retryNumber > 3) {
                    when (recover(e, name, viaPhone, kind, switched, cacheStage, retriesExhausted = true)) {
                        Recovery.START_CACHE -> prepareCache(name, false)
                        Recovery.FINISH_CACHE -> prepareCache(name, true)
                        Recovery.SWITCH_EMBEDDED -> launch("embedded", "Phone unavailable · trying the original page")
                        else -> showProblem("Phone unavailable. Reconnect, then Retry or Skip.")
                    }
                    return
                }
                val expected = generation
                showProblem("Reconnecting to phone · $retryNumber of 3")
                main.postDelayed({
                    if (generation == expected) launch(name)
                }, 1500L * retryNumber)
            }
            Recovery.STOP -> {
                retireCache()
                showProblem(reason)
            }
        }
    }

    private fun retireCache() {
        cacheStage = CacheStage.NONE
        val control = cacheControl ?: return
        cacheControl = null
        // Best effort. The phone also retires the grant when this item stops.
        CoroutineScope(Dispatchers.IO).launch { runCatching { control.cancel() } }
    }

    private fun prepareCache(player: String, full: Boolean) {
        val entry = active ?: return
        val expected = generation
        val control = cacheControl ?: CacheControl(requireNotNull(entry.relay)).also { cacheControl = it }
        cacheStage = if (full) CacheStage.WAITING else CacheStage.BUFFERING
        retryDeadline = 0
        retryNumber = 0
        showProblem(if (full) "Waiting for the full download on your phone…" else "Buffering on your phone…")
        cacheJob = CoroutineScope(Dispatchers.Main).launch {
            val result = try { control.await(full) } catch (_: Exception) { CacheStage.FAILED }
            if (expected != generation || active?.id != entry.id) return@launch
            cacheJob = null
            cacheStage = result
            when (result) {
                CacheStage.PROGRESSIVE -> launch(player, "Playing while the phone downloads")
                CacheStage.COMPLETE -> launch(player, "Playing the complete phone download")
                CacheStage.WAITING -> prepareCache(player, true)
                else -> {
                    retireCache()
                    if (entry.automaticPage) launch("embedded", "Cache unavailable · trying the original page")
                    else showProblem("Phone cache unavailable. Check the source and cache limit, then retry.")
                }
            }
        }
    }

    private fun errorState(reason: String) {
        record(Event.PLAYBACK_FAILED)
        showProblem(reason)
    }

    private fun showProblem(reason: String) {
        message = reason
        noticeDeadline = 0
        tick++
    }

    internal fun flash(text: String) {
        message = text
        noticeDeadline = SystemClock.elapsedRealtime() + 3600
    }

    @Suppress("DEPRECATION")
    fun externalPlayers(): Map<String, String> {
        val pm = activity.packageManager
        val items = listOf("https://example.org/video.mp4", "content://dev.atvrelay.tv.files/movie.mp4")
        return items.flatMap {
            pm.queryIntentActivities(Intent(Intent.ACTION_VIEW)
                .setDataAndType(Uri.parse(it), "video/*"), PackageManager.MATCH_DEFAULT_ONLY)
        }.filter { it.activityInfo.exported && it.activityInfo.packageName != activity.packageName }
            .associate { it.activityInfo.packageName to it.loadLabel(pm).toString() }
    }

    private fun openExternal(e: Episode) {
        if (!e.canLaunch || list.upcoming.isNotEmpty()) {
            errorState("Use a built-in player for private sources or queued playback.")
            return
        }
        val apps = externalPlayers()
        if (apps.isEmpty() || e.externalPackage.isNotEmpty() && e.externalPackage !in apps) {
            errorState("No compatible player found. Choose Play here.")
            return
        }
        val expected = ++generation
        errorState("Checking video for external playback…")
        validateLaunch.execute {
            val valid = runCatching {
                // A handoff cannot enforce our policy after the app opens. Allow standalone
                // containers only, with no credentials, redirects, playlists or other origins.
                val first = ByteArray(12)
                if (e.local) {
                    DataInputStream(File(e.path).inputStream()).use { it.readFully(first) }
                } else {
                    val request = Request.Builder().url(e.url).header("Range", "bytes=0-11").build()
                    publicClient().newCall(request).execute().use {
                        require(it.code == 200 || it.code == 206)
                        DataInputStream(requireNotNull(it.body).byteStream()).readFully(first)
                    }
                }
                container(first) != null
            }.getOrDefault(false)
            main.post {
                if (generation != expected || !visible) return@post
                if (valid) dispatchExternal(e, apps)
                else errorState("This source needs a built-in player.")
            }
        }
    }

    private fun dispatchExternal(e: Episode, apps: Map<String, String>) {
        val result = runCatching {
            val uri = if (e.local) FileProvider.getUriForFile(activity, "dev.atvrelay.tv.files", File(e.path))
                else Uri.parse(e.url)
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*")
            if (e.local) intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (e.externalPackage.isNotBlank()) intent.setPackage(e.externalPackage)
            activity.startActivity(intent)
        }
        if (result.isFailure) errorState("Could not open player. Choose Play here.")
        else {
            external = true
            visible = false
            message = "Opened in ${apps[e.externalPackage] ?: "external player"}"
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        }
    }

    fun state(): JSONObject = JSONObject().apply {
        put("current", active?.id.orEmpty())
        put("title", active?.title.orEmpty())
        put("playing", playing)
        put("outputActive", engine?.outputActive == true)
        put("busy", busy)
        put("position", position)
        put("duration", duration)
        put("route", route)
        put("player", engineName)
        val embedded = engine as? EmbeddedEngine
        put("canControl", embedded?.canControl ?: (engine != null))
        put("focused", embedded?.page?.focused == true || embedded?.view?.customView == true)
        put("looking", embedded?.page?.looking == true)
        put("muted", embedded?.page?.media?.muted == true)
        put("supportsEmbedded", active?.canEmbed == true)
        put("supportsMpv", active?.supportsMpv == true)
        put("supportsDirect", active?.url?.isNotEmpty() == true)
        put("supportsRelay", active?.relay != null)
        put("cacheRecovery", true)
        put("supportsCache", active?.automaticCache == true)
        put("cached", usingCache)
        put("preparingCache", preparingCache)
        put("live", engine?.live == true)
        put("seekable", engine?.seekable == true)
        put("needsPhone", needsPhone)
        put("message", message)
        put("queue", JSONArray(list.upcoming.map { it.publicInfo() }))
        put("revision", list.revision)
        put("tracks", JSONArray(engine?.tracks.orEmpty().map { it.toJson() }))
        put("speed", rate.toDouble())
        put("volume", level)
        put("volumeTarget", volumeTarget)
    }

    fun command(command: JSONObject) {
        val action = command.optString("command")
        val id = command.optString("id")
        when (action) {
            "start", "up", "down", "first", "remove", "clear", "undo" -> {
                list.requireRevision(command.optLong("revision", -1))
                if (action == "start") {
                    require(list.upcoming.any { it.id == id }) { "Item no longer queued" }
                    halt()
                }
                list.edit(action, id, SystemClock.elapsedRealtime())
                if (action == "start") begin() else save()
            }
            else -> {
                val entry = list.requireTarget(id)
                val current = engine
                val value = command.optString("value")
                when (action) {
                    "pause", "play", "retry", "restart" -> {
                        if (current is EmbeddedEngine && action in setOf("pause", "play")) require(current.canControl)
                        if (action == "pause") {
                            current?.playing = false
                            paused = true
                            save()
                        } else if (action == "play" && current != null) {
                            current.playing = true
                            paused = false
                        } else {
                            halt()
                            if (action == "restart") list.saveProgress(0)
                            begin()
                        }
                    }
                    "stop" -> background()
                    "next" -> {
                        require(list.upcoming.isNotEmpty()) { "Nothing queued" }
                        halt()
                        list.advance(natural = false)
                        begin()
                    }
                    "previous" -> if (list.previous != null) {
                        halt()
                        list.back()
                        begin()
                    } else requireNotNull(current).seek(0)
                    "seek" -> {
                        require(current != null && current.seekable) { "Cannot seek in this video" }
                        val ms = command.optLong("value", -1)
                        require(ms >= 0)
                        record(Event.SEEK)
                        current.seek(if (duration > 0) ms.coerceAtMost(duration) else ms.coerceAtMost(604_800_000))
                    }
                    "live" -> {
                        require(current != null && current.live)
                        current.liveEdge()
                    }
                    "volume" -> {
                        val percent = command.optInt("value", -1)
                        require(current != null && percent in 0..100)
                        if (audio.isVolumeFixed) {
                            attenuation = percent
                            current.volume(percent / 100f)
                        } else {
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            val v = (max * percent + 50) / 100
                            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) }
                                .onFailure { flash("Use TV remote for volume") }
                        }
                    }
                    "speed" -> {
                        val factor = value.toFloatOrNull()
                        require(current != null && factor != null && factor in 0.5f..2f)
                        if (current is EmbeddedEngine) require(current.canControl)
                        speed = factor
                        current.speed(factor)
                    }
                    "track" -> {
                        requireNotNull(current)
                        val track = requireNotNull(current.tracks.find { it.id == value }) { "Track no longer available" }
                        current.select(value)
                        record(Event.TRACK_SELECTED)
                        list.update(when (track.type) {
                            "audio" -> entry.copy(audio = track.preference)
                            "captions" -> entry.copy(captions = track.preference)
                            else -> entry.copy(quality = track.preference)
                        })
                    }
                    "mute" -> {
                        require(current is EmbeddedEngine && current.canControl && command.opt("value") is Boolean)
                        current.page.command(PageAction.MUTE, if (command.getBoolean("value")) 1 else 0)
                    }
                    "focus" -> {
                        require(current is EmbeddedEngine && value in setOf("player", "page"))
                        if (value == "page") current.fullPage() else current.page.focus(true)
                    }
                    "method" -> {
                        val updated = entry.withMethod(value)
                        val resumePaused = current != null && !current.playing &&
                            (current !is EmbeddedEngine || current.canControl) && !current.buffering
                        halt()
                        list.update(updated.copy(position = active!!.position))
                        begin(resumePaused)
                    }
                    "route", "player" -> {
                        if (action == "route") {
                            require(value == "phone" && entry.relay != null || value == "direct" && entry.url.isNotBlank()) {
                                "This route is unavailable"
                            }
                        } else {
                            require(value in listOf("exo", "mpv", "auto", "external"))
                            require(current !is EmbeddedEngine && entry.route != "embedded")
                        }
                        paused = current?.let { !it.playing } ?: paused
                        halt()
                        if (action == "route") {
                            viaPhone = value == "phone"
                            list.update(active!!.copy(route = value))
                        } else {
                            switched = false
                            list.update(active!!.copy(player = value))
                        }
                        external = false
                        show(false)
                        launch(active!!.player)
                    }
                    else -> throw IllegalArgumentException("Unsupported command")
                }
            }
        }
        tick++
        media.refresh()
    }

    internal fun local(action: String, value: Any? = null, id: String = active?.id.orEmpty(),
                       revision: Long = list.revision) {
        try {
            if (action == "method") require(value == "embedded" && active?.canEmbed == true)
            if (action == "route") {
                val allowed = if (value == "phone") active?.localRelayOverride == true else active?.route != "phone"
                require(allowed) { "Choose this route on the source phone" }
            }
            command(JSONObject().put("command", action).put("id", id).put("value", value).put("revision", revision))
        } catch (e: IllegalArgumentException) {
            Toast.makeText(activity, e.message ?: "Action unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    fun background() {
        val handedOff = message.takeIf { external }
        halt()
        if (handedOff != null) message = handedOff
        visible = false
        showQueue = false
        main.removeCallbacks(pulse)
    }

    fun release() = background()

    @Composable
    fun Screen() = PlayerScreen(this)
}
