# حارس الكود — المرحلة 1

ده مش وصف خطة. ده حارس شغال على كود نوفا الحقيقي: بيعرف الملفات المحمية، بيبصمها،
وبيمنع أي تعديل عليها من غير إذن مكتوب ومحدد بالمدة.

**الأساس:** `79eeae9` (نفس كوميت النسخة 1193 على `main`).
**الحالة:** شغال محليًا، ومش مربوط بـ CI ولا ببوابة إصدار. التفاصيل في «حدود الحارس» تحت.

## التشغيل

```bash
node tools/code-guardian/guardian.mjs check                    # فحص الشغل الحالي
node tools/code-guardian/guardian.mjs check --json             # نفس الفحص للبرامج
node tools/code-guardian/guardian.mjs check --baseline <ref>   # + مقارنة ملفات الحارس بمرجع git
node tools/code-guardian/guardian.mjs status                   # ملخص الأسطح
node tools/code-guardian/guardian.mjs record --purpose "..." --reason "..." \
  --scope "..." --risk LOW --verification "..." --files "path/a.kt,path/b.kt"
```

رموز الخروج:

| الرمز | المعنى |
| --- | --- |
| `0` | سليم: مفيش تعديل غير مسموح على أي ملف محمي |
| `2` | فيه مخالفة: تعديل/حذف/نقل/تلاعب في الحارس |
| `3` | مش قادر يفحص (سجل ناقص، بصمة مش موجودة، JSON غلط، نمط مالوش ملفات، مرجع git غلط). **مش «سليم»** |

`3` مقصود: أي حالة مش متأكد منها بتتمنع، مش بتعدّي.

### `--baseline`

`--baseline <ref>` بيضيف فحص تاني: بيقارن `registry.json` و`seal.json` اللي على القرص
بنسختهم في مرجع git معيّن. لو المرجع مش موجود أصلًا، الحارس بيخرج بـ`3` («مش قادر أقارن»)،
مش بـ`2`. استخدمه بالكوميت اللي فيه الحارس نفسه (مثلًا `HEAD` بعد ما الباتش يتركب)،
مش بـ`79eeae9`، لأن الحارس مش موجود في `79eeae9`.

## الأسطح المحمية

| السطح | الخطورة | الملفات | ليه |
| --- | --- | --- | --- |
| `voice-engine` | CRITICAL | 22 | محرك الصوت (`native-tts/`, `voice-layer.js`, `asr/`, `jniLibs/*.so`) + `index.html` (فيه جسر `NativeTts` و`speakReply`) |
| `egyptian-voice` | CRITICAL | 7 | المصري والشخصية (`EgyptianAnswer.kt`, `ArabicRouter.kt`, `persona.json`, `Persona.kt`) |
| `gemini` | CRITICAL | 5 | تكامل Gemini وتوجيه الموديل وحماية الخصوصية + `MainActivity.java` (فيه نداء العميل) |
| `riskgate` | CRITICAL | 7 | `RiskGate` وبوابات الموافقة (`AgentCore.kt`, `Safety.kt`, `RiskMatcher.kt`, …) |
| `navigation` | HIGH | 7 | تنقّل التطبيق (`NovaUiController`, `MainActivity`, `index.html`) |
| `apk-updater` | CRITICAL | 6 | محدّث الـ APK وworkflows الإصدار |
| `auth-config` | CRITICAL | 8 | المصادقة والاقتران والإعدادات و`AndroidManifest.xml` |
| `user-databases` | CRITICAL | 9 | ذاكرة المستخدم وقواعد البيانات و`Outbox` |
| `android-tools` | HIGH | 16 | أدوات أندرويد (`AgentCore.kt` لتحليل الأفعال، `NovaActions`, `ToolLoop`, `shizuku/`, `aidl/`) |
| `code-guardian` | CRITICAL | 4 | الحارس نفسه |

إجمالي الملفات المثبتة: **88** في **10 أسطح**. الأنماط في `surfaces.mjs`، والبصمات في `seal.json`.

### الملفات المشتركة (محسوبة من العضوية الحقيقية، مش قايمة يدوية)

| الملف | الأسطح |
| --- | --- |
| `app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt` | `riskgate` + `android-tools` |
| `app/src/main/java/com/builder/htmlapp/MainActivity.java` | `gemini` + `navigation` |
| `ai-agent/index.html` | `voice-engine` + `navigation` |

الحارس بيحسبهم ويكتبهم في `registry.json#hub_membership`. الإذن لازم يغطي **كل** سطح
بينتمي له الملف، مش واحد بس.

## الإذن

مفيش تعديل على ملف محمي يعدّي إلا بإذن في `tools/code-guardian/authorizations/<id>.json`:

```json
{
  "id": "AUTH-2026-12-13-01",
  "surfaces": ["riskgate"],
  "files": ["app/src/main/java/com/builder/htmlapp/engine/Safety.kt"],
  "accept": {
    "app/src/main/java/com/builder/htmlapp/engine/Safety.kt": "<sha256 المحتوى الجديد>"
  },
  "reason": "سبب مكتوب للتعديل، مش أقل من 10 حروف",
  "approved_by": "Fathy Mohamed",
  "approved_at": "2026-12-13T10:00:00+02:00",
  "expires_at": "2026-12-14T10:00:00+02:00",
  "guard": false
}
```

