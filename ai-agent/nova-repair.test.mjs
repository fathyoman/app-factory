// وصفات الإصلاح: دليل قبل أي خطوة، تحقق بقياس موثوق، تفعيل بعد التحقق، ورجوع لو فشل.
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

const HEX_A = 'a'.repeat(64);
const HEX_B = 'b'.repeat(64);
const PATH = '/data/packs/sample.db';
const TARGET = '/data/packs/live.db';

function host(opts = {}) {
  const calls = [];
  return {
    calls,
    do: async (op, args) => {
      calls.push({ op, args });
      if (opts.failOn === op) throw new Error('عطل مقصود في ' + op);
      return 'ok:' + op;
    }
  };
}

function trusted(opts = {}) {
  const calls = [];
  return {
    calls,
    measure: async (p) => {
      calls.push({ fn: 'measure', p });
      if (opts.measureThrows) throw new Error('قراءة فشلت');
      return { size: opts.size === undefined ? 100 : opts.size, sha256: opts.sha256 || HEX_B };
    },
    readFlag: async (k) => {
      calls.push({ fn: 'readFlag', k });
      return opts.flag === undefined ? 'auto' : opts.flag;
    },
    activate: async (a) => {
      calls.push({ fn: 'activate', a });
      if (opts.activateThrows) throw new Error('تفعيل فشل');
      return true;
    }
  };
}

function finding(code, evidence) {
  return { code, title_ar: 'عطل', why_ar: 'سبب', severity: 'medium', evidence };
}

const partial = () => finding('download_partial', { got: 40, want: 100, path: PATH, sha256: HEX_B, target: TARGET });
const badPack = () => finding('pack_bad_hash', { id: 'p', got_sha: HEX_A, want_sha: HEX_B, path: PATH, size: 100, target: TARGET });
const badFlag = () => finding('setting_invalid', { key: 'mode', value: 'x', fallback: 'auto', allowed: ['auto', 'manual'] });

test('٣ وصفات ثابتة بالظبط، ومفيش عملية بترجّع ملفًا تالفًا', () => {
  const api = load();
  assert.equal(api.RECIPES.length, 3);
  assert.equal(JSON.stringify(api.RECIPES.map((r) => r.code)),
    '["download_partial","pack_bad_hash","setting_invalid"]');
  assert.equal(api.OPS.unquarantine, undefined, 'فيه عملية بترجّع الملف من الحجر');
});

test('الكشف بيطلّع الأسباب بأدلتها، ومابيغيّرش المدخلات', () => {
  const api = load();
  const input = [
    { kind: 'download', state: 'stopped', got: 40, want: 100, path: PATH, sha256: HEX_B, target: TARGET },
    { kind: 'pack', state: 'bad_hash', id: 'p', got_sha: HEX_A, want_sha: HEX_B, path: PATH, size: 100 },
    { kind: 'setting', state: 'invalid', key: 'mode', value: 'x', fallback: 'auto', allowed: ['auto', 'manual'] }
  ];
  const copy = JSON.stringify(input);
  const f = api.detect(input);
  assert.equal(JSON.stringify(f.map((x) => x.code)), '["download_partial","pack_bad_hash","setting_invalid"]');
  assert.equal(JSON.stringify(input), copy, 'الكشف عدّل المدخلات');
});

test('مفيش دليل = مفيش وصفة، ومفيش أي نداء', async () => {
  const api = load();
  const h = host();
  const cases = [
    finding('download_partial', { got: 0, want: 100, path: PATH, sha256: HEX_B, target: TARGET }),
    finding('download_partial', { got: 100, want: 100, path: PATH, sha256: HEX_B, target: TARGET }),
    finding('download_partial', { got: 40, want: 100, path: PATH, target: TARGET }),   // مفيش بصمة موثوقة
    finding('download_partial', { got: 40, want: 100, sha256: HEX_B, target: TARGET }), // مفيش مسار
    finding('pack_bad_hash', { id: 'p', got_sha: HEX_A }),                    // ناقص
    finding('pack_bad_hash', { id: 'p', got_sha: HEX_A, want_sha: HEX_A, path: PATH, size: 100, target: TARGET }),
    finding('setting_invalid', { key: 'k', value: 'x', fallback: 'auto', allowed: ['manual'] })
  ];
  for (const f of cases) {
    const p = api.propose(f);
    assert.equal(p.ok, false, 'وصفة اتعملت من غير دليل كافي: ' + JSON.stringify(f));
    assert.ok(p.why.length > 0);
  }
  const out = await api.run([{ kind: 'tool', state: 'failed_twice', name: 'x' }], h, { confirm: true });
  assert.equal(out.reports[0].applied, null);
  assert.equal(h.calls.length, 0, 'أدوات اتنادات من غير دليل');
});

