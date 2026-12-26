# ADR 0016 — TV Inbox

25 December 2026 · **Layout, navigation and cleanup accepted** · [Design overview](../architecture.md) · [TV Home](0015-tv-home.md) · [Receiving items](0001-http-inbox.md)

## One list for everything sent to the TV

Open Inbox to the newest completed item. Put files, APKs, saved links and text together in one list without categories or filters. Show details and actions for the selected item on the right. Keep the [playback queue](0009-playback-controls-and-queue.md) separate. Playing a stream or adding it to the queue does not save a copy.

![Inbox showing a selected APK with package, version, Install and Delete file](../design/tv-inbox.png)

[Editable layout](../design/tv-inbox.svg) · Static example with fictional entries. The selected APK arrived via **Send**.

## Using the remote

- **Up / Down** browse the list. Details follow the selection. Browsing never fetches a URL, launches another app or starts an install.
- **Right or OK** moves focus to the first available action. **Up / Down** choose an action and **OK** runs it. The bright fill and outline follow focus. Keep a subtler highlight on the selected row.
- **Left or Back** from the actions returns to the same row. **Back** from the list returns to Home with Inbox focused.
- From Home, **OK → Right → OK** on the newest saved APK requests Android's installer. A sender that already chose **Install** follows the [direct installer flow](0002-apk-actions.md) without this detour. In both cases, Android asks the TV user to approve installation.

## Show only relevant actions

| Item | Choices on TV |
| --- | --- |
| Standalone APK | Show the app label, package and version when available. Offer **Install** and **Delete file**. Ask about deletion after confirmed success. Deleting the APK leaves the installed app alone. |
| Video or audio file | **Play now**, **Add to queue**, **Play next** when applicable, **Open with** for compatible external players and **Delete file**. Respect the configured [busy default](0009-playback-controls-and-queue.md#sending-a-video) for initial action focus. |
| Saved link | Show the destination host. Offer **Open** if a handler exists, **Play** for a playable source, **Download** for a permitted direct file and **Remove link**. Keep credentials and signed parameters out of previews. |
| Text | Show the message in the detail pane. Offer **Read full text** for longer messages and **Remove**. |
| Other file | **Open with** when a compatible app is available and **Delete file**. Explain when no app can open it. |

## Cleanup on the TV

Keep received items until the TV user removes them. No automatic expiration. Keep individual removal last in the action list and show the item name when confirming. The [post-install question](0002-apk-actions.md#success-and-cleanup) still offers Delete or Keep. A sender cannot browse or delete Inbox contents.

Offer **Clear Inbox** in the header, reachable with Up from the first row. Confirm once on the TV with **Cancel** focused, showing the number of items, space to recover and any exclusions. Limit deletion to the confirmed items. Keep new arrivals, active transfers and files in use by playback, the queue or the installer. Recheck use before deletion and report skipped or failed items. Apply the same in-use checks to individual deletion. Clearing Inbox leaves installed apps, original files on the sender and the playback queue alone.

## When the list changes

Keep the selected item and action stable by ID while new items arrive. If the list is scrolled, indicate new arrivals above it. On removal return focus to a nearby row, never to another item's Delete button. When empty, show **Nothing received yet** with a way back to the QR on Home.

Show active and failed transfers separately from completed items, with progress or a specific reason. Allow Cancel while receiving. For an interrupted upload, tell the user to retry from the sending device. For a failed TV download, offer Retry if the source is still available and permitted. A failed action on an intact file can be retried without retransferring it.

## Checks before shipping

On a TV emulator and a physical TV, send an APK from a desktop browser, disconnect the sender and request installation with the D-pad. Count presses separately from Android's permission and confirmation prompts. Test cancellation and success. Repeat with the sender's **Install** action and verify a single system prompt per attempt. While hovering over an action, complete another upload and check that OK still targets the intended item. Try long filenames, no URL handler, insufficient space, a queued file, a failed transfer and deletion of the last item. No runtime results yet.

Cancel Clear Inbox and check that everything remains. Then confirm while another item arrives and an existing file enters the queue. Verify both survive, the TV reports the actual space recovered and the installed app still opens.
