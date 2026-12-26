// الرد اللي في الطريق: مايتقطعش وهو شغال، ومايضيعش لما يجي، والسياق يفضل.
//
// الأعراض اللي اتصلحت (٢٤ ديسمبر، من تليفون فتحي): «الرد ما وصلش بعد محاولتين» — وده كان قطع من
// الصفحة نفسها بعد ٤٠ ثانية ×٢ مهما كان الرد بيتكلم؛ وبعدها سأل «إيه آخر سؤال» لأن اللي وصل
// مكنش بيتحفظ؛ ورسالة جديدة وسط الرد كانت بتترفض تمامًا.
//
// التشغيل: node --test ai-agent/turn-abort-context.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(name) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error(name + ' مش مقفولة');
}

test('the turn deadline is idle-based, not total', () => {
  /* ٢٦ ديسمبر: القرار اتنقل لـnvTurnStep والتنفيذ لـnvTurnWatchdog (عشان يتقاسوا بالتشغيل)،
     والسقف المطلق (NV_TURN_HARD_MS) اتضاف فوق السكون. */
  const step = grab('nvTurnStep');
  assert.ok(/idle<max\)\{return 'wait';\}/.test(step), 'مفيش إعادة تسليح بدل القطع');
  const wd = grab('nvTurnWatchdog');
  assert.ok(wd.includes('nvTurnStep'), 'المراقب مش بيستخدم قرار السكون');
  assert.ok(wd.indexOf('nvTurnStep') < wd.indexOf('onHard'), 'القطع بيحصل قبل فحص السكون');
  const idle = page.slice(page.indexOf('idleFor:function(){'), page.indexOf('idleFor:function(){') + 220);
  assert.ok(idle.includes('__nvLastByteAt'), 'المهلة مابتقراش آخر بايت');
});

test('every streamed chunk refreshes the idle clock and keeps the partial text', () => {
  const at = page.indexOf('window.__nvStream=function(tx){');
  const head = page.slice(at, at + 400);
  assert.ok(head.includes('__nvLastByteAt=Date.now()'), 'النص الواصل مابيصفرش السكون');
  assert.ok(head.includes('__nvPartialReply=String(tx)'), 'الرد الجزئي مش محفوظ');
});

test('the abort path keeps what arrived before it says it failed', () => {
  const keep = page.indexOf("_kept=await nvKeepPartialReply('deadline abort')");
  /* ٢٦ ديسمبر: نص الرسالة بقى من nvTrySummary — نفس الموضع، اللي بيتقاس الترتيب. */
  const msg = page.indexOf('reply=nvTrySummary(');
  assert.ok(keep > 0 && msg > keep, 'رسالة الفشل بتسبق حفظ اللي وصل');
  assert.ok(page.includes('اللي وصل من الرد قبل القطع محفوظ'), 'المستخدم مش عارف إن اللي وصل اتحفظ');
});

test('a new message mid-reply hands the turn over instead of being refused', () => {
  const at = page.indexOf('async function send(');
  const body = page.slice(at, at + 1200);
  assert.ok(body.includes('new message mid-reply'), 'مفيش تسليم للدور');
  assert.ok(body.includes('NV_TURN_GUARD.leave()'), 'الحارس مش بيتفك قبل الدور الجديد');
  assert.ok(body.includes('CHATGEN++'), 'الدور القديم مش بيتقفل');
  assert.ok(!body.includes("'turn refused: another turn is running'"), 'لسه بيرفض الرسالة الجديدة');
});

test('the partial reply is really written to history', async () => {
  const src = 'async ' + grab('nvKeepPartialReply');
  const added = [];
  const sb = {
    window: { __nvPartialReply: 'الرد اللي وصل قبل القطع' },
    HIST: [{ role: 'user', text: 'سؤال', ts: 1 }],
    DB: { add: async (r, t) => { added.push([r, t]); } },
    nvLog: () => {},
    Date,
    String,
  };
  sb.window.window = sb.window;
  vm.createContext(sb);
  vm.runInContext(src, sb);
  const ok = await vm.runInContext('nvKeepPartialReply("test")', sb);
  assert.equal(ok, true);
  assert.equal(added.length, 1);
  assert.equal(added[0][0], 'model');
  assert.equal(added[0][1], 'الرد اللي وصل قبل القطع');
  assert.equal(sb.HIST.length, 2);
  assert.equal(sb.HIST[1].role, 'model');
});

test('an empty partial is not invented', async () => {
  const src = 'async ' + grab('nvKeepPartialReply');
  const added = [];
  const sb = {
    window: { __nvPartialReply: '   ' },
    HIST: [],
    DB: { add: async (r, t) => { added.push(t); } },
    nvLog: () => {},
    Date,
    String,
  };
  vm.createContext(sb);
  vm.runInContext(src, sb);
  const ok = await vm.runInContext('nvKeepPartialReply("test")', sb);
  assert.equal(ok, false);
  assert.equal(added.length, 0);
  assert.equal(sb.HIST.length, 0);
});
