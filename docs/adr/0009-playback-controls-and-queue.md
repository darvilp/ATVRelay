# ADR 0009 — Playback controls and queue management

25 December 2026 · **Queue default, persistence, phone volume and authenticated browser controls accepted** · Interaction details and hardware support to verify · [Design overview](../architecture.md) · [HTTP controls](0008-fcast-or-http.md#proposed-http-interaction)

## One queue on the TV

The TV owns Now Playing, Up Next and the last confirmed position. The TV remote, paired phone and authenticated browser operate the same session. All can manage the entire playback queue, including reordering and removing items added by another controller. Show titles, playback status and available controls. Keep source credentials, signed links, private file locations and other clients’ transfer receipts out of the shared state.

Use the [existing browser visit](0003-device-pairing.md) for authentication. No second login. A pending or expired visit sees no queue and cannot send commands. Disconnect immediately ends that client’s control access and updates. Playback continues. This permission never extends to file management, pairing or installer approval.

## Sending a video

With an idle TV, offer **Play now** first. When something is already playing, default to **Add to queue** and keep **Play now** one tap away. Choose **Add to queue**, **Play now** or **Ask each time** in [TV Settings](0022-settings.md). The same default applies to every sender. Treat paused, buffering and reconnecting as busy. A deliberate selection always wins over the default. Put **Play next** in the item menu when there is already something waiting.

Suppose episode A is playing and C is waiting. The user selects B.

| Action on B | Now Playing | Up Next | What happens to A? |
| --- | --- | --- | --- |
| **Add to queue** | A | C, B | Continues uninterrupted |
| **Play next** | A | B, C | Continues uninterrupted |
| **Play now** | B | C | Save A’s position for manual resume. Do not put A back in the queue. |

These are independent examples. [Plex play queues](https://support.plex.tv/articles/202188298-play-queues/) illustrate the distinction between inserting next and appending. Show brief feedback such as “Added B · 2nd in queue” with Undo. Queue edits never delete an inbox file.

## Controls

| Surface | Suggested behavior |
| --- | --- |
| TV remote | With controls hidden, center toggles play and pause, left and right seek 10 seconds, Up reveals controls and Down opens [Up Next](0017-tv-player-and-queue.md) without pausing. Once a menu is open the arrows move focus. Back closes the top panel first. From unobstructed playback Back saves and exits without confirmation. Follow [Android TV playback guidance](https://developer.android.com/training/tv/playback/controls). |
| Phone while browsing | Keep a small bar with TV name, current title, play/pause and queue count. Tap it for Now Playing. Return to the same page and scroll position when dismissed. |
| Now Playing on TV, phone and web | Show position, duration, Direct or Through phone, play/pause, ±10 seconds, seek bar, Previous, Next, Stop, volume and Queue. Put quality, audio, captions and speed in a secondary menu. Show Auto for adaptive quality. Offer only supported choices. Use Go live and the available seek window for live media. |
| Up Next | [Tapping a queued title](0020-sender-remote-and-queue.md#queue) opens its actions. Starting it immediately requires an explicit Play now. Reorder by dragging on the phone or choosing Move up/down on TV. Clear upcoming leaves Now Playing alone. Show **Needs phone** for dependent items. |

Use the same controls for both built-in engines, direct playback and the [phone relay](0006-phone-relay.md). Preserve the paused state on seek. For an [external player](0010-player-selection.md) such as VLC, show **Opened in VLC**. The user controls playback there. Keep the upcoming queue and wait for an explicit Next on return. Never infer completion from the player app losing focus.

## Volume

Provide on-screen volume controls on the Android phone and authenticated web remote. Limit the [phone's physical keys](0020-sender-remote-and-queue.md#remote) to an active session on the foreground Remote tab. Evaluate Android's [remote volume handling](https://developer.android.com/reference/android/media/session/MediaSession#setPlaybackToRemote(android.media.VolumeProvider)) against that constraint. Test that Browse, Send, Queue, lock, app switching and disconnect all restore normal phone volume. The ordinary browser uses on-screen controls.

Label the actual target. Prefer **TV volume** where the TV permits adjustment and reports changes. On [fixed-volume outputs](https://developer.android.com/media/platform/output#fixed-volume), offer **Player volume** when the built-in player can attenuate decoded audio. This cannot raise the TV above its existing level. If neither works, show **Use TV remote**. Test TV speakers, passthrough and any available soundbar separately before promising control.

## What happens next?

- **Natural end** — Advance to the next queued item automatically. Only explicitly queued items qualify. A live source may require Next. Adding to an idle queue never starts playback by itself.
- **Stop** — Save position, release the active relay and leave upcoming items in place. Offer Resume or Next. Never advance on Stop. Closing the phone’s remote view has no playback effect.
- **Connection loss** — Keep direct playback going. For a dependent item use the [bounded recovery policy](0006-phone-relay.md#while-playing). If the next item needs an unavailable phone, wait at that item with Retry and Skip. Never skip an episode silently.
- **Restart** — Keep the unfinished queue and resume positions locally across TV and app restarts. Restore it stopped. Use safe source references and opaque IDs. Never persist session cookies, signed URLs or temporary relay grants in the queue. Mark unavailable items for reconnection or reselection. Offer Resume and Start over for seekable unfinished video.

## Reliability checks

Give each queue entry its own stable ID. A deliberate repeat of the same video is valid. A network retry uses the original operation ID and returns the original receipt. A stale Play now or Next targeting A must never interrupt B. Refresh the queue after a conflicting edit. On reconnect, read TV state without replaying old commands. Resolve expiring media when its turn arrives.

[Media3 playlists](https://developer.android.com/media/media3/exoplayer/playlists) support stable media IDs and edits during playback. [MediaSession](https://developer.android.com/media/media3/session/control-playback) can reflect the player's state and remote commands. Keep the TV queue authoritative if some entries still need a phone or a fresh URL.

On an emulator and a physical TV, exercise all three rows above. Drop the acknowledgement for Add, press Next as A ends, seek while paused, interrupt a relay and close the phone during direct playback. Restart the TV app, reconnect two controllers and try an external player. Verify no unintended start, duplicate entry, skipped episode or false playback status. Measure actions to enqueue, time for D-pad changes to appear on the phone and resume position error. These tests are planned.

Change the busy default and verify explicit Play now still takes one tap. Reorder from the authenticated web page and watch the phone reflect the edit. Revoke the visit during playback and verify its event feed and commands stop. Reboot the TV and verify queue order without autoplay. Test phone volume buttons before, during and after a session. Confirm which device changed volume.
