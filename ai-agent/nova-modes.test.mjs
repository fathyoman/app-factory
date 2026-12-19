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
const ctx = vm.createContext({});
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

test('a failed or empty answer is discarded', () => {
  const r = M.choose([
    { provider: 'gemini', ok: false, text: '' },
    { provider: 'groq', ok: true, text: '' },
    { provider: 'openrouter', ok: true, text: 'تمام يا فتحي، الملف اترفع.' },
  ]);
  assert.equal(r.pick.provider, 'openrouter');
  assert.equal(r.reason, 'one');
});

test('nothing usable means nothing is shown as an answer', () => {
  const r = M.choose([{ provider: 'gemini', ok: false, text: 'خطأ' }, { provider: 'groq', ok: true, text: 'ok' }]);
  assert.equal(r.pick, null);
  assert.equal(r.reason, 'none');
});

test('among usable answers the longer one wins, ties go to the first provider', () => {
  const r = M.choose([
    { provider: 'gemini', ok: true, text: 'رد قصير خالص بس مقبول' },
    { provider: 'groq', ok: true, text: 'رد أطول بكتير وفيه تفاصيل أكتر للمستخدم' },
  ]);
  assert.equal(r.pick.provider, 'groq');
  assert.equal(r.reason, 'longest');

  const tie = M.choose([
    { provider: 'gemini', ok: true, text: 'نفس الطول بالظبط' },
    { provider: 'groq', ok: true, text: 'نفس الطول بالظبط' },
  ]);
  assert.equal(tie.pick.provider, 'gemini');
  assert.equal(tie.reason, 'tie-first');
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

test('group asks two providers and picks one answer by the fixed rules', () => {
  assert.ok(/NovaModes\.choose\(/.test(page), 'group no longer chooses between the answers');
  assert.ok(/window\.__nvGroupTurn=!!\(window\.NovaModes&&nvModeNow==='group'/.test(page), 'the group turn is not marked');
  assert.ok(/if\(window\.__nvGroupTurn\)\{window\.__nvSpeakStream=false;\}/.test(page), 'group would speak two answers at once');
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
