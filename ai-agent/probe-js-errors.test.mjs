/* Test: حزمة فيها خطأ JavaScript غير معروف بتترفض، والخطأ المعروف بيعدّي بتحذير.
 * ٢٦ ديسمبر (بوابة v155): كل أخطاء التشغيل في الإطار المعزول كانت تحذير، فحزمة فيها throw في
 * أول سكربت كانت بتتطبق. الاستثناء: StorageManager.persist بيطلع في كل حزمة سليمة.
 * Run: node --test ai-agent/probe-js-errors.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function grab(name) {
  const i = html.indexOf('function ' + name + '(');
  assert.ok(i > 0, 'مش موجود: ' + name);
  let j = html.indexOf('{', i);
  let depth = 0;
  for (; j < html.length; j++) {
    if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return html.slice(i, j);
}

async function check(errors) {
  const ctx = {
    console: { log() {} }, Math, Number, String, JSON, Object, Date, Promise,
    nvLog: () => {},
    /* الحزمة سليمة ساكنًا، والتشغيل بيرجّع الأخطاء اللي بنختبرها. */
    nvFullStatic: () => ({ bad: [], warn: [], counts: {}, gone: { screens: [], buttons: [] } }),
    nvFullPlan: () => ({}),
    nvFullProbe: async () => ({ ran: true, ok: true, bad: [], errors: errors.slice(), screens: [] }),
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  const a = html.indexOf('var NV_PROBE_ERR_OK=');
  const b = html.indexOf('];', a) + 2;
  assert.ok(a > 0 && b > a, 'قايمة الاستثناء مش موجودة');
  vm.runInContext(
    html.slice(a, b) + '\n'
    + grab('nvProbeErrKnown') + '\n' + grab('nvFullCheck').replace(/^function /, 'async function ')
    + '\n;globalThis.__c=nvFullCheck;', ctx);
  return ctx.__c('<html>' + 'x'.repeat(60000) + '</html>', '');
}

test('خطأ JS غير معروف = رفض', async () => {
  const rep = await check(['ReferenceError: boom is not defined']);
  assert.equal(rep.ok, false, 'الحزمة عدّت وفيها throw');
  assert.ok(rep.bad.some((b) => /خطأ JavaScript في الحزمة/.test(b)), 'السبب مش مكتوب: ' + JSON.stringify(rep.bad));
});

test('StorageManager.persist معروف ومش بيرفض', async () => {
  const rep = await check(['NotSupportedError: StorageManager.persist is not supported']);
  assert.equal(rep.ok, true, 'خطأ معروف رفض الحزمة: ' + JSON.stringify(rep.bad));
  assert.ok(rep.warn.some((w) => /معروف/.test(w)), 'المعروف مش متسجل كتحذير');
});

test('حزمة سليمة من غير أخطاء بتعدّي', async () => {
  const rep = await check([]);
  assert.equal(rep.ok, true);
  assert.equal(rep.bad.length, 0);
});

test('قايمة الاستثناء مش واسعة: أي خطأ تاني بيرفض', async () => {
  for (const e of ['TypeError: x is not a function', 'SyntaxError: Unexpected token', 'Uncaught Error: fail']) {
    const rep = await check([e]);
    assert.equal(rep.ok, false, 'خطأ عدّى: ' + e);
  }
});
