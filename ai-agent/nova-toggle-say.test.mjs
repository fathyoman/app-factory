import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function body(fn) {
  const i = page.indexOf('function ' + fn + '(');
  assert.ok(i >= 0, fn + ' is missing');
  const j = page.indexOf('\n}', i);
  return page.slice(i, j);
}

test('the adhkar switch answers on the switch', () => {
  const b = body('toggleAdhkar');
  assert.ok(b.includes("document.getElementById('adhkarBtn')"), 'no anchor for the adhkar answer');
  assert.ok(b.includes('nvSay('), 'the adhkar answer still goes to the chat');
  assert.ok(!b.includes("addMsg('bot'"), 'the adhkar answer still goes to the chat');
});

test('the morning summary switch answers on the switch', () => {
  const b = body('toggleMorning');
  assert.ok(b.includes("document.getElementById('morningBtn')"), 'no anchor for the morning answer');
  assert.ok(b.includes('nvSay('), 'the morning answer still goes to the chat');
  assert.ok(!b.includes("addMsg('bot'"), 'the morning answer still goes to the chat');
});

test('the quick talk switch answers on the switch', () => {
  const b = body('toggleQT');
  assert.ok(b.includes("document.getElementById('qtBtn')"), 'no anchor for the quick talk answer');
  assert.ok(b.includes('nvSay('), 'the quick talk answer still goes to the chat');
  assert.ok(!b.includes("addMsg('bot'"), 'the quick talk answer still goes to the chat');
});

test('the prayer alert switch answers on the switch', () => {
  const i = page.indexOf('async function togglePray(');
  assert.ok(i >= 0, 'togglePray is missing');
  const b = page.slice(i, page.indexOf('\nrenderPray();', i));
  assert.ok(b.includes("document.getElementById('prayBtn')"), 'no anchor for the prayer answer');
  assert.ok(b.includes('nvSay('), 'the prayer answer still goes to the chat');
  assert.ok(!b.includes("addMsg('bot'"), 'the prayer answer still goes to the chat');
});

test('the background switches answer on their own row', () => {
  const guard = body('toggleGuard');
  assert.ok(guard.includes("document.getElementById('guardBtn')"), 'the guard answer has no anchor');
  assert.ok(!guard.includes("addMsg('bot'"), 'the guard answer still goes to the chat');
  const alive = body('toggleAlive');
  assert.ok(alive.includes("document.getElementById('aliveBtn')"), 'the alive answer has no anchor');
  assert.ok(!alive.includes("addMsg('bot'"), 'the alive answer still goes to the chat');
  const tg = body('toggleAliveTg');
  assert.ok(tg.includes("document.getElementById('aliveTgBtn')"), 'the telegram answer has no anchor');
  assert.ok(!tg.includes("addMsg('bot'"), 'the telegram answer still goes to the chat');
});

test('the exact-alarm permission explains itself next to its row', () => {
  const i = page.indexOf('function exactAsk(');
  assert.ok(i >= 0, 'exactAsk is missing');
  const b = page.slice(i, page.indexOf('\n}', i));
  assert.ok(b.includes("document.getElementById('exactNote')"), 'no anchor for the permission note');
  assert.ok(b.includes('nvSay('), 'the permission note still goes to the chat');
  assert.ok(!b.includes("addMsg('bot'"), 'the permission note still goes to the chat');
});

test('the brain test answers next to its own button', () => {
  const i = page.indexOf('async function brainProve(');
  assert.ok(i >= 0, 'brainProve is missing');
  const b = page.slice(i, page.indexOf('\n}', i));
  assert.ok(b.includes("document.getElementById('brainProveBtn')"), 'the brain answer has no anchor');
  assert.ok(b.includes('nvSay('), 'the brain answer still goes to the chat');
  assert.ok(!b.includes("addMsg('bot'"), 'the brain answer still goes to the chat');
});

test('a brain download that does not start says so next to the button', () => {
  const b = body('brainDl');
  assert.ok(b.includes('nvSay('), 'the download answer still goes to the chat');
  assert.ok(!b.includes("addMsg('bot'"), 'the download answer still goes to the chat');
});

test('the backup line lands next to the memory numbers', () => {
  const i = page.indexOf('async function backupChat(');
  assert.ok(i >= 0, 'backupChat is missing');
  const b = page.slice(i, page.indexOf('\n}', i));
  assert.ok(b.includes("document.getElementById('memStats')"), 'the backup answer has no anchor');
  assert.ok(!b.includes("addMsg('bot'"), 'the backup answer still goes to the chat');
});

test('a brain download that finishes says so where the download was watched', () => {
  const i = page.indexOf('window.__onBrainDone=');
  assert.ok(i >= 0, 'the download callback is missing');
  const b = page.slice(i, page.indexOf('};', i));
  assert.ok(b.includes("document.getElementById('brainDlBtn')"), 'the end of the download has no anchor');
  assert.ok(b.includes("nvSay('الموديل خلص تنزيله."), 'a finished download says nothing on screen');
  assert.ok(b.includes('nvSay(\'تنزيل الموديل مكملش: '), 'a failed download still goes to the chat');
  assert.ok(!b.includes("addMsg('bot'"), 'the download end still goes to the chat');
});

test('the cloud-memory consent answers next to its own switch', () => {
  const b = body('nvCloudMemoryToggle');
  assert.ok(b.includes("document.getElementById('nvCloudMemoryButton')"), 'the consent answer has no anchor');
  assert.ok(b.includes('nvSay('), 'the consent answer still goes to the chat');
  assert.ok(!b.includes("addMsg('bot'"), 'the consent answer still goes to the chat');
});
