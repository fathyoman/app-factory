// The search copy of the conversation. IndexedDB stays the source of truth: the message is written
// there first, the SQLite copy comes after, and a failure in the copy never touches the conversation.
// The one-time move must be able to run again and must never delete what it is copying.
//
// Run: node --test ai-agent/nova-recall-wiring.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const page = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');
const bridge = fs.readFileSync(path.join(HERE, '../app/src/main/java/com/builder/htmlapp/localbrain/NovaRecall.kt'), 'utf8');
const activity = fs.readFileSync(path.join(HERE, '../app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');

function grab(start, end) {
  const i = page.indexOf(start);
  assert.ok(i >= 0, 'missing: ' + start);
  const j = page.indexOf(end, i + start.length);
  assert.ok(j > i, 'unterminated: ' + start);
  return page.slice(i, j);
}

test('a message is written to IndexedDB first, then copied', () => {
  const add = grab(' add:function(role,text,extra)', 'cur:function()');
  const store = add.indexOf("DB.tx('messages','readwrite'");
  const copy = add.indexOf('nvRecallAdd(');
  assert.ok(store >= 0 && copy > store, 'the copy runs before the real write');
});

test('the copy never throws into the chat path', () => {
  const fn = grab('function nvRecallAdd(', 'function nvRecallStats(');
  assert.ok(fn.includes('catch(e){return false;}'), 'a bridge failure would escape');
  assert.ok(fn.includes('nvRecallBridge()'), 'it does not check the bridge exists');
});

test('the one-time move does not delete the source', () => {
  const fn = grab('async function nvRecallMigrate(', '/* ===== IndexedDB');
  for (const bad of ['clearAll', 'deleteDatabase', 'DB.clear', 'removeItem(\'aiSqliteMig\'']) {
    assert.ok(!fn.includes(bad), 'the move touches the source: ' + bad);
  }
  assert.ok(fn.includes("localStorage.setItem('aiSqliteMig','1')"), 'the move never records that it finished');
  assert.ok(fn.includes('i+=200'), 'the move is not batched');
  assert.ok(fn.indexOf('DB.all()') < fn.indexOf("localStorage.setItem('aiSqliteMig','1')"), 'it marks done before reading');
});

test('a stopped move is retried, not marked done', () => {
  const fn = grab('async function nvRecallMigrate(', '/* ===== IndexedDB');
  assert.ok(fn.includes("return 'stopped:'+sent"), 'a thrown batch is swallowed');
  const stopAt = fn.indexOf("return 'stopped:'+sent");
  const doneAt = fn.indexOf("localStorage.setItem('aiSqliteMig','1')", fn.indexOf('for('));
  assert.ok(stopAt >= 0 && doneAt > stopAt, 'a failed move marks itself done before it stops');
});

test('the move runs after the chat is ready, and its failure is contained', () => {
  const boot = grab('/* ===== init (with v2 migration) ===== */', 'await loadRecent();');
  assert.ok(boot.includes('await nvRecallMigrate()'), 'the move never runs');
  assert.ok(boot.indexOf('await chatsInit()') < boot.indexOf('await nvRecallMigrate()'), 'the move runs before the chat exists');
  assert.ok(/try\{var _mig=await nvRecallMigrate\(\)/.test(boot), 'a failing move would take the boot down');
});

test('the native side is a guarded bridge with a batch entry', () => {
  assert.ok(activity.includes('new com.builder.htmlapp.localbrain.NovaRecall(MainActivity.this, this::isTrustedCaller)'),
    'the bridge is not registered on the trust gate');
  assert.ok(activity.includes('"NovaRecall"'), 'the bridge has no name for the page');
  assert.ok(bridge.includes('@JavascriptInterface fun add('), 'no single-message entry');
  assert.ok(bridge.includes('@JavascriptInterface fun addBatch('), 'no batch entry for the move');
  assert.ok(bridge.includes('trusted.ok()'), 'the bridge does not check who is calling');
  assert.ok(bridge.includes('io.execute'), 'the write runs on the page thread');
  assert.ok(!bridge.includes('clearAll'), 'the bridge can delete the copy');
});

test('the diagnostic says whether the copy is behind, and why', () => {
  const row = grab("await run('ذاكرة البحث'", 'await run(');
  assert.ok(row.includes('cannot:true'), 'a missing bridge or an unfinished move would show as a fault');
  assert.ok(row.includes('nvRecallStats()'), 'the diagnostic does not show the write counters');
});
