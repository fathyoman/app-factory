// A reply that stops mid-sentence must not be handed over as a finished one. A stream that closes
// with no finishReason means the connection dropped: the text is a fragment, and the person reading
// it has to be told. nvStreamState is the decision, kept pure so it can be tested here.
//
// Run: node --test ai-agent/stream-complete.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const html = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');
const i = html.indexOf('function nvStreamState(');
assert.ok(i > 0, 'nvStreamState is missing from index.html');
let j = html.indexOf('{', i), depth = 0;
for (; j < html.length; j++) {
  if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
}
const ctx = vm.createContext({});
vm.runInContext(html.slice(i, j) + '\n;globalThis.__s=nvStreamState;', ctx);
const state = ctx.__s;

test('a stream that ends with STOP is a complete reply', () => {
  assert.deepEqual(JSON.parse(JSON.stringify(state('STOP', true))), { incomplete: false, reason: '' });
});

test('a stream that closes with no finishReason is incomplete, not a success', () => {
  const r = state('', true);
  assert.equal(r.incomplete, true);
  assert.equal(r.reason, 'no-finish', 'a dropped connection is the case this exists for');
});

test('a reply cut at the length limit is incomplete and named', () => {
  assert.equal(state('MAX_TOKENS', true).incomplete, true);
  assert.equal(state('MAX_TOKENS', true).reason, 'MAX_TOKENS');
  assert.equal(state('SAFETY', true).reason, 'SAFETY');
});

test('no text at all is never a complete reply', () => {
  assert.equal(state('STOP', false).incomplete, true);
  assert.equal(state('', false).reason, 'empty');
});
