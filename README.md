# ATVRelay

ATVRelay is a private Android TV and Google TV receiver with a built-in browser sender and a separate Android phone app. The project is at the first hardware-test stage. The priorities are low friction and reliable recovery.

## Try the private build

Sign in to GitHub for the [0.1.1-dev prerelease](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.1-dev). Native pairing can fail on this build before the TV shows an approval prompt. The guest browser worked on the same TV.

For newer builds, open [Android APKs](https://github.com/darvilp/ATVRelay/actions/workflows/android.yml) and choose a `main` run with a successful **sign** job. Under **Artifacts**, download **ATVRelay-signed** and unzip it for the TV APK, phone APK and `SHA256SUMS.txt`. The `unsigned-internal` archive is for CI only. See the [verification record](VERIFICATION.md) for the checked build, signer and remaining hardware tests.

**The GitHub prerelease `v0.1.0-dev` uses a debug key.** If you installed it or a local debug build, save any Inbox files you need before uninstalling the old app once. Uninstalling deletes local data and pairings. Install the new APK and pair again. Starting with `0.1.1-dev`, builds signed with the [persistent certificate](signing-cert.sha256) support in-place upgrades.

1. Install **ATVRelay-TV.apk** on the TV using your existing sideload method. Open **ATVRelay TV** from the launcher. Keep it on screen while receiving. The first installation has to reach the TV through a different tool.
2. Scan the guest QR with a phone camera, or type the displayed HTTP address on a computer. **Connect** requests one visit. Use **Allow next connection** on the TV or a trusted phone to preapprove one browser for two minutes.
3. Try sending text or a file. Pasting a direct public HTTPS video offers **Play now**. **Send to Inbox** saves a link. **Download to TV** asks the TV to fetch a public file. For a private build, download the APK on the signed-in computer, then drop the actual file on the page.
4. Choose **Send to Inbox** to keep an APK for later, or **Install on TV** to request Android confirmation. Approve on the TV. Android can require permission to install from this source. Check that you trust the package before continuing. After confirmed success you can delete the downloaded copy.
5. Optionally install **ATVRelay-Phone.apk** on Android. Use **Pair phone** on the TV and scan that separate code in the app, or select the TV by discovery or IP. Match both numbers before granting trust. The paired phone can approve a desktop browser in another room.

The ordinary browser runs over unencrypted HTTP. Anyone able to intercept traffic can read or change transfers. Use it only on a trusted private network. Use the paired app for sensitive transfers. Never paste account credentials into a link. A matching checksum confirms the bytes only.

## Playback

Start at a site in **Browse**, navigate to a video, press Play on the page if needed, then choose **Videos**. Only use sources you have permission to play. **Automatic** prefers direct TV access. A supported session-dependent source can use the phone. Only the selected media is available over the relay. Keep the phone reachable until playback ends.

Starting with the **0.1.2-dev** phone build, tap a row in **Videos** to select it or long-press to copy its complete stream URL. This works without a paired TV. The URL may contain a temporary access token. The clipboard excludes request headers and cookies.

From Android Share, choose streaming for a seekable video or explicitly copy it to Inbox. Press Up on the TV for controls, Down for Up Next and Back to close a panel or save position. ExoPlayer supports adaptive streams. mpv is an additional built-in engine for supported single files. External players take over control after launch.

## Boundaries

- The first version uses private IPv4 Wi-Fi or Ethernet addresses. TV ports are 8844 for HTTP and 8845 for pinned HTTPS. The active phone relay uses 8846. No incoming internet access, root, account, ADB or public companion page is needed for normal use.
- Leaving the TV app stops receiving and ends browser visits. Paired phones can reconnect. Guest idle timeout is two hours. Failed incomplete uploads restart from byte zero. A retry with an active receipt should reuse the item. Check Inbox after the visit ends.
- Use public HTTPS for direct video and download. No general LAN proxy, DRM circumvention, screen mirroring, transcoding, protected-content extraction, Google Cast, DLNA or FCast. Site-specific session renewal is outside this build. Phone relay is limited to supported clear HLS, static DASH layouts, progressive media and seekable phone files. Phone lock or network changes can interrupt it.
- Use standalone signed APKs. No split sets or unattended installs. Each app can check for public GitHub updates manually. During private development, install test updates by hand. Debug signing is for private evaluation only.

## Build and test

Use JDK 21, Gradle 8.13, Android SDK platforms 36 and 37.0 and Android build tools 35.0.0. The project targets API 36. The TV compiles against 37.0 for libmpv. AGP 8.13.2 warns that this compile SDK is newer than its tested range. Minimums are API 26 for TV and 29 for phone.

~~~sh
./gradlew :tv:assembleDebug :phone:assembleDebug testDebugUnitTest
~~~

Outputs are under each application module's `build/outputs/apk/debug`. Debug builds are separate from the [stable signing process](docs/signing.md). The optional browser integration test uses Python with Playwright and cryptography, and Chromium at `/usr/bin/chromium`. Set `ATV_CHROMIUM` to use another Chrome or Chromium executable. Run it from the project root with the loopback ports free.

~~~sh
ATV_BROWSER_TEST=1 ./gradlew :tv:testDebugUnitTest --tests dev.atvrelay.tv.WebTest
~~~

## GitHub builds

The [Android workflow](.github/workflows/android.yml) runs on pushes and pull requests to `main`. It builds both apps and runs JVM and browser tests. After [one-time signing setup](docs/signing.md), private `main` builds also sign, audit and save both release APKs with `SHA256SUMS.txt` for 14 days. Pull requests only build and test. For a fresh build, select **Actions → Android APKs → Run workflow**.

To publish a private test build, run the workflow manually on `main` and select **Publish both APKs as a private prerelease**. The release job uses the same checked files and only runs for a private repository. It takes the tag from both apps' shared version name, such as `v0.1.1-dev`. Existing tags are preserved. For the next release, increase the version code and set a new matching prerelease version name in both app modules.

[Build verification](VERIFICATION.md) · [Architecture and ADRs](docs/architecture.md) · [Private HTTP contract](WIRE.md) · [Device acceptance](docs/acceptance.md) · [Generate synthetic media](tools/playback-sample.md)

## License

Original project code is GPL-3.0-or-later. See [LICENSE](LICENSE). Third-party dependencies retain their own licenses. See [distribution notes](THIRD_PARTY.md) before making any release.
