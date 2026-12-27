/* الحذف بيسأل الأول، ومابيسرقش اختيار المستخدم.
 *
 * ٢٨ ديسمبر (القايمة النهائية، عيب ١٣ و٥): دوسة واحدة على «احذف» كانت بتمسح ملف ٢+ جيجا
 * من غير تأكيد؛ والجسر بيحذف «المختار»، فالصفحة كانت بتعمل catalogSelect للموديل المطلوب
 * حذفه الأول — يعني حذف موديل جانبي بيسرق اختيار المستخدم.
 *
 * Run: node --test ai-agent/nova-cat-delete.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const PAGE = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const DATA = new URL('./nova-catalog-data.js', import.meta.url);
const MOD = new URL('./nova-catalog.js', import.meta.url);

function sliceFn(name) {
  const at = PAGE.indexOf('function ' + name + '(');
  assert.ok(at >= 0, 'no function ' + name);
  let i = PAGE.indexOf('{', at), depth = 0;
  for (; i < PAGE.length; i++) {
    if (PAGE[i] === '{') { depth++; } else if (PAGE[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return PAGE.slice(at, i);
}

/* العالم: كتالوج حقيقي، جسر مزيّف بيسجّل النداءات، وتأكيد بيتحكم فيه التست. */
function world(opts = {}) {
  const calls = [];
  const els = {};
  const el = (id) => (els[id] = els[id] || { id, innerHTML: '', textContent: '', style: {}, appendChild() {}, setAttribute() {}, querySelector: () => null });
  const store = { aiBrainTier: opts.sel || 'auto' };
  const ctx = {
    console: { log() {} }, JSON, String, Number, Math, RegExp, Object, Array, isFinite, parseFloat, Promise,
    document: { getElementById: (id) => el(id), createElement: () => el('t' + Math.random()), querySelectorAll: () => [] },
    nvSay() {}, brainRefresh() {}, setTimeout() {}, clearTimeout() {},
    localStorage: { getItem: (k) => (k in store ? store[k] : null), setItem: (k, v) => { store[k] = String(v); }, removeItem: (k) => { delete store[k]; } },
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  ctx.__catMsgStore = {};
  ctx.NovaBrain = { statusJson: () => JSON.stringify({ state: 'READY', tiers: [] }), download() {} };
  ctx.Android = {
    catalogCheck: (js) => { calls.push(['check', js]); return JSON.stringify({ ok: true, installed: true, chosen: false, bytesOnDisk: 1 }); },
    catalogRam: () => JSON.stringify({ ok: false }),
    catalogSelect: (js) => { calls.push(['select', JSON.parse(js).id]); return JSON.stringify({ ok: true }); },
    catalogDelete: () => { calls.push(['delete']); return JSON.stringify({ ok: true, next: 'متوسط' }); },
  };
  vm.createContext(ctx);
  vm.runInContext(readFileSync(DATA, 'utf8'), ctx);
  vm.runInContext(readFileSync(MOD, 'utf8'), ctx);
  const nvA = PAGE.indexOf('function nvB(');
  const nvEnd = PAGE.indexOf('function brB(');
  vm.runInContext(PAGE.slice(nvA, nvEnd), ctx);
  vm.runInContext(sliceFn('brainB'), ctx);
  const cA = PAGE.indexOf('function nvCatCacheReset(');
  const cB = PAGE.indexOf('/* تقدير الرام للموديل المنزّل');
  vm.runInContext(PAGE.slice(cA, cB), ctx);
  const hA = PAGE.indexOf('function nvBrainSel(');
  const hB = PAGE.indexOf('/* ترتيب الصفوف:');
  vm.runInContext(PAGE.slice(hA, hB), ctx);
  const a = PAGE.indexOf('/* ===== كتالوج الموديلات: القياس والتوصية =====');
  const b = PAGE.indexOf('/* ===== نهاية كتالوج الموديلات ===== */');
  vm.runInContext(PAGE.slice(a, b), ctx);
  vm.runInContext(sliceFn('catDelete'), ctx);
  vm.runInContext(sliceFn('catDeleteNow'), ctx);
  ctx.confirmCard = (title, body) => { calls.push(['confirm', title, body]); return Promise.resolve(opts.agree !== false); };
  return { ctx, calls, store };
}

test('الحذف بيسأل الأول، والرفض مابيمسحش', async () => {
  const w = world({ agree: false });
  w.ctx.catDelete('gemma-3-270m');
  await new Promise((r) => setTimeout(r, 0));
  assert.ok(w.calls.some((c) => c[0] === 'confirm'), 'مفيش تأكيد قبل الحذف');
  assert.equal(w.calls.filter((c) => c[0] === 'delete').length, 0, 'الحذف اتنفّذ مع إن المستخدم رفض');
});

test('الموافقة بتنفّذ الحذف', async () => {
  const w = world({ agree: true });
  w.ctx.catDelete('gemma-3-270m');
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(w.calls.filter((c) => c[0] === 'delete').length, 1, 'الحذف مانفّذش بعد الموافقة');
});

test('حذف موديل جانبي مايسرقش اختيار المستخدم', async () => {
  const chosen = 'cat:qwen3-5-0-8b';
  const w = world({ agree: true, sel: chosen });
  w.ctx.catDelete('gemma-3-270m');
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(w.store.aiBrainTier, chosen, 'اختيار المستخدم اتغيّر بحذف موديل تاني');
  const selects = w.calls.filter((c) => c[0] === 'select').map((c) => c[1]);
  assert.equal(selects[selects.length - 1], 'qwen3-5-0-8b', 'الاختيار مارجعش للجسر بعد الحذف');
});
