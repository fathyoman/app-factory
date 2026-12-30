#!/usr/bin/env node
/**
 * جرد مداخل التنزيل: كل **دالة** فيها `ModelDownloadService.start(` لازم تكون في القايمة دي،
 * في أي ملف — حتى لو الملف مجرود أصلًا. المفتاح اسم الدالة + الملف، مش الملف بس.
 *
 * ⚠️ الجرد إنذار، مش إثبات. الضمانة الحقيقية إن `maybeStart` private (مفيش حد برّه الخدمة
 * بيوصلها)، وإن `ModelDownloadRule.serviceStart` ليها نداء واحد في الإنتاج جوه الخدمة.
 * اللي بعده ما يعتمدش على السكربت ده لوحده: لو حد لوى الطريق جوه الخدمة، الجرد مش هيشوفها.
 *
 * السبب (سلمى، ٢٧ ديسمبر): التستات على الدالة الخالصة لوحدها مش كفاية؛ ولازم أي مدخل جديد يبان.
 * النسخة الأولى كانت بتعدّ النداءات جوه الملف، فـwrapper جوه ملف مجرود كان بيعدّي.
 *
 * الاستخدام: node scripts/download-entrypoints.mjs [root]
 */
import { readFileSync, existsSync, readdirSync } from 'node:fs';
import { join } from 'node:path';

const ROOT = process.argv[2] || '.';
const MAIN = join(ROOT, 'app/src/main/java');

/* القايمة: الدالة ← مين هي وإيه نوع الدوسة. */
const INVENTORY = [
  { file: 'com/builder/htmlapp/localbrain/NovaBrain.kt', fun: 'download', who: 'أمر الشات من الصفحة', tap: true },
  { file: 'com/builder/htmlapp/localbrain/NovaBrain.kt', fun: 'downloadLiteRtModel', who: 'زر تنزيل موديل LiteRT-LM', tap: true },
  { file: 'com/builder/htmlapp/localbrain/ModelSelf.kt', fun: 'tune', who: 'زر التنزيل', tap: true }
];

function walk(dir) {
  if (!existsSync(dir)) return [];
  const out = [];
  for (const e of readdirSync(dir, { withFileTypes: true })) {
    const p = join(dir, e.name);
    if (e.isDirectory()) out.push(...walk(p));
    else if (e.name.endsWith('.kt')) out.push(p);
  }
  return out;
}

/* الدالة اللي فيها السطر: آخر `fun` قبل النداء. */
function enclosingFun(lines, callLine) {
  for (let j = callLine; j >= 0; j--) {
    const m = lines[j].match(/^\s*(?:private |internal |public |override |suspend |inline )*fun\s+([A-Za-z_][\w]*)/);
    if (m) return m[1];
  }
  return '(خارج أي دالة)';
}

const problems = [];
const files = walk(MAIN);
const found = [];   /* {file, fun, args} */

for (const f of files) {
  const text = readFileSync(f, 'utf8');
  if (!text.includes('ModelDownloadService.start(')) continue;
  const rel = f.slice(MAIN.length + 1);
  const lines = text.split('\n');
  lines.forEach((l, i) => {
    for (const m of l.matchAll(/ModelDownloadService\.start\(([^)]*)\)/g)) {
      found.push({ file: rel, fun: enclosingFun(lines, i), args: m[1], line: i + 1 });
    }
  });
}

/* ١) كل دالة فيها نداء لازم تكون في الجرد — بالاسم، في أي ملف. */
for (const c of found) {
  const hit = INVENTORY.find((e) => e.file === c.file && e.fun === c.fun);
  if (!hit) {
    problems.push(`دالة مش في الجرد: ${c.file} :: ${c.fun}() — سطر ${c.line}. ضيفها في scripts/download-entrypoints.mjs أو اشيلها`);
  } else if (hit.tap && !/userTap\s*=\s*true/.test(c.args)) {
    problems.push(`مدخل ${hit.who} بينده من غير userTap = true: ${c.file} :: ${c.fun}()`);
  }
}

/* ٢) وكل بند في الجرد لازم يلاقي دالته فعلًا. */
for (const e of INVENTORY) {
  const n = found.filter((c) => c.file === e.file && c.fun === e.fun).length;
  if (!n) { problems.push(`بند في الجرد مش موجود في الكود: ${e.file} :: ${e.fun}() (${e.who})`); continue; }
  console.log(`✓ مدخل: ${e.who} — ${e.file.split('/').pop()} :: ${e.fun}() (${n} نداء، دوسة=${e.tap})`);
}

/* ٣) الطبقة اللي فوق: maybeStart private، وبتنادي serviceStart، وليها نداء واحد للـserviceStart. */
const svcPath = join(MAIN, 'com/builder/htmlapp/localbrain/ModelDownloadService.kt');
const svc = readFileSync(svcPath, 'utf8');
if (!/private fun maybeStart\(/.test(svc)) problems.push('maybeStart مش private — الضمانة الحقيقية اتكسرت');
else console.log('✓ الطبقة اللي فوق: maybeStart private');
const svcCalls = (svc.match(/ModelDownloadRule\.serviceStart\(/g) || []).length;
if (svcCalls !== 1) problems.push(`ModelDownloadRule.serviceStart ليها ${svcCalls} نداء في الخدمة — المتوقع ١`);
else console.log('✓ الطبقة اللي فوق: serviceStart ليها نداء واحد في الخدمة');
const onStart = svc.slice(svc.indexOf('override fun onStartCommand('), svc.indexOf('override fun onStartCommand(') + 900);
if (!onStart.includes('maybeStart()')) problems.push('onStartCommand مش بتنادي maybeStart');
else console.log('✓ مدخل: onStartCommand (أمر/زر/استكمال بعد إعادة تشغيل) → maybeStart');
const cb = svc.indexOf('override fun onAvailable(');
const onAvail = cb > 0 ? svc.slice(cb, cb + 500) : '';
if (!onAvail.includes('maybeStart()')) problems.push('onAvailable مش بتنادي maybeStart');
else console.log('✓ مدخل: onAvailable (رجوع الشبكة) → maybeStart');

if (problems.length) {
  console.error('جرد مداخل التنزيل: ' + problems.length + ' مشكلة');
  for (const p of problems) console.error('  ✗ ' + p);
  process.exit(1);
}
console.log('جرد مداخل التنزيل: تمام — ' + INVENTORY.length + ' دالة إنتاجية، كلهم بيدوسة مستخدم، والقرار في serviceStart');
