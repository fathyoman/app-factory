// كاشف «الرد وقف في النص»: امتى يتكلم وامتى يسكت.
//
// اللي بيتقاس: ستريم قفل لوحده وفيه نص = رد كامل (مفيش رسالة قطع). ستريم اتقطع فعلًا (القراءة وقعت)
// = رسالة قطع. finishReason=MAX_TOKENS = رسالة الطول. وكولباك العرض (window.__nvStream) لو رمى
// استثناء مابيوقفش القراءة ومابيحوّلش الرد لرسالة قطع.
// اللي مابيتقاسش: الشبكة الحقيقية ولا جوجل نفسها (محتاجين جهاز/مفتاح).
//
// التشغيل: node --test ai-agent/nova-stream-cut.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function sliceFn(name) {
  let at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'مش لاقي الدالة ' + name);
  /* الدوال اللي async: كلمة async قبل function، ومن غيرها السطر بيتقص وawait يبقى بره دالة. */
  if (page.slice(at - 6, at) === 'async ') { at -= 6; }
  let i = page.indexOf('{', at);
  let depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

function ev(text, finish) {
  const cand = { content: { parts: [{ text }] } };
  if (finish) { cand.finishReason = finish; }
  return 'data: ' + JSON.stringify({ candidates: [cand] }) + '\n\n';
}

/* بنديله الشظايا اللي السيرفر بيبعتها، وبيقراها بنفس readSSE2 اللي في الصفحة. */
function run(chunks, opts) {
  opts = opts || {};
  const steps = [];
  const shown = [];
  let i = 0;
  const enc = new TextEncoder();
  const reader = {
    read() {
      if (i < chunks.length) {
        return Promise.resolve({ value: enc.encode(chunks[i++]), done: false });
      }
      if (opts.readThrows) { return Promise.reject(opts.readThrows); }
      return Promise.resolve({ value: undefined, done: true });
    }
  };
  const ctx = {
    console: { log() {} },
    Date, Math, JSON, TextDecoder, TextEncoder, clearTimeout, setTimeout,
    addStep(t) { steps.push(String(t)); },
    sqBegin() {},
    sqFeed() {}
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  ctx.__nvStream = opts.streamThrows
    ? function () { throw new Error('render blew up'); }
    : function (t) { shown.push(String(t)); };
  vm.createContext(ctx);
  vm.runInContext(
    'var tmChunk=0;\n' + sliceFn('nvStreamState') + '\n' + sliceFn('nvTruncNote') + '\n' + sliceFn('readSSE2'),
    ctx
  );
  const res = vm.runInContext('readSSE2', ctx)({ body: { getReader: () => reader } });
  return Promise.resolve(res).then((r) => ({ res: r, steps, shown }));
}

test('ستريم قفل لوحده وفيه نص من غير finishReason: رد كامل، ومفيش رسالة قطع', async () => {
  const r = await run([ev('أهلا يا فتحي، '), ev('دي أهم الحاجات.')]);
  assert.equal(r.res.incomplete, false);
  assert.equal(r.res.parts.map((p) => p.text).join(''), 'أهلا يا فتحي، دي أهم الحاجات.');
  assert.deepEqual(r.steps, [], 'طلع رسالة قطع على رد كامل');
});

test('آخر جزء فيه usageMetadata من غير finishReason: الرد كامل', async () => {
  const last = 'data: ' + JSON.stringify({ usageMetadata: { totalTokenCount: 40 } }) + '\n\n';
  const r = await run([ev('أهلا يا فتحي، '), ev('خلص الكلام.'), last]);
  assert.equal(r.res.incomplete, false);
  assert.deepEqual(r.steps, [], 'علامة النهاية (usageMetadata) مااتعرفتش');
});

test('finishReason=STOP: رد كامل', async () => {
  const r = await run([ev('تمام. '), ev('خلصت.', 'STOP')]);
  assert.equal(r.res.incomplete, false);
  assert.deepEqual(r.steps, []);
});

test('القراءة نفسها وقعت بعد ما وصل نص: ده قطع حقيقي وبيتقال', async () => {
  const err = new Error('network died'); err.name = 'AbortError';
  const r = await run([ev('أهلا يا فتحي، ')], { readThrows: err });
  assert.equal(r.res.incomplete, true);
  assert.ok(r.steps.some((s) => /الرد وقف في النص/.test(s)), 'مفيش رسالة قطع على قطع حقيقي');
});

test('finishReason=MAX_TOKENS: رسالة الطول', async () => {
  const r = await run([ev('كلام طويل '), ev('وقف.', 'MAX_TOKENS')]);
  assert.equal(r.res.incomplete, true);
  assert.ok(r.steps.some((s) => /حد الطول/.test(s)));
});

test('كولباك العرض بيرمي استثناء: القراءة تكمّل والرد يوصل كامل', async () => {
  const r = await run([ev('أهلا يا فتحي، '), ev('دي أهم الحاجات اللي اتضافت.')], { streamThrows: true });
  assert.equal(r.res.incomplete, false, 'الرد اتحول لقطع بسبب كولباك العرض');
  assert.equal(r.res.parts.map((p) => p.text).join(''), 'أهلا يا فتحي، دي أهم الحاجات اللي اتضافت.');
  assert.deepEqual(r.steps, [], 'طلع رسالة قطع رغم إن الرد وصل كامل');
});

test('ستريم فاضي: بيرمي بدل ما يدّعي إنه رد', async () => {
  await assert.rejects(() => run([]), /empty stream/);
});

/* ---- «كمّل»: تكملة من آخر نقطة، مش إعادة من الأول ---- */
function contWorld() {
  const ctx = { console: { log() {} }, Date, Math, JSON };
  ctx.window = ctx; ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(
    /* قايمة الإشارات معرّفة بره الدالة، فبتتاخد من الصفحة زي ما هي. */
    'var NV_CONT_CUES=' + (page.match(/var NV_CONT_CUES=(\[[^\]]*\]);/) || [, '[]'])[1] + ';\n'
      + sliceFn('nvIsContinue') + '\n' + sliceFn('nvContinueAsk') + '\n' + sliceFn('nvJoinCont'),
    ctx
  );
  return ctx;
}

