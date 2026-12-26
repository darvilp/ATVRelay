# 8.3 — ATVRelay acceptance checks

25 December 2026 · **Accepted plan.** [Build evidence and limitations](../VERIFICATION.md) · [Design overview](architecture.md) · [Build order](adr/0024-first-usable-release.md) · [Agent assignments](adr/0025-multi-agent-development.md)

The team owns the regression suite, failure injection, performance measurements and troubleshooting. Dan tests the combined candidate once it is ready. A missing physical device leaves a check open while development continues.

## Start with the real entry points

Launch the receiver from the TV launcher with the physical remote. Scan its QR with the phone camera, open the bookmarked address on a desktop and use Android Share from a separate app. Use the web assets served by that TV build. Record first-run permission prompts separately from repeat use. A direct API test can isolate a fault but cannot establish the number of taps or whether the D-pad reaches the right action.

Use harmless signed test APKs and synthetic or authorized clips. Include a small seekable MP4 with visible time markers, HLS and DASH variants, two audio languages, an embedded caption track and a sidecar. Use a controlled origin for redirects, cookie requirements and expiring links. Keep private account data out of fixtures and evidence.

## First private TV build (internal)

| Journey | Expected result | Measure |
| --- | --- | --- |
| Open, scan, send text twice | TV shows Ready only after the listener works. Each deliberate send appears once in Inbox. An admitted browser can send again. | Launch to Ready, scan to first receipt, taps and repeat time. Target zero TV approvals for QR receipt. |
| Paste a direct media URL and choose Play now | One playback session. Phone or desktop can disconnect and direct video continues. | Paste to first frame and failure rate. Target one action after paste. |
| Play A, queue B, change engines | Test ExoPlayer and mpv separately. Force a safe automatic switch. Position, paused state, available tracks and queue survive. B begins once. | First frame, seek delay, resume error, duplicate starts and audible overlap. |
| Drop an ordinary file, then an APK | Ordinary upload starts immediately. APK waits for Send or Install. Send leaves it on the TV. Install opens Android confirmation when idle. | Time to receipt, bytes, matching digest, D-pad steps and Android prompts. |
| Cancel, deny permission and retry an install | File stays available. Retry works from Inbox. One local installer confirmation per permitted attempt. Only confirmed success offers cleanup. | Reuploads, installer launches and cleanup prompts. Target no duplicate actions. |
| Interrupt upload or lose the receipt | No partial file can open. An authorized retry after a lost receipt recovers the completed item. A duplicate Install or Play request cannot launch again. | Retry steps, final item count and time to recover. |
| Try a second guest, stale invitation or forbidden destination | No cross-guest access to receipts. One-use invitations admit one client. Reject unapproved public fetches and redirects into private network destinations. | Incorrect admissions, forbidden reads and unexpected network requests. Target zero. |

**Comparison.** On the same Hisense, use the same phone, desktop, network and signed test APK to compare LocalSend's Receive via link path with ATVRelay. Count each action from opening the receiver through Android confirmation, including retry. Prior work tested the LocalSend 1.19.1 browser form against a simulated receiver. The TV emulator failed before LocalSend launched. No comparative Hisense result is available. Keep reference applications out of the project.

## Two-app and release checks

| Area | Required examples |
| --- | --- |
| Pair and reconnect | Discover, pair once, change IP, disable multicast and reconnect by address. Approve a PC from the trusted phone before and after Connect. Test both two-minute deadlines and the two-hour browser idle limit with a controlled clock. Forget the phone and reject old approvals. |
| Browse and share | Favorite → listing → episode A → Videos → Play now. Return to the listing, queue B. Check one-result confirmation, preview suppression and scroll position. Share a direct URL, a phone file and an APK. Count actions after detection, aiming for two taps to play or queue. |
| Control conflict | Race D-pad Next against natural completion. Drag a seek on A while B starts. Reorder while a browser removes the same entry. Refresh without replay. Verify volume keys work only in the active native Remote tab if supported. |
| Stream versus copy | Seek a phone file, lock the phone, interrupt connectivity, revoke the grant and try a non-seekable source. Never copy without consent. Explicitly copy a file, disconnect the phone and play the saved copy. |
| Authorized fallback | Test direct, automatic, ask and route restrictions. Exercise a renewable link, required headers, a cookie scoped to one origin and a redirect. Check playlist children, live refresh and sidecars. A decoder failure must not trigger credential forwarding. A source that cannot be safely supported must stop with a useful explanation. |
| Lifecycle and storage | Press Home, launch an external player, go to sleep, reopen and restart. The queue returns stopped. Fill storage, try Clear Inbox with a playing file and receive another item during confirmation. Keep in-use and newly arrived items. |
| Upgrades | Test signed versions in both upgrade orders and with the other device offline. Check wrong package, stale version, signer mismatch, interrupted download, user cancellation, preserved settings and one installer prompt. Use local release fixtures before any real publication. |

