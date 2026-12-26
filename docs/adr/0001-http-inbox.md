# ADR 0001 — One HTTP inbox on the TV

25 December 2026 · **Accepted direction** · [Design overview](../architecture.md)

## Decision

ATVRelay receives files, text and links on the TV. A browser on any ordinary phone or PC can open a page hosted by the TV, paste a URL, send text, select a file or drop a file. A dedicated Android client can use HTTP endpoints directly and add discovery, Android Share and media selection. Receiving requires no sender installation, account, public companion website or URL shortener.

For now, files move **to** the TV only. A sender sees its own transfer receipts. It cannot browse TV storage, fetch arbitrary files back, delete inbox files or use the TV as a proxy. The [playback queue](0009-playback-controls-and-queue.md) is shared among authenticated clients. Removing a queue entry leaves the underlying file intact. Files remain actionable with a D-pad after the sender leaves. A URL requesting Download means the TV fetches the approved public resource.

The [TV-hosted page](0018-browser-sender.md) is a client of the same HTTP API used by the Android app. Both use the same operations, receipts and server-side access checks. An enrolled app reconnects over authenticated TLS. The ordinary LAN page uses a temporary guest session. Identify clients by the credentials they present, never by guessing whether the request looks like a browser. See [trusted devices and guest visits](0003-device-pairing.md).

## Proposed interaction

1. [TV Home](0015-tv-home.md) shows the TV name, address, guest QR and **Allow next connection**. Open **Devices** to manage trusted phones and guests. A trusted phone has the same one-use control when connected. Advertise only an available receiver. The Android client can list nearby TVs and show remembered TVs separately, even when offline.
2. Scanning the guest QR opens a visit immediately. A browser using the address chooses Connect. A one-use window can admit it automatically, otherwise the TV or a trusted phone can [approve the request once](0021-devices-and-guest-access.md). A paired client verifies the TV and reconnects without a prompt.
3. The sender chooses what to send and an optional action. **Send** places the item in the inbox. A link can request **Play**, **Open** or **Download**. An APK can instead request [Install](0002-apk-actions.md). The TV chooses which actions are permitted for this sender, file and current screen.
4. Show the same progress on both ends. Distinguish bytes sent from receipt, pending user confirmation and action completion. Offer Cancel during transfer and Retry after a recoverable failure. Never require a second upload to act on an already received item.

## Proposed API shape

These paths are sketches. API version support for third-party clients and the exact pairing exchange remain open.

| Operation | Meaning |
| --- | --- |
| `GET /` | Serve the self-contained page. No device history or secrets. |
| `GET /v1/info` | Minimal protocol version and connection capabilities. The response cannot establish identity. |
| `POST /v1/visits` | Exchange a QR invitation or request a visit from the Connect button. Return an admitted session or a pending request. Retries reuse the same request. |
| `POST /v1/items` | Submit text, URL or file metadata with the requested action and a client operation ID. Return an item ID and receipt. |
| `PUT /v1/items/{id}/content` | Stream raw bytes into an authorized pending file item. Avoid base64 or buffering the whole file. |
| `GET /v1/items/{id}` | Read this sender’s receipt, progress, pending confirmation or error. |
| `POST /v1/items/{id}/cancel` | Cancel this sender’s pending transfer. No remote deletion of completed items. |

Start with short status polling while an item is in progress. [Playback commands and state](0008-fcast-or-http.md) use the same HTTP API. Avoid requiring a live socket to finish an ordinary transfer.

**Example.** Submitting a standalone APK with `requestInstall` stages one item and requests Android’s own installer prompt. Only the user at the TV can confirm installation. Identical retries reuse the receipt. Changing the requested action under the same operation ID is a conflict.

### Shared example for the first build

Use these examples for both clients and the TV. The short IDs below are illustrative. The receiver serializes concurrent submissions for the same client and operation. Keep the transfer result separate from the requested action.