test('السليم ما يتلمسش', async () => {
  const api = load();
  const h = host();
  const out = await api.run([
    { kind: 'download', state: 'stopped', got: 100, want: 100, path: PATH, sha256: HEX_B, target: TARGET },
    { kind: 'pack', state: 'bad_hash', id: 'p', got_sha: HEX_A, want_sha: HEX_A, path: PATH, size: 100, target: TARGET }
  ], h, { confirm: true });
  assert.equal(out.findings, 2);
  assert.equal(h.calls.length, 0, 'حاجة اتنفذت على عطل مش حقيقي');
});

test('من غير confirm === true مفيش كتابة', async () => {
  const api = load();
  const h = host();
  const t = trusted();
  const p = api.propose(partial());
  for (const confirm of [undefined, 'yes', 1, {}, 'true']) {
    const r = await api.apply(p.recipe, h, confirm === undefined ? { trusted: t } : { confirm, trusted: t });
    assert.equal(r.ok, false, 'تأكيد مش صريح عدّى: ' + JSON.stringify(confirm));
    assert.equal(r.activated, false);
  }
  assert.equal(h.calls.length, 0, 'خطوة اتنفذت من غير تأكيد');
});

test('التنزيل الناقص: إكمال من نقطة التوقف، قياس مطابق، وتفعيل بعده', async () => {
  const api = load();
  const h = host();
  const t = trusted({ size: 100, sha256: HEX_B });
  const p = api.propose(partial());
  const r = await api.apply(p.recipe, h, { confirm: true, trusted: t });
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.equal(r.verified, true);
  assert.equal(r.activated, true);
  assert.equal(JSON.stringify(h.calls.map((c) => c.op)), '["retry_download"]');
  assert.equal(h.calls[0].args.from, 40, 'بدأ من الأول بدل ما يكمّل');
  assert.equal(JSON.stringify(t.calls.map((c) => c.fn)), '["measure","activate"]',
    'القياس والتفعيل لازم يكونوا من الواجهة الموثوقة وبالترتيب');
});

test('فشل التحقق مش نجاح، والرجوع بيحصل، ومفيش تفعيل', async () => {
  const api = load();
  const h = host();
  const t = trusted({ size: 100, sha256: HEX_A }); // بصمة غلط
  const p = api.propose(partial());
  const r = await api.apply(p.recipe, h, { confirm: true, trusted: t });
  assert.equal(r.ok, false, 'التحقق فشل والنتيجة طلعت نجاح');
  assert.equal(r.verified, false);
  assert.equal(r.activated, false, 'اتفعّل قبل/مع فشل التحقق');
  assert.equal(r.rolledBack, true);
  assert.equal(t.calls.filter((c) => c.fn === 'activate').length, 0, 'التفعيل اتنادى رغم فشل التحقق');
  assert.equal(JSON.stringify(h.calls.map((c) => c.op)), '["retry_download","abort_download"]');
});

test('الحزمة التالفة: زح، تنزيل، قياس، تفعيل — والرجوع مابيرجّعش الملف المزحوط', async () => {
  const api = load();
  const h = host();
  const t = trusted({ size: 100, sha256: HEX_A }); // مش want_sha
  const p = api.propose(badPack());
  const r = await api.apply(p.recipe, h, { confirm: true, trusted: t });
  assert.equal(r.ok, false);
  assert.equal(r.activated, false);
  assert.equal(JSON.stringify(h.calls.map((c) => c.op)),
    '["quarantine","retry_download","discard_download"]');
  assert.equal(h.calls.filter((c) => /unquarantine|restore/.test(c.op)).length, 0,
    'فيه محاولة ترجيع للملف التالف');
});

