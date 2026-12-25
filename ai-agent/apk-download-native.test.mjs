import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const SRC = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function installBody() {
  const start = SRC.indexOf('async function nvUpInstall(){');
  const end = SRC.indexOf('function nvUpOpen(){', start);
  assert.ok(start > 0 && end > start, 'nvUpInstall مش موجودة');
  return SRC.slice(start, end);
}

/* العيب (فتحي، ٢٥ ديسمبر، من 1340 لـ1345): «Failed to fetch» عند تنزيل الـAPK.
   السبب: الصفحة بتتحمّل من file:// وبتنادي fetch على رابط الريل، والـ302 بيروح لـ
   release-assets.githubusercontent.com اللي مابيرجّعش Access-Control-Allow-Origin للأصل ده.
   القاعدة اللي التست بيحرسها: الـAPK مايتنزّلش بـfetch خالص — التنزيل في الطبقة الأصلية. */
test('the APK is never downloaded with fetch inside the page', () => {
  const body = installBody();
  assert.equal(/fetch\s*\(\s*f\.apk/.test(body), false, 'الصفحة لسه بتنزّل الـAPK بـfetch');
  assert.equal(/arrayBuffer\s*\(/.test(body), false, 'الصفحة لسه بتقرا 64 ميجا في الذاكرة');
  assert.ok(/updateApkNative/.test(body), 'المسار الأصلي مش موجود');
});

test('the page does not tell the user to do the download himself', () => {
  const body = installBody();
  assert.equal(/افتح التحميل/.test(body), false, 'لسه بتقول للمستخدم يعمل حاجة التطبيق يعملها');
});

test('the fallback opens the download from the app, not from the user', () => {
  const body = installBody();
  assert.ok(/openInBrowser/.test(body), 'مفيش مسار احتياطي يفتح التنزيل من التطبيق');
});
