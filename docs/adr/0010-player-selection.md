# ADR 0010 — Choosing a TV player

25 December 2026 · **Both engines, automatic fallback, per-video override and launch-only external playback accepted** · Exact recovery order proposed · [Design overview](../architecture.md) · [Playback controls](0009-playback-controls-and-queue.md)

## Decision

Include both **Media3/ExoPlayer** and **mpv** in the first TV release. The TV keeps one queue, one current item and one playback position across built-in engines. Automatically switch engines on a recoverable playback failure, briefly explain the switch and allow a per-video override. External players are launch only. They never start as an automatic recovery step.

## Embedded playback and the per-item picker

Automatic route and automatic player together can open a watch page supplied by a paired phone. Make page sharing visible before casting and provide an opt-out in Settings. Keep the address out of saved queue data, logs, receipts and controller state. Honor explicit route and player choices. A forced site item can be queued even without a detected stream.

Give source failures one phone attempt when appropriate. A decoder failure can use mpv for a progressive file without sidecar captions. After the relay fails, try the progressive phone cache, then a completed download if needed. Skip unavailable steps. Only then try a shared watch page. Actual network loss keeps bounded retries. If an eligible native player buffers continuously for 25 seconds before first output, move on. Do not relaunch an embedded page on its own failure or switch automatically on reported DRM errors. The picker combines route and player in one command against the current item, invalidates callbacks from the old engine and leaves pending items alone.

Keep the top page loaded in one foreground WebView. Measure a single dominant visible video or fullscreen-capable frame and clip the Android view to its bounds. Restore the page if identification is ambiguous. Ask the site's ordinary HTML video for playback state and apply a fixed set of controls. AndroidX WebKit document-start support lets participating frames operate their own video through a parent-child message channel. Older WebViews can control top-level and same-origin video. The script has no native bridge, no network hooks and no access to app credentials. Preserve D-pad access when controls are unavailable. Advance the queue only after observing playback and a finite end. The site owns its own account, quality and track controls.

The explicit phone cache starts a single grant once playback can safely begin. For MP4, validate track metadata before the final media box, advertise the full length, and block readers at the written boundary. For finite MPEG-TS HLS, publish a local manifest containing only relative segment identifiers and validated timing tags. Only complete segments become readable. Keep the storage budget, private files, cancellation and authentication of the existing relay. See [phone relay](0006-phone-relay.md).

## Direct page playback

A paired phone can explicitly open the current watch page in the TV’s WebView. This is a separate foreground action for sites whose own player is needed. A discovered URL may return a successful HTTP response without containing a standard playlist. Relaying such a response unchanged does not make it playable.

The phone sends a single page address over the authenticated control channel. The TV de-duplicates the command, stops native playback and keeps its queue. No automatic switch sends browsing history or cookies to the TV. Only the site controls its media, subtitles and quality. D-pad gestures remain inside the app. Back closes fullscreen first and then the page. Leaving the receiver closes the page.

Limit the initial page to public HTTPS, keep top-level navigation on the chosen host and check intercepted requests for public DNS results. WebView owns its network connections and storage. These checks do not constitute a network sandbox. Deny popups, file and content access, downloads, permission requests and custom schemes. Do not expose a JavaScript bridge or feed the page’s internal data to another player.

## What the user sees

Put **Default player** on the TV. Offer **Automatic** initially, **ExoPlayer**, **mpv**, **Ask each time** and compatible installed players by name. Let the TV and authenticated remotes override the choice for one video without changing the default. An explicit per-video engine choice stays in effect until the user changes it or selects **Automatic**. Only offer apps the TV identifies as media handlers. A remote cannot supply an arbitrary Android intent or package.

