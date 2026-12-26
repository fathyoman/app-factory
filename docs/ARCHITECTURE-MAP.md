# خريطة نوفا المعمارية — المرحلة الأولى

كل سطر هنا من قراءة الكود نفسه: مسار نداء، سطر في ملف، أو مخرج أمر اتنفذ. الملفات اللي اتقالت في
README واتأكدت من وجودها بس **من غير** ما أشوف إنها موصولة، مكتوب عليها «موجودة، مش موصولة مؤكد».
الخريطة على `c371667f` (نفس نقطة البداية في `BASELINE-AUDIT.md`).

---

## ١. نقطة الدخول

| الطبقة | الملف والسطر | إيه بيحصل |
| --- | --- | --- |
| أندرويد | `AndroidManifest.xml` — `.MainActivity` (`exported=true`, LAUNCHER, `configChanges=orientation|screenSize|keyboardHidden`) | نقطة الدخول الوحيدة للتطبيق |
| نظام المشاركة | نفس الملف — `intent-filter` على `SEND` / `text/plain` وصورة | «نوفا يشوف»: نص أو صورة من تطبيق تاني تدخل المحادثة جاهزة |
| WebView | `MainActivity.java:500-640` | بتحمّل صفحة `ai-agent` وتركّب **17 جسر** `addJavascriptInterface` |
| الصفحة | `ai-agent/index.html` — 1,725,700 بايت · 20,713 سطر | الواجهة + العقل + كل منطق الرد |

الحارس (`MainActivity.java:501`) فيه تعليق مقصود: كل جسر جديد لازم يعدّي باسم متغير، لأن اختبار
خطوة الحقن بيتأكد إن فيه `addJavascriptInterface(new Object() {` واحد بالظبط.

## ٢. تنقّل الشاشات (18)

`SELF.md` متولّد من الكود بـ`scripts/gen-selfmap.mjs`، و`--check` بيعدّي (18 شاشة · 197 زرار ·
17 جسر · 29 صلاحية · 134 إعداد · 3 موديل). الشاشات:

`main` (الرئيسية) · `drawer` (القائمة الجانبية) · `settings` · `vlPanel` (قايمة الأصوات) ·
`vsPanel` (حالة الأصوات) · `nvStBox` (المساحة) · `memPage` · `toolPage` · `skPage` · `forgePage` ·
`bkPage` (الكتب) · `brPage` (التصحيح اللاسلكي) · `brAdvBox` (الإقران المتقدم) · `camBox` ·
`camVid` · `live` (الشاشة الحية) · `dgBox` (التشخيص) · `selfOwnerBox` (صورة نوفا عن نفسها).

**التحقق:** الأسماء والأزرار من `SELF.md` المتولّد، ومطابقته بيفحصها `gen-selfmap --check` في الـCI
وفي محلي. **مش متحقق:** إن كل زرار شغال على جهاز — ده شغل المرحلة P2 (`SCREEN-BUTTON-MATRIX`).

## ٣. مسار الطلب: من الكتابة أو الصوت للمحرك

### الكتابة
`sendBtn` → دالة الدور → `nvTurnPrompt` (`index.html:13898`) تبني الـsystem من:
هوية + `personaLead()` + `selfKernel()` + صورة نوفا + `capIdentity()` + `capBlock(nvRt.names)` +
`capRules()` + `profileBlock()` + مهارات + ذاكرة + ملخص اليوم + حقائق الجهاز (`NV_FACTS`) + الساعة.

### الصوت
`micBtn` → `NovaVoice.asrStart()` (`index.html:10739`) → `AsrBridge.startRecord()` في الطبقة الأصلية
→ `NovaVoice.asrStop()` → الأصل بيرجّع النص بـ`window.__onAsrText` → نفس دالة الدور.
`NovaVoice` هو `Object` مجهول في `MainActivity.java:503` فيه: `asrStatus` · `asrMetered` ·
`asrDownload` · `asrStart` · `asrWhy` · `asrStop` · `asrCancel` — كلهم محجوزين بـ`isTrustedCaller()`.

### بعد ما النص يبقى جاهز
1. `nvPlan` = ترتيب المزوّدين.
2. قبل أي نداء: `nvCloudSendAllowed(nvSendCarriesMemory)` — لو الرد شايل ذاكرة محفوظة والموافقة
   مقفولة، الطلب **ما بيخرجش** ورسالة الموافقة هي الرد (`index.html:14149+`).
