# The offline voice: Supertonic 3 on sherpa-onnx 2.0.4

This branch moves Nova's offline voice from the Piper `ar_JO-SA_dii` voice on sherpa-onnx 1.12.14 to
Supertonic 3 int8 on sherpa-onnx 2.0.4, with ten voices the user picks from inside the app.

## Why Piper is still in the code but not offered

sherpa-onnx 2.0.x removed the espeak front end. Upstream says it in three config headers at v2.0.4:
`data_dir` is "Deprecated. Ignored since v2.0.0: espeak-ng is no longer used." VITS and Kokoro now
need a lexicon or explicit phoneme codepoints, and Nova's Piper voice has neither.

Measured, same model, same text, same `espeak-ng-data`:

| voice | sherpa-onnx 1.12.14 | sherpa-onnx 2.0.4 |
|---|---|---|
| Piper `ar_JO-SA_dii-high` int8 | 3.9 s of audio | 0 samples |
| Nabra 82M int8 (Kokoro) | 1.15 s of audio | 0 samples |

2.0.4 logs `phoneme_codepoints is empty, no lexicon, and no frontend available` and returns empty
audio. No Arabic lexicon is published for that Piper voice, so it cannot be rescued here. The code
stays in `native-tts/NativeTts.java` behind `setEngine("piper")` because it is proven and it is the
record of what the app used to do; the UI does not offer it, and its selftest refuses it with
"engine made no audio". Do not put it back in the picker without a lexicon.

The fallback the app uses instead is the Android system voice, which is already wired
(`Android.speak`).

## Versions

- sherpa-onnx engine and Java API: **v2.0.4**, both from the same tag. The Android `.so` comes from
  `sherpa-onnx-v2.0.4-android.tar.bz2` and the Java API from the `v2.0.4` git tag. A half move
  compiles and then fails at runtime, so the two pins move together.
- ONNX Runtime inside that build: **1.28.2** (1.12.14 shipped 1.17.1, which is exactly what
  `app/build.gradle` pins for the recogniser). Both the sherpa tarball and `onnxruntime-android`
  put a file at `lib/arm64-v8a/libonnxruntime.so`, so the two versions now collide. Whatever the
  packaging merge keeps breaks the other side. This is the one thing only a real Gradle build can
  settle; the build log and the recogniser test are where to look.
- Model package: `sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2`, 128,774,318 bytes, sha256
  `82fa96f9…432c427`, 145,295,768 bytes unpacked, 44.1 kHz, 10 speakers, 31 languages.

## Voices

`voice.bin` carries all ten styles, so the sid is the voice and switching never reloads the model.
Upstream builds that file with `sorted(glob("*.json"))`, so sid order is F1, F2, F3, F4, F5, M1, M2,
M3, M4, M5. Measured median pitch agrees: sids 0-4 at 160-205 Hz, sids 5-9 at 86-126 Hz. The app
shows all ten, saves the choice in `localStorage.aiNnVoice`, and restores it on open.

## First run

Nothing of the model ships in the APK. The first time the user picks the voice, the app downloads the
tarball, checks its sha256, unpacks it into a staging directory with the vendored bzip2 decoder
(`native-tts/third_party/java`, Apache-2.0, four classes) and a small tar reader in `NativeTts`,
checks every one of the seven files against its own length and sha256, writes the completion marker
last, and only then moves the tree into place. Peak disk is about 271 MB until the tarball is
deleted. The first init in a process hashes the whole tree; after that the marker and the lengths
carry it.

`qa/native-tts-check/run.sh . <package.tar.bz2>` unpacks the real package with that same reader and
prints all seven files against their pins. `build-native.yml` runs it on every build.

## Proven, and not proven

Proven on the desktop: the engine and the package produce audio for all ten voices; the package
matches its pins; the app's reader reproduces all seven files from the real tarball; the harness
covers the hash gate, the promote-only-verified rule, the marker and length gates, the voice table,
that the chosen sid reaches the engine, and that synthesis never runs twice at once
(`qa/native-tts-check`, 76 checks).

Not proven until it runs on Fathy's phone: 44.1 kHz playback through `AudioTrack` (the old voice was
22.05 kHz), the 128.8 MB download on a real connection, extraction time and peak disk, memory with
the recogniser and the local model also loaded, switching voices mid-conversation, and the real-time
factor.

## Licences

Model: OpenRAIL-M (huggingface.co/Supertone/supertonic-3). Reference code: MIT. The vendored bzip2
classes are Apache-2.0, see `native-tts/third_party/java/NOTICE`. The repository itself still has no
licence, which predates this branch.
