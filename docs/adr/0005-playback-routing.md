# ADR 0005 — Choose a playback route per video

25 December 2026 · **Automatic fallback, visible route, default setting and per-video override accepted** · [Settings](0022-settings.md#on-the-android-phone) · [Design overview](../architecture.md)

## Decision

Prefer direct playback when the TV can fetch a video independently. If the paired Android phone can resolve a delivery problem, switch automatically by default. Show **Direct** or **Through phone** on the TV playback controls and the phone. Briefly explain changes, e.g. “Playing through phone · site needs your session.” Avoid a permanent overlay on the picture.

The route controls where the bytes come from. Picking a player such as VLC is a separate decision. Automatic routing applies to playback managed by ATVRelay. It cannot guarantee position recovery after handing control to another app.

## Playback route setting

Use one **Playback route** setting on the Android sender. Show the current choice beside Cast and in Now Playing. Changing it there affects only this queue item. Offer **Use default** to clear the override.

| Default | Behavior for web video |
| --- | --- |
| **Automatic** · initial | Try direct when viable. Use the phone immediately for a known phone-only session or switch once if necessary. |
| **Ask before relay** | Start direct without asking when viable. Before the first phone read, ask “Play through this phone? Keep it connected.” One answer covers the item, including seeks and retries. Declining leaves it stopped with Retry or Skip. |
| **Direct only** | Never start a phone relay. If needed, explain why and offer **Through phone for this video**. |
| **Through phone only** | Start with the phone. Never try the origin from the TV. Explain any unsupported source or unavailable phone. |

For a phone file, **Stream from phone** explicitly selects the phone for that item. **Copy to TV** is a separate transfer. If Direct only is set, offer the copy option and label streaming as an override. Never start a copy automatically. The guest browser offers links and uploads. It cannot start a native phone relay.

**Ask before relay** concerns whether playback depends on the phone. It never asks again for a change of internet connection. [Mobile data is permitted](0006-phone-relay.md#decisions).

## How Automatic works

1. Start one queue item. Try its actual media request, including any known safe, origin-specific headers. Avoid a speculative download or HEAD that might consume a one-use URL. Keep login cookies and account credentials on the phone. Use an authenticated native connection for sensitive URLs.
2. If an otherwise valid direct link expires, try one authorized renewal when available. If the TV lacks required session context and the phone can supply the selected media, follow the setting above. An HTTP error alone does not establish that relay will help. Never override an access denial.
3. Stop the old reader, ignore late callbacks and switch the **same item** to the [phone relay](0006-phone-relay.md). Restore the last played position for seekable video or the current live window for live media. Keep the user's play/pause state and quality, audio and caption preferences where supported. Do not switch back automatically mid-video.
4. In Automatic, a failed relay may request a progressive buffer, then wait for the complete temporary phone download before trying the embedded player. See [phone cache recovery](0006-phone-relay.md#automatic-recovery).
5. A codec failure needs a supported track or player. A disconnected TV needs reconnection. DRM, a browser-only blob with no usable media resource and unsupported session requests get a clear explanation. None should trigger repeated route changes.

If Android requires user interaction to start a late relay, show **Continue on phone** and preserve position. If an override cannot work, explain the limitation and leave the existing route running when possible. Stop, Skip and a newer choice always cancel a pending fallback.

## Acceptance checks

Use an authorized public MP4, a renewable URL, a session-bound stream and an unsupported codec. Test each default, including Ask while queued and a per-video override followed by a new item. Check that direct-only sends no relay requests and phone-only makes zero TV connections to the origin. Measure taps and delay to first frame, prompts per item, interruption during fallback and position error. Verify one queue entry, one active player and no restart after Stop, even with delayed responses.
