import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const Q = require('./nova-quiet.js');

const MIN = 60000;
const HOUR = 60 * MIN;
const DAY = 24 * HOUR;
const NOON = new Date(2026, 11, 14, 13, 0, 0).getTime();

const awayLine = { key: 'away', label: 'بعيدة', text: 'غبت 8 ساعة، وأنا هنا.', silent: false };
const quietLine = { key: 'here', label: 'حاضرة', text: '', silent: true };

test('مفيش سطر: مفيش كلام', () => {
  const r = Q.openSession({}, NOON, { line: quietLine });
  assert.equal(r.greet, false);
  assert.equal(r.reason, 'silent');
});

test('غابت ٨ ساعات: بتسلّم مرة واحدة', () => {
  const s0 = Q.fresh();
  const r = Q.openSession({}, NOON, { line: awayLine, session: s0 });
  assert.equal(r.greet, true);
  assert.equal(r.reason, 'returned');
  const after = Q.say(s0, r.text, NOON).session;
  const again = Q.openSession({}, NOON + 5000, { line: awayLine, session: after });
  assert.equal(again.greet, false);
  assert.equal(again.reason, 'already-greeted');
});

test('الوعد المفتوح بيغلب قاعدة الغياب', () => {
  const state = { open_thread: { kind: 'promise', text: 'أراجع الملف', at: NOON - DAY } };
  const r = Q.openSession(state, NOON, { line: awayLine, session: Q.fresh(), awayOk: false });
  assert.equal(r.greet, true);
  assert.equal(r.reason, 'open-thread');
});

test('سطر فاضي ما بيتسجلش كلام', () => {
  const r = Q.say(Q.fresh(), '   ', NOON);
  assert.equal(r.ok, false);
  assert.equal(r.session.said, 0);
});

test('دقة القلب مرة في الدقيقة بالكتير', () => {
  let s = Q.fresh();
  const a = Q.heartbeat(s, NOON);
  assert.equal(a.repaint, true);
  s = Object.assign({}, s, { lastBeatAt: a.at });
  assert.equal(Q.heartbeat(s, NOON + 20 * 1000).repaint, false);
  assert.equal(Q.heartbeat(s, NOON + 61 * 1000).repaint, true);
});

test('بعد الرد بترجع للسكوت', () => {
  const s = Q.afterReply(Q.fresh(), NOON);
  assert.equal(Q.heartbeat(s, NOON + 10 * 1000).repaint, false);
});

test('جملة واحدة من غير سؤال، وبعدها تسكت', () => {
  const s = Q.fresh();
  assert.equal(Q.maySpeakUnprompted(s, NOON), true);
  const said = Q.say(s, 'فات ٣ أيام', NOON).session;
  assert.equal(Q.maySpeakUnprompted(said, NOON + HOUR), false);
});
