# ADR 0021 — Devices and guest access

25 December 2026 · **Device layout, trusted-phone approvals and fixed timeouts accepted** · [Design overview](../architecture.md) · [Pairing rules](0003-device-pairing.md) · [TV Home](0015-tv-home.md)

## Connect a computer from another room

Keep the two agreed shortcuts. Scanning the guest QR starts a visit immediately. **Allow next connection** on the TV or connected trusted phone admits the first new browser to explicitly choose Connect. Display a countdown and Cancel. Neither shortcut requires a second approval.

If the user clicks **Connect** on the PC first, a trusted phone at the desk can approve that specific request.

![PC waiting for approval and a trusted phone showing the matching request](../design/guest-approval.png)

1. The PC shows a short request number. The TV offers **Allow once** or **Deny**. The same pending request appears in the paired phone's TV selector when opened. No background phone service or push notification is needed.
2. Check the number visually and tap **Allow once** on either device. The PC opens [Send](0018-browser-sender.md) immediately. No typing, second approval or trip back to the TV. Allow one browser visit with sending, playback controls and the shared queue. Keep [APK confirmation](0002-apk-actions.md) and permanent trust on the TV.
3. The TV resolves this request once. Approval, denial, cancellation or expiry closes it everywhere. Never turn an approval for a named request into an open invitation. Keep **Allow next connection** separate for future requests.

The number only helps people match the screens. Use a distinct label for each active request and visit. Bind the decision to the original pending browser session and internal request ID. A matching number, IP or device name cannot authorize access. The local HTTP page remains unencrypted.

If no phone is connected, the TV prompt still works. A closed receiver stays offline. A pending request must never move D-pad focus onto approval during playback.

## Manage access on TV

![TV Devices after approval with one guest browser and two trusted phones](../design/tv-devices.png)

- **Browser visits** shows the same short label after approval. **Disconnect** ends that visit, revokes control and cancels incomplete uploads. Keep completed items. Direct playback continues.
- **Trusted phones** keeps paired identities visible when offline. **Forget** asks once, ends access and requires fresh pairing. Keep focus on the selected device if another client comes or goes.
- **Pair phone** shows the separate native pairing QR. The sender also supports discovery and manual address entry. Verify the TV identity and confirm trust on TV once. Reconnect automatically on future visits. Keep a changed identity separate from a routine address change.

## Fixed timeouts

Use these values in the first release without adding timeout settings.

| State | Default | Reason |
| --- | --- | --- |
| Allow next connection | Two minutes or first explicit Connect | Time to walk to the PC while keeping the window short. Another LAN client could still get there first. |
| Pending Connect request | Two minutes or first decision | An abandoned request disappears. A new request needs its own decision. |
| Approved browser visit | Two hours since the last user action | Keep the remote available through a typical movie. An unattended browser keeps access until expiry or disconnection. |

Disconnect, a TV network change or leaving ATVRelay on TV ends guest access earlier. Polling and playback events do not extend a visit. Keep native pairings until forgotten.

## Checks before shipping

Use a real desktop bookmark, paired Android phone and the Hisense, then repeat with a TV emulator. Measure PC Connect to ready, phone taps and TV approvals in both orders. Target zero TV presses when the trusted phone approves. Try competing browser requests, a stale phone approval after TV denial, simultaneous approvals, a preloaded bookmark, network change and a revoked phone. Check both two-minute deadlines and the two-hour idle boundary. Confirm that a user action renews the visit and polling alone cannot. Reconnect after an address change. Verify exactly one visit per approval and no permanent browser trust.

[Editable request layout](../design/guest-approval.svg) · [Editable TV layout](../design/tv-devices.svg) · Static examples with fictional device details. Runtime checks are pending.
