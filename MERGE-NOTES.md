# Nova merge: floating share + on-device recogniser

Adds, on top of e079032:

- `app/src/main/java/com/builder/htmlapp/engine/asr/`: NovaAsr, NovaVoiceInput, AsrChunker,
  AsrPin (model pin and hash checks), AsrGate, AsrInstall.
- `engine/CapturedNode.kt`, `engine/CapturePolicy.kt`: Nova-level capture types. They do not
  reference `share.*`; the only crossing is `share/core/CaptureMap.kt`, and a compiled-class
  test fails if an engine type gains a `share.` reference.
- `share/`: FloatingShareService, LiveSession, AudioSession, OutboxStore, OutboxSender,
  ShareCapture, ShareConsentActivity, ShareLaunch, ShizukuGrant, ShareStrings, AsrModelInstall,
  NawahAsr, ChatIdFetch, ShareSetupActivity.
- `share/core/`: LinkPicker, Excerpt, Outbox, CaptureGuard, CaptureMessage, LiveGate,
  VoiceActivity, AsrGate, HoldToTalk, CaptureMap, ChatIdFinder.
- 14 test files, 147 tests, under `app/src/test/java/com/builder/htmlapp/`.
- Manifest: `.share.FloatingShareService` plus `.share.ShareConsentActivity` and
  `.share.ShareSetupActivity`.
- Already applied in these files: NovaAccessibilityService (captured node -> engine type ->
  CaptureMap), NovaControlActivity (share on/off, setup screen, chat-id), NovaTelegram,
  ModelDownloader (recogniser model download).

## assets/www in this tree

`app/src/main/assets/www/app.html` is a copy of `ai-agent/index.html`, and `www/index.html` is
`ota/nova-shell.html` with `__NOVA_VC__` still a placeholder. `build-native.yml` deletes and
regenerates that folder on every build and substitutes `__NOVA_VC__` with the versionCode, so
the committed copy is only there so the tree builds without the workflow. The placeholder has
to stay a placeholder: a hardcoded number would make the shell compare the stored web bundle
against the wrong versionCode.

`app/build.gradle` keeps `applicationId "__PACKAGE_NAME__"` and `versionCode 1`, and the
manifest keeps `android:label="__APP_NAME__"`, because the workflow substitutes all three.

## Building it outside the workflow

Same steps the workflow runs, with 2000 standing in for the run number:

```
rm -rf app/src/main/assets/www && mkdir -p app/src/main/assets/www
cp -r ai-agent/. app/src/main/assets/www/
mv app/src/main/assets/www/index.html app/src/main/assets/www/app.html
sed "s/__NOVA_VC__/2000/" ota/nova-shell.html > app/src/main/assets/www/index.html
sed -i "s/__APP_NAME__/Nova/" app/src/main/AndroidManifest.xml
sed -i "s/__PACKAGE_NAME__/com.fathyoman.aiagent/" app/build.gradle
sed -i "s/versionCode 1/versionCode 2000/" app/build.gradle
mkdir -p app/src/main/res/drawable   # app_icon.png goes here; the workflow copies
                                    # ai-agent/icon.png when present, else generates one
gradle --no-daemon :app:assembleRelease
```

`__NOVA_VC__` must equal the APK versionCode, otherwise the OTA shell compares the stored web
bundle against the wrong number.

## State

- 578 unit tests pass in this tree: 423 existing plus 155 new.
- The recogniser follows the model card exactly: plain kaldi fbank with no per-feature
  normalisation (per-frame DC removal, per-frame preemphasis, povey window, plain mel, log with
  an energy floor), and greedy TDT decoding that takes the token argmax over the first 1024 logits
  and the duration argmax over the last 5, advancing by max(duration, 1) on blank.
- Proven end to end in Python on real audio: an Egyptian Arabic clip transcribed word for word
  ("السلام عليكم ورحمة الله وبركاته النهاردة بنتكلم عن تطبيق نوفا اللي بيشتغل على التليفون من غير
  انترنت"), 101 tokens. Both bugs that made it silent before are written down in AsrFeatures and
  NawahAsr so they are not reintroduced.
- The recogniser reads its files from `AsrModelInstall.dir(ctx)`, the same directory the
  downloader fills, and `NawahAsrPathsTest` fails if the two drift. The model lives in the app's
  files directory, so it survives an app update and is not re-downloaded.
- What has NOT run: the Kotlin side on a device. The recipe is proven in Python and the Kotlin
  matches it to 1e-3 on golden values, but the first real transcript from the phone is still the
  first real transcript from the phone.
