// المرحلة أ: نوفا تقرا كودها (فهرس + find/slice/block + تشخيص النطاق) بلا تعديل أي حاجة.
//
// اللي بيتقاس: الفهرس بيتولّد من نص الصفحة نفسها، find بيرجّع السطر الصح، slice بيمشي على الحد،
// والتشخيص بيلاقي «دالة جوه IIFE بتتنادى من بلوك تاني» بالاسم والسطرين (١٠ حالات)، والسطر في
// الشات بيقول السبب. اللي مابيتقاسش: الرندر الحقيقي في الويب فيو (محتاج جهاز).
//
// التشغيل: node --test ai-agent/nova-code.test.mjs
// على الملف المنشور: node ai-agent/nova-code.test.mjs /tmp/out/nova-web.html
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const pagePath = process.argv[2] || new URL('./index.html', import.meta.url);
const page = readFileSync(pagePath, 'utf8');
const pageLines = page.split('\n');

const START = '/* ===== نوفا تقرا كودها';
const END = '/* ===== نهاية نوفا تقرا كودها ===== */';

function block() {
  const a = page.indexOf(START);
  const b = page.indexOf(END);
  assert.ok(a > 0 && b > a, 'بلوك نوفا تقرا كودها مش موجود');
  return page.slice(a, b);
}

/* مطبّع النص زي nvProjNorm في الصفحة (التشكيل بيتشال، أ←ا، ى←ي، ة←ه، غير الحروف ← مسافة). */
function norm(x) {
  return String(x == null ? '' : x).toLowerCase()
    .replace(/[\u064B-\u0652\u0670]/g, '')
    .replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').replace(/ة/g, 'ه')
    .replace(/[^\p{L}\p{N}\s]/gu, ' ').replace(/\s+/g, ' ').trim();
}

