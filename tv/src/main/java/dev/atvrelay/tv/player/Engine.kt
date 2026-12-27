package dev.atvrelay.tv.player

import android.content.Context
import android.net.Uri
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import java.io.File
import java.util.Locale

internal data class Track(
    val id: String,
    val type: String,
    val label: String,
    val selected: Boolean,
    val preference: String = ""
) {
    fun toJson() = JSONObject().put("id", id).put("type", type)
        .put("label", label).put("selected", selected)
}

internal fun distinguish(tracks: List<Track>): List<Track> {
    val counts = tracks.groupingBy { it.type to it.label }.eachCount()
    val index = mutableMapOf<Pair<String, String>, Int>()
    return tracks.map { t ->
        val key = t.type to t.label
        if (counts[key] == 1) t
        else {
            val number = (index[key] ?: 0) + 1
            index[key] = number
            t.copy(label = "${t.label} · $number")
        }
    }
}

internal interface Engine {
    val view: View
    val name: String
    var playing: Boolean
    val buffering: Boolean
    val outputActive: Boolean get() = playing && !buffering
    val position: Long
    val duration: Long
    val seekable: Boolean
    val live: Boolean get() = false
    val tracks: List<Track>
    fun start()
    fun seek(ms: Long)
    fun liveEdge() = Unit
    fun speed(rate: Float)
    fun volume(level: Float)
    fun select(id: String)
    fun release()
}

internal interface Events {
    fun end()
    fun failed(kind: Failure, reason: String)
}

internal fun mediaRejected(status: Int?) = status == 415 || status == 422

internal fun sourceFailure(status: Int, adaptive: Boolean = false): Failure = when {
    mediaRejected(status) -> if (adaptive) Failure.MANIFEST_REJECTED else Failure.UNSUPPORTED
    status == 401 || status == 403 || status == 410 -> Failure.SOURCE
    status == 404 || status == 451 -> Failure.ACCESS
    else -> Failure.NETWORK
}

@OptIn(UnstableApi::class)
private fun httpStatus(error: Throwable): Int? = generateSequence(error) { it.cause }.take(8)
    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode

// Media3 retries loads before the player reports an error. Repeating a rejected
// playlist request cannot fix it, even when the phone itself is reachable.
@OptIn(UnstableApi::class)
private object MediaLoadPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (mediaRejected(httpStatus(loadErrorInfo.exception))) C.TIME_UNSET
        else super.getRetryDelayMsFor(loadErrorInfo)
}

internal fun exoFailure(code: Int, status: Int?, adaptive: Boolean): Pair<Failure, String> {
    val kind = when {
        code in 6000..6999 -> Failure.PROTECTED
        status != null -> sourceFailure(status, adaptive)
        code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED && adaptive -> Failure.MANIFEST_INVALID
        code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> Failure.UNSUPPORTED
        code in 4000..5999 -> Failure.DECODER
        code in 2000..2999 -> Failure.NETWORK
        code in 3000..3999 && !adaptive -> Failure.DECODER
        else -> Failure.UNSUPPORTED
    }
    // Parser and HTTP exception messages can contain a signed URL or response body.
    val detail = when {
        kind == Failure.MANIFEST_INVALID -> "Invalid playlist (3002). Try Videos → Play page on TV on the phone."
        status == 415 -> "Expected media but received another format (415). Refresh the link."
        status == 422 -> "Cannot use this playlist (422). Try Videos → Play page on TV on the phone."
        status != null -> "Media request failed (HTTP $status)"
        code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> "Unsupported playlist (3004). Try a different source."
        code in 6000..6999 -> "Protected playback is unavailable"
        kind == Failure.DECODER -> "ExoPlayer could not decode this video"
        kind == Failure.NETWORK -> "Could not read the video. Check the address and connection."
        else -> "Unsupported media ($code)"
    }
    return kind to detail
}

internal fun languageTag(language: String?): String =
    language?.takeIf { it.isNotBlank() && it != "und" }?.let {
        Locale.forLanguageTag(it).displayLanguage.ifBlank { it }
    }.orEmpty()

