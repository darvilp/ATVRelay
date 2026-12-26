# ADR 0007 — Which devices should casting reach?

25 December 2026 · **Accepted** · [Design overview](../architecture.md) · [Phone relay](0006-phone-relay.md)

## Decision

Use [ATVRelay’s HTTP API](0008-fcast-or-http.md) between the TV and its clients. Defer **Google Cast, DLNA/UPnP AV and FCast** in both directions for the first release. No third-party casting SDK, discovery or listener is required. The TV-hosted browser page remains available without a sender app. If Google Cast is reconsidered later, the use case is sending to a compatible TV without ATVRelay.

## Rationale

A paired home TV already has the receiver, and improving direct playback, fallback and reconnect benefits every session. A second destination adds discovery, session recovery and compatibility tests. It can also produce two destinations for the same TV.

The deciding case is a TV where the user cannot or would rather not install ATVRelay, such as a friend's Chromecast. The [TV-hosted browser page](0001-http-inbox.md) solves the opposite problem. Someone can send without installing an app on their phone, but the TV still needs ATVRelay.

If that situation recurs, test a public MP4 with the [Default Media Web Receiver](https://developers.google.com/cast/docs/web_receiver). Then try a representative HLS stream, captions, pause, seek and reconnect. Check [device formats and cross-origin requirements](https://developers.google.com/cast/docs/media). A stream that relies on the paired phone relay would need a separate solution. The built-in Cast receiver does not inherit the ATVRelay queue, custom player choice, inbox or trust credentials.

## When to reconsider

| User goal | Candidate | What to expect |
| --- | --- | --- |
| Use a Chromecast or built-in Google Cast without ATVRelay on TV | Candidates include the [FCast SDK's Google Cast support](https://docs.fcast.org/sdk/) and a separate build with the [official Google sender](https://developers.google.com/cast/docs/android_sender/integrate). | Evaluate only if Google Cast is prioritized. Keep proprietary dependencies out of the FOSS build. |
| Use another FOSS sender or receiver | [FCast deferred](0008-fcast-or-http.md) | Revisit for a specific third-party app or receiver. Test each direction separately. |
| Reach an older TV that advertises a media renderer | [UPnP AV / DLNA](https://openconnectivity.org/wp-content/uploads/2015/11/UPnP-av-AVArchitecture-v1-20020622.pdf#page=9) | Try a public MP4 and basic remote control on a specific target before investing in broader compatibility. Do not expose phone credentials to it. |

## First test for an optional integration

On a physical TV and a second identified receiver, start a public test video from the phone, pause with the D-pad, seek from the phone and reconnect. Check status on both screens and count launches and prompts. On the paired path, also test a phone file and an authorized session-bound stream.

If the same TV appears through more than one route, show which receiver will open. Never switch destinations automatically on a playback error or send the same video to both. Verify one launch, one queue entry and no loss of the user’s selected destination on retry. These are proposed checks, with no device results yet.
