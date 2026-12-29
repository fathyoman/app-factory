/* Test: v160 — الأداة ليها مهلة هي، وبعدها تتقفل بفشل واضح والدور يكمّل.
 * ٢٦ ديسمبر (بوابة v159): «أداة معلّقة تقدر تعدّي الـ٥ دقايق لأن الدور بيستنى الأداة» — بعد ما
 * منعنا القطع وأداة شغالة، لازم سقف على الأداة نفسها وإلا فيه طريق لتعليق بلا نهاية.
 * Run: node --test ai-agent/tool-timeout.test.mjs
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

const sb = {
  console, Math, Number, String, Object, JSON, Promise, RegExp, Array, Date, setTimeout, clearTimeout,
  addStep() {}, nvLog() {},
};
sb.window = sb;
sb.globalThis = sb;
vm.createContext(sb);

const ENVSRC = page.slice(page.indexOf('var NV_TOOL_CODES='), page.indexOf('function nvToolNorm('));
const VARS = page.split('\n').filter((l) => /^var (NV_TOOL_MAX_MS|NV_TOOL_SLOW|NV_TURN_MAX_MS|NV_TURN_HARD_MS|__nvB|__nvAct)=/.test(l)).join('\n');
assert.ok(/NV_TOOL_MAX_MS=\d+;/.test(VARS), 'مهلة الأداة مش موجودة');
const FNS = ['nvActivity', 'nvIdleFor', 'nvToolBusyCount', 'nvToolCapMs', 'nvToolTimeoutText', 'nvTurnStep', 'runToolCore'].map(grab).join('\n');
vm.runInContext(VARS + '\n' + ENVSRC + '\n' + FNS + '\n'
  + 'globalThis.__x={runToolCore:runToolCore,nvToolCapMs:nvToolCapMs,nvToolTimeoutText:nvToolTimeoutText,'
  + 'nvToolBusyCount:nvToolBusyCount,nvTurnStep:nvTurnStep,nvIdleFor:nvIdleFor,NV_TOOL_MAX_MS:NV_TOOL_MAX_MS};', sb);
const X = sb.__x;

function setCap(ms) { vm.runInContext('NV_TOOL_MAX_MS=' + Number(ms) + ';', sb); }
function body(fn) { sb.runToolCoreBody = fn; }

test('أداة بترجع بسرعة: نتيجتها زي ما هي ومفيش مهلة', async () => {
  sb.__nvToolBusy = 0;
  body(async () => 'النتيجة الحقيقية');
  const out = await X.runToolCore('save_note', { text: 'x' }, {});
  assert.equal(out, 'النتيجة الحقيقية');
  assert.equal(X.nvToolBusyCount(), 0, 'العدّاد فضل مفتوح');
});

test('أداة معلّقة: تتقفل بالمهلة، العدّاد يرجع صفر، والدور يكمّل', async () => {
  sb.__nvToolBusy = 0;
  setCap(60);
  body(() => new Promise(() => {}));           /* وعد عمره ما بيخلص */
  const t0 = Date.now();
  const out = await X.runToolCore('save_note', {}, {});
  const took = Date.now() - t0;
  assert.match(String(out), /فاتقفلت/, 'مفيش رسالة مهلة: ' + out);
  assert.match(String(out), /متقولش إنها نجحت/, 'الرسالة مش بتمنع الادعاء: ' + out);
  assert.ok(took >= 50 && took < 2000, 'المهلة ماضربتش في وقتها: ' + took);
  assert.equal(X.nvToolBusyCount(), 0, 'العدّاد فضل مفتوح بعد المهلة');
  /* الدور مابقاش مستني أداة: عدّاد الشغل صفر، فالمراقب يقدر يشتغل تاني (سكون ٤٠ ثانية = محاولة تانية). */
  assert.equal(X.nvTurnStep({ idle: 75000, elapsed: 75000, fired: 0 }), 'retry', 'الدور لسه معلّق على الأداة');
});

