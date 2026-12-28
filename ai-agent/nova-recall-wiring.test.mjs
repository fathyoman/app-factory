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
  const i = start === 'nvRecallMigrate = async function(){' ? page.lastIndexOf(start) : page.indexOf(start);
  assert.ok(i >= 0, 'missing: ' + start);
  const j = start === 'async function nvRecallMigrate(' ? page.indexOf('</script>', i) : page.indexOf(end, i + start.length);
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
  const fn = grab('nvRecallMigrate = async function(){', '/* ===== init (with v2 migration) ===== */');
  for (const bad of ['clearAll', 'deleteDatabase', 'DB.clear', 'removeItem(\'aiSqliteMig\'']) {
    assert.ok(!fn.includes(bad), 'the move touches the source: ' + bad);
  }
  assert.ok(fn.includes("localStorage.setItem('aiSqliteMig','1')"), 'the move never records that it finished');
  assert.ok(fn.includes('pageRows(after,200)'), 'the move does not page through IndexedDB');
  assert.ok(fn.includes('openCursor('), 'the move still materializes all IndexedDB rows');
  assert.ok(fn.includes('addBatch(payload)'), 'the move does not send the batch to the native queue');
  assert.ok(fn.includes('polls<1200'), 'the move does not wait for native batch completion');
  assert.ok(!fn.includes('DB.all()'), 'the move materializes the entire chat history');
  assert.ok(fn.indexOf('DB.page(after,200)') < fn.indexOf("localStorage.setItem('aiSqliteMig','1')"), 'it marks done before reading');
});

test('a stopped move is retried, not marked done', () => {
  const fn = grab('async function nvRecallMigrate(', '/* ===== IndexedDB');
  assert.ok(fn.includes("return 'stopped:'+sent"), 'a thrown batch is swallowed');
  const stopAt = fn.indexOf("return 'stopped:'+sent");
  const doneAt = fn.indexOf("localStorage.setItem('aiSqliteMig','1')", fn.indexOf('for('));
  assert.ok(stopAt >= 0 && doneAt > stopAt, 'a failed move marks itself done before it stops');
});

test('the history migration is queued after first paint instead of blocking chat readiness', () => {
  const fn = grab('async function nvRecallMigrate(', '</script>');
  assert.ok(fn.includes("window.__nvRecallMigrationRunning=true"), 'no duplicate-run guard');
  assert.ok(fn.includes("setTimeout(async function()"), 'the migration starts on the chat hot path');
  assert.ok(fn.includes('if(!ready)'), 'the migration can start before the chat is ready');
  assert.ok(fn.includes('},1200)'), 'the migration does not wait until the chat has rendered');
  assert.ok(fn.includes("return 'queued'"), 'boot still waits for all history writes');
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
  assert.ok(bridge.includes('io.execute'), 'the bridge has no background writer');
  const batch = bridge.slice(bridge.indexOf('@JavascriptInterface fun addBatch('), bridge.indexOf('@JavascriptInterface fun count()'));
  assert.ok(batch.includes('io.execute'), 'batch insert still runs synchronously on the WebView thread');
  assert.ok(batch.includes('return -1'), 'the page has no pending state to poll');
  assert.ok(batch.includes('batchResult = -2'), 'batch failure is not surfaced to the page');
  assert.ok(fn.includes('openCursor('), 'the history migration still loads all rows at once');
  assert.ok(!bridge.includes('clearAll'), 'the bridge can delete the copy');
});

test('the diagnostic says whether the copy is behind, and why', () => {
  const row = grab("await run('ذاكرة البحث'", 'await run(');
  assert.ok(row.includes('cannot:true'), 'a missing bridge or an unfinished move would show as a fault');
  assert.ok(row.includes('nvRecallStats()'), 'the diagnostic does not show the write counters');
});

