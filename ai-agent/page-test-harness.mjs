/* هارنس واحد لتستات الصفحة: بيقرا `index.html` مرة، وبيقطّع منه الدالة أو السطر اللي التست محتاجه.
 *
 * ليه ملف مشترك: `page-read-honest.test.mjs` و`learn-skill.test.mjs` كانوا بيكرّروا نفس هيكل
 * القراءة والتقطيع سطر بسطر (٤٢ سطر مكرر)، وحاجز الدفع عدّها تكرار وقفل main (94 سطر، الحد 50).
 * المشترك هنا مرة واحدة، وكل ملف تست بيسيب اللي بيخصه هو بس.
 */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

/** مسار مجلد التستات — بيتستخدم لقراية ملفات الصفحة اللي جنبها. */
export const here = dirname(fileURLToPath(import.meta.url));

/** نص الصفحة المشحونة نفسها، مش نسخة تانية. */
export const page = readFileSync(join(here, 'index.html'), 'utf8');

/** الدالة كاملة (بالأقواس) من نص الصفحة، أو فشل واضح لو مش موجودة. */
export function sliceFn(name, source = page) {
  const at = source.indexOf('function ' + name + '(');
  assert.ok(at >= 0, 'no function ' + name);
  let i = source.indexOf('{', at);
  let depth = 0;
  for (; i < source.length; i++) {
    if (source[i] === '{') { depth++; }
    else if (source[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return source.slice(at, i);
}

/** السطر اللي بيبدأ بالنص ده، من غير اللي بعده. */
export function sliceLine(prefix, source = page) {
  const at = source.indexOf(prefix);
  assert.ok(at >= 0, 'no line ' + prefix);
  return source.slice(at, source.indexOf('\n', at));
}

/** من نص لعلامة النهاية شاملها — للحاجات اللي مش دالة (زي مصفوفة ثابتة). */
export function sliceSpan(start, endMarker, source = page) {
  const at = source.indexOf(start);
  assert.ok(at >= 0, 'no span ' + start);
  const to = source.indexOf(endMarker, at);
  assert.ok(to > at, 'span not closed: ' + start);
  return source.slice(at, to + endMarker.length);
}
