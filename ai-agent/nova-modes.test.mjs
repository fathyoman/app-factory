// Single / Auto / Group, and the rule that a phone tool runs once per request even when the same
// question reached two models.
//
// Run: node --test ai-agent/nova-modes.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const src = fs.readFileSync(path.join(HERE, 'nova-modes.js'), 'utf8');
/* AbortController من عند node: الصفحة بتستخدم اللي في المتصفح، والاختبار بيقيس نفس السلوك. */
const ctx = vm.createContext({ AbortController });
vm.runInContext(src + '\n;globalThis.__m=NovaModes;', ctx);
const M = ctx.__m;
const ORDER = ['gemini', 'groq', 'openrouter', 'pollinations'];

test('single calls the chosen provider only, so a failure is visible', () => {
  assert.deepEqual([...M.plan('single', ORDER)], ['gemini']);
});

test('auto keeps the whole order, which is the existing fallback', () => {
  assert.deepEqual([...M.plan('auto', ORDER)], ORDER);
});

test('group calls two different providers, never the same one twice', () => {
  const p = [...M.plan('group', ['gemini', 'gemini', 'groq'])];
  assert.deepEqual(p, ['gemini', 'groq']);
  assert.deepEqual([...M.plan('group', ['gemini'])], ['gemini'], 'one usable provider still works alone');
});

test('an unknown mode falls back to auto, not to something invented', () => {
  assert.equal(M.norm('team'), 'auto');
  assert.equal(M.norm(''), 'auto');
  assert.equal(M.norm('SINGLE'), 'single');
});

/* ===== المسابقة =====
 * الأزمنة هنا حقيقية (مؤقتات نود) والمزوّدين مزيفين: اللي بيتقاس هو سلوك القاعدة نفسها،
 * مش زمن شبكة حقيقي. زمن جوجل وGroq الفعلي محتاج جهاز. */
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

test('a failed or empty answer is discarded, and the other one wins', async () => {
  const r = await M.race(['gemini', 'groq'], async (p) => {
    if (p === 'gemini') { throw new Error('429'); }
    return { ok: true, text: 'تمام يا فتحي، الملف اترفع.' };
  });
  assert.equal(r.winner.item, 'groq');
  assert.equal(r.calls, 2);
});

test('nothing usable means nothing is shown as an answer', async () => {
  const r = await M.race(['gemini', 'groq'], async () => ({ ok: false, text: '' }));
  assert.equal(r.winner, null);
});

test('the first usable answer wins, and the turn stops waiting for the slower model', async () => {
  const ask = async (p) => {
    await sleep(p === 'fast' ? 40 : 400);
    return { ok: true, text: 'رد صالح من ' + p + ' فيه كلام كفاية' };
  };
  const t0 = Date.now();
  const race = await M.race(['fast', 'slow'], ask);
  const raceMs = Date.now() - t0;
  const allT0 = Date.now();
  await Promise.all(['fast', 'slow'].map(ask));
  const allMs = Date.now() - allT0;
  assert.equal(race.winner.item, 'fast');
  assert.ok(raceMs < allMs / 2, 'the race waited for the slow model: ' + raceMs + 'ms vs ' + allMs + 'ms');
  console.log('# measured: race ' + raceMs + 'ms, waiting for both ' + allMs + 'ms (fast 40ms, slow 400ms)');
});

test('a fast empty answer does not beat a slower real one', async () => {
  const ask = async (p) => {
    await sleep(p === 'fast' ? 20 : 120);
    return p === 'fast' ? { ok: true, text: '' } : { ok: true, text: 'أهلا يا فتحي، الحساب اتجدد.' };
  };
  const r = await M.race(['fast', 'slow'], ask);
  assert.equal(r.winner.item, 'slow', 'an empty answer was accepted as the winner');
});

test('a provider that throws is a failure, not a crash', async () => {
  const r = await M.race(['a', 'b'], async () => { throw new Error('network'); });
  assert.equal(r.winner, null);
  assert.equal(r.answers.length, 2);
  assert.match(r.answers[0].res.err, /network/);
});

