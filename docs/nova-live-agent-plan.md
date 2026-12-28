# Nova Live Voice + Visual Agent — implementation plan

This branch implements a first-party Android interaction system. It does not copy PhoneDive source code.

## Baseline discovered on main

- Existing accessibility service can read a numbered accessibility tree and execute guarded actions.
- Existing `SeeWithMeService` owns a microphone session, runs offline ASR, speaks responses, and can invoke the existing `AgentLoop`.
- Existing `AgentLoop.cancel()` is a cancellation hook, but the live voice path currently only recognizes STOP while busy.
- Existing screenshot/OCR path is offline and separate; `NovaUiController.screenshotBase64()` currently returns null.
- Existing `SeeWithMe` parser has STOP and WAIT, but not the complete immediate-control vocabulary.
- Existing widget and floating-share components exist; they are not yet a unified start/stop surface for this agent.

These are source-level observations, not proof of device behavior.

## Delivery rules

1. One capability per commit; tests in the same commit whenever a JVM test is possible.
2. If a capability requires Android hardware or OS behavior, add a documented device-test procedure and label it NOT DEVICE-VERIFIED until tested on a physical phone.
3. No merge to main until all required CI checks pass and a separate review is completed.
4. No screenshot is sent to a provider without a durable audit event containing timestamp, provider, purpose, foreground package, capture mode, and a content hash. Never log raw screenshot bytes or secret field values.
5. Password-like and sensitive editable nodes are excluded from both text and image-provider payloads. For visual payloads, mask their bounds before transmission; if reliable masking is unavailable, do not send the image.
6. Silence, timeout, ambiguity, or lost audio never count as consent. High-risk actions require a fresh explicit spoken or tapped confirmation.
7. Stop is local, immediate, and higher priority than model work. Enforce a hard action/step ceiling and cancel in-flight work.

## Capability plan and acceptance gates

| ID | Capability | Implementation direction | Required verification |
|---|---|---|---|
| C01 | Live voice + live screen, barge-in | One session coordinator owns mic, screen snapshots, speech output, cancellation, and turn state. Duck/stop TTS on user speech; never run two mic owners. | JVM coordinator tests; physical-device barge-in and latency test |
| C02 | Accessibility tree + numbered screenshot | Keep numbered tree as source of actionable node IDs. Add Android 14+ screenshot capture with Set-of-Mark labels; map each number to bounds and a stable screen version. | Node mapping tests; Android 14+ device test |
| C03 | Split-screen understanding | Enumerate interactive windows, preserve per-window bounds/package/numbering, and avoid mixing app identities. | Multi-window unit tests; physical split-screen test |
| C04 | Wait for UI stability | Replace fixed sleeps with event/version tracking plus bounded quiet-window detection; time out safely when no stable frame arrives. | Deterministic event-stream tests; device animation test |
| C05 | Fast app launch | Resolve package/launch intent once, use measured launch path, report elapsed time; never claim sub-second on all devices. | Instrumented timing; per-device result |
| C06 | Hardware echo cancellation | Probe AcousticEchoCanceler availability for the active audio session; enable only when supported and verify acoustic loopback. | API capability tests; Android 13+ device/room test |
| C07 | Model-free commands | Local command recognizer handles stop, wait, resume, silence, close-app request, stop-all, status, and split-screen query before model routing. | Pure parser/state-machine tests; noisy speech device test |
| C08 | Explicit sensitive-action approval | Typed confirmation token bound to exact action + target + expiry. No input/noise/timeout means reject. Money, purchase, send, delete, security actions are guarded. | Security tests including silence, stale token, changed target |
| C09 | Provider adapters | Common streaming session interface; separate Gemini Live adapter, OpenAI-compatible realtime adapter where protocol supports it, and local streaming adapter. | Contract tests + mocked streams; provider integration tests |
| C10 | Quick entry points | Shared coordinator exposed through floating control, volume-key integration where Android permits, Quick Settings tile, and app widget. | Component tests; device interaction tests |
| C11 | Arabic RTL UI and speech | Arabic strings, RTL layouts, Arabic ASR/TTS selection, and accessibility labels for all controls. | Resource/layout lint and screenshot review on RTL device |

## Important platform boundaries

- Android does not provide a universal supported API to force-stop arbitrary other apps. “Close app” must be implemented as a safe, user-visible navigation action (for example Back/Home) unless a privileged, explicitly configured bridge is available. “Close all” cannot mean force-stopping every app.
- Volume-key interception is constrained by Android and OEM behavior; it must be opt-in and tested per device. A Quick Settings tile and widget are reliable alternatives.
- Gemini Live and OpenAI-compatible chat-completions are not interchangeable. The provider interface must distinguish streaming audio/realtime protocols from ordinary HTTP chat completions.
- Acoustic echo cancellation depends on device audio hardware, route, and active audio session. API availability is not proof that speakerphone echo is cancelled.
- Screenshot capture on Android 14+ still requires user-granted/OS-permitted capture access and privacy filtering. A screenshot must not be sent to a provider by default.