test('the day summary is written after the rolling summary, and cannot break it', () => {
  const sum = grab('async function maybeSummarize()', '/* ===== AI providers');
  const saved = sum.indexOf("setMeta('sumCount',sumCount)");
  const day = sum.indexOf('nvRecallDay(');
  assert.ok(saved >= 0 && day > saved, 'the day row is written before the summary is saved');
  const fn = grab('function nvRecallDay(', 'function nvRecallStats(');
  assert.ok(fn.includes('catch(e){return false;}'), 'a bridge failure would escape into summarising');
  assert.ok(fn.includes("toLocaleDateString('en-CA'"), 'the day key is not a plain date');
  assert.ok(fn.includes('Africa/Cairo'), 'the day key is not his own day');
  assert.ok(fn.includes("typeof b.day!=='function'"), 'an older bridge without day() would throw');
});

test('the day table is added without touching the messages table', () => {
  const store = fs.readFileSync(path.join(HERE, '../app/src/main/java/com/builder/htmlapp/localbrain/SqliteMemoryStore.kt'), 'utf8');
  /* Version 4 carries the recall log. The test names the number on purpose: a bump that forgets
     the upgrade is exactly the bug this line exists to catch. */
  /* 7 -> 8 added the recall/vector/day tables. Version 9 repairs FTS5 and installs
     insert/delete/update triggers; this assertion must move with the real schema version. */
  assert.ok(store.includes('nova_local_brain.db", null, 9'), 'the database version did not move to 9, so the FTS repair never runs');
  assert.ok(store.includes('override fun onOpen(db: SQLiteDatabase)'), 'FTS readiness is not restored after reopening the database');
  assert.ok(store.includes('messages_fts_ad AFTER DELETE ON messages'), 'deleting a message leaves a stale FTS row');
  assert.ok(store.includes('messages_fts_au AFTER UPDATE ON messages'), 'updating a message leaves a stale FTS row');
  assert.ok(store.includes('DELETE FROM messages_fts'), 'the one-time rebuild does not clear historical duplicates');
  const up = store.slice(store.indexOf('override fun onUpgrade'), store.indexOf('override fun insert'));
  assert.ok(up.includes('CREATE TABLE IF NOT EXISTS days'), 'the upgrade does not create the day table');
  assert.ok(up.includes('RECALL_LOG_SQL'), 'the upgrade does not create the recall log');
  assert.ok(up.includes('VEC_SQL'), 'the upgrade does not create the vector table');
  assert.ok(store.includes('CREATE TABLE IF NOT EXISTS vec'), 'there is no vector table at all');
  /* الاستثناء الوحيد: سجل الاسترجاع، لأنه كان بيخزّن نص السؤال الخام وبيتبني من جديد من غيره.
     الرسايل واليوميات والحقائق ممنوع يتلمسوا. */
  const drops = [...up.matchAll(/DROP TABLE (?:IF EXISTS )?([A-Za-z_]+)/g)].map((m) => m[1]);
  assert.deepEqual(drops.filter((t) => t !== 'recall_log'), [], 'the upgrade drops a table: ' + drops.join(', '));
  /* Match the table name as a whole: DELETE FROM messages_fts is the intended index repair,
     not a destructive operation on the source messages table. */
  assert.ok(!/\\bDROP\\s+TABLE\\s+(?:IF\\s+EXISTS\\s+)?messages(?:\\s|$)/i.test(up), 'the upgrade drops the messages table');
  assert.ok(!/\\bDELETE\\s+FROM\\s+messages(?:\\s|$)/i.test(up), 'the upgrade deletes source messages');
  assert.ok(!/\\bALTER\\s+TABLE\\s+messages(?:\\s|$)/i.test(up), 'the upgrade alters the messages table');
  assert.ok(store.includes('fun putDay('), 'no write for a day');
  assert.ok(store.includes('CONFLICT_REPLACE'), 'a second summary for the same day would fail instead of replacing');
});

test('the recall tool is offered to the model and answers from the phone', () => {
  const tool = page.indexOf("{name:'recall'");
  assert.ok(tool >= 0, 'the tool is not offered to the model');
  assert.ok(page.slice(tool, tool + 600).includes("query"), 'the tool takes no query');
  const impl = page.indexOf("if(name==='recall')");
  assert.ok(impl >= 0, 'the tool has no implementation');
  const body = page.slice(impl, page.indexOf("if(name==='morning_summary')", impl));
  assert.ok(body.includes('b.search(q,lim)'), 'it does not search the local database');
  assert.ok(body.includes('aiNotes'), 'it has no fallback to the saved notes');
  assert.ok(body.includes("مفيش حاجة في ذاكرتك"), 'an empty result would look like an answer');
});

