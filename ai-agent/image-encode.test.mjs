/* سلوك ترميز الصورة قبل الإرسال: النوع والحاجز.
 *
 * ٢٧ ديسمبر (البوابة): التستات القديمة كانت بتقيس نص الكود (regex على الصفحة) — بتعدّي والعيب
 * موجود، وبتحمر والشغل سليم. التست ده بيشغّل الدالتين نفسهم من الصفحة ويقيس نتيجتهم.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const PAGE = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(name) {
  const at = PAGE.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'الدالة ' + name + ' مش موجودة في الصفحة');
  let d = 0;
  const open = PAGE.indexOf('{', at);
  for (let k = open; k < PAGE.length; k++) {
    if (PAGE[k] === '{') { d++; }
    else if (PAGE[k] === '}') { d--; if (d === 0) { return PAGE.slice(at, k + 1); } }
  }
  throw new Error('مش لاقي آخر ' + name);
}

const ctx = vm.createContext({ String, Number });
/* nvImageOk بقى بيسأل سؤال الحمولة من دالة واحدة (nvImagePayload) — بيتحمّل معاها. */
vm.runInContext([grab('nvMimeFromDataUrl'), grab('nvImagePayload'), grab('nvImageOk')].join('\n'), ctx);
const mime = (u) => vm.runInContext('nvMimeFromDataUrl(' + JSON.stringify(u) + ')', ctx);
const ok = (w, h, b) => vm.runInContext('nvImageOk(' + w + ',' + h + ',' + JSON.stringify(b) + ')', ctx);

test('النوع بيتقرا من الـdata URL نفسه', () => {
  assert.equal(mime('data:image/png;base64,AAAA'), 'image/png');
  assert.equal(mime('data:image/jpeg;base64,AAAA'), 'image/jpeg');
  assert.equal(mime('data:image/webp;base64,AAAA'), 'image/webp');
});

test('مفيش data URL صالح → الافتراضي jpeg (مش نوع مخترع)', () => {
  assert.equal(mime(''), 'image/jpeg');
  assert.equal(mime(null), 'image/jpeg');
  assert.equal(mime('base64,AAAA'), 'image/jpeg');
});

test('حاجز الصورة بيرفض الفاضي والأبعاد الصفرية والقزم', () => {
  assert.equal(ok(0, 100, 'x'.repeat(200)), false, 'عرض صفر');
  assert.equal(ok(100, 0, 'x'.repeat(200)), false, 'طول صفر');
  assert.equal(ok(100, 100, 'x'.repeat(50)), false, 'بيانات أقصر من ١٠٠ حرف');
  assert.equal(ok(100, 100, ''), false, 'بيانات فاضية (data:, بترجّع سلسلة فاضية)');
});

test('حاجز الصورة بيعدّي صورة حقيقية', () => {
  assert.equal(ok(1, 1, 'A'.repeat(101)), true);
  assert.equal(ok(1280, 900, 'A'.repeat(5000)), true);
});
