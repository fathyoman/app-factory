/* Test: فقاعة الترحيب مالهاش أزرار رد، والكرة الصغيرة بتختفي لما الشات فيه محتوى.
 * بوابة v168: فقاعة الترحيب كانت لسه «نسخ · إعادة · أطول» + أيقونتين (ستايل تالت)، و#orbMini
 * (٤٢px، fixed) كانت بتطفو فوق الشات وتغطي سطر من الجواب وزرار «جرّب تاني».
 * Run: node --test ai-agent/welcome-actions-orb.test.mjs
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

test('فقاعة الترحيب (قبل أي كلام من المستخدم) مالهاش أزرار', () => {
  const body = grab('addMsg');
  assert.match(body, /if\(lastUserAsk\)\{msgActions/, 'الأزرار لسه بتتضاف على الترحيب');
});

test('الكرة الصغيرة بتتخفي لما الشات فيه رسالة', () => {
  const sync = grab('nvOrbSync');
  assert.match(sync, /querySelector\('\.msg'\)/, 'مفيش فحص لمحتوى الشات');
  assert.match(sync, /classList\.add\('off'\)/, 'مفيش إخفاء');
  assert.match(sync, /classList\.remove\('off'\)/, 'مفيش رجوع في محادثة فاضية');
  assert.match(grab('addMsg'), /nvOrbSync\(\)/, 'الفحص مش متندى بعد إضافة الرسالة');
});

test('الكرة لسه ليها مفتاح في الإعدادات (مش اتشالت من المنتج)', () => {
  assert.match(page, /orbMiniTog/, 'مفتاح الكرة اتشال');
  assert.match(page, /id="orbMiniBtn"/);
});