## Where the evidence comes from

- **Every integrated change.** Run the relevant JVM tests, protocol examples, controlled HTTP failures and bundled browser tests. Build both APKs when shared code changes. Keep a regression test for each fixed retry or race defect.
- **Android testing.** Cover the agreed minimums (TV API 26 and phone API 29), API 36 and Android 17 with target API 37 for LAN permission denial and recovery. Record unsupported configurations and missing runs explicitly. Test D-pad focus and lifecycle on stable emulator images where available.
- **Physical release check.** Repeat both core journeys on the Hisense, a real Android phone and a desktop browser. Check QR readability from the couch, actual permission flows, audio, captions, codec fallback, phone lock and controller latency. For team benchmarks aim for five repeated trials, one fresh setup and an interrupted run. Dan's walkthrough needs just one pass.

In the dedicated cloud during planning, the RelayPhone and RelayTV API 36 profiles were present. The emulator acceleration check reported no KVM support. Do not count host-only tests as emulator or Hisense results.

Record the build, device and OS, browser, network, fixture, route, player, expected and observed result, actions, elapsed time and retries. Report successes over attempts, median time and slowest run. Keep first use separate from repeat use. Label outcomes **passed**, **failed**, **blocked** or **untested**. Record a reproduction for every failure. Any duplicate playback or install, unapproved installation, loss of a completed item or leaked credential blocks the affected workflow from release.

## Candidate handoff

Before handing over the build, the lead checks each agreed feature against the integrated apps, closes reproducible defects and reviews the combined changes independently. A successful compilation alone cannot establish working playback or installation. Leave unavailable device checks explicitly open. A known broken core journey means the build is still in development.

The private handoff includes the following materials.

- Both standalone, test-signed APKs, clearly named for TV and phone, built from the same source snapshot. Record the build ID, application IDs, versions, supported ABIs, signing certificate fingerprints and SHA-256 file digests. Verify both signatures and manifests. Call out any upgrade or clean-install requirement.
- Short installation instructions and ready-to-use, authorized samples for the walkthrough. Include enough detail to run it without a developer workstation, ADB, accounts or a public release.
- A concise result table for the exact candidate. Include the environment, evidence, known limitations and unresolved hardware checks. Identify tests that used a fake receiver or controlled origin. Exclude private URLs, session tokens and signing keys.

## Final Hisense walkthrough

| Try once on the combined build | What should happen |
| --- | --- |
| Open ATVRelay from the TV launcher. Scan the guest QR from the couch, paste the supplied direct video link and choose **Play now**. Close the browser. | The code is readable. Video and sound continue on TV. D-pad pause, seek and captions work. |
| Pair the phone app. Browse from a favorite to the supplied video page. Queue a second video. Change players, then try the phone Remote. | The current item stays in place and the next video starts once. The active player and route are clear. Volume keys affect TV playback only in Remote where supported. |
| Open the TV address on the desktop. Approve the connection from the phone. Drop the test APK and choose **Send**. Open it from Inbox, cancel Android’s prompt, then retry from Inbox. | No trip to the TV for browser approval. Send leaves the installer closed. Retry needs no new upload. Only Android can confirm installation. Successful installation offers Delete or Keep. |
| Share a phone video, choose streaming and lock the phone. Then disconnect it and return to the TV app after pressing Home. | Playback either survives the lock or explains the interruption. The queue stays intact, no unwanted copy appears and reopening never replays an old command. |

If something fails, a short note with the step and what appeared on screen is enough. The team owns reproduction, fixes and regression tests.
