import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';


const html = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const dir = new URL('./nova-core/', import.meta.url);
const sources = {
  log: readFileSync(new URL('log.js', dir), 'utf8'),
  intent: readFileSync(new URL('intent-engine.js', dir), 'utf8'),
  context: readFileSync(new URL('context-engine.js', dir), 'utf8'),
  core: readFileSync(new URL('core.js', dir), 'utf8')
};

function between(first, last) {
  const start = html.indexOf(first);
  const end = html.indexOf(last, start + first.length);
  assert.ok(start >= 0 && end > start, `Missing page hook: ${first}`);
  return html.slice(start, end);
}

function harness({ online = false, voice = false, live = false, attach = false } = {}) {
  const input = { value: '' };
  const captured = [];
  const messages = [];
  const steps = [];
  const db = { messages: [], meta: {} };
  const reply = 'رد الموديل زي ما هو بالظبط';
  const noop = () => {};
  const block = () => ({ classList: { add: noop, remove: noop }, appendChild: noop, textContent: '' });
  const ctx = vm.createContext({
    Android: {
      persona: () => JSON.stringify({ name: 'نوفا', nameOptions: [] }),
      nova2: (t) => { captured.push(['nova2', t]); return '{"matched":false}'; },
      stopSpeaking: noop
    },
    NovaBrain: { ready: () => true, askBooks: () => null },
    DB: {
      /* الصفحة بتفتح قاعدة الذاكرة أول الدور (DB.open)؛ من غيرها كانت بتطبع «في مشكلة في الذاكرة
         المحلية» قبل كل رد وده كان بيغطّي على اللي التست بيقيسه. */
      open: async () => {},
      count: async () => 0,
      clearAll: async () => { db.messages = []; },
      setMeta: async () => {},
      getMeta: async () => '',
      add: async (role, text) => { db.messages.push({ role, text }); }
    },
    localStorage: { getItem: () => null },
    document: { getElementById: (id) => (id === 'input' ? input : null), createElement: block },
    chat: { innerHTML: '', scrollTop: 0, scrollHeight: 0 },
    HIST: [], summary: '', sumCount: 0, CHATS: [{ id: 'c0', name: 'محادثة', ts: 0 }], CUR: 'c0', DEFNAME: 'محادثة جديدة', voiceOn: voice, liveOn: live,
    pendingAttach: attach ? { name: 'notes.txt', text: 'محتوى' } : null,
    busy: false, ready: true, OFF: { on: !online }, GMODELS: ['test'], gmIdx: 0, tmChunk: 0,
    /* عدّاد الدور في الصفحة (var CHATGEN). المقطع اللي الهارنس بيحمّله بيقراه، وتعريفه بره المقطع. */
    CHATGEN: 0,
    performance: { now: () => 0 },
    setInterval: () => 1, clearInterval: noop, setTimeout: () => 1, clearTimeout: noop,
    requestAnimationFrame: () => 1, taskReset: noop, thinkReset: noop,
    addMsg: (cls, text) => { messages.push({ cls, text }); return block(); },
    addStep: (t) => { steps.push(String(t)); }, addActs: noop, refreshActs: noop, maybeSummarize: noop, clearAttach: noop,
    nvSufiRecall: () => null, nvSufiBadge: noop, memIsPaused: () => false,
    dryOn: () => false, usable: () => true, dbg: (a,b)=>console.error('DBG',a,b), nvLog: (a,b)=>console.error('NVLOG',a,b), sqReset: noop,
    /* مؤشر «مشغول» في الشريط: حالة عرض، مش موضوع التست. */
    novaSetBusy: noop,
    /* إعداد قايمة المحادثات في الصفحة (خارج المقاطع المحمّلة): مش موضوع التست. */
    chatsInit: noop,    /* دوال عايشة بره المقاطع اللي الهارنس بيحمّلها، وبتُنادى من send() بعد الـpreflight. التست هنا
       بيقيس الـpreflight نفسه (NovaCore.planTurn) ومسار المزوّد، مش الراوتر ولا خريطة القدرات —
       فبندّيها عقدها الحقيقي صريح بدل ما نقتطع ٧٠٠ سطر من الصفحة:
         selfPreRoute(text) -> null معناها «مفيش توجيه من الخريطة» (نفس عقد الدالة الحقيقية).
         nvToolRoute(text, prev) -> null معناها «مفيش توجيه أدوات».
         capBlock/capIdentity/capRules/profileBlock -> نص البرومبت (القطع اللي nvTurnPrompt بياخدها). */
    selfPreRoute: () => null, nvToolRoute: () => ({ names: [] }),
    capBlock: () => '', capIdentity: () => '', capRules: () => '', profileBlock: () => '', capGroupLine: () => '',
    _nvRt: { names: [] },
    /* قطع البرومبت التانية اللي send() بتبنيها (nvTurnPrompt): نص فاضي كفاية هنا — التست مابيقيس
       نص البرومبت، ده مقاس في nova-turn-prompt.test.mjs. */
    selfKernel: () => '', personaLead: () => '', skillBlock: '',
    /* دورة حياة الشريط الحي: الصفحة بتستخدمها بحذر (if(novaLifecycle))؛ مش موضوع التست. */
    novaLifecycle: null,
    nvOtaGood: noop,                          /* أثر جانبي بس (تنضيف عدّاد) */
    nvCloudSendAllowed: () => true,           /* مفيش ذاكرة في الدور → مسموح */
    nvSummaryBlock: () => '', nvRecallBlock: () => '', nvFactsBlock: () => '',
    offlineTextTurn: () => !online && !live,   /* نفس عقد الصفحة: !!(OFF.on && !liveOn) */
    /* مؤشر «مشغول» في الشريط: حالة عرض، مش موضوع التست. */
    novaSetBusy: noop,
    setCaption: noop, doneLine: () => '', speakReply: (line) => captured.push(['speak', line]),
    findMemories: async () => [], gkey: () => 'fixture-not-a-real-key',
    buildOrder: () => (online ? ['gemini'] : []), provCfg: () => ({ convMsgs: 10 }),
    chatGemini: async (s) => { captured.push(['gemini', s]); return { ok: true, reply }; },
    chatOAI: async (p, s) => { captured.push([p, s]); return { ok: true, reply }; },
    localAnswer: async () => (online ? { ok: false } : { ok: true, text: reply, tier: 'fixture' }),
    closeDrawer: noop, loadRecent: async () => {}, chatsSave: async () => {}
  });
  ctx.window = ctx;
  for (const source of Object.values(sources)) { vm.runInContext(source, ctx); }
  /* بوابة الكتب (booksAsked) بتعيش بره المقاطع اللي الهارنس بيحمّلها، وsend() بتناديها قبل أي
     مزوّد — من غيرها الصفحة بتقع بـReferenceError جوّه الـtry وكل التستات بتفشل بلا سبب ظاهر. */
  vm.runInContext(between('var BOOKS_WORD=', 'async function localAnswer('), ctx);
  /* بوابة الكتب (booksAsked) بتعيش بره المقاطع اللي الهارنس بيحمّلها، وsend() بتناديها قبل أي
     مزوّد — من غيرها الصفحة بتقع بـReferenceError جوّه الـtry وكل التستات بتفشل بلا سبب ظاهر. */
  vm.runInContext(between('var BOOKS_WORD=', 'async function localAnswer('), ctx);
  vm.runInContext(between('/* ===== شخصية واحدة =====', 'function addMsg(cls,text){'), ctx);
  vm.runInContext(between('var nvCoreCtx=null;', '\nsetTimeout(function(){try{brainInit();}'), ctx);
  vm.runInContext(between('async function clearChat(){', 'async function backupChat(){'), ctx);
  vm.runInContext(between('async function chatNew(){', 'function chatRename('), ctx);
  /* busy/ready متعرّفين جوّه المقاطع، فقيمة الـctx مش بتوصلهم. الهارنس بيقول الحالة اللي بيحاكيها. */
  vm.runInContext('busy=false; ready=true;', ctx);  /* الالتفاف اللي بيوصل البرومبت للمزوّد (nvWithRecall) بيتحمّل من الصفحة زي ما هو: ده الجزء اللي
     التست بيمرّ منه فعلاً، ومش هينفع نسخه. بيدوّر على الملخص والمقاطع؛ غيابهم في الهارنس بيرجّع
     البرومبت زي ما هو (نفس سلوك الصفحة). */
  vm.runInContext(between('function nvWithRecall(sys,msgs){', '/* ===== إجابة من الذاكرة المحلية'), ctx);

  return {
    ctx, input, messages, db, reply, steps,
    async send(text, source = 'typed') {
      input.value = text;
      captured.length = 0;
      await ctx.send(source);
      console.error('AFTER', JSON.stringify(messages.slice(-4)), 'cap=', JSON.stringify(captured.map(c=>c[0])));
      return captured.slice();
    }
  };
}

