/* Test: v159 — الدور بيتقطع بالسكون مش بالوقت الكلي، وممنوع يتقطع وأداة شغالة.
 * ٢٦ ديسمبر (فتحي، سكرين 1368): طلب «راجع قدراتك ودور في النت وطوّر» ⇒ الأدوات اشتغلت فعلًا
 * (self_check · بحث · architecture_features) وبعدها «الطلب اتقطع قبل ما يوصل رد».
 * السبب: ميزانية الـ٤٠ ثانية كانت بتتحسب من بداية الدور، والأدوات بتتنفذ جوه الدور.
 * Run: node --test ai-agent/turn-idle-timeout.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(name) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  const isAsync = page.slice(Math.max(0, start - 6), start) === 'async ';
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return (isAsync ? 'async ' : '') + page.slice(start, i + 1); }
  }
  throw new Error(name + ' مش مقفولة');
}

/* ساعة مزيفة: Date.now من متغير بنحركه، فالتست مش بيتستنى ٥ دقايق حقيقية. */
let NOW = 1000000;
class FakeDate extends Date { static now() { return NOW; } }

const sb = { console, Math, Number, String, Object, JSON, Promise, RegExp, Array, Date: FakeDate };
sb.window = sb;
sb.globalThis = sb;
vm.createContext(sb);

const VARS = page.split('\n').filter((l) => /^var (NV_TOOL_MAX_MS|NV_TOOL_SLOW|NV_TURN_MAX_MS|NV_TURN_HARD_MS|NV_MODEL_WAIT_MS|NV_FIRST_TRY_MS|NV_FIRST_TOKEN_MS|NV_STREAM_CAP_MS|NV_REQ_BUDGET_MS|NV_LIVE_FIRST_BYTE_MS|__nvB|__nvAct)=/.test(l)).join('\n');
assert.ok(/NV_TURN_HARD_MS=300000;/.test(VARS), 'السقف مش ٥ دقايق');
const FNS = ['nvActivity', 'nvIdleFor', 'nvToolBusyCount', 'nvBudgetInit', 'nvBudgetLeftReq', 'nvBudgetLeftModel', 'nvBudgetSpend', 'nvTurnLeftMs', 'nvTryWindowMs', 'nvTurnStep', 'nvTrySummary', 'nvTurnFailText', 'nvToolCapMs', 'nvToolTimeoutText', 'runToolCore'].map(grab).join('\n');
vm.runInContext(VARS + '\n' + FNS + '\n'
  + 'globalThis.__x={nvActivity:nvActivity,nvIdleFor:nvIdleFor,nvToolBusyCount:nvToolBusyCount,nvBudgetInit:nvBudgetInit,'
  + 'nvTurnLeftMs:nvTurnLeftMs,nvTryWindowMs:nvTryWindowMs,nvTurnStep:nvTurnStep,nvTurnFailText:nvTurnFailText,'
  + 'runToolCore:runToolCore,NV_TURN_MAX_MS:NV_TURN_MAX_MS,NV_TURN_HARD_MS:NV_TURN_HARD_MS};', sb);
const X = sb.__x;

function reset() {
  NOW = 1000000;
  sb.__nvToolBusy = 0;
  X.nvBudgetInit();
}

test('دور ساكت ٤٠ ثانية = محاولة تانية وبعدها قطع (السلوك القديم للأدوار بلا أدوات)', () => {
  reset();
  NOW += X.NV_TURN_MAX_MS - 1;
  assert.equal(X.nvTurnStep({ idle: X.nvIdleFor(), elapsed: NOW - 1000000, fired: 0 }), 'wait', 'قطع قبل ٤٠ ثانية سكون');
  NOW += 1;
  assert.equal(X.nvTurnStep({ idle: X.nvIdleFor(), elapsed: NOW - 1000000, fired: 0 }), 'retry', 'ماعملش محاولة تانية');
  NOW += X.NV_TURN_MAX_MS;
  assert.equal(X.nvTurnStep({ idle: X.nvIdleFor(), elapsed: NOW - 1000000, fired: 1 }), 'hard', 'مقطعش بعد السكون التاني');
});

