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

/* الخريطة كمان جوه الحزمة: صفحة الحزمة لازم تقرا خريطتها هي، مش خريطة الـAPK القديمة.
   (بوابة v163: على 1368 + حزمة، نوفا كانت بتقول أرقام خريطة 1368.) */
let finalOut = out;
try {
  const mapPath = path.join(path.dirname(path.resolve(input)), 'selfmap.json');
  if (fs.existsSync(mapPath)) {
    const raw = fs.readFileSync(mapPath, 'utf8');
    const json = JSON.parse(raw);            /* ملف مكسور = فشل بناء، مش حزمة بخريطة فاضية */
    /* ٢٧ ديسمبر (P0): البلوك كان `type="application/json"`، والفاحص اللي على تليفون فتحي
       بينفّذ `new Function` على كل بلوك من غير ما يسأل نوعه — فـJSON خام بيرمي
       `Unexpected token` والحزمة تترفض. والحزمة الجديدة بتتفحص بالكود القديم اللي على
       التليفون، فإصلاح الفاحص لوحده مش بينفع: البلوك نفسه لازم يبقى جافاسكريبت صحيحة.
       فبقى `var NV_SELFMAP = {...};` — والفاحص القديم بيعدّيه. */
    const tag = '<script id="nvSelfMapData">'
      + 'var NV_SELFMAP = ' + JSON.stringify(json).replace(/<\//g, '<\\/') + ';'
      + '</script>';
    /* لازم آخر `</body>` في الملف، مش أول واحد: nova-forge.js بيبني صفحة الأداة كنص جوه
       سترينج فيها `</body>`، فأول واحد كان بيقع جوه كود JS — الخريطة كانت بتندس جوه سترينج
       فالوسم مايتعملش أصلًا والـJSON بيقفل السترينج (بوابة v164: ٩٤ كيلو بلوك مش بيتحلل). */
    const bodyAt = finalOut.lastIndexOf('</body>');
    /* آخر `</script>` قبل الإدخال — مش بعده، وإلا الوسم نفسه بيتحسب. */
    const lastScriptEnd = finalOut.toLowerCase().lastIndexOf('</script>');
    if (bodyAt <= 0 || bodyAt < lastScriptEnd) {
      console.error('FATAL: مكان خريطة الحزمة جوه بلوك سكريبت أو مش موجود (bodyAt=' + bodyAt + ', lastScriptEnd=' + lastScriptEnd + ')');
      process.exit(1);
    }
    finalOut = finalOut.slice(0, bodyAt) + tag + '\n' + finalOut.slice(bodyAt);
    console.log('selfmap embedded: ' + raw.length + ' bytes');
  } else {
    console.log('selfmap.json مش جانب الصفحة — الحزمة هتستخدم خريطة الـAPK');
  }
} catch (e) {
  console.error('FATAL: selfmap.json مش صالح: ' + ((e && e.message) || e));
  process.exit(1);
}

/* حارس: أي بلوك سكريبت مش بيتحلل = بناء فاشل. عيب v164 (٩٤ كيلو بلوك مكسور) عدّى البناء
   والصفحة طلعت بترمي خطأ عند الفتح. الفحص ده بيمنع الصنف كله من إنه يتكرر. */
{
  const vm = await import('node:vm');
  const blocks = [...finalOut.matchAll(/<script([^>]*)>([\s\S]*?)<\/script>/g)];
  let broken = 0;
  const skipped = [];
  for (const b of blocks) {
    /* ٢٧ ديسمبر (P0): التخطي الصامت هو اللي خلّى بلوك JSON يعيش ست حزم. أي بلوك مش بيتحلل
       بيتسجّل بالاسم والحجم — ولو نوعه مش جافاسكريبت، بيبان في تقرير البناء. */
    const ty = (/type\s*=\s*["']([^"']*)["']/i.exec(b[1]) || [])[1] || '';
    const id = (/id\s*=\s*["']([^"']*)["']/i.exec(b[1]) || [])[1] || '';
    if (ty && !/^(text|application)\/(java|ecma)script$/i.test(ty) && !/^module$/i.test(ty)) {
      skipped.push({ id, ty, size: b[2].length });
      continue;
    }
    const code = b[2];
    if (!code || code.trim().length < 20) continue;
    try { new vm.Script(code); } catch (e) {
      broken++;
      console.error('FATAL: بلوك سكريبت مش بيتحلل (' + code.length + ' بايت): ' + e.message);
      console.error('  أوله: ' + JSON.stringify(code.slice(0, 80)));
    }
  }
  if (broken) process.exit(1);
  for (const sk of skipped) {
    console.log('SKIPPED block: type="' + sk.ty + '"' + (sk.id ? ' id="' + sk.id + '"' : '') + ' — ' + sk.size + ' حرف (مش جافاسكريبت، مش بيتحلل)');
  }
  console.log('script blocks parse: ' + blocks.length + ' checked, ' + skipped.length + ' skipped (مسجّلة فوق)');
}

fs.mkdirSync(path.dirname(path.resolve(output)), { recursive: true });
fs.writeFileSync(output, finalOut);
console.log('inlined ' + inlined + ' scripts (' + bytes + ' bytes) into ' + output);
