/* الرسمة مابتسألش الجسر ٥٦ مرة.
 *
 * ٢٨ ديسمبر (الأب، بعد فحص سلمى): الرسمة الكاملة كانت ١٥١ نداء catalogCheck متزامن —
 * ٥٦ من brainAllRender و٩٥ من catRefresh (catRowHtml + catBtns) — و٥١ ألف حرف JSON
 * بتعبر الجسر في الرسمة الواحدة. وأثناء التنزيل catPoll كان بيعيد الرسمة كل ثانية،
 * يعني ٥٦ نداء في الثانية.
 *
 * القاعدة اللي الملف ده بيقيسها بعدّاد حقيقي على الجسر:
 *   الرسمة الأولى = نداء واحد لكل صف قابل للتنزيل.
 *   أي رسمة بعدها = صفر.
 *   أثناء التنزيل = صفر (سطر التقدم بس).
 *
 * Run: node --test ai-agent/nova-cat-calls.test.mjs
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

function world(status) {
  const els = {};
  const el = (id) => {
    if (!els[id]) { els[id] = { id, innerHTML: '', textContent: '', style: {}, disabled: false, appendChild() {}, setAttribute() {}, onclick: null }; }
    return els[id];
  };
  const calls = [];
  const ctx = {
    console: { log() {} }, JSON, String, Number, Math, RegExp, Object, Array, isFinite, parseFloat,
    document: { getElementById: (id) => el(id), createElement: () => el('tmp' + Math.random()), querySelectorAll: () => [] },
    nvSay() {}, brainRefresh() {}, setTimeout() {}, clearTimeout() {},
    localStorage: { _v: {}, getItem(k) { return this._v[k] === undefined ? null : this._v[k]; }, setItem(k, v) { this._v[k] = String(v); }, removeItem(k) { delete this._v[k]; } },
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  ctx.NovaBrain = {
    statusJson: () => JSON.stringify(status || { state: 'READY', percent: 0, tiers: [] }),
    download: () => calls.push(['download']),
  };
  ctx.Android = {
    catalogCheck: (js) => { calls.push(['check', js]); return JSON.stringify({ ok: true, installed: false, chosen: false, bytesOnDisk: 0 }); },
    catalogRam: () => JSON.stringify({ ok: false, why: 'الملف مش على الجهاز كامل' }),
    catalogSelect: () => JSON.stringify({ ok: true }),
    catalogDelete: () => JSON.stringify({ ok: true, next: 'خفيف' }),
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
  assert.ok(cA > 0 && cB > cA, 'مقطع الكاش مش موجود في الصفحة');
  vm.runInContext(PAGE.slice(cA, cB), ctx);
  const hA = PAGE.indexOf('function nvBrainSel(');
  const hB = PAGE.indexOf('/* ترتيب الصفوف:');
  vm.runInContext(PAGE.slice(hA, hB), ctx);
  const a = PAGE.indexOf('/* ===== كتالوج الموديلات: القياس والتوصية =====');
  const b = PAGE.indexOf('/* ===== نهاية كتالوج الموديلات ===== */');
  assert.ok(a > 0 && b > a, 'مقطع كتالوج الموديلات مش موجود');
  vm.runInContext(PAGE.slice(a, b), ctx);
  return { ctx, calls, els };
}

const checks = (calls) => calls.filter((c) => c[0] === 'check').length;

test('الرسمة الأولى: نداء واحد لكل صف قابل للتنزيل، مش ١٥١', () => {
  const w = world();
  w.ctx.brainAllRender('auto');
  const all = w.ctx.catB().rowsByStrength(w.ctx.catB().device({}));
  const want = all.filter((r) => {
    const m = w.ctx.catRaw(r.id);
    return w.ctx.catDesc(m) && !(m && m.download && m.download.mmproj);
  }).length;
  const first = checks(w.calls);
  assert.ok(first > 0, 'الرسمة ماسألتش الجسر أصلًا');
  assert.equal(first, want, 'عدد نداءات الحالة مش قد عدد الصفوف القابلة للتنزيل: ' + first + ' مقابل ' + want + ' من ' + all.length);
});

test('أي رسمة بعدها: صفر نداء على الجسر', () => {
  const w = world();
  w.ctx.brainAllRender('auto');
  const after = checks(w.calls);
  w.ctx.brainAllRender('auto');
  w.ctx.brainAllRender('auto');
  assert.equal(checks(w.calls), after, 'الرسمة التانية رجعت تسأل الجسر تاني');
});

test('أثناء التنزيل: صفر نداء، وسطر تقدم في الصف', () => {
  const w = world({ state: 'DOWNLOADING', percent: 42, tiers: [] });
  w.ctx.brainAllRender('auto');
  const before = checks(w.calls);
  w.ctx.nvCatPollProgress({ state: 'DOWNLOADING', percent: 42 });
  w.ctx.catPoll();
  assert.equal(checks(w.calls), before, 'الـpoll رجع يسأل الجسر عن الحالة');
});

test('الصف اللي مالوش ملف قابل للتنزيل مابيسألش الجسر', () => {
  const w = world();
  const vision = w.ctx.catB().rowsByStrength(w.ctx.catB().device({})).find((r) => {
    const m = w.ctx.catRaw(r.id);
    return m && m.download && m.download.mmproj;
  });
  assert.ok(vision, 'مفيش موديل صور في الكتالوج');
  const before = checks(w.calls);
  w.ctx.catRowHtml(vision);
  assert.equal(checks(w.calls), before, 'موديل الصور اتدفعله نداء حالة');
});