test('the same tool call runs once per request, however many models asked for it', () => {
  M.reset();
  assert.equal(M.toolOnce('t1', 'send_sms:{"to":"x"}'), true);
  assert.equal(M.toolOnce('t1', 'send_sms:{"to":"x"}'), false, 'the second model must not send again');
  assert.equal(M.toolOnce('t1', 'send_sms:{"to":"y"}'), true, 'a different call is a different call');
  assert.equal(M.toolOnce('t2', 'send_sms:{"to":"x"}'), true, 'a new request starts clean');
  M.forget('t1');
  assert.equal(M.toolOnce('t1', 'send_sms:{"to":"x"}'), true);
});

test('one tool run serves both models of a group turn', async () => {
  M.reset();
  let runs = 0;
  const fn = () => { runs++; return new Promise((r) => setTimeout(() => r('42'), 5)); };
  const [a, b] = await Promise.all([
    M.runOnce('req-1', 'weather:{}', fn),
    M.runOnce('req-1', 'weather:{}', fn),
  ]);
  assert.equal(runs, 1, 'the tool ran twice');
  assert.equal(a, '42');
  assert.equal(b, '42');
});

test('a different call in the same turn is not shared', async () => {
  M.reset();
  const calls = [];
  const fn = (v) => { calls.push(v); return Promise.resolve(v); };
  assert.equal(await M.runOnce('req-2', 'a:{}', () => fn('a')), 'a');
  assert.equal(await M.runOnce('req-2', 'b:{}', () => fn('b')), 'b');
  assert.deepEqual(calls, ['a', 'b']);
});

test('a failed tool run does not poison the next attempt', async () => {
  M.reset();
  let n = 0;
  const boom = () => { n++; return Promise.reject(new Error('offline')); };
  await assert.rejects(() => M.runOnce('req-3', 'net:{}', boom), /offline/);
  await assert.rejects(() => M.runOnce('req-3', 'net:{}', boom), /offline/);
  assert.equal(n, 2, 'the failure was cached instead of retried');
});

test('forgetting a request drops its shared runs', async () => {
  M.reset();
  let n = 0;
  const fn = () => { n++; return Promise.resolve(n); };
  await M.runOnce('req-4', 'x:{}', fn);
  M.forget('req-4');
  assert.equal(await M.runOnce('req-4', 'x:{}', fn), 2);
});

// The modes are only real if the turn reads them. These pin the wiring in index.html, because the
// failure they prevent is silent: a stored mode that nothing consults.
const page = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');

test('the turn asks the modes which providers it may call', () => {
  assert.ok(/var nvModeNow=window\.nvMode\?nvMode\(\):'auto';/.test(page), 'the turn no longer reads the chosen mode');
  assert.ok(/NovaModes\.plan\(nvModeNow,order\)/.test(page), 'the provider order no longer comes from the mode');
});

