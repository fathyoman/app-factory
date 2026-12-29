# Nova (app-factory)

نوفا مساعد ذكي على أندرويد بيشتغل بالعربي المصري. التطبيق هجين: الواجهة والعقل في صفحة ويب جوه WebView، والتحكم في التليفون في طبقة أصلية (Java/Kotlin).

Nova is an Android assistant (Egyptian Arabic). It is a hybrid app: the UI and agent logic are a web page in a WebView, and phone control is a native Java/Kotlin layer.

> **قواعد المصنع إلزامية:** [`.github/FACTORY-RULES.md`](.github/FACTORY-RULES.md) — اقراه قبل أي شغل.
> الكتابة على `main` لفتحي وبيان وسلمى بس، وأي نسخة تنزل تبقى هي الشغالة على طول (مفيش prerelease مستني ترقية).
>
> **Factory rules are mandatory:** read `.github/FACTORY-RULES.md` before your first commit. Only Fathy,
> Bayan and Salma may push to `main`, and every release goes live the moment it is published.

## الشكل العام / Layout

| المسار | الدور |
|---|---|
| `ai-agent/index.html` | واجهة نوفا والمنطق (صفحة واحدة) / the Nova UI and agent logic (single page) |
| `app/src/main/java/com/builder/htmlapp/` | الغلاف الأصلي: النشاط، خدمة الوصول، الأوامر، التحديث / native shell: activity, accessibility service, commands, updater |
| `app/src/main/java/com/builder/htmlapp/engine/` | محرك Kotlin: حلقة الوكيل، بوابة المخاطر، الذاكرة، سجل الأدوات / Kotlin engine: agent loop, risk gate, memory, action log |
| `app/src/test/` | اختبارات الوحدة (JUnit) / unit tests |
| `native-tts/` | صوت Piper (sherpa-onnx) / native Piper voice |
| `ota/` | شِل التحديث الذاتي / self-update shell |
| `.github/workflows/` | البناء والاختبار (يدوي، انظر `docs/SHIPPING.md`) / build and test (manual, see `docs/SHIPPING.md`) |
| `docs/` | الخطة والتوثيق / plans and docs |

## البناء / Build

البناء الرسمي بيتم في GitHub Actions. الـ workflow بيحقن محتوى الويب والـ native libs، وبيبدّل الـ placeholders (`__PACKAGE_NAME__`, `__APP_NAME__`) قبل Gradle. علشان كده `app/build.gradle` لوحده مش بيتبني في Android Studio كما هو.

Official builds run in GitHub Actions. A workflow injects the web content and native libs and replaces the placeholders (`__PACKAGE_NAME__`, `__APP_NAME__`) before Gradle runs, so `app/build.gradle` alone does not build as-is in Android Studio.

- `Build APK (native TTS trial)` (`build-native.yml`): بناء Nova الموقّع مع الصوت / signed Nova build with voice.
- `Build debug + emulator test` (`build-debug.yml`): debug APK + اختبارات الوحدة + اختبار المحاكي / debug APK, unit tests, emulator test.
- `Update-install test (emulator)`: يتأكد إن النسخة الجديدة بتتثبت فوق القديمة / checks the new build installs over the old one.
- `CI unit tests` (`ci-test.yml`): اختبارات الوحدة على كل pull request / unit tests on every pull request.

للاختبارات محلياً / unit tests locally:

```
sed -i 's/__PACKAGE_NAME__/com.fathyoman.aiagent/' app/build.gradle
sed -i 's/__APP_NAME__/Nova/' app/src/main/AndroidManifest.xml
mkdir -p app/src/main/assets/www && cp -r ai-agent/. app/src/main/assets/www/
./gradlew :app:testDebugUnitTest   # Gradle 8.7 (الـwrapper في الريبو)
```

(لا تلتزم بالتعديلات دي. فيه Gradle wrapper في الريبو، فمش محتاج Gradle مثبّت / do not commit those edits. The repo carries the Gradle wrapper, so no installed Gradle is needed: `./gradlew`.)

## التوقيع والتحديث / Signing and updates

- التوقيع في CI بس، من أسرار المستودع. مفيش keystore في الريبو.
- Signing happens in CI only, from repository secrets. No keystore is in the repo.
- `applicationId` = `com.fathyoman.aiagent`. شهادة التوقيع ثابتة، والتحديث الداخلي بيقرأ آخر بيلد ناجح على `main` / the signing cert is fixed and the in-app updater reads the newest successful build on `main`.
- التفاصيل / details: `docs/SHIPPING.md`.

## الأمان / Safety

- الفلوس مرفوضة تماماً (دفع، تحويل، شراء).
- Money actions are refused outright.
- الإرسال والحذف والأمان محتاجين موافقة. نص الشاشة بيتعامل كبيانات مش أوامر.
- Send, delete and security actions need approval. Screen text is treated as data, not instructions.
- كل أمر بيتسجل في `nova-audit.jsonl` وخطوات الأدوات في `nova-actions.jsonl` (`/log`).

## الترخيص / License

لسه ما اتحددش ترخيص للمشروع. حتى يتحدد، كل الحقوق محفوظة لصاحب المستودع.
No license has been chosen yet. Until one is, all rights stay with the repository owner.


## Egyptian offline voice proof (UI hook pending)

The live Egyptian speech path is `NativeArz` (model metadata in `TtsPins.kt`), using the bundled `ArzPhon` / `arz-esp.zip` phonemiser data. The native bridge exposes `NativeArz.proveEgyptianSamples()`, which writes five before/after WAV pairs and a `timings.csv` into the app's `nova-voice-proof` folder when the model is installed and ready. The chat page was intentionally not edited; a later UI change can add a diagnostic action that calls this bridge method after `NativeArz` reports ready.
