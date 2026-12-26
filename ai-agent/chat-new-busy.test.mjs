/* Test: «محادثة جديدة» وسط رد — كانت بتسكت تمامًا (بوابة v165 قاستها: ١ محادثة قبل و١ بعد،
 * مفيش رسالة ولا خطأ). تعليم الأب (٢٦ ديسمبر): يا إما تتقفل ويبان إنها مش متاحة، يا إما توقف
 * الرد وتفتح محادثة جديدة — والسكوت مرفوض. والرد المتأخر مايرجعش للمحادثة الجديدة.
 * Run: node --test ai-agent/chat-new-busy.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i > 0, name + ' مش موجودة');
  let d = 0;
  for (let j = page.indexOf('{', i); j < page.length; j++) {
    if (page[j] === '{') d++;
    else if (page[j] === '}') { d--; if (!d) return page.slice(i, j + 1); }
  }
  return '';
}

const body = grab('chatNew');

test('الدوسة وقت الرد مابترجعش فاضية: بتوقف الرد وتفتح محادثة', () => {
  assert.doesNotMatch(body, /^\s*async function chatNew\(\)\{\s*if\(busy\)\{return;\}/, 'لسه بتسكت وقت الرد');
  assert.match(body, /nvStopTurn\(\)/, 'مفيش إيقاف للرد الشغال');
  assert.match(body, /CHATS\.push/, 'مفيش محادثة جديدة بتتفتح');
  assert.match(body, /chatSwitch\(id\)/, 'مفيش تحويل للمحادثة الجديدة');
});

test('لو وقف الرد: بيقول للمستخدم إنه وقف', () => {
  assert.match(body, /nvSay\(/, 'مفيش أي كلام للمستخدم بعد الإيقاف');
  assert.match(body, /وقفت/, 'الرسالة مش بتقول إن الرد اتوقف');
});

test('الرد المتأخر مايرجعش للمحادثة الجديدة (حارس الجيل موجود)', () => {
  /* nvStopTurn بيرفع CHATGEN، وsend() بيقارن turnGen قبل أي كتابة. */
  assert.match(grab('nvStopTurn'), /CHATGEN\+\+/, 'الإيقاف مش بيرفع الجيل');
  const guards = [...page.matchAll(/turnGen!==CHATGEN/g)].length;
  assert.ok(guards >= 2, 'حارس الجيل مش موجود في مسارات الرد: ' + guards);
});

test('التحويل بين المحادثات وقت الرد بيعمل نفس الحاجة', () => {
  const sw = grab('chatSwitch');
  assert.doesNotMatch(sw, /^\s*async function chatSwitch\(id\)\{\s*if\(busy\)\{return;\}/, 'التحويل لسه بيسكت');
  assert.match(sw, /nvStopTurn\(\)/, 'التحويل مابيوقفش الرد');
});
