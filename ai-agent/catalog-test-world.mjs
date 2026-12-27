/* عالم الكتالوج للتستات: صفحة حقيقية + كتالوج حقيقي + جسر مزيّف بعدّاد.
 *
 * ٢٨ ديسمبر: تلات ملفات تست جديدة كانوا بيكرّروا نفس الهارنس (استيرادات + بناء الساندبوكس +
 * تقطيع الدوال)، وحاجز الدفع عدّها ٦٨ سطر مكرر وقفل main. الهارنس هنا مرة واحدة.
 */
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

export const PAGE = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const DATA = new URL('./nova-catalog-data.js', import.meta.url);
const MOD = new URL('./nova-catalog.js', import.meta.url);

/** الدالة كاملة من نص الصفحة، بموازنة الأقواس. */
export function fn(name) {
  const at = PAGE.indexOf('function ' + name + '(');
  assert.ok(at >= 0, 'no function ' + name);
  let i = PAGE.indexOf('{', at);
  let depth = 0;
  for (; i < PAGE.length; i++) {
    if (PAGE[i] === '{') { depth++; } else if (PAGE[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return PAGE.slice(at, i);
}

/** مقطع الكتالوج كامل من الصفحة، بعد الهيلبرز اللي بيحتاجها. */
function loadCatalog(ctx) {
  const nvA = PAGE.indexOf('function nvB(');
  const nvEnd = PAGE.indexOf('function brB(');
  vm.runInContext(PAGE.slice(nvA, nvEnd), ctx);
  vm.runInContext(fn('brainB'), ctx);
  const cA = PAGE.indexOf('function nvCatCacheReset(');
  const cB = PAGE.indexOf('/* تقدير الرام للموديل المنزّل');
  assert.ok(cA > 0 && cB > cA, 'مقطع الكاش مش موجود في الصفحة');
  vm.runInContext(PAGE.slice(cA, cB), ctx);
  const hA = PAGE.indexOf('function nvBrainSel(');
  const hB = PAGE.indexOf('/* ترتيب الصفوف:');
  vm.runInContext(PAGE.slice(hA, hB), ctx);
  const a = PAGE.indexOf('/* ===== كتالوج الموديلات: القياس والتوصية =====');
  const b = PAGE.indexOf('/* ===== نهاية كتالوج الموديلات ===== */');
  assert.ok(a > 0 && b > a, 'مقطع كتالوج الموديلات مش موجود');
  vm.runInContext(PAGE.slice(a, b), ctx);
}

/**
 * عالم كامل: عناصر DOM وهمية، تخزين حقيقي، وجسر بيسجّل كل نداء.
 * opts.status = الحالة اللي statusJson بيرجّعها. opts.sel = قيمة aiBrainTier الابتدائية.
 */
export function world(opts = {}) {
  const els = {};
  const el = (id) => (els[id] = els[id] || { id, innerHTML: '', textContent: '', style: {}, disabled: false, appendChild() {}, setAttribute() {}, querySelector: () => null, onclick: null });
  const calls = [];
  const store = opts.sel === undefined ? {} : { aiBrainTier: opts.sel };
  const ctx = {
    console: { log() {} }, JSON, String, Number, Math, RegExp, Object, Array, isFinite, parseFloat, Promise,
    document: { getElementById: (id) => el(id), createElement: () => el('t' + Math.random()), querySelectorAll: () => [] },
    nvSay() {}, brainRefresh() {}, setTimeout() {}, clearTimeout() {},
    localStorage: {
      getItem: (k) => (k in store ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: (k) => { delete store[k]; },
    },
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  ctx.__catMsgStore = {};
  ctx.NovaBrain = {
    statusJson: () => JSON.stringify(opts.status || { state: 'READY', percent: 0, tiers: [] }),
    download: () => calls.push(['download']),
  };
  ctx.Android = {
    catalogCheck: (js) => { calls.push(['check', js]); return JSON.stringify(opts.check || { ok: true, installed: false, chosen: false, bytesOnDisk: 0 }); },
    catalogRam: () => JSON.stringify({ ok: false, why: 'الملف مش على الجهاز كامل' }),
    catalogSelect: (js) => { calls.push(['select', JSON.parse(js).id]); return JSON.stringify({ ok: true }); },
    catalogDelete: () => { calls.push(['delete']); return JSON.stringify({ ok: true, next: 'متوسط' }); },
  };
  vm.createContext(ctx);
  vm.runInContext(readFileSync(DATA, 'utf8'), ctx);
  vm.runInContext(readFileSync(MOD, 'utf8'), ctx);
  loadCatalog(ctx);
  return { ctx, calls, store, els };
}
