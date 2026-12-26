# ATVRelay design

Design decisions · 25 December 2026 · See the [implementation notes](../README.md) for current support.

Make it easy to send something to an Android TV or Google TV from the device where it was found. The TV keeps received items usable after the sender disconnects. A phone-dependent stream is an explicit exception.

## Decisions so far

| Topic | Agreed direction | Still open |
| --- | --- | --- |
| [1 · Transfer and discovery](adr/0001-http-inbox.md) | Send files, text and links **to the TV**. The TV page and Android client share one HTTP API. Use mDNS discovery, QR and manual address entry. | Resumable uploads and third-party API guarantees |
| [1a · Device pairing](adr/0003-device-pairing.md) | Trust or forget a native device. Guest QR grants an immediate temporary visit. The TV or a trusted phone can preapprove the next browser or approve a pending request. | Verify enrollment and reconnection across address changes. |
| [2 · APKs](adr/0002-apk-actions.md) | Standalone APKs only. **Send** saves the file. **Install** opens Android’s installer. After success ask Delete or Keep. The receiver also offers manual deletion. | Whether a future store release needs an installer-free TV build |
| [3 · Web video](#playback-routes) | Plan for URL handoff, phone-relayed web media and streaming a selected phone file. | Which sources can be recovered after a restart |
| [3.1 · Media discovery](adr/0004-web-media-discovery.md) | Start from a favorite site, Share or Paste. Browse in the Android sender's single-tab WebView. Detect videos per page. | Validate navigation and detection on representative sites. |
| [3.2 · Playback routing](adr/0005-playback-routing.md) | Prefer direct playback. Automatically fall back when the phone can help. Show the active route and allow per-video overrides. Offer Automatic, Ask before relay, Direct only and Through phone only. | Verify delayed approval for queued items and enforce each route restriction. |
| [3.3 · Phone relay](adr/0006-phone-relay.md) | Keep streaming and copying separate. Allow any phone internet connection, including mobile data, without an extra prompt. The TV must remain reachable locally. | Prove the proposed HTTPS range path, phone lock behavior and explicit copy option for non-seekable files. |
| [3.4 · Casting protocols](adr/0007-casting-protocols.md) | Use ATVRelay’s own [HTTP API](adr/0008-fcast-or-http.md) for playback, controls and the inbox. Defer FCast, Google Cast and DLNA. | Revisit only for a specific interoperability need. |
| [3.5 · Controls and queue](adr/0009-playback-controls-and-queue.md) | Persist the TV queue. Default to Add to queue when busy, with a selectable default and visible Play now. Authenticated browsers get the full remote and queue. Support volume from the phone, including physical keys where possible. | Verify volume routing and player-specific controls on real devices. |
| [4 · Players](adr/0010-player-selection.md) | Include Media3/ExoPlayer and mpv from the first release. Automatic fallback shows an indicator. Allow a selectable default and per-video override. External players are launch only. | Verify recovery, codecs and device performance on the Hisense. |
| [5 · Receiver availability](adr/0011-receiver-availability.md) | Open ATVRelay on the TV to receive. Foreground only, including while either built-in player is active. Defer background receiving. | Verify transfer interruptions and reconnect behavior on the Hisense. |
| [6.1 · App packaging](adr/0012-app-packaging.md) | Two standalone APKs in one shared Android project. The TV hosts the web client. Both GitHub builds can request their own updates. | Signing and release packaging |
| [6.2 · Technology stack](adr/0013-technology-stack.md) | Native Kotlin and Compose, Ktor/Netty, OkHttp, Room, DataStore and a bundled plain web page. Keep the project simple. | Verify embedded server and mpv integration on physical devices. |
| [6.3 · Android versions and licensing](adr/0014-android-versions-and-licensing.md) | Android TV 8.0 (API 26) and Android phone 10 (API 29) minimums. GPL-3.0-or-later for project code. | Verify dependencies, device support and release obligations. |
| [7.1 · TV home screen](adr/0015-tv-home.md) | Start receiving on launch. Focus Inbox. Keep recent items inside Inbox and a fresh guest QR visible on Home while ready, even with clients connected. Pair phones separately. | Check couch readability, scanning and D-pad navigation on the Hisense. |
| [7.2 · TV Inbox](adr/0016-tv-inbox.md) | One newest-first list with contextual actions. The TV user can delete one item or confirm Clear Inbox. No automatic expiration. | Verify focus and protection of new and in-use items during cleanup. |
| [7.3 · TV player and queue](adr/0017-tv-player-and-queue.md) | Both built-in engines share controls. Up shows controls, Down opens Up Next. Back closes one layer, then saves and exits without confirmation. | Check seeking, focus and resume on the Hisense. |
| [7.4 · TV-hosted browser page](adr/0018-browser-sender.md) | Send, Remote and Queue tabs. Start ordinary uploads immediately. Ask Send or Install for APKs. Switch to Remote after confirmed Play now. | Check browser paste, desktop drop, retries and visit expiry on the actual TV URL. |
| [7.5 · Android phone sender](adr/0019-android-sender.md) | Start in Browse. Show the video picker even for one result. Stay on the page after casting with a compact playback bar. Android Share opens the relevant choices. | Test detection, scroll restoration, share grants and time to first frame. |
| [7.6 · Phone and browser remotes](adr/0020-sender-remote-and-queue.md) | Tap a queued title for actions. Limit phone volume keys to the foreground Remote tab during an active session. | Verify volume routing on hardware and simultaneous edits across controllers. |
| [7.7 · Devices and guest access](adr/0021-devices-and-guest-access.md) | Confirm a pending browser on the TV or a trusted phone. Fixed two-minute invitation and request limits. Guest visits expire after two idle hours. Native trust lasts until forgotten. | Verify simultaneous decisions, revocation and expiration on devices. |
| [7.8 · Settings](adr/0022-settings.md) | Only the TV edits its permanent player and busy defaults. One busy default applies to all senders. The phone owns its web playback route. Explicit item actions take precedence. | Verify settings persistence and idle-to-busy races. |
| [7.9 · GitHub updates](adr/0023-github-updates.md) | Manual updates during private development. Plan to make the repository public once usable. Each app then fetches its own signed APK directly from GitHub Releases and requests Android confirmation locally. | Verify both upgrade orders, permission recovery and state preservation. |

The linked architecture decision records (ADRs) separate decisions from proposals. The [comparison with LocalSend, PlayBridge and other projects](comparison.md) includes the evidence behind the reuse decisions. No reference app is required to send a file to ATVRelay.

## 8 · First release and development plan

**Accepted.** Build and verify the TV and browser first. Add the native sender, phone relay and remaining features without waiting for milestone reviews. Dan gets both private test APKs together for a final check on his Hisense. Publication is a separate decision.

| Topic | Agreed direction |
| --- | --- |
| [8.1 · Scope and build order](adr/0024-first-usable-release.md) | The TV build is an internal checkpoint. Deliver one combined candidate after both apps and the hosted page are integrated. |
| [8.2 · Multi-agent development](adr/0025-multi-agent-development.md) | One lead owns integration and verification. Use up to two workers and independent review. Resolve routine issues within the team. |
| [8.3 · Acceptance checks](acceptance.md) | Exercise the real entry points, inject failures and report evidence by device. Reserve [one physical walkthrough](acceptance.md#final-hisense-walkthrough) for Dan. |

## How the parts fit

~~~text
Phone or desktop browser     Android share target or in-app browser
TV-hosted page               Native client with discovery
            │                          │
            └────── HTTP API ──────────┘
                        │
                Receiver on the TV
          session • trust • receipt
                        │
       ┌────────────────┼─────────────────┐
       ▼                ▼                 ▼
  TV inbox         Playback queue      Android installer
  Open / Download  Selected player     D-pad confirmation
  Play / Delete    Direct or relay     Success → Delete or Keep
~~~

Each submission describes **what** is being sent and **what the sender wants to happen**. A sender may ask for an action. Only the TV can authorize and execute it. Keep one inbox item and one receipt as it moves from upload to installation or playback. Opening a sent item later must work without the originating browser tab.

[ATVRelay's own updates](adr/0023-github-updates.md) are independent of the LAN inbox. Each GitHub build checks the public release on its own device. The phone's installer permission is used only for its own update. Neither device needs the other to be online.

### Playback routes

Keep two choices separate. **Who plays it?** The ATVRelay receiver or a compatible installed player. **Where do the bytes come from?** The origin, the phone or a completed TV copy. This makes it possible to add another player without duplicating file transfer.

| Requested route | How it works | Main tradeoff |
| --- | --- | --- |
| Direct URL handoff | Send the selected playable URL and metadata to ATVRelay. The TV fetches the media. | Prefer this when the TV can play independently. |
| Phone forwards web media | The paired phone opens authorized media requests and supplies the selected bytes. | Keep source credentials on the phone. The phone must stay reachable. |
| Phone streams a local file | The TV reads the selected file on demand. Use [byte ranges](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/Range_requests) for seeking when supported. | Quick start without a full TV copy. The phone and the file grant must remain available. |

Two useful variations are **copy then play** for offline viewing and **direct playback with occasional URL renewal** for expiring links. Treat these as combinations of existing operations. Do not add transcoding or screen mirroring to the initial scope.

The [routing preference](adr/0005-playback-routing.md) controls which paths are allowed for a video. The [phone relay proposal](adr/0006-phone-relay.md) describes which device opens each connection, how a seek works and what happens if the phone leaves. The TV owns the queue and playback position on both ATVRelay routes.

**One receiver per session.** A sleeping or temporarily unreachable ATVRelay TV should show as offline. On reconnect, read the [current playback state and queue](adr/0009-playback-controls-and-queue.md) before accepting new controls. [Other casting protocols](adr/0007-casting-protocols.md) are deferred.

### What a phone session changes

| What the sender has | What the TV can do | Can the phone leave? |
| --- | --- | --- |
| Direct MP4, HLS or DASH URL accessible independently | TV fetches the file or manifest and its media, audio and subtitle resources. | Yes, while the URL and related resources remain valid. |
| A web page containing a player | The inbox can offer Open. The Android sender's built-in browser can help the user identify a permitted stream. The receiver page cannot inspect an unrelated browser tab. | Yes, if the resulting media works directly on TV. |
| Short-lived signed media URL | Play directly until renewal is required. Ask the sender for fresh authorization if necessary, preserving position. | Possibly, until expiry. |
| Site requiring an authenticated phone session on each media request | For authorized sources only, the phone fetches the selected media and supplies those bytes over the paired connection. Keep cookies and account credentials on the phone. | No. Locking the screen, battery restrictions or changing networks can interrupt the relay. |
| A local video on the phone | Copy it into the TV inbox first or, later, stream bounded ranges of the selected file. | Yes after a completed copy. Live reads require the phone. |

An [Android share](https://developer.android.com/training/sharing/receive) typically gives us text or a file URI. Sharing a URL does not transfer an authenticated browser session. A URL or header that grants access is sensitive. Do not put it in the guest HTTP workflow, a log or another player's launch intent by default. A player can attach safe headers on a per-request basis with [Media3 data sources](https://developer.android.com/media/media3/exoplayer/customization). Any future relay must limit reads to the selected media, including permitted playlist children. Never expose a general URL proxy. DRM circumvention and protected-content extraction are out of scope.

### Selectable player

Ship [Media3/ExoPlayer and mpv](adr/0010-player-selection.md) as built-in players. Keep one TV queue and playback session during automatic fallback. Show which player is active and allow a per-video override. Launch compatible external players on request for eligible sources. Control that video in the external app.

### Receiver lifetime

The [TV receiver](adr/0011-receiver-availability.md) starts automatically on opening ATVRelay and stays available during built-in playback. Home, switching apps or launching an external player stops discovery and new requests. On return, reconnect trusted phones and restore the queue without replaying old commands. The [phone relay](adr/0006-phone-relay.md) should continue serving an active video while the phone screen is locked. Verify that behavior on hardware.

## Quality checks

Measure first connection, repeat send, time to receipt, retries and D-pad presses on the actual phone, desktop browser and Hisense. Compare the same signed test APK and authorized media across runs. Check loss of Wi-Fi, stale addresses, lost acknowledgements and process restarts. A retry must never start a second playback or installer prompt. Record handset, TV firmware, Android target and browser version with each result.
