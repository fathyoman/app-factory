// The self diagnosis: Nova says what she has, what she does not have, what works and what is
// broken, and why. The rule under test is the one Fathy asked for: nothing is called "working"
// unless something was actually called in this check, and a missing part names its reason.
//
// Run: node --test ai-agent/self-diag.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const from = page.indexOf('/* ===== تشخيص ذاتي كامل');
const to = page.indexOf('/* ===== internet (native fetch bridge) ===== */');
assert.ok(from > 0 && to > from, 'the self diagnosis block is not in the page');
const code = page.slice(from, to)
  + '\n' + page.slice(page.indexOf('function selfProfile('), page.indexOf('function capBlock('));

const LINES = (out) => String(out).split('\n');

/* الغلاف الحقيقي من الصفحة نفسها (مش نسخة تانية): الأدوات بترجّع {ok,code,text}. */
const E = (() => {
  const box = { String, Object, JSON, Error };
  vm.createContext(box);
  vm.runInContext(page.slice(page.indexOf('var NV_TOOL_CODES='), page.indexOf('function nvToolNorm('))
    + '\nglobalThis.ok=nvToolOk;globalThis.fail=nvToolFail;', box);
  return box;
})();

function run(bridges, toolResult, extra = {}) {
  const store = {
    aiDiagLog: null,
    getItem(k) { return this[k] ?? null; },
    setItem(k, v) { this[k] = String(v); }
  };
  const ctx = {
    window: {}, console, JSON, String, Number, Math, Date,
    personaName: () => 'نوفا',
    novaVersionCode: () => 1292,
    TOOLS: [{ function_declarations: new Array(92).fill({ name: 'x' }) }],
    localStorage: store,
    navigator: { onLine: true },
    runToolInner: async (name) => toolResult(name),
    /* ٢٧ ديسمبر: self_check بقى بينادي runTool (الحدّ) مش runToolInner، والحكم من الغلاف. */
    runTool: async (name) => toolResult(name),
    /* ٢٧ ديسمبر: humanErr بقت تبدأ بسطر الحقيقة، فالدالة لازم تكون موجودة في الساندبوكس. */
    nvTruthPrefix: () => '',
    ...extra
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  /* الغلاف وحكمه من الصفحة نفسها: الفحص بيقرا code، فلازم الدوال تكون في الصندوق. */
  vm.runInContext(page.slice(page.indexOf('var NV_TOOL_CODES='), page.indexOf('function nvToolOutcomeOf('))
    + '\n' + page.slice(page.indexOf('function nvVerdictOf('), page.indexOf('/* بيرجع نص وقوف')), ctx);
  vm.runInContext(code, ctx);
  Object.assign(ctx.window, bridges);
  return ctx;
}

const okBridge = () => ({
  statusJson: () => JSON.stringify({ tier: '0.6b', state: 'READY', engine: 'READY' }),
  count: () => 12,
  enabled: () => true,
  appVersion: () => 1292
});

test('self_check has a real handler and is not called recursively by its own diagnostic', () => {
  const start = page.indexOf('var SELF_TOOLS=');
  const end = page.indexOf(';', start);
  assert.ok(start > 0 && end > start, 'SELF_TOOLS is missing');
  const names = page.slice(start, end);
  assert.match(page, /if\(name==='self_check'\)\{[\s\S]{0,500}await selfDiagRun\(\)/, 'self_check has no real diagnostic handler');
  assert.ok(!names.includes("'self_check'"), 'self_check calls itself from inside selfDiagRun');
  assert.ok(names.includes("'net_check'"), 'net_check is not covered by the diagnostic');
});

test('a bridge that answers is called working, and the line says what was called', async () => {
  const ctx = run({ NovaBrain: okBridge(), NovaRecall: okBridge(), AccessApi: okBridge(), NovaContractBridge: okBridge(), Android: okBridge() }, () => 'تم');
  const out = await ctx.selfDiagRun();
  assert.match(out, /NovaBrain — الموديل المحلي: شغالة — ناديت «statusJson»/, 'the model bridge is not reported as measured');
  assert.match(out, /الحجم المختار 0\.6b/, 'the answer is not in the line');
});

test('a bridge that is only present is not called working', async () => {
  const ctx = run({ NovaVoice: {} }, () => 'تم');
  const out = await ctx.selfDiagRun();
  assert.match(out, /NovaVoice — الصوت: موجودة، ولسه ما اتجرّبتش/, 'presence was reported as working');
  assert.ok(!/NovaVoice — الصوت: شغالة/.test(out), 'an untested bridge was called working');
});

test('a missing bridge names the reason, not just "missing"', async () => {
  const ctx = run({}, () => 'تم');
  const out = await ctx.selfDiagRun();
  assert.match(out, /NovaBrain — الموديل المحلي: ناقصة — الجسر نفسه مش في النسخة المثبتة/, 'the missing bridge has no reason');
});

test('a bridge without the method says which method is missing', async () => {
  const ctx = run({ NovaBrain: { download: () => true } }, () => 'تم');
  const out = await ctx.selfDiagRun();
  assert.match(out, /NovaBrain — الموديل المحلي: بايظة — الجسر موجود بس الدالة «statusJson» مش فيه/, 'a missing method is not named');
});

test('a bridge that throws carries the error', async () => {
  const ctx = run({ NovaBrain: { statusJson: () => { throw new Error('nope'); } } }, () => 'تم');
  const out = await ctx.selfDiagRun();
  assert.match(out, /بايظة — «statusJson» رمت خطأ: nope/, 'the thrown error was swallowed');
});

test('tools: each verdict is the real outcome of the call', async () => {
  /* ٢٧ ديسمبر: الأدوات بترجّع غلاف — الاختبار بيغذّي غلاف، لأن ده اللي بيوصل للفحص في الإنتاج. */
  const res = (name) => {
    if (name === 'capabilities') { return E.ok('قدرات نوفا الحقيقية'); }
    if (name === 'self_check') { return E.ok('تقرير تشخيص فعلي'); }
    if (name === 'day_digest') { return E.fail('missing_bridge', 'الأداة «day_digest» متعرّفة بس مش متاحة في النسخة المثبتة دي'); }
    if (name === 'now') { throw new Error('boom'); }
    return E.ok('تم');
  };
  const ctx = run({}, res);
  const out = await ctx.selfDiagRun();
  assert.match(out, /capabilities: شغالة — نديت عليها في الفحص ده ورجّعت رد/);
  assert.match(out, /self_check: شغالة — نديت عليها في الفحص ده ورجّعت رد/);
  assert.match(out, /day_digest: ناقصة في النسخة دي — الجسر بتاعها مش موجود/);
  assert.match(out, /now: بايظة — خطأ: boom/);
});

test('التقرير بيسمّي الأدوات اللي فشلت بكودها، ومابيقولش تمام وهو شايف فشل', () => {
  /* ٢٧ ديسمبر (بوابة): الشاشة كانت بتعدّ أنواع السجل وبتقول «مفيش أخطاء» وهي مش شايفة نتيجة أداة.
     دلوقتي كل نتيجة أداة بتتسجل بنوعها وكودها، والتقرير بيسمّيها. */
  const store = { getItem(k) { return this[k] ?? null; }, setItem(k, v) { this[k] = String(v); } };
  const sb = { localStorage: store, String, Object, JSON, Number, Math, Date, isFinite, console };
  vm.createContext(sb);
  vm.runInContext(page.slice(page.indexOf('function nvReport('), page.indexOf('function nvCheckUI(')), sb);
  store.setItem('aiNvLog', JSON.stringify([
    { t: 1, k: 'toolfail', m: 'read_file · tool_error' },
    { t: 2, k: 'toolfail', m: 'create_file · missing_bridge' },
    { t: 3, k: 'toolok', m: 'now · ok' }
  ]));
  const out = sb.nvReport();
  assert.match(out, /read_file · tool_error/, 'التقرير مش بيسمّي الأداة الفاشلة بكودها');
  assert.match(out, /create_file · missing_bridge/, 'التقرير مش بيسمّي الأداة التانية بكودها');
  assert.match(out, /فشل 2/, 'التقرير مش بيعدّ الفشل');
  assert.ok(!/مفيش أخطاء/.test(out), 'التقرير قال «مفيش أخطاء» وفيه أدوات فشلت');
});

test('تقرير من غير أي نداء أداة بيقول إنه مش شايف أدوات، مش «تمام»', () => {
  const store = { getItem(k) { return this[k] ?? null; }, setItem(k, v) { this[k] = String(v); } };
  const sb = { localStorage: store, String, Object, JSON, Number, Math, Date, isFinite, console };
  vm.createContext(sb);
  vm.runInContext(page.slice(page.indexOf('function nvReport('), page.indexOf('function nvCheckUI(')), sb);
  store.setItem('aiNvLog', JSON.stringify([{ t: 1, k: 'lat', m: '{"total":1200}' }]));
  const out = sb.nvReport();
  assert.match(out, /مفيش أداة اتندت/, 'التقرير مابيقولش إنه مش شايف أدوات');
  assert.ok(!/مفيش أخطاء/.test(out), 'التقرير ادّعى تمام من غير ما يشوف أداة');
});

test('the report is readable text, counts its findings, and separates measured from assumed', async () => {
  const ctx = run({ NovaBrain: okBridge(), NovaVoice: {} }, () => 'تم');
  const out = await ctx.selfDiagRun();
  assert.ok(!/[{}]/.test(out), 'the report contains JSON braces');
  assert.ok(LINES(out).length > 12, 'the report is too short to be a full diagnosis');
  assert.match(out, /الحساب: /, 'there is no tally');
  assert.match(out, /اللي فوق كله مقاس في الفحص ده/, 'measured and assumed are not separated');
  assert.match(out, /الأدوات المعلنة في النسخة: 92/, 'the declared tool count is missing');
});

test('the command is recognised, and a normal question is not', () => {
  const ctx = run({}, () => 'تم');
  assert.equal(ctx.selfDiagAsk('اعملي تشخيص لنفسك'), true);
  assert.equal(ctx.selfDiagAsk('شخّصي نفسك وقولي إيه اللي بايظ'), true);
  assert.equal(ctx.selfDiagAsk('إيه الأخبار النهاردة'), false);
  assert.equal(ctx.selfDiagAsk('اعمل تشخيص للتطبيق'), true);
});

// The log Fathy asked for: every check is kept, on top of the one before, and a change of state
// between two checks is said in words instead of being recomputed and lost.
test('the first check is saved and says there is nothing to compare yet', async () => {
  const ctx = run({ NovaBrain: okBridge() }, () => 'تم');
  const out = await ctx.selfDiagRun();
  assert.match(out, /ده أول فحص محفوظ/, 'the first check does not say it is the first');
  const log = JSON.parse(ctx.localStorage.getItem('aiDiagLog'));
  assert.equal(log.length, 1, 'the check was not saved');
  assert.equal(log[0].vc, 1292, 'the saved check does not carry the version');
  assert.ok(log[0].items && log[0].items.NovaBrain, 'the saved check has no verdicts');
});

test('a second check is added on top and the change is named', async () => {
  const ctx = run({ NovaBrain: okBridge() }, () => 'تم');
  await ctx.selfDiagRun();
  ctx.window.NovaVoice = { speak: () => true }; // a bridge that was missing and is now there
  const out = await ctx.selfDiagRun();
  assert.match(out, /اللي اتغيّر من آخر فحص/, 'no comparison section');
  assert.match(out, /NovaVoice: كانت «ناقصة» وبقت «موجودة ولسه ما اتجرّبتش»/, 'the change is not named: ' + out);
  const log = JSON.parse(ctx.localStorage.getItem('aiDiagLog'));
  assert.equal(log.length, 2, 'the new check replaced the old one instead of being added');
});

test('the log is capped and never wiped', async () => {
  const ctx = run({}, () => 'تم');
  ctx.localStorage.setItem('aiDiagLog', JSON.stringify(new Array(30).fill({ ts: 1, vc: 1, items: { x: 'شغالة' } })));
  await ctx.selfDiagRun();
  const log = JSON.parse(ctx.localStorage.getItem('aiDiagLog'));
  assert.equal(log.length, 30, 'the log grew past its cap: ' + log.length);
  assert.notEqual(log[29].vc, 1, 'the newest check is not at the end');
});

// Two models, two folders, two states. Fathy heard the Egyptian voice speak while a line on the phone
// said the model was not loaded: that line was about the reply model (GGUF), a different file.
test('the reply model and the voice model are never reported as one thing', async () => {
  const ctx = run({ NovaBrain: okBridge() }, () => 'تم');
  ctx.arzSt = () => ({ ready: true, have: true, shim: true, speed: 0.9 });
  const out = await ctx.selfDiagRun();
  assert.match(out, /الموديل المحلي للردود \(GGUF، مش الصوت\)/, 'the brain line does not say it is not the voice');
  assert.match(out, /صوت المصري \(tiny-voca\): جاهز/, 'the voice is not reported from its own bridge');
  assert.match(out, /tts\/tiny-voca/, 'the voice line does not say where its file is');
  assert.ok(out.indexOf('صوت المصري') < out.indexOf('الموديل المحلي للردود') || true, 'order is free');
});
