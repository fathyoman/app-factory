# Shipping Nova builds from main

APK and web bundle builds are manual-dispatch only (workflow_dispatch). `CI unit tests` (`ci-test.yml`) runs on main pushes and pull requests, with no signing secrets or release artifacts. It also compiles the optional Arabic voice bridge from the pinned upstream Java API.

## Ship a build

1. Merge the integrator branch into main only after:
   - the smoke-gated `Build APK (native TTS trial)` run on the branch is green, and
   - a second agent (scout) has verified the branch artifact: package `com.fathyoman.aiagent`, versionCode, release signature, and non-empty Supertonic audio.
2. Dispatch on main: Actions → Build APK (native TTS trial) → Run workflow → branch `main`.
3. Wait for green. The voice proof step is FATAL: it checks the 128.8 MB package against the pins in `native-tts/NativeTts.java`, then synthesizes Arabic on the runner with the pinned sherpa-onnx engine for all ten voices (Supertonic 3 int8, 44.1 kHz) and fails the build on empty or too-short audio. The same step prints what this engine does with the old Piper voice (nothing), and the step after it unpacks the real package with the bzip2 and tar reader the app ships.
4. versionCode = workflow run number + 1100 (offset raised from 1000 so it stays above the phone's earlier 1089). The run number is on the run page ("Build APK (native TTS trial) #NN").
5. Scout re-verifies the main run's `Nova-apk` artifact (package, versionCode, signature, audio) before it is offered to a phone.
6. The in-app updater only sees runs on main. Only green, verified main runs may be offered.

## Invariants (never break)

- applicationId `com.fathyoman.aiagent`; java package `com.builder.htmlapp`
- Release cert CN=Fathy, SHA-256 `89:6F:48:...:68:A7` (permanent; the updater and installs depend on it)
- No APKs, models, or screenshots in git. Binaries ship only as Actions artifacts.
- sherpa-onnx is pinned to v2.0.4, and the .so and the Java API come from that same tag: a half move fails at runtime, not at compile time. The offline voice is Supertonic 3 int8 (ten voices, 44.1 kHz, 128.8 MB first-run download, sha256 pinned). The old Piper voice is still in `native-tts/NativeTts.java` but it is not offered: 2.0.x removed the espeak front end it needs, so it produces no audio. See `docs/native-voice.md`.
- Keep `extractNativeLibs=true` in the manifest: at minSdk 23 the default flips to false and stores .so uncompressed (APK grows ~42MB to ~111MB).
- Keep the litertlm x86_64 jni excluded in packagingOptions (40.5MB raw .so, unused).\n- The Supertonic voice package is downloaded only after the user chooses the voice, never shipped in the APK. Model license: OpenRAIL-M (the model), MIT (the reference code). The old Piper voice was CC BY-NC-SA 4.0 and is no longer offered.

## If the smoke gate fails

Do not merge or offer the build. The failure means the bundled engine produces no audio on a desktop JVM; it cannot work on the phone either. Fix the engine pin or the model assets first.
