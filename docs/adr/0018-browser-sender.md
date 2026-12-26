# ADR 0018 — TV-hosted browser page

25 December 2026 · **Browser layout, uploads and navigation accepted** · [Design overview](../architecture.md) · [HTTP API](0001-http-inbox.md) · [Guest visits](0003-device-pairing.md)

## One page for a phone or computer

Open **Send** with the destination and connection state visible. Keep **Remote** and **Queue** one tap away throughout the visit. Use side-by-side inputs on a computer and stack them on a phone. Switching tabs keeps a draft and any active upload intact.

![Desktop browser after dropping an APK and phone browser after pasting a direct video URL](../design/web-sender.png)

[Editable layout](../design/web-sender.svg) · Static examples of two independent guest visits. The phone shows an idle TV.

Scan the guest QR to start a temporary visit immediately. For a typed or bookmarked address, choose **Connect**. An open **Allow next connection** window admits the request, otherwise [approve it once on the TV or a trusted phone](0021-devices-and-guest-access.md). Keep the page usable for repeat sends until disconnect or expiry. Hide playback details and disable submission until connected.

## Send without a wizard

| Input | Behavior |
| --- | --- |
| Text | Paste or type in **Link or text**, then choose **Send to Inbox**. A message containing a URL remains text. |
| One URL | **Send to Inbox** saves the link. **Open on TV** hands it to an eligible TV app. **Download to TV** asks the TV to fetch a permitted public direct file. Never fetch a preview merely because the user pasted a URL. |
| Direct media URL | Offer **Play now**. When busy, put **Add to queue** first by default and leave **Play now** visible. Respect the [configured preference](0009-playback-controls-and-queue.md#sending-a-video). Play does not copy the file. Use playlists for playback only. |
| Ordinary file | Drop onto **Drop to send** on a computer or use **Send a file** on either device. Begin transfer immediately and show Cancel. A copied video goes to Inbox with no autoplay. |
| Standalone APK | After drop or selection, show the filename, size, **Send to Inbox** and **Install on TV**. Wait for the choice. Install uploads the file once and requests [Android confirmation on TV](0002-apk-actions.md). A busy TV keeps it pending. |

For a private build, download the signed APK using the authenticated computer or phone and send the file. Keep account credentials on that device. Plain HTTP is unencrypted. Use it only on a trusted network. Use the paired native client for sensitive transfers.

Use [ordinary paste](https://developer.mozilla.org/en-US/docs/Web/API/Element/paste_event) in an editable field. Avoid dependence on [clipboard reads requiring a secure context](https://developer.mozilla.org/en-US/docs/Web/API/Clipboard/readText). Provide a [file picker alongside desktop drop](https://developer.mozilla.org/en-US/docs/Web/API/HTML_Drag_and_Drop_API/File_drag_and_drop). Keep these features in the [bundled TV page](0013-technology-stack.md#http-and-browser-ui). A pasted web page can be opened or saved. Finding streams inside it or forwarding a signed-in session belongs to the [native sender](0004-web-media-discovery.md).

## After sending

**This visit** lists only this browser's receipts. Show sending progress, TV receipt and any requested action separately. For example, **Waiting for TV approval** is distinct from **Installed**. If the visit ends before confirmation, tell the user to check the TV. Never infer installation from upload completion. Recheck the existing receipt when authorized after an interrupted response. Never silently repeat playback or an installer request.

On confirmed playback from this browser's **Play now**, switch to **Remote** if the user is still on the submitted view. Keep **Send** open after queue additions, uploads and downloads. Actions from other devices never switch the user's tab. Authenticated guests have the [shared remote and queue](0009-playback-controls-and-queue.md), with no access to browse or delete TV files.

## Checks on phone, desktop and TV

Use the actual TV-served HTTP address on a phone and computer. Measure QR to first send and bookmark to repeat send with preapproval. Target one action after pasting a direct URL, no extra submit after a regular drop and one choice after dropping an APK. Count Android confirmation separately. Try browser paste with clipboard access denied, a keyboard-only file picker, a failed TV download, expiry, two concurrent visits, a busy TV and a lost response. Verify no cross-visit receipts, duplicate playback, duplicate installer prompt or unexpected tab changes. Repeat against a TV emulator and a physical TV. These tests are pending.
