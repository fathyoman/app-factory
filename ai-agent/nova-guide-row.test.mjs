// The switch that picks execute / guide / preview, in settings, with the words the person reads.
//
// Run: node --test ai-agent/nova-guide-row.test.mjs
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

const guideLabel = new Function(fn('guideLabel') + '; return guideLabel;')();
const guideNote = new Function(fn('guideNote') + '; return guideNote;')();

test('every mode has its own words', () => {
  assert.ok(guideLabel('execute').includes('تنفذ') || guideLabel('execute').includes('تدوس بنفسها'));
  assert.ok(guideLabel('guide').includes('تعليم'));
  assert.ok(guideLabel('preview').includes('معاينة'));
  assert.notEqual(guideLabel('guide'), guideLabel('preview'));
});

test('the note says what will happen in that mode', () => {
  assert.ok(guideNote('guide').includes('الضغطة ضغطتك'));
  assert.ok(guideNote('preview').includes('من غير ما أدوس'));
  assert.notEqual(guideNote('execute'), guideNote('guide'));
});

test('the choice is stored and handed to the app', () => {
  const b = fn('guideSet');
  assert.ok(b.includes("localStorage.setItem('novaGuide'"), 'the choice is not kept in the page');
  assert.ok(b.includes('Android.setGuideMode'), 'the app never hears about the choice');
});

test('the row is in settings and shows the current mode', () => {
  assert.ok(page.includes('id="guideRow"'), 'there is no row');
  assert.ok(page.includes("hero.insertAdjacentElement('afterend',card)"), 'the row is not put in settings');
  assert.ok(page.includes('guideRender();'), 'the row is never drawn');
});
