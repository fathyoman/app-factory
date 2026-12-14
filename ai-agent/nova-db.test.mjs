import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const D = require('./nova-db.js');

function fakeBridge(over) {
  return Object.assign({
    conversations: () => JSON.stringify([{ id: 1, title: 'شات', updated_at: 10, count: 2 }]),
    messages: () => JSON.stringify([{ id: 1, role: 'user', text: 'إزيك', ts: 10 }]),
    search: () => JSON.stringify([{ id: 1, conv_id: 1, role: 'user', text: 'قهوة', ts: 10 }]),
    count: () => 2,
    status: () => JSON.stringify({ done: true, report: { ok: true, source_count: 2, db_count: 2 } }),
    importBackup: () => JSON.stringify({ status: 'started' })
  }, over || {});
}

test('من غير جسر: كل حاجة فاضية وما بتكسرش', () => {
  delete globalThis.NovaDb;
  assert.equal(D.available(), false);
  assert.deepEqual(D.conversations(10), []);
  assert.deepEqual(D.search('قهوة'), []);
  assert.equal(D.count(), 0);
});

test('القراءة من الجسر بتترجم JSON', () => {
  globalThis.NovaDb = fakeBridge();
  assert.equal(D.available(), true);
  assert.equal(D.conversations(5).length, 1);
  assert.equal(D.messages(1).length, 1);
  assert.equal(D.search('قهوة').length, 1);
  assert.equal(D.count(), 2);
});

test('جسر بيرجع كلام مش JSON: قايمة فاضية', () => {
  globalThis.NovaDb = fakeBridge({ conversations: () => '{{{', messages: () => null, search: () => '[]' });
  assert.deepEqual(D.conversations(), []);
  assert.deepEqual(D.messages(1), []);
});

test('جسر بيرمي استثناء: مفيش رمي للصفحة', () => {
  globalThis.NovaDb = fakeBridge({ conversations: () => { throw new Error('boom'); }, count: () => { throw new Error('boom'); } });
  assert.deepEqual(D.conversations(), []);
  assert.equal(D.count(), 0);
});

test('الترحيل بيستنى لحد ما يخلص ويرجع التقرير', async () => {
  globalThis.NovaDb = fakeBridge();
  const r = await D.importBackup('{"app":"mosaadi","messages":[]}', { pollMs: 1 });
  assert.equal(r.status, 'done');
  assert.equal(r.report.ok, true);
  assert.equal(r.report.db_count, 2);
});

test('الترحيل اللي بياخد وقت: بيعدّي وينتهي بـtimeout مش بتعليق', async () => {
  globalThis.NovaDb = fakeBridge({ status: () => JSON.stringify({ done: false, running: true }) });
  const r = await D.importBackup('{}', { pollMs: 1, maxPolls: 3 });
  assert.equal(r.status, 'timeout');
});

test('لو الترحيل خلص قبل كده: مش بيبدأ تاني', async () => {
  globalThis.NovaDb = fakeBridge({ importBackup: () => JSON.stringify({ status: 'already' }) });
  const r = await D.importBackup('{}', { pollMs: 1 });
  assert.equal(r.status, 'already');
});

test('من غير نسخة احتياطية: مش بيحاول', async () => {
  globalThis.NovaDb = fakeBridge();
  assert.equal((await D.importBackup('')).status, 'unavailable');
});

test('قرار العرض: القاعدة بس لما فيها رسائل', () => {
  assert.equal(D.shouldUseDb(0), false);
  assert.equal(D.shouldUseDb(1), true);
  assert.equal(D.shouldUseDb(undefined), false);
  assert.equal(D.shouldUseDb('12'), true);
});

test('رسائل بمفتاح المحادثة القديم', () => {
  globalThis.NovaDb = fakeBridge({ messagesFor: (s, l) => JSON.stringify([{ id: 1, role: 'user', text: 'من القاعدة', ts: 5 }]) });
  const rows = D.messagesFor('c0', 100);
  assert.equal(rows.length, 1);
  assert.equal(rows[0].text, 'من القاعدة');
});

test('من غير جسر أو من غير مفتاح: فاضي', () => {
  delete globalThis.NovaDb;
  assert.deepEqual(D.messagesFor('c0'), []);
  globalThis.NovaDb = fakeBridge();
  assert.deepEqual(D.messagesFor(''), []);
});

test('المحادثات بتحمل source عشان الصفحة تربط', () => {
  globalThis.NovaDb = fakeBridge({ conversations: () => JSON.stringify([{ id: 3, title: 'شات', updated_at: 9, source: 'c1712', count: 4 }]) });
  const c = D.conversations(10);
  assert.equal(c[0].source, 'c1712');
});
