# ADR 0006 — Serve the selected video from the phone

25 December 2026 · **Storage and mobile data decisions accepted** · Transport and recovery proposed · [Design overview](../architecture.md) · [Route selection](0005-playback-routing.md)

## Decisions

- **Play** can buffer temporarily. It never creates a saved file or reusable offline cache on the TV, even if the user watches to the end. **Copy to TV** is an explicit, separate action. The TV may remember playback position without keeping the video.
- **Allow mobile data.** Use whichever internet connection Android makes available to the phone, including a metered connection. No extra prompt, Wi-Fi requirement or setting. Respect system data restrictions. The phone and TV must still be able to reach one another over the local network. This does not enable casting over the public internet.

Treat the two connections independently. For example, a phone may have a local Wi-Fi connection to the TV while cellular supplies internet access. Follow [Android's default network](https://developer.android.com/develop/connectivity/network-ops/reading-network-state) for upstream requests. Scope traffic for the TV to its reachable local interface. If only the upstream network changes, retry affected media requests without dropping the local session or asking for consent again. A local file needs no internet connection.

## One reader on the TV, two sources on the phone

Let the TV request the data it needs. The phone supplies the original encoded bytes. The TV buffers, decodes, selects tracks, handles the remote and owns the queue. Ordinary streaming uses no phone screen capture, second decoder, transcoding or full download before playback.

~~~text
Control     Phone ── play item, route, metadata ──▶ TV receiver
            Phone ◀──── status and position ───── TV receiver

Media       TV player ── range or segment request ──▶ Paired phone
                                                       ├─ read selected file
                                                       └─ fetch authorized media
            TV player ◀────── encoded bytes ──────────┘
~~~

**Phone file.** Open only the read grant from Android Share or the file picker. For a seekable file, the TV can read the beginning, request an index near the end and jump to a new offset on a seek. Cancel the old read promptly. A [provider may return a pipe](https://developer.android.com/reference/android/content/ContentResolver#openFileDescriptor(android.net.Uri,%20java.lang.String)) or a cloud-backed document. If random access is unavailable, offer **Copy to TV and play** with progress and a storage check. Keep the copy usable after disconnect. Never turn a stream into a saved copy without a choice.

**Web video.** Keep the source address, allowed request headers and permitted session context on the phone. For an MP4, pass through the requested byte range. Stream the response as it arrives. Preserve actual length, range and error semantics, including 206 and 416. A server returning the entire file for a range request cannot be treated as seekable. Limit buffering and concurrent reads. Stop fetching when the TV stops reading. See [HTTP range requests](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/Range_requests).

**Adaptive web video.** The TV needs more than the first playlist. For [HLS](https://www.rfc-editor.org/rfc/rfc8216), resolve relative URLs against the final playlist URL after redirects. Replace permitted child references with opaque relay IDs. Include variant and audio playlists, initialization data, segments, byte ranges, live refreshes and captions. Preserve embedded tracks. Register selected sidecars separately. Fail closed if a required reference cannot be mapped. Handle [DASH](https://developer.android.com/media/media3/exoplayer/dash) separately because its base URLs, templates, segment numbers and timelines can generate new requests. Direct HLS and DASH can ship independently of relay support.

Keep the active item's source independent of the browser's current page so browsing episode B does not break A. Revalidate each upstream destination and redirect. Never forward cookies to an unrelated host or copy a login into the TV. [WebView cookies](https://developer.android.com/reference/android/webkit/CookieManager#getCookie(java.lang.String)) may be partitioned. A page that plays in WebView may still require an unsupported browser session. Stop on sign-in pages, inaccessible media or DRM. No generic fetch endpoint.

## Choosing a transport

Prefer a temporary **HTTPS endpoint on the phone** for ATVRelay's own player. The phone opens it only for active relay work and tells the TV where to connect over the [paired channel](0003-device-pairing.md). The TV requests an opaque resource ID. Verify both paired identities using TLS, scope access to this TV and item, and revoke it on Stop, unpair or expiry. No public directory, arbitrary paths, caller-supplied URLs, shared browser credentials or secrets in logs. Restrict the TV's connection to the verified phone peer. If the local interface disappears or changes address, close the old listener and reconnect through the trusted pair.

[Media3's data source interface](https://developer.android.com/media/media3/exoplayer/customization) lets the TV apply this access policy per request. Test the built-in player first. Do not assume an external player can authenticate to this endpoint or report its position. Offer external playback for compatible direct links and completed copies.

| Alternative | Practical consequence |
| --- | --- |
| Temporary HTTPS on the phone | Familiar range and playlist handling. Requires a reachable phone listener. The phone can send a command to the TV even when the reverse connection is blocked. [Android 17 targeting API 37+](https://developer.android.com/privacy-and-security/local-network-permission) also covers incoming LAN sockets on the phone. |
| [FCast v4 FCompanion](https://docs.fcast.org/protocol/v4/#fcompanion) · [Deferred](0008-fcast-or-http.md) | Requests resources and ranges over an existing FCast connection. Avoids opening a phone port. Revisit only if TV-to-phone connectivity causes problems in practice. |

Avoid a custom socket protocol. [PlayBridge's proxy design](https://github.com/playbridgeapp/playbridge/blob/5817891fc8e1bfc50e423bb33c882b695f439c45/stream-proxy-rust/README.md) illustrates temporary file grants and manifest rewriting. These references establish design precedents only.

## While playing

- Start a visible, stoppable phone foreground service during the user's cast action when relay is needed. Validate [connectedDevice requirements](https://developer.android.com/develop/background-work/services/fgs/service-types#connected-device) for the active TV connection. Avoid an idle server for direct playback. [Android restricts starting a service from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start). A later fallback or queued item may need a tap on the phone.
- Aim to keep playback going with the phone locked or another app open. A 10 Mb/s web stream requires roughly 10 Mb/s into the phone and another 10 Mb/s out to the TV, plus overhead. A truly local file needs only the outgoing leg.
- On brief loss, play buffered data while reconnecting to the same pair. Reopen only a still-authorized source. Start with a 30-second retry limit. Then save position and offer **Retry** or **Skip**. A missing file grant requires reselection. Stop cancels any recovery. Direct playback and completed copies survive the phone leaving.

## Smallest useful test

Start with the same synthetic seekable MP4 via Android Share and an authorized HTTP test source requiring a phone session. Seek both ways, lock the phone, browse to another page, change networks, revoke a grant and press Stop during a read. Test a blocked reverse connection and a non-seekable provider. Compare against direct playback and a completed copy. Repeat on emulators and a physical TV. Measure startup, seek delay, stalls, reconnect time, bytes transferred and phone battery use.

Finish streaming a phone file and disconnect. Verify there is no saved copy on TV. Explicitly copy the same file, disconnect and play it offline. With a reachable TV and a phone that supports simultaneous routes, change just the internet connection to cellular. Verify no extra prompt or duplicate playback. Separately drop the local link while cellular stays available. Confirm the TV enters recovery and the phone never exposes the relay on the cellular interface.

Then test nested HLS with audio, captions, redirected playlists, expiry and live updates. Add DASH relay only after template and timeline tests pass. Verify that an unrelated device cannot read the stream, credentials never reach another origin and phone-only playback never contacts the site from TV. These checks are planned. No Android relay or physical TV result is claimed.

## Automatic recovery

When both playback settings are Automatic, the paired phone can offer a dormant cache for an eligible item. The TV must advertise support and the phone user must leave **Allow caching in Automatic** enabled. Start no writer during direct playback or ordinary relay. After a recoverable relay failure the TV asks this same grant for a progressive cache. Wait for the existing writer if playback fails before completion. A transient I/O interruption can restart once in complete-download mode after cleanup. Refusal, an invalid source or the storage limit ends caching. Never download for a codec error, an explicit route or player choice, or a protected stream.

The complete download is the last native route. If the phone supplied a watch page, the TV can then try the embedded player. Keep one queue entry and invalidate pending polls on Stop, Skip or a manual override. The explicit and automatic routes share the same cache format, limits and lifetime.

## Explicit phone cache

**Cache on phone** is opt-in per item. The app prepares the initial buffer while visible, then hands the writer and temporary file to the existing foreground relay grant. Playback and background filling share the same reservation. Stop, expiry, failed preparation and revocation cancel the writer and retire the file. The TV never receives origin links or a filesystem path for this route.

- For clear, known-length MP4/M4V with a validated prefix and one final media extent, estimate 12 seconds from movie duration and payload size. Use 2 MiB when duration is unavailable. For other accepted layouts, finish verification before starting playback. A forward seek beyond the written prefix can fetch a separate range with a strong ETag. Require the same final URL, validator, exact range and identity encoding. Keep the sequential download authoritative if the server declines. Seek requests may consume extra data.
- For a finite clear MPEG-TS playlist, choose one rendition and store complete segments in one file with an in-memory offset index. A seek promotes a pending segment without starting a duplicate fetch. Charge each segment to the shared limit before writing. Reject encrypted, live, multipart and unsupported manifests. Keep the regular relay available separately.
- Honor **Wait for complete download** for either format. A video-specific choice overrides the saved setting. A failed download never submits a second item or silently switches to an uncached origin.
