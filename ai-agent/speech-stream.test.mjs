import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const context = { window: {} };
vm.runInNewContext(readFileSync(new URL('./speech-stream.js', import.meta.url), 'utf8'), context);
const stream = context.window.NovaSpeechStream;

test('flushes a completed Arabic sentence even when punctuation is at a network-chunk edge', () => {
  const got = stream.push('', 'أهلا بيك.', 8, 96);
  assert.deepEqual(Array.from(got.chunks), ['أهلا بيك.']);
  assert.equal(got.buffer, '');
});

test('starts speech from long unpunctuated streaming text at a safe word boundary', () => {
  const got = stream.push('', 'كلمة '.repeat(24), 8, 80);
  assert.ok(got.chunks.length > 0);
  assert.ok(got.chunks[0].length >= 8 && got.chunks[0].length <= 85);
  assert.equal(got.chunks[0].endsWith('كلمة'), true);
  assert.equal(got.chunks[0].endsWith('كلم'), false);
});

test('keeps short unfinished text until the stream ends', () => {
  const got = stream.push('', 'لسه الرد', 8, 96);
  assert.deepEqual(Array.from(got.chunks), []);
  assert.equal(stream.flush(got.buffer), 'لسه الرد');
});

test('carries the tail forward without losing or duplicating streamed characters', () => {
  let a = stream.push('', 'أول جملة. تاني', 8, 96);
  let b = stream.push(a.buffer, ' جملة.', 8, 96);
  assert.equal([...a.chunks, ...b.chunks].join(' '), 'أول جملة. تاني جملة.');
});
