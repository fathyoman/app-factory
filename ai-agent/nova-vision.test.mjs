// «نوفا يشوف»: قراءة صورة على الموبايل، والنص بيدخل المحادثة، والصورة ما بتطلعش على الشبكة.
//
// اللي بيتأكد منه هنا: استخراج المبلغ/التاريخ/الرقم من نص مقروء، وإن مسار الإرسال بيقرا الصورة
// الأول وبيسيب المرفق نص لو القراءة نجحت. اللي ما بيتأكدش منه: دقة القراءة نفسها — دي في
// qa/ocr-receipt/ على صورة معروفة النص، وعلى التليفون في الآخر.
//
// التشغيل: node --test ai-agent/nova-vision.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' is gone from the page');
  let depth = 0;
  const start = page.indexOf('{', at);
  for (let i = start; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(at, i + 1); }
  }
  assert.fail(name + ' has no closing brace');
}

const visionFields = new Function(
  fnSource('visionFields') + '\n' + fnSource('visionFieldsLine') + '\nreturn {visionFields, visionFieldsLine};'
)();

const RECEIPT = `مطعم الشرقاوي
شارع الجيش - طنطا
ت: 01001234567
فاتورة رقم 4821
التاريخ: 20/12/2026
كشري وسط 35.00
الإجمالي 205.00
الصافي 233.70`;

test('a receipt gives a date, an amount and a number', () => {
  const f = visionFields.visionFields(RECEIPT);
  assert.deepEqual(f.map((x) => x.kind), ['تاريخ', 'مبلغ', 'رقم']);
  assert.equal(f[0].value, '20/12/2026');
  assert.equal(f[1].value, '233.70', 'the largest amount on the page');
  assert.equal(f[2].value, '01001234567');
});

test('text with no numbers gets no line at all', () => {
  assert.deepEqual(visionFields.visionFields('مفيش أرقام هنا خالص'), []);
  assert.equal(visionFields.visionFieldsLine([]), '');
});

test('a thousands separator does not become its own number', () => {
  const f = visionFields.visionFields('الفاتورة 1,250.50 جنيه بتاريخ 3/1/2026');
  assert.equal(f.find((x) => x.kind === 'مبلغ').value, '1250.50');
  assert.ok(!f.some((x) => x.kind === 'رقم' && x.value === '1250'), 'the amount was counted twice');
});

test('the year inside a date is not reported as a number', () => {
  const f = visionFields.visionFields('التاريخ: 20/12/2026');
  assert.ok(!f.some((x) => x.kind === 'رقم'), JSON.stringify(f));
});

test('an attached image is read on the phone before anything goes out', () => {
  const at = page.indexOf('if(att&&att.image&&visionReady()){');
  assert.ok(at > 0, 'the send path never asks the phone to read the image');
  const block = page.slice(at, at + 1700);
  assert.match(block, /await visionRead\(att\.image\)/, 'the read is not awaited');
  assert.match(block, /att=\{name:att\.name,text:_vr\.text/, 'the attachment does not become the text, so the image would still be sent');
  assert.match(block, /visionFieldsLine\(visionFields\(_vr\.text\)\)/, 'the fields line is not built from the read text');
});

test('a failed read leaves the attachment as it was', () => {
  const at = page.indexOf('if(att&&att.image&&visionReady()){');
  const block = page.slice(at, at + 1700);
  assert.match(block, /read failed/, 'a failed read is not written to the diagnosis log');
  assert.doesNotMatch(block, /att=null/, 'a failed read must not drop the attachment');
});

test('the fields line is shown under the message, not instead of it', () => {
  assert.match(page, /addMsg\('bot','🔎 '\+visionFieldsTxt\)/, 'the fields line is not shown');
});

test('nothing in the reading path uses the network', () => {
  const start = page.indexOf('var VISION_MS=');
  const end = page.indexOf('async function send(source){');
  assert.ok(start > 0 && end > start, 'the vision block is gone');
  const block = page.slice(start, end);
  for (const bad of ['fetch(', 'XMLHttpRequest', 'https://', 'http://']) {
    assert.ok(!block.includes(bad), 'the reading path mentions ' + bad);
  }
});

test('the model is credited where the app says what is in the build', () => {
  const at = page.indexOf("h.push('ocr: '");
  assert.ok(at > 0, 'the diagnosis report does not name the OCR model');
  const line = page.slice(at, at + 400);
  assert.match(line, /arabic-ocr-nano/, 'the model is not named');
  assert.match(line, /CC BY-SA 4\.0/, 'the weights licence is not named');
  assert.match(line, /huggingface\.co\/ahmadsy\/arabic-ocr-nano/, 'the licence link is not there');
});

test('the diagnosis shows how long the last read took', () => {
  assert.match(page, /var VISION_LAST=null/, 'the last read is not remembered');
  const at = page.indexOf("h.push('ocr: '");
  const line = page.slice(at - 400, at + 600);
  assert.match(line, /last read: /, 'the report does not show the last read');
  assert.match(line, /VISION_LAST\.ms/, 'the milliseconds are not shown');
});
