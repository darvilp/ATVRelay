# ADR 0008 — First-class HTTP playback and deferred FCast support

25 December 2026 · **HTTP API accepted and FCast deferred** · Event delivery proposed · [Casting destinations](0007-casting-protocols.md) · [Phone relay](0006-phone-relay.md)

## Decision

ATVRelay’s own HTTP API covers playback, the queue, controls and current state as well as the inbox. Both the paired phone and the TV-hosted browser page use it within their respective permissions. The complete ATVRelay playback workflow must work with FCast disabled. The choice of how media bytes travel is separate.

**Defer FCast in both directions.** Leave FCast discovery, sending, receiving and FCompanion out of the first release. Reconsider when there is a specific app, receiver or measured relay problem to address. [Google Cast and DLNA are also deferred](0007-casting-protocols.md).

## What changes for the user?

Suppose episode A is playing. A viewer adds B from the phone, pauses with the TV remote, then reopens the phone app. Both designs can show the paused position and B exactly once. The difference is how much of that conversation other apps already understand.

| Task | Shared ATVRelay HTTP API | FCast |
| --- | --- | --- |
| Discover and reconnect | Reuse the TV address, pairing and revocation already needed for transfers. | Standard discovery, QR and version negotiation. [v4 TLS](https://docs.fcast.org/protocol/v4/#security) authenticates the receiver. The TV still needs a way to authorize or forget a sender. |
| Play, seek and follow D-pad changes | Send commands and subscribe to TV state changes. | Standard playback commands and status updates. A compatible sender can function as a remote. |
| Add B while A plays | Use a stable item ID, operation receipt and TV queue. | [v3](https://docs.fcast.org/protocol/v3/) supports playlists and item selection. [v4](https://docs.fcast.org/protocol/v4/) adds editable queues, track changes and synchronization among connected senders. Both designs need a strategy for a lost acknowledgement. |
| Stream a phone file | The proposed HTTPS approach requires the TV to open a connection back to the phone. | [v4 FCompanion](https://docs.fcast.org/protocol/v4/#fcompanion) lets the TV request byte ranges over the connection the phone already opened. Useful if the return connection is blocked. |
| Relay a session-bound web video | The phone fetches permitted upstream resources, handles renewal and maps playlists. | The SDK's [companion sources](https://github.com/futo-org/fcast/blob/f5a029b3f147d37515711c4b1d0e97a3ab01cac3/sdk/sender/fcast-sender-sdk/src/device.rs#L441-L466) are paths, file descriptors or in-memory bytes. Authenticated live fetching and adaptive playlist handling still need work. |
| Send from an ordinary browser or deliver an APK | Already covered by the inbox. | A separate HTTP inbox is still needed. FCast defines neither the browser upload workflow nor installation consent. |

For a direct URL, the TV fetches the same media with either control protocol. Codec support, image quality and startup reliability depend on the actual receiver, source and player. Choosing FCast alone will not make an unsupported video decode or give us control over an external player.

## Proposed HTTP interaction

1. Reuse the [item submission and receipt](0001-http-inbox.md) for Play now or Add to queue. The TV owns the only queue. Both the D-pad and authorized phone commands drive the same player. [Media3 sessions](https://developer.android.com/media/media3/session/control-playback) can expose the player's state on the TV.
2. Use explicit commands such as Pause, Resume and Seek to position. Include the target item and an operation ID. Reject stale commands after the queue advances. A repeated request cannot toggle pause twice or insert B again.
3. When opening Now Playing, get a snapshot with queue revision, item ID, position, speed, state, available tracks and active route. Send subsequent changes over one [HTTP event stream](https://developer.mozilla.org/en-US/docs/Web/API/Server-sent_events/Using_server-sent_events) while the remote is open. Advance the visible clock locally between updates. Reconnect with a fresh snapshot, never by resending Play. Authenticated browsers share the playback queue. Exclude credentials and private transfer information.

This also gives the TV-hosted page an ordinary browser-compatible control path. Keep remote control separate from the endpoint that carries media bytes. See [playback controls and queue management](0009-playback-controls-and-queue.md) for the proposed user interactions.

## Source and package checks

- The [Android receiver release 2.1.5](https://github.com/futo-org/fcast/blob/android-v2.1.5/receivers/android/app/src/main/java/com/futo/fcast/receiver/models/Packets.kt#L23) and the [standard Android source inspected](https://github.com/futo-org/fcast/blob/f5a029b3f147d37515711c4b1d0e97a3ab01cac3/receivers/android/app/src/main/java/com/futo/fcast/receiver/models/Packets.kt#L23) declare protocol **3**. The [sender's feature checks](https://github.com/futo-org/fcast/blob/f5a029b3f147d37515711c4b1d0e97a3ab01cac3/sdk/sender/fcast-sender-sdk/src/fcast.rs#L2605-L2616) require v4 for FCompanion, editable queues and changing tracks. We could choose v4 for our own pair by implementing the receiver side. Older peers would still need a reduced feature set.
- Inspected the published [Android sender 0.6.1 AAR](https://repo.maven.apache.org/maven2/org/fcast/sender-sdk/0.6.1/) in memory. It contains FCast and Chromecast device classes, queue and track operations, companion sources and native libraries for four ABIs. The [SDK documents partial Google Cast support](https://docs.fcast.org/sdk/) for the Default Media Receiver. Verify discovery, load, pause, seek, stop and reconnect on actual devices. Do not assume parity with Google's SDK.
- The sender SDK and protocol crates inherit the [MIT workspace license](https://github.com/futo-org/fcast/blob/f5a029b3f147d37515711c4b1d0e97a3ab01cac3/Cargo.toml#L56). Keep notices and review bundled dependencies. The separate [receiver core](https://github.com/futo-org/fcast/blob/f5a029b3f147d37515711c4b1d0e97a3ab01cac3/crates/receiver-core/Cargo.toml#L5) declares GPL-3.0-only. The [experimental Android build](https://github.com/futo-org/fcast/tree/f5a029b3f147d37515711c4b1d0e97a3ab01cac3/receivers/experimental/android) uses GStreamer. Adopting either deserves a separate receiver and licensing decision.

## When to reconsider FCast

Add **sending** if someone wants to cast from ATVRelay to a PC running the [FCast desktop receiver](https://fcast.org/). Add **receiving** if someone wants to cast from Grayjay directly to ATVRelay on TV. Keep that permission limited to playback. Never grant inbox, guest approval or installer privileges from an FCast connection. Do not expose private media addresses or downgrade a trusted v4 session to plaintext.

Consider FCompanion as an optional media transport only if blocked TV-to-phone connections prove a real problem and it works without a second pairing flow or queue. Run the A/B episode scenario above on a physical TV and an emulator with FCast disabled, a lost reply, a second remote and a phone restart. Compare any proposed addition against that baseline, including a blocked reverse connection for phone files. Measure time to first frame, D-pad response on the phone, seek delay, duplicate actions and reconnect prompts. No device or playback test has been run for this comparison.
