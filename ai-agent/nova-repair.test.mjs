// وصفات الإصلاح: دليل قبل أي خطوة، إصلاح محدود، تحقق بعد الإصلاح، ورجوع لو التحقق فشل.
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

/** host بيجاوب على كل عملية بقيمة، وبيعُدّ كل نداء. */
function host(opts = {}) {
  const calls = [];
  return {
    calls,
    do: async (op, args) => {
      calls.push({ op, args });
      if (opts.failOn === op) throw new Error('عطل مقصود في ' + op);
      if (opts.answers && Object.prototype.hasOwnProperty.call(opts.answers, op)) return opts.answers[op];
      if (op === 'stat_download') return opts.download || 'complete';
      if (op === 'stat_pack') return opts.pack || 'ok_hash';
      if (op === 'read_flag') return opts.flag === undefined ? String(args && args.key) : opts.flag;
      return 'ok:' + op;
    }
  };
}

const HEX_A = 'a'.repeat(64);
const HEX_B = 'b'.repeat(64);

function finding(code, evidence) {
  return { code, title_ar: 'عطل', why_ar: 'سبب', severity: 'medium', evidence };
}

test('٣ وصفات ثابتة بالظبط، مش أكتر ومش أقل', () => {
  const api = load();
  assert.equal(api.RECIPES.length, 3);
  assert.equal(JSON.stringify(api.RECIPES.map((r) => r.code)),
    '["download_partial","pack_bad_hash","setting_invalid"]');
});

test('الكشف بيطلّع الأسباب بأدلتها، ومابيغيّرش المدخلات', () => {
  const api = load();
  const input = [
    { kind: 'download', state: 'stopped', got: 40, want: 100 },
    { kind: 'pack', state: 'bad_hash', id: 'p', got_sha: HEX_A, want_sha: HEX_B },
    { kind: 'setting', state: 'invalid', key: 'mode', value: 'x', fallback: 'auto', allowed: ['auto', 'manual'] }
  ];
  const copy = JSON.stringify(input);
  const f = api.detect(input);
  assert.equal(JSON.stringify(f.map((x) => x.code)),
    '["download_partial","pack_bad_hash","setting_invalid"]');
  assert.equal(JSON.stringify(input), copy, 'الكشف عدّل المدخلات');
});

test('مفيش دليل = مفيش وصفة، ومفيش أي نداء للأدوات', async () => {
  const api = load();
  const h = host();
  const cases = [
    finding('download_partial', { got: 0, want: 100 }),          // مفيش بايت نزل
    finding('download_partial', { got: 100, want: 100 }),        // مكتمل
    finding('download_partial', {}),                              // مفيش أرقام
    finding('pack_bad_hash', { id: 'p', got_sha: HEX_A }),       // مفيش بصمة متوقعة
    finding('pack_bad_hash', { id: 'p', got_sha: HEX_A, want_sha: HEX_A }), // متطابقة
    finding('setting_invalid', { key: 'k', value: 'x', fallback: 'auto', allowed: ['manual'] }), // الافتراضي مش مسموح
    finding('setting_invalid', { key: 'k', value: 'auto', fallback: 'auto', allowed: ['auto'] }) // مش عطل
  ];
  for (const f of cases) {
    const p = api.propose(f);
    assert.equal(p.ok, false, 'وصفة اتعملت من غير دليل كافي: ' + JSON.stringify(f));
    assert.ok(p.why.length > 0);
    const r = await api.run([], h, { confirm: true });
    assert.equal(r.reports.length, 0);
  }
  assert.equal(h.calls.length, 0, 'أدوات اتنادات من غير دليل');
});

test('العطل اللي مالهوش وصفة ما بيلمسش الأدوات', async () => {
  const api = load();
  const h = host();
  const f = finding('tool_failing', { tool: 'x' });
  const p = api.propose(f);
  assert.equal(p.ok, false);
  const out = await api.run([{ kind: 'tool', state: 'failed_twice', name: 'x' }], h, { confirm: true });
  assert.equal(out.reports[0].applied, null);
  assert.equal(h.calls.length, 0);
});

test('السليم ما يتلمسش: التنزيل المكتمل والحزمة السليمة مابيتعملش عليهم حاجة', async () => {
  const api = load();
  const h = host();
  const out = await api.run([
    { kind: 'download', state: 'stopped', got: 100, want: 100 },
    { kind: 'pack', state: 'bad_hash', id: 'p', got_sha: HEX_A, want_sha: HEX_A }
  ], h, { confirm: true });
  assert.equal(out.findings, 2);
  assert.equal(h.calls.length, 0, 'حاجة اتنفذت على عطل مش حقيقي');
});

test('التطبيق من غير confirm === true بيرفض وما بيكتبش', async () => {
  const api = load();
  const h = host();
  const p = api.propose(finding('download_partial', { got: 40, want: 100 }));
  assert.equal(p.ok, true);
  for (const confirm of [undefined, 'yes', 1, {}, 'true']) {
    const r = await api.apply(p.recipe, h, confirm === undefined ? {} : { confirm });
    assert.equal(r.ok, false, 'تأكيد مش صريح عدّى: ' + JSON.stringify(confirm));
    assert.equal(r.verified, false);
  }
  assert.equal(h.calls.length, 0, 'خطوة اتنفذت من غير تأكيد');
});

