/* تليجرام: أداة send_telegram + حقول البوت والـchat.
 * اللي بيتأكد منه: الأداة معلنة في السجل، وليها مسار تنفيذ بيرجع سبب واضح، وحقول الإعدادات
 * موجودة وبتحفظ وبتنادي NovaTg.start، والأداة محسوبة «أثرها برّه» في طبقة المهام.
 * اللي مش بيتأكد منه: إن الرسالة وصلت فعلًا — ده محتاج توكن حقيقي وجهاز. */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const tasks = readFileSync(new URL('./nova-tasks.js', import.meta.url), 'utf8');

test('الأداة معلنة في سجل الأدوات', () => {
  assert.match(page, /\{name:'send_telegram',description:/);
});

test('ليها مسار تنفيذ بيستخدم الجسر وبيرجع سبب واضح لو مفيش chat', () => {
  const at = page.indexOf("if(name==='send_telegram'){");
  assert.ok(at > 0, 'مفيش تنفيذ للأداة');
  const body = page.slice(at, at + 900);
  assert.match(body, /NovaTg\.send\(/);
  assert.match(body, /no chat id/);
  assert.match(body, /اتبعتت على تليجرام/);
});

test('حقول التوكن والـchat موجودة وبتحفظ وبتفتح الجسر', () => {
  assert.match(page, /id="tgToken"/);
  assert.match(page, /id="tgChat"/);
  assert.match(page, /NovaTg\.start\(_tk2,_ck2\)/);
  assert.match(page, /localStorage\.setItem\('tgToken'/);
});

test('الأداة محسوبة أثرها برّه في طبقة المهام (بتقف تطلب موافقة)', () => {
  const at = tasks.indexOf('var EXTERNAL_TOOLS');
  const list = tasks.slice(at, tasks.indexOf('];', at));
  assert.match(list, /'send_telegram'/);
});
