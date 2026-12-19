// Loading older messages puts them above what is on screen. Without a correction the view jumps and
// the message you were reading is gone.
//
// Run: node --test ai-agent/nova-older-scroll.test.mjs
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

const scrollKeep = new Function(fn('scrollKeep') + '; return scrollKeep;')();

test('the reading position moves down by exactly what was added above it', () => {
  assert.equal(scrollKeep(1_000, 1_600, 200), 800);
});

test('nothing added means nothing moves', () => {
  assert.equal(scrollKeep(1_000, 1_000, 300), 300);
});

test('a shorter list never scrolls to a negative place', () => {
  assert.equal(scrollKeep(1_000, 400, 50), 0);
});

test('missing numbers do not produce NaN', () => {
  assert.equal(scrollKeep(undefined, 900, undefined), 900);
});

test('the older load corrects the scroll after it inserts', () => {
  const b = fn('showOlder');
  assert.ok(b.includes('var wasTop=chat.scrollTop,wasHeight=chat.scrollHeight;'), 'the old position is not recorded');
  assert.ok(b.includes('chat.scrollTop=scrollKeep(wasHeight,chat.scrollHeight,wasTop)'), 'the position is not restored');
  const insert = b.indexOf('chat.insertBefore(tmp.firstChild,at)');
  const fix = b.indexOf('chat.scrollTop=scrollKeep(');
  assert.ok(insert >= 0 && fix > insert, 'the scroll is set before the messages are in');
});

test('only the newest reply keeps its regenerate button after older messages load', () => {
  const b = fn('showOlder');
  const refresh = b.indexOf('refreshActs()');
  const insert = b.indexOf('chat.insertBefore(tmp.firstChild,at)');
  assert.ok(refresh >= 0, 'the older messages keep their own regenerate buttons');
  assert.ok(refresh > insert, 'the buttons are refreshed before the messages are in');
});
