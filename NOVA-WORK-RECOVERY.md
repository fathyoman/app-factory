# Nova Agent Integration — Recovery Point

Last updated: 2026-12-29

## Safety checkpoint
- Repository: `fathyoman/app-factory`
- Baseline branch: `main`
- Baseline commit: `caab214c0f2e82ac5f0146e565912a42ce0f55fb`
- Recovery branch created before the integration work: `backup/pre-nova-agent-integration-20261229`
- Working branch: `fix/nova-phone-intent-routing-20261229`
- Pull request: https://github.com/fathyoman/app-factory/pull/63
- Latest recorded working commit at this checkpoint: `9c112c689689d0838fb971f39f9550dc5265e5e5`

## Changes currently on the working branch
1. Direct Arabic screen-action phrases (tap, type, fill, scroll, select, navigate) add `phone_task` to the tools exposed to the model.
2. `ai-agent/control-route.test.mjs` checks that those phrases select `phone_task` and that the actual function declaration is sent to the model.
3. Safe, user-requested `phone_task` jobs no longer show a redundant generic confirmation card before starting. The native `AgentLoop` risk/commitment gates, Accessibility service requirement, and per-app allowlist remain in force.
4. `ai-agent/phone-task.test.mjs` now checks that a safe phone task starts without that generic confirmation.
5. The native capability JSON now reports wireless debugging, Shizuku, root, and Accessibility transport state separately; the chat status line no longer infers wireless debugging from a generic ready shell capability.
6. The agent's Gemini path now uses the screenshot-capable client for eligible remote tasks. Image capture is gated by the per-step foreground privacy check, and sensitive package names are checked again inside the Android screenshot service.
7. Wake word auto-starts in ordinary chat when the user has not manually disabled it and both microphone permission and the offline recogniser are already ready. The bridge checks `RECORD_AUDIO` before opening the mic and does not register an unavailable recogniser. The existing lifecycle still stops wake listening when Nova leaves the foreground; background always-on service is not implemented.
8. Compound Arabic/English sequences (for example, open an app and then navigate/select/change something) route to `phone_task`; the model router selects the vision-capable Gemini path for compound tasks when privacy and network conditions permit.
9. Vision fallback records whether the remote image request actually succeeded, so a local fallback is not logged as a successful remote screenshot request.
10. The capability status formatter names the currently active transport instead of hardcoding wireless debugging as primary; tests cover wireless debugging, Shizuku, root, and no-bridge states.

## Verified so far
- The working branch exists separately from `main`.
- A manual execution of the route extraction confirmed that all four direct-control examples expose `phone_task` in the actual declarations sent to the model.
- The recovery branch points to the baseline commit above.
- A manual run of the capability status formatter correctly distinguished wireless debugging, Shizuku, root, and no-shell cases.
- A direct execution of the safe phone-task handler confirmed it starts without calling the generic confirmation card.
- Manual extraction of the route confirmed five direct and compound Arabic screen-control requests expose `phone_task` in the function declarations actually sent to the model.
- Manual execution of the normal-chat wake hook confirmed default start only when both microphone permission and recogniser are ready, while a saved manual-off choice is respected.
- Manual execution of the bridge status formatter confirmed the active transport is named accurately.

## Not yet verified
- GitHub Actions/CI has not reported a run for the working commit yet.
- No Android build has been completed from this branch.
- No physical-device test has been performed.
- The latest code checkpoint has not yet received a fresh CI run after the final self-map line refresh; earlier CI attempts reached the self-map gate and failed on stale generated line references, which have since been recalculated from the current page. The new diagnostic reports the first mismatching line.
- Normal-chat foreground wake auto-start is wired and covered by lifecycle source tests; background always-on listening is not implemented.
- No live screenshot-to-model end-to-end test has been performed; the wiring is covered by source/unit tests but still needs a device test.
- The generated self-map and human-readable `SELF.md` were updated for the changed tool description and screen source line numbers.

