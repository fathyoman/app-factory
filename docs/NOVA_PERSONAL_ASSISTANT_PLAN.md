# Nova as a grounded personal assistant

## Product contract

Nova is the stable assistant identity owned by this app. Cloud and on-device models are replaceable reasoning providers. Nova can feel present through explicit app state and useful context; the app must never claim consciousness, feelings, a live location, or personal knowledge that it cannot substantiate.

Every contextual fact should carry its source and capture time. Location, contacts, microphone audio, and other sensitive data stay on-device unless the user gives a clear, purpose-specific consent. Android permission grants alone are not consent to transmit data.

## Current architecture review

- The product is a hybrid Android app: `ai-agent/index.html` holds the chat, tools, and provider routing; Android Java/Kotlin provides permissions, background schedules, native model execution, and encrypted memory.
- `persona.json` and `personality-engine.js` already provide a provider-independent identity snapshot and stable tone/boundaries. `NovaCore` preflights some typed requests but deliberately does not execute actions.
- Personal memory already has bounded entries, secret/money rejection, agent-guess confirmation, AES-GCM encryption, Android Keystore wrapping, and list/delete/clear commands. User-initiated backups exist elsewhere in the app.
- Risk and permission gates already exist for local actions. The `NovaAliveService` is user-controlled and its Telegram bridge has a separate opt-in.
- Context was previously limited to short session-only conversation labels. Device facts/tools exist, but the chat prompt did not consistently show context provenance or freshness.
- Two privacy gaps were fixed in this change: saved personal memory no longer enters cloud prompts until a separate, revocable opt-in; location lookup now asks before accessing GPS and names the external recipient for each one-time purpose.
- Automatic Android backup is disabled by the preceding PR #15 because provider credentials are kept in WebView storage. Manual exports remain user initiated.

## Delivery stages

### Stage 1 — Grounded identity and privacy defaults (this PR)

- Keep the identity/personality profile independent of model selection.
- Require separate user consent before personal memory is included in cloud prompts; default off and revocable.
- Require purpose-specific confirmation before GPS access for a provider lookup. Do not begin background location tracking automatically.
- Include source and age labels for saved memory in model context, and mark agent suggestions unconfirmed.
- Run the new web privacy tests in pull request CI alongside the existing Android unit tests.

### Stage 2 — Context and lifecycle (visible lifecycle implemented)

- Define typed observations for local time, app state, battery/network, and optional location. Each observation should have source, `capturedAt`, age, precision, permission, and sharing policy.
- Implemented a provider-independent visible state machine: present, ready, active, stopped. It follows screen visibility and chat work, and reads background presence only from the existing user-controlled Android service setting. Each displayed state carries its source and update time. No sensors are started by this lifecycle. Android can still stop background processes; the interface does not claim otherwise.
- Build a context summary from observations that are present and fresh. Omit unavailable, stale, or permission-denied values instead of guessing.
- Keep geofences and periodic sensing off by default; make activation, duration, notification, and stop control explicit.

### Stage 3 — Consented personal memory

- Add a first-run explanation and explicit opt-in before saving durable memories. Keep ephemeral conversation context separate.
- Add a dedicated privacy screen to inspect, export, and delete memory and revoke model-sharing consent. Preserve encryption and exclude credentials from all exports.
- Keep memories local by default. Show provenance and age in recall, and ask before treating an agent-inferred fact as confirmed.

### Stage 4 — Safe actions and model portability

- Keep policy, source tracing, permission checks, confirmation, and execution in app-owned code; a provider may suggest tool arguments but cannot grant itself authority.
- Pass the same bounded identity/context contract to local and cloud providers. Redact sensitive observations before network calls and test that denied permissions cannot be bypassed by changing providers.
- Add end-to-end Android tests for permission denial/revocation, lifecycle stop, location sharing, memory export/delete, and confirmation gates on real devices where required.

## Open-source patterns reviewed

The review used public project descriptions as design references, not as code dependencies. [Jandal AI](https://github.com/NickMonrad/kernel-ai-assistant) describes a Brain–Memory–Action separation with deterministic Android actions; [Tavi](https://github.com/MosetiReagan/Tavi) describes private local storage and native tools; [Open Interpreter's sandbox guide](https://github.com/openinterpreter/openinterpreter/blob/main/docs/sandbox.md) demonstrates keeping permissions inspectable and asking before work that needs more access. Nova should adapt these high-level patterns to its existing Android/WebView architecture and keep all added dependencies free and optional.

## Remaining limitations

- GPS permission dialogs and UI confirmations require device-level validation; CI cannot prove the Android system prompt or background behavior on every vendor build.
- Context sources beyond the current clock, explicit tool results, and granted one-shot location are not yet assembled into one signed/typed context object.
- Durable-memory opt-in at initial creation and a unified export/delete screen are follow-up work. Existing explicit `/memory` commands, encrypted storage, and clear/delete controls remain available.
### Offline voice and device scaling

- The Arabic Piper voice is optional and is downloaded only when selected in the voice settings. It runs locally through the pinned sherpa-onnx runtime; no speech text or audio is sent to a voice service on this path. Users can delete the model from the same voice controls.
- The selected model is free for personal, non-commercial use under CC BY-NC-SA 4.0. It is not cleared for commercial use; the license and attribution must accompany redistribution.
- TTS samples available RAM, CPU cores, low-RAM status, and Android thermal status when the user starts/loads the voice. It selects 1–4 CPU threads and backs off during memory or thermal pressure. No continuous sensor or thermal polling runs.
- Screen-driving specialist agents remain serialized because they share one UI and accessibility target. Device upgrades can increase local TTS capacity, but do not safely enable concurrent screen control. Every specialist still inherits the same action gate and confirmation policy.
- Phone adaptation is best effort: Android vendors expose different memory and thermal behavior, and a device-level voice playback check remains necessary.
- The owner can add an explicit `/memory lesson ...` entry for a confirmed, reusable lesson. AI-created skills show their full text in a confirmation sheet before they enter the enabled skill list; no new permission or action is granted by saving one.
- Chat diagnostics record timing counts, not reply text: first model text, first visible text, first speech request, first audio, segment count, and the gap from visible text to sound. This separates model delay from voice-engine delay.
- Online streamed replies begin voice output at a sentence boundary or a safe word boundary after about 96 characters. Other providers that return a complete response can only start speech after their full answer arrives.

- The current plan is an experience roadmap, not a claim that Nova is conscious or continuously aware.

