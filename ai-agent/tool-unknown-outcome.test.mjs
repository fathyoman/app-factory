/* Test: G-02 — الأداة المش موجودة مش نجاح.
 * تقرير الموثوقية P1: «سلوك أداة مش موجودة في الصفحة غير متحقق». اللي اتأكد: `runToolInner` بيرجّع
 * نص «أداة غير معروفة: X» أو «متعرّفة بس مش متاحة (جسرها مش موجود)»، بس `nvToolOutcomeOf` كان
 * بيحسب أي نص = نجاح، فسجل مكتبة الأدوات يقول «نجحت» على أداة عمرها ما اشتغلت.
 * Run: node --test ai-agent/tool-unknown-outcome.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(name) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error(name + ' مش مقفولة');
}

const sb = { console, String, Object, Number };
vm.createContext(sb);
vm.runInContext(grab('nvToolOutcomeOf') + '\nglobalThis.__x={f:nvToolOutcomeOf};', sb);
const outcome = sb.__x.f;

test('أداة غير معروفة = فشل بكود not_found، مش نجاح', () => {
  const o = outcome('أداة غير معروفة: fly_to_moon');
  assert.equal(o.outcome, 'fail', 'الأداة المش موجودة اتسجلت نجاح');
  assert.equal(o.code, 'not_found');
});

test('أداة متعرّفة وجسرها مش موجود = فشل بكود missing_bridge', () => {
  const txt = 'الأداة «phone_control» متعرّفة بس مش متاحة في النسخة المثبتة دي (جسرها مش موجود). حدّث التطبيق، أو استخدم أداة تانية.';
  const o = outcome(txt);
  assert.equal(o.outcome, 'fail', 'الأداة الناقصة جسرها اتسجلت نجاح');
  assert.equal(o.code, 'missing_bridge');
});

const pair = (o) => o.outcome + '/' + o.code;

test('النتيجة الحقيقية لسه نجاح (مش بنقلب السلوك كله)', () => {
  assert.equal(pair(outcome('اتحفظت ملاحظة: كذا')), 'ok/', 'نتيجة عادية اتقلبت');
  assert.equal(pair(outcome('وقفت «أغنية».')), 'ok/', 'نتيجة عادية اتقلبت');
  /* جملة عادية فيها كلمة «أداة» مش fallback: ما تتقلبش فشل. */
  assert.equal(pair(outcome('مفيش أداة لكده بصراحة، بس أقدر أعمله بخطوات.')), 'ok/', 'جملة عادية اتقلبت فشل');
});

test('الفشل الصريح وundefined زي ما كانوا', () => {
  assert.equal(pair(outcome({ ok: false, code: 'alarm_not_armed' })), 'fail/alarm_not_armed');
  assert.equal(pair(outcome(undefined)), 'fail/not_found');
  assert.equal(pair(outcome({ ok: true })), 'ok/');
});
