// The rolling summary was written to IndexedDB and never reached the model. This pins its return:
// one capped block, first, and byte-for-byte nothing when it is empty.
//
// Run: node --test ai-agent/nova-summary-context.test.mjs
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

function load(summary, hits) {
  const src = [
    'var summary=' + JSON.stringify(summary) + ';',
    'var __hits=' + JSON.stringify(hits || []) + ';',
    'function nvRecallBridge(){return {search:function(){return JSON.stringify(__hits);}};}',
    fn('nvSummaryBlock', 'nvWithRecall'),
    fn('nvRecallBlock', 'nvWithRecall'),
    fn('nvWithRecall', 'nvRecallStats'),
    'globalThis.__w=nvWithRecall;globalThis.__s=nvSummaryBlock;',
  ].join('\n');
  const ctx = vm.createContext({ Date: Date });
  vm.runInContext(src, ctx);
  return { withRecall: ctx.__w, summaryBlock: ctx.__s };
}

const SYS = 'انت نوفا.';
const ASK = 'فاضل إيه في فاتورة النت الشهر ده';

test('an empty summary adds nothing at all', () => {
  const a = load('', []);
  assert.equal(a.summaryBlock(), '');
  assert.equal(a.withRecall(SYS, [{ role: 'user', text: ASK }]), SYS);
});

test('a saved summary reaches the prompt, capped', () => {
  const long = 'ملخص '.repeat(200);
  const a = load(long, []);
  const out = a.withRecall(SYS, [{ role: 'user', text: ASK }]);
  assert.ok(out.startsWith(SYS), 'the system prompt moved');
  assert.ok(out.includes('ملخص الكلام القديم'), 'the summary block is missing');
  assert.ok(out.length - SYS.length <= 400 + 80, 'the summary block is not capped: ' + (out.length - SYS.length));
});

test('the summary comes before the recalled lines', () => {
  const a = load('فتحي كان بيسأل عن الفاتورة', [{ r: 'user', t: 'فاتورة النت ٤٠٠ جنيه', ts: 1 }]);
  const out = a.withRecall(SYS, [{ role: 'user', text: ASK }]);
  const s = out.indexOf('ملخص الكلام القديم');
  const r = out.indexOf('سياق من ذاكرة فتحي');
  assert.ok(s >= 0 && r >= 0, 'one of the blocks is missing');
  assert.ok(s < r, 'the recalled lines come before the summary');
});

test('the provider path is the only place that has to change, and it uses this', () => {
  const body = page.slice(page.indexOf('async function nvAskProvider'), page.indexOf('if(window.__nvGroupTurn){', page.indexOf('async function nvAskProvider')));
  assert.ok(body.includes('nvWithRecall(sys,msgs)'), 'the provider path does not call the composer');
  assert.ok(!/chatGemini\(sys,msgs/.test(body), 'a call bypasses the composer');
  const wrap = fn('nvWithRecall', 'nvRecallStats');
  assert.ok(wrap.includes('catch(e){return sys;}'), 'a thrown block would break the turn');
});
