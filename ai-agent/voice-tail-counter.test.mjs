// The voice panel must show whether the last reply played to its end, as a fact from the audio
// clock rather than an impression. tailNote() records it; tailRow() is what the panel renders.
//
// Run: node --test ai-agent/voice-tail-counter.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const html = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');

function block(marker) {
  const i = html.indexOf(marker);
  if (i < 0) { throw new Error('not found in index.html: ' + marker); }
  let j = html.indexOf('{', i);
  let depth = 0;
  for (; j < html.length; j++) {
    const c = html[j];
    if (c === '{') { depth++; } else if (c === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return html.slice(i, j);
}

const ctx = vm.createContext({ window: {} });
vm.runInContext([
  block('var TAILR='),
  block('function tailNote('),
  block('function tailRow('),
].join('\n') + '\n;globalThis.__f={tailNote,tailRow,TAILR};', ctx);
const { tailNote, tailRow, TAILR } = ctx.__f;

test('no reply yet says so instead of pretending', () => {
  const row = tailRow();
  assert.equal(row[2], 'g');
  assert.match(row[1], /لسه/);
});

test('a reply that played to its end reads as complete', () => {
  tailNote(4.2, 4.2);
  const row = tailRow();
  assert.equal(row[2], 'o', 'a complete reply must not be flagged');
  assert.match(row[1], /كامل/);
  assert.equal(TAILR.cut, 0);
});

test('a reply that stopped 200ms early reads as cut, and is counted', () => {
  tailNote(4.0, 4.2);
  const row = tailRow();
  assert.equal(row[2], 'r', 'a short reply must be flagged red');
  assert.match(row[1], /اتقطع/);
  assert.equal(TAILR.cut, 1);
  assert.match(row[3], /1 من 2/, 'the panel must show how many replies were cut: ' + row[3]);
});

test('a few milliseconds of clock rounding is not a cut', () => {
  const before = TAILR.cut;
  tailNote(4.15, 4.2);
  assert.equal(TAILR.cut, before, 'a 50ms difference is clock rounding, not a lost word');
});

test('a reply with no scheduled audio is not counted', () => {
  const before = TAILR.n;
  tailNote(0, 0);
  assert.equal(TAILR.n, before);
});
