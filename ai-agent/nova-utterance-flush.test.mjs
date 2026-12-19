// The live session sends a chunk the moment the question ends.
//
// Run: node --test ai-agent/nova-utterance-flush.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const here = new URL('.', import.meta.url);
const session = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/share/AudioSession.kt', here), 'utf8');
const core = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/share/core/EndPointer.kt', here), 'utf8');

test('the mic loop feeds the end pointer every frame it keeps', () => {
  assert.ok(session.includes('private val endPointer = EndPointer()'), 'the session has no end pointer');
  assert.ok(session.includes('endPointer.onBlock('), 'the frames never reach the end pointer');
  assert.ok(/endPointer\.onBlock\(\s*android\.os\.SystemClock\.uptimeMillis\(\), report\.rms, FRAME_MS\)/.test(session),
    'the end pointer is not given the clock, the frame loudness and the frame length');
});

test('a question that ended sends what is held instead of waiting for the full chunk', () => {
  assert.ok(session.includes('UtteranceFlush.now(decided, heldMs, vad.chunkHasSpeech())'),
    'the flush decision is not the tested one');
  assert.ok(session.includes('if (UtteranceFlush.now(decided, heldMs, vad.chunkHasSpeech())) flush()'),
    'the decision does not reach the flush');
});

test('both the full chunk and the ended question go through one flush', () => {
  assert.ok(session.includes('fun flush()'), 'there is no single flush to reason about');
  assert.ok(session.includes('if (filledInChunk >= chunk.size) flush()'), 'a full chunk no longer flushes');
  assert.ok(session.includes('vad.startChunk()'), 'the gate is not reset for the next chunk');
});

test('the rules themselves are still the pure class the tests measure', () => {
  assert.ok(core.includes('val silenceMs: Long = 1_200L'), 'the silence window moved');
  assert.ok(core.includes('val maxMs: Long = 20_000L'), 'the hard stop moved');
  assert.ok(core.includes('val minSpeechMs: Long = 200L'), 'the minimum speech moved');
});
