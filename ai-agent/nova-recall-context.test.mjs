// The block of recalled memory that goes into the prompt. Three rules: it only appears when there
// is something to recall, it is capped (900 chars, 3 lines), and when there is nothing the prompt is
// byte-for-byte what it was before.
//
// Run: node --test ai-agent/nova-recall-context.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const page = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');

function fn(name, next) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i >= 0, name + ' is missing');
  const j = page.indexOf('function ' + next + '(', i);
  assert.ok(j > i, 'cannot delimit ' + name);
  return page.slice(i, j);
}

function load(searchResult) {
  const src = [
    'var __hits=' + JSON.stringify(searchResult) + ';',
    'function nvRecallBridge(){return {search:function(){return JSON.stringify(__hits);}};}',
    fn('nvRecallBlock', 'nvWithRecall'),
    fn('nvWithRecall', 'nvRecallStats'),
    'globalThis.__b=nvRecallBlock;globalThis.__w=nvWithRecall;',
  ].join('\n');
  const ctx = vm.createContext({ Date: Date });
  vm.runInContext(src, ctx);
  return { block: ctx.__b, withRecall: ctx.__w };
}

const LONG = 'كلام طويل جدا عن الفاتورة والموعد ' + 'ا'.repeat(500);

test('nothing recalled means the prompt is untouched', () => {
  const a = load([]);
  const sys = 'انت نوفا.';
  assert.equal(a.block('احجز لي تذكرة بكرة الصبح'), '');
  assert.equal(a.withRecall(sys, [{ role: 'user', text: 'احجز لي تذكرة بكرة الصبح' }]), sys);
});

test('a short question does not pay for a search', () => {
  const a = load([{ r: 'user', t: 'الفاتورة', ts: 1 }]);
  assert.equal(a.block('الفاتورة'), '');
});

test('a real hit is added as one labelled block', () => {
  const a = load([{ r: 'user', t: 'فاتورة النت وصلت ٤٠٠ جنيه', ts: Date.UTC(2026, 11, 18) }]);
  const out = a.block('فاضل إيه في فاتورة النت');
  assert.ok(out.includes('سياق من ذاكرة فتحي'), 'no label');
  assert.ok(out.includes('فاتورة النت وصلت'), 'the line is missing');
  assert.ok(out.includes('فتحي:'), 'the speaker is not named');
});

test('the block stays inside its cap', () => {
  const a = load([
    { r: 'user', t: LONG, ts: 1 },
    { r: 'model', t: LONG, ts: 2 },
    { r: 'user', t: LONG, ts: 3 },
    { r: 'user', t: LONG, ts: 4 },
  ]);
  const out = a.block('فاتورة النت والموعد بتاعها');
  assert.ok(out.length <= 900 + 120, 'block too big: ' + out.length);
  const lines = out.split('\n').filter((l) => l.startsWith('- '));
  assert.ok(lines.length <= 3, 'more than three lines: ' + lines.length);
  for (const l of lines) assert.ok(l.length <= 320, 'a line is not clipped: ' + l.length);
});

test('every provider turn gets the block, retry included', () => {
  const body = page.slice(page.indexOf('async function nvAskProvider'), page.indexOf('if(window.__nvGroupTurn){', page.indexOf('async function nvAskProvider')));
  assert.ok(body.includes('nvWithRecall(sys,msgs)'), 'the provider path never recalls');
  assert.ok(body.includes('chatGemini(sysR,msgs'), 'gemini is called without the block');
  assert.ok(body.includes('chatOAI(pv,sysR,msgs'), 'the other providers are called without the block');
  const retry = body.slice(body.indexOf('await new Promise'));
  assert.ok(retry.includes('chatGemini(sysR,msgs'), 'the retry drops the block');
  assert.ok(!/chatGemini\(sys,msgs/.test(body), 'a call still uses the bare prompt');
});

test('a failing search never breaks a reply', () => {
  const block = fn('nvRecallBlock', 'nvWithRecall');
  assert.ok(block.includes('catch(e){return \'\';}'), 'a thrown search would take the turn down');
  const wrap = fn('nvWithRecall', 'nvRecallStats');
  assert.ok(wrap.includes('catch(e){return sys;}'), 'the wrapper does not fall back to the bare prompt');
});
