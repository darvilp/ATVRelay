# ADR 0002 — Send an APK or open Android’s installer

25 December 2026 · **User flow accepted** · [Design overview](../architecture.md)

## Decision

Support signed, standalone APKs. The sender chooses **Send** or **Install**. Both use the same [HTTP submission](0001-http-inbox.md) and private TV inbox. Android supplies the installation and update confirmation. ATVRelay does not add a review screen, a version comparison or a second approval dialog.

| Choice | What happens on the TV |
| --- | --- |
| **Send** | Save the APK. Offer **Install** and **Delete** in Received Files. Leave the installer closed. |
| **Install** | Finish receiving the APK, then open Android’s installer when ATVRelay is visible and idle. If busy or in the background, keep the request pending for the TV user to open. |

The TV user confirms with the D-pad in Android’s own prompt. Both [guest visits and trusted clients](0003-device-pairing.md) can request installation. No remote client can consent, install silently or delete a received file. A guest visit can end before the TV user finishes.

## Success and cleanup

After Android confirms a successful install or update, show **Delete the downloaded APK?** with the filename, size, **Delete** and **Keep**. Deleting removes only that copy from ATVRelay. The installed app and sender’s original file remain intact.

- Keep or dismiss leaves the file available. [Inbox](0016-tv-inbox.md#cleanup-on-the-tv) offers individual deletion and confirmed **Clear Inbox** for completed, inactive files, including retained APKs.
- Failure, cancellation, permission denial or an unknown result leaves the APK available for Retry or Delete. Never infer success merely because the installer closed. No automatic cleanup of completed APKs.
- If ATVRelay is backgrounded when success arrives, offer cleanup once on return. Never interrupt playback to ask about deletion.

## Platform integration

1. Stage one complete standalone APK from a phone or PC, or fetch an approved public direct HTTPS URL. Keep private GitHub credentials on the sender. Display app, package and incoming version in the inbox when available. No separate metadata step is required. Exclude split APK sets, APKS, XAPK and AAB for now.
2. Let Android check [update eligibility](https://developer.android.com/google/play/app-updates), including package identity, signing compatibility and version code. Android’s [reference installer distinguishes updates](https://android.googlesource.com/platform/frameworks/base/%2B/ce552219140802457c58437470c2ee4658240bc8/packages/PackageInstaller/res/values/strings.xml). The Android installer prompt and whether it shows both version numbers remain unverified.
3. If required, use Android’s [per-source install settings](https://developer.android.com/distribute/marketing-tools/alternative-distribution), then resume the same request. Prefer a [PackageInstaller session](https://developer.android.com/reference/android/content/pm/PackageInstaller.Session#commit(android.content.IntentSender)) with [user action required](https://developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams#setRequireUserAction(int)) where supported. Present Android’s confirmation on `STATUS_PENDING_USER_ACTION`. Only [`STATUS_SUCCESS`](https://developer.android.com/reference/android/content/pm/PackageInstaller#STATUS_SUCCESS) for that installation triggers the deletion question.
4. Track the item and Android session together. Repeated HTTP requests, callbacks, restarts or returns from Settings must not duplicate installer or cleanup prompts. Never delete the file while installation is in progress.

## Acceptance checks

On a physical TV and an emulator, try Send followed by manual Install, direct Install, a matching update, signer mismatch, first-use permission, cancel, failure and retry. Verify one system confirmation per attempt when allowed. Verify one cleanup question per success and none on failure. Check both Keep followed by manual deletion and Delete followed by launching the installed app.

## Installer scope

Both [sideloaded APKs](0012-app-packaging.md) declare the installer permission for [their own updates](0023-github-updates.md). The TV also handles third-party APKs through Inbox. On the phone, sharing a third-party APK sends it to the TV and never runs the phone's installer. The phone does not need install access to send files. Assess any store distribution separately.
