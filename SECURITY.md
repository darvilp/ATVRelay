# Security

Please [report vulnerabilities privately](https://github.com/darvilp/ATVRelay/security/advisories/new). Use a public issue for ordinary bugs only. Include the affected app and version, Android API level if known, and the shortest steps using dummy data. Describe what you expected and what happened. Avoid sharing real URLs, private files, APKs, credentials, device names, pairing codes, QR images or full logs.

The project is in alpha. Security fixes target the newest development build. Older prereleases do not receive backports. Check [releases](https://github.com/darvilp/ATVRelay/releases) and verify the [signer](signing-cert.sha256). A download checksum cannot establish whether an APK is trustworthy.

## Trust boundaries

- Keep the TV on a trusted private network. Never expose its ports to the internet. The browser inbox uses plain HTTP. Anyone on the network path could observe or modify a session. Close guest visits in Devices or leave the TV app.
- For native access, scan **Pair phone**, compare the numbers on both screens and approve only the phone you recognize. The app pins the TV key. Paired phones can also navigate ATVRelay on the TV. Approval prompts stay on the TV. Forget lost devices on the TV.
- Send only media you have permission to use. Temporary media links, subtitles, headers and cookies can grant access to an account. Do not publish them in a report.
- Check the source of every APK and review Android’s installation prompt. Decline unexpected requests.
- Review **Settings → Diagnostics** before sharing. The app collects a short sequence of fixed event names with relative timing in memory. Export includes app role, app version and Android API level. Nothing is uploaded automatically. Clear it from the same dialog.

For signing and recovery procedures, see [Signing](docs/signing.md).
