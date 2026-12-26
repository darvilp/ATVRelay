# ADR 0019 — Android phone sender

25 December 2026 · **Sender layout, single-result picker and browsing after cast accepted** · [Design overview](../architecture.md) · [Web media discovery](0004-web-media-discovery.md) · [Playback controls](0009-playback-controls-and-queue.md)

## Browse first

Open **Browse** on a normal launch. Keep the destination visible at the top and **Browse**, **Send**, **Remote** and **Queue** within one tap. The TV selector offers [pairing and discovery](0003-device-pairing.md#native-pairing), remembered devices and **Allow next connection** for a connected trusted phone. Reconnect to the last verified TV when available. If it is offline, keep browsing available and let the user choose a different receiver before sending.

![Browse with favorites, a video page and the detected videos sheet while another video plays on TV](../design/android-sender.png)

[Editable layout](../design/android-sender.svg) · Static examples. The sites and videos are fictional. Favorite shortcuts come from the user.

## From a favorite to the queue

1. Tap a favorite, browse the site and open an episode. Keep one tab. The star saves the page as a shortcut. Back returns to the listing. Never store a detected stream as a favorite.
2. Update **Videos** quietly for the current page. Tap it to inspect the results, even if only one source was found. With no results, suggest pressing Play on the page. Avoid interrupting navigation or sending a preview automatically.
3. Show the active video first when identifiable. Group adaptive variants and list distinct previews separately. Include type, host, duration and quality when known. Keep the selected item stable if another source appears. Show [route](0005-playback-routing.md), [player](0010-player-selection.md), quality, audio and caption choices for this item. The user can leave the defaults alone.
4. Put **Play now** first on an idle TV. When busy, the default is **Add to queue** with **Play now** still visible. Honor the selected busy preference. For a clearly identified source and connected TV, aim for two taps from the page, **Videos → Add to queue** or **Videos → Play now**.
5. After confirmation, close the picker and stay at the same scroll position. Show the current title, active route, pause control and queue count in a compact bar. Tap the title to open **Remote**. Return to Browse without reloading the page. The [TV-hosted browser page](0018-browser-sender.md) switches to Remote after Play now. Staying on the site in the native app makes it easy to find the next episode.

## Android Share and Send

Open the appropriate action directly when arriving through [Android Share](https://developer.android.com/training/sharing/receive). Show the destination and let the user review or edit the input before submitting. Opening a share never sends anything by itself. **Send** provides the same choices through a text field and file picker.

| Shared item | Destination and action |
| --- | --- |
| Website | Offer Browse to find a video in the single tab, Send to Inbox or Open on TV. A website login may be needed again. |
| Direct media link | Go straight to playback and queue choices. Also offer saving the link or downloading an eligible file. |
| Phone video | **Stream from phone** uses the selected file while the phone is reachable. **Copy to TV** saves it to Inbox without starting playback. Never switch between these silently. |
| Standalone APK | **Send to Inbox** or **Install on TV**. [Android confirms installation on the TV](0002-apk-actions.md). |
| Other file or text | Preview the filename and size or editable message. **Send to Inbox** copies it to the selected TV. |

Use only the [selected file grant](0006-phone-relay.md). If it expires, ask for the file again. Keep an existing Browse page intact when sharing a file or direct link. On a transfer interruption show the receipt or recovery action without resubmitting a completed operation.

## Checks before shipping

On an Android phone, repeat the journey from a saved site to a listing, then play A and queue B on an emulator and a physical TV. Verify the current page, scroll position and playback survive opening Remote and returning. Test preview-only pages, late source changes, offline browsing, a TV going offline mid-selection, a lost queue acknowledgement and simultaneous editing from the browser. Share a public media URL, a local video and a signed test APK through the actual Android share sheet. Measure taps, time to first frame, mistaken selections and repeat submissions. Runtime checks are pending.
