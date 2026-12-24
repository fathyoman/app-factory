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

test('base أحدث من التطبيق = مرفوضة (محتاجة تطبيق أحدث)', () => {
  assert.equal(ok(1333, 1321, 1331), false);
});

test('minNative أحدث من التطبيق = مرفوضة', () => {
  assert.equal(ok(1327, 1340, 1331), false);
});

test('مفيش نسخة معروفة = مفيش قرار', () => {
  assert.equal(ok(1327, 1321, 0), false);
  assert.equal(ok(1327, 1321, null), false);
});

test('الختم: المساوي مقبول، والأقدم مرفوض', () => {
  assert.equal(stamp(1331, 1331), true);
  assert.equal(stamp(1332, 1331), true);
  assert.equal(stamp(1330, 1331), false);
});

test('الصفحة بتستخدم الدالتين مش شرط مكتوب في مكانها', () => {
  assert.match(page, /if\(!nvOtaBaseOk\(meta\.base,meta\.minNative,VC\)\)\{return;\}/);
  assert.match(page, /nvStampOk\(_bm\[1\],window\.__nvVC\)/);
});
