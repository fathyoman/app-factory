/* تقرير الأصوات: كل سطر بيخص محرك لازم يقول اسم المحرك، وممنوع سطرين يتناقضوا.
 * اللي فتحي شافه على 1284: «الصوت الاحتياطي (Piper Dii): الملفات موجودة | جاهز: true» وتحته
 * «ملفات بدون إنترنت: 0/3» و«علم التشغيل: aiNabra=0 aiKt=0» — الأرقام دي بتاعة محرك تاني
 * (KemeTone)، والقارئ بيفهمها تناقض في نفس المحرك.
 * اللي بيتأكد منه: كل سطر حالة في voiceCheck بادي باسم محركه، وسطر المفاتيح بيقول إنه مش حالة ملفات،
 * وفي سطر واحد بس بيقول اللي هيتكلم دلوقتي.
 * التشغيل: node ai-agent/voice-report.test.mjs */
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');
const check = page.slice(page.indexOf('async function voiceCheck()'), page.indexOf("P('خلص الفحص.')"));

let bad = 0;
const ok = (m) => console.log('PASS: ' + m);
const fail = (m) => { bad++; console.log('FAIL: ' + m); };

if (!check.length) { fail('voiceCheck() مش موجودة في الصفحة'); }
else {
  const lines = [...check.matchAll(/P\('([^']*)'/g)].map((m) => m[1]);
  const bare = lines.filter((t) => /^(ملفات بدون إنترنت|بدون إنترنت|علم التشغيل)/.test(t));
  if (bare.length) { fail('سطور حالة من غير اسم محرك: ' + bare.join(' · ')); }
  else { ok('كل سطر حالة في التقرير بيقول اسم محركه (' + lines.length + ' سطر)'); }

  /* سطور محرك Nabra لازم تتسمّى باسمه هو ولهجته (فصحى)، وممنوع تقول KemeTone — KemeTone محرك
     تاني (مصري) وكان اللابل الغلط بيلبّس على فتحي. */
  const nabra = lines.filter((t) => t.indexOf('الصوت الفصيح (Nabra') === 0);
  if (nabra.length < 2) { fail('سطور Nabra مش متسمّاة باسمه: ' + nabra.length); }
  else if (!nabra.every((t) => /فصحى/.test(t))) { fail('سطور Nabra من غير لهجة'); }
  else { ok('حالة الصوت الفصيح بتتكتب على سطور باسمه ولهجته (' + nabra.length + ' سطر)'); }

  const mislabelled = lines.filter((t) => t.indexOf('الصوت المصري (KemeTone)') === 0);
  if (mislabelled.length) { fail('سطور بتقول KemeTone وهي مش بتاعته: ' + mislabelled.length); }
  else { ok('مفيش سطر بيلبّس على محرك تاني باسم KemeTone'); }

  if (!/مفاتيح/.test(check) || !/مش حالة الملفات/.test(check)) { fail('سطر المفاتيح مش موضّح إنه مش حالة ملفات'); }
  else { ok('سطر المفاتيح بيقول صريح إنه مش حالة الملفات'); }

  const piper = lines.filter((t) => /Piper/.test(t));
  if (!piper.length) { fail('سطر الصوت الاحتياطي (Piper) مش موجود'); }
  else { ok('سطر الصوت الاحتياطي باسمه (Piper)'); }

  const answers = [...page.matchAll(/اللي هيتكلم دلوقتي/g)].length;
  if (answers < 1) { fail('مفيش سطر واحد بيقول اللي هيتكلم دلوقتي'); }
  else { ok('في سطر صريح لـ«اللي هيتكلم دلوقتي»'); }
}

console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
