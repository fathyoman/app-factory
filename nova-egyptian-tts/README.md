# Nova Egyptian TTS — isolated Android/Kotlin module

This directory is intentionally **not included** from the root `settings.gradle` and is not wired to
`index.html`, WebView, or the existing JavaScript bridge. It can be included by a later integration
PR after its device acceptance tests pass.

## Model decision

Selected: **KemeTone int8 ONNX** (Cairene Egyptian Arabic, one female voice).
Model files: encoder 61.9 MB + decoder head 33.8 MB + decoder generator 29.2 MB + voice table 0.5 MB;
approximately 125 MB total. Apache-2.0 model/runtime. Model source:
https://huggingface.co/ramy-ai-voice-7k3q/kemetone-onnx

The model card reports one-thread CPU inference at 0.13–0.14 seconds of compute per second of
generated audio, 443–456 MB peak RSS, and 1.5–2.0 seconds cold start. Therefore **the requested
sub-second first audio is not guaranteed on a cold start**. Keep the model session warm to target
sub-second short utterances; this must be measured on the actual 8 GB phone.

Important limitations from the upstream model: single Cairene female voice, neutral conversational
delivery, no voice cloning or prompt-based emotion. Egyptian pronunciation is supplied by the
model's G2P front-end; add diacritics when needed for better vowel selection. Speed can be adjusted
without changing the dialect. Pitch/timbre controls are not supported by this checkpoint.

## API

`EgyptianTts` accepts Arabic text and an injected `EgyptianPhonemizer`, returns a WAV file, and can
play it directly. The phonemizer seam is deliberate: do not silently substitute generic Arabic
phonemization, which changes the dialect. The application must provide the matching KemeTone/Arz
phonemizer implementation before exposing this module to users.

## Current acceptance status

- Kotlin API and WAV/playback surface: added.
- Full model-specific ONNX graph adapter + bundled Arz G2P native binary: **not yet included**.
- Five utterance timing run and audio samples: **not run**; no Android device/runtime is attached to
  this repository operation. Do not interpret benchmark placeholders as measurements.
- No changes made to `index.html`, `native-tts/`, existing bridge files, or root Gradle settings.
