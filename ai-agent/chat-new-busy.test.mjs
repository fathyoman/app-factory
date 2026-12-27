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

test('لو وقف الرد: النص بيقول إنه اتلغى وإن التوليد بيكمل', () => {
  assert.match(body, /nvSay\(/, 'مفيش أي كلام للمستخدم بعد الإيقاف');
  assert.match(body, /اتلغى/, 'الرسالة مش بتقول إن الرد اتلغى');
  assert.match(body, /بيكمل في الخلفية/, 'الرسالة مش بتقول إن التوليد الجاري بيكمل في الخلفية');
  assert.doesNotMatch(body, /وقفت/, 'لسه بتقول «وقفت» والتوليد بيكمّل — ده كلام بيكدب');
});

test('زرار الإيقاف نفسه بيقول الحقيقة: اتلغى، والتوليد بيكمل', () => {
  const stop = grab('nvStopTurn');
  assert.match(stop, /اتلغى/, 'نص الإيقاف مش بيقول إن الرد اتلغى');
  assert.match(stop, /بيكمل في الخلفية/, 'نص الإيقاف مش بيقول إن التوليد بيكمل');
  assert.doesNotMatch(stop, /وقفت/, 'نص الإيقاف لسه بيقول «وقفت»');
  assert.doesNotMatch(stop, /مش هيتزنق/, 'لسه بيوعد إن السؤال اللي بعده مش هيتزنق — والديكود بيكمّل');
});

test('الرد الملغي: ميتعرضش، وميتحفظش في التاريخ، فميدخلش سياق اللي بعده', () => {
  /* الدالة نقية، فبتتقاس بسلوكها مش بشكل الكود. */
  const stale = new Function('return (' + grab('nvTurnStale') + ')')();
  assert.equal(stale(3, 4), true, 'رد من جيل قديم لازم يتلغي');
  assert.equal(stale(4, 4), false, 'رد من نفس الجيل لازم يعدّي');
  const guards = [...page.matchAll(/nvTurnStale\(turnGen,CHATGEN\)/g)].length;
  assert.ok(guards >= 2, 'حارس الرد الملغي مش في مسارات الرد: ' + guards);
  const iSave = page.indexOf("HIST.push({role:'model',text:reply");
  const iGuard = page.lastIndexOf('if(nvTurnStale(turnGen,CHATGEN)){novaSetBusy(false);return;}', iSave);
  assert.ok(iSave > 0, 'مفيش حفظ للرد في التاريخ');
  assert.ok(iGuard > 0 && iGuard < iSave, 'الحارس مش قبل الحفظ — الرد الملغي هيدخل تاريخ المحادثة');
  const iDraw = page.indexOf('addActs(thinking,reply,true)', iSave);
  assert.ok(iGuard < iDraw, 'الحارس مش قبل الرسم');
});

test('الرد المتأخر مايرجعش للمحادثة الجديدة (حارس الجيل موجود)', () => {
  /* nvStopTurn بيرفع CHATGEN، وsend() بيقارن turnGen قبل أي كتابة. */
  assert.match(grab('nvStopTurn'), /CHATGEN\+\+/, 'الإيقاف مش بيرفع الجيل');
  const guards = [...page.matchAll(/nvTurnStale\(turnGen,CHATGEN\)/g)].length;
  assert.ok(guards >= 2, 'حارس الجيل مش موجود في مسارات الرد: ' + guards);
});

test('التحويل بين المحادثات وقت الرد بيعمل نفس الحاجة', () => {
  const sw = grab('chatSwitch');
  assert.doesNotMatch(sw, /^\s*async function chatSwitch\(id\)\{\s*if\(busy\)\{return;\}/, 'التحويل لسه بيسكت');
  assert.match(sw, /nvStopTurn\(\)/, 'التحويل مابيوقفش الرد');
});