function world(text, store) {
  const data = Object.assign({}, store || {});
  const ctx = {
    console: { log() {} },
    JSON, String, Number, Math,
    document: { documentElement: { outerHTML: text } },
    localStorage: {
      _d: data,
      getItem(k) { return Object.prototype.hasOwnProperty.call(this._d, k) ? this._d[k] : null; },
      setItem(k, v) { this._d[k] = String(v); },
      removeItem(k) { delete this._d[k]; }
    },
    nvProjNorm: norm,
    /* سجل التشخيص: تقرير فحص الكود بيتكتب هنا، والشات بياخد سطر واحد. */
    DG: { buf: [], add(k, m) { this.buf.push({ k, m: String(m) }); } }
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(block(), ctx);
  return { ctx, data };
}

const real = () => world(page);

/* صفحة صغيرة بنفس الشكل اللي كسر الصوت: التعريف جوه (function(){…})() والنداء من بلوك تاني. */
function twoBlocks(defName, callName) {
  return [
    '<html><body>',
    '<script>',
    'var a=1;',
    callName + '();',
    '</script>',
    '<script>',
    '(function(){',
    '  function ' + defName + '(x){ return x+1; }',
    '})();',
    '</script>',
    '</body></html>'
  ].join('\n');
}

test('الفهرس بيتولّد من نص الصفحة: دوال وبلوكات وأرقام', () => {
  const w = real();
  const st = w.ctx.NovaCode.stats();
  assert.ok(st.blocks >= 20, 'عدد البلوكات قليل: ' + st.blocks);
  assert.ok(st.functions > 500, 'عدد الدوال قليل: ' + st.functions);
  assert.ok(st.editable > 0 && st.inIife > 0, 'التقسيم مش منطقي');
  assert.equal(st.chars, page.length);
});

test('find بيرجّع السطر الصح للدالة (مطابقة بالحرف)', () => {
  const w = real();
  const at = pageLines.findIndex((l) => /^function nvTurnPrompt\(/.test(l));
  assert.ok(at > 0, 'nvTurnPrompt مش في الصفحة');
  const hits = w.ctx.NovaCode.find('nvTurnPrompt');
  assert.ok(hits.length >= 1);
  assert.equal(hits[0].name, 'nvTurnPrompt');
  assert.equal(hits[0].line, at + 1);
});

test('find بيعرف الدالة اللي جوه IIFE ويقول إنها ملفوفة', () => {
  const w = real();
  const hits = w.ctx.NovaCode.find('nvArzActive');
  assert.ok(hits.length >= 1, 'nvArzActive مش موجودة');
  assert.equal(hits[0].iife, true);
});

test('find مش بيرجّع أكتر من ٥ نتايج', () => {
  const w = real();
  assert.ok(w.ctx.NovaCode.find('nv').length <= 5);
});

test('اسم مش موجود: find بيرجّع فاضي، مش بيخترع', () => {
  const w = real();
  assert.equal(w.ctx.NovaCode.find('nvDefinitelyNotHere_9x').length, 0);
});

test('slice بيرجّع نص الدالة ومابيعدّيش الحد', () => {
  const w = real();
  const body = w.ctx.NovaCode.slice('nvTurnPrompt', { maxLines: 5, maxChars: 400 });
  assert.match(body, /^function nvTurnPrompt\(/);
  assert.ok(body.length <= 400 + 40, 'الحد اتعدّى: ' + body.length);
  assert.ok(body.split('\n').length <= 5 + 1);
});

test('block بيرجّع حدود البلوك الصح', () => {
  const w = real();
  const hits = w.ctx.NovaCode.find('nvTurnPrompt');
  const b = w.ctx.NovaCode.block(hits[0].block);
  assert.ok(b && b.from > 0 && b.to > b.from);
  assert.ok(hits[0].line > b.from && hits[0].line < b.to, 'سطر الدالة برّه حدود البلوك');
});

test('التشخيص: ١٠ حالات نطاق مكسور، كلها بالاسم والسطرين', () => {
  const names = ['nvAlpha', 'nvBeta', 'nvGamma', 'nvDelta', 'nvEpsilon', 'nvZeta', 'nvEta', 'nvTheta', 'nvIota', 'nvKappa'];
  for (const name of names) {
    const text = twoBlocks(name, name);
    const w = world(text);
    const d = w.ctx.NovaCode.diagnose('ReferenceError: ' + name + ' is not defined');
    assert.ok(d, name + ': مفيش تشخيص');
    assert.equal(d.known, true, name + ': مش معروفة');
    assert.equal(d.hole, true, name + ': النطاق مش متشخّص');
    assert.equal(d.line, 8, name + ': سطر التعريف غلط');
    assert.equal(d.callLine, 4, name + ': سطر النداء غلط');
    assert.match(d.reason, /النطاق مكسور/);
    assert.match(d.fix, new RegExp('window\\.' + name + '=' + name));
  }
});

test('التشخيص: الاسم المنشور على window مش نطاق مكسور', () => {
  const text = [
    '<html><body>',
    '<script>',
    'nvPub();',
    '</script>',
    '<script>',
    '(function(){',
    '  function nvPub(){ return 1; }',
    '  window.nvPub=nvPub;',
    '})();',
    '</script>',
    '</body></html>'
  ].join('\n');
  const w = world(text);
  const d = w.ctx.NovaCode.diagnose('ReferenceError: nvPub is not defined');
  assert.equal(d.known, true);
  assert.equal(d.hole, false);
  assert.equal(d.exported, true);
  assert.equal(d.fix, null);
});

test('التشخيص: اسم مش في الصفحة خالص بيقول كده', () => {
  const w = real();
  const d = w.ctx.NovaCode.diagnose('ReferenceError: notInThisPage_zz is not defined');
  assert.equal(d.known, false);
  assert.match(d.reason, /مش معرّفة في الصفحة/);
});

test('التشخيص: نص مالوش علاقة بيرجّع null مش تخمين', () => {
  const w = real();
  assert.equal(w.ctx.NovaCode.diagnose('NetworkError: failed to fetch'), null);
});

test('الصفحة الحالية: مفيش ثقب مؤكد، والمشتبه فيه بيتقال إنه مش مؤكد', () => {
  const w = real();
  const holes = w.ctx.NovaCode.scopeHoles();
  /* المشتبه فيه مسموح: اسم زي vsEl معرّف كمان في ملف JS خارجي، والجهاز مش بيقرا الملفات دي.
     المؤكد هو اللي بيظهر في السجل، وساعتها diagnose بيقول hole=true. */
  assert.ok(holes.length <= 5, 'عدد المشتبه فيهم كبير: ' + holes.length);
  for (const h of holes) { assert.ok(h.name && h.defLine && h.callLine); }
  const rep = w.ctx.NovaCode.reportLog();
  if (holes.length) { assert.match(rep, /مش مؤكد/); }
});

test('«إيه المشكلة في السجل؟»: الاسم والسطرين في السجل، والشات سطر واحد', () => {
  const log = JSON.stringify([{ t: Date.now(), k: 'err', m: 'ReferenceError: nvGhost is not defined' }]);
  const w = world(twoBlocks('nvGhost', 'nvGhost'), { aiNvLog: log });
  const r = w.ctx.nvCodeCmd('إيه المشكلة في السجل؟');
  assert.ok(r, 'الأمر ماتعرفش');
  assert.equal(r.action, 'log');
  const logged = w.ctx.DG.buf.map((x) => x.m).join('\n');
  assert.match(logged, /nvGhost/);
  assert.match(logged, /سطر 8/);
  assert.match(logged, /سطر 4/);
  assert.ok(!r.reply.includes('\n'), 'التقرير رجع في الشات: ' + r.reply);
});

test('سجل فاضي: بيقول فاضي مش بيسكت (في السجل وفي سطر الشات)', () => {
  const w = real();
  const r = w.ctx.nvCodeCmd('افحص السجل');
  assert.equal(r.action, 'log');
  assert.match(r.reply, /مفيش أخطاء مسجّلة/);
  assert.match(w.ctx.DG.buf.map((x) => x.m).join('\n'), /مفيش أخطاء مسجّلة/);
});

test('«فين دالة X»: السطر ونص الدالة في السجل، والشات سطر واحد', () => {
  const w = real();
  const r = w.ctx.nvCodeCmd('فين دالة nvTurnPrompt');
  assert.ok(r);
  assert.equal(r.action, 'find');
  assert.match(r.reply, /nvTurnPrompt/);
  assert.match(r.reply, /سطر \d+/);
  assert.ok(!r.reply.includes('\n'), 'نص الدالة رجع في الشات');
  assert.match(w.ctx.DG.buf.map((x) => x.m).join('\n'), /function nvTurnPrompt\(/);
});

test('سطر الشات: كلام عادي مابيتخطّفش من الراوتر', () => {
  const w = real();
  assert.equal(w.ctx.nvCodeCmd('اعمل لي قهوة'), null);
  assert.equal(w.ctx.nvCodeCmd('نزّل المتوسط'), null);
});


/* ===== الاسم المتكرّر: معزول ولا متعارض (٢٢ ديسمبر) =====
 * البلوك اللي بيبدأ بتعليق ثم (function(){…})() كان بيتقرا «عام»، فـbuild بتاعة nvThemeJs طلعت
 * تعريف عام رابع. الحقيقة إنهم معزولين. القاعدة: تعريفات في بلوكات ملفوفة مابيتعارضوش، والتعارض
 * العام لازم يتأكد من window. */

function pageOf(blocks) {
  return ['<html><body>', ...blocks, '</body></html>'].join('\n');
}

test('بلوك بيبدأ بتعليق ثم IIFE بيتقرا ملفوف (مش عام)', () => {
  const w = world(pageOf([
    '<script>',
    '/* تعليق في أول البلوك */',
    '(function(){',
    '  function build(){ return 1; }',
    '  window.a=build;',
    '})();',
    '</script>'
  ]));
  const hits = w.ctx.NovaCode.find('build');
  assert.equal(hits.length, 1);
  assert.equal(hits[0].iife, true, 'البلوك الملفوف اتقرا عام');
});

test('تعريفين بنفس الاسم في بلوكين ملفوفين: مفيش تعارض', () => {
  const w = world(pageOf([
    '<script>',
    '(function(){',
    '  function build(){ return 1; }',
    '  window.a=build;',
    '})();',
    '</script>',
    '<script>',
    '(function(){',
    '  function build(id){ return 2; }',
    '})();',
    '</script>'
  ]));
  const b = w.ctx.NovaCode.bindings('build');
  assert.equal(b.count, 2);
  assert.equal(b.collision, false, 'اتقال تعارض وهما معزولين');
  assert.equal(b.onWindow, false);
});

test('تعريفين في بلوكين عامّين + نسخة على window: تعارض مؤكد واللي شغال الأخير', () => {
  const w = world(pageOf([
    '<script>',
    'function build(){ return 1; }',
    '</script>',
    '<script>',
    'function build(){ return 2; }',
    '</script>'
  ]));
  w.ctx.build = function build(){ return 2; };
  const b = w.ctx.NovaCode.bindings('build');
  assert.equal(b.count, 2);
  assert.equal(b.onWindow, true);
  assert.equal(b.collision, true, 'تعارض حقيقي ومحصلش تأكيد');
  assert.equal(b.winner, b.defs[1].line);
  assert.equal(w.ctx.NovaCode.live('build').line, b.defs[1].line, 'live مالقاش النسخة الشغالة');
});

test('تعريف جوّه دالة تانية: بيتشاف في القراءة، ومابيتقالش إنه تعارض من غير دليل', () => {
  const w = world(pageOf([
    '<script>',
    'function outer(){',
    '  function paint(){ return 1; }',
    '  return paint();',
    '}',
    'function paint(){ return 2; }',
    '</script>'
  ]));
  const b = w.ctx.NovaCode.bindings('paint');
  assert.equal(b.count, 2, 'القراءة ماشافتش التعريفين');
  assert.equal(b.onWindow, false);
  assert.equal(b.collision, false, 'اتقال تعارض ومفيش نسخة عامة تثبته');
  const rep = w.ctx.NovaCode.reportLog();
  assert.match(rep, /مش محتاجين مراجعة/);
  assert.doesNotMatch(rep, /ده تعارض حقيقي/);
  assert.doesNotMatch(rep, /\(عام\)/, 'الرد لسه بيقول «عام» على تعريف في بلوك مفتوح');
});

test('الصفحة الحقيقية: build أربع تعريفات ومفيش تعارض بينهم', () => {
  const w = real();
  const b = w.ctx.NovaCode.bindings('build');
  assert.equal(b.count, 4, 'عدد تعريفات build اتغيّر: ' + b.count);
  assert.equal(b.collision, false, 'الصفحة الحقيقية اتقال فيها تعارض على build');
  assert.equal(w.ctx.NovaCode.live('build').type, 'undefined', 'build مش المفروض تكون على window');
});

test('تقرير السجل بيقول «مفيش تعارض مؤكد» بدل ما يدّعي إلغاء', () => {
  const w = world(pageOf([
    '<script>',
    '(function(){',
    '  function build(){ return 1; }',
    '})();',
    '</script>',
    '<script>',
    '(function(){',
    '  function build(id){ return 2; }',
    '})();',
    '</script>'
  ]));
  const rep = w.ctx.NovaCode.reportLog();
  assert.equal(rep.split('\n').length, 2, 'الرد النضيف لازم يكون سطرين: ' + rep);
  assert.doesNotMatch(rep, /build/, 'الجرد مالوش لازمة في رد «فيه مشكلة؟»');
  assert.match(rep, /مش محتاجين مراجعة/);
  /* ممنوع التناقض: «عام» على تعريف + «مفيش نسخة على window» في نفس السطر. */
  assert.doesNotMatch(rep, /بلوك مفتوح\)[^\n]*مفيش نسخة على window/);
});

test('الاسم المتكرّر بيتوصف بحالته في السجل مش بإلغاء', () => {
  const w = world(pageOf([
    '<script>',
    '/* تعليق */',
    '(function(){',
    '  function paint(){ return 1; }',
    '})();',
    '</script>',
    '<script>',
    '(function(){',
    '  function paint(x){ return x; }',
    '})();',
    '</script>'
  ]));
  const r = w.ctx.nvCodeCmd('فين دالة paint');
  assert.equal(r.action, 'find');
  const logged = w.ctx.DG.buf.map((x) => x.m).join('\n');
  assert.match(logged, /متعرّف 2 مرات/);
  assert.match(logged, /مفيش تعارض/);
  assert.doesNotMatch(logged, /بيشتغل سطر/);
});

test('تعارض في نفس النطاق: بيتقال في سطر المتكرّرين، والرد يفضل سطرين', () => {
  const w = world(pageOf([
    '<script>',
    'function build(){ return 1; }',
    '</script>',
    '<script>',
    'function build(){ return 2; }',
    '</script>'
  ]));
  w.ctx.build = function build(){ return 2; };
  const rep = w.ctx.NovaCode.reportLog();
  assert.equal(rep.split('\n').length, 2, 'الرد لازم يفضل سطرين: ' + rep);
  assert.match(rep, /متعارض في نفس النطاق/);
  assert.match(rep, /اللي بيشتغل سطر/);
  assert.match(rep, /أرقام السطور من الصفحة الشغالة/);
});

test('لما فيه عطل حقيقي (اسم بيتنادى من برّه بلوكه): التفصيل الأول', () => {
  const w = world(pageOf([
    '<script>',
    'boom();',
    '</script>',
    '<script>',
    '(function(){',
    '  function boom(){ return 1; }',
    '})();',
    '</script>'
  ]));
  const rep = w.ctx.NovaCode.reportLog();
  assert.match(rep, /اسم معرّف جوه بلوك ملفوف/);
  assert.match(rep, /boom/);
  assert.ok(rep.split('\n').length >= 2);
  assert.match(rep, /أرقام السطور من الصفحة الشغالة/);
});

test('سؤال «الأسماء المتكررة»: الجرد كامل في السجل، والشات سطر واحد', () => {
  const w = real();
  const r = w.ctx.nvCodeCmd('الأسماء المتكررة');
  assert.ok(r, 'السؤال ماتعرفش');
  assert.equal(r.action, 'dups');
  const logged = w.ctx.DG.buf.map((x) => x.m).join('\n');
  assert.match(logged, /أسماء متكرّرة في الصفحة/);
  assert.match(logged, /build/);
  assert.ok(!r.reply.includes('\n'), 'الجرد رجع في الشات');
});

/* ٢٦ ديسمبر (بوابة v150): «فين دالة send» ردّ «دالة allowsCloudSend» — والدالة send موجودة،
   بس الفهرس ماكانش بيقرا `async function`. المطابق بالحرف هو الجواب. */
test('«فين دالة send»: المطابق بالحرف هو الجواب مش أقرب اسم جزئي', () => {
  const w = real();
  const r = w.ctx.nvCodeCmd('فين دالة send');
  assert.ok(r);
  assert.equal(r.action, 'find');
  assert.match(r.reply, /دالة send: سطر \d+/);
  assert.doesNotMatch(r.reply, /allowsCloudSend/);
});

test('اسم مالوش مطابق بالحرف: الرد يقول مفيش مطابق ويسمّي القريب', () => {
  const w = real();
  const r = w.ctx.nvCodeCmd('فين دالة CloudSend');
  assert.ok(r);
  assert.equal(r.action, 'find');
  assert.match(r.reply, /مفيش دالة بالاسم ده — أقرب حاجة/);
  assert.doesNotMatch(r.reply, /دالة CloudSend: سطر/);
});
