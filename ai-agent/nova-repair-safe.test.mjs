// الحدود الدفاعية: الملف التالف يفضل في الحجر، حالة نصية مش إثبات، ومفيش تفعيل قبل التحقق.
// Run: node --test ai-agent/nova-repair-safe.test.mjs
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

const HEX_A = 'a'.repeat(64);
const HEX_B = 'b'.repeat(64);
const PATH = '/data/packs/sample.db';

function host(opts = {}) {
  const calls = [];
  return {
    calls,
    do: async (op, args) => {
      calls.push({ op, args });
      if (opts.failOn === op) throw new Error('عطل مقصود في ' + op);
      /* الـhost بيرد «complete» على أي حاجة — إثبات إن الحالة النصية مش بتتكسر عليها. */
      return 'complete';
    }
  };
}

function trusted(opts = {}) {
  const calls = [];
  return {
    calls,
    measure: async () => { calls.push('measure'); return { size: opts.size ?? 100, sha256: opts.sha256 ?? HEX_B }; },
    readFlag: async () => { calls.push('readFlag'); return opts.flag ?? 'auto'; },
    activate: async (a) => { calls.push('activate'); if (opts.activateThrows) throw new Error('رفض'); return true; }
  };
}

const packFinding = () => ({
  code: 'pack_bad_hash', title_ar: 'حزمة تالفة', why_ar: 'سبب', severity: 'high',
  evidence: { id: 'p', got_sha: HEX_A, want_sha: HEX_B, path: PATH, size: 100 }
});

const partialFinding = () => ({
  code: 'download_partial', title_ar: 'تنزيل ناقص', why_ar: 'سبب', severity: 'medium',
  evidence: { got: 40, want: 100, path: PATH, sha256: HEX_B }
});

test('بعد الرجوع: الملف اللي بصمته غلط بيفضل في الحجر ومفيش أي محاولة ترجيع', async () => {
  const api = load();
  const h = host();
  const t = trusted({ size: 100, sha256: HEX_A }); // القياس مش مطابق للتعريف
  const p = api.propose(packFinding());
  assert.equal(p.ok, true, JSON.stringify(p));
  const r = await api.apply(p.recipe, h, { confirm: true, trusted: t });

  assert.equal(r.ok, false);
  assert.equal(r.rolledBack, true);
  const ops = h.calls.map((c) => c.op);
  assert.equal(JSON.stringify(ops), '["quarantine","retry_download","discard_download"]');
  assert.equal(ops.some((o) => /unquarant|restore|rename_back|undo_quarantine/i.test(o)), false,
    'فيه عملية بترجّع الملف المزحوط');
  assert.equal(api.OPS.unquarantine, undefined, 'العملية نفسها موجودة في القايمة');
  const q = h.calls.find((c) => c.op === 'quarantine');
  assert.equal(q.args.id, 'p');
  assert.equal(q.args.path, undefined, 'الحجر ما بياخدش مسار تشغيل');
});

test('«complete» من الـhost مش إثبات: مفيش تفعيل من غير قياس مطابق', async () => {
  const api = load();
  const h = host();           // بيرد complete على كل حاجة
  const t = trusted({ size: 100, sha256: HEX_A }); // لكن القياس الحقيقي مش مطابق
  const p = api.propose(partialFinding());
  const r = await api.apply(p.recipe, h, { confirm: true, trusted: t });

  assert.equal(r.ok, false, 'الحالة النصية «complete» عدّت كنجاح');
  assert.equal(r.verified, false);
  assert.equal(r.activated, false);
  assert.equal(t.calls.includes('activate'), false, 'اتفعّل رغم إن القياس مش مطابق');
});

test('مفيش تفعيل قبل التحقق: لو القياس وقع، التفعيل ما بيتناداش', async () => {
  const api = load();
  const h = host();
  const calls = [];
  const t = {
    measure: async () => { calls.push('measure'); throw new Error('القرص مش متاح'); },
    readFlag: async () => 'auto',
    activate: async () => { calls.push('activate'); return true; }
  };
  const p = api.propose(packFinding());
  const r = await api.apply(p.recipe, h, { confirm: true, trusted: t });

  assert.equal(r.ok, false);
  assert.equal(r.activated, false);
  assert.equal(JSON.stringify(calls), '["measure"]', 'التفعيل اتنادى قبل/بدون قياس');
  assert.ok(r.why.includes('التحقق مش ممكن'));
});

test('مفيش واجهة موثوقة = فشل، مش نجاح، ومفيش تفعيل', async () => {
  const api = load();
  const h = host();
  const p = api.propose(partialFinding());
  const r = await api.apply(p.recipe, h, { confirm: true });
  assert.equal(r.ok, false);
  assert.equal(r.verified, false);
  assert.equal(r.activated, false);
  assert.ok(r.why.includes('موثوقة'));
});

test('تفعيل بيفشل = رجوع ونتيجة فشل', async () => {
  const api = load();
  const h = host();
  const t = trusted({ size: 100, sha256: HEX_B, activateThrows: true });
  const p = api.propose(partialFinding());
  const r = await api.apply(p.recipe, h, { confirm: true, trusted: t });
  assert.equal(r.ok, false);
  assert.equal(r.verified, true);
  assert.equal(r.activated, false);
  assert.equal(r.rolledBack, true);
});
