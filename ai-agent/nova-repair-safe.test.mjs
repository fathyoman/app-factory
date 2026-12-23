// الحدود الدفاعية: الملف التالف يفضل في الحجر، حالة نصية مش إثبات، ومفيش تفعيل قبل التحقق.
// Run: node --test ai-agent/nova-repair-safe.test.mjs
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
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
  evidence: { id: 'p', got_sha: HEX_A, want_sha: HEX_B, path: PATH, size: 100, target: TARGET }
});

const partialFinding = () => ({
  code: 'download_partial', title_ar: 'تنزيل ناقص', why_ar: 'سبب', severity: 'medium',
  evidence: { got: 40, want: 100, path: PATH, sha256: HEX_B, target: TARGET }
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

/* ===== واجهة trusted حقيقية على ملفات على القرص (node fs + crypto) =====
   مفيش mock: الملفات بتتكتب وتتقاس وتتنقل فعلًا في مجلد مؤقت. */
function realIo() {
  return {
    size: (p) => fs.statSync(p).size,
    sha256: (p) => crypto.createHash('sha256').update(fs.readFileSync(p)).digest('hex'),
    copy: (from, to) => { fs.mkdirSync(path.dirname(to), { recursive: true }); fs.copyFileSync(from, to); },
    dirname: (p) => path.dirname(p),
    basename: (p) => path.basename(p),
    join: (...parts) => path.join(...parts),
    exists: (p) => fs.existsSync(p),
    remove: (p) => fs.rmSync(p, { force: true }),
    move: (from, to) => fs.renameSync(from, to),
    readFlag: (k) => JSON.parse(fs.readFileSync(globalThis.__flagFile, 'utf8'))[k]
  };
}

function tmpDir() {
  return fs.mkdtempSync(path.join(os.tmpdir(), 'nova-repair-'));
}

test('ملفات حقيقية: وصفة الحزمة التالفة بتنجح بقياس وتفعيل على القرص', async () => {
  const api = load();
  const dir = tmpDir();
  const fresh = path.join(dir, 'fresh.db');
  const live = path.join(dir, 'live.db');
  const bytes = Buffer.from('بيانات حزمة مصطنعة');
  const wantSha = crypto.createHash('sha256').update(bytes).digest('hex');

  const h = {
    calls: [],
    do: async (op, args) => {
      h.calls.push({ op, args });
      if (op === 'retry_download') { fs.writeFileSync(fresh, bytes); return 'downloaded'; }
      return 'ok:' + op;
    }
  };
  const trusted = api.fileTrusted(realIo());
  assert.ok(trusted, 'fileTrusted رجعت null مع io سليم');

  const p = api.propose({ code: 'pack_bad_hash', title_ar: 'x', why_ar: 'y', severity: 'high',
    evidence: { id: 'p', got_sha: HEX_A, want_sha: wantSha, path: fresh, size: bytes.length, target: live } });
  assert.equal(p.ok, true, JSON.stringify(p));

  const r = await api.apply(p.recipe, h, { confirm: true, trusted });
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.equal(r.activated, true);
  assert.equal(fs.readFileSync(live).toString(), bytes.toString(), 'الملف المفعّل مش هو اللي نزل');
  assert.equal(fs.existsSync(fresh), true, 'المصدر اتمسح رغم إن التفعيل من نسخة تجهيز');
  assert.equal(fs.existsSync(trusted.stagingFor(live)), false, 'ملف تجهيز اتساب');
});

test('ملفات حقيقية: الملف اتغيّر بين القياس والتفعيل → مفيش تفعيل والنسخة القديمة سليمة', async () => {
  const api = load();
  const dir = tmpDir();
  const fresh = path.join(dir, 'fresh.db');
  const live = path.join(dir, 'live.db');
  const oldBytes = Buffer.from('النسخة القديمة الشغالة');
  fs.writeFileSync(live, oldBytes);

  const bytes = Buffer.from('النسخة الجديدة');
  const wantSha = crypto.createHash('sha256').update(bytes).digest('hex');

  const h = {
    do: async (op) => { if (op === 'retry_download') fs.writeFileSync(fresh, bytes); return 'ok'; }
  };
  const real = api.fileTrusted(realIo());
  /* الغش بيحصل بين القياس والتفعيل: بنكتب بايتات مختلفة بعد ما القياس نجح. */
  const tampering = {
    measure: real.measure,
    readFlag: real.readFlag,
    activate: async (a) => {
      fs.writeFileSync(a.path, Buffer.from('بايتات متلاعب فيها'));
      return real.activate(a);
    }
  };

  const p = api.propose({ code: 'pack_bad_hash', title_ar: 'x', why_ar: 'y', severity: 'high',
    evidence: { id: 'p', got_sha: HEX_A, want_sha: wantSha, path: fresh, size: bytes.length, target: live } });
  const r = await api.apply(p.recipe, h, { confirm: true, trusted: tampering });

  assert.equal(r.ok, false, 'اتفعّل رغم إن الملف اتغيّر بعد القياس');
  assert.equal(r.activated, false);
  assert.equal(fs.readFileSync(live).toString(), oldBytes.toString(), 'النسخة الشغالة اتغيّرت');
});

test('ملفات حقيقية: لو التفعيل فشل، النسخة القديمة بترجع زي ما كانت', async () => {
  const api = load();
  const dir = tmpDir();
  const fresh = path.join(dir, 'fresh.db');
  const live = path.join(dir, 'live.db');
  const oldBytes = Buffer.from('النسخة القديمة الشغالة');
  fs.writeFileSync(live, oldBytes);
  const bytes = Buffer.from('النسخة الجديدة');
  const wantSha = crypto.createHash('sha256').update(bytes).digest('hex');

  const io = realIo();
  /* النقل التاني (الملف الجديد → مكانه) بيفشل، والرجوع بتاع القديم لازم ينجح. */
  io.move = (from, to) => {
    /* النقلة اللي بتحط الملف الجديد بتفشل؛ رجوع القديم لازم يعدّي. */
    if (to === live) throw new Error('النقل فشل');
    fs.renameSync(from, to);
  };
  const trusted = api.fileTrusted(io);
  const h = { do: async (op) => { if (op === 'retry_download') fs.writeFileSync(fresh, bytes); return 'ok'; } };

  const p = api.propose({ code: 'pack_bad_hash', title_ar: 'x', why_ar: 'y', severity: 'high',
    evidence: { id: 'p', got_sha: HEX_A, want_sha: wantSha, path: fresh, size: bytes.length, target: live } });
  const r = await api.apply(p.recipe, h, { confirm: true, trusted });

  assert.equal(r.ok, false);
  assert.equal(r.activated, false);
  assert.equal(fs.readFileSync(live).toString(), oldBytes.toString(), 'النسخة القديمة ما رجعتش');
});

test('ملفات حقيقية: غياب الواجهة الموثوقة = مفيش تفعيل ولا كتابة', async () => {
  const api = load();
  const dir = tmpDir();
  const fresh = path.join(dir, 'fresh.db');
  const live = path.join(dir, 'live.db');
  const bytes = Buffer.from('x');
  const wantSha = crypto.createHash('sha256').update(bytes).digest('hex');
  const h = { calls: [], do: async (op) => { h.calls.push(op); if (op === 'retry_download') fs.writeFileSync(fresh, bytes); return 'ok'; } };

  const p = api.propose({ code: 'pack_bad_hash', title_ar: 'x', why_ar: 'y', severity: 'high',
    evidence: { id: 'p', got_sha: HEX_A, want_sha: wantSha, path: fresh, size: bytes.length, target: live } });
  const r = await api.apply(p.recipe, h, { confirm: true });

  assert.equal(r.ok, false);
  assert.equal(r.activated, false);
  assert.equal(fs.existsSync(live), false, 'اتفعّل من غير واجهة موثوقة');
  assert.ok(r.why.includes('موثوقة'));
});

test('ملفات حقيقية: الملف التالف بيفضل في الحجر بعد الرجوع', async () => {
  const api = load();
  const dir = tmpDir();
  const fresh = path.join(dir, 'fresh.db');
  const live = path.join(dir, 'live.db');
  const quarantined = path.join(dir, 'quarantine.db');
  fs.writeFileSync(quarantined, 'ملف بصمته غلط');
  const bytes = Buffer.from('نسخة جديدة ببصمة غلط');
  const wrongSha = crypto.createHash('sha256').update('حاجة تانية خالص').digest('hex');
  const h = {
    calls: [],
    do: async (op, args) => {
      h.calls.push({ op, args });
      if (op === 'retry_download') fs.writeFileSync(fresh, bytes);
      return 'ok';
    }
  };
  const p = api.propose({ code: 'pack_bad_hash', title_ar: 'x', why_ar: 'y', severity: 'high',
    evidence: { id: 'p', got_sha: HEX_A, want_sha: wrongSha, path: fresh, size: bytes.length, target: live } });
  const r = await api.apply(p.recipe, h, { confirm: true, trusted: api.fileTrusted(realIo()) });

  assert.equal(r.ok, false);
  assert.equal(r.rolledBack, true);
  assert.equal(fs.readFileSync(quarantined).toString(), 'ملف بصمته غلط', 'الملف المزحوط اتغيّر أو اتمسح');
  assert.equal(fs.existsSync(live), false, 'اتفعّل ملف بصمته غلط');
  assert.equal(h.calls.some((c) => /unquarant|restore/.test(c.op)), false);
});

test('ملفات حقيقية: بدّل الأثر بعد آخر قياس وقبل النقل → التفعيل نفسه بيفشل، ومسار التشغيل ما اتلمسش', async () => {
  const api = load();
  const dir = tmpDir();
  const fresh = path.join(dir, 'fresh.db');
  const live = path.join(dir, 'live.db');
  const oldBytes = Buffer.from('النسخة القديمة الشغالة');
  fs.writeFileSync(live, oldBytes);
  const bytes = Buffer.from('النسخة الجديدة');
  const wantSha = crypto.createHash('sha256').update(bytes).digest('hex');
  fs.writeFileSync(fresh, bytes);

  const before = fs.statSync(live);
  const beforeBytes = fs.readFileSync(live);

  /* عدّاد على مسار التشغيل: أي copy/move/remove على المسار ده بيتسجل. */
  const base = realIo();
  const touches = [];
  const watch = (op, p) => { if (path.resolve(p) === path.resolve(live)) touches.push(op); };
  const watchedIo = {
    size: base.size,
    sha256: base.sha256,
    exists: base.exists,
    readFlag: base.readFlag,
    dirname: base.dirname,
    basename: base.basename,
    join: base.join,
    copy: (from, to) => { watch('copy', to); fs.mkdirSync(path.dirname(to), { recursive: true }); fs.copyFileSync(from, to); },
    remove: (p) => { watch('remove', p); fs.rmSync(p, { force: true }); },
    move: (from, to) => { watch('move', to); fs.renameSync(from, to); }
  };
  const trusted = api.fileTrusted(watchedIo);
  assert.ok(trusted, 'fileTrusted رجعت null مع io سليم');

  const st = await trusted.stage({ path: fresh, target: live, size: bytes.length, sha256: wantSha });
  /* مجلد التجهيز بره مجلد التشغيل. */
  assert.notEqual(path.dirname(st.staging), path.dirname(live), 'التجهيز حصل جنب الهدف');
  /* بعد القياس وقبل النقل بالظبط. */
  fs.writeFileSync(st.staging, Buffer.from('بايتات متلاعب فيها'));

  let refused = null;
  try { await trusted.commit(st); } catch (e) { refused = e; }
  assert.ok(refused, 'النقل عدّى والملف اتبدّل بعد آخر قياس');
  assert.ok(String(refused.message).includes('اتغيّر'), refused.message);

  /* الدليل: صفر عملية على مسار التشغيل. */
  assert.equal(JSON.stringify(touches), '[]', 'مسار التشغيل اتلمس في الرفض: ' + JSON.stringify(touches));
  assert.equal(fs.readFileSync(live).toString(), beforeBytes.toString(), 'بايتات مسار التشغيل اتغيّرت');
  const after = fs.statSync(live);
  assert.equal(after.ino, before.ino, 'inode مسار التشغيل اتغيّر');
  assert.equal(after.mtimeMs, before.mtimeMs, 'mtime مسار التشغيل اتغيّر');

  /* ونفس الشيء جوه تشغيل الوصفة كاملة. */
  const h = { do: async (op) => { if (op === 'retry_download') fs.writeFileSync(fresh, bytes); return 'ok'; } };
  const p = api.propose({ code: 'pack_bad_hash', title_ar: 'x', why_ar: 'y', severity: 'high',
    evidence: { id: 'p', got_sha: HEX_A, want_sha: wantSha, path: fresh, size: bytes.length, target: live } });
  const tampering = {
    measure: trusted.measure,
    readFlag: trusted.readFlag,
    stage: async (a) => { const s2 = await trusted.stage(a); fs.writeFileSync(s2.staging, Buffer.from('غش')); return s2; },
    commit: trusted.commit,
    activate: async (a) => trusted.commit(await tampering.stage(a))
  };
  const r = await api.apply(p.recipe, h, { confirm: true, trusted: tampering });
  assert.equal(r.ok, false, 'الوصفة نجحت والملف اتبدّل بعد آخر قياس');
  assert.equal(r.activated, false);
  assert.equal(fs.readFileSync(live).toString(), beforeBytes.toString());
});

test('ملفات حقيقية: تبديل مسار المصدر بعد القياس مابيأثرش على المنقول (سلوك مقصود، مش إثبات)', async () => {
  const api = load();
  const dir = tmpDir();
  const fresh = path.join(dir, 'fresh.db');
  const live = path.join(dir, 'live.db');
  const bytes = Buffer.from('abcd');
  const wantSha = crypto.createHash('sha256').update(bytes).digest('hex');
  fs.writeFileSync(fresh, bytes);

  const trusted = api.fileTrusted(realIo());
  const st = await trusted.stage({ path: fresh, target: live, size: bytes.length, sha256: wantSha });
  fs.writeFileSync(fresh, Buffer.from('تبديل بعد القياس'));
  await trusted.commit(st);
  assert.equal(fs.readFileSync(live).toString(), 'abcd', 'المنقول لازم يكون نسخة التجهيز اللي اتقاست');
});
