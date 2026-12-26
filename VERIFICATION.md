# ATVRelay build verification

## Pairing and clipboard checks for 0.1.2-dev

On the Hisense, the tester reported that browser-based APK installation and a remote message worked. Both the Pair phone QR and manual IP failed before any TV approval prompt. Streaming remains untested on this device. The browser connects to HTTP port 8844. Phone pairing uses HTTPS port 8845.

On a software-emulated Android 10 TV with the earlier debug receiver, the first synthetic HTTPS pairing POST returned HTTP 408. Repeating the request produced a pending code and a TV prompt. A separate harness loaded the signed 0.1.1-dev phone APK's network code on the emulator, verified the TV pin and matching code, and polled once successfully before a subsequent timeout. This does not establish the cause on the Hisense or verify a full pairing.

For a device retest, keep the TV app open. Try each pairing method separately, forgetting the phone on both devices between runs. Check for matching codes, a single prompt, successful approval and automatic reconnection. Record the exact new error if pairing fails. The phone retries a transient failure once with the same request ID or pending credential.

In **Browse**, open a test video such as `https://media.example.org/clip.mp4?token=demo%2B1&x=2`. Long-press its row in **Videos** without connecting to a TV. Paste into a text field and compare the complete URL, including the encoded query. Check that an ordinary tap still selects a video.

## Persistent signing for 0.1.1-dev

### Private prerelease

