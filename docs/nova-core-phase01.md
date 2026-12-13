# NOVA Core, Phase 0 and 1: personality, intent and context slice

Base: delivered 1193 source, `79eeae9ee925f6d3c7f6be751616e00e76dd33a0`. Nothing else is required.

This series has two commits and applies directly on that commit:

1. the core: four new modules plus a standalone test suite, all new files, no existing file touched;
2. the adapter: the typed-chat clarification wiring in `ai-agent/index.html`, the connection the owner
   approved in Telegram (his "اوفق" at 22:29:51 Cairo, answering the question anchored to 109903926).

It does not include, require or touch the earlier identity patch. No Kotlin, Java, workflow, Guardian
or native file is touched. The identity engine is an optional injected dependency: the core runs and
is tested without it, using a synthetic fixture.

## Baseline record (Phase 0, step 3)

| Item | Value |
| --- | --- |
| Base commit | `79eeae9` ("تليجرام اختيار صريح..."), the delivered 1193 source |
| Where that commit lives | tip of `origin/dev/nova-background-local`, `origin/dev/nova-persona-consistency`, `origin/nova/agent-in-chat` |
| `origin/main` | `a5d520d`, **12 commits behind** `79eeae9` (`git rev-list --left-right --count origin/main...79eeae9` → `0 12`) |
| Worktree before changes | clean, on a read-only clone of the public repo |
| Tests before | `node --test ai-agent/*.test.mjs` → 14/14 pass |
| Tests after | 62/62 pass (14 existing + 35 core + 13 adapter) |
| Build tools here | `java` 11 JRE only. No `gradle`, no `kotlinc`, no `javac`, no Android SDK (`ANDROID_HOME` unset) |

Because the delivered base is 12 commits ahead of `main` and is not on `main` at all, any release or
diff comparison has to name `79eeae9` explicitly. Comparing against `main` would silently mix in
unrelated history.

Not done here, and not claimed: no APK build, no Gradle task, no Kotlin or Java compile, no CI run,
no phone install, no on-device check. This environment cannot build the app; that is a limitation of
the environment, not a pass.

## What the existing project actually contains (Phase 0, step 1)

Read from the source at `79eeae9`, not assumed:

- **Entry point and navigation**: `app/src/main/java/com/builder/htmlapp/MainActivity.java` hosts the
  chat WebView and exposes 130 `@JavascriptInterface` bridges (`NovaVoice`, `NovaAvatar`, `NovaTg`,
  `NovaTheme`, `NovaBrain`, `NovaBridge`, `nova2`, `agentRun`, updater, and others). Trusted-caller
  checks gate the bridges (`isTrustedCaller()`).
- **Chat pipeline**: `ai-agent/index.html` (~7.3k lines) holds `send`, `buildOrder`, `chatGemini`,
  `chatOAI`, `localAnswer`, `findMemories`, `runTool`, the IndexedDB chat store, named chats
  (`chatNew`, `chatSwitch`, `clearChat`), and the provider order. `voice-layer.js`, `mic-layer.js` and
  `gate-dialog.js` load before it.
- **Deterministic Arabic commands**: `ArabicRouter.kt` → `ArabicCommands.kt` (`ArabicParser`) returns
  a sealed `Cmd` set (open app, settings, flash, volume, call, sms, alarm, timer, url, search,
  folder, install, tell time, reply, refuse) with `needsConfirm` for the sensitive ones. It runs
  before any model call, and a matched command never reaches the model.
- **Agent loop and gates**: `engine/AgentCore.kt`, `ToolLoop.kt`, `ModelClient`/`ModelRouter.kt`,
  `ProductionActionGate.kt`, `PermissionGate.kt`, `RiskMatcher.kt`, `CommitmentGate.kt`,
  `TypedTextGate.kt`, `PrivacyGuard.kt`, `CapturePolicy.kt`, `CheckpointGuard.kt`, `TapGuard.kt`.
  Money and sensitive-app rules are enforced here, not in the WebView.
- **Local inference**: `localbrain/` (`NovaBrain.kt`, `LocalBrainManager.kt`, `LlmEngine.kt`,
  `GgufEngine.kt`, `JniLlamaEngine.kt`, `ModelFileCheck.kt`, `SqliteMemoryStore.kt`,
  `EgyptianAnswer.kt`), reached from the page as `NovaBrain.ask` / `NovaBrain.askBooks`.
