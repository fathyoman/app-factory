import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const tg = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/NovaTelegram.java', import.meta.url), 'utf8');

/* طلب فتحي (٢٥ ديسمبر ١٠:٢٨ص): «خلي نوفا هي اللي تبعت لي رسالة» عشان يلاقي البوت.
   اسم البوت كان مش متخزن ولا معروض في أي مكان، والـchat id لوحده مش بيعرّفه على البوت. */

test('the app asks Telegram who the bot is, and keeps the username', () => {
  assert.ok(tg.includes('call("getMe"'), 'التطبيق عمره ما سأل تليجرام اسم البوت');
  assert.ok(tg.includes('botUser'), 'الاسم مش متخزن');
  assert.ok(tg.includes('r.optString("username"'), 'الاسم مش بيتقرا من رد getMe');
});

test('saving the token asks for the name, and the status reports it', () => {
  const start = tg.slice(tg.indexOf('public String start(String token'), tg.indexOf('public String stop()'));
  assert.ok(start.includes('fetchBotLater()'), 'حفظ التوكن مابيسألش عن الاسم');
  const status = tg.slice(tg.indexOf('public String status()'), tg.indexOf('public String start(String token'));
  assert.ok(status.includes('o.put("bot", botUser())'), 'الحالة مابترجّعش اسم البوت');
  assert.ok(status.includes('o.put("botError"'), 'الحالة مابتقولش إن التوكن غلط');
});

test('a wrong token is reported as a wrong token, not silence', () => {
  const fn = tg.slice(tg.indexOf('private void fetchBot()'), tg.indexOf('private void fetchBotLater()'));
  assert.ok(fn.includes('optBoolean("ok")'), 'الرد مش بيتفحص');
  assert.ok(fn.includes('التوكن مش صالح') || fn.includes('botError'), 'مفيش رسالة للتوكن الغلط');
});

test('settings show the bot name and a test-send button', () => {
  assert.ok(page.includes('id="tgBotLine"'), 'مفيش سطر لاسم البوت في الإعدادات');
  assert.ok(page.includes('function tgBotPaint()'), 'مفيش دالة بترسم اسم البوت');
  assert.ok(page.includes("'البوت: @'"), 'اسم البوت مش معروض بشكل @name');
  assert.ok(page.includes('function tgTestSend()'), 'مفيش زرار رسالة تجربة');
  assert.ok(page.includes('ابعتلي رسالة تجربة'), 'الزرار مش موجود في الشاشة');
  assert.ok(page.includes('دي رسالة تجربة من نوفا'), 'نص الرسالة التجريبية مش واضح');
});

test('the test message goes to the saved chat, and says what is missing', () => {
  const fn = page.slice(page.indexOf('function tgTestSend()'), page.indexOf('function tgTestSend()') + 1400);
  assert.ok(fn.includes('s.chatId'), 'الزرار مش بيتأكد من الـchat id');
  assert.ok(fn.includes('NovaTg.send('), 'الزرار مش بيبعت فعلًا');
  assert.ok(fn.includes('محتاج chat id'), 'مفيش رسالة بتقول إن الـchat ناقص');
  assert.ok(fn.includes('مانفعش'), 'الفشل بيعدي في صمت');
});

test('the name is read again after saving and when settings open', () => {
  const save = page.slice(page.indexOf('function saveSettings(quiet)'), page.indexOf('function saveSettings(quiet)') + 2500);
  assert.ok(save.includes('tgBotPaint()'), 'الحفظ مابيقراش الاسم بعد getMe');
  const open = page.slice(page.indexOf('function openSettings()'), page.indexOf('function openSettings()') + 700);
  assert.ok(open.includes('tgBotPaint()'), 'فتح الإعدادات مابيرسمش الاسم');
});
