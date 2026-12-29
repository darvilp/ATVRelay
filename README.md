# ATVRelay

ATVRelay sends links, files and video to Android TV and Google TV over your local network. Use an ordinary browser for one-off transfers or the Android phone app for web video discovery, a queue and remote controls. No account or cloud service is required for LAN use.

## Early alpha

[Download both APKs and checksums from GitHub Releases](https://github.com/darvilp/ATVRelay/releases) · [Matching source and licenses](THIRD_PARTY.md) · [Signing certificate](signing-cert.sha256)

Install **ATVRelay-TV.apk** on Android TV and **ATVRelay-Phone.apk** on your Android phone. On Android 17, check [Nearby devices access](#troubleshooting) if pairing times out before the TV shows its approval prompt. If pairing fails, use the TV’s browser sender for messages and file transfers. See [verification and known limitations](VERIFICATION.md).

[Changelog](CHANGELOG.md) · [Roadmap](#roadmap) · [Report a security issue](SECURITY.md)

### Screenshots

| Android phone app · Videos | Browser sender · Send |
| --- | --- |
| ![Detected video and playback options](docs/screenshots/phone-video.png) | ![Browser page for links, text and files](docs/screenshots/browser-desktop.png) |

The phone app is shown in landscape on an Android emulator. The browser capture uses a local test receiver. [See the mobile browser layout](docs/screenshots/browser-phone.png).

### Updating

Install **0.1.3-dev or later** manually over signed 0.1.1-dev or 0.1.2-dev to start receiving development builds. Keep your existing data by installing over the previous release. The two apps check independently and can update in either order.

- On TV open **Settings → About & updates**. On the phone open **Settings → Version & updates**.
- Select **Channel** to choose **Development** for prereleases and stable releases, or **Stable** for stable releases only. Development builds default to Development. A saved selection persists on that device. Switching never downgrades the app.
- Choose **Check now**, then **Download**. Allow installs from ATVRelay if Android asks, return and choose **Download** again. Confirm the installation on that device. Checks are manual. No GitHub login or pairing is needed for public releases.

**The GitHub prerelease `v0.1.0-dev` uses a debug key.** If you installed it or a local debug build, save any Inbox files you need before uninstalling the old app once. Uninstalling deletes local data and pairings. Install the new APK and pair again. Starting with `0.1.1-dev`, builds signed with the [persistent certificate](signing-cert.sha256) support in-place upgrades.

## First connection

1. Install **ATVRelay-TV.apk** on the TV using your existing sideload method. Open **ATVRelay TV** from the launcher. Keep it on screen while receiving. The first installation has to reach the TV through a different tool.
2. Scan the guest QR with a phone camera, or type the displayed HTTP address on a computer. **Connect** requests one visit. Use **Allow next connection** on the TV or a trusted phone to preapprove one browser for two minutes.
3. Try sending text or a file. Pasting a direct public HTTPS video offers **Play now**. **Send to Inbox** saves a link. **Download to TV** asks the TV to fetch a public file. For a private build, download the APK on the signed-in computer, then drop the actual file on the page.
4. Choose **Send to Inbox** to keep an APK for later, or **Install on TV** to request Android confirmation. Approve on the TV. Android can require permission to install from this source. Check that you trust the package before continuing. After confirmed success you can delete the downloaded copy.
5. Optionally install **ATVRelay-Phone.apk** on Android. Use **Pair phone** on the TV and scan that separate code in the app, or select the TV by discovery or IP. Match both numbers before granting trust. The paired phone can approve a desktop browser in another room.

The ordinary browser runs over unencrypted HTTP. Anyone able to intercept traffic can read or change transfers. Use it only on a trusted private network. Use the paired app for sensitive transfers. Never paste account credentials into a link. A matching checksum confirms the bytes only.

## Phone remote

With 0.1.5-dev or later on both devices, open **Remote** on a paired phone. The D-pad is ready when the TV is idle. During playback, switch between **Playback** and **D-pad**. Tap the arrows to move, **OK** to select and **Back** to return. Back at the ATVRelay home screen leaves the receiver open.

Navigation works inside ATVRelay. Use the physical remote for approval prompts, Android settings, the launcher and external players. Browser guests keep their playback and queue controls.

## Recent pages on the phone

Starting with 0.1.6-dev, **Browse → Recent pages** shows the four most recent pages below Favorite sites. Tap a page to reopen it or **Show all** for up to 20 distinct pages. The list stays on the phone between launches. Opening Browse does not reload a site automatically.

Use the × beside a page to remove it. Choose **Clear** to remove the list and keep favorites, sign-ins and TV pairings. Turn off **Settings → Remember recent pages** to clear the list and stop saving visits. **Clear website data** also removes recent pages and signs you out.

History saves eligible HTTPS page titles and addresses. It skips detected streams, direct media links and most query strings. Some episode and listing IDs are kept. Page titles and paths can still reveal what you watched.

## Playback

Start at a site in **Browse**, navigate to a video, press Play on the page if needed, then choose **Videos**. Only use sources you have permission to play. **Automatic** prefers direct TV access. A supported session-dependent source can use the phone. Only the selected media is available over the relay. Keep the phone reachable until playback ends.

### Embedded playback and recovery

With **Playback route** and **Player** set to **Automatic**, the TV tries these options in order when a source fails. It skips unavailable steps.

1. **Direct** streams from the site to the TV.
2. **Through phone** forwards the stream without saving it.
3. **Progressive phone cache** starts playback while the phone downloads.
4. **Complete download on phone** waits for that download to finish and tries native playback one last time.
5. **Embedded player** opens the original watch page if you shared it.

Steps 3 and 4 require both apps from the unreleased build. Pasted media links can use the native steps without a watch page. For a compatible file with a decoder failure, the TV can switch from ExoPlayer to mpv. A protected-content error stops playback. Pick **Direct only**, **Through phone only** or **Ask before relay** to keep the cache and embedded player out of automatic recovery.

- **Browse → Videos → Playback route → Embedded player** opens the site immediately when you play the item. If no video is listed, use the Embedded player section in Videos. You can also queue it.
- **Remote → Try another player** switches this item in place. You'll see only the routes and native players available to this phone. Automatic can reuse the original watch page only if the phone included it with the cast.
- **Show full page** and **Focus player** change the view without reloading. If the site needs a click, use **D-pad** to move the pointer and press OK. Back leaves fullscreen, then the focused view, then the page. Some TVs also have a Menu key to switch views.
- Play, pause, mute, position, speed and seeking depend on the site's HTML video and the TV WebView. Use the site for tracks, subtitles and quality. An unrecognized player stays in page view. Use Skip when the site handles the end of a video itself. Switching players can lose position. Resend the page if the TV process restarts.
- **Settings → Allow embedded player in Automatic** controls sharing the full watch URL, including query parameters, with the paired TV. This is on by default. The TV uses its own site session. Phone cookies and headers stay on the phone. Only send trusted sites.

### Cache on phone

**Automatic** starts a temporary download only when ordinary playback has failed and the phone offers caching for that video. It tries to play as soon as enough data is buffered. If that fails, the TV waits for the same download to finish and gives the complete copy one last native attempt. Short videos can finish downloading before the first attempt. The TV keeps the same queue item. Turn off **Settings → Allow caching in Automatic** on the phone to skip both steps. This defaults to on and can use mobile data.

To start with caching, choose **Playback route → Cache on phone** in Videos or Send. Keep ATVRelay visible until the item is sent. The phone then continues downloading while you watch. Stay connected to the TV and check **Remote** for progress. This route can use mobile data and downloads the whole video even if you pause. In 0.1.10-dev caching requires this explicit choice.

- **MP4 and M4V** require a known size. With metadata at the front, playback can start after roughly 12 seconds of video have buffered. Files that need metadata at the end wait automatically. Backward seeks read the cache. A forward seek can fetch extra bytes if the origin supports ranges and confirms the same file. Otherwise the player waits for the download to catch up.
- **HLS** supports finite, clear MPEG-TS playlists with self-contained segments. The phone chooses one variant within the maximum quality, buffers at least 12 seconds in complete segments or the entire video if shorter, then prioritizes requested segments. Use ExoPlayer. For live, separate audio, fragmented MP4 or byte-range playlists, try **Through phone only**. Protected content and responses marked `no-store` cannot be cached.
- For the explicit **Cache on phone** route, **Wait for complete download** starts the TV only after the whole video is on the phone. Use the switch beside the route to retry one video on an unreliable connection. Set the default in phone **Settings**.
- **Settings → Video cache limit** accepts decimal GB, such as 0.5 (default) or 2.75. The limit covers all active and downloading videos together. Lowering it affects new downloads. Keep 128 MiB free beyond the cache. HLS sizes may be unknown in advance, so a download can stop at the limit. Stopping, removing or expiring the relay clears the temporary file.

### Full-page playback

With 0.1.8-dev or later on both devices, choose **Videos → Play page on TV** if a site plays on the phone but its playlist fails on TV, or if Videos is empty. Use the D-pad on either device to move the pointer. Press OK to tap, move past the top or bottom to scroll, and press Back to exit fullscreen or close the page. If necessary, choose a server and press Play on the TV page.

This option opens the original HTTPS page directly in Android System WebView on the TV. The paired phone sends the complete page address, including its query, without phone cookies or request headers. Only open sites you trust. The site can store its own data on the TV. Page playback takes over immediately and leaves the native queue intact. It has no native seek, track, resume or queue integration. Some players require a newer WebView, a separate sign-in or browser capabilities the TV lacks.

Starting with the **0.1.2-dev** phone build, tap a row in **Videos** to select it or long-press to copy its complete stream URL. This works without a paired TV. The URL may contain a temporary access token. The clipboard excludes request headers and cookies.

From Android Share, choose streaming for a seekable video or explicitly copy it to Inbox. Press Up on the TV for controls, Down for Up Next and Back to close a panel or save position. ExoPlayer supports adaptive streams. mpv is an additional built-in engine for supported single files. External players take over control after launch.

## Boundaries

- The first version uses private IPv4 Wi-Fi or Ethernet addresses. TV ports are 8844 for HTTP and 8845 for pinned HTTPS. The active phone relay uses 8846. No incoming internet access, root, account, ADB or public companion page is needed for normal use.
- Leaving the TV app stops receiving and ends browser visits. Paired phones can reconnect. Guest idle timeout is two hours. Failed incomplete uploads restart from byte zero. A retry with an active receipt should reuse the item. Check Inbox after the visit ends.
- Use public HTTPS for direct video and download. No general LAN proxy, DRM circumvention, screen mirroring, transcoding, protected-content extraction, Google Cast, DLNA or FCast. Site-specific session renewal is outside this build. Phone relay is limited to supported clear HLS, static DASH layouts, progressive media and seekable phone files. Phone lock or network changes can interrupt it.
- Use standalone signed APKs. No split sets or unattended installs. Each app can check for public GitHub updates manually. The updater rejects mismatched packages, signers and downgrades.

## Troubleshooting

On Android 17, open **Settings → Apps → ATVRelay Phone → Permissions → Nearby devices** and choose **Allow** if access is denied. Return to ATVRelay and choose the TV. Browser access can work while Android blocks the phone app. Version 0.1.4-dev can report this as a Wi-Fi timeout. No reinstall is needed.

Starting with 0.1.7-dev, open **Choose TV → Connection diagnostics** or **Settings → Diagnostics** on the phone while the TV shows **Ready**. Confirm the TV address and tap **Run check**. Do this before restarting the app so you can compare the last failure with the current network. Use **Share** to send the results and recent events, or **Clear** to discard them. The report omits IP addresses, Wi-Fi names, credentials and certificate fingerprints.

The check shows LAN permission, the default network, whether the TV address is on a local subnet and whether discovery saw it. It tests the browser port (8844) with a TCP connection and the pairing port (8845) with TCP, TLS and a public receiver info request. It checks the saved identity for that address when available. It never sends a pairing request or tests a login. If both ports fail, compare with another device before changing the pairing.

Keep the saved pairing while troubleshooting. Wait for **Ready** on the TV. **Pair phone** uses a different QR from **Browser access**. On the same phone, open the current **Browser access** address in a browser.

- If it times out, try the same address on another device. If only the phone fails, reconnect it to home Wi-Fi. Check for a guest network or device isolation, even if both devices show the same network name. Forgetting the TV cannot fix this.
- If the page opens, the phone can reach port 8844. Pairing also needs port 8845. A certificate warning at `https://<TV-IP>:8845/v1/info` means a TLS listener answered. Stop at the warning. Never bypass it, install a certificate or forward a port to the internet. Check both clocks if the app reports a date problem.
- Once reachable, select the saved TV in **Choose TV**. Starting with 0.1.5-dev, use **Retry** to reconnect immediately. If the address changed and the TV is not discovered, enter its new IP. Use **Pair phone** again if the pairing was removed.

From 0.1.4-dev, reproduce the problem and open **Settings → Diagnostics** on both devices. The last 16 events show elapsed seconds from the first event still in memory. Look for `PAIR_REQUEST` and `PAIR_PENDING` on the TV. If both are missing, the request may have failed before reaching the receiver. Keep the TV app open. Choose **Show QR** on TV to scan a plain-text report or **Share** on the phone. Review the report before [filing a bug](https://github.com/darvilp/ATVRelay/issues/new/choose). No account, URL, device name or pairing code is included. **Clear** erases that device’s history.

## Roadmap

1. Verify native QR pairing, manual pairing and reconnection on physical TVs.
2. Check direct and phone-relayed playback on-device, including seek, captions and recovery after Wi-Fi loss.
3. Verify in-place upgrades on both devices while retaining paired clients and Inbox files.

These are validation goals. [Build verification](VERIFICATION.md) records the evidence so far. The [design notes](docs/architecture.md) also describe longer-term options.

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

The [Android workflow](.github/workflows/android.yml) builds and tests pushes and pull requests to `main`. Only trusted pushes or manual runs on this repository’s `main` can sign. The [signing job](docs/signing.md) verifies both non-debug APKs against the pinned certificate. Pull requests and forks never enter this job.

To publish, increment both version codes together and set the same new version name. In **Actions → Android APKs → Run workflow** choose `main`. Select **prerelease** for a name like `0.1.3-dev`, **stable** for a name like `0.1.3`, or **none** to build and sign only. The release job protects existing tags. Keep its version-code marker in the notes so the apps can check eligibility before downloading.

[Build verification](VERIFICATION.md) · [Architecture and ADRs](docs/architecture.md) · [LAN HTTP contract](WIRE.md) · [Device acceptance](docs/acceptance.md) · [Generate synthetic media](tools/playback-sample.md)

## License

Original project code is GPL-3.0-or-later. See [LICENSE](LICENSE). Third-party dependencies retain their own licenses. See [distribution notes](THIRD_PARTY.md) before making any release.
