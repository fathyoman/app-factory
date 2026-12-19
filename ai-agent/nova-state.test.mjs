// The honest state sentence: every claim comes from a value the caller passed, and a thing that is
// missing is reported as missing instead of being assumed.
//
// Run: node --test ai-agent/nova-state.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const src = fs.readFileSync(new URL('./nova-state.js', import.meta.url), 'utf8');
const ctx = vm.createContext({});
vm.runInContext(src + '\n;globalThis.__s=NovaState;', ctx);
const S = ctx.__s;

const ALL = { providerName: 'Gemini', online: true, speaker: true, mic: true, localModel: true, memory: 12 };

test('a fully working phone is described with every fact present', () => {
  const lines = S.describe(ALL);
  assert.equal(lines.length, 6);
  assert.ok(lines.every((l) => l.ok));
  assert.equal(S.missing(ALL).length, 0);
});

test('a missing thing is named as missing, never assumed', () => {
  const s = { providerName: '', online: false, speaker: false, mic: false, localModel: false, memory: 0 };
  const lines = S.describe(s);
  assert.ok(lines.every((l) => !l.ok));
  assert.deepEqual(Array.from(S.missing(s)), ['provider', 'network', 'speaker', 'mic', 'local', 'memory']);
});

test('nothing passed in is not reported as true', () => {
  const lines = S.describe({});
  assert.ok(lines.every((l) => !l.ok), 'an empty state must not claim anything works');
});

test('the sentence reads as one Arabic line, in a fixed order', () => {
  const out = S.sentence(ALL);
  assert.ok(out.endsWith('.'));
  assert.equal(out.indexOf('المزوّد'), 0);
  assert.ok(out.indexOf('المزوّد') < out.indexOf('النت'));
  assert.ok(out.indexOf('النت') < out.indexOf('الصوت'));
});

test('a local model that is there and a memory with messages are both stated', () => {
  const out = S.sentence({ providerName: 'Groq', online: true, speaker: true, mic: false, localModel: true, memory: 3 });
  assert.ok(out.includes('Groq'));
  assert.ok(out.includes('3 رسالة'));
  assert.ok(out.includes('الميك مش متاح'));
});

// One source for the headline: the device report opens with the same sentence, so the two cannot
// describe the phone differently.
test('the device report opens with the state sentence', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  const i = page.indexOf('function capStatus(){');
  assert.ok(i > 0, 'capStatus is gone');
  const body = page.slice(i, i + 900);
  assert.ok(body.includes('NovaState.sentence(nvStateFacts())'), 'capStatus no longer uses the one state sentence');
  assert.ok(page.includes('window.nvStateFacts=function(){'), 'the facts collector is gone');
  assert.ok(page.includes('<script src="nova-state.js"></script>'), 'the module is not loaded by the page');
});