## Current status (2026-12-28):
Implemented on the draft branch: pure Arabic immediate-command parser; AgentLoop pause/resume checkpoints; cancellation wakes paused work and attempts transport cancellation for OpenAI-compatible HTTP requests; SeeWithMe routes control transcription through a separate executor while a task is active; AgentLoop calls the existing event-driven accessibility settle wait. JVM tests cover command parsing, pause/resume, cancellation, and settle behavior.

Also implemented: Android 14+ accessibility screenshot capture for vision-capable providers; numbered markers aligned to indexed accessibility nodes; editable/password/sensitive-label bounds are blacked out, and WebView/SurfaceView/TextureView regions are conservatively blacked out. A metadata-only JSONL audit records provider, package, capture mode, SHA-256, and request outcome; a local read-only audit screen is reachable from the live-agent notification.

Split-screen discovery is partial: up to two additional allowed application windows are included as read-only context with window-scoped IDs. Cross-window actions are not enabled.

A Quick Settings tile is now registered. Tapping it opens the existing quick-talk handoff through MainActivity; it does not directly start microphone capture from the background. The existing home-screen widget and floating overlay remain available. The tile must be manually added by the user in Android's tile editor and is not device-verified.

CI run #1477 (head 5012a69) failed at Kotlin compilation. The exact errors were a duplicate `ImageModelClient` declaration in AgentCore.kt and Vision.kt, plus a Double-to-Float mismatch in SeeWithMeService.kt. These three source errors have been corrected on the branch: Vision.kt is now the sole declaration, its interface owns the default provider label, and the ASR confidence is explicitly converted to Float. A fresh Actions run for the corrected latest head has not yet been observed. No physical-device validation has been performed. No APK has been built. No merge is permitted until a fresh CI run on the latest head passes and a separate review is completed.

Not implemented: split-window screenshot composition and safe cross-window actions; sub-second launch measurement; Gemini Live / OpenAI realtime / local streaming provider adapters; global volume-key entry; always-visible main-app audit entry; full RTL review. Actual AEC/barge-in acoustic performance and OEM behavior remain unverified.
### Voice interruption and echo cancellation (draft, not device-verified)
- On Android 13+ the microphone session now attempts to attach the platform `AcousticEchoCanceler` to the active `AudioRecord` session and enables it only when the effect reports enabled.
- If the effect is unavailable or cannot be enabled, the service explicitly reports that limitation and does not listen for barge-in while Nova is speaking.
- When AEC is active, audio captured during TTS is transcribed on the separate command worker. Only high-confidence local STOP / WAIT / SILENCE commands are accepted; ordinary commands and model-directed actions are ignored during playback.
- JVM tests cover the barge-in confidence and command allowlist. Actual acoustic performance, OEM DSP routing, and interruption latency still require a physical Android 13+ device test. AEC availability does not guarantee echo removal on every device.


### Split-screen discovery (partial, not device-verified)
- The accessibility service now enumerates Android application windows via `getWindows()` (the service already requests `flagRetrieveInteractiveWindows`).
- Up to two additional, different-package application windows are included in the screen context only when each package independently passes Nova's allowlist policy.
- Secondary window node numbers are namespaced as `[W<window-id>:<local-id>]` and explicitly marked read-only. The agent prompt forbids using them with `tap(index)`; taps remain bound to the active window's existing render version and TapGuard.
- This is split-screen awareness, not yet cross-window action support. OEM split-screen layouts, two-app screenshot capture, and safe window activation still need physical-device validation.


### Quick Settings entry point (implemented on draft branch; not device-verified)
- Added `NovaQuickTalkTileService`, a user-added Android Quick Settings tile labelled «نوفا».
- Tapping it launches the existing `MainActivity` quick-talk handoff (`quicktalk=true`). It does not start microphone capture directly from the background and does not perform a phone action; the existing in-app flow owns permissions and session start.
- The tile is registered with Android's `BIND_QUICK_SETTINGS_TILE` permission. The user must add it from the system tile editor; Android/OEM presentation and launch behavior still require a physical-device test.
- The home-screen widget already existed before this change and continues to open the same quick-talk flow. The floating overlay/share control also already exists; its single/double-tap behavior is not being silently changed here.
- Global volume-key interception remains unimplemented: Android reserves these keys for system/media behavior and does not provide a reliable general-purpose background hook. Do not claim it works without an explicit supported foreground/accessibility path and device test.
