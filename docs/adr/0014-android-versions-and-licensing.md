# ADR 0014 — Android versions and licensing

25 December 2026 · **Accepted design decision** · [Design overview](../architecture.md) · [Technology stack](0013-technology-stack.md)

## Android support

| Device | Minimum | Reason |
| --- | --- | --- |
| TV receiver | Android TV 8.0, API 26 | Matches the [libmpv 1.1.0 build](https://github.com/jarnedemeulemeester/libmpv-android/blob/v1.1.0/libmpv/build.gradle.kts). Retains support for older TVs without maintaining a second build that omits mpv. |
| Native phone sender | Android 10, API 29 | Limit the browser test matrix on older phones. This is a product choice. The actual [WebView provider and features](https://developer.android.com/develop/ui/views/layout/webapps/managing-webview) must still be checked at runtime. |
| Browser sender | No Android APK required | Test the TV-hosted page on ordinary phone and desktop browsers. Keep file upload, URL handoff and remote controls independent of the native phone app. |

Use the [minimum SDK and target SDK](https://developer.android.com/guide/topics/manifest/uses-sdk-element) separately. Test both minimums, the Hisense and a current Android release. Include [Android 17 with target API 37](https://developer.android.com/privacy-and-security/local-network-permission) for inbound LAN access, denial and recovery. Confirm actual dependency requirements and test both players and paired TLS before advertising compatibility.

## Project license

Use **GPL-3.0-or-later** for the project's own code across both apps and the shared library. One license keeps maintenance simple. The [libmpv Android wrapper](https://github.com/jarnedemeulemeester/libmpv-android/blob/v1.1.0/README.md#licensing) is MIT, but its maintainers identify the bundled native binaries as GPL-3.0-or-later. Only the TV embeds those binaries. A separate permissive license for the phone is an option if there is a reason to maintain two licensing arrangements.

Develop privately and plan to make the repository public once usable. For a [downloadable release](0023-github-updates.md), give recipients access alongside the APKs to the matching source, build scripts, required native dependency sources, license texts and notices. Verify the final dependency set and distribution method against [GPL sections 2 and 6](https://spdx.org/licenses/GPL-3.0-or-later.html). Preserve third-party licenses. This records the decision. Applying license files, changing visibility and distributing builds remain separate steps.