3. `nvAskProvider(pv, ctl)` بينده `chatGemini` (`10085`) أو `chatOAI` حسب المزوّد، بموديل
   **مثبّت** لو المستخدم ثبّت واحد (`nvPinProv`/`nvPinModel`).
4. مهلة أول توكن ٥ ثواني (`NV_FIRST_TOKEN_MS`)، ومهلة الدور الكلية (`NV_TURN_MAX_MS`) مع
   `nvTurnWatchdog`، ومحاولة تانية تلقائية واحدة، والرد الجزئي بيتحفظ قبل كلام الفشل.
5. المسار السريع (`__nvQuick`) للكلام اللي مش طلب (تحية/تأكيد) — بيضيف تعليمات القِصَر
   على الـsys، ما بيستبدلهوش (إصلاح ٢٤ ديسمبر).

## ٤. اختيار الموديل

| الحاجة | المكان | الحالة |
| --- | --- | --- |
| موديل السحابة | `GMODELS` + `gmIdx` في الصفحة | شغال |
| تثبيت موديل لمزوّد | `nvPinProv` / `nvPinModel` → `_pinM` في `nvAskProvider` | شغال (الكود بيقرا المثبّت ويبعته) |
| نوع المحرك المحلي | `engineKind` (`gguf` افتراضي / `litert`) → `NovaBrain.setEngineKind` | شغال، والتقرير بيقرا `statusJson` |
| الموديل المحلي | Gemma 4 E2B مثبّت بالبصمة (`cb571099`)، والقديم بيتعرف عليه كـ`legacy` | شغال |
| الكتالوج | `NovaBrain.catalogSelect/catalogCheck/catalogRam/catalogDelete` | شغال (إصلاح ١٢ نداء جسر على `nvB`) |
| اختيار حسب المهمة | `engine/ModelRouter.kt` — `Target.OLLAMA/GEMINI` + `FallbackClient` + `GuardedClient` | موجود ومقروء، **مش مؤكد إن الصفحة بتستخدمه** (الصفحة عندها `nvPlan` بتاعها) |

## ٥. التوجيه محلي/سحابي

- **السحابة:** `chatGemini` → `generativelanguage.googleapis.com/v1beta/models/<m>:generateContent`
  بمفتاح من `gkey()`، و`chatOAI` لمزوّدات متوافقة مع OpenAI.
- **المحلي:** `NovaBrain.jobStart('ask', sys, user)` + `jobPoll` (مش `ask` المتزامن، لأن ده بيقفل
  الجسر لحد المهلة) — `index.html:3112` و`3283`.
- **بدون نت:** `OFF.on` → `nvAsk` بيرمي `offlineErr`، و`NovaNet.isOffline` في الطبقة الأصلية،
  و`shouldInterceptRequest` بيرجّع 403 (كوميت `4cc81b8b`). الغلاف العام على `fetch`/`fetchT`
  بيمنع أي مسار سحابي وقت الأوفلاين.
- **المسابقة:** `NovaModes.race` بتشتغل بس لما مفيش رد لسه، وبتسجّل الزمن وعدد النداءات في سجل
  التشخيص.

## ٦. استدعاء الأدوات

| الخطوة | المكان | الملاحظة |
| --- | --- | --- |
| تعريف الأدوات | `TOOLS[0].function_declarations` (96 أداة في `SELF.md`) | تتنادى بأسمائها |
| التوجيه للأداة | `nvRoutePick` (`6407`) و`nvRouteHit`/`nvRouteNorm` | اختيار بالجذر، مش بالكلمة الحرفية |
| التنفيذ | `runToolCore` (`8382`) → `runToolInner` | كل مسار خروج بيسجّل |
| تصنيف الفعل | `gateKind(name)` → `read` / غير كده | القراءة مش محتاجة موافقة |
| منع التكرار | `TASKLEDGER[ledgerKey(name,args)]` | نفس الفعل بنفس المعاملات في نفس المهمة ما يتنفذش مرتين |
| وضع التجربة | `dryOn() && DRYSIDE[name]` | مفيش كتابة، فمفيش لقطة ولا رجوع |
| البوابة | `gateNote(...)` + `NovaGate.invoke` للأفعال الأصلية | الموافقة قبل الفعل |
| التسجيل | `nvRecord` + `nova-toolbook.js` | آخر تشغيل ناجح وسجل الاستخدام |

