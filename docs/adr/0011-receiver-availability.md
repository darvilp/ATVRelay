# ADR 0011 — When can the TV receive something?

25 December 2026 · **Foreground-only TV receiving accepted** · [Design overview](../architecture.md) · [Pairing](0003-device-pairing.md) · [Playback](0009-playback-controls-and-queue.md)

## Decision

Open ATVRelay on the TV and it is ready to receive. After first-run permission setup there is no Start button or need to stay on the QR screen. Keep receiving while browsing the inbox or watching video in either built-in player. Opening the app never starts playback by itself.

The first release accepts new work only while ATVRelay is in the foreground on the TV. No background timer, always-on listener, boot startup or remote wake. This restriction applies to the TV. The [phone relay](0006-phone-relay.md) still needs to support an active stream while the phone is locked.

| TV state | Sender sees | Behavior |
| --- | --- | --- |
| ATVRelay open and idle | **Ready** | Accept paired clients and approved browser visits. A Play request starts playback. Install opens Android's confirmation when ready. |
| ExoPlayer or mpv active | **Playing** or **Paused** | Keep the remote and queue available. Apply the [busy default](0009-playback-controls-and-queue.md#sending-a-video). Accept files without covering the video. Hold installer requests. |
| Home, another app or an external player | **Open ATVRelay on TV** | Stop advertising, close the listener, reject new requests on existing connections and end guest visits and invitations. Pause built-in video and save position. An external player controls its own playback. |
| Asleep, force-stopped, rebooted or unreachable | **Paired · offline** | Keep the trusted identity. Retry discovery or the last address and verify the TV. Do not infer whether it is asleep or the network is down. Never silently replay an old command. |

On return, restart receiving automatically, let trusted phones reconnect without pairing again and restore the queue stopped. A browser whose visit ended reconnects through the normal invitation or approval flow. Brief system dialogs and Android's installer must not reset pairing or discard a receipt. Handle an outstanding installer result once, without launching the installer again.

## Proposed handling of transfers already in progress

Allow an already accepted transfer to finish on its existing connection if Android permits. Do not start a background service or keep the listener open for it. Explicit revocation cancels incomplete transfers. Only verified, complete files enter the inbox. If interrupted, show **Open ATVRelay on TV to retry** and retry from the beginning. If only the acknowledgement was lost, check the existing receipt where authorized before retrying. Never repeat a Play or Install action on reconnect.

For a PC in another room, leave ATVRelay open on the TV. Use [Allow next connection](0003-device-pairing.md#shortcut-for-a-pc-in-another-room) from the paired phone at the desk, then connect from the PC. This shortcut cannot start a closed receiver.

## If background receiving is revisited

Dan would prefer an explicit **Play now** request to bring ATVRelay forward and start playback where Android permits. This is a future preference only. It would not grant remote permission to approve an APK installation.

## Platform constraints

- [Android 17 targeting API 37+](https://developer.android.com/privacy-and-security/local-network-permission) requires local network access for the TV's incoming connections. Explain denial locally. Do not advertise Ready until the listener works.
- Android [restricts launching activities from the background](https://developer.android.com/guide/components/activities/background-starts). A running service does not guarantee that a remote command can bring up a player or installer. A sender must distinguish **received** from **playing** or **installed**.
- Respect [TV Ambient Mode](https://developer.android.com/training/tv/playback/ambient-mode). Keep the screen awake during user-initiated video playback. Let a paused video or idle QR screen time out. [Low Power Standby](https://developer.android.com/reference/android/os/PowerManager#isLowPowerStandbyEnabled()) can suspend network access even for foreground services. Never promise availability during sleep.

## Acceptance checks

On the Hisense and Android TV emulators, measure launch to first successful phone request and repeat sends from the browser bookmark. Queue B while A plays in each built-in engine, including during an engine switch. Press Home during a large upload, then try a new request using the old address and a still-open browser. Check that neither can start new work. Repeat with VLC, an installer prompt, sleep, wake, force-stop and reboot. Verify trusted reconnect, guest expiry, intact queue, no partial files and no duplicate playback or installer prompt. No device results yet.
