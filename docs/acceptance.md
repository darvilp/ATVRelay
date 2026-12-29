# ATVRelay acceptance checks

[Build evidence and limitations](../VERIFICATION.md) · [Design overview](architecture.md) · [Integration plan](adr/0024-first-usable-release.md)

Run these checks from the normal app and browser entry points. Record physical device results separately from emulator and host tests. Mark unavailable checks as untested.

## Start with the real entry points

Launch the receiver from the TV launcher with the physical remote. Scan its QR with the phone camera, open the bookmarked address on a desktop and use Android Share from a separate app. Use the web assets served by that TV build. Record first-run permission prompts separately from repeat use. A direct API test can isolate a fault but cannot establish the number of taps or whether the D-pad reaches the right action.

Use harmless signed test APKs and synthetic or authorized clips. Include a small seekable MP4 with visible time markers, HLS and DASH variants, two audio languages, an embedded caption track and a sidecar. Use a controlled origin for redirects, cookie requirements and expiring links. Keep private account data out of fixtures and evidence.

## TV and browser checks

| Journey | Expected result | Measure |
| --- | --- | --- |
| Open, scan, send text twice | TV shows Ready only after the listener works. Each deliberate send appears once in Inbox. An admitted browser can send again. | Launch to Ready, scan to first receipt, taps and repeat time. Target zero TV approvals for QR receipt. |
| Paste a direct media URL and choose Play now | One playback session. Phone or desktop can disconnect and direct video continues. | Paste to first frame and failure rate. Target one action after paste. |
| Play A, queue B, change engines | Test ExoPlayer and mpv separately. Force a safe automatic switch. Position, paused state, available tracks and queue survive. B begins once. | First frame, seek delay, resume error, duplicate starts and audible overlap. |
| Drop an ordinary file, then an APK | Ordinary upload starts immediately. APK waits for Send or Install. Send leaves it on the TV. Install opens Android confirmation when idle. | Time to receipt, bytes, matching digest, D-pad steps and Android prompts. |
| Cancel, deny permission and retry an install | File stays available. Retry works from Inbox. One local installer confirmation per permitted attempt. Only confirmed success offers cleanup. | Reuploads, installer launches and cleanup prompts. Target no duplicate actions. |
| Interrupt upload or lose the receipt | No partial file can open. An authorized retry after a lost receipt recovers the completed item. A duplicate Install or Play request cannot launch again. | Retry steps, final item count and time to recover. |
| Try a second guest, stale invitation or forbidden destination | No cross-guest access to receipts. One-use invitations admit one client. Reject unapproved public fetches and redirects into private network destinations. | Incorrect admissions, forbidden reads and unexpected network requests. Target zero. |

**Comparison.** On the same TV, use the same phone, desktop, network and signed test APK to compare LocalSend's Receive via link path with ATVRelay. Count each action from opening the receiver through Android confirmation, including retry. Prior work tested the LocalSend 1.19.1 browser form against a simulated receiver. The TV emulator failed before LocalSend launched. No comparative physical TV result is available. Keep reference applications out of the project.

## Two-app and release checks

