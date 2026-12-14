import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const G = require('./nova-goals.js');

const T = 1_766_000_000_000;
const MIN = 60000;

function one() {
  return G.create([], { title: 'أفهم ملاحظات فا', why: 'عشان أجاوب من غير ما أسأل', steps: ['أقرا الملاحظات', 'ألخّصها'] }, T);
}

test('طموح جديد بيتحفظ كامل', () => {
  const g = one();
  assert.equal(g.length, 1);
  assert.equal(g[0].title, 'أفهم ملاحظات فا');
  assert.equal(g[0].steps.length, 2);
  assert.equal(g[0].steps[0].done, false);
  assert.equal(g[0].steps[0].local, true);
});

test('الفلوس والأسرار ما بيدخلوش كطموح', () => {
  assert.equal(G.create([], { title: 'أجمع فلوس', steps: ['أبيع حاجة'] }, T).length, 0);
  assert.equal(G.create([], { title: 'أحفظ الباسورد', steps: ['أكتبه'] }, T).length, 0);
  assert.equal(G.create([], { title: 'حاجة', steps: ['أشتري كتاب'] }, T).length, 0);
});

test('من غير عنوان أو من غير خطوة: مفيش طموح', () => {
  assert.equal(G.create([], { title: '', steps: ['خطوة'] }, T).length, 0);
  assert.equal(G.create([], { title: 'حاجة', steps: [] }, T).length, 0);
});

test('نفس العنوان مرتين ما بيتكررش', () => {
  const a = one();
  assert.equal(G.create(a, { title: 'أفهم ملاحظات فا', steps: ['خطوة'] }, T + 1).length, 1);
});

test('الحد الأقصى خمسة، والأقدم بيفضل', () => {
  let g = [];
  for (let i = 1; i <= 8; i++) g = G.create(g, { title: 'هدف ' + i, steps: ['خطوة'] }, T + i);
  assert.equal(g.length, G.MAX_GOALS);
  assert.equal(g[0].title, 'هدف 1');
});

test('الخطوات محدودة', () => {
  const steps = [];
  for (let i = 1; i <= 10; i++) steps.push('خطوة ' + i);
  const g = G.create([], { title: 'هدف', steps }, T);
  assert.equal(g[0].steps.length, G.MAX_STEPS);
});

test('تنفيذ خطوة بيزيد التقدم ويسجل الوقت', () => {
  let g = one();
  const id = g[0].id;
  g = G.tick(g, id, 0, T + MIN);
  assert.equal(g[0].steps[0].done, true);
  assert.equal(g[0].lastWorkedAt, T + MIN);
  assert.equal(g[0].attempts, 1);
  assert.deepEqual(G.progress(g[0]), { done: 1, total: 2, ratio: 0.5 });
});

test('آخر خطوة بتقفل الطموح', () => {
  let g = one();
  const id = g[0].id;
  g = G.tick(G.tick(g, id, 0, T + 1), id, 1, T + 2);
  assert.equal(g[0].retired, true);
});

test('خطوة غلط أو رقم غلط ما بيعملش حاجة', () => {
  const g = one();
  assert.deepEqual(G.tick(g, 'nope', 0, T), g);
  assert.deepEqual(G.tick(g, g[0].id, 9, T), g);
});

test('السياسة: مفيش شغل وصاحب الجهاز بيتكلم', () => {
  assert.equal(G.nextIdle(one(), { userActive: true, localModel: true }, T), null);
});

test('السياسة: مفيش شغل من غير موديل محلي', () => {
  assert.equal(G.nextIdle(one(), { localModel: false }, T), null);
});

test('السياسة: بطارية واطية = مفيش شغل', () => {
  assert.equal(G.nextIdle(one(), { localModel: true, batteryLow: true }, T), null);
});

test('السياسة: نص ساعة على الأقل بين الشغلتين', () => {
  const ctx = { localModel: true, lastIdleAt: T };
  assert.equal(G.nextIdle(one(), ctx, T + 10 * MIN), null);
  assert.ok(G.nextIdle(one(), ctx, T + 31 * MIN));
});

test('السياسة: ٣ مرات في اليوم وبس', () => {
  assert.equal(G.nextIdle(one(), { localModel: true, idleToday: 3 }, T), null);
  assert.ok(G.nextIdle(one(), { localModel: true, idleToday: 2 }, T));
});

test('أوفلاين: الخطوات بالترتيب، فطموح أول خطوة محتاجة نت بيتخطى', () => {
  const needsNet = G.create([], { title: 'هدف محتاج نت', steps: [{ text: 'أدوّر على مصدر', local: false }] }, T);
  assert.equal(G.nextIdle(needsNet, { localModel: true, online: false }, T), null);
  assert.ok(G.nextIdle(needsNet, { localModel: true, online: true }, T));

  const offlineOk = G.create(needsNet, { title: 'هدف على الجهاز', steps: ['أقرا الملاحظات'] }, T + 1);
  const pick = G.nextIdle(offlineOk, { localModel: true, online: false }, T + 2);
  assert.equal(pick.goal.title, 'هدف على الجهاز');
});

test('الطموح المقفول ما بيتاخدش', () => {
  let g = one();
  g = G.retire(g, g[0].id);
  assert.equal(G.nextIdle(g, { localModel: true }, T), null);
});

test('الملف التعبان بيرجع قايمة فاضية', () => {
  assert.deepEqual(G.parse('{{{'), []);
  assert.deepEqual(G.parse(null), []);
  assert.deepEqual(G.parse('{}'), []);
});

test('الحفظ والقراءة بيرجعوا نفس الشكل', () => {
  const g = one();
  assert.deepEqual(G.parse(G.stringify(g)), g);
});
