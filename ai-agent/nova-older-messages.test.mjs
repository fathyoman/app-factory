// The conversation is kept whole but the screen only painted the last forty messages, with no way to
// reach the rest. There is now a bar at the top that loads the previous forty.
//
// Run: node --test ai-agent/nova-older-messages.test.mjs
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

const histFrom = new Function(fn('histFrom') + '; return histFrom;')();

test('a short conversation starts at the beginning', () => {
  assert.equal(histFrom(0), 0);
  assert.equal(histFrom(12), 0);
  assert.equal(histFrom(40), 0);
});

test('a long conversation starts one page back from the end', () => {
  assert.equal(histFrom(41), 1);
  assert.equal(histFrom(120), 80);
});

test('loading older messages walks back one page at a time and stops at zero', () => {
  assert.equal(histFrom(80), 40);
  assert.equal(histFrom(40), 0);
  assert.equal(histFrom(5), 0);
});

test('the bar only appears when there is something older', () => {
  const b = fn('olderNote');
  assert.ok(b.includes('if(HIST_FROM<=0){return;}'), 'the bar shows with nothing behind it');
  assert.ok(b.includes('showOlder()'), 'the bar does not load anything');
  assert.ok(b.includes("chat.insertBefore(b,chat.firstChild)"), 'the bar is not at the top');
});

test('older messages are painted without wiping what is on screen', () => {
  const b = fn('showOlder');
  assert.ok(b.includes('var real=chat;chat=tmp;'), 'the messages are not built aside');
  assert.ok(b.includes('chat=real;'), 'the chat is left pointing at the temporary box');
  assert.ok(b.includes('chat.insertBefore(tmp.firstChild,at)'), 'the older messages are not put in front');
  assert.ok(!b.includes("chat.innerHTML=''"), 'loading older messages throws away the screen');
});

test('the first paint and the older paint are the same code', () => {
  assert.ok(fn('loadRecent').includes('paintMsg(m)'), 'the first paint has its own copy');
  assert.ok(fn('showOlder').includes('paintMsg(m)'), 'the older paint has its own copy');
});
