# ATVRelay signing

Both app IDs use one persistent signing certificate starting with `0.1.1-dev` (version code 2). Check its [SHA-256 fingerprint](../signing-cert.sha256) before trusting a backup. Keep the encrypted PKCS#12 keystore and its password in separate secure locations under the owner's control. Keep a recovery copy outside this cloud workspace. Never check in, paste into chat, log or attach either secret to a release.

## One-time GitHub setup

Use a trusted checkout on a computer with Python 3, JDK 21 and GitHub CLI signed in as an administrator of `darvilp/ATVRelay`. In **Settings → Environments**, create `android-signing`. Under deployment branches and tags choose **Selected branches and tags** and add exactly one **branch** named `main`. Do not add tag rules. The helper checks these restrictions before sending secrets. Run from the repository root.

~~~sh
python3 tools/configure-signing.py /secure/path/ATVRelay.p12
~~~

Enter the keystore password at the hidden prompt. To read a private password file instead, append `--password-file /secure/path/password`. The helper checks the pinned certificate locally before setting `ATVRELAY_RELEASE_STORE` and `ATVRELAY_RELEASE_PASSWORD` as environment secrets through standard input. Never create repository or organization secrets with these names. It refuses to replace existing signing secrets unless `--replace` is given. Use that option only to restore the same key or complete an interrupted setup. Add `--check-only` to validate a backup offline.

Run **Actions → Android APKs → Run workflow** on `main` without publishing. Check that the **sign** job succeeds and the **ATVRelay-signed** artifact contains both APKs and their SHA-256 file hashes. Use the manual prerelease option when ready. The temporary **unsigned-internal** transfer is an input to the signing job.

## Signing boundaries

The build job compiles debug and release variants, exercises the browser and runs unit tests. Pull requests do not enter the signing job. Signing runs on a fresh runner only for pushes and manual runs on `main` in `darvilp/ATVRelay`. The workflow checks both repository name and numeric ID. Forks and pull requests only build and test. The keystore and password are supplied to one step, written to a restricted temporary directory and removed on exit. Signing runs separately from Gradle. The script checks the certificate before signing and checks each finished package again. Publishing uses a separate job without signing secrets. The final read-only job fetches the anonymous public feed and runs the app’s selection logic for both roles. If the feed is delayed, rerun only the failed verification job. Do not recreate the tag.

Missing credentials fail the signing job. Select **none** for a signing test, **prerelease** for a development release or **stable** for a stable release. Restrict write access to trusted maintainers and review workflow changes. The environment allows deployments from the main branch only. Anyone who can change workflows on main or administer the environment could access the signing credentials. Keep that access limited and audit any changes to the signing job. Avoid using pull_request_target with untrusted code.

## Local signing and recovery

Use Bash on Linux with JDK 21 and Android build tools 36.0.0 on a trusted computer. Set `ANDROID_HOME` and choose a new output directory.

~~~sh
./gradlew :phone:assembleRelease :tv:assembleRelease
tools/sign-apks.sh /secure/path/ATVRelay.p12 /secure/path/password ./signed-output
tools/check-apks.sh ./signed-output
(cd signed-output && sha256sum -c SHA256SUMS.txt)
~~~

Do not replace the key or edit the fingerprint to clear a verification error. Recover the original keystore and password. A different certificate normally requires uninstalling the old package. The earlier `0.1.0-dev` APKs and local debug builds have different keys. Save needed Inbox files before uninstalling those packages, then install the signed pair and pair the phone again. Keep the application IDs unchanged and increase both version codes for subsequent upgrades.
