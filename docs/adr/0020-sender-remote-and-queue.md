# ADR 0020 — Phone and browser remotes

25 December 2026 · **Queue actions and Remote-only phone volume keys accepted** · [Design overview](../architecture.md) · [Playback rules](0009-playback-controls-and-queue.md) · [TV player](0017-tv-player-and-queue.md)

## Two views of one TV session

The [Android sender](0019-android-sender.md) and an approved [browser visit](0018-browser-sender.md) control the same TV session. On a phone, give Remote and Queue their own tabs. On a wide desktop, keep playback controls beside the queue so someone reordering episodes can pause immediately.

![Android Remote and a desktop browser editing Up Next for the same TV](../design/sender-remote.png)

[Editable layout](../design/sender-remote.svg) · Static example. The image represents optional poster art. Omit it if unavailable. No live preview or extra media request is needed.

## Remote

- Give paired phones a D-pad with four directions, OK and Back. Open it by default with no current item. During playback, allow switching between the pad and transport controls. Use the same press handling as the physical remote within ATVRelay. Keep navigation off browser visits, system windows and approval prompts. A TV that omits the capability retains its existing playback controls.
- Show the TV, title, engine, route, quality and playback position. Put Play/Pause between the 10-second controls. Keep Previous and Next at the edges and Stop away from this row. Stop saves position without advancing. Leaving Remote alone has no effect on playback.
- Drag to preview a time locally and seek once on release. Keep the paused state. For live video, show the available seek window and **Go live** when behind. Disable seeking if unavailable.
- **Audio & CC** chooses language and captions. **Options** includes quality, speed, route and player for the current video. Offer only choices that the TV and source support. For an external player show the handoff status and where to control it.
- Label the actual volume target as **TV volume**, **Player volume** or **Use TV remote**. Both clients offer on-screen adjustment when supported. For the first release, use the native phone's hardware keys for remote volume **only while Remote is visible in the foreground and controlling an active session**. Return to normal phone volume on a tab change, screen lock, app switch or disconnect. If this cannot be enforced, keep on-screen controls. Verify the [volume behavior](0009-playback-controls-and-queue.md#volume) on physical devices.

## Queue

Keep Now Playing separate from Up Next. Mark dependent items **Needs phone**. Drag by the handle to reorder. Tap the title or its menu to choose **Play now**, **Play next**, **Move up**, **Move down** or **Remove**. A misplaced tap while scrolling cannot switch the video. Offer a short Undo for individual removal. Confirm **Clear upcoming** once. Neither action deletes a file or stops the current video.

## When two people have the remote

Keep the TV authoritative. A seek started on A must never move B. If B starts while the user is dragging, discard the old seek and show B's position. Target queue edits by entry ID. If someone removes the item being moved, cancel the move and refresh the list. Never apply the gesture to a different row. If a change conflicts with another controller's edit, show the updated order before retrying.

During a disconnect, disable controls and show **Reconnecting**. Refresh the TV state before accepting commands again. Do not replay commands from the outage. An expired browser visit returns to Connect. Direct video keeps playing. An unavailable phone-dependent item offers Retry or Skip under the [relay recovery rules](0006-phone-relay.md#while-playing).

## Checks before shipping

Connect an Android phone and a guest browser to the same TV. Test on a physical TV and an emulator. Race Next with natural completion, seek while paused, change tracks during a seek, reorder or remove the same entry from two devices and revoke a browser visit. Verify that edits affect the intended item once. Check physical volume on Remote, Browse, disconnect and phone lock with TV speakers and any available soundbar. Measure command-to-TV delay and how long the other controller takes to catch up. No runtime results yet.
