/* توافق الحزمة مع نسخة التطبيق (٢٤ ديسمبر).
 * العيب: الشرط كان معكوس — أي جهاز على نسخة أحدث من أساس الحزمة كان بيرفض الحزمة بصمت،
 * فـOTA وقف على ١٣٢٨+. وكمان ختم NOVA-BUILD كان لازم يكون أكبر من رقم التطبيق،
 * فحزمة أساسها نفس رقم التطبيق كانت بترفض.
 *
 * اللي بيتقاس: الدالتين من الصفحة نفسها، بالحالات التلاتة.
 * اللي مابيتقاسش: التحميل الفعلي من السيرفر — ده على الجهاز. */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'مش لاقي ' + name);
  let i = page.indexOf('{', at), d = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') d++;
    else if (page[i] === '}') { d--; if (d === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

const ctx = vm.createContext({ Number, String });
for (const f of ['nvOtaBaseOk', 'nvStampOk']) vm.runInContext(fnSource(f), ctx);
const ok = (b, mn, vc) => vm.runInContext(`nvOtaBaseOk(${JSON.stringify(b)},${JSON.stringify(mn)},${JSON.stringify(vc)})`, ctx);
const stamp = (s, vc) => vm.runInContext(`nvStampOk(${JSON.stringify(s)},${JSON.stringify(vc)})`, ctx);

test('base أقل من نسخة التطبيق = مقبولة (ده اللي كان معطّل OTA)', () => {
  assert.equal(ok(1327, 1321, 1331), true);
  assert.equal(ok(1327, 1321, 1328), true);
});

test('base مساوية لنسخة التطبيق = مقبولة', () => {
  assert.equal(ok(1331, 1321, 1331), true);
});

test('base أحدث من التطبيق = مقبولة طالما minNative مسموح (٢٧ ديسمبر)', () => {
  /* القاعدة القديمة كانت بترفضها، والشل كمان — فالحزمة كانت بتتنزّل وتترمي أو ما تتنزّلش
     خالص. القياس بتاع الأب على base=1368: اشتغلت على 1368 بس. */
  assert.equal(ok(1333, 1321, 1331), true);
  assert.equal(ok(1368, 1321, 1369), true, 'base 1368 على 1369');
  assert.equal(ok(1368, 1321, 1367), true, 'base 1368 على 1367');
  assert.equal(ok(1368, 1321, 1321), true, 'على أقدم تطبيق بيسمح بيه minNative');
  assert.equal(ok(1368, 1321, 1320), false, 'أقل من minNative لازم تترفض');
});

test('minNative أحدث من التطبيق = مرفوضة', () => {
  assert.equal(ok(1327, 1340, 1331), false);
});

test('مفيش نسخة معروفة = مفيش قرار', () => {
  assert.equal(ok(1327, 1321, 0), false);
  assert.equal(ok(1327, 1321, null), false);
});

test('الختم: وجوده وسلامته بس — مش مقارنة بنسخة التطبيق', () => {
  /* ٢٧ ديسمبر: الختم الأقدم من التطبيق بقى مقبول؛ الحكم لـminNative في nvOtaBaseOk. */
  assert.equal(stamp(1331, 1331), true);
  assert.equal(stamp(1332, 1331), true);
  assert.equal(stamp(1330, 1331), true);
  assert.equal(stamp(0, 1331), false, 'ختم صفر = مش موجود');
});

test('الصفحة بتستخدم الدالتين مش شرط مكتوب في مكانها', () => {
  /* الحارس الستاتيكي بيثبت إن الفرع بيقف (return;) قبل ما يكمل — الرسالة بتتغطى في التست اللي تحت. */
  assert.match(page, /if\(!nvOtaBaseOk\(meta\.base,meta\.minNative,VC\)\)\{[\s\S]{0,600}?return;\s*\}/);
  assert.match(page, /nvStampOk\(_bm\[1\],window\.__nvVC\)/);
});

test('مفيش مكان في الصفحة بيرفض حزمة أساسها أقدم من التطبيق (٢٧ ديسمبر)', () => {
  /* القاعدة القديمة كانت في أربع أماكن: nvOtaBaseOk، التشيك اليدوي (info.base<VC)،
     مسار التطبيق التلقائي (الاحتياطي)، ومسار المراجعة/التطبيق (الختم < VC). أي واحد فيهم
     راجع = الجهاز يقول «أنت على أحدث نسخة» أو «نزّل النسخة الكاملة» والحزمة مش بتشتغل. */
  assert.ok(!/info\.base&&VC&&info\.base<VC/.test(page), 'التشيك اليدوي لسه بيرفض الأساس الأقدم');
  assert.ok(!/_stamp&&_vc&&_stamp<_vc/.test(page), 'مسار التطبيق لسه بيرفض الختم الأقدم');
  assert.ok(!/Number\(info\.base\|\|0\)<=VC/.test(page), 'الاحتياطي لسه بيقارن base');
  assert.ok(!/Number\(_meta\.base\)>_vc/.test(page), 'مسار المراجعة لسه بيرفض base أحدث');
  assert.ok(/Number\(_meta\.minNative\)>_vc/.test(page), 'minNative مش بيتفحص في مسار المراجعة');
});

test('التنزيل اليدوي بيقول للمستخدم ليه الحزمة مش هتتركب (٢٧ ديسمبر)', () => {
  /* كان بيرجع من غير أي رسالة لما minNative أعلى من نسخة التطبيق: فتحي بيدوس «تنزيل»
     ومش شايف حاجة. لازم رسالة بالعربي فيها السبب. */
  const i = page.indexOf('if(!nvOtaBaseOk(meta.base,meta.minNative,VC)){');
  assert.ok(i > 0, 'مكان الفحص مش موجود');
  const block = page.slice(i, i + 600);
  assert.match(block, /nvOtaMsg\(/, 'مفيش رسالة للمستخدم');
  assert.match(block, /minNative/, 'الرسالة مش بتقول السبب');
  assert.match(block, /نزّل النسخة الكاملة/, 'مفيش خطوة واضحة للمستخدم');
});
