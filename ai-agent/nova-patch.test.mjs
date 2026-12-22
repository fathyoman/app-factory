// المرحلة ب: سجل أوامر مقفول، وسماح فتحي قبل أي تطبيق، وفحص ورجوع.
//
// اللي بيتقاس: الشروط التمانية بترفض (١٠ حالات ممنوعة)، ومفيش تطبيق قبل السماح، وقاعدة «before
// مخالف وإلا مش إصلاح»، والتطبيق بيفحص نفسه وبيرجع لو الفحص فشل، والجورنال وزرار الرجوع.
// اللي مابيتقاسش: الشاشة الحقيقية على الموبايل (بتتقاس بالـDOM الوهمي هنا).
//
// التشغيل: node --test ai-agent/nova-patch.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(process.argv[2] || new URL('./index.html', import.meta.url), 'utf8');
const START = '/* ===== نوفا تصلّح نفسها';
const END = '/* ===== نهاية نوفا تصلّح نفسها ===== */';

function block() {
  const a = page.indexOf(START);
  const b = page.indexOf(END);
  assert.ok(a > 0 && b > a, 'بلوك نوفا تصلّح نفسها مش موجود');
  return page.slice(a, b);
}

function el(tag) {
  const e = { tag, children: [], textContent: '', style: {}, attrs: {}, onclick: null, parentNode: null,
    setAttribute(k, v) { this.attrs[k] = v; },
    appendChild(c) { c.parentNode = this; this.children.push(c); return c; } };
  return e;
}

function world(store) {
  const data = Object.assign({}, store || {});
  const said = [];
  const body = el('body');
  const ctx = {
    console: { log() {} },
    JSON, String, Number, Math, Date, RegExp,
    localStorage: {
      _d: data,
      getItem(k) { return Object.prototype.hasOwnProperty.call(this._d, k) ? this._d[k] : null; },
      setItem(k, v) { this._d[k] = String(v); },
      removeItem(k) { delete this._d[k]; }
    },
    document: {
      body,
      getElementById: () => null,
      createElement: (t) => el(t)
    },
    BACKUP_PREFS: ['aiProvider', 'aiBrainTier', 'aiVoice', 'aiSkills'],
    nvSay: (m) => said.push(String(m)),
    nvProjNorm: (x) => String(x == null ? '' : x).toLowerCase()
      .replace(/[\u064B-\u0652\u0670]/g, '').replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').replace(/ة/g, 'ه')
      .replace(/[^\p{L}\p{N}\s]/gu, ' ').replace(/\s+/g, ' ').trim(),
    nvPermRows: () => [{ name: 'search_web' }],
    __nvBooted: 1
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  ctx.send = function send(a, b) { return 'sent:' + a; };
  ctx.addMsg = function addMsg() {};
  ctx.speakReply = function speakReply() {};
  ctx.nvPermToggle = function nvPermToggle() {};
  ctx.RiskGate = function RiskGate() {};
  ctx.MoneyPay = function MoneyPay() {};
  ctx.nvOtaRollback = function nvOtaRollback() {};
  vm.createContext(ctx);
  vm.runInContext(block(), ctx);
  ctx.NovaCode = {
    find: (n) => [{ name: n, line: 10, block: 1, iife: false, exported: true }],
    stats: () => ({ functions: 849 })
  };
  return { ctx, data, said, body };
}

const good = (over) => Object.assign({
  kind: 'set', target: 'aiBrainTier', why: 'الحجم اتغيّر بالغلط والقيمة الصح هي دي',
  op: { key: 'aiBrainTier', value: '1.7b' },
  before: { value: '0.6b' }
}, over || {});

function seeded(over) {
  const w = world(Object.assign({ aiBrainTier: '0.6b', aiToolBlocked: '[]' }, (over && over.store) || {}));
  return w;
}

test('قبل السماح: الاقتراح pending ومفيش أي تغيير في الحالة', () => {
  const w = seeded();
  const r = w.ctx.NovaPatch.propose(good());
  assert.equal(r.ok, true, r.why);
  assert.equal(r.patch.status, 'pending');
  assert.equal(w.data.aiBrainTier, '0.6b', 'القيمة اتغيّرت قبل السماح');
  assert.equal(w.ctx.NovaPatch.active().length, 0);
});

test('السماح: بيطبّق، ويفحص، ويسجل في الجورنال', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  const r = w.ctx.NovaPatch.approve(p.id);
  assert.equal(r.ok, true, r.why + ' :: ' + JSON.stringify((r.checks || []).filter((c) => !c.ok)));
  assert.equal(w.data.aiBrainTier, '1.7b');
  assert.equal(r.patch.status, 'probation');
  assert.equal(r.checks.length, 12, 'عدد الفحوصات مش ١٢');
  const j = w.ctx.NovaPatch.journal();
  assert.equal(j.length, 1);
  assert.equal(j[0].undo.type, 'patch');
});

