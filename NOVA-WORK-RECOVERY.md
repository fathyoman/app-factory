# Nova Agent Integration — Recovery Point

Last updated: 2026-12-29

## Safety checkpoint
- Repository: `fathyoman/app-factory`
- Baseline branch: `main`
- Baseline commit: `235e0faebfb9a737da99443b7e0a605ca3453bb3`
- Recovery branch created before the integration work: `backup/pre-nova-agent-integration-after-redesign-20261229`
- Working branch: `fix/nova-agent-bridge-integration-20261229`
- Previous review: https://github.com/fathyoman/app-factory/pull/63
Latest-main integration branch is based on the redesigned main commit above.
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
