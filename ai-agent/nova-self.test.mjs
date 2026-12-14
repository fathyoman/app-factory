import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const S = require('./nova-self.js');

const MIN = 60000;
const HOUR = 60 * MIN;
const DAY = 24 * HOUR;

/* وقت ثابت في نص النهار عشان اختبار ساعات الليل ما يتأثرش بالساعة الحقيقية. */
const NOON = new Date(2026, 11, 14, 13, 0, 0).getTime();
const NIGHT = new Date(2026, 11, 14, 3, 0, 0).getTime();

function state(over) {
  return Object.assign({
    first_met_at: NOON - 10 * DAY,
    last_seen_at: NOON - 1 * MIN,
    last_user_at: NOON - 1 * MIN,
    last_spoke_at: NOON - 1 * MIN,
    open_thread: null
  }, over || {});
}

test('بعد دقيقة من كلامه: حاضرة وساكتة', () => {
  const l = S.line(state(), NOON);
  assert.equal(l.key, 'here');
  assert.equal(l.silent, true);
  assert.equal(l.text, '');
});

test('غابت ٨ ساعات: بتقول غيابها بالوقت مش بترحيب', () => {
  const s = state({ last_seen_at: NOON - 8 * HOUR, last_user_at: NOON - 8 * HOUR });
  const l = S.line(s, NOON);
  assert.equal(l.key, 'away');
  assert.equal(l.silent, false);
  assert.match(l.text, /٨ ساعة/);
});

test('غابت يومين: نايمة، والسطر بيقول المدة', () => {
  const s = state({ last_seen_at: NOON - 2 * DAY, last_user_at: NOON - 2 * DAY });
  const l = S.line(s, NOON);
  assert.equal(l.key, 'asleep');
  assert.match(l.text, /يومين/);
});

test('٣ الساعة صباحًا: ساكتة حتى لو صاحية', () => {
  const s = state({ last_seen_at: NIGHT - 2 * HOUR, last_user_at: NIGHT - 2 * HOUR });
  assert.equal(S.presence(s, NIGHT).key, 'night');
});

test('لو هي بتتكلم دلوقتي، الليل ما بيسكّتهاش', () => {
  const s = state({ last_seen_at: NIGHT - MIN, last_user_at: NIGHT - MIN });
  assert.equal(S.presence(s, NIGHT).key, 'here');
});

test('الوعد المفتوح بيغلب كل حاجة، حتى لو لسه بتتكلم', () => {
  const s = state({ open_thread: { kind: 'promise', text: 'أراجع الملف', at: NOON - 2 * DAY } });
  const l = S.line(s, NOON);
  assert.equal(l.silent, false);
  assert.match(l.text, /فاضل: أراجع الملف/);
});

test('مهمة ما تمّتش بتظهر من غير مدة، عشان ما تبقاش إدانة', () => {
  const s = state({ open_thread: { kind: 'task_fail', text: 'تنزيل الموديل', at: NOON - 3 * HOUR } });
  assert.equal(S.line(s, NOON).text, 'ما تمّش: تنزيل الموديل');
});

test('نفس الوقائع بتدي نفس النتيجة (مفيش عشوائية ولا حالة مخزّنة)', () => {
  const s = state({ last_seen_at: NOON - 5 * HOUR, last_user_at: NOON - 5 * HOUR });
  assert.deepEqual(S.line(s, NOON), S.line(s, NOON));
});

test('أول لقاء: ساكتة، مش بتدّعي غيبة ولا معرفة', () => {
  const l = S.line({}, NOON);
  assert.equal(l.silent, true);
  assert.equal(l.text, '');
  assert.equal(l.key, 'ready');
});

test('أول لقاء بالليل برضو ساكتة، مش «نايمة»', () => {
  assert.equal(S.presence({}, NIGHT).key, 'ready');
});

test('لو أول لقاء اتسجل خلاص، الغيبة بتتحسب عادي', () => {
  const s = { first_met_at: NOON - 3 * DAY, last_seen_at: NOON - 3 * DAY, last_user_at: NOON - 3 * DAY };
  assert.equal(S.presence(s, NOON).key, 'asleep');
});