| Event | Expected result |
| --- | --- |
| Guest G submits text “hello” as operation 41. TV saves item A, then the response is lost. | One completed receipt for A. One visible Inbox row. |
| G retries 41 with the same request, even twice concurrently. | Return A and its current status. No new row or action. |
| G retries 41 with different text or a different action. | Conflict. A is unchanged. |
| G deliberately sends “hello” again as 42. | Create B. Two visible rows. Identical content alone does not indicate a retry. |
| Guest H requests A’s receipt, or G’s visit ends and a fresh visit tries to recover A. | No receipt or item details. Direct the original sender to check the TV if the outcome is uncertain. Never silently resubmit across visits. |
| A paired phone submits Play and loses the response after the TV starts it. | On reconnect, recover the same receipt and current queue. A missing response never starts a new session. |
| A completed APK reaches Android, then the TV process stops before it records the result. | Reconcile the recorded installer session on return. If the outcome is unknown, keep the file, show the uncertainty and let the TV user decide. Never automatically relaunch or delete. |

Persist a unique receipt before dispatching an external action. A storage transaction cannot guarantee what another process did during a crash. Prefer an explicit unresolved result over a duplicate prompt or a false report of success.

## Discovery and reachability

Use Android [Network Service Discovery](https://developer.android.com/develop/connectivity/wifi/use-nsd) with DNS-SD over mDNS. The TV advertises a service name, port and protocol version. Do not publish pairing secrets or trust a name, IP address or advertisement. Re-resolve after a stale address and verify the saved identity. Avoid scanning every LAN address.

Prefer a stable local name where supported and a consistent port for bookmarks. A wired desktop and a Wi-Fi TV can work together. Do not require matching SSIDs or a hard-coded IPv4 prefix. [Multicast discovery](https://www.rfc-editor.org/rfc/rfc6762) is normally local to one link. A known address can still work across reachable home subnets if the router permits it. Keep the one-use switch on the selected home network. No public listener, automatic port forwarding or cloud service.

Show a numeric address and QR even when discovery works. They can bypass a multicast failure. They cannot bypass client isolation, a firewall or a denied network permission. On [Android 17 with target 37+](https://developer.android.com/privacy-and-security/local-network-permission), accepting incoming LAN connections needs runtime LAN access. A system-mediated discovery picker may suffice for some sender connections. It cannot replace the general receiver permission.

Serve page and API at the same origin for the browser. This avoids the public-site-to-LAN requests affected by [Chrome local network access](https://developer.chrome.com/docs/modern-web-guidance/guides/security/local-network-access). It does not guarantee a permission-free experience on every browser and OS.

## Reliability and limits

- Scope each operation ID to a verified client or guest session. Record the receipt and action state before acting. If the response is lost, query the existing receipt or retry the same operation. A completed file is immutable. Never repeat an action just because a response was lost.
- Admit transfers against available space and per-client limits. Stream into private temporary storage under generated IDs. Validate actual length and content, then finalize atomically. A digest can detect changed bytes. It cannot identify a trusted publisher. Never use a sender filename as a filesystem path.
- Keep partial files out of the inbox. Start with retry from the beginning for interrupted uploads. Evaluate [tus](https://tus.io/protocols/resumable-upload) for large files if measured restarts are costly. Download resume instead needs a stable resource validator and matching HTTP ranges.
- Only connection setup can request a new session without existing credentials. Require a valid session for item operations. Use exact browser origin and Host checks, an anti-CSRF header, no permissive CORS and no actions on GET. Do not fetch previews when a link arrives. Before TV fetches, recheck public HTTPS destinations, addresses and redirects, including playlist children. Block private and special-use destinations. The selected phone media channel is separate from arbitrary URL fetching. See OWASP guidance on [uploads](https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html), [CSRF](https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html) and [server-side requests](https://cheatsheetseries.owasp.org/cheatsheets/Server_Side_Request_Forgery_Prevention_Cheat_Sheet.html).

## Why this direction

A phone-hosted file server requires the phone to stay reachable. SMB and WebDAV solve a larger file-management problem. LocalSend already covers browser uploads and remains a useful benchmark. A single TV-hosted HTTP interface also covers pasted links, explicit action requests and consistent receipts for both clients. Protocol compatibility with third-party receivers can be evaluated separately.

## Acceptance examples

Send the same signed test file through a phone browser picker, desktop drop and Android Share. Verify identical bytes and one receipt per submission. Close the sender and act on the file on TV. Repeat after a lost acknowledgement, insufficient storage, revoked access, stale IP and disabled multicast. Verify no duplicate file or action, no transfer without permission and no cross-client access to transfer receipts.