## ٧. جسور JS↔Android (17)

`NovaVoice` · `NovaAvatar` · `NovaTg` · `NovaTheme` · `NovaBrain` · `NovaDesktop` · `NovaRecall` ·
`NovaMemory` · `NovaApk` · `NovaVision` · `NovaKnowledge` · `NovaSelfLog` (بناء debug بس) ·
`NovaBand` · `NovaContract` · `NovaBridge` (AccessApi) · `NovaLifecycleNative` · `NativeTts`.

كلهم في `MainActivity.java:545-636`، وكل الدوال الحساسة بتبدأ بـ`if (!isTrustedCaller()) return …`.
`NovaBrain` لوحده فيه 28 دالة (`jobStart` · `jobPoll` · `jobAbandon` · `engineKind` · `setEngineKind` ·
`catalogSelect` · `askBooks` · `storageJson` · `storageClean` …).

## ٨. الذاكرة والتخزين

| المخزن | الملف | إيه فيه |
| --- | --- | --- |
| استرجاع المحادثات | `localbrain/NovaRecall.kt` + `SqliteMemoryStore.kt` + `RecallLog.kt` | `add` · `addBatch` · `search` · `fts` · `factAdd` · `factActive` · `stats` |
| فهرس المتجهات | `localbrain/MemoryBridge.kt` + `SqliteVecStore.kt` + `OnnxEmbedder.kt` + `EmbedInstall.kt` | `index` · `search` · `embedState` · `embedProgress` |
| الذاكرة الشخصية | `engine/PersonalMemoryStore.kt` + `PersonalMemory.kt` + `SelfImage.kt` | حقائق وصورة نوفا عن نفسها |
| الصفحة | `localStorage` (134 إعداد) + `DB.getMeta('profile')` | إعدادات وملف فتحي |
| اليوم | `nova-day.js` + `nvDayDigest` | سياق اليوم، بيتحط لو الموافقة تسمح |

قاعدة صريحة في `nvTurnPrompt`: الذاكرة المحفوظة **مش** بتتبعت لمزوّد سحابي إلا بموافقة منفصلة
وقابلة للسحب (`_nvShareSavedMemory`)، والأوفلاين يقدر يستخدمها محليًا.

## ٩. الصوت وSTT

| الاتجاه | المسار |
| --- | --- |
| إدخال (STT) | `micBtn` → `NovaVoice.asrStart/asrStop` → `AsrBridge` → `engine/asr/` (`NovaAsr` · `AsrGate` · `AsrPin` · `AsrChunker` · `MicOwner`) → `window.__onAsrText` |
| إخراج (TTS) | `speakReply` (`10293`) → `NativeArz.speak` (`10318`) / `NativeTts` |
| ترتيب الأصوات | `engine/tts/TtsChoice.kt` (`object TtsChoice`, سطر 11): Gemini Sulafat → tiny-voca المصري → KemeTone → Piper → صوت الجهاز |
| تقطيع الرد | `speech-stream.js` — بيقطع على نهاية جملة من غير ما يقطع كلمة |
| بarge-in / مقاطعة | `nova-barge.js` |

**مش متحقق:** إن الصوت بيشتغل على جهاز حقيقي. الحد المطلوب في `docs/SHIPPING.md` هو WAV من
التليفون نفسه من غير نت، ومحصلش هنا.

## ١٠. التحديثات

| النوع | المسار | الحماية |
| --- | --- | --- |
| حزمة الويب (OTA) | `ota/ota.json` (base 1360 · seq 116 · sha256) → `NV_OTA_RAW` من `raw.githubusercontent.com` → `nvOtaDownload` → `nvFullCheck` → `nvIdbPut` | بوابة النسخة الكاملة (`docs/FULL-COPY-GATE.md`): شاشات وأزرار ومعالجات وids، وشيل حاجة لازم يتعلن في ختم `NOVA-OTA`، وتشغيل فعلي في iframe معزول |
| الشِل | `ota/nova-shell.html` | بيقارن `base`/`minNative` بـversionCode المثبّت، ويرفض القديم (`oldpage`) |
| APK | `ApkUpdateService.java` (تنزيل + `sha` + تثبيت) و`apk/NovaApk.kt` (`inspect` · `extractPage` · `stage` · `currentSigner`) | الملف اللي هيتثبت لازم يكون هو المنشور (بصمة)، والتوقيع ثابت |
| النشر | `.github/workflows/publish-release.yml` | شرط SHA: نفس تشغيل البناء، و`ci-test` ناجح على نفس SHA، وكل check-run أخضر، و`apk.sha256` موجود |

