# ADR 0025 — Multi-agent development

25 December 2026 · **Accepted** · [Design overview](../architecture.md) · [Build order](0024-first-usable-release.md) · [Acceptance checks](../acceptance.md)

## Decision

Keep one lead responsible for the running product and Dan's design decisions. Start with that lead alone until the project builds and one submission has a defined request, result and retry example. Add **up to two workers** for independently testable tasks. Bring in a fresh read-only reviewer for high-risk changes and milestone builds. A small fix can stay with one agent.

The useful parallel work is testing different risks at the same time. One worker can discover whether mpv loads on the TV while another tests how a real browser handles a lost response. Both need the same definition of success from the receiver.

## Who makes routine decisions

The lead works through the [entire build order](0024-first-usable-release.md) without waiting for Dan between stages. Choose the smallest reversible option consistent with the ADRs. When two approaches fit, use measured steps, time to recover and repeat success to break the tie. Record consequential choices and the test that supports each one.

The lead resolves conflicts, retries failed builds, fixes regressions and coordinates retests. If a tool or device is unavailable, record the exact gap, try a safe alternative and continue independent work. Ask Dan only when further progress genuinely requires his access, an irreversible decision or a change to an agreed product behavior. Group any remaining hardware checks into [one final walkthrough](../acceptance.md#final-hisense-walkthrough).

## Assignments

| Stage | Lead and integrator | Worker A | Worker B |
| --- | --- | --- | --- |
| Foundation | Project structure, dependencies, manifests, app IDs, protocol and example receipts. Build both shells. | — | — |
| First round trip and playback | TV startup, guest admission, HTTP service, durable receipts, screen wiring and combined build. | TV playback package, local fixture, both player adapters and engine-switch tests. No separate queue. | Bundled web assets and browser tests for QR entry, paste, receipt, reconnect and retry. |
| Private TV build | Authoritative queue, permission boundaries and integration across UI and HTTP. | TV Inbox, private staging, Android installer session and cleanup. | Browser drop, progress, cancel, action choice and remote UI. |
| Native trial | Pairing decisions, shared messages, compatibility and TV session state. | Phone discovery, sharing, WebView and video picker. | TV pairing screens and guest approval, followed by multi-controller regression tests. |
| Phone relay | Review the media access policy and integrate it into both players. | Own the selected-file and web relay across both ends, including cancellation. | Independent controlled media fixtures, range, expiry and interruption tests. |
| Combined candidate | Build and verify both APKs together, check update eligibility and prepare the handoff. | Device-specific updater UI and upgrade tests. | Independent replay of real journeys and failure cases. |

Give a worker a fresh task as the stage changes. A single owner should follow a difficult behavior across both apps when the two halves must change together. Keep one owner of the TV queue, one of the Android installer session at a time and one of the media access policy. Splitting by screen alone risks two different answers to whether an operation finished.

## How a task moves through the team

1. **Agree on the example.** The lead supplies the relevant ADRs, a small input and expected output, allowed paths, one failure case and the acceptance test. For example, resubmitting a completed Play request with the same operation ID returns the same receipt and starts the video once. A deliberate second submission has a new ID.
2. **Isolate the edits.** Use a separate local Git worktree per writer from the same baseline when practical. At planning time only the README is tracked. A fresh worktree would omit the design documents. Provide the same ADRs and project baseline to each worker first. Until then, use disjoint paths in the shared checkout and have only the lead run shared builds. The lead owns root Gradle files, manifests, shared DTOs, migrations and final wiring. A worker needing a contract change brings one failing example back to the lead.
3. **Test locally.** Each worker returns the change, commands run, results and any untested assumptions. A fake receiver can exercise a browser failure. The integrated check must also use the page actually served by the TV. Keep expensive Gradle, emulator and physical-device runs coordinated by the lead.
4. **Integrate one change at a time.** Re-run the shared example after each change. Then run the full journey across the combined apps. If the result fails, return a reproducible case to the owner. Avoid simultaneous fixes to the same files.
5. **Review independently.** Give a reviewer the combined change and acceptance criteria. Prioritize duplicate execution, accidental approvals, leaked credentials, relay scope, focus changes and version mismatch. Ask for a reproduction and expected behavior for each finding. The lead fixes or explains it and records a regression check.
6. **Continue or deliver.** Keep a short record of completed work, remaining failures, test evidence and the next task so another agent can resume without Dan reconstructing context. Move directly to the next stage. After the final review, repeat the checks on the artifacts intended for Dan.

## First worker briefs

**Player task.** Using one authorized sample, show first frame, pause and seek in ExoPlayer and mpv through one interface. Force one recoverable failure. Report the device, ABI, active engine, position before and after the switch, and whether two players ever output audio together. If hardware is unavailable, mark the hardware case pending.

**Browser task.** Use the [shared submission example](0001-http-inbox.md#shared-example-for-the-first-build) to send text from the TV-hosted page. Simulate loss of the first successful response. Retry the original submission, then deliberately send the same text again. Expect one item after the retry and two after the deliberate repeat. Report the browser, clicks, IDs and observed TV rows.

## Working boundaries

Use the dedicated ATVRelay workspace. Keep production signing secrets and publishing access out of agent tasks. Use local test signing for development. Autonomy over development does not authorize commits, pushes, visibility changes, external contact or publication. For future authorized commits, both author and committer must be Dan Payne &lt;3466237+darvilp@users.noreply.github.com&gt;.
