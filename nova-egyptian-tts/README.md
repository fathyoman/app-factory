# Nova Egyptian TTS — standalone Android/Kotlin module

This is a standalone Android library project. It is deliberately **not included** by the factory's
root Gradle settings and is not wired to `index.html`, WebView, or any existing bridge. All files
live under this directory; no existing app files are modified.

## Engine and assets

- KemeTone int8 ONNX: Cairene Egyptian Arabic, one female voice.
- Three model graphs + voice table: 125.34 MB (119.53 MiB) total (exact pinned file sizes are in
  `KemetoneModelInstaller.kt`; approximately 123.5 MB).
- **KemeTone model licence: Apache-2.0** (the ONNX model card declares Apache-2.0; it identifies the source checkpoint as `Rabe3/kemetone`, also Apache-2.0). The four pinned model files total **125,340,542 bytes = 125.34 MB (119.53 MiB)**.
- **Native phonemizer licence: GPL-3.0-or-later** for eSpeak NG. This is separate from the model licence; distributing an APK that statically links eSpeak NG requires GPL source/notice compliance. Do not describe the whole APK as Apache-2.0.
- ONNX Runtime Android 1.20.0 is distributed under its own Microsoft package licence; retain its notices when redistributing.
- ONNX Runtime Android: 1.20.0.
- Egyptian phonemizer: pinned eSpeak-ng `arz` fork, compiled into `libarzphon.so`.
- Cairene G2P rules, number normalization, vocabulary and pronunciation lexicons are copied into
  this isolated module from the already-reviewed factory implementation.
- Model files are downloaded once with pinned SHA-256 verification; after installation, synthesis
  is offline. The Egyptian eSpeak data is generated into the module assets by the native build script.

## Build

From this directory:

```bash
export ANDROID_NDK_HOME=/path/to/android/ndk
bash scripts/build-arzphon-android.sh arm64-v8a
gradle test
gradle assembleRelease
```

To build both supported ABIs, omit the ABI argument. The native script fetches the pinned eSpeak
source tar, verifies its SHA-256, builds the Egyptian voice, packages the required phonemizer data,
and emits `src/main/jniLibs/<abi>/libarzphon.so`. It needs host CMake, zip, curl, and the Android NDK.

## API

```kotlin
val modelDir = File(context.filesDir, "tts/kemetone")
KemetoneModelInstaller.install(modelDir) // first install needs internet; later use is offline
val tts = EgyptianTts.open(context, modelDir)
val result = tts.synthesizeToFile("إزيك يا نوفا، عاملة إيه النهارده؟")
tts.play(result.wav)
tts.settings = EgyptianTtsSettings(speed = 1.08f)
tts.close()
```

`synthesizeToFile` returns the WAV path and measured generation milliseconds. `speak` generates
and plays. Keep the `EgyptianTts` instance warm between utterances to avoid repeated ONNX session
startup. Do not create one instance per sentence.

## Voice controls and limits

The checkpoint itself is a single neutral Cairene female voice. It does not support voice cloning,
prompt-based emotion, or a genuine pitch/timbre control. Speed is adjustable from 0.75× to 1.25×;
the current simple resampler changes pitch slightly as speed changes, so it is not a pitch-preserving
time-stretch algorithm. Egyptian accent comes from the Arz phonemizer + KemeTone G2P rules, not
from changing speed or pitch.

## Performance evidence

The upstream model card reports one-thread CPU inference at roughly 0.13–0.14 seconds of compute
per second of generated audio, peak RSS around 443–456 MB, and a cold-start estimate of 1.5–2.0
seconds. This does **not** prove sub-second first audio on an 8 GB phone. A warm short utterance may
be below one second, but that must be measured on the target device.

The five fixed Egyptian sentences are in `src/test/.../EgyptianSentences.kt`. The Android instrumentation
benchmark is in `src/androidTest/.../EgyptianTtsDeviceBenchmark.kt`; when run on a phone it writes
five WAV files and a CSV containing model-open, first-audio and per-sentence synthesis timings to
`Android/data/<package>/files/nova-egyptian-tts-samples/`. The benchmark has **not yet been run**
here, so no measured per-sentence times or audio files are claimed.

## Standalone demo app

The module is now configured as an independent Android application with package ID `com.nova.egyptian.tts.demo`. Its only primary control is **«اتكلم»**; it installs/verifies the model on first launch, then synthesizes and plays the five fixed Egyptian sentences in sequence and displays each generation time. The first install requires internet; subsequent synthesis is offline.

The app itself records generation time per utterance, but these are not yet measured phone results. The GitHub build workflow can compile the native library and APK; a real-device run is still required to write trustworthy timing numbers for the target handset. The app displays those measurements on screen after playback.

## Current status

- Real KemeTone ONNX engine, token/vocabulary code, Cairene G2P rules, number handling and audio
  post-processing: copied into this module.
- Verified model downloader and Android playback/WAV API: present.
- Arz eSpeak native source and reproducible NDK build script: present.
- Native `.so` and packed `arz-esp.zip`: generated by the build script, not yet built in this
  repository operation.
- Device benchmark/audio samples: pending an actual Android device run.
- No changes to `index.html`, `native-tts/`, existing bridge files, or root Gradle settings.
