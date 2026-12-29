// سويتش الحجم: الاختيار بيفضل على اللي دُست عليه بعد الريفريش، والصفوف ما بتتحركش.
//
// اللي بيتقاس: مصدر الاختيار (المحفوظ قبل أي حاجة)، إن الترتيب ما بيتغيّرش بالاختيار، والسطر اللي
// بيقول «بيرد دلوقتي مين»، وإن الصف المختار بيتعلّم «on» حتى لو ملفه مش نازل.
// اللي مابيتقاسش: الرندر الحقيقي في الويب فيو (محتاج جهاز).
//
// التشغيل: node --test ai-agent/brain-tier-choice.test.mjs
// على الملف المنشور: node ai-agent/brain-tier-choice.test.mjs /tmp/out/nova-web.html
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(process.argv[2] || new URL('./index.html', import.meta.url), 'utf8');

const START = '/* ===== اختيار الحجم: مصدر واحد للحقيقة =====';
const END = '/* ===== نهاية اختيار الحجم ===== */';

function block() {
  const a = page.indexOf(START);
  const b = page.indexOf(END);
  assert.ok(a > 0 && b > a, 'مقطع اختيار الحجم مش موجود في الصفحة');
  return page.slice(a, b);
}

/* الدالة بالاسم، بالأقواس المتوازنة (زي باقي تستات الصفحة). */
function fn(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' مش موجودة');
  let d = 0;
  let i = page.indexOf('{', at);
  for (; i < page.length; i++) {
    if (page[i] === '{') d++;
    else if (page[i] === '}') { d--; if (d === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

const TIERS = [
  { tier: '4b', label: 'قوي', model: 'Qwen3-4B-Instruct-2507', sizeLabel: '2.50 جيجا', ramLabel: '6.00 جيجا', bytes: 2497281120, installed: false, ramVerdict: 'short', diskFits: true },
  { tier: '1.7b', label: 'متوسط', model: 'Qwen3-1.7B', sizeLabel: '1.11 جيجا', ramLabel: '2.20 جيجا', bytes: 1107409472, installed: true, ramVerdict: 'fits', diskFits: true },
  { tier: '0.6b', label: 'خفيف', model: 'Qwen3-0.6B', sizeLabel: '397 ميجا', ramLabel: '900 ميجا', bytes: 396705472, installed: true, ramVerdict: 'fits', diskFits: true }
];

function world(store) {
  const data = Object.assign({}, store || {});
  const ctx = {
    console: { log() {} },
    JSON, String, Number, Math,
    localStorage: {
      _d: data,
      getItem(k) { return Object.prototype.hasOwnProperty.call(this._d, k) ? this._d[k] : null; },
      setItem(k, v) { this._d[k] = String(v); },
      removeItem(k) { delete this._d[k]; }
    }
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(block() + '\n' + fn('brainTierRow') + '\n' + fn('catB') + '\n' + fn('catRaw') + '\n' + fn('catModelById'), ctx);
  return { ctx, data };
}

const status = (over) => Object.assign({ tier: '1.7b', runTier: '1.7b', runTierLabel: 'متوسط', tiers: TIERS.map((t) => Object.assign({}, t)) }, over || {});

test('بعد الدوس على حجم تاني والريفريش، السويتش بيفضل عليه', () => {
  const w = world({ aiBrainTier: '1.7b' });
  assert.equal(w.ctx.brainSelTier(status()), '1.7b');
  /* «الدوسة»: brainPick بيكتب الاختيار قبل أي setTier. */
  w.ctx.localStorage.setItem('aiBrainTier', '4b');
  assert.equal(w.ctx.brainSelTier(status()), '4b');
});

test('الاختيار المحفوظ بيسبق أي قيمة جاية من الجسر', () => {
  const w = world({ aiBrainTier: '0.6b' });
  assert.equal(w.ctx.brainSelTier(status({ tierPinned: '4b' })), '0.6b');
});

test('جسر بيبعت اختياره هو: بنقبله بس لما مفيش اختيار محفوظ', () => {
  const w = world({});
  assert.equal(w.ctx.brainSelTier(status({ tierPinned: '4b' })), '4b');
});

test('مفيش اختيار ومفيش جسر: auto مش أول حجم في القايمة', () => {
  const w = world({});
  assert.equal(w.ctx.brainSelTier(status()), 'auto');
});

test('الترتيب ما بيتغيّرش بالاختيار: نفس الصفوف بنفس الترتيب مهما كان المختار', () => {
  const w = world({});
  const order = (sel) => w.ctx.brainOrder(TIERS).map((t) => t.tier).join(',');
  assert.equal(order('1.7b'), '4b,1.7b,0.6b');
  assert.equal(order('0.6b'), '4b,1.7b,0.6b');
  assert.equal(order('auto'), '4b,1.7b,0.6b');
});

test('اسم واحد في السطر: المختار، واللي مش من الستة بيتقال عليه قديم', () => {
  /* ٢٩ ديسمبر (فتحي): «سطر المختار بيعرض اسم غير المعرّف — لازم يبقوا نفس الموديل».
     الاختيار القديم (مستوى مش من الستة) بيتقال عليه قديم، ومفيش اسم موديل تاني في السطر. */
  const w = world({ aiBrainTier: '4b' });
  const line = w.ctx.brainNowLine(status(), '4b');
  assert.match(line, /المختار: قوي/);
  assert.match(line, /قديم، مش من الستة/);
  assert.doesNotMatch(line, /بيرد دلوقتي/, 'لسه فيه اسم تاني في السطر');
  assert.doesNotMatch(line, /متوسط/, 'اسم اللي بيرد لسه بيدخل السطر');
});

test('المختار من الستة: السطر بيسميه باسمه ومش بيقول قديم', () => {
  const w = world({ aiBrainTier: 'cat:gemma-3-4b' });
  w.ctx.NovaCatalog = { allModels: () => [{ id: 'gemma-3-4b', name: 'Gemma 3 4B' }], shownIds: () => ['gemma-3-4b'] };
  const line = w.ctx.brainNowLine(status(), 'cat:gemma-3-4b');
  assert.match(line, /المختار: Gemma 3 4B/);
  assert.doesNotMatch(line, /قديم/);
  assert.doesNotMatch(line, /متوسط/);
});

test('الصف المختار بيتعلّم «on» حتى لو ملفه مش نازل', () => {
  const w = world({});
  const row = w.ctx.brainTierRow(TIERS[0], '4b', '1.7b');
  assert.match(row, /class="sw on"/);
  assert.match(row, /مختار/);
  assert.match(row, /مش نازل/);
});

test('الصف اللي مش مختار مالوش علامة، حتى لو هو اللي بيرد', () => {
  const w = world({});
  const row = w.ctx.brainTierRow(TIERS[1], '4b', '1.7b');
  assert.doesNotMatch(row, /class="sw on"/);
  /* ٢٧ ديسمبر: «شغال دلوقتي» بقت مقصورة على المختار. الصف اللي المحرك شغّال عليه ومش
     مختار بيقول كده بالحرف — عشان مايبانش إن فيه اختيارين. */
  assert.match(row, /المحرك شغّال على ده دلوقتي، بس مش هو المختار/);
});

test('الصفحة مابقتش بترتّب صفوف بالاختيار، والقايمة مابقتش جاية من الجسر', () => {
  /* ٢٩ ديسمبر: صفوف المستويات اتشالت من الشاشة، فمفيش ترتيب بالاختيار أصلًا.
     القايمة الوحيدة هي الستة، وترتيبها جاي من الكتالوج. */
  assert.doesNotMatch(page, /NovaTiers\.sort\(/);
  assert.doesNotMatch(page, /brainOrder\(j\.tiers\)/, 'الصفحة لسه بترسم صفوف الجسر');
  assert.match(page, /brainAllRender\(v\)/, 'القايمة مش جاية من الكتالوج');
});
