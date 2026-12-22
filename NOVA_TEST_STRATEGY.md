# استراتيجية التست والنشر عند Nova

آخر تحديث: ٢٢ ديسمبر ٢٠٢٦ (قاعدة فتحي: «عايز كل الإصلاحات حزم صغيرة»).

## القاعدة الأولى: الحزمة الصغيرة بتستهدف هدفها بس
- كل حزمة (APK أو تحديث صغير) بتغيّر **الحاجة اللي هي معمولة عشانها بس**. ممنوع أي تعديل جانبي،
  أي تحسين صغير، أي تنظيف — حتى لو شكله أحسن.
- الحجم مش عذر: «التحديث ٢٠–٤٠ ميجا تمام» لا يعني إننا نوسّع النطاق.
- قبل النشر بنقول بالاسم: إيه الملفات والدوال اللي اتغيرت، وإيه اللي **مالوش علاقة** واتأكدنا إنه
  ما اتلمسش (الصلاحيات المصدّرة، `extractNativeLibs`، توصيل litertlm، محرك الدماغ المحلي، إصدار
  Kotlin، `PermissionGate`).

## القاعدة التانية: أي تست جديد بيتشغّل على الملف المنشور
كل تست بيخص الصفحة بياخد مسار الصفحة كأول وسيط، فبيتشغّل على **الملف المستخرج من الشحنة** مش على
الريبو:

```
node ai-agent/nova-scope.test.mjs        /tmp/out/nova-web.html /tmp/app-factory/ai-agent
node ai-agent/nova-arz-load.test.mjs     /tmp/out/nova-web.html
node ai-agent/nova-voice-tail.test.mjs   /tmp/out/nova-web.html
node ai-agent/nova-composer.test.mjs     /tmp/out/nova-web.html
node ai-agent/nova-repeat.test.mjs       /tmp/out/nova-web.html
node ai-agent/nova-prompt-trace.test.mjs /tmp/out/nova-web.html
node ai-agent/nova-chat-retry.test.mjs   /tmp/out/nova-web.html
node ai-agent/nova-kb-import.test.mjs    /tmp/out/nova-web.html
node ai-agent/nova-ota-cache.test.mjs    /tmp/out/nova-web.html
```

السبب: كل عيب وصل لفتحي في ٢٢ ديسمبر كان بيعدّي التستات لأن التست بيفحص الدالة لوحدها (تقطيع نص
الدالة وتشغيلها في `vm` بيخليها global، فالغلط في النطاق ما بيبانش). عيوب اليوم: `nvArzActive`
(دالة جوّه حلفة مش منشورة)، `input.value=''` (الإرسال المرفوض بيسيب النص)، وذيل الصوت (المؤقّت
بيغلب الساعة).

## القاعدة التالتة: كوميت مشروط بالتستات
`scripts/commit-if-green.sh "رسالة"` — بيولّد self-map، بيتأكد `--check` أخضر، بيشغّل كل التستات،
وبعد كده بس بيعمل كوميت. (درس: كوميت عدّى وأنا شايف `2 fail` في نفس الشيل، فالـCI طلع أحمر.)

## القاعدة الرابعة: فحص العزل بين حزمتين
`scripts/bundle-scope-check.sh <bundle.zip> [page.html]` — بيفك الحزمة، بيشيل سطر
`<!--NOVA-BUILD vc=…-->` و`<!--NOVA-OTA …-->`، وبيعمل diff بين صفحتها وصفحة الريبو. لو فيه أي
تغيير بره نطاق الإصلاح، **مايتنشرش**.

## حدود معروفة
- حزمة التحديث الصغير فيها **ملف الصفحة بس** (`nova-web.html`): ملفات `<script src="…">` زي
  `voice-layer.js` بتتحمّل من أصول الـAPK، فإصلاحها محتاج APK.
- حزم الـOTA لازم تكون `base` أعلى من `versionCode` المثبّت، وإلا الشل بيرفضها (`oldpage`).
- الـCI أحيانًا بيقع على `429` من مضيف `onnxruntime` — ده عيب في الـrig مش في الكود؛ الحل إعادة
  تشغيل الخطوة الفاشلة (`rerun-failed-jobs`).
