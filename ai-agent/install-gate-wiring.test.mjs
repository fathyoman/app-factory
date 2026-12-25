import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const activity = readFileSync(
  new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url),
  'utf8',
);
const service = readFileSync(
  new URL('../app/src/main/java/com/builder/htmlapp/ApkUpdateService.java', import.meta.url),
  'utf8',
);
const gate = readFileSync(
  new URL('../app/src/main/java/com/builder/htmlapp/apk/ApkInstallGate.java', import.meta.url),
  'utf8',
);

/* بوابة الجودة (٢٥ ديسمبر): `Android.installApk` كانت مكشوفة من غير أي بوابة في جافا — أي صفحة
   تقدر تناديها. البوابة القديمة كانت على مسار updateApkNative بس. الاختبارات دي بتتأكد إن الحكم
   جوه الميثود نفسها، وإن الصفحة مش هي اللي بتحكم. */

function installApkBody() {
  const start = activity.indexOf('@JavascriptInterface public void installApk(');
  assert.ok(start > 0, 'installApk مش موجودة');
  const end = activity.indexOf('@JavascriptInterface', start + 10);
  return activity.slice(start, end > start ? end : activity.length);
}

test('installApk checks the file itself before anything is installed', () => {
  const body = installApkBody();
  const gateAt = body.indexOf('ApkInstallGate.verify(');
  assert.ok(gateAt > 0, 'installApk مابتنادي البوابة');
  const insertAt = body.indexOf('getContentResolver().insert(');
  assert.ok(insertAt > 0, 'مسار الحفظ مش موجود');
  assert.ok(gateAt < insertAt, 'البوابة لازم تكون قبل أي كتابة أو تسطيب');
  assert.ok(body.includes('if (!v.ok)'), 'البوابة مش بتمنع');
  assert.ok(body.includes('v.reason()'), 'السبب مش بيتقال لفتحي');
});

test('the gate reads the signature, the version and the page, not the page\'s word', () => {
  assert.ok(gate.includes('getPackageArchiveInfo'), 'مفيش قراءة للحزمة من الملف');
  assert.ok(gate.includes('getPackageInfo(ctx.getPackageName()'), 'مفيش قراءة للنسخة الشغالة');
  assert.ok(gate.includes('signers(theirs)') && gate.includes('signers(mine)'), 'التوقيع مش بيتقارن');
  assert.ok(gate.includes('ApkGate.pageOf(apk)'), 'صفحة الملف مش بتتقرا');
  assert.ok(gate.includes('ApkGate.check('), 'القرار مش من ApkGate');
  assert.ok(!gate.includes('@JavascriptInterface'), 'البوابة بتعتمد على الصفحة');
});

test('the update service uses the same signer reading, not a second copy', () => {
  assert.ok(service.includes('ApkInstallGate.signers('), 'الخدمة لسه بتقرا التوقيع بطريقتها');
  const own = service.slice(service.indexOf('private static java.util.List<String> signers('));
  assert.ok(own.length === 0 || own.indexOf('MessageDigest') > 0, 'نسخة تانية من قراءة التوقيع');
});

test('an unreadable file is a refusal, not a pass', () => {
  assert.ok(gate.includes('ApkGate.reject('), 'مفيش رفض صريح للملفات اللي مش مقروءة');
  assert.ok(gate.includes('الملف مش APK سليم'), 'سبب الملف البايظ مش واضح');
});
