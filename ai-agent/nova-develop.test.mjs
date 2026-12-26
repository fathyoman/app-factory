/* «طورني» (٢٤ ديسمبر): الموكاب بقى حقيقي.
 * اللي بيتقاس: الحفظ بيفضل بعد إعادة التحميل، السجل بيقايس، الاقتراح واحد ومحدد
 * ومحلي، ومفيش أي مكالمة سحابية ولا تعديل ذاتي.
 * اللي مابيتقاسش: الشكل على الموبايل — ده بصري. */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const src = readFileSync(join(here, 'nova-develop.js'), 'utf8');

function fakeStorage() {
  const m = new Map();
  return {
    getItem: (k) => (m.has(k) ? m.get(k) : null),
    setItem: (k, v) => { m.set(k, String(v)); },
    removeItem: (k) => { m.delete(k); },
    _map: m,
  };
}

function fakeEl(tag) {
  const e = {
    tagName: tag, children: [], style: {}, className: '', id: '', textContent: '', value: '', scrollTop: 0, scrollHeight: 0,
    appendChild(c) { this.children.push(c); return c; },
    setAttribute() {}, classList: { add() {}, remove() {} }, set onclick(v) { this._onclick = v; }, get onclick() { return this._onclick; },
  };
  return e;
}

function load(storage) {
  const els = {};
  const document = {
    head: fakeEl('head'),
    body: fakeEl('body'),
    createElement: fakeEl,
    getElementById: (id) => els[id] || null,
  };
  const ctx = { window: { localStorage: storage }, document, Date, JSON, Array, String, Number, Math, console };
  ctx.window.window = ctx.window;
  vm.createContext(ctx);
  vm.runInContext(src, ctx);
  /* العناصر بتتعمل وقت build: بنحقنها للاختبار زي ما الصفحة بتعمل. */
  const dev = ctx.window.NovaDevelop;
  els.devNote = fakeEl('textarea');
  els.logArea = fakeEl('div');
  return { dev, els, document };
}

test('الملاحظة بتتحفظ على الجهاز وبيفضل بعد إعادة التحميل', () => {
  const st = fakeStorage();
  const a = load(st);
  const n = a.dev.addNote('الصوت بيقطع في شوف معايا', 1000);
  assert.ok(n, 'ماحفظش');
  const b = load(st); // إعادة تحميل التطبيق: نفس التخزين
  assert.equal(b.dev.notes().length, 1);
  assert.equal(b.dev.notes()[0].text, 'الصوت بيقطع في شوف معايا');
  assert.equal(b.dev.notes()[0].at, 1000);
});

test('نص فاضي مابيتحفظش', () => {
  const { dev } = load(fakeStorage());
  assert.equal(dev.addNote('   '), null);
  assert.equal(dev.notes().length, 0);
});

test('الاقتراح واحد ومحدد ومبني على الكلام', () => {
  const { dev } = load(fakeStorage());
  dev.addNote('الصوت المصري مش شغال');
  const s = dev.suggest(dev.notes());
  assert.ok(s && s.step, 'مفيش اقتراح');
  assert.match(s.step, /الصوت/);
  assert.equal(s.why, 'صوت');
});

test('مفيش نواقص = بيقول كده مش بيخترع', () => {
  const { dev } = load(fakeStorage());
  const s = dev.suggest([]);
  assert.match(s.step, /مفيش نواقص/);
  assert.equal(s.why, 'empty');
});

test('كل ملاحظة ليها تاريخها في السجل', () => {
  const st = fakeStorage();
  const { dev, els } = load(st);
  dev.addNote('ملاحظة أولى', 1000);
  dev.addNote('ملاحظة تانية', 2000);
  const list = dev.notes();
  assert.equal(list.length, 2);
  assert.deepEqual(list.map((x) => x.at), [1000, 2000]);
  assert.ok(els.logArea);
});