test('أداة شغالة: ممنوع القطع حتى لو الوقت عدّى السقف', () => {
  reset();
  sb.__nvToolBusy = 1;
  NOW += X.NV_TURN_HARD_MS + 60000;
  assert.equal(X.nvTurnStep({ idle: 999999, elapsed: NOW - 1000000, fired: 5 }), 'wait', 'قطع الدور وأداة شغالة');
  sb.__nvToolBusy = 0;
  assert.equal(X.nvTurnStep({ idle: X.nvIdleFor(), elapsed: NOW - 1000000, fired: 5 }), 'hard', 'بعد ما الأداة خلصت مقطعش عند السقف');
});

test('٣ أدوات كل واحدة ٢٠ ثانية: الدور مايتقطعش ويكمّل', () => {
  reset();
  for (let i = 0; i < 3; i++) {
    sb.__nvToolBusy = 1;
    X.nvActivity();
    NOW += 20000;
    assert.equal(X.nvTurnStep({ idle: X.nvIdleFor(), elapsed: NOW - 1000000, fired: 0 }), 'wait', 'اتقطع في نص الأداة ' + (i + 1));
    sb.__nvToolBusy = 0;
    X.nvActivity();
    assert.equal(X.nvTurnStep({ idle: X.nvIdleFor(), elapsed: NOW - 1000000, fired: 0 }), 'wait', 'اتقطع بعد الأداة ' + (i + 1));
  }
  /* ٦٠ ثانية عدّوا، والدور لسه شغال: نافذة الموديل رجعت كاملة بعد آخر نشاط. */
  assert.equal(X.nvTurnLeftMs(), X.NV_TURN_MAX_MS, 'نافذة الموديل مارجعتش بعد نشاط الأداة');
  assert.ok(X.nvTryWindowMs(1) > 1200, 'النافذة اتصفّرت بعد الأدوات: ' + X.nvTryWindowMs(1));
});

test('مهلة الدور بقت على السكون: ٣٠ ثانية سكون تاخد من النافذة، وأي نشاط بيرجّعها', () => {
  reset();
  NOW += 30000;
  assert.equal(X.nvTurnLeftMs(), X.NV_TURN_MAX_MS - 30000, 'السكون مابينقصش النافذة');
  X.nvActivity();
  assert.equal(X.nvTurnLeftMs(), X.NV_TURN_MAX_MS, 'النشاط مارجّعش النافذة');
});

test('السقف الكلي ٥ دقايق ورسالته مختلفة عن «مفيش رد»', () => {
  reset();
  assert.equal(X.NV_TURN_HARD_MS, 300000, 'السقف مش ٥ دقايق');
  const cap = X.nvTurnFailText('__nvCap', X.NV_TURN_MAX_MS, false);
  assert.match(cap, /٥ دقايق/, 'الرسالة مش بتقول ٥ دقايق: ' + cap);
  assert.match(cap, /مش «مفيش رد»/, 'الرسالة مابتفرّقش بين الحالتين: ' + cap);
  const noReply = X.nvTurnFailText('__nvAbort__ مهلة الشبكة خلصت', X.NV_TURN_MAX_MS, false);
  assert.doesNotMatch(noReply, /٥ دقايق/, 'رسالة «مفيش رد» بقى فيها كلام السقف: ' + noReply);
  assert.notEqual(cap, noReply, 'الرسالتين زي بعض');
});

test('runToolCore بيعلّم النشاط وبيوازن عدّاد الأداة (حتى لو الأداة رمت)', async () => {
  reset();
  const seen = [];
  sb.runToolCoreBody = async () => {
    seen.push(X.nvToolBusyCount());
    NOW += 5000;
    throw new Error('الأداة وقعت');
  };
  NOW += 1000;
  await assert.rejects(() => X.runToolCore('x', {}, {}), /الأداة وقعت/);
  assert.deepEqual(seen, [1], 'العدّاد ماكانش ١ والأداة شغالة: ' + JSON.stringify(seen));
  assert.equal(X.nvToolBusyCount(), 0, 'العدّاد فضل مفتوح بعد الأداة');
  assert.equal(X.nvTurnLeftMs(), X.NV_TURN_MAX_MS, 'نهاية الأداة ماعلّمتش نشاط');
});
