# ADR 0012 — One Android project, two standalone APKs

25 December 2026 · **Two APKs in one shared project accepted** · Module layout and release details proposed · [Design overview](../architecture.md) · [Technology stack](0013-technology-stack.md)

## Decision

Build **ATVRelay TV** and **ATVRelay Phone** from one shared Android project in the existing repository. Produce a complete, independently installable APK for each role. Neither requires split APK installation. Use distinct application IDs. The proposed release workflow uses one version number, one release and two clearly named downloads.

Install **ATVRelay-TV.apk** on a physical TV. Anyone with an approved browser visit can then send files and links, request installation, manage the queue and control playback. Install **ATVRelay-Phone.apk** on Android for sharing from other apps, a built-in browser, stream discovery, remembered pairing and phone relay. A PC needs no installation.

## Tradeoffs

| Consideration | One universal APK | Separate TV and phone APKs |
| --- | --- | --- |
| Sideloading | One file works on either device. Still install it on each device that needs the native app. | Choose the correct download once per device. Clear names and a TV-first release page help. |
| Delivery | Every standalone copy includes both roles, including the native TV playback engines. | Phone updates omit the TV engines. TV updates omit sender-specific code. Measure actual sizes after a build. |
| Permissions | One manifest covers both roles. | Both GitHub builds declare `REQUEST_INSTALL_PACKAGES` for [self-updates](0023-github-updates.md). Only the receiver accepts third-party APKs for installation. |
| Maintenance | One application ID and one release artifact. Still need distinct touch and D-pad flows and tests on both devices. | Two manifests, app IDs and signed outputs to maintain. Each can be patched independently and tested against the other. |
| Future roles | Convenient if the same device regularly switches between sending and receiving. | A new role on a device would require another install or a packaging change. No role switching is planned. |

[Android recommends a single app](https://developer.android.com/training/tv/get-started/create) for mobile and TV in general and supports different launcher activities. ATVRelay's two roles have different jobs, permissions and native dependencies. [PlayBridge](https://github.com/playbridgeapp/playbridge#readme) is a relevant example of separate phone and TV downloads. A [Play App Bundle](https://developer.android.com/guide/app-bundle) can optimize delivery, but the immediate comparison is between standalone sideloadable APKs.

## Keep the project small

Use three [Gradle modules](https://developer.android.com/studio/projects) initially.

| Module | Owns |
| --- | --- |
| `:tv` | D-pad interface, HTTP server and bundled web page, inbox, Android installer, persistent queue, ExoPlayer and mpv |
| `:phone` | Touch interface, Android Share, WebView, discovery, remote, phone media relay and the phone's own update prompt |
| `:protocol` | Shared Kotlin definitions for HTTP messages, paired device identities, commands, receipts, errors, capabilities and compatibility tests |

Each app keeps its own private state and credentials. Test the bundled browser against the same HTTP examples. Avoid separate repositories, a third installer app or an independent web deployment. [Product flavors](https://developer.android.com/build/build-variants) could produce two APKs too, but separate app modules make the distinct launchers and dependency lists easier to follow. Reserve a TV flavor for a future distribution that requires it.

## Verification before release

- Inspect the [merged manifests](https://developer.android.com/build/manage-manifests) and packaged libraries. Confirm both GitHub builds declare `REQUEST_INSTALL_PACKAGES`. Keep mpv and the [Inbox installer](0002-apk-actions.md) exclusive to the TV. Verify that the phone's updater rejects every other package. Assess [Google Play eligibility](https://support.google.com/googleplay/android-developer/answer/12085295?hl=en) separately before any store release.
- Maintain [application ID and signing continuity](https://developer.android.com/google/play/app-updates) per app. Upgrade the phone and TV in either order without losing trust, queue or settings. Even a universal APK can have different installed versions on two devices.
- Use the API version and capabilities from `/v1/info` to handle mismatches. Verify both upgrade orders with the previous release. Hide unavailable operations and explain which device needs an update if there is no compatible protocol. Verify browser-only use with just the TV APK installed.

No build, size measurement or device test has been performed for this proposal.