test('group races two providers and takes the first usable answer', () => {
  assert.ok(/NovaModes\.race\(nvPlan,/.test(page), 'group no longer races the providers');
  assert.ok(page.indexOf('NovaModes.choose') < 0, 'the old longest-answer rule is still in the page');
  assert.ok(/window\.__nvGroupTurn=!!\(window\.NovaModes&&nvModeNow==='group'/.test(page), 'the group turn is not marked');
  assert.ok(/if\(window\.__nvGroupTurn\)\{window\.__nvSpeakStream=false;window\.__nvStream=null;\}/.test(page), 'group would speak or paint two answers at once');
});

test('a pinned model is parsed out of the stored key, and an unknown provider is not a pin', () => {
  assert.equal(M.pinKey(M.parsePin('local:1.7b')), 'local:1.7b');
  assert.equal(M.pinKey(M.parsePin('gemini')), 'gemini');
  assert.equal(M.parsePin('openai-legacy:gpt-4'), null);
  assert.equal(M.parsePin(''), null);
  assert.equal(M.parsePin(null), null);
});

test('a tool runs once per turn when two models ask for it', () => {
  assert.ok(/function nvToolExec\(name,args,run\)\{/.test(page), 'the shared tool gate is gone');
  assert.ok(/return NovaModes\.runOnce\(window\.__nvReqId,/.test(page), 'the gate no longer shares one run');
  const uses = page.match(/await nvToolExec\(/g) || [];
  assert.equal(uses.length, 2, 'both provider loops have to go through the gate');
});

test('the choice is offered in settings, not only stored', () => {
  assert.ok(/MODES=\[\['single',/.test(page), 'the settings row no longer lists the modes');
  assert.ok(/\['group',/.test(page), 'group is not offered');
  assert.ok(/nvSetMode\(m\[0\]\)/.test(page), 'the row does not save the choice');
  assert.ok(/document\.getElementById\('nvModeRow'\)/.test(page), 'the row is not added to the settings body');
});

/* ===== إلغاء الخاسر في «اتنين مع بعض» ===== */

test('أول ما الفايز يرد، الخاسر بيتلغى فعلًا: صفر طلبات شغالة بعد الرد', async () => {
  let loserSignal = null;
  const ask = (item, ctl) => {
    if (item === 'a') { return Promise.resolve({ ok: true, text: 'answer a is long enough' }); }
    loserSignal = ctl.signal;
    return new Promise((_, rej) => {
      ctl.signal.addEventListener('abort', () => rej(Object.assign(new Error('aborted'), { name: 'AbortError' })));
    });
  };
  const r = await M.race(['a', 'b'], ask);
  assert.equal(r.winner.item, 'a');
  assert.equal(r.aborted, 1, 'الخاسر مااتلغاش');
  assert.equal(loserSignal.aborted, true, 'الإشارة اللي وصلت للخاسر مش ملغية');
  assert.equal(r.live, 0, 'لسه فيه طلب شغال بعد ما الرد وصل: ' + r.live);
});

test('الملغي مش فشل: رد الخاسر بعد الإلغاء مايدخلش في رسالة الفشل', async () => {
  const ask = (item, ctl) => {
    if (item === 'a') { return Promise.resolve({ ok: true, text: 'the winner answered first' }); }
    return new Promise((_, rej) => { ctl.signal.addEventListener('abort', () => rej(Object.assign(new Error('aborted'), { name: 'AbortError' }))); });
  };
  const r = await M.race(['a', 'b'], ask);
  assert.equal(r.answers.map((x) => x.item).join(','), 'a', 'رد ملغي اتسجل كأنه إجابة');
});

test('لما مفيش فايز، كل الطلبات بتبقى خلصت: مفيش طلب معلّق', async () => {
  const ask = (item) => Promise.resolve({ ok: false, text: '', err: item + ' failed' });
  const r = await M.race(['a', 'b'], ask);
  assert.equal(r.winner, null);
  assert.equal(r.live, 0);
  assert.equal(r.answers.length, 2, 'الفشلين لازم يظهروا في الرسالة');
});

test('النداء بيوصّل الإلغاء للمزوّد نفسه (الصفحة)، مش بيسيبه على الشاشة', () => {
  const page = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');
  assert.match(page, /NovaModes\.race\(nvPlan,function\(pp,ctl\)/, 'النداء مش بياخد وحدة الإلغاء');
  assert.match(page, /nvAskProvider\(pp,ctl\)/, 'المزوّد مش مستلم الإلغاء');
  assert.match(page, /function fetchT\(url,opts,ms,outer\)/, 'fetchT مش بياخد إشارة من برّه');
  assert.match(page, /chatOAI\(pv,sysR,msgs,P\.keyField\?localStorage\.getItem\(P\.keyField\):null,_pinM,_sig\)/, 'chatOAI مش مستلم الإشارة');
  assert.match(page, /chatGemini\(sysR,msgs,gkey\(\),_pinM,_sig\)/, 'chatGemini مش مستلم الإشارة');
  assert.match(page, /aborted='\+nvRace\.aborted\+' live='\+nvRace\.live/, 'الأرقام مش بتتسجل في سجل التشخيص');
});