- `files` لازم مسارات صريحة. `*` **مرفوض**: مفيش موافقة بالجملة.
- `accept` اختياري، لكنه أقوى: بيثبّت المحتوى الجديد بالبصمة، وأي محتوى تاني في نفس المدة بيتمنع.
  لو الحقل موجود وشكله غلط (نص، مصفوفة، بصمة مش 64 حرف، أو من غير مسار الملف)، **الإذن كله
  بيترفض** — مش بيتجاهل. الأذونات المرفوضة الشكل بتظهر في التقرير في قايمة لوحدها.
- `guard: true` مطلوب لأي تعديل على ملفات الحارس نفسه (`tools/code-guardian/**`).
- الإذن برّه المدة = مش موجود. الإذن لسطح تاني = مش موجود.

ملفات `authorizations/` **مش** محمية بالحارس نفسه، لأنها هي اللي بتفتح الحماية. أي إضافة
أو إزالة فيها بتظهر في `git diff` كملف جديد، وده اللي لازم يتراجع.

### `record` مش إذن

`guardian.mjs record` بيسجّل تغيير بسبب ونطاق ومخاطر وخطة تحقق، وده **مش** بيسمح بأي
تعديل على ملف محمي. التسجيل توثيق، والإذن ملف تاني في `authorizations/`. الحارس بيقرا
الإذن بس، ومش بيعتبر أي سجل تغيير موافقة.

## بعد ما تغيير مسموح يتدمج

السجل والبصمة لسه على المحتوى القديم، فالحارس هيفضل يقول «مسموح بإذن» لحد ما الإذن يخلص.
خطوة الترقية (commit لوحده):

```bash
node tools/code-guardian/guardian.mjs registry build --ref <commit-الأساس-الجديد> > /tmp/gen.json
jq '.registry' /tmp/gen.json > tools/code-guardian/registry.json
jq '.seal' /tmp/gen.json > tools/code-guardian/seal.json
```

الترقية دي بتلمس `registry.json` و`seal.json`، يعني محتاجة إذن بـ`guard: true`. ده مقصود:
تحريك خط الأساس نفسه قرار.

## التستات

```bash
node tools/code-guardian/guardian.test.mjs     # 32 تست، كلها على fixtures مؤقتة
```

بتغطي: شجرة نظيفة، تعديل في ملف مش محمي، تعديل/حذف/نقل ملف محمي، ملف مشترك بعضويته
الحقيقية، تعديل كود الحارس، تعديل قائمة الحماية، تعديل البصمة، إذن صالح/منتهي/لسطح غلط/بلا
`guard`، إذن مثبّت بالبصمة (مطابق ومختلف)، `accept` تالف (نص/بصمة ناقصة/من غير مسار الملف)،
رفض `*`، تنبيه إعادة التنفيذ، وfail-closed على: سجل فاضي، مسار `..`، مسار مطلق في البصمة،
ملف يتيم في البصمة، بصمة ناقصة، JSON غلط، مرجع git غلط، ورموز خروج الـ CLI.

## حدود الحارس (اقراها قبل ما تعتمد عليه)

1. **حارس محلي، مش بوابة إصدار.** بيحمي بس لما حد يشغّله. مش مربوط بـ CI، ومفيش حاجة
   بتمنع `git commit` من غير ما يتشغّل. المرحلة 3 في التوجيه هي اللي بتحوّله بوابة.
2. **التغطية على مستوى الملف.** بيقول إن الملف اتغيّر، مش أي دالة أو سطر جوه الملف.
   في ملف زي `index.html` (7318 سطر) ده معناه «راجع الملف»، مش «السطر ده اتغيّر».
3. **ملفات جديدة مش متغطية.** الحارس بيثبّت قايمة ملفات معروفة. لو حد ضاف ملف جديد جوه
   مجلد محمي (أو ملف بيعيد تنفيذ سطح محمي)، مش هيتحسب مخالفة — التنبيه الوحيد
   (`DUPLICATE_IMPLEMENTATION_SUSPECT`) بيدوّر على تعريف جديد لاسم جسر محمي في ملف برّه
   السطح، وده تنبيه مش حجب.
4. **تغيير صلاحية التنفيذ (chmod +x) مش متغطي.** البصمة على المحتوى بس. تحويل الملف لـ
   symlink متغطي (`PROTECTED_MODE`)، لكن صلاحيات الملف لأ.
5. **الإذن سجل، مش إثبات.** الحارس بيتأكد إن الإذن شكله سليم ومدته جارية وإنه بيغطي الملف
   بالاسم، بس مش قادر يتأكد إن فتحي نفسه وافق. ده محتاج مراجعة بشرية.
6. **التلاعب المتسق مش بيتمنع.** لو حد عدّل `seal.json` و`registry.json` مع بعض بمسار
   متسق، الأثر يبان في `git diff` بس. الحارس بيكشف التعديل على واحد منهم، مش تنسيق الاتنين.
7. **مش بيغطي:** تنفيذ مكرر بالمعنى الدلالي، كود مش مستخدم، تغيير API كاسر، تحليل ثابت،
   بناء، جهاز. دي بنود في التوجيه ومراحل تانية.
8. **مفيش تحقق على جهاز.** مفيش APK جديد ومفيش محاكي: الحارس بيتحقق من الملفات، مش من
   إن التطبيق شغال.

## إضافة سطح جديد

1. ضيف تعريف في `SURFACES` جوه `surfaces.mjs` (id، عنوان، خطورة، سبب، أنماط، أسماء جسر).
2. `registry build` + الترقية زي فوق (بإذن `guard: true`).
3. `node tools/code-guardian/guardian.test.mjs` و`guardian.mjs check`.