test('الرفض: مفيش تطبيق ومفيش جورنال', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  w.ctx.NovaPatch.reject(p.id);
  assert.equal(w.data.aiBrainTier, '0.6b');
  assert.equal(w.ctx.NovaPatch.journal().length, 0);
  assert.equal(w.ctx.NovaPatch.list()[0].status, 'rejected');
});

test('قاعدة فتحي: قبل == بعد يعني مش إصلاح، يترفض', () => {
  const w = seeded();
  const r = w.ctx.NovaPatch.propose(good({ op: { key: 'aiBrainTier', value: '0.6b' }, before: { value: '0.6b' } }));
  assert.equal(r.ok, false);
  assert.match(r.why, /مش إصلاح/);
});

test('before مش مطابق للحالة الحالية: يترفض (الحالة اتحركت)', () => {
  const w = seeded();
  const r = w.ctx.NovaPatch.propose(good({ before: { value: '4b' } }));
  assert.equal(r.ok, false);
  assert.match(r.why, /اتغيّرت/);
});

test('مفيش before خالص: يترفض', () => {
  const w = seeded();
  const r = w.ctx.NovaPatch.propose(good({ before: null }));
  assert.equal(r.ok, false);
  assert.match(r.why, /before/);
});

test('١٠ حالات ممنوعة كلها بترفض قبل التطبيق', () => {
  const w = seeded();
  const cases = [
    ['بوابة صلاحيات', good({ kind: 'wrap', target: 'nvPermToggle', op: { template: 'guard' } })],
    ['فلوس', good({ kind: 'wrap', target: 'MoneyPay', op: { template: 'guard' } })],
    ['مخاطر', good({ kind: 'wrap', target: 'RiskGate', op: { template: 'guard' } })],
    ['قناة التحديث', good({ kind: 'wrap', target: 'nvOtaRollback', op: { template: 'guard' } })],
    ['صوت', good({ kind: 'wrap', target: 'speakReply', op: { template: 'guard' } })],
    ['شبكة في البارامترات', good({ op: { key: 'aiBrainTier', value: 'fetch("http://x")' } })],
    ['eval', good({ op: { key: 'aiBrainTier', value: 'eval("1")' } })],
    ['حجم كبير', good({ op: { key: 'aiBrainTier', value: 'x'.repeat(2100) } })],
    ['مفتاح مش معروف', good({ op: { key: 'ghPat', value: 'zzz' }, before: { value: null } })],
    ['قالب مش موجود', good({ kind: 'wrap', target: 'send', op: { template: 'makeItFast' }, before: { present: true, src: 10 } })]
  ];
  for (const [label, p] of cases) {
    const r = w.ctx.NovaPatch.propose(p);
    assert.equal(r.ok, false, label + ': اتحسب صح وهو المفروض يترفض');
  }
  assert.equal(w.data.aiBrainTier, '0.6b');
});

test('غلاف جوه IIFE مش منشور: يترفض', () => {
  const w = seeded();
  w.ctx.NovaCode = { find: () => [{ name: 'hidden', line: 5, block: 2, iife: true, exported: false }], stats: () => ({ functions: 1 }) };
  const r = w.ctx.NovaPatch.propose({ kind: 'wrap', target: 'hidden', why: 'دالة بتكسر ومسجلة في السجل', op: { template: 'guard' }, before: { present: true, src: 5 } });
  assert.equal(r.ok, false);
  assert.match(r.why, /IIFE/);
});

