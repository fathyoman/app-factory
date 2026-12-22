# Shipping Nova builds from main

APK and web bundle builds are manual-dispatch only (workflow_dispatch). `CI unit tests` (`ci-test.yml`) runs on main pushes and pull requests, with no signing secrets or release artifacts. It also compiles the optional Arabic voice bridge from the pinned upstream Java API.

## Ship a build

1. Merge the integrator branch into main only after:
   - the smoke-gated `Build APK (native TTS trial)` run on the branch is green, and
   - a second agent (scout) has verified the branch artifact: package `com.fathyoman.aiagent`, versionCode, release signature, and non-empty audio from the desktop voice proof.
2. Dispatch on main: Actions → Build APK (native TTS trial) → Run workflow → branch `main`.
3. Wait for green. The voice audio proof step is FATAL: it synthesizes plain and tashkeel Arabic on the runner with the pinned sherpa-onnx engine and fails the build on empty or too-short audio. It is a **smoke gate on the engine**, not proof that Nova's voice works: it uses the Piper `ar_JO-SA_dii-high` model at 22050 Hz, which is no longer the voice Nova speaks with (see below). A green proof means the audio path produces samples, nothing more.
4. versionCode = workflow run number + `nova.versionCodeOffset` from `gradle.properties` (currently 1101; raised from 1000 so it stays above the phone's earlier 1089). The run number is on the run page ("Build APK (native TTS trial) #NN"), and the tag is `nova-<versionCode>`.
5. Scout re-verifies the main run's `Nova-apk` artifact (package, versionCode, signature, audio) before it is offered to a phone.
6. The in-app updater only sees runs on main. Only green, verified main runs may be offered.

## Which voice Nova uses

The order below is the one the code states, not the one this page used to claim. `TtsPins` is the
registry (one model: `tiny-voca-arz`, and it is the default), and `TtsChoice.select` is what decides
which backend speaks and what the screen says when the chosen one is not there.

| order | voice | when | where it comes from |
| --- | --- | --- | --- |
| 1 | Gemini cloud voice `Sulafat`, soft and warm tone | online, when a Gemini key is set | Google, per reply; the voice name and the tone instructions are both settings |
| 2 | **tiny-voca** Egyptian (`TtsPins.EGYPTIAN`, the offline default) | offline, or when the cloud voice is off or out of quota, and its files are on disk and verified | downloaded on demand into `filesDir/tts/tiny-voca-arz/`, never inside the APK |
| 3 | **KemeTone** Egyptian Cairene | tiny-voca is not downloaded, not verified, or its engine did not load | `native-tts/Kemetone*.java`, downloaded on demand into `filesDir/tts/kemetone/` |
| 4 | Piper `ar_JO-SA_dii-high` (Jordanian) | the Egyptian voices are missing or fail | downloaded on demand into the app's private storage |
| 5 | the phone's own TTS engine | last resort | the device |

**tiny-voca is the offline default, and KemeTone is what keeps speaking until it is ready.** That
order is `TtsChoice.select`: the Egyptian model speaks only when its files are verified and the engine
loaded, and otherwise the answer names KemeTone as the voice actually speaking, with the reason. The
app never silently swaps one for the other.

### How the Egyptian model gets onto the phone

- Nothing is bundled: the APK carries no voice model. `ai-agent`'s page and the native bridge are the
  only voice code in the APK.
- `tiny-voca-neural-egyptian-fp32.onnx` (27,285,164 B) and `config.json` (1,086 B) download into
  `filesDir/tts/tiny-voca-arz/` from the pinned Hugging Face commit
  `608ae27657690b44f18559a44f68b743e7c5604e` (`oddadmix/tiny-voca-neural-egyptian-code-switching`).
  The onnx file is SHA-256 pinned; `config.json` has no sha256 upstream and is pinned by size.
- The download is resumable: a run that dies leaves `<name>.part`, the next tap asks the server for the
  bytes after it, and a mirror that answers a range request with the whole file is restarted once
  instead of appended. A part at the pinned size is promoted only when it verifies.
- A file counts as installed only when it is present at the pinned size *and* verified: `TtsStamp`
  records the size, modification time and hash that were checked, and a file that moved or has no stamp
  is hashed again once. The right size with the wrong bytes is not an install.
- After the download the voice works with no network at all.

### How the older KemeTone voice gets onto the phone

- Nothing is bundled: the APK carries the front end only (`assets/kemetone/config.json` and the four lexicons, a few KB).
- The three ONNX graphs and `voice.npy` (about 125 MB) download into `filesDir/tts/kemetone/` when the user asks for the voice in Settings. The download is resumable, SHA-256 pinned per file, extracted to a temporary name, and `.complete` is written only after verification. A working copy is never deleted before its replacement verifies.
- After the download the voice works with no network at all.

### What counts as proof that the voice works

Not a green build. The only accepted proof is a WAV generated by the phone itself, of an Egyptian sentence, produced with no network after the model download. Everything short of that is "built and desktop-verified".

The numbers that gate the offline voice, measured on the same sentence:

- no clipping (no sample at full scale), and no sample-to-sample jump larger than the input's
- DC at or near zero, and the 0-20 Hz band at least 30 dB below what the quantised graphs produce raw (the rumble that sounded like crackle)
- length and pronunciation matching the reference run, with ج as ɡ and ق as ʔ

`qa/kemetone-post` holds the post-processing to those numbers on a JVM; `qa/kemetone-g2p`, `qa/kemetone-voice`, `qa/kemetone-engine` and `qa/kemetone-download` cover the rest.

## Invariants (never break)

- applicationId `com.fathyoman.aiagent`; java package `com.builder.htmlapp`
- Release cert CN=Fathy, SHA-256 `89:6F:48:...:68:A7` (permanent; the updater and installs depend on it)
- No APKs, models, or screenshots in git. Binaries ship only as Actions artifacts.
- sherpa-onnx stays pinned to v1.12.14 (the Piper fallback and the espeak front end use its plain-text path). v2.x has no Arabic front end.
- Keep `extractNativeLibs=true` in the manifest: at minSdk 23 the default flips to false and stores .so uncompressed (APK grows ~42MB to ~111MB).
- Keep the litertlm x86_64 jni excluded in packagingOptions (40.5MB raw .so, unused).
- Voice licences, per `NOTICES.md`: KemeTone weights **Apache-2.0**; Piper `ar_JO-SA_dii-high` **CC BY-NC-SA 4.0** (non-commercial; the licence must ship with any redistribution of the model); espeak-ng **GPL-3.0-or-later**, linked statically into `libsherpa-onnx-c-api.so` since before KemeTone.

## If the smoke gate fails

Do not merge or offer the build. The failure means the bundled engine produces no audio on a desktop JVM; it cannot work on the phone either. Fix the engine pin or the model assets first.
