#!/usr/bin/env node
/* ضمّ ملفات الـJS الجانبية جوّه الصفحة وقت بناء الحزمة بس.
 *
 * السبب: الحزمة (OTA) بتحمل index.html لوحده. أي ملف JS جديد كان لازم APK جديد عشان يوصل،
 * وده كان هيخلي كل قدرة جديدة تحتاج بناء كامل. الضم بيخلي الملفات توصل مع الحزمة.
 *
 * قواعد:
 *  - البناء بس: الملفات الأصلية في الريبو مابتتلمسش، وindex.html بيفضل شغال لوحده في التطوير
 *    (سكربتات خارجية عادية).
 *  - كل ملف بيتلف في IIFE: مفيش اسم بيتسرب لنطاق الصفحة. كل ملفات ai-agent/*.js أصلًا IIFE
 *    وبتسجّل نفسها على window، فالتلف الزيادة مش بيغيّر حاجة.
 *  - `</script>` جوّه أي ملف بيتكتب `<\/script>` عشان مايقفلش الوسم بدري.
 *  - ملف مذكور ومش موجود = خروج بفشل، مش صفحة ناقصة بتتشحن.
 *
 * الاستخدام: node scripts/inline-js.mjs <index.html> <output.html>
 */
import fs from 'node:fs';
import path from 'node:path';

const [, , input, output] = process.argv;
if (!input || !output) {
  console.error('usage: node scripts/inline-js.mjs <index.html> <output.html>');
  process.exit(2);
}

const dir = path.dirname(path.resolve(input));
const html = fs.readFileSync(input, 'utf8');
/* أي مسار نسبي (بما فيه مجلدات زي nova-core/) — بس مش رابط خارجي ولا مسار مطلق. */
const TAG = /<script src="([^"]+\.js)"><\/script>/g;
const local = (n) => !/^(?:[a-z]+:)?\/\//i.test(n) && !n.startsWith('/') && !n.split('/').includes('..');

let inlined = 0, missing = [], bytes = 0;
const out = html.replace(TAG, (whole, name) => {
  if (!local(name)) return whole;
  const file = path.join(dir, name);
  if (!fs.existsSync(file)) { missing.push(name); return whole; }
  const body = fs.readFileSync(file, 'utf8').replace(/<\/script>/gi, '<\\/script>');
  bytes += body.length;
  inlined++;
  return '<script data-inlined="' + name + '">\n(function(){\n' + body + '\n})();\n</script>';
});

if (missing.length) {
  console.error('FATAL: ملفات مذكورة في الصفحة ومش موجودة: ' + missing.join(', '));
  process.exit(1);
}

fs.mkdirSync(path.dirname(path.resolve(output)), { recursive: true });
fs.writeFileSync(output, out);
console.log('inlined ' + inlined + ' scripts (' + bytes + ' bytes) into ' + output);
