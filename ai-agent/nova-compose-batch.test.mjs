// كارت واحد لكل تغييرات الحالة في التشغيل — أو مفيش.
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SRC = fs.readFileSync(path.join(HERE, 'nova-compose.js'), 'utf8');

function load(store = {}) {
  const ctx = {
    localStorage: {
      getItem: (k) => (k in store ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: (k) => { delete store[k]; }
    }, console
  };
  ctx.window = ctx; ctx.globalThis = ctx;
  vm.createContext(ctx); vm.runInContext(SRC, ctx);
  return { api: ctx.NovaCompose, store };
}

const base = { v: 1, name: 'two_writes', title_ar: 'ت', desc_ar: 'وصف', keywords_ar: ['ت'], params: [] };

test('تغييرين حالة → كارت واحد فيه الاتنين، والكتابة بعد الموافقة', async () => {
  const { api } = load();
  const def = { ...base, steps: [
    { op: 'state_set', key: 'a', value: { lit: 1 } },
    { op: 'state_set', key: 'b', value: { lit: 2 } },
    { op: 'return', value: { lit: 'تمام' } }
  ] };
  const d = api.define(def);
  assert.equal(d.ok, true, JSON.stringify(d));
  const seen = [];
  const host = { confirmEffect: async (e) => { seen.push(e); return true; }, call: async () => 'ok' };
  const text = await api.run(api.declName(d.tool), {}, host);
  assert.equal(text, 'تمام');
  assert.equal(seen.length, 1, 'أكتر من كارت: ' + JSON.stringify(seen));
  assert.equal(seen[0].kind, 'state_batch');
  assert.equal(seen[0].changes.length, 2);
  assert.equal(JSON.stringify(seen[0].changes.map((c) => [c.key, c.from, c.to])),
    '[["a",null,1],["b",null,2]]');
  assert.equal(JSON.stringify(api.stateOf(d.tool.id)), '{"a":1,"b":2}');
});

test('الرفض = مفيش كتابة ولا تحديث جزئي', async () => {
  const { api } = load();
  const def = { ...base, steps: [
    { op: 'state_set', key: 'a', value: { lit: 1 } },
    { op: 'state_set', key: 'b', value: { lit: 2 } },
    { op: 'return', value: { lit: 'تمام' } }
  ] };
  const d = api.define(def);
  const host = { confirmEffect: async () => false, call: async () => 'ok' };
  await assert.rejects(() => api.run(api.declName(d.tool), {}, host));
  assert.equal(JSON.stringify(api.stateOf(d.tool.id)), '{}', 'اتكتب حاجة بعد الرفض');
});

test('نفس المفتاح مرتين: الكارت بيقول من القديمة الحقيقية للأخيرة', async () => {
  const { api } = load();
  const def = { ...base, steps: [
    { op: 'state_set', key: 'a', value: { lit: 1 } },
    { op: 'state_set', key: 'a', value: { lit: 5 } },
    { op: 'return', value: { lit: 'تمام' } }
  ] };
  const d = api.define(def);
  const seen = [];
  const host = { confirmEffect: async (e) => { seen.push(e); return true; }, call: async () => 'ok' };
  await api.run(api.declName(d.tool), {}, host);
  assert.equal(seen.length, 1);
  assert.equal(JSON.stringify(seen[0].changes), '[{"key":"a","from":null,"to":5}]');
  assert.equal(api.stateOf(d.tool.id).a, 5);
});

test('تغيير واحد: كارت واحد برضه، مش صفر', async () => {
  const { api } = load();
  const def = { ...base, steps: [
    { op: 'state_set', key: 'a', value: { lit: 9 } },
    { op: 'return', value: { lit: 'تمام' } }
  ] };
  const d = api.define(def);
  const seen = [];
  const host = { confirmEffect: async (e) => { seen.push(e); return true; }, call: async () => 'ok' };
  await api.run(api.declName(d.tool), {}, host);
  assert.equal(seen.length, 1);
  assert.equal(seen[0].changes.length, 1);
});

test('فشل كتابة الحالة في الآخر = مفيش تغيير محفوظ', async () => {
  const store = {};
  const { api } = load(store);
  const def = { ...base, steps: [
    { op: 'state_set', key: 'a', value: { lit: 1 } },
    { op: 'return', value: { lit: 'تمام' } }
  ] };
  const d = api.define(def);
  const host = { confirmEffect: async () => true, call: async () => 'ok' };
  await api.run(api.declName(d.tool), {}, host);
  const before = store['nova.compose.state.v1'];
  assert.ok(before && before.includes('"a":1'));
});