| Area | Required examples |
| --- | --- |
| Android 17 LAN access | Test fresh install and upgrade from 0.1.4-dev. Deny Nearby devices, then open Choose TV. Expect a settings shortcut, no connection attempt and a permission diagnostic. Grant access in Settings and return. Verify discovery and pairing without restarting. Revoke and restore access with a saved TV. A blocked TV receiver must not report Ready. |
| Pair and reconnect | Discover, pair once, change IP, disable multicast and reconnect by address. Approve a PC from the trusted phone before and after Connect. Test both two-minute deadlines and the two-hour browser idle limit with a controlled clock. Forget the phone and reject old approvals. |
| Recover after a restart | Restart each app separately. Verify Ready clears during a listener restart. Interrupt both TV ports, check Retry keeps the saved TV and restore connectivity. Check one failure and a recovery event without duplicate commands. Repeat with a changed IP advertised before the phone restores its saved TV, then while the previous address still works. Never accept a replacement device with the same name and a different pin. |
| Browse and share | Favorite → listing → episode A → Videos → Play now. Return to the listing, queue B. Check one-result confirmation, preview suppression and scroll position. Share a direct URL, a phone file and an APK. Count actions after detection, aiming for two taps to play or queue. |
| Recent pages | Browse through 21 pages, including an in-page episode change, repeat one, return Home and relaunch. Expect 20 distinct entries, the newest four visible and no automatic load. Reopen one and verify the correct episode loads once. Exclude failed pages, private queries and media. Remove one entry, clear the list and disable saving across restart. Confirm favorites, pairing and sign-ins survive. Clear website data separately and check recent pages are empty. |
| Embedded video | Load an authorized HTTPS page with no top-level video tag. Trigger a master playlist inside a cross-origin iframe. Verify a single HLS entry including its encoded query, no segments, no frame cookies, and no results carried over after navigation. Test playback separately. |
| Phone D-pad | With no media, navigate Home → Inbox → Home using arrows, OK and Back. Back at Home must keep the TV ready. Open the queue and player controls. Verify one tap per movement, including after a repeated request. Check that browser guests, trust dialogs, installation prompts and external apps cannot receive phone key presses. Verify an older receiver can still use playback controls. |
| Control conflict | Race D-pad Next against natural completion. Drag a seek on A while B starts. Reorder while a browser removes the same entry. Refresh without replay. Verify volume keys work only in the active native Remote tab if supported. |
| Stream versus copy | Seek a phone file, lock the phone, interrupt connectivity, revoke the grant and try a non-seekable source. Never copy without consent. Explicitly copy a file, disconnect the phone and play the saved copy. |
| Authorized fallback | Test direct, automatic, ask and route restrictions. Exercise a renewable link, required headers, a cookie scoped to one origin and a redirect. Check playlist children, live refresh and sidecars. A decoder failure must not trigger credential forwarding. A source that cannot be safely supported must stop with a useful explanation. |
| Site player | Pair a phone, visit a controlled page with a cross-origin embedded video and choose Videos → Play page on TV. Repeat with an empty Videos list and after a 3002. Check that the TV loads the original watch page with its query, never receives phone cookies and keeps the native queue. Use each D-pad to scroll and tap, start a video, enter fullscreen and press Back twice. Check playback continues when the phone disconnects and stops on TV exit. Confirm an HTTP guest, a non-HTTPS URL and a private address cannot launch a page. |
| Invalid playlist | Use a controlled HLS origin that returns an HTML page to the TV and a valid playlist to the phone. Verify error 3002 on Direct only, a single switch on Automatic and explicit permission on Ask. Return HTML or malformed data to the phone too. Confirm a 415 or 422 stops retries and no link, token or response body enters Diagnostics. Drop the phone connection separately and verify bounded reconnects still work. |
| Lifecycle and storage | Press Home, launch an external player, go to sleep, reopen and restart. The queue returns stopped. Fill storage, try Clear Inbox with a playing file and receive another item during confirmation. Keep in-use and newly arrived items. |
| Upgrades | Test signed versions in both upgrade orders and with the other device offline. Check wrong package, stale version, signer mismatch, interrupted download, user cancellation, preserved settings and one installer prompt. Use local release fixtures before any real publication. |

## Where the evidence comes from

- **Every integrated change.** Run the relevant JVM tests, protocol examples, controlled HTTP failures and bundled browser tests. Build both APKs when shared code changes. Keep a regression test for each fixed retry or race defect.
- **Android testing.** Cover the minimum versions (TV API 26 and phone API 29), API 36 and Android 17 with the current target API 36 for LAN permission denial and recovery. Test runtime permission requests when raising the target to API 37. Record unsupported configurations and missing runs explicitly. Test D-pad focus and lifecycle on stable emulator images where available.
- **Physical release check.** Repeat both core journeys on a physical TV, Android phone and desktop browser. Check QR readability from the couch, permission prompts, audio, captions, codec fallback, phone lock and controller latency. For benchmarks aim for five repeated trials, one fresh setup and an interrupted run.

Record the build, device and OS, browser, network, fixture, route, player, expected and observed result, actions, elapsed time and retries. Report successes over attempts, median time and slowest run. Keep first use separate from repeat use. Label outcomes **passed**, **failed**, **blocked** or **untested**. Record a reproduction for every failure. Any duplicate playback or install, unapproved installation, loss of a completed item or leaked credential blocks the affected workflow from release.

## Release checklist

Verify the integrated apps on the same build. A successful compilation alone cannot establish working playback or installation. Document the following for each release.

- Both standalone signed APKs, clearly named for TV and phone, built from the same source snapshot. Record the build ID, application IDs, versions, supported ABIs, signing certificate fingerprints and SHA-256 file digests. Verify both signatures and manifests. Call out any upgrade or clean-install requirement.
- Short installation instructions and ready-to-use, authorized samples for the walkthrough. Include enough detail to run it without development tools or account credentials.
- A concise result table for the exact candidate. Include the environment, evidence, known limitations and unresolved hardware checks. Identify tests that used a fake receiver or controlled origin. Exclude private URLs, session tokens and signing keys.

## Device walkthrough

| Try once on the combined build | What should happen |
| --- | --- |
| Open ATVRelay from the TV launcher. Scan the guest QR from the couch, paste the supplied direct video link and choose **Play now**. Close the browser. | The code is readable. Video and sound continue on TV. D-pad pause, seek and captions work. |
| Pair the phone app. Browse from a favorite to the supplied video page. Queue a second video. Change players, then try the phone Remote. | The current item stays in place and the next video starts once. The active player and route are clear. Volume keys affect TV playback only in Remote where supported. |
| Open the TV address on the desktop. Approve the connection from the phone. Drop the test APK and choose **Send**. Open it from Inbox, cancel Android’s prompt, then retry from Inbox. | No trip to the TV for browser approval. Send leaves the installer closed. Retry needs no new upload. Only Android can confirm installation. Successful installation offers Delete or Keep. |
| Share a phone video, choose streaming and lock the phone. Then disconnect it and return to the TV app after pressing Home. | Playback either survives the lock or explains the interruption. The queue stays intact, no unwanted copy appears and reopening never replays an old command. |

