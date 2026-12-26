# ADR 0024 — First usable release and build order

25 December 2026 · **Accepted** · [Design overview](../architecture.md) · [Development roles](0025-multi-agent-development.md) · [Acceptance checks](../acceptance.md)

## One final handoff

Work through steps 0–5 autonomously. The team builds, tests, reviews and fixes each increment. Keep moving on the remaining work if a device is unavailable. Record the missed check and exercise the same behavior at the closest available level. Give Dan the [combined private candidate](../acceptance.md#candidate-handoff) for final hardware testing. No intermediate build requires Dan to install anything or sign off.

## First internal checkpoint

Start with a private **TV APK that works from a phone or desktop browser**. From the couch, open ATVRelay, scan the QR, paste a playable link and press **Play now**. From the desk, drop a signed standalone APK and choose **Send** or **Install**. Both journeys should survive a lost acknowledgement without duplicating the action.

This isolates the listener, browser, receipt, storage, D-pad, installer and playback before WebView discovery, native pairing and phone relay enter the picture. Both [ExoPlayer and mpv](0010-player-selection.md) belong in the first playback build. Use available Android devices and emulators early. Reserve Hisense-specific checks for final acceptance if the team lacks access.

## Build in small, demonstrable steps

| Step | What we build | How to tell it works |
| --- | --- | --- |
| 0 · First round trip | Set up [the three modules](0012-app-packaging.md#keep-the-project-small), distinct app IDs and test signing. Start the foreground receiver. Serve a minimal page from the TV using one [guest visit and submission contract](0001-http-inbox.md#proposed-api-shape). | Scan the TV QR in an ordinary phone browser. Send one line of text. See one receipt on the phone and one persisted row on the TV. Lose the response and retry. Still one row. |
| 1 · First video | Hand off an authorized direct HTTPS MP4. Add both engines behind the same player controls. Add a second item, basic queue persistence, browser and D-pad control. | Start A, queue B, pause, seek and resume. Close the browser. A continues and B starts once. Check both engines, then force one safe fallback. |
| 2 · First private TV build | Add QR and typed-address access, Allow next connection, revocation, progress, cancellation, Inbox actions and [standalone APK installation](0002-apk-actions.md). Include direct HLS and DASH samples, track choice, sidecar captions and public file download. | Play a video from a pasted URL. Drop a test APK on a PC. Confirm Send leaves it available after disconnect and Install asks locally exactly once. Cancel and retry from the stored file. |
| 3 · Two-app trial | Pair the Android app, remember or forget a TV, approve a pending PC, accept Android Share and browse from a favorite in the [single tab](0004-web-media-discovery.md). Include the shared remote and queue. | Browse from a top-level site to episode A, play it, go back and queue B without losing the page. Reopen both apps, reconnect without another pairing prompt and restore the queue stopped. |
| 4 · Daily-use candidate | Add [phone streaming and relay](0006-phone-relay.md) in increasing order of complexity. Start with a selected seekable phone file, then authorized web byte ranges, then adaptive media. Show route and engine separately. | Stream and seek without leaving a saved copy. Explicitly copy and disconnect. Force an authorized phone fallback on a controlled site, then disconnect the phone. Preserve the queue and offer recovery. |
| 5 · Combined private candidate | Finish the agreed controls, settings, external launch and error paths. Exercise independent [self-updates](0023-github-updates.md) against controlled responses. Check both test-signed APKs, matching source, licensing and notices. | Repeat the [acceptance checks](../acceptance.md) on the exact combined build. Fix regressions, get an independent review and provide both APKs and the results together for final hardware testing. |

## Address expensive risks early

- **Player loading.** During the first browser work, try both engines against the same local test clip on an available Android target. Check ABI, native loading, decoding, seeking and audio. A native loading failure is a reason to revisit the dependency immediately.
- **Network boundaries.** Confirm that each engine uses the permitted media path for redirects, playlist children and sidecars before enabling it for a network source. If a route cannot enforce those rules, offer a supported path or a clear error. Avoid automatic engine or route loops.
- **Relay reachability.** As soon as native pairing works, try one authenticated TV-to-phone range read with the phone locked. Find out whether the LAN and phone lifecycle allow it before generalizing to playlists. Keep normal direct playback usable independently.

## Scope limits

An early private build may expose a subset of actions. Hide unavailable actions and record what remains. Keep consent, isolation of guest data, safe public downloads, private staging and retry safety in the first build that uses each operation.

Keep [FCast, Google Cast and DLNA](0007-casting-protocols.md), background TV receiving, split APKs, transcoding and broad site-specific extraction outside this plan. Do not claim universal site coverage. Public distribution requires a separate decision after physical acceptance and a signing, licensing and update review.
