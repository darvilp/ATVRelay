package dev.atvrelay.tv.player

import android.content.Context
import dev.atvrelay.protocol.sitePage
import dev.atvrelay.tv.PageAction
import dev.atvrelay.tv.SitePlayer

/** An ordinary site session. No extracted stream, cookies or relay tokens enter this view. */
internal class EmbeddedEngine(context: Context, item: Episode, events: Events, autoPlay: Boolean) : Engine {
    private val url = requireNotNull(sitePage(item.page))
    val host = url.host
    override val view = SitePlayer(context, url, embed = true) {
        events.failed(Failure.UNSUPPORTED, it)
    }
    val page = requireNotNull(view.embedded)
    override val name = "embedded"
    override val tracks = emptyList<Track>()
    val canControl get() = page.media != null
    override val buffering get() = page.media?.waiting ?: page.looking
    override val position get() = page.media?.position ?: 0L
    override val duration get() = page.media?.duration ?: 0L
    override val seekable get() = page.media?.seekable == true
    override val live get() = page.media?.live == true && seekable
    override var playing: Boolean
        get() = page.media?.playing == true
        set(value) { page.command(if (value) PageAction.PLAY else PageAction.PAUSE) }

    private var desiredVolume = 1f
    private var desiredRate = 1f

    init {
        var first = true
        var seenPlaying: Int? = null
        page.onSample = { sample ->
            if (sample != null && first) {
                first = false
                if (desiredRate != 1f) speed(desiredRate)
                if (desiredVolume != 1f) volume(desiredVolume)
                if (sample.playing != autoPlay) playing = autoPlay
            }
            // Never infer completion from a missing frame, a pause or lost controls.
            if (sample == null) seenPlaying = null
            else if (sample.playing && !sample.waiting) seenPlaying = sample.sequence
            else if (sample.ended && !sample.playing && seenPlaying == sample.sequence) {
                seenPlaying = null
                events.end()
            }
        }
    }

    override fun start() = Unit // SitePlayer starts when constructed.
    override fun seek(ms: Long) = page.command(PageAction.SEEK, ms)
    override fun liveEdge() = page.command(PageAction.LIVE)
    override fun speed(rate: Float) {
        desiredRate = rate
        page.command(PageAction.SPEED, rate)
    }
    override fun volume(level: Float) {
        desiredVolume = level
        page.command(PageAction.VOLUME, level)
    }
    override fun select(id: String) = Unit
    override fun release() = view.release()

    fun fullPage() {
        view.exitFullscreen()
        page.focus(false)
    }
}