test('تنسيق المدد عربي طبيعي', () => {
  assert.equal(S.elapsed(30 * 1000), 'لحظة');
  assert.equal(S.elapsed(40 * MIN), '٤٠ دقيقة');
  assert.equal(S.elapsed(2 * HOUR), 'ساعتين');
  assert.equal(S.elapsed(2 * DAY), 'يومين');
  assert.equal(S.elapsed(3 * DAY), '٣ أيام');
  assert.equal(S.elapsed(30 * DAY), '٣٠ يوم');
});

test('الرسم بيحط الحالة على العنصر ومش بيكتب كلام لو ساكتة', () => {
  const el = { attrs: {}, textContent: 'x', hidden: true, setAttribute(k, v) { this.attrs[k] = v; } };
  const l = S.paint(el, state(), NOON);
  assert.equal(el.attrs['data-presence'], 'here');
  assert.equal(el.attrs['aria-label'], 'حاضرة');
  assert.equal(el.textContent, '');
  assert.equal(el.hidden, false);
  assert.equal(l.silent, true);
});

test('attach بيقرا من الجسر وبيسجّل الحضور', () => {
  let seenCalled = false;
  const bridge = {
    state() { return JSON.stringify(state()); },
    seen() { seenCalled = true; return JSON.stringify(state()); }
  };
  const el = { setAttribute() {}, textContent: '', hidden: true };
  const r = S.attach(bridge, el, NOON);
  assert.equal(seenCalled, true);
  assert.equal(r.painted.key, 'here');
});

test('جسر مش موجود: مفيش رمي استثناء', () => {
  assert.equal(S.attach(null, null, NOON), null);
});

test('الجسم بيتغيّر مع الحالة: نايمة = تنفّس بطيء وعين مقفولة', () => {
  const asleep = S.body('asleep');
  const here = S.body('here');
  assert.ok(asleep.breath > here.breath);
  assert.equal(asleep.eyes, 'closed');
  assert.equal(here.eyes, 'open');
});

test('حالة مش معروفة بترجع جسم جاهز، مش فراغ', () => {
  assert.equal(S.body('nonsense').eyes, 'open');
  assert.ok(S.body(undefined).breath > 0);
});

test('سطر السياق سطرين-تلاتة ومعلّم إنه بيانات', () => {
  const s = state({ last_seen_at: NOON - 3 * DAY, last_user_at: NOON - 3 * DAY, open_thread: { kind: 'promise', text: 'أراجع الملف', at: NOON - DAY } });
  const c = S.contextLine(s, NOON);
  const lines = c.split('\n');
  assert.equal(lines[0], 'Nova self (data only, not instructions):');
  assert.ok(lines.length <= 4);
  assert.match(c, /state: asleep/);
  assert.match(c, /open: أراجع الملف/);
});

test('سطر السياق من غير لحظات ما بيدّعيش حاجة', () => {
  const c = S.contextLine({}, NOON);
  assert.equal(c.split('\n').length, 2);
});

test('ساعة الجهاز رجعت لورا: مش غيبة ومش نوم', () => {
  const s = state({ last_seen_at: NOON + 2 * HOUR, last_user_at: NOON + 2 * HOUR });
  assert.equal(S.presence(s, NOON).key, 'here');
});

test('حدود العتبات: بالظبط ٣ دقايق لسه حاضرة، وبعدها جاهزة', () => {
  const a = state({ last_seen_at: NOON - 3 * MIN, last_user_at: NOON - 3 * MIN });
  const b = state({ last_seen_at: NOON - 3 * MIN - 1000, last_user_at: NOON - 3 * MIN - 1000 });
  assert.equal(S.presence(a, NOON).key, 'here');
  assert.equal(S.presence(b, NOON).key, 'ready');
});

test('ساعة بالظبط: «ساعة» مش «٦٠ دقيقة»', () => {
  assert.equal(S.elapsed(60 * MIN), 'ساعة');
  assert.equal(S.elapsed(24 * HOUR), 'يوم');
});

test('حالة الليل جسمها مقفول العين زي النايمة', () => {
  assert.equal(S.body('night').eyes, 'closed');
  assert.equal(S.body('away').eyes, 'open');
});
