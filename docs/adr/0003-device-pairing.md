# ADR 0003 — Remember paired devices and let guests send immediately

25 December 2026 · **Trust, guest approvals and timeouts accepted** · [Design overview](../architecture.md) · [Devices and guest access](0021-devices-and-guest-access.md)

## Decision

Keep a single **Trusted devices** list. Pair a native client once and remember it until forgotten. An untrusted client needs a temporary invitation or approval. No per-device permission checklist. A browser visit never turns into permanent trust.

| How the sender connects | What happens on the TV |
| --- | --- |
| Previously paired Android client | Reconnect automatically when ATVRelay is available. No approval for each send. |
| Browser scans the TV’s guest QR | Start a temporary visit immediately. No second prompt. |
| Browser opens a typed or bookmarked address | Show the page immediately. Connect uses an open one-use window or requests **Allow once** on the TV or a connected trusted phone. One decision resolves the request. |
| Unknown client with no valid invitation or approval | No access to the inbox API. A claimed name, user agent or IP address grants no trust. |

An approved session can send multiple items, see its own transfer receipts and use the [full playback remote and shared queue](0009-playback-controls-and-queue.md). A browser can request Play, Open, Download or [Install](0002-apk-actions.md). Existing TV action rules still apply. No browser may pair another device, read TV storage or authorize an installation. An APK always requires a local decision and the Android installer.

## Shortcut for a PC in another room

The TV and an already trusted phone both offer **Allow next connection**. The two-minute window authorizes one guest visit. It never changes Wi-Fi settings or enables WPS on a router.

1. Press **Allow next connection** on the TV before walking to the PC or on the paired phone from the desk. Both control the same countdown on the receiver and can cancel it.
2. At the PC, open the bookmarked TV page and choose **Connect**. The first eligible new connection request wins. Atomically close the window and start that browser session. No return trip to approve the PC.
3. Drop files or paste links as often as needed. Show **Connected** on the PC and a visible guest entry with **Disconnect** on the TV.

The TV button works without a phone app. The phone button requires a live, authenticated connection to the receiver. It cannot wake a closed receiver or grant permanent trust to a new device. If the PC already chose Connect, [approve that specific request](0021-devices-and-guest-access.md) on the TV or a trusted phone within two minutes.

A different device on the home network could win the race. Label the invitation **Send and control playback** so the user knows it includes the shared queue. Limit the window to the selected local interface, one successful request and a short countdown. Loading the page, a bookmark preview, a discovery probe, a refresh or a paired reconnect must never consume it. A request already waiting for approval stays attached to its own prompt. Only a new explicit Connect can claim the window. If it expires unused, the next request gets the ordinary approval prompt.

## Lifetime rules

- **Invitation** — A TV guest QR is a single-use short-lived invitation. Exchange it immediately when scanned and rotate it after use. Keep the secret out of access logs and browser history. A scan cannot make the browser trusted permanently.
- **Visit** — End after [two hours of inactivity](0021-devices-and-guest-access.md#fixed-timeouts), explicit Disconnect or [leaving ATVRelay on the TV](0011-receiver-availability.md). Opening either built-in player keeps the admitted web remote connected. User actions renew the idle timer. Automatic polling and playback events do not. Expiring the two-minute invitation window does not end an admitted visit. An upload already in progress may finish on normal timeout. Explicit revocation cancels incomplete uploads. Keep completed items on the TV.
- **Network change** — Close the open invitation, clear pending prompts and invalidate guest access. Keep the trusted device list. Do not reopen a guest window on restart.
- **Trusted pair** — Keep the pair across restarts, DHCP changes and receiver downtime. A closed or sleeping TV appears as **Paired · offline**. Do not surprise the user by starting old playback or installation requests when it returns.

The browser page can use plain HTTP on a home LAN. Anyone able to observe or modify that traffic might see or change the item. Avoid sending credentials or private session links through it. Use an encrypted native connection for sensitive items. No browser certificate setup, persistent HTTP credential or external server is required. See [browser security contexts](https://developer.mozilla.org/en-US/docs/Web/Security/Defenses/Secure_Contexts) and [session guidance](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html).

## Native pairing

Use **Pair phone** for long-lived trust and the [Home screen guest QR](0015-tv-home.md) for one browser visit. Keep these distinct on TV. A guest QR cannot enroll a permanent key.

1. Choose the TV by [discovery](0001-http-inbox.md#discovery-and-reachability), scan a dedicated pairing QR or enter the address. Verify the TV identity using the QR fingerprint or a vetted manual pairing exchange. Approve permanent trust once on the TV.
2. Remember the two device identities with [Android Keystore](https://developer.android.com/privacy-and-security/keystore) and use established [TLS authentication](https://www.rfc-editor.org/rfc/rfc8446) for subsequent connections. Resolve a changed address and verify the saved identity before sending. Never silently replace a changed key.
3. Show the name, connection status and **Forget**. Forgetting a client on the TV ends its sessions and requires fresh pairing. Resetting an installation can also require pairing again.

## Checks before shipping

- Scan a guest QR, send two items and confirm zero TV approval presses for receipt. Reusing the consumed QR fails.
- Visit from a bookmarked browser without an invitation. One approval by TV or trusted phone covers the visit. Expiry returns the browser to Connect.
- Arm the shortcut and submit two concurrent Connect requests. Exactly one succeeds. Test Cancel, expiry, page previews and a paired phone reconnect during the countdown.
- Complete a long transfer past the invitation deadline. Verify idle polling cannot prolong a visit and explicit Disconnect takes effect.
- Try a wired PC and Wi-Fi TV, changed IP, multicast blocked and client isolation. Use the numeric address when routing works. Explain an unreachable receiver without asking a trusted client to pair again.
- Forget a phone and attempt to reopen the guest window with its old credentials. Reject the request.
- Send and request installation of the same APK through both paths. No remote action can consent to installation.
