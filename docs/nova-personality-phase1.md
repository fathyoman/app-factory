# NOVA Phase 1: persistent identity

Base: APK 1193 source, `79eeae9ee925f6d3c7f6be751616e00e76dd33a0`. The later voice-formatting branch was reviewed, not merged.

## Architecture and scope

- `app/src/main/assets/persona.json` holds the versioned identity, principles, boundaries, style, and owner-assistant relationship. `Persona.kt` reads the already existing `nova_persona` SharedPreferences name. `MainActivity.java` exposes a separate, locally trusted, read-only profile call. The old name setting and legacy voice bridge still work as before.
- `ai-agent/personality-engine.js` builds an immutable identity snapshot, local turn-only emotional cues, a behavior choice, and response-language/length guidance. It does not store feelings, conversation history, or inferred owner traits. Its pattern-based Egyptian Arabic cues are fallible, including with sarcasm and unfamiliar dialects. It does not guarantee a model will follow its instructions.
- `ai-agent/index.html` routes manual keyboard/send-button turns to the new engine when voice replies are off and Live is inactive. Voice replies are on by default; turn them off to try this path. Dictation, speech formatting, live voice, native commands and scheduled flows still use existing paths. Settings shows the saved name after reopening. The full, quick and local model branches use the same identity snapshot. A narrow, standalone question about NOVA's name/identity can be answered from the profile without books, model or network. Existing book handling is unchanged for normal questions. No changes to Gemini transport, RiskGate, model routing, permissions, manifests, or workflows.

## Verification

- `node --test ai-agent/*.test.mjs`: 33/33 Node test results, including 19 new focused tests and 14 existing suite files. Prompt integration uses model and Android-bridge doubles. It covers provider switching, short/long paths, disabled models, Egyptian Arabic variants and negatives, and returns the existing reply bytes unchanged for model output.
- `Persona.kt` and `PersonalityProfileTest.kt` compiled with Kotlin 1.9.22 against Android API stubs; JUnit: 3/3. This checks the profile serialization and validation, not Android lifecycle or the complete app build. When the Android build environment is available, rerun with `gradle :app:testDebugUnitTest --tests 'com.builder.htmlapp.engine.PersonalityProfileTest'`.
- Optional browser smoke (`scripts/nova-personality-smoke.cjs`): Chromium in offline mode exercised both send controls, the selector, the real IndexedDB clear operation, and page reload. The name and identity prompt survived with a simulated native preference bridge; a simple identity query rendered with the simulated model disabled. No external requests or uncaught page errors. Set `NODE_PATH` to a test-only `playwright-core` install, `CHROME_BIN` to Chrome if needed, and `NOVA_PICKER_SCREENSHOT` to capture the selection. No new runtime dependencies.

Not performed: APK build, CI run, phone install or reboot, on-device voice or model-response checks, and Poco C85 RAM, timing, battery or thermal measurements. App settings and chat history use separate stores by design, but only a phone test can confirm native persistence on app/process/phone restart. Test on the target phone with data and Wi-Fi disabled, before and after force-stop/reboot and clearing chat, then compare generated replies under the installed local and cloud models. The local model runtime itself was not changed in Phase 1.

## NOVA Core: where this plugs in

| Role | Existing entry point at 1193 | Phase 1 change |
| --- | --- | --- |
| Conversation and backend selection | `ai-agent/index.html`: `send`, `buildOrder`, `chatGemini`, `chatOAI`, `localAnswer` | One typed-turn personality snapshot enters at `send` and is reused on each eligible backend. Backend selection and transports stay as-is. |
| Local inference | `localbrain/NovaBrain.ask(system, user)` calls `GgufBrain.manager(app).generate(...)` through `LocalBrainManager` / `LlmEngine`; books have a separate `askBooks` path. | Uses the existing argument contract; does not merge runtimes or change book routing. |
| Understanding and memory | `NovaCommands` / `ArabicCommands` handle existing native commands; chat uses WebView IndexedDB and `findMemories`, plus native `Android.memoryContext`. | Does not change command recognition or chat retrieval; persona settings live outside both memory stores. |
| Planning and execution | `AgentCore` / `ModelClient`, `ToolLoop`, WebView `runTool`, native action and approval gates. | No changes to planning, tools, or permission gates. The personality result supplies response guidance only. |

Next Phase 2 integration point: use the already wired `NovaBrain.ask` and `LocalBrainManager` to expose model readiness and offline capabilities through a narrow contract before changing routing. On the Poco C85 8 GB, measure baseline, cold model load, steady generation, and the installed voice workload alone and in combination before enabling overlapping workloads; measure embeddings when they actually exist. No on-device figures are available from this phase.