## ١١. الصلاحيات والأمان

| الطبقة | الملف | إيه بيعمل |
| --- | --- | --- |
| تصنيف الخطر | `engine/AgentCore.kt:27-63` | `enum Risk { SAFE, MONEY, SECURITY, DELETE, SEND }` + `classify` + `needsConfirmation` (أي حاجة غير SAFE محتاجة تأكيد) |
| مطابقة الكلمات | `engine/RiskMatcher.kt` | قوايم أمان/فلوس/حذف/إرسال + regex على النص المطبَّع |
| بوابة الصلاحيات | `engine/PermissionGate.kt` | `GateCategory` · `GateState` · `GateEffect{READ,WRITE,EXECUTE}` · `fingerprint(args)` · `isSecret` |
| بوابة الصفحة | `index.html` — `nvPressGate` · `gateKind` · `gateNote` · `gate-dialog.js` | الموافقة قبل الفعل، والقراءة مش محتاجة |
| بوابة الأصل | `access/AccessApi.kt:540,589` — `gateRules` · `gateDecide` | القرار النهائي في الطبقة الأصلية |
| الثقة | `isTrustedCaller()` على كل جسر | الصفحة مش موثوقة تنده جسر من غير سياق موثوق |
| الفلوس | `README.md` + `Risk.MONEY` | مرفوضة من الأصل، مش محتاجة موافقة عشان تترفض |
| شبكة | `network_security_config` + `usesCleartextTraffic=false` + `NovaNet.isOffline` + `shouldInterceptRequest` 403 | مفيش HTTP مكشوف، والأوفلاين بيقطع السحابة |

## ١٢. سجل العمليات

| السجل | المكان | إيه بيتسجل |
| --- | --- | --- |
| خطوات الأدوات | `engine/ActionLog.kt` → `nova-actions.jsonl` | `Outcome { OK, FAILED, DENIED, REFUSED, UNKNOWN_TOOL, INCONCLUSIVE }`، آخر 200 |
| سجل الأوامر | `nova-audit.jsonl` (في `MainActivity`/`NovaCommands`/`Access.kt`) | كل أمر ونتيجته |
| سجل الصفحة | `nvLog` + `dgBox` | نداء كل مزوّد ووقته، السباق، الإلغاء |
| Toolbook | `nova-toolbook.js` | فهرس الأدوات وآخر تشغيل ناجح |
| الحارس | `tools/code-guardian/` | 88 ملف محمي في 10 أسطح، بوابة في الـCI |

---

## ١٣. الوحدات: وظيفة · ملفات · مدخلات · مخرجات · اعتماديات · اللي يتأثر

