# ADR 0017 — TV player and queue

25 December 2026 · **Player layout, queue panel and D-pad behavior accepted** · [Design overview](../architecture.md) · [Playback rules](0009-playback-controls-and-queue.md) · [Players](0010-player-selection.md)

## Watch full screen

Use one TV interface for ExoPlayer and mpv. Hide it during ordinary playback. Reveal the title, active engine, route, quality, timeline and controls together. The focus ring shows which control OK will activate. Keep captions readable above the controls. Hide the controls after a few seconds of inactivity during playback, except while navigating a menu or adjusting a value.

![TV playback controls with Pause focused and the current route and player visible](../design/tv-player.png)

[Editable layouts for both views](../design/tv-playback.svg) · Static illustrations with sample titles and times.

## D-pad behavior

Use [Android TV playback conventions](https://developer.android.com/training/tv/playback/controls) for play, pause and seeking. Reserve Down for Up Next when the picture is unobstructed.

| Key with controls hidden | Result |
| --- | --- |
| OK | Pause or resume in one press. Show brief feedback. |
| Left / Right | Seek 10 seconds. Hold to scrub to a target and release to seek once. Preserve play or pause. |
| Up | Show controls focused on Play/Pause without pausing. |
| Down | Open Up Next directly without pausing. The Queue button reaches the same panel. |
| Back | Save position, stop playback and return to the previous ATVRelay screen without a confirmation dialog. Keep upcoming items and offer Resume when available. |

When the buttons are visible, Left and Right move focus. Up enters the timeline, where Left and Right adjust the target, OK seeks once and Back cancels. For a live source show the available seek window and **Go live**. Disable unavailable controls. Back closes the topmost menu or overlay first. Consume each key press once, including when a panel closes.

**Audio & CC** opens audio languages and embedded or sidecar captions, including Off. **Options** groups quality, speed, [player](0010-player-selection.md) and [route](0005-playback-routing.md). Show the current values. Player and route changes here apply to this video only. Briefly explain an automatic switch, keep position and pause state where possible and update the visible indicator. Identify the volume target or direct the user to the TV remote.

## Manage the queue without leaving the video

![Up Next side panel with the current item and three queued videos, including one that needs the phone](../design/tv-queue.png)

Open with focus on the first upcoming item. Show **Now playing** separately. Keep the video in its current play or pause state. Up and Down browse. Right or OK opens the selected item's actions. Offer **Play now**, **Move up**, **Move down** and **Remove** where applicable. Keep the item selected after a move. Left or Back returns to the list. Back again returns to the surface that opened the queue.

**Clear upcoming** asks once and leaves the current video and [Inbox](0016-tv-inbox.md) files alone. With no upcoming items show **Nothing queued**. Opening Queue from Home uses the same list and offers Resume or Start over when available. Merely opening the queue never starts playback.

- Follow the selected entry by ID when another controller reorders it. If the entry disappears, dismiss its actions and return to the list. An outdated command cannot target its replacement.
- On natural completion advance once to the next queued item. Stop or Back saves the position without advancing. A missing phone gets **Retry** and **Skip**. Keep direct playback going when the controller disconnects.
- On startup show the saved queue stopped. For external playback, report only the handoff and wait for an explicit choice on return.

## Checks on a physical TV and emulator

Test both built-in players with authorized seekable and live samples. Measure presses to pause, seek and open the queue. Check a held direction causes one final seek and pausing survives a seek. Try embedded and sidecar captions, an engine switch and a phone outage. Reorder and remove the focused item from a phone or browser just before pressing OK. Race Next against natural completion. Verify one transition, no unintended deletion, Back closing one layer per press and Resume after a restart. Hardware and runtime checks are pending.
