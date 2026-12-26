# NOTICES — third-party components and their licences

This file lists what Nova ships or downloads, with the licence that governs it. It is written to be
read by someone deciding whether they can distribute a build, so it separates **what is already in
the APK today** from **what the Egyptian voice adds**.

## Already in the app (before KemeTone)

| component | how it is included | licence |
| --- | --- | --- |
| **espeak-ng** | linked **statically** into `libsherpa-onnx-c-api.so` (symbols such as `espeak_Initialize`, `espeak_TextToPhonemes` are exported from that file), and `espeak-ng-data` ships in `assets/nabra-esp.zip` | **GPL-3.0-or-later** |
| sherpa-onnx (v1.12.14) | Android shared libraries in `jniLibs/` | Apache-2.0 |
| ONNX Runtime (1.20.0) | `com.microsoft.onnxruntime:onnxruntime-android` | MIT |
| Piper Arabic voice `ar_JO-SA_dii-high` (int8) | downloaded on demand into the app's private storage (Jordanian voice, the third choice: after the cloud voice and after KemeTone) | **CC BY-NC-SA 4.0** — non-commercial, and the licence must travel with any redistribution of the model. Stated by the model itself: https://huggingface.co/csukuangfj/vits-piper-ar_JO-SA_dii-high-int8 |
| **waraqa** reader + line finder (`v1-int8.onnx` 14,430,201 bytes, `lines.onnx` 4,826,590 bytes) | downloaded at build time by `scripts/fetch-waraqa-model.sh` (pinned SHA-256) into `app/src/main/assets/waraqa/`, then shipped inside the APK | **Apache-2.0** — https://huggingface.co/ieasybooks-org/waraqa |
| llama.cpp / ggml, LiteRT-LM, Tesseract4Android, Conscrypt, Bouncy Castle, libadb-android, spake2-android | as listed in `app/build.gradle` | see each project |

**Two of these are not permissive.** espeak-ng is GPL-3.0-or-later, and the Jordanian voice is
CC BY-NC-SA 4.0, which forbids commercial use and requires the licence to be passed on. The Egyptian
voice is Apache-2.0, so it carries neither restriction.

**The espeak-ng point is the one that matters for distribution.** It is GPL-3.0-or-later and it is
linked into a library this app ships, so a publicly distributed APK already carries the obligations
that come with that (source availability for the combined work). That was true before KemeTone and is
not changed by it.

## What "Nova sees" adds (offline OCR)

| component | how it is included | licence |
| --- | --- | --- |
| **arabic-ocr-nano recogniser** (`rec.onnx`, 3.7 MB, and `vocab.json`) | **inside the APK**, in `assets/ocr/`, fetched at build time with its SHA-256 pinned | **weights CC BY-SA 4.0**, code MIT — https://huggingface.co/ahmadsy/arabic-ocr-nano |

The weights are CC BY-SA 4.0: we may use, modify and redistribute them, including commercially, on
two conditions — **attribution**, and **share-alike on the weights themselves**. Concretely:

- The credit and the licence link are in this file, and in the app's diagnosis report (the `ocr:`
  line, which also says whether the model is ready in this build). The app has no separate licences
  screen yet; when it gets one, this line moves there and stays here. We do not claim the model as
  ours.
- If we ever fine-tune the recogniser on receipts, the **fine-tuned weights must be published under
  CC BY-SA 4.0**. That obligation covers the weights, not the rest of the app.
- The text the model reads is **not** covered by the licence; it is the user's.

The line detector half of the model is not shipped: rows are found by our own code
(`app/src/main/java/com/builder/htmlapp/ocr/PageRows.kt`).

## What the Egyptian voice adds

| component | how it is included | licence |
| --- | --- | --- |
| **KemeTone weights** (`encoder_qdq.onnx`, `dec_head_q.onnx`, `dec_gen_q.onnx`, `voice.npy`) | **not in the APK** — downloaded on demand into the app's private storage, SHA-256 pinned | **Apache-2.0** (model `Rabe3/kemetone`, itself a fine-tune of `oddadmix/Nabra-82M-v0.1` on `hexgrad/Kokoro-82M`) |
| KemeTone front-end port (`KemetoneG2P.java`, `config.json`, `lexicons/*.tsv`) | source in this repository, data in `assets/kemetone/` | **Apache-2.0** (same repository) |
| espeak-ng (used by the front-end through `NativeG2P`) | the copy already in `libsherpa-onnx-c-api.so` — **nothing new is linked** | **GPL-3.0-or-later** (pre-existing, see above) |
| the int8 ONNX export itself | downloaded, not shipped | conversion of Apache-2.0 weights; the converter's own code is not redistributed here |

**Nothing in KemeTone adds a new licence obligation beyond the espeak-ng one the app already had.**
The weights are Apache-2.0, the front-end is Apache-2.0, and no new GPL or copyleft component is
introduced. What KemeTone does add is a dependency on espeak-ng at *runtime* for phonemisation, which
is the same dependency the Jordanian voice already has.

## Data attribution

The Egyptian front-end is a port of the model author's `kemetone/g2p.py` and its four exception
lexicons (ق، ث، ذ، ظ). The rules and lexicons are reproduced under Apache-2.0 with attribution in the
source file headers.

## Voices are modelled on real people

The KemeTone model card asks that this voice not be used to impersonate anyone or to produce audio
that could be mistaken for a genuine recording. Nova uses it to read its own answers aloud, which is
the use the model card describes as intended.
