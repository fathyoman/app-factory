// بوابة الـAPK: مفيش تسطيب قبل فحص، والفحص اللي مش قادر يتأكد بيرفض.
//
// البند: «بوابة فحص الـAPK قبل التسطيب» — التطبيق بيقرا الملف (توقيع/نسخة/الصفحة اللي جواه)،
// والصفحة بتقارن الصفحة الجديدة باللي شغالة، وكارت تلات أزرار: أطبّق / مش دلوقتي / تقرير كامل.
//
// التشغيل: node --test ai-agent/apk-gate.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grabAsync(name) {
  const start = page.indexOf('async function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error(name + ' مش مقفولة');
}

const install = grabAsync('nvUpInstall');
const gate = grabAsync('nvApkGate');

/* ٢٥ ديسمبر: المسار اتغير بالقصد. الصفحة مابقاش لها أي دور في تنزيل الـAPK ولا في تسطيبه:
   التنزيل والفحص والتسطيب في ApkUpdateService، لأن fetch من file:// على رابط ريل بيمر بـ302
   لـrelease-assets.githubusercontent.com ويرجع TypeError («Failed to fetch») قبل أي بايت.
   التستات اللي تحت بتحرس الترتيب الجديد، وبتحرس إن المسار القديم مايرجعش. */
test('the page hands the download to the native layer and never installs what it fetched', () => {
  assert.ok(install.includes('updateApkNative'), 'الصفحة مابتنادي المسار الأصلي');
  assert.ok(!install.includes('Android.installApk('), 'الصفحة لسه بتسطّب بايتات حمّلتها بنفسها');
  assert.ok(!/fetch\s*\(\s*f\.apk/.test(install), 'الصفحة لسه بتنزّل الـAPK بـfetch');
});

test('the gate itself refuses when the bridge is missing or the file is unreadable', () => {
  assert.ok(gate.includes('جسر الفحص مش موجود'), 'غياب الجسر مش رفض');
  assert.ok(gate.includes('st.error'), 'خطأ قراية الملف مش رفض');
  assert.ok(gate.includes('مفيش صفحة جوه الملف'), 'ملف من غير صفحة بيعدّي');
  assert.ok(gate.includes('التوقيع مختلف'), 'اختلاف التوقيع مش رفض');
  assert.ok(gate.includes('مش أحدث'), 'نسخة أقدم/مساوية بتعدّي');
  assert.ok(gate.includes('nvBundleCheck('), 'مفيش فحص ميكانيكي للصفحة');
});

test('the confirmation card keeps its three buttons', () => {
  const card = page.slice(page.indexOf('function nvApkCard('), page.indexOf('async function nvApkGate('));
  for (const b of ['أطبّق', 'مش دلوقتي', 'تقرير كامل']) {
    assert.ok(card.includes(b), 'الزرار مش موجود: ' + b);
  }
  /* والمربع اللي بيثبت من غير تأكيد مايتناداش من مسار التحديث. */
  assert.ok(!install.includes('nvApkCard('), 'مسار التحديث لسه بيفتح كارت الصفحة');
});

test('the report goes to Telegram, and falls back to a copy box', () => {
  const rep = page.slice(page.indexOf('function nvApkReport('), page.indexOf('async function nvApkGate('));
  assert.ok(rep.includes('NovaTg.send'), 'التقرير مش بيتبعت لتليجرام');
  assert.ok(rep.includes('انسخ التقرير'), 'مفيش بديل لما الإرسال يفشل');
});

test('the native service verifies the downloaded file before it opens the installer', () => {
  const src = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/ApkUpdateService.java', import.meta.url), 'utf8');
  const shaAt = src.indexOf('sha256Of(zip)');
  const gateAt = src.indexOf('gate = gateVerdict(');
  const installAt = src.indexOf('application/vnd.android.package-archive');
  assert.ok(shaAt > 0, 'مفيش فحص بصمة على الملف اللي نزل');
  assert.ok(gateAt > shaAt, 'البوابة مش بعد فحص البصمة');
  assert.ok(installAt > gateAt, 'التسطيب مش بعد البوابة');
  assert.ok(src.indexOf('Intent.ACTION_VIEW') > gateAt, 'الانتنت مش بعد البوابة');
  assert.ok(src.includes('مش هثبته'), 'البصمة الغلط مابتوقفش التسطيب');
  assert.ok(src.includes('getPackageArchiveInfo'), 'مفيش فحص للنسخة/الحزمة');
});

test('any failure leaves the app as it is, never a silent install', () => {
  assert.ok(!/catch[\s\S]{0,200}installApk\(/.test(install), 'مسار استثناء بيوصل للتسطيب');
  /* والاحتياطي بيفتح التنزيل في المتصفح من التطبيق، مش بيقول للمستخدم يعمله. */
  assert.ok(install.includes('openInBrowser'), 'مفيش مسار احتياطي من التطبيق نفسه');
  assert.ok(!install.includes('افتح التحميل'), 'لسه بتقول للمستخدم يعمل حاجة التطبيق يعملها');
});
