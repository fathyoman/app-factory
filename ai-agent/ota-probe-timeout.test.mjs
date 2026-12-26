/* Test: الفحص اللي ما خلصش في الوقت مش «نسخة مكسورة».
 * ٢٦ ديسمبر (فتحي): التطبيق رفض كل حزمة برسالة «النسخة مرفوضة — النسخة دي فيها حاجة مكسورة:
 * الفحص ما خلصش في الوقت (15 ثانية)». السبب: pr.timeout كان بيتحسب في nvFullProbe ومايتنقلش
 * لنتيجة nvFullCheck، فالمستدعي ماكانش بيفرّق بين انتهاء الوقت والعيب الحقيقي.
 * Run: node --test ai-agent/ota-probe-timeout.test.mjs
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

const ctx = { console: { log() {} }, Math, Number, String, JSON, Object, Date };
ctx.window = ctx;
ctx.globalThis = ctx;
vm.createContext(ctx);
vm.runInContext(grab('nvFullGate') + '\n;globalThis.__g=nvFullGate;', ctx);
const gate = ctx.__g;

test('انتهاء الوقت ≠ مرفوض', () => {
  assert.equal(gate({ ok: false, bad: ['الفحص ما خلصش في الوقت (60 ثانية)'], timeout: true }), 'timeout');
  assert.equal(gate({ ok: false, bad: ['زرار ناقص'], timeout: false }), 'reject');
  assert.equal(gate({ ok: true, bad: [] }), 'apply');
  assert.equal(gate(null), 'unclear');
});

test('العلم timeout بيتنقل من الفحص لنتيجة nvFullCheck', () => {
  const body = grab('nvFullCheck');
  assert.ok(/rep\.timeout=true/.test(body), 'nvFullCheck مش بينقل timeout — ده كان العيب بالظبط');
});

test('ميزانية الفحص أكبر بكتير من ١٥ ثانية، وفيه إعادة بميزانية أكبر', () => {
  const m = /var NV_FULL=\{([^}]*)\}/.exec(html);
  assert.ok(m, 'NV_FULL مش موجود');
  const probe = Number((/probeMs:(\d+)/.exec(m[1]) || [])[1]);
  const retry = Number((/probeRetryMs:(\d+)/.exec(m[1]) || [])[1]);
  assert.ok(probe >= 60000, 'ميزانية الفحص لسه صغيرة: ' + probe);
  assert.ok(retry > probe, 'مفيش إعادة بميزانية أكبر: ' + retry);
  assert.ok(/nvFullProbe\(html,plan,\{probeMs:NV_FULL\.probeRetryMs\}\)/.test(html), 'مفيش إعادة بعد انتهاء الوقت');
});

test('كارت الرفض مش بيستخدم كلام «مكسورة» على انتهاء الوقت', () => {
  const at = html.indexOf("if(nvFullGate(_full)==='timeout')");
  assert.ok(at > 0, 'المستدعي مش بيستخدم nvFullGate');
  /* فرع انتهاء الوقت بس (لحد أول return;) — الفرع اللي بعده هو الرفض الحقيقي وله كلامه. */
  const seg = html.slice(at, html.indexOf('return;', at) + 7).replace(/\/\*[\s\S]*?\*\//g, '');
  assert.doesNotMatch(seg, /مكسورة/, 'الحالة لسه بتوصف الحزمة إنها مكسورة');
  assert.match(seg, /مش دليل على عيب/, 'مفيش تفريق واضح في الكلام');
});

test('حزمة على جهاز بطيء (فحص ٢٠ ثانية) ماتترفضش', () => {
  /* نفس القرار اللي الكود بياخده بعد الفحص: النتيجة جاية timeout ⇒ مش reject. */
  const rep = { ok: false, bad: ['الفحص ما خلصش في الوقت (60 ثانية)'], timeout: true };
  assert.notEqual(gate(rep), 'reject', 'حزمة اترفضت لأن الفحص بطيء');
});
