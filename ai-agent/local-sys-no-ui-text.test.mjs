// نص الواجهة مايدخلش البرومبت المحلي. اللي حصل على الموبايل: سأل «تعرف تعمل اى» فرد
// «الموبايل أخذ وقت أطول من اللي أنا مستنيه، فوقفت أستنى… اسألني تاني» — ودي حرفيًا الجملة
// اللي الصفحة بتكتبها وهي مستنية. السبب كان إن الرد بيتحفظ في HIST كردّ، والباني الطويل
// (nvLocalSys) كان بيحط آخر الأدوار في البرومبت، فالموديل شافها وكرّرها (ومعاها نبرة الفصحى).
//
// ١ يناير: البرومبت المحلي مابقاش فيه تاريخ خالص، فمفيش طريق لنص واجهة يوصل للموديل. الباني
// الطويل (nvLocalSys) رجع كغلاف بيرجّع نفس البرومبت المختصر — الحزمة المنشورة v161 لسه بتناديها —
// وده اللي التست بيقيسه على نفس الحالة اللي كسرت القاعدة.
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
    '\n' + grab('nvLocalSys') + '\nreturn {short:nvLocalShortSys,long:nvLocalSys};';
  const fn = new Function('HIST', 'window', src);
  return fn(hist, {});
}

test('رد هو نص واجهة مايدخلش البرومبت المحلي', () => {
  const sys = sandbox([
    { role: 'user', text: 'تعرف تعمل اى' },
    { role: 'model', text: 'الموبايل أخد وقت أطول من اللي أنا مستنيه، فوقفت أستنى بدل ما أعلّق الصفحة. اسألني تاني.' }
  ]);
  const out = sys.short('تعرف تعمل اى', []);
  assert.ok(!out.includes('فوقفت أستنى'), 'نص المهلة لسه بيروح للموديل');
  assert.ok(!out.includes('تعرف تعمل اى'), 'السؤال لسه بيتكرر جوه البرومبت (بيتبعت في رسالة الـuser)');
});

test('حتى الرد الحقيقي مش في البرومبت: مفيش تاريخ خالص', () => {
  const sys = sandbox([
    { role: 'user', text: 'اسمي ايه' },
    { role: 'model', text: 'إنت فتحي.' }
  ]);
  const out = sys.short('اسمي ايه', []);
  assert.ok(!out.includes('إنت فتحي'), 'التاريخ رجع للبرومبت');
  assert.ok(!out.includes('آخر الكلام'), 'بلوك «آخر الكلام» رجع');
});

test('رسايل الانشغال والوقوف كمان مش بتوصل', () => {
  const sys = sandbox([
    { role: 'model', text: 'الموبايل لسه بيفكر في الرد اللي قبله. استنى ثانية واسألني تاني.' },
    { role: 'model', text: 'الرد المحلي السابق عالق من ٨٣ ثانية ولا يمكن إيقافه بأمان.' }
  ]);
  const out = sys.short('فين الرد؟', []);
  assert.ok(!out.includes('لسه بيفكر'), 'رسالة الانشغال لسه في البرومبت');
  assert.ok(!out.includes('عالق من'), 'رسالة الوقوف لسه في البرومبت');
});

/* ١ يناير (توافق OTA): الحزمة المنشورة v161 لسه بتنادي nvLocalSys(base,names)، فالدالة موجودة
   كغلاف. اللي مهم إنها تاخد السلوك المتصلح: نفس برومبت nvLocalShortSys، من غير تاريخ. */
test('nvLocalSys (اللي الحزم القديمة بتناديها) بترجع البرومبت المختصر من غير تاريخ', () => {
  const hist = [
    { role: 'user', text: 'تعرف تعمل اى' },
    { role: 'model', text: 'الموبايل أخد وقت أطول من اللي أنا مستنيه، فوقفت أستنى. اسألني تاني.' }
  ];
  const sys = sandbox(hist);
  assert.equal(typeof sys.long, 'function', 'nvLocalSys مش موجودة — الحزم القديمة هتقع');
  const viaLong = sys.long('شخصية قديمة', []);
  assert.equal(viaLong, sys.short('تعرف تعمل اى', []), 'nvLocalSys مش بترجع نفس البرومبت المختصر');
  assert.equal(viaLong, sys.long('سؤال تاني خالص', []), 'nvLocalSys بتتغير مع السؤال');
  assert.ok(!viaLong.includes('فوقفت أستنى'), 'نص واجهة رجع للـsystem عن طريق nvLocalSys');
  assert.ok(!viaLong.includes('تعرف تعمل اى'), 'السؤال رجع للـsystem عن طريق nvLocalSys');
  assert.ok(!viaLong.includes('آخر الكلام'), 'بلوك «آخر الكلام» رجع');
  assert.ok(!viaLong.includes('شخصية قديمة'), 'البرومبت القديم اللي بيتبعت كوسيط اتستخدم');
});

test('الصفحة: مفيش قراءة HIST في أي باني للبرومبت المحلي', () => {
  assert.ok(page.includes('function nvLocalSys('), 'nvLocalSys اتشالت — الحزم القديمة هتقع');
  assert.ok(!/آخر الكلام/.test(grab('nvLocalShortSys')) && !/آخر الكلام/.test(grab('nvLocalSys')),
    'بلوك «آخر الكلام» رجع في واحد من البانيين');
  assert.ok(!/HIST\s*\[/.test(grab('nvLocalShortSys')), 'nvLocalShortSys لسه بيقرا HIST');
  assert.ok(!/HIST\s*\[/.test(grab('nvLocalSys')), 'nvLocalSys لسه بيقرا HIST');
  assert.ok(page.includes('function nvIsUiText('), 'nvIsUiText اتشالت — v161 بتناديها');
});
