/* اختيار واحد، ومصدره واحد: الجسر.
 *
 * ٢٨ ديسمبر: عيب «المفتاحين» طلع من إن الاختيار ليه كاتبين — الصفحة بتكتب
 * aiBrainTier، والنيتف بيكتب tierOverride (وأمر الشات «نزّلي أحسن موديل» بيمر
 * على ModelSelf.tune → setTierOverride من غير ما يقول للصفحة). فالاتنين يختلفوا
 * والشاشة تعرض اختيار والتليفون يشتغل على اختيار تاني.
 *
 * القاعدة اللي الملف ده بيحرسها: الجسر هو الحقيقة، والتخزين بيتبعه كل ما الحالة
 * تيجي منه. و«المختار» و«اللي بيرد» سطرين منفصلين، مش سطر واحد مدموج.
 *
 * Run: node --test ai-agent/nova-tier-truth.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { sliceFn } from './page-test-harness.mjs';

const TIERS = [
  { tier: '4b', label: 'قوي', model: 'Qwen3-4B', sizeLabel: '2.3 جيجا', ramLabel: '2.5 جيجا', diskLabel: '2.4 جيجا', diskFits: true, ramVerdict: 'fits', installed: true },
  { tier: '1.7b', label: 'متوسط', model: 'Qwen3-1.7B', sizeLabel: '1.1 جيجا', ramLabel: '1.2 جيجا', diskLabel: '1.2 جيجا', diskFits: true, ramVerdict: 'fits', installed: true },
];

function status(extra) {
  return Object.assign({
    tier: '1.7b', tiers: TIERS, state: 'ABSENT', fileBytes: 0, ready: false,
    engineReady: false, diskFits: true, freeDiskMb: 9000, availRamMb: 3000, totalMemMb: 6000,
    runTier: '1.7b', runTierLabel: 'متوسط', tierAuto: false,
  }, extra || {});
}

/* بيئة الصفحة: localStorage حقيقي، DOM فاضي (كل عنصر null)، وجسر مزيّف بيرجّع الحالة اللي بنحددها. */
function screen(store, json) {
  const writes = [];
  const ctx = {
    console: { log() {} },
    JSON, String, Number, isFinite, Date,
    localStorage: {
      getItem: (k) => (Object.prototype.hasOwnProperty.call(store, k) ? store[k] : null),
      setItem: (k, v) => { writes.push([k, String(v)]); store[k] = String(v); },
      removeItem: (k) => { delete store[k]; },
    },
    document: { getElementById: () => null, createElement: () => ({ style: {}, setAttribute() {}, appendChild() {} }) },
    setTimeout: () => 0,
    clearTimeout: () => {},
    DG: { add() {} },
    nvSay() {},
    dbgFacts: null,
    brainLast: null,
    __catMsgStore: {},
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  const code = ['brainB', 'brainClean', 'brainHuman', 'nvBrainSel', 'nvBrainSetSel', 'nvBrainRevert',
    'nvBrainSelName', 'nvCatSelName', 'brainSelTier', 'brainOrder', 'brainNowLine', 'brainSmallestFit',
    'brainTierInfo', 'nvBridgeChosen', 'nvRepaintAll', 'nvSelRollback', 'nvTierReconcile', 'brainStuck', 'brainRefresh', 'catB']
    .map((n) => sliceFn(n)).join('\n');
  vm.createContext(ctx);
  ctx.NovaBrain = { statusJson: () => JSON.stringify(json) };
  vm.runInContext(code, ctx);
  return { ctx, store, writes };
}

test('الجسر مختار موديل كتالوج والشاشة على التلقائي — الشاشة تتبعه', () => {
  const store = {};
  const h = screen(store, status({
    tierAuto: false, runTier: 'cat:gemma-3-270m',
    catalog: { id: 'gemma-3-270m', label: 'Gemma 3 270M', tier: 'cat:gemma-3-270m', installed: true, chosen: true },
  }));
  h.ctx.brainRefresh();
  assert.equal(store.aiBrainTier, 'cat:gemma-3-270m', 'التخزين ماطابقش اختيار التليفون');
});

test('الشاشة على موديل قديم والتليفون رجع تلقائي — الشاشة تتبع التليفون', () => {
  const store = { aiBrainTier: 'cat:qwen3-1-7b' };
  const h = screen(store, status({ tierAuto: true }));
  h.ctx.brainRefresh();
  assert.equal(store.aiBrainTier, 'auto', 'اختيار اتشال من التليفون وفضل على الشاشة');
});

test('الجسر واللي مكتوب متفقين — مفيش كتابة ولا تصليح', () => {
  const store = { aiBrainTier: '1.7b' };
  const h = screen(store, status({ tierAuto: false, runTier: '1.7b' }));
  h.ctx.brainRefresh();
  assert.equal(h.writes.length, 0, 'كتب في التخزين من غير ما يكون فيه اختلاف');
});

test('المستوى المطلوب اللي مش قادر يشتغل هو المختار، مش اللي بيرد', () => {
  const store = {};
  const h = screen(store, status({ tierAuto: false, tierWanted: '4b', runTier: '1.7b' }));
  h.ctx.brainRefresh();
  assert.equal(store.aiBrainTier, '4b', 'طلب المستخدم ضاع لصالح اللي بيرد');
});

test('السطر: المختار فوق، وحالة المحرك تحته، ومفيش اسم موديل تاني', () => {
  /* ٢٩ ديسمبر (فتحي): سطر المختار كان بيعرض اسم غير المعرّف. القاعدة الجديدة: اسم واحد في السطر
     (المختار نفسه)، وسطر تاني لحالة المحرك بس — من غير اسم تاني ولا علامة اختلاف. */
  const store = { aiBrainTier: '4b' };
  const h = screen(store, status({ tierAuto: false, tierWanted: '4b', runTier: '1.7b' }));
  const line = String(h.ctx.brainNowLine(status({ runTier: '1.7b' }), '4b'));
  const parts = line.split('\n');
  assert.equal(parts.length, 2, 'عدد السطور مش ٢');
  assert.match(parts[0], /^المختار: قوي/);
  assert.match(parts[1], /^المحرك (شغّال|مش شغّال دلوقتي)/, 'السطر التاني مش حالة المحرك');
  assert.doesNotMatch(line, /متوسط/, 'اسم تاني دخل السطر');
});

test('لما المختار شغال: سطرين من غير أي علامة اختلاف', () => {
  const store = { aiBrainTier: '1.7b' };
  const h = screen(store, status({ tierAuto: false, runTier: '1.7b' }));
  const line = String(h.ctx.brainNowLine(status({ runTier: '1.7b', ready: true, engineReady: true }), '1.7b'));
  const parts = line.split('\n');
  assert.equal(parts.length, 2, 'عدد السطور مش ٢');
  assert.match(parts[1], /المحرك شغّال\./);
  assert.doesNotMatch(line, /•/, 'فيه علامة اختلاف والاتنين متفقين');
});

test('رفض التنزيل بيرجّع الاختيار للي كان قبل الدوسة', () => {
  const store = { aiBrainTier: 'cat:qwen3-1-7b' };
  const h = screen(store, status({ tierAuto: false, runTier: '1.7b' }));
  h.ctx.__nvSelBeforeDl = '1.7b';
  const back = h.ctx.nvSelRollback(false);
  assert.equal(back, '1.7b', 'الرجوع مارجّعش قيمة');
  assert.equal(store.aiBrainTier, '1.7b', 'الاختيار فضل على موديل مش هينزل');
});

test('تنزيل نجح — الاختيار الجديد بيفضل زي ما هو', () => {
  const store = { aiBrainTier: 'cat:qwen3-1-7b' };
  const h = screen(store, status({ tierAuto: false, runTier: 'cat:qwen3-1-7b' }));
  h.ctx.__nvSelBeforeDl = '1.7b';
  const back = h.ctx.nvSelRollback(true);
  assert.equal(back, null, 'الرجوع اشتغل مع إن التنزيل نجح');
  assert.equal(store.aiBrainTier, 'cat:qwen3-1-7b', 'اختيار ناجح اتمسح');
});