@OptIn(UnstableApi::class)
internal class ExoEngine(
    context: Context, private val entry: Episode, private val viaPhone: Boolean,
    private val events: Events, private val autoPlay: Boolean
) : Engine, Player.Listener {
    private val relay = if (viaPhone) requireNotNull(entry.relay) else null
    private val factory = if (entry.local) FileDataSource.Factory()
        else OkHttpDataSource.Factory(mediaClient(relay)).setUserAgent("ATVRelay/1")
    private val player = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setMediaSourceFactory(DefaultMediaSourceFactory(factory).setLoadErrorHandlingPolicy(MediaLoadPolicy))
        .setHandleAudioBecomingNoisy(true)
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .build()
    override val view = PlayerView(context).also {
        it.useController = false
        it.isFocusable = false
        it.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        it.player = player
    }
    override val name = "exo"
    override var playing: Boolean
        get() = player.playWhenReady
        set(value) { player.playWhenReady = value }
    override val outputActive get() = player.isPlaying
    override val buffering get() = player.playbackState == Player.STATE_BUFFERING
    override val duration get() = player.duration.coerceAtLeast(0)
    override val position get() = player.currentPosition.coerceAtLeast(0)
    override val seekable get() = player.isCurrentMediaItemSeekable
    override val live get() = player.isCurrentMediaItemLive
    override var tracks: List<Track> = emptyList()
        private set
    private var quality = entry.quality.toIntOrNull() ?: 0
    private var captionsOff = entry.captions == "off"

    override fun start() {
        val media = MediaItem.Builder().setMediaId(entry.id)
        if (entry.local) {
            media.setUri(Uri.fromFile(File(entry.path)))
        } else {
            val uri = relay?.url ?: entry.url
            media.setUri(uri)
            manifestMime(entry.mime, uri)?.let(media::setMimeType)
            // Untrusted child references never go to a default data source with file/content access.
            val sidecar = relay?.subtitle ?: entry.subtitle
            if (sidecar.isNotBlank()) {
                val sub = Uri.parse(sidecar)
                val type = when (sub.lastPathSegment?.substringAfterLast('.')?.lowercase()) {
                    "srt" -> MimeTypes.APPLICATION_SUBRIP
                    "ssa", "ass" -> MimeTypes.TEXT_SSA
                    "ttml", "xml" -> MimeTypes.APPLICATION_TTML
                    else -> MimeTypes.TEXT_VTT
                }
                media.setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(sub)
                    .setLabel("External").setMimeType(type)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()))
            }
        }
        player.addListener(this)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
            if (quality > 0) setMaxVideoSize(Int.MAX_VALUE, quality)
            if (entry.audio.isNotBlank()) setPreferredAudioLanguage(entry.audio)
            if (captionsOff) setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            else if (entry.captions.isNotBlank()) setPreferredTextLanguage(entry.captions)
        }.build()
        if (entry.local) {
            val source = ProgressiveMediaSource.Factory(factory).createMediaSource(media.build())
            player.setMediaSource(source, entry.position)
        } else if (entry.position > 0) player.setMediaItem(media.build(), entry.position)
        else player.setMediaItem(media.build())
        player.playWhenReady = autoPlay
        player.prepare()
    }

    override fun onPlayerError(error: PlaybackException) {
        val (kind, detail) = exoFailure(error.errorCode, httpStatus(error), entry.adaptive)
        events.failed(kind, detail)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) events.end()
        if (playbackState == Player.STATE_READY && player.currentTracks.containsType(C.TRACK_TYPE_VIDEO) &&
            !player.currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO)) {
            events.failed(Failure.DECODER, "Video codec unavailable")
        }
    }

    override fun onTracksChanged(tracks: Tracks) {
        this.tracks = distinguish(buildList<Track> {
            val qualities = sortedSetOf<Int>()
            for ((index, group) in tracks.groups.withIndex()) {
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    val f = group.getTrackFormat(i)
                    when (group.type) {
                        C.TRACK_TYPE_VIDEO -> if (f.height > 0) qualities += f.height
                        C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT -> {
                            val audio = group.type == C.TRACK_TYPE_AUDIO
                            val lang = languageTag(f.language)
                            val label = listOfNotNull(lang.takeIf(String::isNotBlank), f.label)
                                .distinct().joinToString(" · ").ifBlank {
                                    (if (audio) "Audio" else "Captions") + " ${index + 1}"
                                }
                            add(Track("exo:$index:$i", if (audio) "audio" else "captions",
                                label.take(72), group.isTrackSelected(i), f.language.orEmpty()))
                        }
                    }
                }
            }
            if (any { it.type == "captions" }) {
                add(Track("off", "captions", "Off", none { it.type == "captions" && it.selected }, "off"))
            }
            if (qualities.size > 1) {
                add(Track("quality:0", "quality", "Auto", quality == 0))
                for (height in qualities) add(Track("quality:$height", "quality", "${height}p", height == quality, "$height"))
            }
        })
    }

    override fun select(id: String) {
        val track = requireNotNull(tracks.firstOrNull { it.id == id })
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
            when {
                id == "off" -> setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                track.type == "quality" -> {
                    quality = id.substringAfter(':').toInt()
                    setMaxVideoSize(Int.MAX_VALUE, if (quality == 0) Int.MAX_VALUE else quality)
                }
                else -> {
                    val (_, group, index) = id.split(':')
                    val selected = requireNotNull(player.currentTracks.groups.getOrNull(group.toInt()))
                    setTrackTypeDisabled(selected.type, false)
                    setOverrideForType(TrackSelectionOverride(selected.mediaTrackGroup, index.toInt()))
                }
            }
        }.build()
        onTracksChanged(player.currentTracks)
    }

    override fun seek(ms: Long) = player.seekTo(ms)
    override fun liveEdge() = player.seekToDefaultPosition()
    override fun speed(rate: Float) = player.setPlaybackSpeed(rate)
    override fun volume(level: Float) { player.volume = level }
    override fun release() {
        player.removeListener(this)
        view.player = null
        player.release()
    }
}