const kinds = (calls) => calls.map((c) => c[0]);

test('the page loads the core and marks only the two typed controls', () => {
  const order = [
    '<script src="nova-core/log.js"></script>',
    '<script src="nova-core/intent-engine.js"></script>',
    '<script src="nova-core/context-engine.js"></script>',
    '<script src="nova-core/core.js"></script>'
  ];
  let at = html.indexOf('<script src="gate-dialog.js"></script>');
  assert.ok(at > 0);
  for (const tag of order) {
    const next = html.indexOf(tag);
    assert.ok(next > at, `missing or out of order: ${tag}`);
    at = next;
  }
  assert.equal(html.split('NovaCore.planTurn(').length - 1, 1);
  assert.equal(html.split('function corePreflight(').length - 1, 1);
  assert.ok(html.includes('onkeydown="if(event.key===\'Enter\')send(\'typed\')"'));
  assert.ok(html.includes('id="sendBtn" onclick="send(\'typed\')"'));
});

test('a typed turn with a missing parameter asks, and no provider is called', async () => {
  const h = harness({ online: true });
  const calls = await h.send('افتح');
  assert.ok(!kinds(calls).includes('gemini'), 'the provider was called on an incomplete turn');
  const last = h.messages.at(-1);
  assert.equal(last.cls, 'bot');
  assert.ok(last.text.includes('إيه بالتحديد'));
  assert.equal(h.input.value, '');
  assert.ok(h.messages.some((m) => m.cls === 'me' && m.text === 'افتح'));
  assert.equal(h.db.messages.at(-1).text, last.text);
  assert.equal(h.db.messages.at(-2).text, 'افتح');
});

