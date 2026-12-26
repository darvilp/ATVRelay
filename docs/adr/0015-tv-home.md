# ADR 0015 — TV home screen

25 December 2026 · **Home layout and behavior accepted** · [Design overview](../architecture.md) · [Pairing](0003-device-pairing.md) · [Receiver availability](0011-receiver-availability.md)

## Open the app and send

Show the TV name used in discovery, one guest QR, the current browser address and a clear readiness indicator. Keep a fresh guest QR visible on Home while ready, even after a phone or browser connects. A second person can send a link without anyone reaching for the remote.

![TV home screen with a browser QR, address and initial focus on Inbox](../design/tv-home.png)

[Editable layout](../design/tv-home.svg) · Static concept. The address is reserved for documentation. The sample QR contains only a design note.

## From the couch

These are design targets from a ready Home screen after first-run permissions. Counts cover TV remote presses only.

| Goal | TV presses | Interaction |
| --- | ---: | --- |
| Send from a paired phone | 0 | Reconnect automatically. Send or play from the phone. |
| Send from a browser with a camera | 0 | Scan and open the page. Start a temporary visit immediately and rotate the QR. |
| Open the latest arrivals | 1 | **OK** opens Inbox with the newest completed item first. Opening the list has no side effects. |
| Allow a PC from the TV | 2 | **Up → OK** starts Allow next connection. Show the countdown and Cancel in the same spot. |
| Allow a PC from a trusted phone | 0 | Tap Allow next connection on the phone. Open the bookmarked address on the PC and choose Connect. |
| Open the queue | 2 | **Right → OK** shows the TV queue. Reopening the app never resumes playback automatically. |

A typed address also works without preapproval. The browser’s **Connect** then requests one approval on the TV or a connected trusted phone. Opening a page cannot claim an invitation. **Pair phone** replaces the guest QR with the native pairing instructions and dedicated code. The TV user confirms permanent trust once. Back restores a fresh guest code. **[Devices](0021-devices-and-guest-access.md)** lists current visits with Disconnect and trusted phones with Forget.

## Keep the remote predictable

Start on **Inbox**. Left and Right move within a row. Up from Inbox goes to **Allow next connection**. Up from the other tiles goes to **Pair phone**. Down returns to the originating tile, or to the tile under the newly selected action if the user moved sideways. Back from a section restores its tile. Status, address and QR never take focus.

Use the [Android TV focus guidance](https://developer.android.com/design/ui/tv/guides/styles/focus-system) for a clear outline and contrasting fill. Keep essential content within the [TV layout safe area](https://developer.android.com/design/ui/tv/guides/styles/layouts). Allow long TV names to truncate while keeping the complete address readable.

| Event | What changes |
| --- | --- |
| Receiving a file | Replace the status text with progress, then briefly show **Saved to Inbox**. Increment the count once on completion. Keep the QR and focus stable. |
| Transfer fails | Show the reason and recovery action on the sender and in Inbox. Incomplete files cannot be opened. |
| A file arrives during playback | Leave the video unobstructed. Report progress on the sender. Hold installer requests for later. |
| An APK arrives | **Send** saves it. **Install** can open [Android’s own confirmation](0002-apk-actions.md) when idle. Never focus an install action just because a file arrived. |
| Permission denied, listener unavailable or network lost | Hide the stale QR and address. Explain the issue and offer the applicable action, such as **Grant access** or **Retry**. Keep saved items available. Restore Ready only after the listener works. |

Inbox counts completed items. Queue counts upcoming videos. Show recent arrivals only inside [Inbox](0016-tv-inbox.md). Keep filenames and link previews off the shared Home screen.

## Check on a physical TV and emulator

Measure launch to Ready, scan to first receipt, repeat sends and D-pad presses. Try scanning from the couch at 720p and 1080p with a real phone. Try a desktop bookmark from another room. Confirm that a second guest can join after a phone reconnects, a used QR fails and one invitation admits only one PC. Check that a transfer finishing during navigation never redirects the next OK press. Test a changed address, denied LAN permission and reopening after sleep. These checks are pending.
