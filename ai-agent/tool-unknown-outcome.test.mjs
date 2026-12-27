/* نتيجة الأداة من الغلاف: {ok, code, text} — الحكم من code، مش من نص.
 * ٢٧ ديسمبر: الاختبارات القديمة كانت بتغذي نصوص وبتتوقع كود — ده كان بيقيس الاستنتاج من النص،
 * وده اللي اتشال. دلوقتي النص لوحده = نجاح، والفشل لازم يتعلن بكود.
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
  let depth = 0, q = null;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    const c = page[i];
    if (q) { if (c === '\\') { i++; continue; } if (c === q) q = null; continue; }
    if (c === "'" || c === '"' || c === '`') { q = c; continue; }
    if (c === '{') depth++;
    else if (c === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error(name + ' مش مقفولة');
}
const sb = { console, String, Object, Number, Error };
vm.createContext(sb);
const _ci = page.indexOf('var NV_TOOL_CODES=');
const _ni = page.indexOf('function nvToolNorm(');
assert.ok(_ci > 0 && _ni > _ci, 'الغلاف مش موجود');
let _d = 0, _end = -1;
for (let k = page.indexOf('{', _ni); k < page.length; k++) {
  if (page[k] === '{') _d++;
  else if (page[k] === '}') { _d--; if (_d === 0) { _end = k + 1; break; } }
}
vm.runInContext([page.slice(_ci, _end), grab('nvToolOutcomeOf'),
  'globalThis.__x={f:nvToolOutcomeOf,fail:nvToolFail,ok:nvToolOk,deg:nvToolDegraded};'].join('\n'), sb);
const outcome = sb.__x.f, nvFail = sb.__x.fail, nvOk = sb.__x.ok, nvDeg = sb.__x.deg;
const pair = (o) => o.outcome + '/' + (o.code || '');

test('أداة غير معروفة = فشل بكود not_found', () => {
  assert.equal(pair(outcome(nvFail('not_found', 'أداة غير معروفة: fly_to_moon'))), 'fail/not_found');
});

test('أداة متعرّفة وجسرها مش موجود = missing_bridge', () => {
  assert.equal(pair(outcome(nvFail('missing_bridge', 'الفلاش مش متاح في النسخة دي.'))), 'fail/missing_bridge');
});

test('كل كود من المجموعة بيتحفظ زي ما هو', () => {
  for (const c of ['missing_bridge', 'no_bridge', 'tool_error', 'timeout', 'not_found', 'denied']) {
    assert.equal(pair(outcome(nvFail(c, 'نص'))), 'fail/' + c, 'الكود ' + c + ' ضاع');
  }
});

test('كود بره المجموعة يتحول tool_error', () => {
  assert.equal(pair(outcome(nvFail('alarm_not_armed', 'نص'))), 'fail/tool_error');
});

/* ٢٧ ديسمبر (بوابة): العقد اتغيّر. النص الخام بقى محايد بكود raw_text — لا نجاح ولا فشل —
   لأن «نص = نجاح» كانت هي اللي بتخلي «مفيش قراءة ملف» تتسجل نجاح. ومفيش أي استنتاج من النص. */
test('نص من غير إعلان = محايد بكود raw_text (مفيش تخمين)', () => {
  assert.equal(pair(outcome('اتحفظت ملاحظة: كذا')), 'aborted/raw_text');
  assert.equal(pair(outcome('الفلاش مش متاح في النسخة دي.')), 'aborted/raw_text', 'لسه بيستنتج من النص');
  assert.equal(pair(outcome('أداة غير معروفة: x')), 'aborted/raw_text', 'لسه بيستنتج من النص');
  assert.equal(pair(outcome('{"ok":false,"code":"tool_error"}')), 'aborted/raw_text', 'لسه بيفك JSON نص');
});

test('{ok:false} صريح = فشل بكوده، وundefined = not_found', () => {
  assert.equal(pair(outcome({ ok: false, code: 'timeout', why: 'مقدرتش' })), 'fail/timeout');
  assert.equal(pair(outcome({ ok: true })), 'ok/');
  assert.equal(pair(outcome(undefined)), 'fail/not_found');
});

test('degraded = نجاح جزئي مش فشل', () => {
  const o = outcome(nvDeg('بدوّر في المحادثة', 'الذاكرة مش شغالة'));
  assert.equal(o.outcome, 'ok');
  assert.equal(o.code, 'degraded');
});

test('جدولا البادئات مش موجودين في الصفحة', () => {
  assert.equal(page.indexOf('NV_TOOL_FAIL'), -1, 'NV_TOOL_FAIL لسه موجود');
  assert.equal(page.indexOf('NV_FAIL_TEXT'), -1, 'NV_FAIL_TEXT لسه موجود');
});
