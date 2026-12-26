# ADR 0004 — Discovering web media on Android

25 December 2026 · **Accepted** · [Design overview](../architecture.md)

## Decision

Build a lightweight, single-tab Android WebView into the phone sender. The primary journey begins at a site's home page. The user follows links, searches or browses categories, opens a video and casts it. Support Android Share and Paste as shortcuts into the same flow. A known direct media URL can skip the browser.

The phone needs to run the page because the first usable media address may appear only after the user presses Play. Inspect the current page's media elements and observe permitted media requests during normal browsing. Load each page once. Skip a separate HTML fetch, site-specific extractors, tabs, full session restoration and ad blocking in the first version.

Include an address bar, Back, Forward, Refresh, a **Videos** button with a result count, and a way to clear saved website sessions. Keep sessions across visits where the site permits. No TV connection is required to browse.

Put **Favorite sites** on the sender home screen. Let the user save, rename or remove a site shortcut and reopen it in one tap. Save the chosen page address and label locally. Avoid saving discovered stream URLs, session tokens or signed links as favorites. Clearing website sessions leaves shortcuts intact.

### Recent pages

Save up to 20 distinct main-frame HTTPS pages on the phone, newest first. Reopen on tap through the normal Browse flow. Keep WebView Back and Forward separate from this list. Record same-document navigation such as an episode change. Ignore failed loads, subresources and direct media. Never persist detected sources in history. Remove fragments and skip queries except short identifiers named `id`, `v`, `ep`, `episode`, `season` or `page`. A page title or path can still contain private information. Keep the list out of diagnostics. Let users remove individual pages, clear the list or disable recording entirely.

## Options and effort

These are rough alternatives for one experienced Android developer, assuming a working sender shell and a playback handoff. They cover an initial usable discovery flow, candidate selection and focused tests. They exclude the TV receiver, pairing, media relay, site-specific compatibility work and production hardening. The rows are total estimates for each option, not sequential tasks.

| Approach | Rough effort | Where it works and what grows over time |
| --- | --- | --- |
| Static HTML parser, e.g. [jsoup](https://jsoup.org/cookbook/extracting-data/working-with-urls) | 2–4 developer days | Fast for explicit video, audio, source and caption URLs in the original HTML. No page interaction. Chasing changing JavaScript and individual embeds quickly increases maintenance. [CastLab](https://f-droid.org/packages/app.fedilab.castlab/) lists HTML parsing. |
| Single-tab [Android WebView](https://developer.android.com/develop/ui/views/layout/webapps/webview) | 1–2 developer weeks | Handles ordinary HTML plus many script-driven pages and user gestures. Needs navigation, cancel, error recovery, session handling and candidate filtering. [Android-WebCast](https://github.com/warren-bank/Android-WebCast) illustrates a page-specific video list. |
| Fuller browser experience | 4–8+ developer weeks | Same starting point for detection, plus tabs, restoration, bookmarks, history, new windows and browsing preferences. More state and regression testing. [Web Video Caster](https://play.google.com/store/apps/details?id=com.instantbits.cast.webvideo) is the UX reference. This estimate does not imply site or feature parity. |

## Interaction

1. **Browse** — Navigate from the home page to a listing and then a video page. Update the Videos count quietly. A preview on a listing must never interrupt browsing or start a cast.
2. **Discover** — Show usable sources as they appear. If the user opens Videos before one is found, suggest “Tap Play on the page to find videos.” No hidden browser or automatic sign-in.
3. **Select** — Show the active player first when identifiable. Group adaptive variants under one master manifest, suppress segments and duplicates, and show host, type, captions and known quality. Offer **Cast** and **Add to Queue**.
4. **Keep browsing** — Closing the video picker returns to the same page and scroll position. Back should return to the listing. On navigation, including a site switching episodes without a full reload, refresh the detected list and ignore late results from the previous page. Keep the TV queue and active playback independent of this list.
5. **Shortcuts** — Shared or pasted pages enter this same tab. A known direct video or manifest goes straight to Cast or Add to Queue. A filename extension is a hint. Avoid consuming a single-use URL in a preflight request.

Pass the selected source to [playback routing](0005-playback-routing.md). Finding a URL does not mean the TV can play it independently. Keep credentials on the phone. If no usable source appears, offer Open in external browser. No DRM bypass.

Sharing a page does not carry the existing browser login into [WebView](https://developer.chrome.com/docs/android/custom-tabs/overview). The user may need to sign in again. Avoid [privileged JavaScript bridges](https://developer.android.com/privacy-and-security/risks/insecure-webview-native-bridges). The TV’s LAN upload page remains a separate, ordinary web page. It cannot inspect other browser tabs.

## Evidence and limits

In an isolated desktop Chromium 156 check, three synthetic pages supplied the same kind of information at different times. The HTML check looked for video and source URLs. The request column used browser test instrumentation. No video was decoded.

| Synthetic page | Original HTML | Rendered tags after interaction | Browser requested the media URL |
| --- | --- | --- | --- |
| Static MP4 source, preload off | Found | Found | No |
| Tap sets MP4 source, preload off | Missing | Found | No |
| Tap fetches an HLS manifest without setting a video source | Missing | Missing | Yes |

This illustrates why both signals matter. It does not establish an Android or real-site success rate. [Android’s request callback](https://developer.android.com/reference/android/webkit/WebViewClient#shouldInterceptRequest(android.webkit.WebView,%20android.webkit.WebResourceRequest)) omits blob URLs and later redirect hops. A browser-local blob alone cannot be handed to the TV. Cross-origin frames and session-bound media also need separate tests.

## Embedded players

The top document may contain only an iframe. A request made when the viewer taps Play can carry the embedded document's address as its referrer. Observe ordinary HTTPS media GETs from the current WebView even when that address differs from the top page. Keep the top page as the cookie boundary. For a cross-origin frame, retain at most the observed HTTPS origins for relay hints and omit browser cookies. Never fetch a playlist to classify it or read another frame's DOM.

In a local Chromium fixture, a page on one host embedded a player from a second host. Tapping Play requested a master playlist on a third host. The top document returned zero media elements and the previous referrer check rejected the request. The regression tests cover retaining the signed URL, suppressing variants, rejecting segments and excluding cross-origin cookies. No live-site playback result is implied.

## Acceptance checks

On an Android phone and a physical TV, open a favorite site's home page, browse to episode A, cast it, return to the listing and queue episode B. Confirm that A keeps playing, B appears once in the queue, and a late preview from the listing never appears as B. Repeat with an in-page episode change and Back/Forward. Verify that clearing site data ends the saved website session without forgetting paired TVs or favorite sites.

Measure time and taps from opening a video page to the first TV frame, wrong selections and repeat sign-ins. Test Share, Paste, static MP4, a script-created player, click-triggered HLS, an embedded player, an expiring URL and a page with no usable media. Record discovery failures separately from playback failures.