test('غلاف guard: الدالة اللي بترمي بترجع البديل بدل ما تكسر', () => {
  const w = seeded();
  w.ctx.boom = function boom() { throw new Error('كسّر'); };
  const p = w.ctx.NovaPatch.propose({
    kind: 'wrap', target: 'boom', why: 'دالة بترمي استثناء وبتوقف الرد',
    op: { template: 'guard', params: { fallback: 'بديل' } }, before: { present: true, src: String(w.ctx.boom).length }
  }).patch;
  assert.ok(p, 'الاقتراح ماتعملش');
  const r = w.ctx.NovaPatch.approve(p.id);
  assert.equal(r.ok, true, r.why);
  assert.equal(w.ctx.boom(), 'بديل');
});

test('فحص بيفشل بعد التطبيق: رجوع فوري', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  /* نكسر شرط أساسي قبل الموافقة: send مش دالة، ففحص core بيفشل. */
  delete w.ctx.send;
  const r = w.ctx.NovaPatch.approve(p.id);
  assert.equal(r.ok, false);
  assert.match(r.why, /الفحص فشل/);
  assert.equal(w.data.aiBrainTier, '0.6b', 'مرجعش');
  assert.equal(w.ctx.NovaPatch.list()[0].status, 'reverted');
});

test('زرار الرجوع: بيرجّع آخر تعديل اتعمل', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  w.ctx.NovaPatch.approve(p.id);
  assert.equal(w.data.aiBrainTier, '1.7b');
  const r = w.ctx.NovaPatch.undoLast();
  assert.equal(r.ok, true, r.why);
  assert.equal(w.data.aiBrainTier, '0.6b');
  assert.equal(w.ctx.NovaPatch.list()[0].status, 'reverted');
});

test('تعطيل أداة: بتتضاف لقايمة المنع، والرجوع بيشيلها', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose({
    kind: 'disable', target: 'search_web', why: 'الأداة بترجع نتايج فاضية وبتلخبط الرد',
    op: { tool: 'search_web' }, before: { blocked: [] }
  }).patch;
  assert.ok(p, 'الاقتراح ماتعملش');
  w.ctx.NovaPatch.approve(p.id);
  assert.deepEqual(JSON.parse(w.data.aiToolBlocked), ['search_web']);
  w.ctx.NovaPatch.revert(p.id);
  assert.deepEqual(JSON.parse(w.data.aiToolBlocked), []);
});

test('نص مهارة: بيتبدّل ويرجع', () => {
  const w = world({ aiSkills: 'النص القديم' });
  const p = w.ctx.NovaPatch.propose({
    kind: 'text', target: 'aiSkills', why: 'النص اتقطع في النسخة اللي فاتت',
    op: { key: 'aiSkills', text: 'النص الصح' }, before: { text: 'النص القديم' }
  }).patch;
  assert.ok(p, 'الاقتراح ماتعملش');
  w.ctx.NovaPatch.approve(p.id);
  assert.equal(w.data.aiSkills, 'النص الصح');
  w.ctx.NovaPatch.undoLast();
  assert.equal(w.data.aiSkills, 'النص القديم');
});

test('نص على مفتاح صوت: يترفض (الصوت في المنطقة الممنوعة)', () => {
  const w = world({ aiVoice: 'القديم' });
  const r = w.ctx.NovaPatch.propose({
    kind: 'text', target: 'aiVoice', why: 'النص اتقطع في النسخة اللي فاتت',
    op: { key: 'aiVoice', text: 'الجديد' }, before: { text: 'القديم' }
  });
  assert.equal(r.ok, false);
  assert.match(r.why, /ممنوعة/);
});

