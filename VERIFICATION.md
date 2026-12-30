# ATVRelay build verification

## 0.1.11-dev

Both apps use version code 12. The [Android update](https://github.com/darvilp/ATVRelay/actions/runs/52116738109) required Gradle 9.6.0 and the [Kotlin update](https://github.com/darvilp/ATVRelay/actions/runs/51962908509) required at least 8.14. The new wrapper and its distribution matched Gradle’s published SHA-256 checksums. The modules use AGP 9.5.3 with built-in Kotlin, Kotlin 2.5.0 and compile SDK 37.1 for Compose. The target SDK remains 36. All 43 changed runtime artifacts matched their inventory hashes and declared Apache 2.0 in their Maven metadata.

All 101 repository tests passed (56 phone, 32 TV, 13 protocol), including the Chromium receiver and embedded-player checks and the 0.1.10-dev update fixture. Both apps built in debug and unsigned release configurations. The dependency inventories and debug APK audits passed.

### Automatic phone cache

The provider and emulator checks below ran on the feature build before the toolchain upgrade. The provider check used public, unencrypted test media. No accounts, production watch pages or third-party media files are included in the repository. The phone's detection and relay functions processed the downloaded manifests, selected child playlists and media URLs. These checks start at the media request, after browser navigation.

| Provider | Sample | What was checked |
| --- | --- | --- |
| Apple | [BipBop](https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_4x3/bipbop_4x3_variant.m3u8) and [advanced BipBop](https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_ts/master.m3u8) | Both HLS masters and children rewrote successfully. Cache checks used the basic media playlist. |
| Mux | [x36xhzz](https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8) and [test_001](https://test-streams.mux.dev/test_001/stream.m3u8) | Both HLS masters rewrote and selected a cacheable variant under a 234p ceiling. The second sample exposed a rejection of the legacy `EXT-X-ALLOW-CACHE:YES` tag. The parser now honors YES, rejects NO and still rejects HTTP `no-store`. |
| Google Shaka | Angel One [DASH](https://storage.googleapis.com/shaka-demo-assets/angel-one/dash.mpd) and [HLS](https://storage.googleapis.com/shaka-demo-assets/angel-one-hls/hls.m3u8) | Manifest rewriting and 144p video samples. DASH and fragmented MP4 HLS skip phone caching. |
| MDN | [Flower](https://interactive-examples.mdn.mozilla.net/media/cc0-videos/flower.mp4) | The MP4 matched the source byte for byte after relay and phone caching. |

A temporary JVM test used a pinned HTTPS relay with a temporary identity, the receiver cache client and phone cache sessions. It held the third segment of each short MPEG-TS replay until the receiver requested completion. The first two were readable beforehand. Each segment was fetched once. Preparation returned 202 then 200, completion returned 202 then 204, and cancellation returned 204. MDN completed during preparation. Unexpected paths, query strings and nonempty POSTs returned 403.

A separate loopback HTTP adapter let FFmpeg read the relay responses for the three MPEG-TS samples, MDN, and both Google samples. The first 12 decoded video frames matched between relay and cache for each of the four cacheable samples. This short test used selected renditions and shortened media playlists. It does not establish full-episode playback, audio sync, or live-site compatibility. The [acceptance checklist](docs/acceptance.md) covers paired devices, Stop and remote overrides.

On a software-only Android 10 x86 emulator, an instrumentation runner submitted items to the debug receiver and hosted a pinned relay with the phone cache code in the same emulator. It replayed the downloaded samples with shortened manifests and monitored the current item ID, active output and advancing position. ExoPlayer produced output on Mux MPEG-TS HLS and Google fragmented MP4 HLS. The first run failed to establish playback for MDN, Google DASH or the two forced cache cases. The device logged a TLS handshake timeout and a System UI stall. The runner bypassed pairing, the phone UI and live site navigation. Physical TV playback remains unverified.

A repeat used a smaller emulator display and first exercised the local HTTPS handler. The initial POST took 8.8 seconds and the next took 0.95 seconds. The receiver kept its normal timeouts. MDN then played through the relay. After deliberately failing Direct and returning 422 from the ordinary relay, both Mux cases reached active ExoPlayer output with segment three still blocked. For Apple BipBop the runner also returned 422 on the progressive read and released the final segment only after `/cache/finish`. The TV waited for 204 and then produced output on the same queue ID on both attempts.

The first shortened DASH fixture retained an empty adaptation set after removing unused qualities. Media3 rejected it while creating a track group. Removing that empty group from the fixture made both repeat attempts pass. The TV read bytes 0–1071 and 1072–82253 and showed advancing output. No DASH parser change was required. These checks cover startup only. Device performance will vary.

## 0.1.10-dev

Both apps use version code 11. Update both devices for progressive caching and longer waits on cache seeks. The release workflow separately checks signing and the published update feed.

### Progressive phone cache

Both apps built in debug and unsigned release configurations. The two dependency inventories and both debug APK audits passed. All 92 repository tests passed across phone (52), protocol (13) and TV (27), including the Chromium transfer test. The updater test used the saved 0.1.9-dev release feed.

- Controlled phone tests held an MP4 response open after the startup buffer. They checked reads across the moving boundary, full-length range headers, suffix and forward seeks, changed validators, early EOF, cancellation and complete-file fallback. Playlist tests checked quality selection, seek priority, opaque segment names, quota failure after startup, and refusal of live, encrypted, private and unsupported resources.
- A separate loopback experiment used a locally generated 24-second H.264 clip with silent AAC. A temporary HTTP harness served the phone cache reader to FFmpeg. With the fast-start MP4 stalled at 2 MiB and HLS stalled before segment four of six, the client decoded 12 frames from each. The MP4 with metadata at the end waited for completion. After the source resumed, all 576 decoded video frames from each path matched the original frame checksums.
- The loopback experiment covers the cache reader. It does not exercise Android foreground service transitions, real-device HTTPS playback, live websites or the Hisense. See the [device checks](docs/acceptance.md#embedded-player-and-explicit-cache).

## 0.1.9-dev

Both apps use version code 10. Update both devices for embedded playback and the new player controls. The release workflow verifies signing and the public update feed separately.

### Embedded player and phone cache

Both apps built in debug and unsigned release configurations. All 82 tests passed across phone (42), protocol (13) and TV (27), including the loopback HTTP/HTTPS integration run. Both runtime dependency inventories and debug APK audits passed.

- The receiver tests verified a rejected playlist can progress from direct playback through the phone to one embedded session. They also covered forced routes, protection errors, startup timeout, owner checks, duplicate commands and omission of watch URLs from receipts and saved queue data.
- The Chromium test loaded local fixtures on distinct intercepted HTTPS origins. It checked a real canvas-backed video, pause, play, volume, unmute, a removed iframe, an obstructed player, competing players and scrolling. A WebView without document-start support has a pointer fallback for other origins.
- On an Android 10 x86 emulator, the TV app opened a controlled page with a same-origin frame and a three-second silent video. The receiver reported playback, unmuted the element, paused, sought to 1,300 ms and resumed. Switching to the full page and back preserved playback. Android PixelCopy captured visible color bars during playback, pause, full-page view and refocus. Back returned to the receiver. A separate phone instrumentation run tapped the picker, Embedded player, Show full page, Pause and +10. A simulated receiver verified the command values and unchanged target ID.
- Temporary MP4 tests covered byte identity, HTTP range delivery, cancellation, cleanup, quotas and invalid responses. Cache-limit tests checked decimal GB conversion beyond 2 GB and preserved an active file when the limit was reduced. The settings dialog still needs a device check. Locally generated H.264 files with and without AAC exercised normal and fast-start layouts. The cache rejected fragmented MP4.

The emulator runs exercised each app separately. Live site compatibility, physical TV rendering, cross-origin controls on Android System WebView and end-to-end cached playback between two real devices still need device testing. See [acceptance checks](docs/acceptance.md#embedded-player-and-explicit-cache).

## 0.1.8-dev

Both apps use version code 9. Update both devices for **Play page on TV**. The checks below cover the development builds before publication. The release workflow separately verifies signing and the public update feed.

### Site player

Debug and unsigned release builds succeeded for phone and TV. All 64 local tests passed. The receiver integration test paired a client over HTTPS, checked that only a paired client can open a page, rejected unsafe addresses and confirmed that replaying the same operation launches once. The site URL stayed out of the command response. Both debug APKs passed the package audit.

A browser check at 960 × 540 loaded a watch page with an embedded player. The site requested child playlists after fetching a master that was unusable by the native HLS parser. Media was blocked during that check. That verifies page and playlist loading only.

A temporary instrumentation test ran a development TV build on an Android 10 x86 emulator with WebView 74. It opened the site player through the receiver, then supplied an offline page with a cross-origin iframe and a silent synthetic 160 × 90 WebM video. The first run sent OK before the frame was ready. The rerun waited for the embedded page to signal readiness. The receiver’s D-pad moved the pointer and started fullscreen playback. The video reported 0.82 and 2.52 seconds with playback active. Back exited fullscreen, then closed the page and returned to Ready. The test used a fixture WebView client and the receiver’s key handler. It did not exercise live site networking, a physical phone or TV, or background cleanup. The final lifecycle and browser-dialog changes were checked by rebuilding and running local tests.

### Playlist handling

The Media3 1.8.0 HLS parser classified synthetic HTML and a playlist with no usable tags as malformed manifests (3002). A local check passed simulated HTTP errors to both the default Media3 load policy and the TV’s policy. At the second load failure the default returned a one-second delay for 415, 422 and 503. The TV stopped for 415 and 422 and kept the delay for 503.

Both apps built in debug and unsigned release configurations. All 63 tests passed, including phone response handling, late browser request details, TV route limits, the browser transfer test and the saved public 0.1.7-dev updater feed. Both debug APKs passed the package audit. The fixtures do not establish what a particular site returned to a physical device. End-to-end playback on a TV still needs testing.

## 0.1.7-dev

Both apps use version code 8. The phone adds connection diagnostics. TV behavior is unchanged.

### Phone connection diagnostics

Both apps built in debug and unsigned release configurations and both debug APKs passed the package audit. All 57 tests passed. These included a direct check of the TV receiver’s public info response over HTTPS before pairing, the Chromium guest flow and the updater against the saved 0.1.6-dev release feed.

On an Android 10 emulator, the phone opened **Choose TV → Connection diagnostics** and checked a synthetic receiver through the emulator’s host alias. The phone reported Wi-Fi and a matching subnet. Discovery had no entry for the fixture. The check still reached both ports, completed TLS and verified the info response. The fixture recorded zero application bytes on 8844 and a single `GET /v1/info` on 8845 without an authorization header or cookies.

After the fixture stopped, **Run again** reported both ports refused. A manual Connect attempt to the stopped receiver moved Diagnostics above the pairing controls. [The failed address and network snapshot appeared in Diagnostics](docs/screenshots/connection-check.png). Clear removed the snapshot and events. The emulator used a development build before the final pairing error wording change. Its timings do not represent device performance.

The physical Android 17 permission path, saved-TV recovery across a real Wi-Fi interruption and sharing to another app still need device testing.

## 0.1.6-dev

Both apps use version code 7. This release adds recent pages on the phone. The TV app has no functional changes.

### Phone history

The debug and unsigned release phone builds succeeded. All 19 phone tests passed, including bounds, recency, URL filtering, saved data recovery and the order of WebView error callbacks.

On an Android 10 emulator, a temporary test loaded a synthetic episode page through Browse, followed by an in-page episode change. Recent pages contained both episodes in reverse order and excluded an embedded frame, a token-bearing query and an error page from a local HTTPS server. WebView reported the HTTP 404 before the page-start callback.

After a process restart, [Browse showed the saved pages](docs/screenshots/recent-pages.png) without opening a site. Tapping the older episode loaded it once and moved it to the front without duplication. The test then invoked the browser controls directly to check individual removal, disabling and re-enabling history and clearing website data. Physical phone testing is pending.

## 0.1.5-dev

Both apps use version code 6. The following checks cover local builds before publication. The [release workflow](https://github.com/darvilp/ATVRelay/actions/workflows/android.yml) checks the signed APKs and tests the public update feed separately.

### Embedded video discovery

On an Android 10 phone emulator, a temporary test opened the Phone activity and loaded an offline page through Browse. A player in a cross-origin iframe triggered a synthetic HLS request on a third host. The WebView supplied the frame URL as the referrer, which the old filter would reject. Videos showed one HLS entry with the exact playlist path and encoded query. The retained frame referrer contained only its origin. The test used a scripted Play action and inspected the app's video list. It did not test a physical tap, a public website or playback on a TV.

### Reconnection

Both apps built as debug and unsigned release APKs. Both debug packages passed the APK audit. All 46 tests passed, including Chromium against the local receiver and the updater against a snapshot of the public 0.1.4-dev release feed.

The saved-address test provides discovery results before a retry. It skips duplicate, current and non-LAN addresses, ignores missing and mismatched certificate pins, and retains the paired identity when moving to a matching address. The Android discovery callback timing, Retry button and automatic recovery after a Wi-Fi interruption still need physical testing.

### Phone D-pad

Both debug and unsigned release variants built. Both debug APKs passed the package audit. The local tests passed, including a paired HTTPS client that sent each button twice with the same operation ID. The receiver dispatched each button once. The test rejected an unauthenticated client, a browser guest, conflicting replays and invalid keys.

On an Android TV 10 software emulator, the TV debug app accepted a disposable paired test client. With no media playing, two Right taps moved focus from Inbox to Devices. OK opened Devices. Back returned Home with Devices focused. A second Back kept the receiver open. The client then revoked its pairing. This used the receiver's HTTPS API. The phone touch layout, playback navigation and physical TV still need hands-on testing.

## 0.1.4-dev

The [Android workflow](https://github.com/darvilp/ATVRelay/actions/workflows/android.yml) builds both apps at version code 5. The signing job checks the persistent certificate and creates the checksum file. After publication, the read-only verification job checks the public Development feed using the updater’s own selection code. It tests both app roles, exclusion on Stable and suppression of the already-installed version.

The local debug and unsigned release builds succeeded. All 40 offline tests passed, including the Chromium browser test against the real receiver API. The separate feed test runs only with a published release fixture. Both debug packages passed the APK audit.

The synthetic MP4 and MKV each have two AAC tracks and eight embedded caption cues. A desktop FFmpeg check decoded a frame after a seek in each file. The TV request tests substitute a synthetic origin for the network. They check redirects, range offsets, caption bytes and phone credential scope. They do not exercise a phone's Android file provider, a real TV decoder or the Android installer.

An Android 10 software emulator opened the TV app on a previous test build but stalled during receiver startup on a repeat run.

On a physical Android 17 phone with Nearby devices denied, manual IP and QR timed out before TV approval. The same phone's browser could reach the secure listener on an Android 10 TV. Allowing Nearby devices in Android settings restored discovery and pairing on 0.1.4-dev. This verified the settings workaround on the released build. The successful pairing method was not recorded. The updated permission screen, both pairing methods and playback still need testing on the next build.

During a separate outage with Nearby devices allowed, the same phone's browser could reach neither TV port. Another computer received HTTP 200 from both info endpoints while the receiver was in the foreground. Manual pairing stopped at the initial connection probe. The cause of that device-to-device connectivity failure is unknown.

Use [the device checks](docs/acceptance.md#diagnostics-and-in-place-update) to test a signed upgrade from 0.1.3-dev and verify a retained pairing.

## 0.1.3-dev

[Release](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.3-dev) · [Build and tests](https://github.com/darvilp/ATVRelay/actions/runs/51899090665) · [Signing checks](https://github.com/darvilp/ATVRelay/actions/runs/51899090665/job/160462463005) · [Certificate fingerprint](signing-cert.sha256)

The workflow built version code 4 for both apps, verified the dependency inventories and ran the JVM and browser tests. Both release APKs matched the pinned signing certificate. The public downloads matched the signing job, the GitHub asset digests and the published checksum file.

| File | Application ID | Minimum API | SHA-256 |
| --- | --- | --- | --- |
| ATVRelay-TV.apk | `dev.atvrelay.tv` | 26 | `310602f86fc483ae0ee00a0d61bd41a413a7a9e7485e8cb1ee8d225ba96f1b6b` |
| ATVRelay-Phone.apk | `dev.atvrelay.phone` | 29 | `37f13be1b8070355e56a975668c8d1b51614de3d1e341b12980d743e27898898` |

The public feed included the prerelease and its version code. The selection code picked the right asset for both app roles from version code 3, suppressed it at code 4 and excluded it on Stable.

## Reproduce the checks

Follow the [build instructions](README.md#build-and-test) to set up the Android SDK and browser test dependencies. From the repository root, run the following with `ATV_CHROMIUM` set to the browser executable.

~~~sh
./gradlew -I tools/inventory.gradle :phone:runtimeInventory :tv:runtimeInventory
./gradlew :phone:assembleDebug :tv:assembleDebug
ATV_BROWSER_TEST=1 ./gradlew testDebugUnitTest
tools/check-apks.sh
~~~

To exercise the media request tests with the full synthetic clip, run `tools/playback-sample.sh` first and set `ATV_SAMPLE_DIR` to the absolute path of `build/playback-sample` during the test run. Use a clean build or `--rerun-tasks` when changing fixture directories. With no fixture directory, the tests use small deterministic byte arrays.

To check a release, download both APKs and the checksum file to a dedicated directory. Run the APK audit from the corresponding Git tag.

~~~sh
(cd /path/to/downloads && sha256sum --check SHA256SUMS.txt)
tools/check-apks.sh /path/to/downloads
~~~

## What the checks cover

- The diagnostics tests check bounded storage, clearing, relative timestamps and exclusion of raw exceptions. The certificate test checks clock skew on new local identities.
- The receiver tests exercise one-use guest admission, idle expiry, native revocation, duplicate and conflicting item requests, lost responses, receipt ownership, interrupted uploads, staging, deletion and a local path injection attempt.
- The media tests exercise playlist parsing, constrained relay references, byte-range handling, static DASH templates, queue ordering, stale commands, two audio tracks, resume keys, privacy on persistence, container checks and fallback limits.
- The network and updater tests exercise private and special-use destination filtering, literal address rejection, release channel selection and version ordering and APK role separation.
- The integration test opens a real Netty HTTP listener and TLS listener on loopback, using the TV's actual API, HTML, CSS, JavaScript and disk-backed Inbox. The test host substitutes Android UI, player and installer callbacks. It does not execute APK installation or decode video. The TLS test checks a matching code, a single simulated approval, replay of the original request, authentication, revocation and rejection of a stale poll. Browser tests use the URL encoded in the guest QR. The test never needs external content.
- The APK audit checks the signing certificate, size alignment, manifest permissions and launchers, archive integrity, required classes and native libraries. It compares the web files inside the TV APK directly with source. The TV contains mpv on four ABIs. The phone omits mpv.

## Previous builds

### 0.1.2-dev

On a software-emulated Android 10 device, long-pressing a video with no paired TV copied the complete URL, including encoded query parameters. A normal tap should still select the video.

A controlled HTTPS server returned HTTP 408 once for each pairing step. The client repeated each interrupted request once with the same data and reached authenticated state. This test does not establish why pairing failed on a physical TV.

### 0.1.1-dev

[Release](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.1-dev) · [Signing run](https://github.com/darvilp/ATVRelay/actions/runs/51891750428)

This is the first release signed with the persistent certificate. The hashes below apply to the release downloads.

| File | SHA-256 |
| --- | --- |
| ATVRelay-TV.apk | `74370b37846518465c63153e2ba5d29133bf661800630cf1633f22daa5386ad4` |
| ATVRelay-Phone.apk | `0b306687fad6eebedfa599da9a4ae72be5dcfd570ac6e6be0dfb30cb510ebda2` |

A physical TV test confirmed browser-based APK installation and message delivery. Native pairing by QR and manual IP failed before the approval prompt. In an emulator, the receiver responded to a repeated pairing request with an approval code. A subsequent poll timed out. See the later physical pairing result under 0.1.4-dev.

### 0.1.0-dev

The release used a debug signer. See the [migration instructions](README.md#updating) before installing a signed upgrade. On an Android 10 TV emulator the receiver reached its home screen and the guest QR decoded correctly. Starting the phone app on a TV emulator does not establish physical phone support.

## Remaining hardware checks

Follow the [device walkthrough](docs/acceptance.md#device-walkthrough). Test both pairing methods separately, forgetting the device on each side between runs. Verify matching codes, a single approval prompt and automatic reconnection. Check playback, subtitles, audio tracks, phone lock, installer cancellation and update recovery on real devices.

The initial sender handles ordinary HTTPS media requests and recognizable page sources. It has no site-specific URL renewal, DRM bypass or general blob extraction. Expired media may need selection again. Live DASH stays direct. Advanced DASH layouts and non-seekable phone sources can require direct playback or a deliberate copy. mpv uses recognized standalone containers and seekable inputs. ExoPlayer handles manifests and sidecars. External launching uses a restricted set of standalone sources. No platform parity or unattended update support is implied.