| الوحدة | وظيفتها | ملفاتها | مدخلاتها | مخرجاتها | اعتمادياتها | اللي يتأثر لو اتعدلت |
| --- | --- | --- | --- | --- | --- | --- |
| الغلاف | يشيل WebView ويركّب الجسور | `MainActivity.java` · `NovaUiController.java` | Intent، لمس، أذونات | صفحة محمّلة + 17 جسر | `ai-agent/` · `access/` | كل جسر، وكل شاشة (سطح `navigation` + `gemini` في الحارس) |
| الصفحة/العقل | الواجهة + بناء السياق + اختيار المسار | `ai-agent/index.html` + 30 ملف js | نص/صوت، إعدادات، ذاكرة | رد، نداء أداة، نداء مزوّد | كل الجسور | كل حاجة في التطبيق (سطح `voice-engine` + `navigation`) |
| المحرك المحلي | تحميل وتشغيل الموديل المحلي | `localbrain/` (Gguf* · EngineKind · HeavyModelSlot · Brain*) | sys+user، نوع المحرك | رد، حالة، مساحة | litertlm / llama.cpp / native libs | الشات المحلي، الكتالوج، شاشة المساحة |
| الحلقة الذكية | تنفيذ خطوات على الشاشة | `engine/AgentCore.kt` · `AgentLoop` · `NovaActions.kt` | نص الطلب، شجرة الشاشة | أفعال + نتائج | خدمة الوصول | كل أداة أندرويد (سطح `android-tools` + `riskgate`) |
| ToolLoop | دورات أداة→نتيجة | `engine/ToolLoop.kt` · `ActionParser.kt` | مهمة + أدوات | نص نهائي + سجل | `ToolSkill` | أي أداة جديدة |
| البوابات | منع الفعل من غير موافقة | `PermissionGate.kt` · `RiskMatcher.kt` · `AgentCore.kt` · `GateTicket.kt` | فعل + معاملات | قرار + تذكرة | إعدادات البوابة | كل فعل كتابة/إرسال/حذف (سطح `riskgate`) |
| الذاكرة | تخزين واسترجاع | `localbrain/NovaRecall.kt` · `SqliteMemoryStore.kt` · `SqliteVecStore.kt` · `OnnxEmbedder.kt` · `MemoryBridge.kt` | نص، وقت، سؤال | نتائج بحث، حقائق | SQLite + ONNX | سياق الرد، الخصوصية، ترقية قاعدة 1299 |
| الصوت | نطق وتفريغ | `native-tts/` · `engine/tts/` · `engine/asr/` · `NovaVoice` · `NativeArz` | نص عربي، مايك | WAV/بث، نص مفرّغ | sherpa-onnx · tiny-voca · KemeTone | كل تجربة صوت (سطح `voice-engine` + `egyptian-voice`) |
| التحديث | تنزيل وتطبيق نسخة | `ota/` · `ApkUpdateService.java` · `apk/NovaApk.kt` | `ota.json`، APK | نسخة جديدة | GitHub raw + توقيع | كل مستخدم على نسخة قديمة (سطح `apk-updater`) |
| الجسور | عبور JS↔أندرويد | `MainActivity.java:545-636` + `access/AccessApi.kt` | نداء JS | JSON/boolean | `isTrustedCaller` | أي شاشة بتستخدم الجسر (سطح `auth-config`) |
| البناء | إنتاج APK/حزمة | `.github/workflows/` (7) · `scripts/` (17) | كوميت، أسرار التوقيع | APK موقّع، حزمة OTA | GitHub Actions | كل تسليم (سطح `apk-updater`) |

---

## ١٤. ملاحظات مهمة على الخريطة

1. **`engine/` فيه 71 ملف.** الخريطة دي بتغطي المسارات اللي بتشتغل فعلاً ومتحققة بنداء أو سطر.
   الباقي (زي `ConcurrencyPlanner` · `Disagreement` · `LessonLearner` · `GuideMode` · `PerAppMemory`)
   **موجود، ومش مؤكد إنه موصول** — محتاج جولة قراءة لوحده.
2. **`ModelRouter.kt` مقابل `nvPlan`:** الاتنين بيوجّهوا. الصفحة بتوجّه بنفسها، والمحرك عنده
   راوتر تاني. مفيش دليل على إن الاتنين متزامنين — ده احتمال ازدواج توجيه، مش عيب مؤكد.
3. **96 أداة** في `SELF.md`، و`TOOLS[0]` هو المصدر. مافحصتش كل أداة على حدة.
4. **`native-tts/` و`ota/` و`factory-client/` مش مربوطة في Gradle** — الـworkflows بتنسخها وقت البناء
   (`docs/MAIN-LINE.md`). يعني تعديل فيهم ما بيظهرش في بناء محلي.
5. **اللي اتحقق منه هنا:** وجود الملف، ومسار النداء، وسطر التنفيذ. **اللي مااتحققش:** سلوك على جهاز،
   وكل زرار، وكل أداة، وكل إعداد.

## ١٥. بند من مراجعة ٢٢ ديسمبر — تحقق مستقل

الذاكرة بتقول إن «حارس الكود كبوابة» اتقفل. **التحقق:** `ci-test.yml` فيه خطوة
`node tools/code-guardian/guardian.mjs gate` بترجع كود خروج غير صفري عند مخالفة جديدة — **مقفول فعلاً**.
و«توقيع `models.json`» مش لاقي له أثر في الخريطة دي؛ **لسه غير متحقق**، مش مقفول ولا مفتوح.
