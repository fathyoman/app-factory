// Capability 1 — أدوات محلية بتعريف محدود. الملف اللي بيتحمّل (nova-compose.js) اتنسخ من
// ملف القدرات المعتمد، والتست ده بيقفل الحاجات اللي مينفعش تتكسر:
//   ١) مفيش كود حر: مفيش eval/new Function/شبكة جوه الموديول.
//   ٢) التعريف الغلط بيترفض قبل ما يتخزن، والرسالة عربية.
//   ٣) القدرات بتتستنتج من الخطوات مش من كلام الموديل.
//   ٤) مفيش تصدير اسمه declarations — عشان أي مسار سحابي مايلاقيش قايمة أدوات بالغلط.
//
// Run: node --test ai-agent/nova-compose.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const SRC = fs.readFileSync(path.join(ROOT, 'ai-agent/nova-compose.js'), 'utf8');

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

const good = {
  v: 1, name: 'wird_chain',
  title_ar: 'سلسلة الورد',
  desc_ar: 'تحسب عدد الورد اليومي',
  keywords_ar: ['ورد'],
  params: [{ name: 'count', type: 'number' }],
  steps: [{ op: 'return', value: { op: '+', a: { var: 'count' }, b: { lit: 1 } } }]
};

test('الموديول بيتحمّل ومابيعملش كود حر ولا شبكة', () => {
  assert.ok(!/\beval\s*\(/.test(SRC), 'فيه eval');
  assert.ok(!/new\s+Function\s*\(/.test(SRC), 'فيه new Function');
  assert.ok(!/fetch\s*\(|XMLHttpRequest/.test(SRC), 'فيه شبكة');
});

test('مفيش تصدير declarations — المحلي بس', () => {
  const { api } = load();
  assert.equal(typeof api.localDeclarations, 'function');
  assert.equal(api.declarations, undefined, 'فيه تصدير سحابي اسمه declarations');
});

test('التعريف السليم بيعدي', () => {
  const { api } = load();
  const r = api.validate(good);
  assert.equal(r.ok, true, JSON.stringify(r));
});

test('تعريف فيه خطوة مش مسموحة بيترفض', () => {
  const { api } = load();
  const bad = { ...good, name: 'x_tool', steps: [{ op: 'exec', code: 'alert(1)' }] };
  const r = api.validate(bad);
  assert.equal(r.ok, false);
  assert.ok(String(r.why || '').length > 0);
});

test('اسم مش سليم أو قصير بيترفض', () => {
  const { api } = load();
  assert.equal(api.validate({ ...good, name: 'A' }).ok, false);
  assert.equal(api.validate({ ...good, name: 'has space' }).ok, false);
});

test('القدرات بتتستنتج من الخطوات مش من إعلان الموديل', () => {
  const { api } = load();
  // كتابة حالة = أثر، حتى لو الموديل قال إن الأداة للقراءة بس
  const w = { ...good, name: 'writes_state', steps: [{ op: 'state_set', key: 'n', value: { lit: 1 } }, { op: 'return', value: { lit: 1 } }] };
  const r = api.validate(w);
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.equal(r.caps.stateWrite, true, 'الكتابة في الحالة مش مسجّلة كأثر');
  assert.equal(r.caps.side, false, 'الأداة دي مابتعملش أثر بره الحالة، فـside لازم تكون false');
});

test('حقول زيادة بتترفض (مفيش طريق لبره من غير ما يتقري)', () => {
  const { api } = load();
  const r = api.validate({ ...good, name: 'extra_key', cloud: 'https://example.com' });
  assert.equal(r.ok, false, 'مفتاح زيادة عدّى');
});

// ===== دفعة (ب): بصمة تعريف الأداة + مهلة التنفيذ =====
test('بصمة التعريف: بتتخزن، وترتيب المفاتيح مابيغيّرهاش', () => {
  const { api } = load();
  const r = api.define(good);
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.match(String(r.tool.fp), /^[0-9a-f]{8}$/, 'مفيش بصمة على التعريف المحفوظ');
  assert.equal(r.tool.fp, api.fingerprint(r.tool.def), 'البصمة مش محسوبة من التعريف المحفوظ');
  const reordered = { steps: good.steps, params: good.params, keywords_ar: good.keywords_ar,
    desc_ar: good.desc_ar, title_ar: good.title_ar, name: good.name, v: 1 };
  assert.equal(api.fingerprint(reordered), api.fingerprint(good), 'ترتيب المفاتيح غيّر البصمة');
});

test('تعريف اتعدّل في التخزين بعد الحفظ: مش بيتنفّذ ومش بيتجرّب', async () => {
  const { api, store } = load();
  assert.equal(api.define(good).ok, true);
  const host = { call: async () => 'تمام', confirmEffect: async () => true };
  const first = await api.run('comp_wird_chain', { count: 1 }, host);
  assert.equal(typeof first, 'string');
  const list = JSON.parse(store['nova.compose.tools.v1']);
  list[0].def.steps = [{ op: 'return', value: { lit: 'معدّل' } }];
  store['nova.compose.tools.v1'] = JSON.stringify(list);
  await assert.rejects(() => api.run('comp_wird_chain', { count: 1 }, host), /مش مطابق/,
    'أداة اتعدّلت في التخزين اشتغلت من غير ما حد يعرف');
  const t = await api.trial('comp_wird_chain', { count: 1 }, {});
  assert.equal(t.ok, false);
  assert.match(String(t.why), /مش مطابق/);
  // بصمة متمسوحة = مش متحقَّق منها، وده وقف برضه
  const list2 = JSON.parse(store['nova.compose.tools.v1']);
  delete list2[0].fp;
  store['nova.compose.tools.v1'] = JSON.stringify(list2);
  await assert.rejects(() => api.run('comp_wird_chain', { count: 1 }, host), /مش مطابق/,
    'أداة من غير بصمة اشتغلت');
});

test('مهلة التنفيذ: أداة عدّت المهلة بتوقف برسالة عربية', async () => {
  const { api } = load();
  const def = {
    v: 1, name: 'slow_chain', title_ar: 'بطيئة', desc_ar: 'بتستنى الرد',
    keywords_ar: ['بطيئة'], params: [],
    steps: [{ op: 'call', tool: 'now', args: {}, as: 'a' }, { op: 'call', tool: 'now', args: {}, as: 'b' }]
  };
  assert.equal(api.define(def).ok, true, JSON.stringify(api.validate(def)));
  const host = { call: () => new Promise((res) => { setTimeout(() => res(1), 40); }),
    confirmEffect: async () => true };
  await assert.rejects(() => api.run('comp_slow_chain', {}, host, { deadlineMs: 10 }), /وقت طويل/,
    'أداة عدّت المهلة وكمّلت');
  const ok = await api.run('comp_slow_chain', {}, host);
  assert.equal(typeof ok, 'string', 'نفس الأداة بمهلة عادية ما خلصتش');
});
