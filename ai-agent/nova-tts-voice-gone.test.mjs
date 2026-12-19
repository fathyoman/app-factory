// A saved voice that the current engine does not have must be dropped, not silently ignored.
//
// Run: node --test ai-agent/nova-tts-voice-gone.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const native = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/speech/NovaSpeech.java', import.meta.url), 'utf8');

function applyVoice() {
  const i = native.indexOf('private void applyVoice()');
  assert.ok(i > 0, 'applyVoice is gone');
  let depth = 0, j = native.indexOf('{', i);
  const start = j;
  for (; j < native.length; j++) {
    if (native[j] === '{') depth++;
    else if (native[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return native.slice(start, j);
}

test('a voice that exists is still applied', () => {
  const body = applyVoice();
  assert.ok(body.includes('if (name.equals(v.getName())) { tts.setVoice(v); return; }'), 'the matching voice is not applied');
});

test('a voice the engine does not have is cleared and logged', () => {
  const body = applyVoice();
  assert.ok(body.includes('.remove("ttsVoice")'), 'the dead voice choice is kept forever');
  assert.ok(body.includes('tts_voice_gone'), 'the drop is not logged');
  const loop = body.indexOf('if (name.equals(v.getName()))');
  const drop = body.indexOf('.remove("ttsVoice")');
  assert.ok(drop > loop, 'the choice is cleared before the list is searched');
});

test('an empty voice list does not throw the choice away', () => {
  const body = applyVoice();
  assert.ok(body.includes('if (vs == null || vs.isEmpty()) { return; }'), 'a temporarily empty list would erase the choice');
});

test('the speed is still applied before the voice', () => {
  const body = applyVoice();
  assert.ok(body.indexOf('setSpeechRate(speechRate())') < body.indexOf('ttsVoice'), 'the speed was dropped from the voice path');
});
