// Fathy: "المفروض لما يبقى في خطا هو يحاول ترميم نفسه". Before any failure line the whole request
// is retried once, on a different model. One attempt, and the owner's chosen model is put back.
//
// Run: node --test ai-agent/self-repair.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const at = page.indexOf('async function repairAsk(');
assert.ok(at > 0, 'repairAsk is missing');
let depth = 0, i = page.indexOf('{', at), start = at;
for (; i < page.length; i++) { if (page[i] === '{') depth++; else if (page[i] === '}') { depth--; if (!depth) break; } }
const code = page.slice(start, i + 1);

function run({ models, startIdx, answer, key = 'k' }) {
  const calls = [], logs = [];
  const ctx = {
    console, JSON, String, Number,
    GMODELS: models, gmIdx: startIdx,
    gkey: () => key,
    personaLead: () => 'أنا نوفا',
    nvLog: (k, m) => logs.push(k + ':' + m),
    nvAsk: async (p) => { calls.push({ p, model: ctx.GMODELS[ctx.gmIdx] }); return answer(ctx.GMODELS[ctx.gmIdx], p); }
  };
  vm.createContext(ctx);
  vm.runInContext(code, ctx);
  return { ctx, calls, logs };
}

test('a failed turn is retried on another model and answers', async () => {
  const r = run({
    models: ['a', 'b', 'c'], startIdx: 0,
    answer: (m) => (m === 'b' ? 'رد من ب' : null)
  });
  const out = await r.ctx.repairAsk('السؤال');
  assert.equal(out.text, 'رد من ب', 'the repair did not answer');
  assert.equal(out.model, 'b', 'the repair does not name the model that answered');
  assert.equal(r.calls[0].model, 'b', 'it did not start from a different model');
});

test('the owner\'s chosen model is put back after the repair', async () => {
  const r = run({ models: ['a', 'b'], startIdx: 1, answer: () => 'ok' });
  await r.ctx.repairAsk('x');
  assert.equal(r.ctx.gmIdx, 1, 'the repair left the index moved');
});

test('every model failing returns null, and each failure is logged', async () => {
  const r = run({ models: ['a', 'b'], startIdx: 0, answer: () => { throw new Error('429'); } });
  const out = await r.ctx.repairAsk('x');
  assert.equal(out, null, 'a repair with no answer did not return null');
  assert.equal(r.calls.length, 2, 'it did not try every model');
  assert.ok(r.logs.filter((l) => l.startsWith('warn:')).length === 2, 'failures are not logged');
});

test('no key means no repair attempt at all', async () => {
  const r = run({ models: ['a'], startIdx: 0, answer: () => 'x', key: '' });
  assert.equal(await r.ctx.repairAsk('x'), null);
  assert.equal(r.calls.length, 0, 'it called the provider without a key');
});

test('the turn retries before it falls back, and only once', () => {
  const call = page.indexOf('await repairAsk(_t)');
  const local = page.indexOf('var _fl=await localAnswer(');
  assert.ok(call > 0 && local > call, 'the repair does not run before the local fallback');
  assert.ok(page.includes('!window.__nvRepairTried'), 'nothing stops a repair loop');
  assert.ok(page.includes('window.__nvRepairTried=0;'), 'the repair flag is never reset per turn');
});
