# Shipping Nova builds from main

APK and web bundle builds are manual-dispatch only (workflow_dispatch). `CI unit tests` (`ci-test.yml`) runs on main pushes and pull requests, with no signing secrets or release artifacts. It also compiles the optional Arabic voice bridge from the pinned upstream Java API.

## Ship a build

1. Merge the integrator branch into main only after:
   - the smoke-gated `Build APK (native TTS trial)` run on the branch is green, and
   - a second agent (scout) has verified the branch artifact: package `com.fathyoman.aiagent`, versionCode, release signature, and non-empty Piper audio.
2. Dispatch on main: Actions → Build APK (native TTS trial) → Run workflow → branch `main`.
3. Wait for green. The Piper audio proof step is FATAL: it synthesizes plain and tashkeel Arabic on the runner with the pinned sherpa-onnx engine and fails the build on empty or too-short audio (Piper ar_JO SA_dii-high, 22050 Hz).
4. versionCode = workflow run number + 1100 (offset raised from 1000 so it stays above the phone's earlier 1089). The run number is on the run page ("Build APK (native TTS trial) #NN").
5. Scout re-verifies the main run's `Nova-apk` artifact (package, versionCode, signature, audio) before it is offered to a phone.
6. The in-app updater only sees runs on main. Only green, verified main runs may be offered.

## Invariants (never break)

- applicationId `com.fathyoman.aiagent`; java package `com.builder.htmlapp`
- Release cert CN=Fathy, SHA-256 `89:6F:48:...:68:A7` (permanent; the updater and installs depend on it)
- No APKs, models, or screenshots in git. Binaries ship only as Actions artifacts.
- sherpa-onnx stays pinned to v1.12.14 (the Piper voice uses its plain-text path). v2.x has no Arabic front end.
- Keep `extractNativeLibs=true` in the manifest: at minSdk 23 the default flips to false and stores .so uncompressed (APK grows ~42MB to ~111MB).
- Keep the litertlm x86_64 jni excluded in packagingOptions (40.5MB raw .so, unused).\n- Piper Arabic voice files are downloaded only after the user chooses the voice. Model license: CC BY-NC-SA 4.0 (personal/non-commercial use; redistribution must include the license).

## If the smoke gate fails

Do not merge or offer the build. The failure means the bundled engine produces no audio on a desktop JVM; it cannot work on the phone either. Fix the engine pin or the model assets first.