When reporting an issue, include the step, app versions and visible error. Remove device names, local addresses, QR codes, media URLs and credentials from logs and screenshots.


## Diagnostics and in-place update

- On each device, clear Settings → Diagnostics. Try both pairing paths separately. First decline a request, then retry and approve. Record whether the TV received a request, prompted exactly once and remembered the phone after restart.
- With Nearby devices denied, open phone Diagnostics and verify the permission shortcut and no probes. Allow access, test a Ready TV before and after pairing, then close the TV app and run again. Confirm separate TCP timings for 8844 and 8845, TLS and receiver info when reachable, and a saved identity match only after pairing. Expect no TV prompt, new login or change to the saved pairing.
- Interrupt Wi-Fi during a saved connection and restore it. Compare the last failure with a fresh check. On a controlled receiver, block only 8845, then both ports. Replace the test identity and check that no info request follows a mismatch. Verify a public address or arbitrary port cannot start a check. Clear the report and confirm the failure snapshot disappears.
- Test a synthetic URL with a recognizable dummy query string. Verify that neither device’s report includes that string, the file name, a network address, an approval number, the sender’s name or the media title. Check the phone share preview and the TV text QR. Verify Clear and a fresh process remove old events.
- With the previous signed development build, keep a paired phone and a dummy Inbox file. Select Stable and verify the development build is excluded. Switch to Development and check for updates from the app. Cancel the Android installer once, retry, then install one device at a time. Check the version, file contents, pairing and reconnection after each restart. Verify the current version stops being offered.

## Embedded player and explicit cache

Use a controlled public HTTPS watch page with a silent video in a second origin. Pair the phone first. Repeat on a physical TV with its normal Android System WebView.

1. With both defaults set to Automatic, use **Browse → Videos → Play now**. Turn off **Allow caching in Automatic**. Serve an invalid HLS master to direct clients and reject it on the phone relay. Expect one current ID as playback goes from Direct to Through phone to Embedded player. A normal HLS master should stay direct. Protected playback, Direct only, Through phone only and Ask before relay must not open the site automatically.
2. Verify the large player fills the screen with preserved aspect ratio. Test **Show full page**, **Focus player**, phone and physical D-pad taps, page scrolling, native fullscreen and Back. Two similar players, an obstructing page prompt or a missing player should keep the site usable. Verify a page with no video in the list can still be played and queued.
3. Check pause, resume, time, seek, speed and volume with a real HTML video. Controls must reflect the site. Check pointer-only operation with an older WebView and a separate-origin frame. Play to the end of a finite video with a queue. Frame removal, a pause and a repeated command must not advance the queue.
4. From **Remote → Try another player**, try available direct and phone methods and Embedded. Check the item ID, queue order and device defaults before and after. Confirm another client cannot change delivery or supply a page as a guest. Turn off automatic page sharing, pair an older receiver and check that neither receives an automatic page. Force-stop the TV before resuming a page. Resending must be required.
5. On a phone and TV, select **Cache on phone** with **Wait for complete download** off. Throttle an authorized fast-start MP4 and a finite MPEG-TS HLS video. Verify first frames before completion, background the phone after handoff, check Remote progress, seek backward and skip ahead. Confirm the final frames play with the origin disconnected once caching finishes. Stop during buffering and after handoff. Verify cleanup, including after process restart.
6. In phone **Settings → Video cache limit**, save 2.75 GB, restart and check the limit in the playback options. Cancel an edit and verify the old value remains. Try zero and an invalid number. While a cached video is playing, lower the limit below its size. Verify the current stream still seeks, a new download is rejected with the configured limit and raising the limit allows another download.
7. Repeat with MP4 metadata at the end, then turn **Wait for complete download** on for one fast-start MP4 and one HLS item. No item should reach the TV before completion. Verify the saved default still applies to the next video. Change the default in Settings and restart. Check that **Through phone only** and **Ask before relay** never start a cache.
8. Turn **Allow caching in Automatic** back on. Verify successful Direct and ordinary relay do not start a download. Fail Direct and relay for one eligible HLS item. Hold segment three until first output. Repeat with a progressive read failure, let the writer finish and check the complete download plays with no second writer. Confirm one queue ID, no new item receipt and no web page until native recovery is exhausted. Test a pasted MP4 without a page, then an older TV that omits `cacheRecovery`.
9. During preparation, open the queue and return. Try Stop, Skip and a manual override separately. Verify no late switch or retained file. Disconnect the phone while waiting. Verify bounded retries and a helpful error or a single permitted page transition.
10. Check no-store, interrupted download, wrong range validator, storage pressure, a playlist over quota, encrypted and live HLS. Expect no premature EOF or duplicate queue entry. With a complete cached video, check that Stop sharing cancels access and removes the temporary file.
