# Egyptian KemeTone voice repair — isolated branch

Branch: `fix/nova-egyptian-diacritics-playback-20261229`

## What the source audit found

1. `KemetoneG2P` normalised marks already present in the text but did not add missing Egyptian vowel marks. It also removed word-final short vowels as i'rab, including a vowel that a dialect pronunciation entry needs to keep.
2. `KemetoneTts.buildG2P()` used `NativeG2P`, which calls the upstream eSpeak data shipped with sherpa (the Arabic MSA voice). The project separately builds the Egyptian `arz` fork, but the KemeTone path was not using it. This can leave the Egyptian model with non-Cairene phonemes even though the app has `libarzphon.so`.
3. The KemeTone playback loop treated a non-positive `AudioTrack.write()` result as the end of the utterance, then closed the track without proving that all frames had played. Multiple speak threads could also overlap on the same ONNX engine and overwrite the shared track handle.

## Changes

- Added `KemetoneArabicTashkeel`: an offline, deterministic Cairene pronunciation lexicon plus conservative clitic-prefix rules. It marks reviewed common words and leaves unknown words unchanged rather than guessing MSA vowels.
- Added `phonemizeMarked()` so reviewed final dialect vowels survive the G2P step; the old i'rab-stripping path remains for unmarked baseline input.
- Changed KemeTone to use the already-built `ArzPhon` shim and unpack `arz-esp.zip` into the app-private TTS directory. It no longer silently routes this Egyptian voice through the upstream MSA phonemizer.
- Added punctuation-aware segmentation: comma pause 140 ms; sentence/question/semicolon pause 280 ms; punctuation-free runs are capped at 24 words with a 120 ms continuation gap. Pauses are inserted into one continuous PCM stream, so AudioTrack is not stopped between sentences.
- Serialised ONNX inference with a generation token (new speech cancels the older utterance), increased the stream buffer to at least 96 KiB, retries short zero writes, fails visibly on negative/partial writes, and checks that the playback head drains all written frames before releasing AudioTrack.
- The existing voice-proof action (empty text) now also creates five before/after WAV pairs and a CSV on the phone. Before = same Egyptian phonemiser and segmentation without the new diacritizer; after = Egyptian diacritizer enabled. Files are written to the app's existing `nova-voice-proof` folder and are listed by the existing `proofs()` bridge method. The CSV contains per-sentence generation milliseconds and audio duration milliseconds.

## Five comparison sentences

1. إزيك يا نوفا، عاملة إيه النهارده؟
2. افتحيلي التطبيق ده، واستني لحد ما يشتغل.
3. أنا رايح أجيب شوية حاجات من السوق وراجع بسرعة.
4. الجو حر شوية، فخلينا نشغل المروحة ونقفل الشباك.
5. لو سمحتي فكّريني بكرة الساعة تسعة الصبح عندي مشوار مهم.

## Verification status

- `qa/kemetone-g2p/run.sh`: PASS in GitHub Actions. Covers Cairene consonant rules, lexicon output, explicit final-vowel preservation, punctuation pauses, 24-word segmentation, and safe unknown-word behavior.
- `qa/playback-drain/run.sh`: PASS in GitHub Actions. Covers complete drain, stuck track timeout, cancellation and empty input.
- `qa/kemetone-engine/run.sh`: included in the latest CI run to compile the updated ONNX engine and execute a model synthesis smoke test; check the linked Actions run for its final result.
- Android APK build and physical-phone playback have not been run in this source-only operation. The before/after WAVs and real phone timings are generated only when the existing voice-proof action is invoked on a phone running an APK built from this branch. No phone timing is invented here.

## Boundaries

No change to `main`, `index.html`, or any WebView/JavaScript bridge file. The build workflow is updated only to copy the two new Java helper classes into the generated APK source tree.


## Live app path (not the legacy KemeTone bridge)

The app's selected Egyptian voice is `NativeArz` + `TtsPins.EGYPTIAN` + `ArzPhon` + `arz-esp.zip` + `TinyVocaEngine`. The live `NativeArz.speak()` path now applies `KemetoneArabicTashkeel.applyEgyptian()` before phonemising with the already-pinned arz fork, then assembles punctuation-aware segments with 140 ms comma pauses and 280 ms sentence/question pauses. AudioTrack writes are checked for negative/zero/partial results; the buffer is at least 96 KiB; playback waits for the playback head to reach the final written frame before release. A newer utterance pauses/flushes the prior track and inference is serialized on the engine.

`NativeArz.proveEgyptianSamples()` generates five before/after WAV pairs and `timings.csv` on a phone with the model installed. It is intentionally exposed on the native bridge but not wired to a page button because `index.html` is frozen by request. A future UI hook may call it after the voice reports ready. No phone WAVs or measured timings are claimed until this method is actually run on-device.
