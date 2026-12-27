# ADR 0022 — Settings

25 December 2026 · **Layout, TV-wide queue default and TV-only editing accepted** · [Design overview](../architecture.md) · [TV Home](0015-tv-home.md) · [Android sender](0019-android-sender.md)

## One place to change each default

Only the TV can change permanent receiver settings in the first release. **When already playing** applies to the Android sender, browser and TV Inbox for that receiver. Use the Android sender's overflow menu for choices specific to that phone. Keep the [browser page](0018-browser-sender.md) focused on sending and controlling playback. An explicit action or supported override for an individual video takes precedence on all three surfaces.

![TV settings with Automatic player selected and phone settings with Automatic playback route selected](../design/settings.png)

[Editable layout](../design/settings.svg) · Static example. VLC appears only if an eligible player is installed.

## On the TV

| Setting | Initial behavior | Other choices |
| --- | --- | --- |
| [Default player](0010-player-selection.md) | **Automatic** starts with ExoPlayer and can switch to mpv on a recoverable playback failure. | ExoPlayer, mpv, Ask each time or an installed compatible player. Label external apps as launch-only. |
| [When already playing](0009-playback-controls-and-queue.md#sending-a-video) | **Add to queue** comes first for every sender targeting this TV. Keep Play now accessible. Paused, buffering and reconnecting count as busy. | Play now or Ask each time. Ask presents both actions on the device initiating the send, with no preselected action. |
| TV name | Initially use the device name when available. | Change the name shown on Home, in discovery and to connected clients. Existing pairs keep their verified identity. |

Up and Down browse the settings. Right or OK enters the choices with the saved value selected. OK saves a choice. Back leaves an unconfirmed change alone. Moving focus cannot change the default or interrupt playback.

## On the Android phone

**[Playback route](0005-playback-routing.md)** applies to web video sent from this phone. Start with **Automatic**. Offer **Ask before relay**, **Direct only** and **Through phone only**. Ask before relay prompts on the source phone only if the selected video needs that phone. Keep [streaming a local file separate from copying it](0006-phone-relay.md).

**Remember recent pages** is on by default. Turning it off removes the local list and stops recording. **Clear** under Recent pages preserves website sessions.

**Clear website data** asks once before clearing the built-in browser's cookies, recent pages and site storage. Explain that it can sign the user out and affect videos relying on those sessions. Keep favorite sites, TV pairings and preferences.

## Shared behavior

- The phone keeps a snapshot of the last connection failure in memory. Offer **Run check** from Diagnostics and **Choose TV**. Only probe the selected private IPv4 address on request. Connect to TCP 8844 without sending a browser request. On 8845, time the TCP connection and TLS handshake separately, compare any saved identity for the address, then fetch only `/v1/info` pinned to the observed key. Stop on an identity mismatch. No subnet scan, login, automatic sharing or trust changes. Include only status labels, timings, app and Android versions and recent event codes in shared reports.
- **About & diagnostics** on each app shows its version, local network permission and current connection status. On TV, include the receiver address when available. Exclude browsing history, media URLs, cookies and pairing secrets. Keep this local.
- Apply changed defaults to new submissions. Preserve playing and already queued items. A per-video override remains attached to that item. For example, choosing mpv for one video leaves Automatic selected for the next one.
- The sender submits an explicit action. If the TV was idle when the user selected the default Play action but a different video started before the request landed, refresh the sender's choices. Offer Add to queue or an explicit Play now against the current item. Avoid silently replacing the new video.
- Keep access management in [Devices](0021-devices-and-guest-access.md) and deletion in [Inbox](0016-tv-inbox.md). Guest timeouts stay fixed. Retain the foreground-only receiver and Remote-only hardware volume behavior.

## Updates

Open **About & diagnostics → Updates** to check [GitHub Releases](0023-github-updates.md) for this device. The phone and TV each download their own signed APK and request local Android confirmation. Keep self-updates separate from ordinary Inbox files.

## Checks before shipping

On a physical TV and an emulator, change the busy default and compare two phones, the browser and TV Inbox. Test an idle-to-busy race and a paused video. Queue two items, override one player, change a default and confirm existing playback and queue choices survive. Verify that the next submission uses the new default. Rename the TV, reconnect and check trust. Clear website data and check sign-out, favorites and pairing. Hardware checks are pending.