- **Memory**: `NovaMemory.java`, `PersonalMemory.kt`, `PersonalMemoryStore.kt`, `PerAppMemory.kt`,
  `MemoryCommand.kt`, plus the WebView's IndexedDB history.
- **Voice**: `native-tts/` (`NativeTts.java`, `MicQuiet.java`), `voice-layer.js`, `mic-layer.js`,
  `engine/asr/`, `engine/avatar/`.
- **Updater**: `ApkUpdateService.java`, `ota/`, `ai-agent/updater-vc.test.mjs`, release workflows.
- **Build**: `build.gradle`, `settings.gradle`, `app/src/main/cpp-llama`, `jniLibs` for four ABIs,
  12 workflows under `.github/workflows`.

## What this slice adds (Phase 0 step 5, Phase 1)

New files under `ai-agent/nova-core/`, plus two test files:

| File | Responsibility | Interface |
| --- | --- | --- |
| `nova-core/log.js` | Structured trace records | `NovaTrace.create(now) → {op, record(entry), records()}` |
| `nova-core/intent-engine.js` | Intent, confidence, parameter validation, one question | `NovaIntent.understand(text)`, `.requiredSlots(intent, slots)`, `.questionFor(slot, intent, reason)`, `.fillSlot(intent, slot, value)`, `.parseTimeValue(value)`, `.normalize(text)` |
| `nova-core/context-engine.js` | Bounded session context and follow-up resolution | `NovaContext.create({maxTurns}) → {observe(result), resolve(text), snapshot(), reset()}` |
| `nova-core/core.js` | The coordinator that returns a decision or a plan | `NovaCore.planTurn({text, profile, personality, context, now})` |
| `ai-agent/nova-core.test.mjs` | 35 core tests, no app and no identity module needed | `node --test ai-agent/*.test.mjs` |
| `ai-agent/nova-core-wiring.test.mjs` | 13 adapter tests against the real page in a VM | same |

Intents are a closed set: `identity`, `device_action`, `screen_task`, `memory_recall`,
`library_question`, `info_question`, `chit_chat`, `unclear`. Each has required parameters, and a
missing or invalid parameter produces one question instead of a guess.

Every result is frozen and carries `executed: false`. A plan is at most three steps, and each step
names the existing component that would do the work later (`personality_profile`, `model`, `books`,
`memory_search`, `native_router`, `owner_confirmation`, `agent_loop`). NovaCore does not call a
model, a tool, the network, or storage, and it does not execute anything.

Decisions:

- `plan`: intent and parameters are complete.
- `clarify`: one question. Covers a missing parameter, an invalid clock time, a follow-up answer that
  repeats a value already filled (asked again instead of trusted), two intents that fit equally well
  (for example "افتح واتساب وابعت لساره" fits both the native router and a full task; the question
  then names the two routes that tied), a back-reference with no history, a back-reference while a
  question is open (the same question is repeated, not lost), and a new recognised command that
  arrives instead of an answer (it is handled as a new request, never swallowed as the value).
- `refuse`: a money or password/verification-code request. This is advisory wording only: a
  heuristic string match, not an enforcement boundary. The enforcing gate remains
  `ProductionActionGate` / `RiskMatcher` on the native side, untouched. A refused turn returns no
  parameters, no resolved follow-up text, and leaves nothing in the session context. **It is not
  wired into the adapter** (see below).

The identity engine is injected, not assumed: `planTurn({personality})` takes any object with a
`turn(profile, text)` method, falls back to `window.NovaPersonality` when present, and degrades to a
`personality_unavailable` warning when there is none. The tests use a synthetic double, so the core is
proven without shipping an identity module or changing `persona.json`.

### Structured trace

Each record has `ts`, `module`, `op` (one per turn, `op-<n>`), `stage`, `duration_ms`, `result`
(`ok` / `skipped` / `failed`), `error_class`, and `recovery`. Records never contain the message
text, model output, tokens, names or any other personal data: a test sends a turn containing a
fake secret and asserts the trace does not contain it. Stages today: `identity_snapshot`,
`resolve`, `understand`, `fill_slot`, `boundary`, `decision`.

