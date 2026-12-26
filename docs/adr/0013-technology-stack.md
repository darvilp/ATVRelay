# ADR 0013 — Technology stack

25 December 2026 · **Accepted direction** · [Design overview](../architecture.md) · [Two APKs](0012-app-packaging.md) · [Android versions and licensing](0014-android-versions-and-licensing.md)

## Decision

Use native Kotlin for both Android apps, with a small Kotlin library for the HTTP contract. Package the browser UI as static files inside the TV APK. The TV remains the only authority for the inbox, active player and queue. No account, cloud service or separately deployed website is required.

Keep the first release simple. Prefer platform APIs and reuse the same libraries across both apps where practical. Add a module, framework or background service only when a specific feature or measured problem warrants it.

### Application structure

| Area | Choice | Reason |
| --- | --- | --- |
| Build | One Gradle project, Kotlin DSL, version catalog, `:tv`, `:phone`, `:protocol` | Keep native player binaries and Inbox installation in the TV APK. Both GitHub builds support [self-updates](0023-github-updates.md). Share protocol types and compatibility tests. |
| UI | Jetpack Compose and Material 3 on the phone, [Compose for TV](https://developer.android.com/training/tv/playback/compose) with TV Material on the receiver | Share Kotlin skills. Design touch and D-pad navigation independently, with visible TV focus and predictable Back behavior. |
| State | [ViewModels, coroutines and StateFlow](https://developer.android.com/topic/architecture/recommendations), simple constructor injection | Deliver updates to all screens from one state owner. Start without a dependency-injection framework. |
| Phone browser | Android WebView with AndroidX WebKit, Android Share and system file pickers | Follow the [discovery design](0004-web-media-discovery.md). Keep ordinary web browsing separate from the authenticated TV remote. |
| Storage | [Room](https://developer.android.com/training/data-storage/room) for receipts, inbox metadata, queue and resume positions. [DataStore](https://developer.android.com/topic/libraries/architecture/datastore) for settings. App-private files for uploads and downloads. | A queue edit or receipt can be committed transactionally. Media bytes stay out of the database. |
| Discovery and trust | Android NSD, QR and manual address, [Android Keystore](https://developer.android.com/privacy-and-security/keystore) for long-lived keys, authenticated TLS for paired connections | Reuse [pairing](0003-device-pairing.md) across transfers and controls. Keep device secrets local. |

### HTTP and browser UI

- **Inbound.** Start with [Ktor Server with Netty](https://ktor.io/docs/faq.html) on both devices. The TV serves the inbox, control API and web page. The phone serves only authorized media during active relay. Verify [TLS](https://ktor.io/docs/server-ssl.html) with Android Keystore keys, streaming uploads, memory use, startup and clean shutdown early. Keep the API independent of the server library.
- **Outbound.** Use OkHttp for the native API client, TV downloads and authorized upstream media fetches. [Media3 provides an OkHttp data source](https://developer.android.com/media/media3/exoplayer/network-stacks). Separate clients for public origins and trusted peers. Never share credentials across those boundaries.
- **Wire format.** Use versioned HTTP endpoints and JSON via Kotlin serialization. Stream file bodies directly. Use [server-sent events](https://ktor.io/docs/server-server-sent-events.html) for Now Playing and queue changes, with a fresh snapshot after reconnect. Use ordinary HTTP range reads for seekable files. Verify actual source capabilities before advertising seeking.
- **Web page.** Bundle HTML, CSS and plain JavaScript in TV assets. Use the same API for drag and drop, paste, upload progress, remote and queue. Keep all assets local. No separate web build, CDN, service worker or PWA requirement.

### Playback

Use **one Media3 MediaSession** for both built-in engines. ExoPlayer implements the player interface directly. Adapt libmpv through [Media3's player interface](https://developer.android.com/media/media3/session/player). The TV processes commands in order from the D-pad, phone and web. Commit each change once and publish the resulting state. Changing engines must preserve the queue and invalidate late events from the old engine.

Start evaluation with [libmpv-android 1.1.0](https://github.com/jarnedemeulemeester/libmpv-android/tree/v1.1.0), the [dependency used by Findroid](https://github.com/jarnedemeulemeester/findroid/blob/8bb21834948056e09228d1309c7463be1e73d3b5/gradle/libs.versions.toml). Findroid's [mpv player](https://github.com/jarnedemeulemeester/findroid/blob/8bb21834948056e09228d1309c7463be1e73d3b5/player/local/src/main/java/dev/jdtech/jellyfin/player/local/mpv/MPVPlayer.kt) demonstrates the adapter approach. The binding alone does not provide ATVRelay's queue, controls or network rules.

The [published archive](https://repo.maven.apache.org/maven2/dev/jdtech/mpv/libmpv/1.1.0/) lists native libraries for ARM32, ARM64, x86 and x86-64. The [library build](https://github.com/jarnedemeulemeester/libmpv-android/blob/v1.1.0/libmpv/build.gradle.kts) declares API 26 as its minimum. Its [licensing notes](https://github.com/jarnedemeulemeester/libmpv-android/blob/v1.1.0/README.md#licensing) distinguish the MIT wrapper from GPL-3.0-or-later bundled binaries. Check the TV operating system, native loading, [16 KB page compatibility](https://developer.android.com/guide/practices/page-sizes) and distribution obligations before pinning the dependency. The phone can have a different minimum API.

### First checks during implementation

1. **Network.** Pair real devices, open the TV page in an ordinary browser, transfer a large file and seek a phone video while controlling the TV. Check bounded memory, LAN permission denial, HTTPS identity checks, cancellation, Home and reopening. Never bypass TLS verification to make an engine work.
2. **Player.** Test both engines on a physical TV with authorized MP4, HLS and DASH. Confirm a single visible fallback with position and tracks preserved. Prove that mpv cannot make unchecked network requests for redirects, playlist children or sidecars. If a source cannot be safely opened by the other engine, keep the safe path or report the limitation.
3. **Regression.** Use JUnit for protocol, queue and retry cases, MockWebServer for controlled upstream responses and Android instrumentation for D-pad focus, Share, native playback and installer handoff. Test the actual TV-hosted page on phone and desktop browsers.

These checks remain planned. Source and archive inspection do not demonstrate runtime compatibility. No implementation has started.
