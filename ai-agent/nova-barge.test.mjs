// While Nova is speaking, «استنى» and «كمل» have to reach the running turn. This pins the two rules:
// only a short utterance interrupts, and stopping the voice never closes the chat.
//
// Run: node --test ai-agent/nova-barge.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ctx = vm.createContext({});
vm.runInContext(fs.readFileSync(path.join(HERE, 'nova-barge.js'), 'utf8') + '\n;globalThis.__b=NovaBarge;', ctx);
const B = ctx.__b;
const act = (s) => B.classify(s).act;

test('the words he would actually say are recognised', () => {
  for (const s of ['استنى', 'استني', 'وقّف', 'وقف', 'اسكت', 'خلاص', 'كفاية', 'بلاش', 'ستوب', 'Stop!']) {
    assert.equal(act(s), 'stop', 'not recognised: ' + s);
  }
  for (const s of ['كمل', 'كمّل', 'رجع', 'كمل كلامك', 'continue']) assert.equal(act(s), 'continue', 'not recognised: ' + s);
  for (const s of ['غيّر', 'غير كده', 'مش كده', 'حاجة تانية']) assert.equal(act(s), 'change', 'not recognised: ' + s);
  for (const s of ['ثانية', 'لحظة']) assert.equal(act(s), 'pause', 'not recognised: ' + s);
});

test('spellings with marks and punctuation still match', () => {
  assert.equal(act('اِسْتَنَّى!'), 'stop');
  assert.equal(act('كمّل…'), 'continue');
});

test('a full sentence is a new request, not an interrupt', () => {
  for (const s of [
    'استنى شوية على فكرة عايز أسألك حاجة تانية خالص',
    'ممكن تقولي إزاي أعمل ريمندر للفاتورة',
    'النهاردة كان يوم طويل وعايز أرتاح',
    '',
  ]) {
    assert.equal(act(s), null, 'wrongly taken as an interrupt: ' + s);
  }
});

test('stopping the voice does not stop the chat', () => {
  for (const a of ['stop', 'pause', 'change', 'continue', null]) {
    assert.equal(B.effect(a).keepChat, true, 'the chat would be closed by ' + a);
  }
  for (const a of ['continue', null]) {
    assert.equal(B.effect(a).stopVoice, false, 'a continue or a nothing would cut the voice: ' + a);
  }
  assert.equal(B.effect('stop').stopVoice, true);
  assert.equal(B.effect('stop').stopTask, false, 'a stop word must not kill a running task');
  assert.equal(B.effect('change').stopTask, true, 'a change of mind has to stop the old task');
});

test('the page loads the module before the loop that needs it', () => {
  const html = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');
  assert.ok(html.includes('<script src="nova-barge.js"></script>'), 'the module is not loaded');
});