test('مفيش أي مكالمة سحابية ولا تعديل ذاتي في الملف', () => {
  assert.ok(!/fetch\s*\(/.test(src), 'فيه fetch');
  assert.ok(!/XMLHttpRequest/.test(src), 'فيه XMLHttpRequest');
  assert.ok(!/eval\s*\(|new Function/.test(src), 'فيه تنفيذ كود');
  assert.ok(!/import\s*\(/.test(src), 'فيه تحميل كود');
});

test('الصفحة متوصلة: السكربت ومدخل الدرج', () => {
  const page = readFileSync(join(here, 'index.html'), 'utf8');
  assert.ok(page.includes('<script src="nova-develop.js"></script>'), 'السكربت مش محمّل');
  assert.ok(page.includes('nvDevOpen()'), 'مفيش مدخل يفتح الصفحة');
});

/* ٢٤ ديسمبر (فتحي): «ملهاش لزمة» — الصفحة لازم تحوّل الملاحظة لطلب محدد وتتسجله بعد موافقة. */
test('الملاحظة بتتحول لطلب فيه الملف والتغيير والتحقق', () => {
  const src = readFileSync(new URL('./nova-develop.js', import.meta.url), 'utf8');
  assert.match(src, /function requestOf\(/, 'مفيش بناء لطلب منظم');
  assert.match(src, /file:/, 'الطلب مش بيحدد الملف');
  assert.match(src, /verify:/, 'الطلب مش بيحدد إزاي نتحقق');
  assert.match(src, /nova\.develop\.requests\.v1/, 'الطلب مش بيتسجل محليًا');
  assert.match(src, /confirmCard/, 'مفيش كارت موافقة قبل تسجيل الطلب');
  /* والحدود بتتقال في الصفحة نفسها. */
  assert.match(src, /مايعدّلش نفسه|مايبنيش حزمة/, 'الصفحة مش بتقول إيه المستحيل');
});

/* ٢٤ ديسمبر (فتحي): تقرير التطوير لازم يقيس، والزرار لازم يفتح مسار حقيقي. */
test('تقرير التطوير بيقيس من الجهاز والزرار بيفتح «طورني»', () => {
  const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  assert.match(page, /function nvDevFacts\(\)/, 'مفيش قياس للتقرير');
  /* الأرقام دي لازم تكون موجودة، مش جملة «النظام مستقر». */
  ['الأدوات:', 'طورني', 'الحزمة:', 'التخزين المحلي:'].forEach((k) => {
    assert.ok(page.indexOf(k) >= 0, 'القياس ناقص: ' + k);
  });
  const at = page.indexOf('تقرير تطوير|تقرير عن التطوير');
  assert.ok(at > 0, 'مفيش بوابة لتقرير التطوير');
  const block = page.slice(at, at + 900);
  assert.match(block, /NV_FACTS\.push/, 'التقرير مش بيتحط في السياق كحقائق');
  assert.match(block, /confirmCard\(/, 'مفيش زرار حقيقي');
  assert.match(block, /nvDevOpen\(\)/, 'الزرار مش بيوصل لمسار «طورني»');
  assert.ok(!/تنفيذ التطوير/.test(page), 'لسه فيه نص زرار ميت');
});

/* ٢٤ ديسمبر (فتحي): «بدل ما أدوس، خليه هو يحاول لوحده». */
test('المهلة بتعمل محاولة تانية لوحدها، والتانية بتقول السبب', () => {
  const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  assert.ok(/var NV_TURN_MAX_MS=(\d+)/.test(page), 'مفيش مهلة معروفة');
  /* ٢٦ ديسمبر: الإعادة بقت في nvTurnWatchdog (onRetry) والقرار في nvTurnStep. */
  assert.match(page, /function nvTurnWatchdog\(o\)\{/, 'مفيش إعادة محاولة تلقائية');
  const at = page.indexOf('onRetry:function(){');
  assert.ok(at > 0, 'مفيش تسجيل للمحاولة التانية');
  const block = page.slice(at, at + 600);
  assert.match(block, /__nvRetried=1/, 'مفيش تسجيل إن المحاولة اتعملت');
  const step = page.slice(page.indexOf('function nvTurnStep(s){'), page.indexOf('function nvTurnStep(s){') + 600);
  assert.match(step, /return fired>=1\?'hard':'retry';/, 'مفيش قرار إن المحاولة التانية هي الأخيرة');
  assert.match(page, /window\.__nvTurnAborted=1;/, 'الإغلاق مش بيقفل الدور');
  /* ٢٦ ديسمبر: النص بقى من nvTrySummary (العدد الحقيقي) + «اللي منعها: <السبب>»، ومفيش طلب إعادة. */
  const r = page.indexOf('nvTrySummary(');
  assert.ok(r > 0, 'رسالة الفشل النهائية مش بتحسب عدد المحاولات');
  assert.ok(page.indexOf('اللي منعها: ') > r, 'الرسالة مابتقولش السبب');
  assert.ok(page.indexOf('ابعت تاني') < 0, 'لسه فيه طلب من المستخدم يبعت تاني');
  assert.ok(page.indexOf('الرد اتأخر — ابعت تاني.') < 0, 'لسه رسالة المهلة القديمة اللي بتستنى ضغطة');
});

/* ٢٤ ديسمبر (فتحي): «طورني» التلقائية + تحليل الروتين — بكارت موافقة، وباسم صريح. */
test('الفحص عند الفتح بيقترح في كارت، وبيقول إن التنفيذ بره الجهاز', () => {
  const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  const dev = readFileSync(new URL('./nova-develop.js', import.meta.url), 'utf8');
  assert.match(dev, /function autoPropose\(/, 'مفيش فحص تلقائي');
  assert.match(dev, /function routineFacts\(/, 'مفيش تحليل روتين');
  assert.match(dev, /مفيش تحليل وهو مقفول/, 'الحد مش مذكور في تحليل الروتين');
  const at = page.indexOf('NovaDevelop.autoPropose()');
  assert.ok(at > 0, 'الصفحة مش بتنادي الفحص التلقائي');
  const block = page.slice(at, at + 1200);
  assert.match(block, /confirmCard\(/, 'الاقتراح مش في كارت موافقة');
  assert.match(block, /addRequest\(/, 'الموافقة مش بتسجل الطلب');
  assert.match(block, /التنفيذ والبناء بره الجهاز/, 'الصفحة مش بتقول إن التنفيذ بره الجهاز');
  assert.match(block, /nvDevAutoSaid/, 'مفيش منع تكرار نفس الاقتراح كل فتحة');
  /* اسم صريح: مفيش «مساعد استباقي». */
  assert.ok(page.indexOf('المساعد الاستباقي') < 0, 'لسه فيه اسم بيوعد بأكتر من الواقع');
  assert.match(page, /المنبه نفسه مش هيشغّل أداة/, 'حد التذكيرات مش مذكور');
});