test('الإعداد: قراءة موثوقة، والرجوع بيرجّع القيمة القديمة', async () => {
  const api = load();
  const p = api.propose(badFlag());
  assert.equal(p.ok, true, JSON.stringify(p));

  const good = host();
  const t = trusted({ flag: 'auto' });
  const r = await api.apply(p.recipe, good, { confirm: true, trusted: t });
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.equal(JSON.stringify(good.calls.map((c) => c.op)), '["set_flag"]');

  const wrong = host();
  const t2 = trusted({ flag: 'still-bad' });
  const r2 = await api.apply(p.recipe, wrong, { confirm: true, trusted: t2 });
  assert.equal(r2.ok, false);
  assert.equal(r2.rolledBack, true);
  assert.equal(wrong.calls[wrong.calls.length - 1].args.value, 'x', 'الرجوع ما رجّعش القيمة القديمة');
});

test('فشل خطوة وسط الوصفة بيوقف ويرجع، ومش بيكمّل', async () => {
  const api = load();
  const h = host({ failOn: 'retry_download' });
  const t = trusted();
  const p = api.propose(badPack());
  const r = await api.apply(p.recipe, h, { confirm: true, trusted: t });
  assert.equal(r.ok, false);
  assert.equal(r.verified, false);
  assert.equal(r.rolledBack, true);
  assert.equal(JSON.stringify(h.calls.map((c) => c.op)),
    '["quarantine","retry_download","discard_download"]');
  assert.equal(t.calls.length, 0, 'اتقاس بعد فشل الخطوات');
});

test('وصفة بعملية غريبة أو تحقق ناقص بترفض كوحدة قبل أي خطوة', async () => {
  const api = load();
  const h = host();
  const t = trusted();
  const bad = [
    { steps: [{ op: 'retry_download', args: {} }, { op: 'rm_rf', args: {} }],
      verify: { kind: 'file', path: PATH, size: 1, sha256: HEX_B } },
    { steps: [{ op: 'retry_download', args: {} }] },
    { steps: [{ op: 'retry_download', args: {} }], verify: { kind: 'host_status', expect: 'complete' } },
    { steps: [{ op: 'retry_download', args: {} }], verify: { kind: 'file', path: PATH, size: 0, sha256: HEX_B } },
    { steps: [{ op: 'retry_download', args: {} }],
      verify: { kind: 'file', path: PATH, size: 1, sha256: HEX_B },
      rollback: [{ op: 'unquarantine', args: { id: 'p' } }] }
  ];
  for (const b of bad) {
    const r = await api.apply(b, h, { confirm: true, trusted: t });
    assert.equal(r.ok, false, 'وصفة تالفة عدّت: ' + JSON.stringify(b));
  }
  assert.equal(h.calls.length, 0, 'خطوة اتنفذت قبل رفض الوصفة');
});

test('من غير أدوات متاحة مفيش تنفيذ حتى لو فيه تأكيد', async () => {
  const api = load();
  const p = api.propose(partial());
  const r = await api.apply(p.recipe, null, { confirm: true, trusted: trusted() });
  assert.equal(r.ok, false);
  assert.ok(r.why.includes('مفيش أدوات'));
});

test('run من غير تأكيد بيقترح بس، ومابيلمسش الأدوات', async () => {
  const api = load();
  const h = host();
  const out = await api.run([{ kind: 'download', state: 'stopped', got: 40, want: 100, path: PATH, sha256: HEX_B, target: TARGET }], h, {});
  assert.equal(out.findings, 1);
  assert.equal(out.reports[0].proposed.steps.length, 1);
  assert.equal(out.reports[0].applied, null);
  assert.equal(h.calls.length, 0);
});
