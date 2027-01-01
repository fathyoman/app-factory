// نص الواجهة مايدخلش البرومبت المحلي. اللي حصل على الموبايل: سأل «تعرف تعمل اى» فرد
// «الموبايل أخذ وقت أطول من اللي أنا مستنيه، فوقفت أستنى… اسألني تاني» — ودي حرفيًا الجملة
// اللي الصفحة بتكتبها وهي مستنية. السبب كان إن الرد بيتحفظ في HIST كردّ، والباني الطويل
// (nvLocalSys) كان بيحط آخر الأدوار في البرومبت، فالموديل شافها وكرّرها (ومعاها نبرة الفصحى).
//
// ١ يناير: الباني الطويل اتشال (مفيش حاجة كانت بتناديه)، والبرومبت المختصر مابيقراش HIST خالص —
// فمفيش أي طريق لنص واجهة يوصل للموديل. التست بيقيس القاعدة دي على نفس الحالة اللي كسرتها.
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
  for (; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error('مش لاقي آخر ' + name);
}

function sandbox(hist) {
  const src = grab('nvLocalShortLead') + '\n' + grab('nvLocalShortTools') + '\n' + grab('nvLocalShortSys') +
    '\nreturn nvLocalShortSys;';
  const fn = new Function('HIST', 'window', src);
  return fn(hist, {});
}

test('رد هو نص واجهة مايدخلش البرومبت المحلي', () => {
  const sys = sandbox([
    { role: 'user', text: 'تعرف تعمل اى' },
    { role: 'model', text: 'الموبايل أخد وقت أطول من اللي أنا مستنيه، فوقفت أستنى بدل ما أعلّق الصفحة. اسألني تاني.' }
  ]);
  const out = sys('تعرف تعمل اى', []);
  assert.ok(!out.includes('فوقفت أستنى'), 'نص المهلة لسه بيروح للموديل');
  assert.ok(!out.includes('تعرف تعمل اى'), 'السؤال لسه بيتكرر جوه البرومبت (بيتبعت في رسالة الـuser)');
});

test('حتى الرد الحقيقي مش في البرومبت: مفيش تاريخ خالص', () => {
  const sys = sandbox([
    { role: 'user', text: 'اسمي ايه' },
    { role: 'model', text: 'إنت فتحي.' }
  ]);
  const out = sys('اسمي ايه', []);
  assert.ok(!out.includes('إنت فتحي'), 'التاريخ رجع للبرومبت');
  assert.ok(!out.includes('آخر الكلام'), 'بلوك «آخر الكلام» رجع');
});

test('رسايل الانشغال والوقوف كمان مش بتوصل', () => {
  const sys = sandbox([
    { role: 'model', text: 'الموبايل لسه بيفكر في الرد اللي قبله. استنى ثانية واسألني تاني.' },
    { role: 'model', text: 'الرد المحلي السابق عالق من ٨٣ ثانية ولا يمكن إيقافه بأمان.' }
  ]);
  const out = sys('فين الرد؟', []);
  assert.ok(!out.includes('لسه بيفكر'), 'رسالة الانشغال لسه في البرومبت');
  assert.ok(!out.includes('عالق من'), 'رسالة الوقوف لسه في البرومبت');
});

test('الصفحة: الباني اللي كان بيحط التاريخ اتشال، والمختصر مابيقراش HIST', () => {
  assert.ok(!page.includes('function nvLocalSys('), 'الباني الطويل رجع');
  assert.ok(!page.includes('آخر الكلام بينّا'), 'بلوك «آخر الكلام بينّا» لسه في الصفحة');
  assert.ok(!/HIST\s*\[/.test(grab('nvLocalShortSys')), 'nvLocalShortSys لسه بيقرا HIST');
});
