/* أداتين بتقولوا الحقيقة: الأداة اللي جسرها ناقص، وحالة الموسيقى.
 * التشغيل:  node ai-agent/tools-honesty.test.mjs
 *
 * اللي بيتأكد منه فعليًا: منطق الحالتين في الصفحة (قراءة المصدر)، لأن تشغيل runToolInner محتاج الصفحة
 * كلها بجسورها. اللي مابيتأكدش منه: نطق الرسايل على الموبايل نفسه.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

/* 1) the tool whose bridge is missing */
const fallback = PAGE.slice(PAGE.indexOf('var known=false;'), PAGE.indexOf('var known=false;') + 600);
check(fallback.indexOf("TOOLS[0].function_declarations.some") > 0,
  'the fallback checks whether the tool is a declared one');
check(fallback.indexOf('مش متاحة في النسخة المثبتة دي') > 0,
  'a declared tool with no bridge says the build does not have it');
check(fallback.indexOf("'أداة غير معروفة: '+name") > 0,
  'and an undeclared name is still an unknown tool');

/* 2) the music state */
const play = PAGE.slice(PAGE.indexOf("if(name==='play_music'&&Android.playMusic){"),
  PAGE.indexOf("if(name==='stop_music'&&Android.stopMusic){"));
check(play.indexOf('window.__musicOn=true') > 0, 'playing records that music is on');
check(play.indexOf('window.__musicQ=') > 0, 'and what was played');
const stop = PAGE.slice(PAGE.indexOf("if(name==='stop_music'&&Android.stopMusic){"),
  PAGE.indexOf('var known=false;'));
check(stop.indexOf('wasOn=!!window.__musicOn') > 0, 'stopping reads that state');
/* ٢٧ ديسمبر (الأب): «مفيش تأكيد = مفيش ادّعاء» — الجسر fire-and-forget فالنص بيقول «طلبت إيقاف»
   وبيسمّي الأغنية، مش «وقفتها». */
check(stop.indexOf('طلبت إيقاف «') > 0, 'it says what it stopped when it knows');
check(stop.indexOf('مش متأكد') > 0, 'and says it is not sure when it does not');

process.exit(failed ? 1 : 0);
