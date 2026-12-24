// حارس الحزمة/النسخة: مفيش APK من تغيير ويب بس.
//
// التشغيل: node --test ai-agent/release-kind.test.mjs
//
// فتحي (٢٤ ديسمبر): «مثبت القاعده دي بقى لك ثلاث اربع ايام كل مره عمال تغلط» — فالمطلوب مش وعد،
// مطلوب حارس بيمنع. التست ده بيثبت إن الحارس بيمنع فعلًا، وإن الـworkflow بينادي عليه قبل البناء.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { classify, requireNative, isNative } from '../scripts/release-kind.mjs';

const ROOT = new URL('../', import.meta.url);
const NATIVE_YML = fs.readFileSync(new URL('.github/workflows/build-native.yml', ROOT), 'utf8');

test('تغيير ويب بس = مرفوض، والرسالة بتسمّي الملفات', () => {
  const files = ['ai-agent/index.html', 'ai-agent/nova-forge.js', 'ai-agent/nova-install-approval.test.mjs'];
  const r = requireNative(files);
  assert.equal(r.kind, 'web');
  assert.equal(r.ok, false, 'الحارس سمح ببناء APK لتغيير ويب بس');
  assert.match(r.message, /مرفوض/);
  assert.match(r.message, /ai-agent\/nova-forge\.js/);
  assert.match(r.message, /حزمة OTA/);
});

test('ملف Kotlin واحد بيسمح بالـAPK وبيتطبع', () => {
  const files = ['ai-agent/index.html', 'app/src/main/java/com/builder/htmlapp/engine/FailureLedger.kt'];
  const r = requireNative(files);
  assert.equal(r.kind, 'native');
  assert.equal(r.ok, true);
  assert.deepEqual(r.native, ['app/src/main/java/com/builder/htmlapp/engine/FailureLedger.kt']);
  assert.match(r.message, /FailureLedger\.kt/);
});

test('الملفات الأصلية بتتعرف من النوع والمكان', () => {
  assert.ok(isNative('app/src/main/java/x/Y.kt'));
  assert.ok(isNative('native-tts/NativeArz.java'));
  assert.ok(isNative('app/src/main/res/values/strings.xml'));
  assert.ok(isNative('app/build.gradle'));
  assert.ok(isNative('app/src/main/jniLibs/arm64-v8a/libx.so'));
  assert.ok(!isNative('ai-agent/index.html'));
  assert.ok(!isNative('ai-agent/nova-forge.js'));
});

test('ملفات الويب اللي مش في طبقة الويب مابتخلّيش التغيير أصلي', () => {
  const r = classify(['docs/README.md', 'ai-agent/index.html', 'tools/code-guardian/baseline.json']);
  assert.equal(r.kind, 'web');
  assert.equal(r.web.length, 1);
  assert.equal(r.neutral.length, 2);
});

test('مفيش ملفات = مرفوض (مش «افتراضيًا موافق»)', () => {
  const r = requireNative([]);
  assert.equal(r.ok, false);
  assert.match(r.message, /مفيش أي ملف متغيّر/);
});

test('الـworkflow بينادي الحارس قبل ما يبني، وبيقفل على تغيير ويب', () => {
  const at = NATIVE_YML.indexOf('release-kind.mjs');
  assert.ok(at > 0, 'الـworkflow مش بينادي حارس التصنيف');
  const step = NATIVE_YML.slice(Math.max(0, at - 900), at + 200);
  assert.match(step, /--require-native/, 'الحارس بيتنادى من غير --require-native فمابيقفلش');
  assert.match(step, /Refuse/, 'مفيش خطوة اسمها صريح إنها بترفض');
  /* لازم تكون قبل خطوة بناء الـAPK نفسها. */
  const buildAt = NATIVE_YML.indexOf('Inject app content');
  assert.ok(buildAt > at, 'الحارس متأخر عن البناء');
});