## Resume procedure after an interruption
1. Open the working branch `fix/nova-phone-intent-routing-20261229` and inspect its latest commit.
2. Keep `main` unchanged until all relevant tests and device checks pass.
3. If the working branch is damaged, create a new working branch from `backup/pre-nova-agent-integration-20261229`, then reapply only reviewed commits.
4. Do not claim a tool works because it is declared. Verify declaration, handler, bridge state, execution result, and post-action evidence separately.
5. Do not enable persistent microphone capture without explicit in-app opt-in, a visible foreground-service notification, and Android permission checks.

## Scope still to complete
- Audit the tool declarations against real JavaScript handlers and native bridge methods.
- Make capability discovery reflect live bridge/service state rather than static declarations.
- Fix execution feedback so dispatch is not reported as success without evidence.
- Exercise compound phone tasks through the existing accessibility/agent loop.
- Confirm that the native risk gate still blocks sensitive actions when the generic JavaScript confirmation is absent.
- Verify wireless debugging bridge health and recovery behavior.
- Verify live screen capture, privacy masking, provider handoff, and failure reporting end to end on a device.
- Review wake-word and voice service lifecycle, microphone ownership, foreground-service restrictions, and normal-chat integration; background wake still needs a dedicated foreground-service design and device verification.
- Run JavaScript and JVM tests, then the native Android build, then physical-device tests.

## Resume checkpoint — 2026-12-29 (continued from PR 63)
- PR 63 was reopened for review; it remains a draft and is not merged.
- Current working head at this checkpoint: `df91a0f376b2b57f7813b749928690769718058c`.
- The baseline backup branch remains `backup/pre-nova-agent-integration-20261229`; do not reset or force-push it.
- Additional refinement: direct phone intent routing no longer treats the word «اكتب» alone as phone control. Typing is routed to `phone_task` when the request explicitly refers to a screen field/form/search box; explicit touch, scroll, selection and navigation verbs still route directly.
- Added negative route assertions for ordinary code-writing and memo-writing requests, so they must not be routed to `phone_task`.
- Refreshed `ai-agent/selfmap.json` and `SELF.md` source-line offsets after the routing refinement (the inserted block adds four lines after the previous line 7538).

## Verification state at this checkpoint
- GitHub reports no workflow runs for the current PR head yet; no green CI result is claimed.
- The current execution environment could not clone the repository because DNS resolution for github.com failed. Therefore the Node test suite, Kotlin/JVM tests, Android build and APK build have not been executed here.
- The branch is still not ready to merge. First run `node ai-agent/control-route.test.mjs`, then the full Node test suite, Kotlin/JVM tests and the native Android build in CI or a connected checkout.
- Recheck the generated self-map with `node scripts/gen-selfmap.mjs --check`; if it fails, regenerate with `node scripts/gen-selfmap.mjs` rather than hand-editing generated files.
- Physical-device verification remains required for phone_task, foreground screenshot-to-model, privacy masking, bridge reconnect, and wake-word/microphone ownership.


## Continued audit — 2026-12-29
- Re-fetched PR 63 and confirmed its head is `df91a0f376b2b57f7813b749928690769718058c`; it remains open, draft, unmerged, and GitHub currently reports it as not mergeable.
- Confirmed the recovery branch `backup/pre-nova-agent-integration-20261229` still exists. Do not move or force-push it.
- Rechecked the current PR head for the phone-control route tests, native agent loop, vision client, screenshot privacy guard, bridge status, and wake bridge.
- Source-level review confirms the vision path requests an image only when `canUseImage()` allows it; the Android screenshot method independently checks the foreground package before capture and checks again after capture. This is source inspection, not a live-device privacy test.
- The tool-result classifier treats unprobed writes as unknown rather than verified success; the phone-task start response is a start acknowledgement, not proof that the requested phone operation completed. End-to-end completion evidence still needs device testing.
- No Actions runs were returned for the current head for either `pull_request` or `push`. The GitHub integration available in this session exposes run inspection but no workflow-dispatch action, so no CI run was triggered here.
- The local clone attempt previously failed at DNS resolution for github.com. No Node, Kotlin/JVM, Gradle, APK, or physical-device test is claimed.
- Keep PR 63 as draft and do not merge until CI and device verification are complete.