### Context limits

Session-only and in memory: no IndexedDB, no SharedPreferences, no file, no prompt injection of old
turns. At most 12 turns, each stored as intent, decision, reason, subtype, a bounded topic (120
characters) and confidence. `snapshot()` reports `storedText: false`, and `reset()` clears it. The
context does not survive a page reload, and it is not shared with the native side. The page resets it
on `clearChat`, on `chatSwitch` and on `chatNew` (which goes through `chatSwitch`).

## Design of the rest of the core (Phase 0, step 4): interfaces, not code

These are the contracts the next phases should implement. Only the four rows marked implemented exist.

| Component | Responsibility | Contract | Status |
| --- | --- | --- | --- |
| `NovaPersonalityEngine` | One immutable identity snapshot per turn | `turn(profile, text)` — injected | separate, not part of this series |
| `NovaIntentEngine` | Intent, confidence, parameter validation | `NovaIntent.understand(text)` | implemented here |
| `NovaContextEngine` | Bounded session context, follow-up resolution | `NovaContext.create()` | implemented here |
| `NovaCore` | Coordinate the three above into one decision | `NovaCore.planTurn(request)` | implemented here |
| `NovaLocalBrain` | Model readiness and offline capability in one contract | `ready() → {installed, model, ramOk, reasons[]}`, `ask(system, user)` reused as-is | designed only |
| `NovaMemoryEngine` | One recall contract over `findMemories`, `Android.memoryContext`, `SqliteMemoryStore` | `recall(query, {limit}) → {items[], source, truncated}` | designed only |
| `NovaAssociationEngine` | Link a topic to earlier topics without inventing facts | `relate(topic) → {links[], confidence}` | designed only |
| `NovaReasoningEngine` | Bounded reasoning over supplied evidence only | `reason(question, evidence) → {answer, cited[], confidence}` | designed only |
| `NovaTaskPlanner` | Turn a plan from `NovaCore` into ordered steps with preconditions | `plan(intent, slots) → {steps[], approvals[]}` | designed only |
| `NovaToolRegistry` | Describe existing tools to the planner without granting them | `list()`, `describe(name)`, `risk(name)` | designed only |
| `NovaExecutionEngine` | Execute an approved plan through the existing gates | `run(plan, approval) → {steps[], stoppedAt}` | designed only |
| `NovaVerificationEngine` | Check that an executed step had the intended effect | `verify(step, before, after) → {ok, evidence}` | designed only |
| `NovaErrorMemory` | Record a failure class, the fix and the outcome | `record(error)`, `suggest(errorClass)` | designed only |
| `NovaCodeGuardian` | Local protected-file check | `tools/code-guardian/guardian.mjs check` | separate series |

Each row names an existing entry point so the next phase reuses what is already there instead of
adding a second runtime.

## Verification

- `node --test ai-agent/*.test.mjs` → **62/62 pass** on Node 22.24.0 (14 existing + 35 core + 13
  adapter).
- The 35 core tests cover: a complete question planned to the model route; an identity question
  planned from the profile double with no model; a device command with a target planned to the native
  router; a device command with no target asked back; a compound request that fits two routes asked
  back; an impossible clock time (`25:30`) rejected; an alarm with no time asked back; a message with
  no recipient, then with no wording, asked back in order; a memory question with no topic; a book
  question planned to the books first; empty and whitespace input; 4001-character input; money and
  password requests refused with no plan; a follow-up answer that fills the open question and asks the
  next one; a follow-up time that is validated (`99:99` rejected, `7:30` accepted); a back-reference
  resolved to the last topic; a back-reference with no history; context bounded at 12 turns with no
  stored text; a missing or malformed identity adapter degrading to a warning; a missing intent engine
  failing closed with `dependency_missing`; non-string input rejected; trace completeness and absence
  of message text or secrets; determinism across two sessions; frozen results; a static check that the
  modules contain no network, storage, DOM or `require`/`import` access; a new command arriving while a
  question is open treated as a new request; a back-reference during an open question keeping that
  question; and a refused turn dropping its parameters, its resolved follow-up text and its context
  record.
