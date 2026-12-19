// The voice engine choice: the phone's installed engines are offered, the choice is saved natively,
// and the default stays one of the options.
//
// Run: node --test ai-agent/nova-tts-engine.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const native = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/speech/NovaSpeech.java', import.meta.url), 'utf8');

test('the phone is asked for its engines, not assumed to have one', () => {
  assert.ok(page.includes('NovaVoice.ttsEnginesJson'), 'the page never asks the phone for its engines');
  assert.ok(page.includes('function nvTtsEngList()'), 'the list has no reader');
  assert.ok(page.includes('مش لاقي أكتر من محرك صوت'), 'an empty list has no honest message');
});

test('choosing an engine is saved on the phone, and the current one goes back to default', () => {
  assert.ok(page.includes("NovaVoice.setTtsEngine(e.on?'':e.name)"), 'the choice is not sent to the phone');
  assert.ok(page.includes("(e.on?'#2563eb':'#334155')"), 'the chosen engine is not marked');
});

test('the native side keeps the choice and creates the engine with it', () => {
  assert.ok(native.includes('public String enginesJson()'), 'no enginesJson on the speech owner');
  assert.ok(native.includes('public void setEngine(final String name)'), 'no setEngine on the bridge');
  assert.ok(native.includes('PREF_ENGINE'), 'the choice is not stored');
  assert.ok(native.includes('new TextToSpeech(ctx, init, want)'), 'the chosen engine is never used');
  assert.ok(native.includes('want.isEmpty() ? new TextToSpeech(ctx, init)'), 'the default path was dropped');
});

test('the web bridge exposes the engine list and the choice to the page', () => {
  const bridge = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');
  assert.ok(bridge.includes('@JavascriptInterface public String ttsEnginesJson()'), 'the page cannot read the engines');
  assert.ok(bridge.includes('@JavascriptInterface public void setTtsEngine(final String name)'), 'the page cannot save the choice');
  assert.ok(bridge.includes('speech().enginesJson()'), 'the bridge does not reach the speech owner');
  assert.ok(bridge.includes('speech().setEngine(name)'), 'the choice never reaches the speech owner');
});

test('the row lives in settings and is added once', () => {
  assert.ok(page.includes("document.getElementById('nvTtsEngRow')"), 'the row is not in settings');
  assert.ok(page.includes('window.openSettings.__nvTtsEng=1'), 'the settings wrapper can be applied twice');
});

test('the diagnostics line names the engine that will speak, not a placeholder', () => {
  const bridge = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');
  assert.ok(native.includes('public String engineName()'), 'nothing reports which engine speaks');
  assert.ok(native.includes('public int engineCount()'), 'nothing reports how many engines the phone has');
  assert.ok(native.includes('return String.valueOf(t.getDefaultEngine())'), 'the default engine is never read back');
  assert.ok(bridge.includes('jsJson(sp2.engineName())'), 'ttsInfo still sends an empty engine');
  assert.ok(bridge.includes('sp2.engineCount()'), 'ttsInfo still sends a placeholder count');
});

test('the voice panel says how many engines the phone has when there is more than one', () => {
  assert.ok(page.includes('si.engines>1'), 'the panel never mentions the count');
  assert.ok(page.includes("الجهاز فيه '+si.engines+' محركات"), 'the count has no wording');
});

test('a chosen engine that will not start falls back to the phone default, once', () => {
  assert.ok(native.includes('private void noEngine('), 'no fallback path when the engine refuses');
  assert.ok(native.includes('tts_engine_gone'), 'the fallback is never logged');
  assert.ok(native.includes('.remove(PREF_ENGINE)'), 'the dead choice is kept and retried forever');
  assert.ok(native.includes('createTts("")'), 'the default engine is never tried');
  assert.ok(native.includes('!engineFellBack'), 'the fallback can loop');
  assert.ok(native.includes('engineFellBack = false;'), 'a fresh choice cannot clear the fallback flag');
});