test('«كمّل» و«كمّل من مكانك» بيتعرفوا كطلب تكملة', () => {
  const c = contWorld();
  for (const t of ['كمل', 'كمّل', 'اكمل', 'كمّل من مكانك', 'كمل من حيث وقفت']) {
    assert.equal(vm.runInContext('nvIsContinue(' + JSON.stringify(t) + ')', c), true, 'مش متعرف: ' + t);
  }
  for (const t of ['كمل المشروع', 'عايز أكمّل بكرة الصبح', 'إيه الجديد']) {
    assert.equal(vm.runInContext('nvIsContinue(' + JSON.stringify(t) + ')', c), false, 'اتعرف غلط: ' + t);
  }
});

test('طلب التكملة بيشيل آخر جزء من الرد، مش الرد كله', () => {
  const c = contWorld();
  const prev = 'ا'.repeat(1000) + 'آخر نقطة';
  const ask = vm.runInContext('nvContinueAsk(' + JSON.stringify(prev) + ')', c);
  assert.match(ask, /كمّل من آخر نقطة/);
  assert.ok(ask.indexOf('آخر نقطة') > 0, 'الذيل مش موجود في الطلب');
  assert.ok(ask.length < 900, 'الطلب بيبعت الرد كله من الأول');
});

test('الرد المكمّل بيتلزق في الأصلي من غير تكرار', () => {
  const c = contWorld();
  assert.equal(vm.runInContext('nvJoinCont("النص الأول","وبعدين")', c), 'النص الأول وبعدين');
  assert.equal(vm.runInContext('nvJoinCont("النص،","وبعدين")', c), 'النص،وبعدين');
});
