import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const N = require('./nova-state.js');
const G = require('./nova-goals.js');
const X = require('./nova-export.js');

/* الموديولات بتلاقي بعضها على الكائن العام، زي المتصفح. */
globalThis.NovaState = N;
globalThis.NovaGoals = G;

const T = 1_766_000_000_000;
const DAY = 86400000;

function rich() {
  let s = N.seen(N.empty(), T);
  s = N.moment(s, 'user', 'قهوة سادة', T + 1);
  s = N.moment(s, 'promise', 'أراجع الملف', T + 2);
  s = N.withGoals(s, G.create([], { title: 'أفهم يومه', steps: ['أقرا', 'ألخّص'] }, T + 3));
  return s;
}

test('التصدير والاستيراد بيرجعوا نفس الذات', () => {
  const s = rich();
  const r = X.unpack(X.pack(s, T + 10));
  assert.equal(r.ok, true);
  assert.deepEqual(r.state, s);
});

test('ملف من تطبيق تاني بيترفض', () => {
  const bad = JSON.stringify({ app: 'other', v: 1, state: {} });
  assert.equal(X.unpack(bad).reason, 'not-nova');
});

test('نسخة مستقبلية بتترفض بدل ما تتقرا غلط', () => {
  const bad = JSON.stringify({ app: 'nova-self', v: 99, state: {} });
  assert.equal(X.unpack(bad).reason, 'version');
});

test('ملف تعبان أو فاضي بيترفض من غير رمي', () => {
  assert.equal(X.unpack('{{{').reason, 'unreadable');
  assert.equal(X.unpack('').reason, 'empty');
  assert.equal(X.unpack(null).reason, 'empty');
  assert.equal(X.unpack(JSON.stringify({ app: 'nova-self', v: 1 })).reason, 'no-state');
});

test('ملف كبير بيترفض', () => {
  assert.equal(X.unpack('x'.repeat(X.MAX_BYTES + 1)).reason, 'too-big');
});

test('الدمج بياخد الأحدث في الوقائع', () => {
  const old = N.seen(N.empty(), T);
  const fresh = N.seen(N.empty(), T + 5 * DAY);
  const m = X.merge(old, fresh);
  assert.equal(m.state.last_seen_at, T + 5 * DAY);
  assert.equal(m.state.first_met_at, T);
});

test('الدمج بيوحّد اللحظات من غير تكرار', () => {
  const a = N.moment(N.empty(), 'user', 'قهوة سادة', T + 1);
  const b = N.moment(N.moment(N.empty(), 'user', 'قهوة سادة', T + 1), 'note', 'حاجة تانية', T + 2);
  const m = X.merge(a, b);
  assert.equal(m.state.moments.length, 2);
});

test('الاستيراد ما بيرجعش لورا في الوقت', () => {
  const fresh = N.seen(N.empty(), T + 10 * DAY);
  const old = N.seen(N.empty(), T);
  assert.equal(X.merge(fresh, old).state.last_seen_at, T + 10 * DAY);
});

test('الدمج بيجمع الأهداف بالعنوان', () => {
  const a = N.withGoals(N.empty(), G.create([], { title: 'هدف واحد', steps: ['خطوة'] }, T));
  const b = N.withGoals(N.empty(), G.create([], { title: 'هدف واحد', steps: ['خطوة'] }, T));
  const m = X.merge(a, b);
  assert.equal(m.state.goals.length, 1);
  assert.equal(m.added.goals, 0);
});

test('الدمج بيحترم حدود اللحظات', () => {
  let a = N.empty(), b = N.empty();
  for (let i = 1; i <= 10; i++) a = N.moment(a, 'note', 'أ' + i, T + i);
  for (let i = 1; i <= 10; i++) b = N.moment(b, 'note', 'ب' + i, T + 100 + i);
  assert.equal(X.merge(a, b).state.moments.length, N.MAX_MOMENTS);
});

test('الاستيراد على جهاز جديد: أول لقاء بييجي من الملف', () => {
  const incoming = N.seen(N.empty(), T);
  const m = X.merge(N.empty(), incoming);
  assert.equal(m.state.first_met_at, T);
  assert.equal(m.state.last_seen_at, T);
});

test('الاستيراد مرتين مش بيضاعف اللحظات', () => {
  const s = rich();
  const once = X.merge(N.empty(), X.unpack(X.pack(s, T)).state).state;
  const twice = X.merge(once, X.unpack(X.pack(s, T)).state).state;
  assert.equal(twice.moments.length, once.moments.length);
  assert.equal(twice.goals.length, once.goals.length);
});
