// The brain section used to sit on "checking the model…" forever when the bridge was missing or its
// answer was not readable. A screen that never says anything is the thing Fathy reported twice.
//
// Run: node --test ai-agent/nova-brain-stuck.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fn(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i >= 0, name + ' is missing');
  const j = page.indexOf('\n}', i);
  return page.slice(i, j + 2);
}

test('a missing bridge is a sentence, not a silent return', () => {
  const b = fn('brainRefresh');
  assert.ok(b.includes('brainStuck('), 'the refresh still returns quietly');
  assert.ok(!/if\(!b\|\|!b\.statusJson\)\{return;\}/.test(b), 'the missing-bridge path still returns nothing');
  assert.ok(/if\(!b\|\|!b\.statusJson\)\{brainStuck\(/.test(b), 'the missing bridge does not reach the message');
});

test('an unreadable answer is a sentence too', () => {
  const b = fn('brainRefresh');
  assert.ok(/catch\(e\)\{brainStuck\(/.test(b), 'a bad status answer still returns quietly');
});

test('the stuck line lands in the status text and hides the buttons that would lie', () => {
  const b = fn('brainStuck');
  assert.ok(b.includes("getElementById('brainStat')"), 'no place for the line');
  assert.ok(b.includes("getElementById('brainDlBtn')"), 'the download button is left enabled');
  assert.ok(b.includes("getElementById('brainProveBtn')"), 'the test button is left on screen');
});

test('both sentences say what is wrong in plain words', () => {
  const b = fn('brainRefresh');
  assert.ok(b.includes('مش موجود في النسخة دي'), 'the missing bridge is not explained');
  assert.ok(b.includes('مش قادر أقرا حالة الموديل'), 'the bad answer is not explained');
});
