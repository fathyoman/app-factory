// Speaking speed: the phone engine has one, Nova never touched it, and the settings row lets him pick.
//
// Run: node --test ai-agent/nova-tts-rate.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const native = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/speech/NovaSpeech.java', import.meta.url), 'utf8');
const bridge = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');

test('the settings row offers a few speeds and marks the current one', () => {
  assert.ok(page.includes('سرعة الكلام'), 'no speed row');
  assert.ok(page.includes("document.getElementById('nvTtsRateRow')"), 'the row is not in settings');
  assert.ok(page.includes('window.openSettings.__nvTtsRate=1'), 'the settings wrapper can be applied twice');
  for (const r of ['0.75', '1', '1.25', '1.5']) {
    assert.ok(page.includes(`['${r}',`), `speed ${r} is not offered`);
  }
});

test('the row reads and writes the speed through the phone bridge', () => {
  assert.ok(page.includes('NovaVoice.ttsRate'), 'the row never reads the saved speed');
  assert.ok(page.includes('NovaVoice.setTtsRate(parseFloat(r[0]))'), 'the row never saves a speed');
  assert.ok(bridge.includes('@JavascriptInterface public float ttsRate()'), 'no ttsRate on the bridge');
  assert.ok(bridge.includes('@JavascriptInterface public void setTtsRate(final float rate)'), 'no setTtsRate on the bridge');
  assert.ok(bridge.includes('speech().speechRate()') && bridge.includes('speech().setRate(rate)'), 'the bridge does not reach the speech owner');
});

test('the speed is stored, clamped, and applied to every utterance', () => {
  assert.ok(native.includes('private static final String PREF_RATE'), 'the speed is not stored');
  assert.ok(native.includes('public float speechRate()'), 'nothing reports the speed');
  assert.ok(native.includes('public void setRate(final float rate)'), 'nothing sets the speed');
  assert.ok(native.includes('RATE_MIN = 0.5f'), 'slow end is not bounded');
  assert.ok(native.includes('RATE_MAX = 2f'), 'fast end is not bounded');
  assert.ok(native.includes('tts.setSpeechRate(speechRate())'), 'the engine never gets the speed');
  assert.ok(native.includes('tts_rate_chosen'), 'the change is not logged');
});

test('the speed is applied even when no voice was named', () => {
  const applyVoice = native.slice(native.indexOf('private void applyVoice()'));
  const rateAt = applyVoice.indexOf('setSpeechRate(speechRate())');
  const voiceReturn = applyVoice.indexOf('if (name == null || name.length() == 0) { return; }');
  assert.ok(rateAt > 0, 'no rate in applyVoice');
  assert.ok(voiceReturn > rateAt, 'the unnamed-voice path returns before the speed is applied');
});
