# Changelog

## [0.1.11-dev](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.11-dev)

- Automatic can now buffer on the phone after ordinary relay fails, then wait for the complete download before trying a shared watch page. Update both apps. Disable **Allow caching in Automatic** on the phone to skip temporary downloads.
- Older clear HLS playlists that explicitly allow caching can now buffer on the phone. The app continues to reject playlists that prohibit caching.
- Updated Gradle to 9.6.0, Android Gradle Plugin to 9.5.3 and Kotlin to 2.5.0. The minimum Android versions and target SDK stay the same.

## [0.1.10-dev](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.10-dev)

- **Cache on phone** can start playback while the phone downloads a fast-start MP4, M4V or eligible on-demand HLS playlist. See progress on Remote and seek within the cache.
- Use **Wait for complete download** for one video or make it the default in phone Settings. MP4s that need tail metadata wait automatically.

## [0.1.9-dev](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.9-dev)

- Add **Embedded player** to Videos, the queue and automatic recovery. Show the original page when a single player cannot be identified. Paired phones can disable automatic page sharing in Settings.
- Add **Try another player** to the phone remote. Switch eligible routes and players in place. Control supported HTML video or use the pointer and full page when the site needs interaction.
- Add **Cache on phone first** for eligible single-file MP4 and M4V videos. Set the shared limit in GB under **Settings → Video cache limit**. This temporary download stays separate from automatic recovery and Copy to TV.

## [0.1.8-dev](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.8-dev)

- Choose **Browse → Videos → Play page on TV** on a paired phone to open the original site directly in the TV’s WebView. Use either D-pad to operate the site’s own player. The option is available even when Videos is empty. Update both apps to use it.
- Explain ExoPlayer error 3002 as an invalid playlist. Automatic can try an available phone relay once. Ask before relay waits for confirmation and Direct only stays direct.
- Stop retrying rejected playlists as if the phone were offline. Keep the selected video’s playback options when its browser request details arrive late. Accept a UTF-8 byte order mark on HLS playlists.

## [0.1.7-dev](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.7-dev)

- Check a TV connection from **Choose TV → Connection diagnostics** on the phone. Compare the last failure with a fresh test of both ports, the secure handshake and the receiver. Share a redacted report without ADB or re-pairing.

## [0.1.6-dev](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.6-dev)

- Reopen recent web pages from Browse on the phone. Keep up to 20 pages between launches. Remove one, clear the list or turn off **Remember recent pages** in Settings.

## [0.1.5-dev](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.5-dev)

- Retry a saved TV from **Choose TV** without forgetting it. If the TV changes addresses, the phone checks nearby receivers against the saved certificate pin even when discovery finished early. The TV clears **Ready** while its listener restarts.
- Diagnostics record the first failed connection check and recovery. Pairing timeouts suggest a browser check on the same phone.
- Detect eligible HTTPS media requests from embedded players when their referring page differs from the address bar.
- Navigate ATVRelay on the TV from a paired phone. Remote now includes a D-pad, OK and Back, even when nothing is playing.
- On Android 17, check Nearby devices access before local connections. If it is blocked, the phone offers a shortcut to app settings and checks again on return. The TV reports a blocked permission before starting the receiver.
- The universal TV APK compresses the native player libraries to reduce download size. Android extracts the matching libraries at install time. Both players and all four CPU architectures remain available.

## [0.1.4-dev](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.4-dev)

- Review recent pairing, playback and update events in **Settings → Diagnostics**. Share text from the phone or display a text QR on the TV. Clear events on either device.
- Give a cold TV more time to answer the initial connection. Allow five minutes of clock skew when creating a new local TLS identity. Check that Android saved the paired TV on the phone. Native pairing on affected TVs still needs device testing.
- Extend protocol checks through approval, reconnection and revocation. Exercise direct and relayed subtitle requests and byte ranges with a synthetic source.
- Move signing to a dedicated GitHub environment restricted to the main branch.

## [0.1.3-dev](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.3-dev)

- Choose Development or Stable in each app’s update settings. Development includes prereleases.
- Publish matching signed APKs with version metadata for manual update checks.

## 0.1.2-dev (test build)

- Retry interrupted pairing requests once and show which endpoint failed.
- Long-press a detected video to copy its URL.

## [0.1.1-dev](https://github.com/darvilp/ATVRelay/releases/tag/v0.1.1-dev)

- Start using the persistent Android signing certificate for both apps.

## 0.1.0-dev

- First test build of the TV receiver, browser sender and Android phone app. This build used a debug signing key. See [migration instructions](README.md#updating).