test('أداة رمت: الخطأ بيطلع زي ما هو (مش مهلة)', async () => {
  sb.__nvToolBusy = 0;
  setCap(5000);
  body(async () => { throw new Error('الأداة وقعت'); });
  await assert.rejects(() => X.runToolCore('open_app', {}, {}), /الأداة وقعت/);
  assert.equal(X.nvToolBusyCount(), 0, 'العدّاد فضل مفتوح بعد الخطأ');
});

test('أدوات البحث/القراءة ليها سقف أطول من الافتراضي', () => {
  setCap(90000);
  assert.equal(X.nvToolCapMs('save_note'), 90000, 'الافتراضي مش ٩٠ ثانية');
  assert.ok(X.nvToolCapMs('research') > 90000, 'البحث مش أخد سقف أطول');
  assert.ok(X.nvToolCapMs('search_web') > 90000, 'البحث في النت مش أخد سقف أطول');
});

test('رسالة المهلة بالعربي وفيها الرقم ومن غير ادعاء نجاح', () => {
  setCap(90000);
  const t = X.nvToolTimeoutText('research', 90000);
  assert.match(t, /٩٠ ثانية/, 'الرقم مش بالعربي: ' + t);
  assert.match(t, /research/, 'اسم الأداة مش في الرسالة');
  assert.doesNotMatch(t, /اتعملت بنجاح/, 'الرسالة بتقول نجحت');
});

/* ===== بوابة v160: التسليم مش الإلغاء =====
 * القياس اللي كشف العيب: أداة بسقف ٦٠٠ms ووعدها خلص بعد ١٥٠٠ — الموديل استلم «اتقفلت»، وبعدها
 * الوعد الأصلي كتب TASKLEDGER، فالمحاولة التانية بنفس الأداة اتقالها «اتعمل خلاص» (طريق مسدود). */
test('الوعد المتروك مايكتبش «اتعمل»: الجسم بيشوف علامة التسليم', async () => {
  sb.__nvToolBusy = 0;
  setCap(40);
  let sawAbandoned = null;
  let ledgerWrites = 0;
  body(async (name, args, opts) => {
    await new Promise((r) => setTimeout(r, 120));
    const ab = !!(opts && opts.__nvCall && opts.__nvCall.abandoned);
    sawAbandoned = ab;
    if (!ab) { ledgerWrites++; }
    return 'خلصت متأخر';
  });
  const out = await X.runToolCore('toast', {}, {});
  assert.match(String(out), /فاتقفلت/, 'المهلة ماضربتش: ' + out);
  await new Promise((r) => setTimeout(r, 220));
  assert.equal(sawAbandoned, true, 'الجسم المتروك ماعرفش إنه اتساب — هيكتب «اتعمل» على حاجة ماتعملتش');
  assert.equal(ledgerWrites, 0, 'الجسم المتروك كتب الليدجر');
});

test('كتابة الليدجر وgateNote وtoolbook مربوطة بعلامة التسليم في الكود', () => {
  assert.match(page, /if\(!nvAbandoned\(\)\)\{gateNote\(name,kind,true,'',Date\.now\(\)-t0\);TASKLEDGER\[_lk\]=true;\}/,
    'ليدجر المهمة بيتكتب من النداء المتروك');
  /* ٢٧ ديسمبر: جوّه نفس الحاجز بقى فيه كمان تسجيل نتيجة الأداة بكودها (toolok/toolfail) —
     الشرط اللي بيتقاس هو إن الكتابة نفسها لسه جوه if(!nvAbandoned()). */
  assert.match(page, /if\(!nvAbandoned\(\)\)\{var _vo=nvToolOutcomeOf\(out\);nvToolbookNote\(name,_vo\.outcome,_vo\.code\);/,
    'toolbook بيتكتب من النداء المتروك');
  assert.match(page, /if\(!nvAbandoned\(\)\)\{[^}]*nvLog\(_vo\.outcome==='ok'\?'toolok'/,
    'نتيجة الأداة بتتسجل برّه حاجز التسليم');
  assert.match(page, /try\{__call\.abandoned=true;\}/, 'مفيش علامة تسليم وقت المهلة');
  assert.match(page, /function nvAbandoned\(\)/, 'nvAbandoned مش موجودة');
});
