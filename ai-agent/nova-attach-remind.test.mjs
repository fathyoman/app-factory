// An attachment you picked does not survive closing the app, and the page has to say so instead of
// letting you send a question about a file that is no longer there.
//
// Run: node --test ai-agent/nova-attach-remind.test.mjs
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

const attGoneLine = new Function(fn('attGoneLine') + '; return attGoneLine;')();

test('nothing to say when no attachment was pending', () => {
  assert.equal(attGoneLine(''), '');
  assert.equal(attGoneLine(null), '');
  assert.equal(attGoneLine('   '), '');
});

test('the line names the file that is gone and says why', () => {
  const line = attGoneLine('تقرير.pdf');
  assert.ok(line.includes('تقرير.pdf'), 'the file is not named');
  assert.ok(line.includes('مش مرفوع تاني'), 'the line does not say the file is gone');
  assert.ok(line.includes('ارفع'), 'the line does not say what to do');
});

test('a very long file name does not fill the bar', () => {
  const line = attGoneLine('x'.repeat(200));
  assert.ok(line.length < 130, 'the line is ' + line.length + ' characters');
});

test('every place that takes an attachment remembers it', () => {
  const takes = page.split('pendingAttach={').length - 1;
  const remembers = page.split('attRemember(').length - 1;
  assert.ok(takes >= 4, 'expected the four ways to attach, found ' + takes);
  assert.ok(remembers >= takes, 'some attachment is not remembered: ' + remembers + ' of ' + takes);
});

test('sending or clearing an attachment forgets it', () => {
  assert.ok(fn('clearAttach').includes('attForget()'), 'clearing an attachment keeps the reminder');
});

test('the reminder is shown once, at start, and then forgotten', () => {
  const b = fn('attBootCheck');
  assert.ok(b.includes("localStorage.getItem('aiDraftAttach')"), 'the start does not read the marker');
  assert.ok(b.includes('attForget()'), 'the reminder would repeat on every start');
  assert.ok(page.includes('setTimeout(attBootCheck,0);'), 'nothing runs the check at start');
});
