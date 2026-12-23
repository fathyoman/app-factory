// مسودة وصفات الإصلاح: الكشف والاقتراح مابيعملوش حاجة، والتطبيق بيحتاج تأكيد في نفس النداء.
// Run: node --test ai-agent/nova-repair.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SRC = fs.readFileSync(path.join(HERE, 'nova-repair.js'), 'utf8');

function load() {
  const ctx = { console };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(SRC, ctx);
  return ctx.NovaRepair;
}

function spyHost(failOn = null) {
  const calls = [];
  return {
    calls,
    do: async (op, args) => {
      calls.push({ op, args });
      if (failOn === op) throw new Error('عطل مقصود');
      return 'ok:' + op;
    }
  };
}

test('الكشف بيلاقي التنزيل اللي وقف في النص بس، مش التالف', () => {
  const api = load();
  const f = api.detect([
    { kind: 'download', state: 'stopped', got: 40, want: 100 },
    { kind: 'download', state: 'stopped', got: 0, want: 100 },
    { kind: 'pack', state: 'bad_hash', id: 'sample_pack' }
  ]);
  assert.equal(JSON.stringify(f.map((x) => x.code)), '["download_partial","pack_bad_hash"]');
});

test('الكشف مابيغيّرش المدخلات', () => {
  const api = load();
  const input = [{ kind: 'pack', state: 'bad_hash', id: 'p' }];
  const copy = JSON.stringify(input);
  api.detect(input);
  assert.equal(JSON.stringify(input), copy);
});

test('الاقتراح مابينفذش حاجة ولا بيلمس الـhost', () => {
  const api = load();
  const host = spyHost();
  const p = api.propose({ code: 'pack_bad_hash', evidence: { id: 'p' } });
  assert.equal(p.ok, true);
  assert.equal(host.calls.length, 0);
  assert.equal(p.recipe.steps.length, 2);
});

test('التطبيق من غير تأكيد بيرفض ويسيب الأدوات ما اتلمستش', async () => {
  const api = load();
  const host = spyHost();
  const p = api.propose({ code: 'download_partial', evidence: { got: 40 } });
  const r = await api.apply(p.recipe, host, {});
  assert.equal(r.ok, false);
  assert.equal(host.calls.length, 0, 'خطوة اتنفذت من غير تأكيد');
  assert.equal(JSON.stringify(r.done), '[]');
});

test('التأكيد لازم يكون true صريح، مش أي حاجة truthy', async () => {
  const api = load();
  const host = spyHost();
  const p = api.propose({ code: 'download_partial', evidence: { got: 40 } });
  for (const confirm of ['yes', 1, {}, 'true']) {
    const r = await api.apply(p.recipe, host, { confirm });
    assert.equal(r.ok, false, 'تأكيد مش صريح عدّى: ' + JSON.stringify(confirm));
  }
  assert.equal(host.calls.length, 0);
});

test('التطبيق بتأكيد بينفذ الخطوات بالترتيب', async () => {
  const api = load();
  const host = spyHost();
  const p = api.propose({ code: 'pack_bad_hash', evidence: { id: 'p' } });
  const r = await api.apply(p.recipe, host, { confirm: true });
  assert.equal(r.ok, true);
  assert.equal(JSON.stringify(host.calls.map((c) => c.op)), '["clear_cache","retry_download"]');
  assert.equal(r.done.length, 2);
});

test('فشل خطوة بيوقف الباقي وبيقول اللي اتنفذ', async () => {
  const api = load();
  const host = spyHost('clear_cache');
  const p = api.propose({ code: 'pack_bad_hash', evidence: { id: 'p' } });
  const r = await api.apply(p.recipe, host, { confirm: true });
  assert.equal(r.ok, false);
  assert.equal(host.calls.length, 1, 'كمّل بعد فشل');
  assert.equal(r.done.length, 1);
  assert.equal(r.done[0].ok, false);
  assert.ok(r.why.includes('clear_cache'));
});

test('وصفة فيها عملية غريبة بترفض كوحدة قبل أي خطوة', async () => {
  const api = load();
  const host = spyHost();
  const r = await api.apply({ code: 'x', steps: [
    { op: 'retry_download', args: {} },
    { op: 'rm_rf', args: { path: '/' } }
  ] }, host, { confirm: true });
  assert.equal(r.ok, false);
  assert.equal(host.calls.length, 0, 'خطوة اتنفذت قبل رفض الوصفة');
  assert.ok(r.why.includes('rm_rf'));
});

test('وصفة طويلة أو فاضية بترفض', async () => {
  const api = load();
  const host = spyHost();
  assert.equal((await api.apply({ steps: [] }, host, { confirm: true })).ok, false);
  const many = { steps: Array.from({ length: api.MAX_STEPS + 1 }, () => ({ op: 'ask_owner', args: {} })) };
  assert.equal((await api.apply(many, host, { confirm: true })).ok, false);
  assert.equal(host.calls.length, 0);
});

test('من غير أدوات متاحة مفيش تنفيذ حتى لو فيه تأكيد', async () => {
  const api = load();
  const p = api.propose({ code: 'download_partial', evidence: { got: 1 } });
  const r = await api.apply(p.recipe, null, { confirm: true });
  assert.equal(r.ok, false);
  assert.ok(r.why.includes('مفيش أدوات'));
});

test('run من غير تأكيد بيقترح بس، ومابيلمسش الأدوات', async () => {
  const api = load();
  const host = spyHost();
  const out = await api.run([{ kind: 'pack', state: 'bad_hash', id: 'p' }], host, {});
  assert.equal(out.findings, 1);
  assert.equal(out.reports[0].proposed.steps.length, 2);
  assert.equal(out.reports[0].applied, null);
  assert.equal(host.calls.length, 0);
});

test('مشكلة مالهاش وصفة بتترجع كده من غير تنفيذ', () => {
  const api = load();
  const p = api.propose({ code: 'something_else' });
  assert.equal(p.ok, false);
  assert.ok(p.why.length > 0);
});
