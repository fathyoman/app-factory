# Nova — الخطة والوضع الحالي (main line)

المستودع ده هو **النسخة الأساسية** لمشروع Nova: نسخة كاملة من مشروع Fa الموجود (تصدير Drive بتاريخ 2026-11-30، أصله fathyoman/app-factory). كل التطوير الجديد يحصل هنا. مستودع `nova` المنفصل (Kotlin) بقي مكتبة جانبية للأفكار والمحرك.

## الوضع
- المشروع تطبيق WebView: الذكاء في `ai-agent/index.html`، الغلاف Java في `app/src/main/java/com/builder/htmlapp/`، ومحرك Kotlin في `.../engine/` (حلقة الوكيل، بوابة المخاطر، الذاكرة، ToolLoop، ActionLog).
- الصوت: Supertonic 3 (sherpa-onnx 2.0.4) من `native-tts/`، عشرة أصوات. صوت Piper القديم موجود في نفس الملف ومش معروض، والسبب في `docs/native-voice.md`.
- `ota/` = شِل التحديث الذاتي. `aura-pc/` = أدوات Aura للكمبيوتر (مش جزء من تطبيق Nova).
- مستودع `nova` المنفصل بقي مكتبة جانبية للأفكار فقط. الدمج في المحرك اتعمل.
- البناء والشحن: `docs/SHIPPING.md`.

## البناء والاختبار
- `Build debug + emulator test` (`.github/workflows/build-debug.yml`): يبني APK debug **بدون أي secrets**، ويشغّله على محاكي Android 34 x86_64 (KVM) ويعمل screenshots تتحفظ في `test-shots/`.
- الـ workflows الأصلية تحتاج Secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_PASSWORD`, `KEY_ALIAS`. من غيرهم تفشل خطوة التوقيع.
- سكربت المحاكي: `scripts/emu-nova.sh` (تثبيت، تشغيل، screenshots + UI dump + logcat).

## الخطوة الجاية
- لسه مش متوصل في Gradle: `native-tts/`, `ota/`, `factory-client/` (الـ workflows بتنسخها وقت البناء). ده مقصود حالياً.
- مفيش `androidTest`. الاختبار على المحاكي بيتم من الـ workflows (`build-debug.yml`, `update-install-test.yml`).
- لو اتغيّر شيء في الخطوات دي، عدّل الملف ده.
