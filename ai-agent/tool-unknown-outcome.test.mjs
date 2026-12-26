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
/* جدول تصنيف نصوص الأدوات (NV_TOOL_FAIL) لازم يتحمّل مع الدالة، وإلا الدالة بتقع. */
const _ti = page.indexOf('var NV_TOOL_FAIL=');
assert.ok(_ti > 0, 'جدول تصنيف نصوص الأدوات مش موجود');
vm.runInContext(page.slice(_ti, page.indexOf('];', _ti) + 2) + '\n' + grab('nvToolOutcomeOf') + '\nglobalThis.__x={f:nvToolOutcomeOf};', sb);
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

test('«خطأ: …» (جسر موجود ورمى) مش نجاح — ٢٧ ديسمبر', () => {
  /* كانت بتتصنّف نجاح لأن مفيش بادئة مطابقة، فالسجل يقول «نجحت» على أداة وقعت (نفس عائلة G-02). */
  const o = outcome('خطأ: no such method');
  assert.equal(o.outcome, 'fail');
  assert.equal(o.code, 'tool_error');
});

test('كل نداء جسر جوه دالة الأدوات محمي بفحص وجود (حزمة أحدث على APK أقدم)', () => {
  /* ٢٧ ديسمبر: قاعدة الـOTA بقت تقبل حزمة أساسها 1370 على تطبيق 1321. السؤال: لو الحزمة
     طلبت أداة جسرها مش في الـAPK القديم، بتفشل بأمان (missing_bridge) ولا بتكسر الصفحة؟
     الإجابة بتتقاس هنا: كل نداء Android.X لازم يكون جوه فرع بيتأكد من وجود X الأول. */
  const start = page.indexOf('async function runToolInner(');
  assert.ok(start > 0, 'دالة الأدوات مش موجودة');
  const end = page.indexOf('\nasync function ', start + 10);
  const fn = page.slice(start, end > 0 ? end : page.length);
  const calls = new Set([...fn.matchAll(/Android\.([A-Za-z0-9_]+)\s*\(/g)].map((m) => m[1]));
  assert.ok(calls.size > 0, 'مفيش نداءات جسر خالص');
  const unguarded = [...calls].filter((m) => {
    const guard = new RegExp('(?:&&\\s*(?:window\\.)?Android\\.' + m + '\\b|!\\s*(?:window\\.)?Android\\.' + m + '\\b|Android\\s*&&\\s*Android\\.' + m + '\\b)');
    return !guard.test(fn);
  });
  assert.deepEqual(unguarded, [], 'نداءات جسر من غير فحص وجود: ' + unguarded.join(', '));
});