- The 13 adapter tests load the real page in a VM with bridge and provider doubles and cover: script
  order, a single `NovaCore.planTurn` call site and the two typed call sites; a missing parameter
  asking with no provider call; two fitting routes asking; an impossible time asking; a complete
  question reaching the model and keeping its reply; voice replies, Live and attachments staying on
  the legacy path; a non-typed source never preflighted; a money request not intercepted; a two-step
  follow-up ending on the normal path; clearing the chat clearing the core context; switching to
  another chat clearing it; the shipped `chatNew()` path clearing it (the real page function, called
  while a question is open, asserting the context is gone and the next answer does not fill it); and no
  tool or permission bridge being touched.
- The tests use fixtures and plain doubles. They prove the decision logic, the parameter validation
  and the failure paths. They do not prove on-device behavior, model compliance, or how the app feels.

## The adapter: what is wired, and how narrowly

Approved scope: the typed-chat connection only, so NOVA asks before acting on an incomplete or
ambiguous request. The diff in `ai-agent/index.html` is 33 added lines and 4 changed lines:

1. four `<script>` tags after `gate-dialog.js`, in dependency order;
2. the keyboard handler and the send button call `send('typed')`. Every other existing caller keeps
   `send()` with no argument, so dictation, the retry button, suggestion chips, scheduled flows and
   Live stay exactly as they were;
3. `nvCoreCtx` plus `corePreflight(source, voiceReplies, live, text, hasAttach)`, which returns a
   question only when the turn is typed, voice replies are off, Live is off, there is no attachment,
   the text is non-empty, the decision is `clarify`, and the reason is a missing or invalid parameter,
   a duplicate value, or a genuine two-route tie. Everything else returns `null`;
4. in `send()`, right after the busy/ready gate and after the existing `nova2` native-router attempt,
   a block that clears the input, shows the person's line and the question, saves both to the chat
   store and history, and returns before any provider or book call;
5. `nvCoreCtx=null` in `clearChat()` and in `chatSwitch()`; `chatNew()` reaches `chatSwitch()`, so a
   cleared, switched or newly created chat clears the volatile core context;
6. one existing assertion in `task-ledger.test.mjs` now accepts the optional `source` parameter of
   `send()`; the behaviour it checks is unchanged.

What the adapter deliberately does not do: no `refuse` display (that is a behaviour change the
approved question did not cover; it stays a one-line addition if the owner asks for it), no plan
handling, no tool dispatch, no permission decision, no change to `buildOrder`, the books path, the
model transports, the native router, voice, Live, navigation, RiskGate or the updater.

## Remaining limits

1. **One protected file is touched: `ai-agent/index.html`**, registered under `voice-engine` and
   `navigation`. It now carries only this approved adapter, so the Guardian reports exactly one
   `PROTECTED_MODIFIED` finding and exits 2. No authorization record was created; the file-level
   record cannot separate an approved hunk from anything else in the same file.
2. **Order matters.** The native Arabic router stays first. NovaCore never takes a command the native
   parser already handled, and a `plan` result always falls through to the unchanged path.
3. **New files are the Guardian's blind spot.** The core modules are new files, which the Guardian
   does not cover. A directory-scoped rule for `ai-agent/nova-core/` belongs in a later phase.
4. **No execution, no tool registry, no risk decisions.** The refusal wording is advisory and unwired.
   The real money and password enforcement stays in `ProductionActionGate` / `RiskMatcher`.
5. **Heuristics are fallible.** The cue lists are Egyptian-Arabic pattern rules. Unfamiliar phrasing,
   sarcasm, mixed dialects and typos can be misread; that is why an unclear turn asks instead of
   acting, why the adapter only consumes `clarify`, and why confidence is reported rather than hidden.
   The adapter also adds one extra question in a case the model used to answer: a typed, voice-off
   command with a missing parameter now asks instead of going to the model. That is the approved
   change, and it is worth watching on the phone for over-asking.
6. **No build, no install, no on-device check.** There is no Gradle, Kotlin compiler or Android SDK in
   this environment, so no APK was built and none is claimed. The adapter is proven against a VM page
   with doubles, not on the phone.
7. **Not merged or delivered.** This is a local patch series on a private branch. Nothing was pushed,
   nothing was merged, no workflow ran, and the independent review has to close before delivery.
