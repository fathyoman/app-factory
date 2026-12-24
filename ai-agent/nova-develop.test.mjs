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