| Situation | Proposed behavior |
| --- | --- |
| Automatic | Start with ExoPlayer. If switching engines, show **Switched to mpv · decoder error** briefly. Keep the active engine visible beside the route in Now Playing, e.g. **mpv · Direct**. |
| Preferred VLC, one ordinary public video or a completed file | Launch VLC directly. Show **Opened in VLC** and leave playback control to VLC. |
| Preferred VLC, several queued episodes or a source needing private headers, renewal or the paired relay | Propose the built-in players for managed playback. Explain why and preserve the saved preference. A safe standalone item can still open externally. |
| A opens externally with B already queued | Preserve B. [Receiving stops](0011-receiver-availability.md) while the external player is in front. Offer **Play next** on return. Never assume that returning means A finished. |
| Selected external app missing or launch rejected | Offer **Play here** on the same item. Never start a second player merely because an external app has been quiet. |

## Engine options

**Media3/ExoPlayer.** One embedded player can serve the D-pad, phone and web remote through [MediaSession](https://developer.android.com/media/media3/session/control-playback) and our HTTP API. Its [data sources](https://developer.android.com/media/media3/exoplayer/customization) let us apply per-request policies for direct and relayed media. It supports [HLS, DASH, MP4 and multiple subtitle formats](https://developer.android.com/media/media3/exoplayer/supported-formats). Actual codec support depends on the TV. Test [decoder initialization fallback](https://developer.android.com/reference/androidx/media3/exoplayer/DefaultRenderersFactory#setEnableDecoderFallback(boolean)) and alternate audio or video tracks before escalating. This cannot manufacture a missing decoder.

**Embedded mpv.** [Findroid](https://github.com/jarnedemeulemeester/findroid#features) offers both engines and a software decoding option. [mpv](https://mpv.io/manual/stable/#options-hwdec-software-fallback) can retry in software when hardware decoding fails. Test demanding subtitles, problematic audio and decoder failures on a physical TV. Software decoding may drop frames, especially at 4K. Expose the same controls through a [Media3 player adapter](https://developer.android.com/media/media3/session/player). Budget for Android native binaries, updates, rendering, track mapping, network restrictions and [mpv/FFmpeg build licensing](https://github.com/mpv-player/mpv/blob/master/Copyright). Do not let a second network stack follow unrestricted playlist links.

**Installed players.** Android’s [view intent](https://developer.android.com/guide/components/intents-common#PlayMedia) can open a public URL or a [temporary read-only content URI](https://developer.android.com/training/secure-file-sharing) for a received file. Do not pass private relay credentials or sensitive URLs. An intent alone provides no generic live remote. [Access to other apps' active sessions](https://developer.android.com/reference/android/media/session/MediaSessionManager#getActiveSessions(android.content.ComponentName)) is restricted. Avoid requiring notification access.

The [VLC Android exit path](https://github.com/videolan/vlc-android/blob/1254d0d3737cf947b9eff849e014c9758e0b709d/application/vlc-android/src/org/videolan/vlc/gui/video/VideoPlayerActivity.kt#L1203-L1222) can return position and duration. A successful return alone does not establish natural completion. [Just Player](https://github.com/moneytoo/Player/blob/cea59928a0740c34f0fe95f26656407efbb7962e/app/src/main/java/com/brouken/player/PlayerActivity.java#L840-L862) can distinguish user exit from completion when a result is requested. Leave app-specific result handling, remote commands and automatic queue advancement out of external playback.

## Recovery and checks

A site session failure belongs to [routing](0005-playback-routing.md). A decoder error belongs to the player. Never try to fix a codec by relaying identical bytes. In Automatic, try an available alternative decoder in ExoPlayer, then mpv with hardware decoding where supported and software fallback. Allow one automatic engine switch per item, only if the other engine can safely open the same source. Release the old player first. Restore position or live edge, pause state and available quality, audio and caption preferences. Stop, Skip and a manual override cancel recovery. If recovery fails, offer Retry, another eligible player or Skip.

Use controlled MP4, HLS, DASH and MKV samples with multiple audio tracks and embedded and sidecar captions. Run both engines on a physical TV. Trigger a decoder failure and verify one switch, a visible indicator, the same queue item, a working override and no change of default on the next video. Record first frame, seek delay, dropped frames, audio sync, subtitles, remote responsiveness and whether B starts exactly once. Test external launch with VLC and Just Player, including Back, natural completion and a missing app. Verify that neither external exit starts B automatically. Source inspection only so far. No hardware result is claimed.
