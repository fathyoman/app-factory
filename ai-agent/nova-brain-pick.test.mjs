// اختيار الموديل: «متختار» حاجة و«متشغّل» حاجة تانية.
//
// اللي بيتقاس: المفتاح بيعكس الاختيار المحفوظ (مش الحجم اللي المحرك قدر يشغّله)، الاختيار بيفضل
// بعد رفض التشغيل، والرسالة بتقول السبب والبديل بدل «الموديل ماتغيّرش».
// اللي مابيتقاسش: تشغيل الموديل فعلًا على الجهاز (محتاج موبايل).
//
// التشغيل: node --test ai-agent/nova-brain-pick.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function sliceFn(name) {
  let at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'مش لاقي الدالة ' + name);
  if (page.slice(at - 6, at) === 'async ') { at -= 6; }
  let i = page.indexOf('{', at);
  let depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

const TIERS = [
  { tier: 'power', label: 'قوي', model: 'Qwen3-4B-Instruct-2507', bytes: 2497281120, sizeLabel: '2.50 جيجا', ramLabel: '6.00 جيجا', diskLabel: '5.00 جيجا', ramVerdict: 'short', diskFits: true, installed: false },
  { tier: 'medium', label: 'متوسط', model: 'Qwen3-1.7B', bytes: 1107409472, sizeLabel: '1.11 جيجا', ramLabel: '2.20 جيجا', diskLabel: '1.80 جيجا', ramVerdict: 'short', diskFits: true, installed: false },
  { tier: 'small', label: 'خفيف', model: 'Qwen3-0.6B', bytes: 396705472, sizeLabel: '397 ميجا', ramLabel: '900 ميجا', diskLabel: '700 ميجا', ramVerdict: 'fits', diskFits: true, installed: true }
];

function world(opts) {
  opts = opts || {};
  const said = [];
  const store = Object.assign({}, opts.store || {});
  const status = Object.assign({
    tier: 'small', runTier: 'small', runTierLabel: 'خفيف', tierModel: 'Qwen3-0.6B',
    tiers: TIERS, availRamMb: 2135, totalMemMb: 6132, freeDiskMb: 14775, ramVerdict: 'short',
    needRamLabel: '6.00 جيجا', diskFits: true, sizeLabel: '2.50 جيجا', needDiskLabel: '5.00 جيجا'
  }, opts.status || {});
  const bridge = {
    setTier(t) { store.aiBrainTier = String(t); },
    statusJson() { return JSON.stringify(status); }
  };
  const ctx = {
    console: { log() {} },
    Date, Math, JSON, setTimeout, clearTimeout, parseInt, parseFloat,
    localStorage: {
      getItem: (k) => (Object.prototype.hasOwnProperty.call(store, k) ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: (k) => { delete store[k]; }
    },
    nvSay(t) { said.push(String(t)); },
    document: { getElementById: () => null },
    brainLast: null
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  ctx.NovaBrain = bridge;
  vm.createContext(ctx);
  vm.runInContext(
    'var brainLast=null;\n'
      + sliceFn('brainB') + '\n' + sliceFn('brainSelTier') + '\n' + sliceFn('brainSmallestFit') + '\n'
      + sliceFn('brainTierRow') + '\n' + sliceFn('brainTierInfo') + '\n' + sliceFn('brainPick'),
    ctx
  );
  ctx.brainRefresh = () => { ctx.brainLast = JSON.parse(bridge.statusJson()); };
  return { ctx, store, said, status, run: (code) => vm.runInContext(code, ctx) };
}

test('المفتاح بيعكس الاختيار المحفوظ مش الحجم الشغال', () => {
  const w = world({ store: { aiBrainTier: 'power' } });
  assert.equal(w.run('brainSelTier({tier:"small"})'), 'power');
  assert.equal(w.run('brainSelTier({tier:"small",tierPinned:"power"})'), 'power');
  assert.equal(w.run('brainSelTier({tier:"small"})'), 'power');
});

test('صف المختار مفتوح حتى لو المحرك شغّال حاجة تانية', () => {
  const w = world({ store: { aiBrainTier: 'power' } });
  const row = w.run('brainTierRow(' + JSON.stringify(TIERS[0]) + ',"power","small")');
  assert.match(row, /class="sw on"/, 'المفتاح مش مفتوح على الاختيار');
  assert.match(row, /مختار/);
  const run = w.run('brainTierRow(' + JSON.stringify(TIERS[2]) + ',"power","small")');
  assert.match(run, /شغال دلوقتي/);
});

test('رفض التشغيل مابيرجّعش المفتاح: الاختيار بيفضل بعد إعادة الفتح', async () => {
  const w = world({ store: {} });
  w.run('brainPick("power")');
  await new Promise((r) => setTimeout(r, 400)); /* brainPick بيسأل المحرك بعد 250 مللي */
  assert.equal(w.store.aiBrainTier, 'power', 'الاختيار ماحصلش');
  assert.ok(w.said.some((t) => /اختيارك اتحفظ: power/.test(t)), 'الرسالة مابتقولش إن الاختيار اتحفظ');
  assert.ok(!w.said.some((t) => /ماتغيّرش/.test(t)), 'لسه بيقول «الموديل ماتغيّرش» كأن اللمسة ضاعت');
  /* بعد «إعادة الفتح»: نفس الستور، الشاشة بتبني من جديد */
  assert.equal(w.run('brainSelTier(brainLast||{})'), 'power');
});

test('الرسالة بتقول البديل اللي يشتغل فعلًا', async () => {
  const w = world({ store: {} });
  w.run('brainPick("power")');
  await new Promise((r) => setTimeout(r, 400));
  const msg = w.said.join('\n');
  assert.match(msg, /أصغر حجم يشتغل عندك/);
  assert.match(msg, /Qwen3-0\.6B/);
  assert.match(msg, /خفيف/);
});

test('أصغر حجم يشتغل: بيختار الأصغر اللي الرام بتاعته مكفية', () => {
  const w = world({});
  const t = w.run('brainSmallestFit({tiers:' + JSON.stringify(TIERS) + '})');
  assert.equal(t.tier, 'small');
});

test('الاختيار على auto: مفيش صف مفتوح', () => {
  const w = world({ store: {} });
  assert.equal(w.run('brainSelTier({tier:"small"})'), 'auto');
  const row = w.run('brainTierRow(' + JSON.stringify(TIERS[2]) + ',"auto","small")');
  assert.ok(!/class="sw on"/.test(row), 'فيه صف مفتوح والاختيار auto');
});
