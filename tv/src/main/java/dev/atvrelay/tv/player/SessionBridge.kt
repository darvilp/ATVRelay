package dev.atvrelay.tv.player

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import com.google.common.util.concurrent.Futures

/** Android media keys and system controllers target the same current item as the HTTP remote.
 * The public session timeline deliberately omits the source URI and the relay credentials.
 */
@OptIn(UnstableApi::class)
internal class SessionBridge(private val playback: Playback) : SimpleBasePlayer(Looper.getMainLooper()) {
    private var media: MediaSession? = null

    fun connect(context: Context) {
        invalidateState()
        if (media == null) {
            media = runCatching { MediaSession.Builder(context, this).build() }.getOrNull()
        }
    }

    fun disconnect() {
        media?.release()
        media = null
        invalidateState()
    }

    fun refresh() { if (media != null) invalidateState() }

    override fun getState(): State {
        val item = playback.active ?: return State.Builder().build()
        val engine = playback.engine ?: return State.Builder().build()
        val data = MediaItemData.Builder(item.id)
            .setMediaItem(MediaItem.Builder().setMediaId(item.id).setMediaMetadata(
                MediaMetadata.Builder().setTitle(item.title).build()).build())
            .setDurationUs(if (engine.duration > 0) engine.duration * 1000 else C.TIME_UNSET)
            .setIsSeekable(engine.seekable)
            .build()
        val actions = Player.Commands.Builder()
            .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
            .add(Player.COMMAND_GET_TIMELINE)
            .add(Player.COMMAND_GET_METADATA)
            .add(Player.COMMAND_PLAY_PAUSE)
            .add(Player.COMMAND_STOP)
            .apply {
                if (engine.seekable) add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                if (playback.list.upcoming.isNotEmpty()) add(Player.COMMAND_SEEK_TO_NEXT)
                if (playback.list.previous != null) add(Player.COMMAND_SEEK_TO_PREVIOUS)
            }.build()
        return State.Builder()
            .setAvailableCommands(actions)
            .setPlaylist(listOf(data))
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs(engine.position)
            .setPlaybackParameters(PlaybackParameters(playback.rate))
            .setPlaybackState(if (engine.buffering) Player.STATE_BUFFERING else Player.STATE_READY)
            .setPlayWhenReady(engine.playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean) =
        action(if (playWhenReady) "play" else "pause")
    override fun handleStop() = action("stop")
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = when (seekCommand) {
        Player.COMMAND_SEEK_TO_NEXT -> action("next")
        Player.COMMAND_SEEK_TO_PREVIOUS -> action("previous")
        else -> action("seek", positionMs.coerceAtLeast(0))
    }

    private fun action(name: String, value: Any? = null) = Futures.immediateVoidFuture().also {
        playback.local(name, value)
    }
}