test('two equally fitting routes ask instead of picking one', async () => {
  const h = harness({ online: true });
  const calls = await h.send('افتح واتساب وابعت لساره اني جاي');
  assert.ok(!kinds(calls).includes('gemini'), 'the provider was called instead of asking');
  assert.ok(h.messages.at(-1).text.includes('مهمة'));
});

test('an impossible clock time asks again, and no provider is called', async () => {
  const h = harness({ online: true });
  const calls = await h.send('نبهني الساعه 25:30');
  assert.ok(!kinds(calls).includes('gemini'), 'the provider was called on an impossible time');
  assert.ok(h.messages.at(-1).text.includes('الساعة لازم تكون'));
});

test('a complete typed question keeps the existing model path and its reply', async () => {
  const h = harness({ online: true });
  const calls = await h.send('ايه الفرق بين الحديد والصلب؟');
  assert.deepEqual(kinds(calls), ['gemini'], JSON.stringify({ steps: h.steps, db: h.db.messages }));
  assert.equal(h.db.messages.at(-1).text, h.reply);
});

test('voice replies, live mode and attachments stay on the legacy path', async () => {
  for (const flags of [{ voice: true }, { live: true }, { attach: true }]) {
    const h = harness({ online: true, ...flags });
    const calls = await h.send('افتح');
    assert.ok(kinds(calls).includes('gemini'), JSON.stringify(flags));
    assert.equal(h.db.messages.at(-1).text, h.reply, JSON.stringify(flags));
    assert.ok(!h.messages.some((m) => m.cls === 'bot' && /بالتحديد|بمين|لازم تكون|مهمة/.test(m.text)), JSON.stringify(flags));
  }
});