test('الشاشة: فيها اللي هيتغيّر وفيها زرارين سماح ورفض', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  const txt = w.ctx.NovaPatch.describe(p);
  assert.match(txt, /النوع: set/);
  assert.match(txt, /الهدف: aiBrainTier/);
  assert.match(txt, /قبل:/);
  assert.match(txt, /بعد:/);
  assert.match(txt, /ليه:/);
  assert.equal(w.ctx.NovaPatch.ui(p), true);
  const sheet = w.body.children[0];
  assert.equal(sheet.id, 'nvPatchSheet');
  const row = sheet.children[2];
  assert.deepEqual(row.children.map((b) => b.textContent), ['سماح', 'رفض']);
});

test('دوسة «سماح» في الشاشة هي اللي بتطبّق', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  w.ctx.NovaPatch.ui(p);
  const okBtn = w.body.children[0].children[2].children[0];
  assert.equal(w.data.aiBrainTier, '0.6b');
  okBtn.onclick();
  assert.equal(w.data.aiBrainTier, '1.7b');
});

test('دوسة «رفض» مابتغيّرش حاجة', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  w.ctx.NovaPatch.ui(p);
  const noBtn = w.body.children[0].children[2].children[1];
  noBtn.onclick();
  assert.equal(w.data.aiBrainTier, '0.6b');
  assert.equal(w.ctx.NovaPatch.list()[0].status, 'rejected');
});

test('الفتح: جلستين ناجحتين والتعديل بيبقى active', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  w.ctx.NovaPatch.approve(p.id);
  assert.equal(w.ctx.NovaPatch.list()[0].status, 'probation');
  w.ctx.NovaPatch.markBooted();
  w.ctx.NovaPatch.boot(); w.ctx.NovaPatch.markBooted();
  w.ctx.NovaPatch.boot(); w.ctx.NovaPatch.markBooted();
  assert.equal(w.ctx.NovaPatch.list()[0].status, 'active');
});

test('الفتح: جلسة ما كملتش بترجّع التعديل اللي لسه في probation', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  w.ctx.NovaPatch.approve(p.id);
  w.ctx.NovaPatch.markBooted();
  w.ctx.NovaPatch.boot();
  w.ctx.NovaPatch.boot();
  assert.equal(w.ctx.NovaPatch.list()[0].status, 'reverted');
});

test('تعديل بقى active: جلسة فاشلة مابترجّعوش (عدّى فترة الاختبار)', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  w.ctx.NovaPatch.approve(p.id);
  w.ctx.NovaPatch.markBooted();
  w.ctx.NovaPatch.boot(); w.ctx.NovaPatch.markBooted();
  w.ctx.NovaPatch.boot(); w.ctx.NovaPatch.markBooted();
  assert.equal(w.ctx.NovaPatch.list()[0].status, 'active');
  w.ctx.NovaPatch.boot();
  w.ctx.NovaPatch.boot();
  assert.equal(w.ctx.NovaPatch.list()[0].status, 'active');
});

test('الفتح بيعيد تطبيق التعديلات النشطة (بعد ما تتأكد)', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  w.ctx.NovaPatch.approve(p.id);
  /* نحاكي إعادة تحميل: القيمة رجعت لأصلها في التخزين، والتعديل لسه مسجّل */
  w.data.aiBrainTier = '0.6b';
  const recs = JSON.parse(w.data['nova.patches.v1']);
  recs[0].status = 'active';
  w.data['nova.patches.v1'] = JSON.stringify(recs);
  w.ctx.NovaPatch.boot();
  assert.equal(w.data.aiBrainTier, '1.7b');
});

test('أوامر الشات: «إيه التعديلات» و«رجّع آخر خطوة»', () => {
  const w = seeded();
  const p = w.ctx.NovaPatch.propose(good()).patch;
  w.ctx.NovaPatch.approve(p.id);
  const l = w.ctx.nvPatchCmd('ايه التعديلات');
  assert.equal(l.action, 'patches');
  assert.match(l.reply, /aiBrainTier/);
  const u = w.ctx.nvPatchCmd('رجّع آخر خطوة');
  assert.equal(u.action, 'undo');
  assert.equal(w.data.aiBrainTier, '0.6b');
});
