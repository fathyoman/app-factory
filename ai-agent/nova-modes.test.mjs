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
