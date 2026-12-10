# جسر الصلاحيات

الجسر بيدخل الموبايل من التصحيح اللاسلكي اللي في الإعدادات، بالصلاحية اللي بياخدها أي جهاز كمبيوتر
لما يعمل pairing. مفيش روت، ومفيش أي حاجة بتتفتح على النت.

## إيه اللي بيحصل بالظبط

1. المستخدم بيشغّل «تصحيح لاسلكي» و«إقران جهاز بكود» من شاشة المطورين. أندرويد بيعرض إشعار فيه
   الكود والبورت.
2. `PairingCodeWatcher` بيقرا الكود والبورت من الإشعار (إذن قراءة الإشعارات)، وبعد ما ياخدهم
   بيقفل نفسه فورا: `COMPONENT_ENABLED_STATE_DISABLED`، والإذن بيتشال من الإعدادات.
3. `BridgeKey` بيعمل مفتاح RSA-2048 وشهادة موقعة ذاتيا في `filesDir/adb/`، وده اللي بيعرّف الموبايل
   على نفسه قدام خدمة التصحيح.
4. `AdbBridge` بيعمل pairing ثم connect، وبعد كده كل أمر بيمر على `BridgePolicy.allowed` قبل ما
   يوصل للشل، وكل أمر بيتكتب في `nova-bridge-audit.jsonl`.

## الطبقات

| الملف | اللي بيعمله |
| --- | --- |
| `AdbBridge.kt` | pair / connect / shell / forget، سياسة الأوامر، سجل التدقيق |
| `BridgeKey.kt` | مفتاح RSA والشهادة |
| `PairingCodeWatcher.kt` | قراءة كود الإقران من الإشعار، وبعدها بيقفل نفسه |
| `BridgeApi.kt` | اللي الصفحة بتناديه: الحالة، الإقران، قايمة التطبيقات، الصلاحيات، أدوات المختبر |
| `LabsTools.kt` | أدوات المختبر: أمر لكل أداة وطريقة رجوع لكل أداة بتغيّر حاجة |

## السياسة

`BridgePolicy.allowed` قايمة بيضاء بتعابير منتظمة: `pm grant/revoke/clear/disable-user/enable/uninstall/install-existing`،
`appops set/get`، `settings get/put`، `svc`، `wm`، `am start/force-stop`، `getprop`، `dumpsys`،
`cmd` المحدودة، `ls` على مسارات محددة، `id`، `input`، `screencap`. أي أمر برّه القايمة بيترفض قبل
ما يتنفّذ، والرفض بيتسجل.

## اللي الجسر مش بيعمله

- مفيش روت، ومش بيدّي روت.
- باسوردات الواي فاي مش مقروءة: الملف محمي ومحتاج روت على أندرويد 10 وطالع. الأداة بتقول كده في
  الشاشة بدل ما توعد بحاجة مش هتحصل.
- مش بيفتح بورت على الشبكة، ومش بيبعت حاجة لأي سيرفر.

## الترخيص

`libadb-android` 3.1.1 و`spake2-android` 2.2.1 مضافين كـ jar في `app/libs/`، ومكتبة `libspake2.so`
في `jniLibs/arm64-v8a` و`jniLibs/x86_64`. المشروع الأصلي مرخّص
«GPL-3.0-or-later OR Apache-2.0»، والفرع الماخود هنا هو Apache-2.0 وحده، عشان مايفرضش GPL على
التطبيق كله. نص الترخيص في `docs/libadb-COPYING.txt`.

مكتبات Kotlin/Java التانية اللي الجسر بيستخدمها (`org.conscrypt:conscrypt-android`،
`org.bouncycastle:bcpkix-jdk18on`) Apache-2.0 وMIT/Bouncy Castle License على الترتيب.
