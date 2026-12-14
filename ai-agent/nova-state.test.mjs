import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const N = require('./nova-state.js');

const MIN = 60000;
const T = 1_766_000_000_000;

test('الذات الفاضية شكلها معروف', () => {
  const s = N.empty();
  assert.equal(s.first_met_at, 0);
  assert.deepEqual(s.moments, []);
  assert.equal(N.openThread(s), null);
});

test('أول فتح بيسجّل أول لقاء مرة واحدة', () => {
  let s = N.seen(N.empty(), T);
  assert.equal(s.first_met_at, T);
  s = N.seen(s, T + MIN);
  assert.equal(s.first_met_at, T);
  assert.equal(s.last_seen_at, T + MIN);
  assert.equal(s.open_count, 2);
});

test('كلامه بيحرّك آخر كلامه، وكلامها ما بيحركوش', () => {
  let s = N.moment(N.empty(), 'user', 'إزيك', T);
  assert.equal(s.last_user_at, T);
  s = N.moment(s, 'nova', 'تمام', T + 1);
  assert.equal(s.last_user_at, T);
  assert.equal(s.last_spoke_at, T + 1);
});

test('الأسرار والفلوس ما بيتحفظوش', () => {
  for (const bad of ['my password is abc', 'card 4111 1111 1111 1111', 'ادفع الفاتورة']) {
    assert.equal(N.moment(N.empty(), 'user', bad, T).moments.length, 0, bad);
  }
  assert.equal(N.refused('راجع الملف'), false);
});

test('اللحظات محدودة وبتقطّع من الأول', () => {
  let s = N.empty();
  for (let i = 1; i <= 20; i++) s = N.moment(s, 'note', 'لحظة ' + i, T + i);
  assert.equal(s.moments.length, N.MAX_MOMENTS);
  assert.equal(s.moments[s.moments.length - 1].text, 'لحظة 20');
  assert.equal(s.moments[0].text, 'لحظة 9');
});

test('النص الطويل بيتقطع مش بيترفض', () => {
  const s = N.moment(N.empty(), 'note', 'ا'.repeat(500), T);
  assert.equal(s.moments[0].text.length, N.MAX_TEXT);
});

test('الوعد المفتوح بيغلب المهمة الناجحة', () => {
  let s = N.moment(N.empty(), 'promise', 'أراجع الملف', T);
  s = N.moment(s, 'task_ok', 'فتحت التطبيق', T + 1);
  assert.equal(N.openThread(s).text, 'أراجع الملف');
});

test('نسيان الخيط بيسيب أول لقاء', () => {
  let s = N.seen(N.empty(), T);
  s = N.moment(s, 'user', 'إزيك', T + 1);
  const f = N.forgetThread(s);
  assert.equal(f.first_met_at, T);
  assert.equal(f.moments.length, 0);
  assert.equal(f.last_user_at, 0);
});

test('الملف التعبان بيرجع ذات فاضية، مش استثناء', () => {
  assert.deepEqual(N.parse('{'), N.empty());
  assert.deepEqual(N.parse(null), N.empty());
  assert.deepEqual(N.parse('[]'), N.empty());
});

test('نص JSON بيعدي ويرجع زي ما هو', () => {
  const s = N.moment(N.seen(N.empty(), T), 'user', 'قهوة سادة', T + 1);
  const again = N.parse(N.stringify(s));
  assert.deepEqual(again, s);
});

test('المراجعة بتتحفظ عشان الشخصية تفضل مفهومة لو اتغيرت', () => {
  const s = N.withRevision(N.empty(), 'nova-r2');
  assert.equal(s.persona_revision, 'nova-r2');
  assert.equal(N.parse(N.stringify(s)).persona_revision, 'nova-r2');
});

test('نوع مش معروف بيتحول لـnote، والملف بيفضل مقروء', () => {
  const s = N.parse(JSON.stringify({ first_met_at: T, moments: [{ at: T, kind: 'weird', text: 'حاجة' }] }));
  assert.equal(s.moments[0].kind, 'note');
});

test('العدّاد السالب بيرجع صفر', () => {
  assert.equal(N.parse('{"open_count":-5}').open_count, 0);
});

test('المراجعة الطويلة بتتقص لـ٤٠ حرف', () => {
  assert.equal(N.withRevision(N.empty(), 'x'.repeat(100)).persona_revision.length, 40);
});