[Release run 51891750428](https://github.com/darvilp/ATVRelay/actions/runs/51891750428) published [v0.1.1-dev](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.1-dev) from `ee62cba`. Both downloaded assets passed the APK audit and matched the persistent signer. Compared with the earlier test artifact, only the embedded Git revision and signature metadata changed. Use the digests below for the GitHub release downloads.

| File | SHA-256 |
| --- | --- |
| ATVRelay-TV.apk | `74370b37846518465c63153e2ba5d29133bf661800630cf1633f22daa5386ad4` |
| ATVRelay-Phone.apk | `0b306687fad6eebedfa599da9a4ae72be5dcfd570ac6e6be0dfb30cb510ebda2` |

### Earlier Actions artifact

[Run 51887272259](https://github.com/darvilp/ATVRelay/actions/runs/51887272259) built commit [a51fcdb](https://github.com/darvilp/ATVRelay/commit/a51fcdb5b0e98e6c8fb0be8626549e7a8b6b1a0e) on 26 December 2026. The build, JVM tests, browser transfer test and [signing job](https://github.com/darvilp/ATVRelay/actions/runs/51887272259/job/160422269910) passed. Publication was skipped.

Download [ATVRelay-signed](https://github.com/darvilp/ATVRelay/actions/runs/51887272259/artifacts/17889010546) while available. GitHub set its expiry to 9 January 2027 UTC. For a newer build, follow the [download instructions](README.md#try-the-private-build). These file hashes apply only to this run.

| File | SHA-256 |
| --- | --- |
| ATVRelay-signed.zip | `aa608cf4edf5eff9f31fee6062156dff5c68cf2e61bf36488d6660ab3c6d92eb` |
| ATVRelay-TV.apk | `476c326f4e66fd512fe73b6efc907639fb20e6e0d6e50ff9508c24bc987829e1` |
| ATVRelay-Phone.apk | `97193a55cd3c477e7e25d2ff0f4799c904eda09ff8e39c518c6ffb75cc1a577b` |

GitHub's artifact digest matched the upload log. Before upload, the signing job verified both non-debug APKs against the [pinned certificate](signing-cert.sha256) and checked `SHA256SUMS.txt`. A separate local audit found matching APK hashes and the same certificate. Both apps report version code 2. Device installation and in-place upgrades with this key still need testing.

To check a download from this run, compare the ZIP hash above, extract it to a new directory and run these checks from the corresponding source checkout with Android build tools installed.

~~~sh
(cd /path/to/extracted && sha256sum --check SHA256SUMS.txt)
tools/check-apks.sh /path/to/extracted
~~~

## Historical debug builds of 0.1.0-dev

The GitHub prerelease and the local test build used different debug keys. Neither can upgrade in place to the persistent signer. See the [migration instructions](README.md#try-the-private-build) before uninstalling. The hashes, browser tests and emulator observations in this section apply to the **local debug build** only.

| APK | Application ID | Minimum API | Target API |
| --- | --- | --- | --- |
| ATVRelay-TV.apk | `dev.atvrelay.tv` | 26 | 36 |
| ATVRelay-Phone.apk | `dev.atvrelay.phone` | 29 | 36 |

The local debug signer's certificate SHA-256 fingerprint was `d9d82128c8f0f530937127b7b0b4cb85bc38f636185e503f210a08227b518a77`.

| Standalone file | SHA-256 |
| --- | --- |
| ATVRelay-TV.apk | `4bd382e59c4282330e73de234eb2e7dfbc7f91bed70fbc7915cdec730d47ec6f` |
| ATVRelay-Phone.apk | `700b66f4d80125f94fa76530ef5d088cece1f0fb9820f5c8caf746b19f7b5d43` |

Both APKs include arm64-v8a, armeabi-v7a, x86 and x86_64 libraries. The TV includes a Leanback launcher banner. Both apps use the same TV-and-play icon.

### How to reproduce the debug checks

In the dedicated workspace, load the supplied Android environment and run the commands below. On another computer use the Gradle wrapper and SDK versions in the README. The optional browser run uses Python Playwright, cryptography and Chromium. The phone APK should be assembled before the browser test to include the full-size transfer.

~~~sh
source /workspace/.atvrelay/activate
gradle :phone:assembleDebug :tv:assembleDebug
ATV_BROWSER_TEST=1 gradle testDebugUnitTest
tools/check-apks.sh
~~~

The two apps use Kotlin, Compose, Media3, libmpv on TV, OkHttp and Ktor/Netty. Durable receipts use atomically replaced app-private JSON records and the queue and settings use app-private preferences. Native pairing verifies a pinned public key and remembers a revocable device token. Only a digest is stored on TV. The phone encrypts its saved trust data. The clients poll small state snapshots. These are implementation choices for the first build in place of the planned Room, DataStore, mutual client certificates and event stream.

### What the checks cover

- The receiver tests exercise one-use guest admission, idle expiry, native revocation, duplicate and conflicting item requests, lost responses, receipt ownership, interrupted uploads, staging, deletion and a local path injection attempt.
- The media tests exercise playlist parsing, constrained relay references, byte-range handling, static DASH templates, queue ordering, stale commands, two audio tracks, resume keys, privacy on persistence, container checks and fallback limits.
- The network and updater tests exercise private and special-use destination filtering, literal address rejection, stable release selection and APK role separation.
- The integration test opens a real Netty HTTP listener and TLS listener on loopback, using the TV's actual API, HTML, CSS, JavaScript and disk-backed Inbox. The test host substitutes Android UI, player and installer callbacks. It does not execute APK installation or decode video. Browser tests use the URL encoded in the guest QR. The test never needs external content.
- The APK audit checks the signing certificate, size alignment, manifest permissions and launchers, archive integrity, required classes and native libraries. It compares the web files inside the TV APK directly with source. The TV contains mpv on four ABIs. The phone omits mpv.

### Recorded results on 25 December 2026

The combined build succeeded in the dedicated ATVRelay cloud with 29 passing JVM tests, zero skips and zero failures. The 29 include 9 phone, 3 protocol, 5 receiver, 11 playlist and 1 server integration test. No APK was installed by the integration test.

- **Chromium and Ktor on loopback.** Opened the guest URL at phone width, lost the first response, retried with the original operation ID, then deliberately submitted the same text again. The result was two saved messages. Exercised a file picker, desktop drop, Send versus Install, lost upload acknowledgement, Play, Pause, Queue and Disconnect. The real signed phone APK (37,173,072 bytes) was uploaded with Send and compared byte for byte to the original. A separate synthetic APK request invoked the simulated installer once. The TLS listener presented the expected key, pairing returned a pending request and an unrelated browser origin was rejected.
- **Listener restart.** Two more end-to-end browser runs on the same ports passed consecutively. The first fixture left HTTP error responses open and intermittently logged a Netty teardown warning. After closing the fixture connections explicitly, both final repeat runs completed without that warning. Physical Home and reopen behavior is still pending.
- **Package checks.** Android build tools verified APK Signature Scheme v2 for both packages and 16 KB ZIP alignment. The original TV APK was 133,980,852 bytes and declared a Leanback launcher. The web assets in the APK match the checked source. Neither APK requests whole-storage access.
- **Media fixtures.** FFprobe reported H.264 video, two AAC tracks and a timed caption track for each roughly 40-second sample. These checks verify the supplied files. Physical TV playback remains unverified.
- **Android runtime blocked.** The available host lacks KVM acceleration. A disposable API 36 phone emulator reached ADB after software boot, but Android restarted zygote after a network service exit. Shell and package-service readiness checks timed out. The emulator was shut down without installing or launching either app. Neither the Hisense nor a physical Android phone was connected.

### Emulator retry and final debug build on 26 December 2026

Both disposable x86 Android 10 devices ran on software emulation without KVM. Performance and launch times here do not predict Hisense behavior.

- **TV.** The SDK Android TV image (API 29, revision 3) booted. ADB briefly disconnected and the installer command timed out. A later package query confirmed the app was installed. Android resolved the Leanback entry to `dev.atvrelay.tv/.MainActivity`. Starting that component with MAIN and LEANBACK_LAUNCHER timed out in `am start -W`, then the captured screen showed the actual home UI with Inbox focused. The receiver reached **Ready** and both ports 8844 and 8845 were listening. ZXing decoded the guest QR from the actual screen capture and confirmed its HTTP address and a nonempty invitation fragment. An HTTP request from inside the emulator to the displayed root address returned 200 with the ATVRelay page title. A D-pad center event opened the empty Inbox with **Back to Home** focused. A separate physical LAN client has yet to be tested. The initial view had a low-contrast header. The revised build supplies the foreground color to the TV content and spaces the title away from its icon.
- **Final TV APK.** Android reported a successful in-place installation over the original build. The Leanback launch wait timed out again, then emulator screenshots confirmed the updated home screen, white heading and initial focus on Inbox. The final APK reached **Ready** and ZXing decoded the new guest QR from the rendered screen.
- **Phone.** The AOSP image (API 29, revision 8) reached Android boot completion but showed a System UI timeout and repeatedly restarted zygote. Android's package service reported a broken pipe during installation and then an unavailable storage manager on retry. No launch was confirmed on the handset emulator.
- **Final phone APK on the Android TV emulator.** Android installed the phone package and resolved its standard MAIN launcher entry. The launch wait timed out, then the Browse screen appeared in landscape. A plain-text Android SEND intent delivered to the running app switched to Send, prefilled the exact test text and left submission disabled until a TV is chosen. This checks app startup and warm share handling only. Handset interaction, camera pairing and a transfer between devices remain untested.
- **Build.** Both debug APKs assembled successfully after the contrast fix. The final TV APK is 133,981,647 bytes. The phone APK is byte-identical to the earlier build. Gradle reports 29 passing tests across modules with no failures or skips. The TV tests, including the browser integration, ran again. Unchanged tests were up to date. Both APKs passed the signature, alignment and package audit again.

## Scope and remaining hardware work

The minimum OS versions come from the APK manifests. They are not device test results. Both apps target API 36. The TV compiles against platform 37.0 to satisfy the libmpv dependency. Android Gradle Plugin 8.13.2 reports that its tested range ends at 36.1. Recheck LAN permission denial and recovery before changing the target to 37.

On the Hisense, check QR readability, actual D-pad focus, LAN discovery, permissions and reconnects, install cancellation and cleanup, track choice, hardware decoding, volume routing, the native player transition and restart behavior. On a phone, verify WebView discovery, Android sharing, network selection, seeking and lock-screen continuity. Test an authorized HLS and DASH origin with each applicable route. Update verification against a real public release is pending.

The initial sender handles ordinary HTTPS media requests and recognizable page sources. It has no site-specific URL renewal, DRM bypass or general blob extraction. Expired media may need selection again. Live DASH stays direct. Advanced DASH layouts and non-seekable phone sources can require direct playback or a deliberate copy. mpv uses recognized standalone containers and seekable inputs. ExoPlayer handles manifests and sidecars. External launching uses a restricted set of standalone sources. No platform parity or unattended update support is implied.
