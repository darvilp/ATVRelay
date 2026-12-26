package dev.atvrelay.tv.player

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.SurfaceHolder
import android.view.SurfaceView
import dev.jdtech.mpv.MPVLib
import dev.jdtech.mpv.MPVLib.MpvEndFileReason
import dev.jdtech.mpv.MPVLib.MpvEvent
import dev.jdtech.mpv.MPVLib.MpvFormat
import java.io.IOException
import java.util.concurrent.Executors

/** Serialize JNI and release on a worker. Native callbacks never call back into libmpv. */
internal class MpvEngine(
    private val context: Context, private val entry: Episode,
    private val viaPhone: Boolean, private val events: Events, autoPlay: Boolean
) : Engine, SurfaceHolder.Callback, MPVLib.EventObserver {
    private companion object {
        val native = Executors.newSingleThreadExecutor { Thread(it, "ATVRelay mpv") }
    }

    private val main = Handler(Looper.getMainLooper())
    private var core: MPVLib? = null
    private val source = VideoDescriptor()
    private val audio = requireNotNull(context.getSystemService(AudioManager::class.java))
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setOnAudioFocusChangeListener({ if (it < 0 && !closed) playing = false }, main).build()
    @Volatile private var closed = false
    @Volatile private var rate = 1f
    @Volatile private var level = 1f
    @Volatile private var wanted = autoPlay

    override val name = "mpv"
    override val view = SurfaceView(context)
    @Volatile override var position = entry.position
        private set
    @Volatile override var duration = 0L
        private set
    @Volatile override var seekable = false
        private set
    @Volatile override var buffering = true
        private set
    @Volatile override var tracks: List<Track> = emptyList()
        private set
    override var playing: Boolean
        get() = wanted
        set(value) {
            wanted = value && audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            run { setPropertyBoolean("pause", !wanted) }
        }

    override fun start() {
        if (wanted) playing = true
        view.holder.addCallback(this)
    }

    private fun run(task: MPVLib.() -> Unit) {
        native.execute {
            if (closed) return@execute
            try {
                core?.task()
            } catch (_: Exception) {
                events.failed(Failure.DECODER, "mpv command failed")
            }
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val target = holder.surface
        native.execute {
            if (closed || !target.isValid) return@execute
            try {
                if (core != null) {
                    core?.attachSurface(target)
                    core?.setPropertyString("vo", "gpu")
                    return@execute
                }
                val (fd, container) = source.open(context, entry, viaPhone)
                if (closed || !target.isValid) return@execute
                val mpv = checkNotNull(MPVLib.create(context))
                core = mpv
                with(mpv) {
                    requestLogMessages("no")
                    setOptionString("config", "no")
                    setOptionString("load-scripts", "no")
                    setOptionString("ytdl", "no")
                    setOptionString("sub-auto", "no")
                    setOptionString("audio-file-auto", "no")
                    setOptionString("cover-art-auto", "no")
                    setOptionString("ordered-chapters", "no")
                    check(setOptionString("demuxer", "lavf") >= 0)
                    check(setOptionString("demuxer-lavf-format", container) >= 0)
                    setOptionString("vo", "gpu")
                    setOptionString("gpu-context", "android")
                    setOptionString("opengl-es", "yes")
                    setOptionString("hwdec", "mediacodec-copy")
                    setOptionString("hwdec-software-fallback", "yes")
                    setOptionString("ao", "audiotrack,aaudio")
                    setOptionString("cache", "yes")
                    setOptionString("demuxer-max-bytes", "32MiB")
                    setOptionString("demuxer-max-back-bytes", "8MiB")
                    setOptionString("keep-open", "no")
                    setOptionString("idle", "yes")
                    if (entry.audio.isNotBlank()) setOptionString("alang", entry.audio)
                    if (entry.captions == "off") setOptionString("sid", "no")
                    else if (entry.captions.isNotBlank()) setOptionString("slang", entry.captions)
                    if (entry.position > 0) setOptionString("start", (entry.position / 1000.0).toString())
                    init()
                    attachSurface(target)
                    setPropertyString("android-surface-size", "${targetWidth}x$targetHeight")
                    addObserver(this@MpvEngine)
                    observeProperty("time-pos", MpvFormat.MPV_FORMAT_DOUBLE)
                    observeProperty("duration", MpvFormat.MPV_FORMAT_DOUBLE)
                    observeProperty("paused-for-cache", MpvFormat.MPV_FORMAT_FLAG)
                    observeProperty("seekable", MpvFormat.MPV_FORMAT_FLAG)
                    setPropertyBoolean("pause", !wanted)
                    setPropertyDouble("speed", rate.toDouble())
                    setPropertyInt("volume", (level * 100).toInt())
                    if (!closed) command(arrayOf("loadfile", "fd://$fd", "replace"))
                }
            } catch (e: SourceAccessException) {
                val message = if (e.status == 200) "mpv needs byte ranges. Choose ExoPlayer."
                    else "Cannot read video (HTTP ${e.status})"
                events.failed(if (e.status == 200) Failure.UNSUPPORTED else sourceFailure(e.status), message)
            } catch (e: IOException) {
                if (e.message == "Unsupported container") events.failed(Failure.UNSUPPORTED, "Try ExoPlayer for this format")
                else events.failed(Failure.NETWORK, "Could not open video in mpv")
            } catch (_: Exception) {
                events.failed(Failure.DECODER, "mpv unavailable. Choose ExoPlayer.")
            } catch (_: LinkageError) {
                events.failed(Failure.DECODER, "mpv cannot load on this device")
            }
        }
    }

    @Volatile private var targetWidth = context.resources.displayMetrics.widthPixels
    @Volatile private var targetHeight = context.resources.displayMetrics.heightPixels
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        targetWidth = width
        targetHeight = height
        run { setPropertyString("android-surface-size", "${width}x$height") }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        run {
            setPropertyString("vo", "null")
            detachSurface()
        }
    }

    override fun event(eventId: Int) {
        if (eventId == MpvEvent.MPV_EVENT_FILE_LOADED) {
            buffering = false
            refreshTracks()
        }
    }

    override fun eventProperty(property: String, value: Double) {
        if (value < 0 || !value.isFinite()) return
        when (property) {
            "duration" -> duration = (value * 1000).toLong()
            "time-pos" -> position = (value * 1000).toLong()
        }
    }

    override fun eventProperty(property: String, value: Boolean) {
        when (property) {
            "seekable" -> seekable = value
            "paused-for-cache" -> buffering = value
        }
    }

    override fun eventEndFile(reason: Int, error: Int) {
        if (closed) return
        when (reason) {
            MpvEndFileReason.MPV_END_FILE_REASON_EOF -> events.end()
            MpvEndFileReason.MPV_END_FILE_REASON_ERROR -> events.failed(
                if (viaPhone) Failure.NETWORK else Failure.DECODER, "mpv playback failed ($error)"
            )
        }
    }

    private fun refreshTracks() = run {
        tracks = distinguish(buildList<Track> {
            repeat((getPropertyInt("track-list/count") ?: 0).coerceIn(0, 96)) { i ->
                val key = "track-list/$i"
                val type = when (getPropertyString("$key/type")) {
                    "audio" -> "audio"
                    "sub" -> "captions"
                    else -> return@repeat
                }
                val id = getPropertyInt("$key/id") ?: return@repeat
                val lang = getPropertyString("$key/lang").orEmpty()
                val label = languageTag(lang).ifBlank { getPropertyString("$key/title") ?: "Track $id" }
                add(Track("mpv:$type:$id", type, label.take(72), getPropertyBoolean("$key/selected") == true, lang))
            }
            if (any { it.type == "captions" }) add(Track("off", "captions", "Off",
                none { it.type == "captions" && it.selected }, "off"))
        })
    }

    override fun select(id: String) {
        val track = requireNotNull(tracks.find { it.id == id })
        run {
            setPropertyString(if (track.type == "audio") "aid" else "sid",
                if (id == "off") "no" else id.substringAfterLast(':'))
        }
        refreshTracks()
    }

    override fun seek(ms: Long) = run {
        command(arrayOf("seek", (ms / 1000.0).toString(), "absolute+exact"))
    }
    override fun speed(rate: Float) {
        this.rate = rate
        run { setPropertyDouble("speed", rate.toDouble()) }
    }

    override fun volume(level: Float) {
        this.level = level
        run { setPropertyInt("volume", (level * 100).toInt()) }
    }

    override fun release() {
        closed = true
        view.holder.removeCallback(this)
        source.cancel()
        audio.abandonAudioFocusRequest(focus)
        native.execute {
            core?.let {
                it.removeObserver(this)
                runCatching { it.destroy() }
                core = null
            }
            source.close()
        }
    }
}