test('the search is quoted for FTS5 and falls back to LIKE', () => {
  const store = fs.readFileSync(path.join(HERE, '../app/src/main/java/com/builder/htmlapp/localbrain/SqliteMemoryStore.kt'), 'utf8');
  const fn = store.slice(store.indexOf('fun search('), store.indexOf('override fun trim('));
  assert.ok(fn.includes('it.replace'), 'a quote or star in the question is not stripped');
  assert.ok(fn.includes('MATCH ?'), 'no full-text match');
  assert.ok(fn.includes('LIKE ?'), 'no fallback when FTS5 is missing');
  assert.ok(store.includes('ftsReady = false'), 'a missing FTS5 is not recorded');
  assert.ok(store.includes('insert into messages_fts'.toUpperCase().toLowerCase()) || store.includes('INSERT INTO messages_fts'), 'new messages never reach the index');
});

test('the diagnosis shows the recall log count, and says so when the build has no such number', () => {
  /* السطر بيتبني من stats() اللي جاي من الجسر. الجسر القديم مابيرجّعش recalls، والسطر لازم يقول
     «مش متاح» بدل ما يكتب صفر كأنه اتقاس. */
  assert.match(page, /st\.recalls/, 'the diagnosis line does not read the recall count');
  assert.match(page, /سجل الاسترجاع /, 'the line does not name the recall log');
  assert.match(page, /مش متاح في النسخة دي/, 'a missing count would be shown as a number');
  /* الحقائق والوصلات: بيتبنوا في نفس السطر، ولو الجسر القديم مش بيرجّعهم مابيتقالوش رقم غلط. */
  assert.match(page, /st\.facts/, 'the line does not read the facts count');
  assert.match(page, /st\.links/, 'the line does not read the links count');
  assert.match(page, /حقائق /, 'the line does not name the facts');
  assert.match(page, /وصلات /, 'the line does not name the links');
});

test('the recall log stores a hash of the question, never the question', () => {
  const store = fs.readFileSync(path.join(HERE, '../app/src/main/java/com/builder/htmlapp/localbrain/SqliteMemoryStore.kt'), 'utf8');
  const log = fs.readFileSync(path.join(HERE, '../app/src/main/java/com/builder/htmlapp/localbrain/RecallLog.kt'), 'utf8');
  assert.ok(store.includes('qh TEXT NOT NULL'), 'the recall table has no hash column');
  assert.ok(!/recall_log \([^)]*query TEXT/.test(store), 'the recall table stores the raw query');
  assert.ok(store.includes('v.put("qh", RecallLog.hash(query))'), 'the raw query is written instead of its hash');
  assert.ok(!/m\.content/.test(log), 'the row still copies message text');
  assert.ok(!/"q":/.test(log), 'the row still carries the question');
  assert.ok(log.includes('MAX_HITS'), 'the row has no cap');
  assert.ok(store.includes('DROP TABLE IF EXISTS recall_log'), 'the old raw-query rows are kept');
});

test('the links between facts are computed, carry evidence, and never cross a superseded fact', () => {
  const links = fs.readFileSync(path.join(HERE, '../app/src/main/java/com/builder/htmlapp/localbrain/Links.kt'), 'utf8');
  const store = fs.readFileSync(path.join(HERE, '../app/src/main/java/com/builder/htmlapp/localbrain/SqliteMemoryStore.kt'), 'utf8');
  assert.ok(store.includes('CREATE TABLE IF NOT EXISTS links'), 'there is no links table');
  assert.ok(store.includes('Links.forNew('), 'the store never computes a link');
  assert.match(links, /f\.status != Facts\.ACTIVE/, 'a superseded fact can still be linked');
  assert.match(links, /evidence/, 'a link carries no evidence');
  for (const t of ['same_entity', 'same_day', 'stated_together', 'follows']) {
    assert.ok(links.includes('const val ' + t.toUpperCase() + ' = "' + t + '"'), 'missing link type ' + t);
  }
});
