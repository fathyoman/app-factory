// نص الواجهة مايدخلش البرومبت. اللي حصل على الموبايل: سأل «تعرف تعمل اى» فرد
// «الموبايل أخذ وقت أطول من اللي أنا مستنيه، فوقفت أستنى… اسألني تاني» — ودي حرفيًا الجملة
// اللي الصفحة بتكتبها وهي مستنية. السبب: الرد ده بيتحفظ في HIST كردّ، وnvLocalSys بيحط آخر
// ٣ أدوار في البرومبت، فالموديل شافها وكرّرها (ومعاها نبرة الفصحى الرسمية).
//
// Run: node --test ai-agent/local-sys-no-ui-text.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const page = fs.readFileSync(path.join(ROOT, 'ai-agent/index.html'), 'utf8');

function grab(name) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة في الصفحة');
  let depth = 0, i = page.indexOf('{', start);
  const from = i;
  for (; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error('مش لاقي آخر ' + name);
}

function sandbox(hist) {
  /* ٣١ ديسمبر: nvLocalSys بقى بينادي nvAskText/nvModelText (سقف السؤال)، فلازم يتحمّلوا معاه. */
  const src = 'var NV_ASK_CHARS=2500,NV_ASK_SLOW=1200;\n' + grab('nvIsUiText') + '\n' + grab('nvModelText') + '\n' +
    grab('nvAskNote') + '\n' + grab('nvAskText') + '\n' + grab('nvLocalSys') + '\nreturn nvLocalSys;';
  const fn = new Function('HIST', 'window', src);
  return fn(hist, {});
}

test('رد هو نص واجهة مايدخلش «آخر الكلام بينّا»', () => {
  const sys = sandbox([
    { role: 'user', text: 'تعرف تعمل اى' },
    { role: 'model', text: 'الموبايل أخد وقت أطول من اللي أنا مستنيه، فوقفت أستنى بدل ما أعلّق الصفحة. اسألني تاني.' }
  ]);
  const out = sys('أنت نوفا.');
  assert.ok(!out.includes('فوقفت أستنى'), 'نص المهلة لسه بيروح للموديل');
  assert.ok(out.includes('تعرف تعمل اى'), 'كلام المستخدم لازم يفضل');
});

test('الرد الحقيقي بيفضل في البرومبت', () => {
  const sys = sandbox([
    { role: 'user', text: 'اسمي ايه' },
    { role: 'model', text: 'إنت فتحي.' }
  ]);
  const out = sys('أنت نوفا.');
  assert.ok(out.includes('إنت فتحي'), 'الرد الحقيقي اتشال');
});

test('رسايل الانشغال والوقوف كمان مش بتتحسب كلام نوفا', () => {
  const sys = sandbox([
    { role: 'model', text: 'الموبايل لسه بيفكر في الرد اللي قبله. استنى ثانية واسألني تاني.' },
    { role: 'model', text: 'الرد المحلي السابق عالق من ٨٣ ثانية ولا يمكن إيقافه بأمان.' }
  ]);
  const out = sys('أنت نوفا.');
  assert.ok(!out.includes('لسه بيفكر'), 'رسالة الانشغال لسه في البرومبت');
  assert.ok(!out.includes('عالق من'), 'رسالة الوقوف لسه في البرومبت');
});

test('نص المستخدم مابيتفلترش حتى لو شبه رسالة واجهة', () => {
  const sys = sandbox([{ role: 'user', text: 'الموبايل واقف ليه؟' }]);
  const out = sys('أنت نوفا.');
  assert.ok(out.includes('الموبايل واقف ليه؟'), 'كلام المستخدم اتشال بالغلط');
});
