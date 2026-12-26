# ADR 0023 — Independent updates from GitHub Releases

25 December 2026 · **Public distribution once usable and self-updates on both devices accepted** · [Design overview](../architecture.md) · [Settings](0022-settings.md) · [Two APKs](0012-app-packaging.md)

## Amendment for 0.1.3-dev

Public GitHub releases now have two channels. Stable uses GitHub’s latest release. Development checks the 30 most recent releases and includes stable builds as well as `-dev` prereleases. Both ignore drafts and older Android version codes. A saved device choice takes priority over the installed build’s default. There is no automatic polling.

CI writes a version-code marker in each release body after checking that the signed TV and phone packages agree. GitHub supplies asset sizes and SHA-256 digests. These replace the proposed extra manifest. The client requires the exact GitHub asset for its role and tag, then checks the bytes, installed package ID, matching signer, version name and strictly higher code. Android handles final confirmation. The current manual flow is in the [README](../../README.md#updating). The following original design includes future work such as automatic checks and installer result tracking.

## Decision

Develop privately and use manual updates until ATVRelay is usable. Plan to make `darvilp/ATVRelay` public at that point. Changing visibility and publishing releases are separate future actions. Skip private-release integrations, GitHub sign-in and credentials in both apps.

For public GitHub builds, **ATVRelay TV** and **ATVRelay Phone** each check for and install their own update independently. Neither device needs a paired connection or the other app. The web page updates with the TV APK. Both native apps declare `REQUEST_INSTALL_PACKAGES`. The phone uses that capability only for its own verified APK. Only the TV supports [third-party Inbox installation](0002-apk-actions.md). No LAN request can authorize a self-update.

## What the user sees

![TV and phone each showing a newer release for their own app and a local Update now action](../design/updates.png)

[Editable layout](../design/updates.svg) · Illustrative release numbers and notes. These are static designs.

1. Open **Settings → About & diagnostics → Updates**. Show installed version, available version, last successful check, short release notes and **Check now**. Proposed automatic check frequency is once per 24 hours on foreground launch. Keep checks asynchronous. A failed check never blocks LAN use.
2. If a newer stable build is available, show a small indicator in Settings. **Later** leaves playback and transfers alone. **Update now** downloads only this device's APK into private storage. Show progress, Cancel and Retry. Never replace the TV app during playback or transfers, or the phone app during an active relay or upload. Wait for an explicit action after activity ends.
3. Verify the file before opening the installer. If [permission for this install source](https://developer.android.com/reference/android/content/pm/PackageManager#canRequestPackageInstalls()) is missing, explain why, open Android's source settings and resume the same attempt on return if allowed. Request access only when installing. Denial leaves normal features available.
4. Present [Android's system confirmation](https://developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams#setRequireUserAction(int)) on the device being updated. Require a local user decision even if the app could otherwise qualify for unattended installation. No extra file manager step. Never infer success from the installer closing.
5. Record the target version and installer session before handing off. On the next launch reconcile the installed version, remove completed staging files and show the result. Do not reopen an installer after a lost response. Preserve trusted pairs, preferences, Inbox contents, queue and resume positions. Refresh a stale browser client after a receiver upgrade.

## Release checks

- Read [the latest published stable release](https://docs.github.com/en/rest/releases/releases#get-the-latest-release) over HTTPS. Skip drafts and prereleases. Use [conditional requests](https://docs.github.com/en/rest/using-the-rest-api/best-practices-for-using-the-rest-api#use-conditional-requests) when available. Show the last successful check and a useful error for missing or incomplete data, offline status or rate limits. Never report **Up to date** from a failed check.
- Proposed release assets are `ATVRelay-TV.apk`, `ATVRelay-Phone.apk` and a small build-generated `update.json`. Include each role's application ID, version name, integer version code, minimum SDK, asset name, size and SHA-256. Resolve the [matching asset](https://docs.github.com/en/rest/releases/assets#get-a-release-asset) on that exact release. Do not take download URLs from LAN clients or release notes.
- Offer only a strictly higher version code. Check device compatibility and storage. Verify the actual APK's size, digest, package ID, version and signing identity before handoff. A digest checks byte identity. Trust depends on signing continuity and [Android's update checks](https://developer.android.com/google/play/app-updates). Reject wrong-role APKs, signers outside the accepted lineage, duplicate versions and downgrades. Never suggest uninstalling to resolve a mismatch.
- For private development builds, skip polling the private repository. Use a manual upgrade to the first public build if needed. Plan stable application IDs and signing identities before distributing builds intended to upgrade in place. Keep debug signing separate. Include [matching source and notices](0014-android-versions-and-licensing.md#project-license) at publication. Any future Play build needs a separate [store update path](https://support.google.com/googleplay/android-developer/answer/12085295?hl=en).

## Checks before shipping

Use two signed test versions and controlled release responses. Exercise **Check now → Update now → Android confirmation** on a real phone, the Hisense and emulators, including each device with the other offline. Test permission denial, cancellation, retry, process replacement and both upgrade orders. Verify one installer prompt per attempt, preserved state and no automatic playback. Check that a shared unrelated APK cannot start the phone installer. Try a wrong role, invalid signer, corrupt asset, interrupted download, stale version, missing asset, prerelease and unavailable GitHub. Keep private development usable without authentication. Runtime checks are pending.