test('وصفة التنزيل الناقص: إكمال من نقطة التوقف، وتحقق ناجح', async () => {
  const api = load();
  const h = host({ download: 'complete' });
  const p = api.propose(finding('download_partial', { got: 40, want: 100 }));
  const r = await api.apply(p.recipe, h, { confirm: true });
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.equal(r.verified, true);
  assert.equal(JSON.stringify(h.calls.map((c) => c.op)), '["retry_download","stat_download"]');
  assert.equal(h.calls[0].args.from, 40, 'بدأ من الأول بدل ما يكمّل');
});

test('فشل التحقق مش نجاح: بيرجع، والنتيجة فشل', async () => {
  const api = load();
  const h = host({ download: 'stopped' });
  const p = api.propose(finding('download_partial', { got: 40, want: 100 }));
  const r = await api.apply(p.recipe, h, { confirm: true });
  assert.equal(r.ok, false, 'التحقق فشل والنتيجة طلعت نجاح');
  assert.equal(r.verified, false);
  assert.equal(r.rolledBack, true, 'الرجوع ما اتعملش');
  assert.ok(r.why.includes('التحقق فشل'), r.why);
  assert.equal(JSON.stringify(h.calls.map((c) => c.op)), '["retry_download","stat_download","abort_download"]');
});

test('وصفة الحزمة التالفة: زح بدل مسح، تنزيل من الأول، ورجوع بيرجّع القديمة', async () => {
  const api = load();
  const ok = host({ pack: 'ok_hash' });
  const p = api.propose(finding('pack_bad_hash', { id: 'p', got_sha: HEX_A, want_sha: HEX_B }));
  const r = await api.apply(p.recipe, ok, { confirm: true });
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.equal(JSON.stringify(ok.calls.map((c) => c.op)),
    '["quarantine","retry_download","stat_pack"]');

  const bad = host({ pack: 'bad_hash' });
  const r2 = await api.apply(p.recipe, bad, { confirm: true });
  assert.equal(r2.ok, false);
  assert.equal(r2.rolledBack, true);
  assert.equal(JSON.stringify(bad.calls.map((c) => c.op)),
    '["quarantine","retry_download","stat_pack","discard_download","unquarantine"]',
    'الرجوع ما رجّعش الملف المزحوط');
});

test('وصفة الإعداد: بترجّع الافتراضي، والرجوع بيرجّع القيمة القديمة', async () => {
  const api = load();
  const f = finding('setting_invalid', { key: 'mode', value: 'x', fallback: 'auto', allowed: ['auto', 'manual'] });
  const p = api.propose(f);
  assert.equal(p.ok, true, JSON.stringify(p));

  const good = host({ flag: 'auto' });
  const r = await api.apply(p.recipe, good, { confirm: true });
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.equal(JSON.stringify(good.calls.map((c) => c.op)), '["set_flag","read_flag"]');

  const wrong = host({ flag: 'still-bad' });
  const r2 = await api.apply(p.recipe, wrong, { confirm: true });
  assert.equal(r2.ok, false);
  assert.equal(r2.rolledBack, true);
  const back = wrong.calls[wrong.calls.length - 1];
  assert.equal(back.op, 'set_flag');
  assert.equal(back.args.value, 'x', 'الرجوع ما رجّعش القيمة القديمة');
});

test('فشل خطوة وسط الوصفة بيوقف ويرجع، ومش بيكمّل', async () => {
  const api = load();
  const h = host({ failOn: 'retry_download' });
  const p = api.propose(finding('pack_bad_hash', { id: 'p', got_sha: HEX_A, want_sha: HEX_B }));
  const r = await api.apply(p.recipe, h, { confirm: true });
  assert.equal(r.ok, false);
  assert.equal(r.verified, false);
  assert.equal(r.rolledBack, true);
  assert.equal(JSON.stringify(h.calls.map((c) => c.op)),
    '["quarantine","retry_download","discard_download","unquarantine"]');
  assert.equal(h.calls.filter((c) => c.op === 'stat_pack').length, 0, 'اتحقق بعد فشل');
});

test('وصفة فيها عملية غريبة أو تحقق ناقص بترفض كوحدة قبل أي خطوة', async () => {
  const api = load();
  const h = host();
  const bad1 = { steps: [{ op: 'retry_download', args: {} }, { op: 'rm_rf', args: { p: '/' } }],
    verify: { op: 'stat_download', args: {}, expect: 'complete' } };
  const bad2 = { steps: [{ op: 'retry_download', args: {} }] }; // مفيش تحقق
  const bad3 = { steps: [{ op: 'retry_download', args: {} }], verify: { op: 'rm_rf', args: {}, expect: 'x' } };
  for (const b of [bad1, bad2, bad3]) {
    const r = await api.apply(b, h, { confirm: true });
    assert.equal(r.ok, false, 'وصفة تالفة عدّت: ' + JSON.stringify(b));
  }
  assert.equal(h.calls.length, 0, 'خطوة اتنفذت قبل رفض الوصفة');
});

test('من غير أدوات متاحة مفيش تنفيذ حتى لو فيه تأكيد', async () => {
  const api = load();
  const p = api.propose(finding('download_partial', { got: 1, want: 10 }));
  const r = await api.apply(p.recipe, null, { confirm: true });
  assert.equal(r.ok, false);
  assert.ok(r.why.includes('مفيش أدوات'));
});

test('run من غير تأكيد بيقترح بس، ومابيلمسش الأدوات', async () => {
  const api = load();
  const h = host();
  const out = await api.run([{ kind: 'download', state: 'stopped', got: 40, want: 100 }], h, {});
  assert.equal(out.findings, 1);
  assert.equal(out.reports[0].proposed.steps.length, 1);
  assert.equal(out.reports[0].applied, null);
  assert.equal(h.calls.length, 0);
});
