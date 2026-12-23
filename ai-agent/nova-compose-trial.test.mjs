// تجربة الأداة في الصندوق (dry run) قبل ما كارت التعريف يتعرض.
// الخمس تستات اللي اتواعد عليها:
//   ١) أداة بتحسب → التجربة ترجّع نفس الرقم الحقيقي.
//   ٢) أداة بتكتب حالة → التجربة ما بتغيّرش الحالة المحفوظة.
//   ٣) أداة بتنادي schedule_reminder → التجربة ما بتنفذش النداء الحقيقي.
//   ٤) expect مش متحقق → ok:false والسبب.
//   ٥) المسار القديم زي ما هو: run من غير dry بينفذ فعلًا.
// + بوابة الكارت في الصفحة بتجرب قبل ما تسأل، ومابتعرّضش الكارت لو فشلت.
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const SRC = fs.readFileSync(path.join(ROOT, 'ai-agent/nova-compose.js'), 'utf8');
const PAGE = fs.readFileSync(path.join(ROOT, 'ai-agent/index.html'), 'utf8');

function load(store = {}) {
  const ctx = {
    localStorage: {
      getItem: (k) => (k in store ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: (k) => { delete store[k]; }
    },
    console
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(SRC, ctx);
  return { api: ctx.NovaCompose, store };
}

const base = {
  v: 1, name: 'trial_tool', title_ar: 'أداة تجربة', desc_ar: 'للتجربة بس',
  keywords_ar: ['تجربة'], params: []
};

test('١) أداة حساب: التجربة ترجّع نفس الرقم الحقيقي', async () => {
  const { api } = load();
  const def = { ...base, name: 'calc_one', params: [{ name: 'n', type: 'number', default: 7 }],
    steps: [{ op: 'let', as: 'x', value: { op: '*', a: { var: 'n' }, b: { lit: 6 } } },
            { op: 'return', value: { tpl: 'الناتج {x}' } }] };
  const r = await api.trial(def, {});
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.equal(r.text, 'الناتج 42');
});

test('٢) أداة بتكتب حالة: التجربة ما بتغيّرش الحالة المحفوظة', async () => {
  const { api, store } = load();
  const def = { ...base, name: 'writes_it', steps: [
    { op: 'state_set', key: 'n', value: { lit: 5 } },
    { op: 'state_get', key: 'n', as: 'v' },
    { op: 'return', value: { tpl: 'n={v}' } }] };
  const d = api.define(def);
  assert.equal(d.ok, true, JSON.stringify(d));
  const before = JSON.stringify(store);
  const r = await api.trial(api.declName(d.tool), {});
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.equal(r.text, 'n=5', 'التجربة ما وصلتش للقيمة اللي كتبتها في الصندوق');
  assert.equal(JSON.stringify(store), before, 'التجربة غيّرت الحالة المحفوظة — ده أثر حقيقي');
  assert.equal(JSON.stringify(api.stateOf(d.tool.id)), '{}', 'الحالة المحفوظة اتكتبت من التجربة');
});

test('٣) أداة بتنادي schedule_reminder: التجربة ما بتنفذش النداء الحقيقي', async () => {
  const { api } = load();
  const def = { ...base, name: 'reminds', steps: [
    { op: 'call', tool: 'schedule_reminder', args: { title: { lit: 'تجربة' }, seconds: { lit: 60 } }, as: 'r' },
    { op: 'return', value: { tpl: 'رد: {r}' } }] };
  const calls = [];
  const host = { call: async (n, a) => { calls.push(n); return 'اتعمل تذكير حقيقي'; }, confirmEffect: async () => true };
  // التجربة نفسها: مفيش host خالص
  const t = await api.trial(def, {});
  assert.equal(t.ok, true, JSON.stringify(t));
  assert.equal(calls.length, 0, 'التجربة نادت على التنفيذ الحقيقي');
  assert.ok(t.simulated.some((s) => s.tool === 'schedule_reminder' && s.effect === 'write'),
    'التجربة ما سجلتش إن النداء ده اتحاكى في الصندوق');
  assert.ok(t.text.indexOf('تجربة') >= 0, 'الناتج مش مبين إنه تجربة: ' + t.text);
  // وrun بـdry كمان مابتنفذش
  const d = api.define(def);
  assert.equal(d.ok, true, JSON.stringify(d));
  const name = api.declName(d.tool);
  const text = await api.run(name, {}, host, { dry: true });
  assert.equal(calls.length, 0, 'run(dry) نادى التنفيذ الحقيقي');
  assert.ok(/\(تجربة\)$/.test(text), 'ناتج run(dry) مش متعلّم كتجربة: ' + text);
});

test('٤) expect مش متحقق: ok:false والسبب مذكور', async () => {
  const { api } = load();
  const def = { ...base, name: 'says_hi', steps: [{ op: 'return', value: { lit: 'أهلاً' } }] };
  const good = await api.trial(def, {}, { expect: 'أهلاً' });
  assert.equal(good.ok, true, JSON.stringify(good));
  const bad = await api.trial(def, {}, { expect: 'مع السلامة' });
  assert.equal(bad.ok, false, 'expect مش متحقق عدّى');
  assert.ok(bad.why.indexOf('مع السلامة') >= 0, 'السبب مش بيقول التوقع: ' + bad.why);
  assert.ok(bad.why.indexOf('أهلاً') >= 0, 'السبب مش بيقول الناتج الفعلي: ' + bad.why);
});

test('٥) المسار القديم زي ما هو: run من غير dry بينفذ فعلًا ويكتب الحالة', async () => {
  const { api } = load();
  const def = { ...base, name: 'real_run', steps: [
    { op: 'call', tool: 'schedule_reminder', args: { title: { lit: 'حقيقي' }, seconds: { lit: 60 } }, as: 'r' },
    { op: 'state_set', key: 'last', value: { lit: 'x' } },
    { op: 'return', value: { tpl: 'رد: {r}' } }] };
  const d = api.define(def);
  assert.equal(d.ok, true, JSON.stringify(d));
  const calls = [];
  const host = { call: async (n) => { calls.push(n); return 'اتعمل'; }, confirmEffect: async () => true };
  const name = api.declName(d.tool);
  const text = await api.run(name, {}, host);
  assert.equal(text, 'رد: اتعمل');
  assert.equal(JSON.stringify(calls), '["schedule_reminder"]', 'التنفيذ الحقيقي ما ناداش البدائية');
  assert.equal(api.stateOf(d.tool.id).last, 'x', 'التنفيذ الحقيقي ما كتبش الحالة');
});

test('بوابة الكارت: التجربة قبل السؤال، والفشل بيمنع عرض الكارت', () => {
  const iTrial = PAGE.indexOf('NovaCompose.trial(def,{}');
  const iCard = PAGE.indexOf("confirmCard('أداة جديدة من صنع نوفا'");
  assert.ok(iTrial > 0, 'مفيش تجربة في الصندوق في مسار define_tool');
  assert.ok(iCard > 0, 'مش لاقي كارت التعريف');
  assert.ok(iTrial < iCard, 'التجربة بعد الكارت — لازم تكون قبله');
  const between = PAGE.slice(iTrial, iCard);
  assert.ok(between.indexOf('if(!tr.ok)') >= 0, 'مفيش منع للكارت لما التجربة تفشل');
  assert.ok(between.indexOf('return ') >= 0, 'الفشل مش بيرجع للموديل بالسبب');
});