test('a non-typed source is never preflighted', async () => {
  const h = harness({ online: true });
  const calls = await h.send('افتح', 'voice');
  assert.deepEqual(kinds(calls), ['gemini']);
});

test('a money request is not intercepted by this adapter', async () => {
  const h = harness({ online: true });
  const calls = await h.send('حول 500 جنيه لحساب محمد');
  assert.deepEqual(kinds(calls), ['gemini']);
});

test('a follow-up answer asks the next parameter, then a complete plan uses the normal path', async () => {
  const h = harness({ online: true });
  let calls = await h.send('ابعت رساله');
  assert.ok(!kinds(calls).includes('gemini'), 'the provider was called on a bare send request');
  assert.ok(h.messages.at(-1).text.includes('بمين'));
  calls = await h.send('ساره');
  assert.ok(!kinds(calls).includes('gemini'), 'the provider was called before the plan was complete');
  assert.ok(h.messages.at(-1).text.includes('أقول إيه'));
  calls = await h.send('اني وصلت خلاص');
  assert.deepEqual(kinds(calls), ['gemini']);
  assert.equal(h.db.messages.at(-1).text, h.reply);
});

test('clearing the chat clears the core session context', async () => {
  const h = harness({ online: true });
  await h.send('ابعت رساله');
  assert.ok(h.messages.at(-1).text.includes('بمين'));
  await h.ctx.clearChat();
  const calls = await h.send('ساره');
  assert.deepEqual(kinds(calls), ['gemini']);
  assert.equal(h.db.messages.at(-1).text, h.reply);
});

test('switching to another chat clears the core session context', async () => {
  const h = harness({ online: true });
  await h.send('ابعت رساله');
  assert.ok(h.messages.at(-1).text.includes('بمين'));
  await h.ctx.chatSwitch('c1');
  const calls = await h.send('ساره');
  assert.deepEqual(kinds(calls), ['gemini']);
  assert.equal(h.db.messages.at(-1).text, h.reply);
});

test('the shipped chatNew path clears the core session context', async () => {
  const h = harness({ online: true });
  await h.send('ابعت رساله');
  assert.ok(h.messages.at(-1).text.includes('بمين'));
  assert.equal(h.ctx.nvCoreCtx.snapshot().pending.slot, 'recipient');
  await h.ctx.chatNew();
  assert.ok(h.ctx.CHATS.length >= 2);
  assert.equal(h.ctx.CUR, h.ctx.CHATS[h.ctx.CHATS.length - 1].id);
  assert.equal(h.ctx.nvCoreCtx, null);
  const calls = await h.send('ساره');
  assert.deepEqual(kinds(calls), ['gemini']);
  assert.equal(h.db.messages.at(-1).text, h.reply);
});

test('the adapter dispatches nothing and decides no permission', async () => {
  const h = harness({ online: true });
  const calls = await h.send('افتح');
  /* التخطيط بقى NovaCore.planTurn (جافاسكريبت)، مش جسر Android.nova2: اللي بيتقاس إن الـpreflight
     سأل، وإن مفيش مزوّد اتنادى، وإن المخطِّط نفسه مابينفّذش ومابيقررش صلاحية. */
  assert.ok(!kinds(calls).includes('gemini'), 'the provider was called on an incomplete turn');
  assert.ok(h.messages.some((m) => m.cls === 'bot'), 'the preflight did not ask');
  assert.equal(h.ctx.Android.openApp, undefined);
  assert.equal(h.ctx.runTool, undefined);
  const probe = h.ctx.NovaCore.planTurn({ text: 'ابعت رساله لساره اني وصلت' });
  assert.equal(probe.executed, false);
  assert.ok(probe.plan.every((step) => step.executed === false));
  assert.equal(probe.personality, null);
  assert.ok(probe.warnings.includes('personality_unavailable'));
});
