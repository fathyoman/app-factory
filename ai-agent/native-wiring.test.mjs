/* تستات ربط الطبقة الأصلية بالصفحة: الحاجات اللي بتتكسر في البناء أو بتسيب زرار ميت.
 * اللي بيتأكد منه: كل دالة جسر بتناديها الصفحة موجودة، كل جسر بيعدي على بوابة المتصل،
 * وسجل الأفعال بياخد النشاط نفسه مش كائن الجسر (ده اللي وقّف بيلد 49010782184).
 * اللي مابيتأكدش منه: إن الكود بيترجم فعلًا — ده شغل البناء نفسه.
 * التشغيل: node ai-agent/native-wiring.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const page = readFileSync(join(here, 'index.html'), 'utf8');
const main = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');
/* جسر الدماغ المحلي بيتسجّل باسم NovaBrain، ودواله في NovaBrain.kt مش في MainActivity —
   والصفحة بتنادي Android.loadTest من هناك. من غير الملف ده التست بيقول «جسر مش موجود» وهو موجود. */
const brain = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt'), 'utf8');
/* جسر التحكم في الموبايل بقى في access/AccessApi.kt، فمن غيره كل دواله بتتحسب «مش موجودة». */
const accessApi = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/access/AccessApi.kt'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };

/* 1) كل Android.x اللي بتناديها الصفحة موجود على الجسر، وإلا الزرار بيبقى ميت في صمت */
{
  const called = new Set([...page.matchAll(/Android\.([A-Za-z_]\w*)\s*\(/g)].map((m) => m[1]));
  const bridge = new Set([...main.matchAll(/@JavascriptInterface\s+public\s+[\w\.\[\]<>]+\s+([A-Za-z_]\w*)\s*\(/g)].map((m) => m[1])
    .concat([...brain.matchAll(/@JavascriptInterface\s*\n?\s*fun\s+([A-Za-z_]\w*)\s*\(/g)].map((m) => m[1]))
    .concat([...accessApi.matchAll(/@JavascriptInterface\s*\n?\s*fun\s+([A-Za-z_]\w*)\s*\(/g)].map((m) => m[1])));
  const missing = [...called].filter((n) => !bridge.has(n)).sort();
  if (missing.length) { bad('الصفحة بتنادي جسر مش موجود: ' + missing.join(', ')); }
  else { ok('كل ' + called.size + ' دالة جسر بتناديها الصفحة موجودة'); }
}

/* 2) مفيش جسر من غير بوابة المتصل */
{
  const methods = [...main.matchAll(/@JavascriptInterface\s+public\s+[\w\.\[\]<>]+\s+([A-Za-z_]\w*)\s*\(/g)];
  const open = methods.filter((m) => !main.slice(m.index + m[0].length, m.index + m[0].length + 400).includes('isTrustedCaller()')).map((m) => m[1]);
  if (open.length) { bad('جسر من غير isTrustedCaller: ' + open.join(', ')); }
  else { ok('كل ' + methods.length + ' جسر بيعدي على بوابة المتصل'); }
}

/* 2ب) جسر الدماغ المحلي: كل دالة بتتسجّل لازم تعدي على trusted.ok() */
{
  const methods = [...brain.matchAll(/@JavascriptInterface\s*\n?\s*fun\s+([A-Za-z_]\w*)\s*\(/g)];
  const open = methods.filter((m) => !brain.slice(m.index + m[0].length, m.index + m[0].length + 400).includes('trusted.ok()')).map((m) => m[1]);
  if (open.length) { bad('جسر دماغ من غير trusted.ok(): ' + open.join(', ')); }
  else { ok('كل ' + methods.length + ' دالة في جسر الدماغ بتعدي على بوابة المتصل'); }
}

/* 3) سجل الأفعال بياخد النشاط، مش كائن الجسر (خطأ الترجمة اللي وقّف البيلد) */
{
  if (/NovaCommands\.actionLog\(this\)/.test(main)) { bad('actionLog(this) جوّه الجسر: مش هتترجم'); }
  else if (!/NovaCommands\.actionLog\(MainActivity\.this\)/.test(main)) { bad('الوكيل مش بياخد سجل الأفعال المشترك'); }
  else { ok('سجل الأفعال بيتنادى بالنشاط نفسه'); }
}

/* 4) إعدادات الخدمة اللي بتتقرا من الصفحة كلها على الجسر */
{
  const need = ['aliveStart', 'aliveStop', 'aliveStatus', 'aliveTgGet', 'aliveTgSet', 'exactAlarmState', 'exactAlarmAsk'];
  const missing = need.filter((n) => !new RegExp('@JavascriptInterface public [\\w\\.\\[\\]<>]+ ' + n + '\\s*\\(').test(main));
  if (missing.length) { bad('جسر ناقص: ' + missing.join(', ')); } else { ok('جسور الإعدادات كلها موجودة'); }
}

if (failures) { console.log('---'); console.log(failures + ' فشل'); process.exit(1); }
console.log('---');
console.log('كل تستات الربط نجحت');
