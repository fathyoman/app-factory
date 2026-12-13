/* تست مسار السؤال القصير: القصير مش معناه من غير أدوات.
 * التشغيل:  node ai-agent/quick-path.test.mjs
 *
 * اللي بيتأكد منه فعليًا: الشرط اللي بيقرر المسار السريع في index.html، على رسايل حقيقية.
 * اللي مابيتأكدش منه: إن الموديل فعلا بينادي أداة — ده محتاج جهاز ومفتاح.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };

const a = PAGE.indexOf('var NV_FILLER=');
const b = PAGE.indexOf('window.__nvQuick=', a);
if (a < 0 || b < 0) { bad('the quick-path decision is not in the page'); process.exit(1); }
const end = PAGE.indexOf('\n', b);
const SLICE = PAGE.slice(a, end);

/* same code, same order, with the three inputs the line reads */
const decide = new Function('att', 'text', 'window', SLICE + '\nreturn window.__nvQuick;');

const quick = (text) => decide(null, text, { __musicOn: false });

/* a short request must keep its tools: the full path */
const mustBeFull = [
  'سعر الدولار', 'الطقس بكره', 'مين رئيس مصر', 'كام الساعه', 'عندك ادوات',
  'تقدر تبعت فويس', 'افتح يوتيوب', 'فكرني بعد ساعه', 'عامل ايه', 'ايه الاخبار',
  'الدولار بكام', 'اخبار النهارده', 'مين كسب', 'فين القاهره',
];
/* filler is the only thing that earns the fast, tool-less path */
const mustBeQuick = ['طيب', 'تمام', 'ماشي', 'هههه', 'ايه', 'إيه', 'شكرا', 'تسلم', 'لا', 'ايوه', 'اممم', 'صباح الخير'];

mustBeFull.forEach(t => {
  if (quick(t)) { bad('a short request still takes the tool-less path: ' + t); } else { ok('full path: ' + t); }
});
mustBeQuick.forEach(t => {
  if (!quick(t)) { bad('filler lost the fast path: ' + t); } else { ok('fast path: ' + t); }
});

/* the length budget is untouched: a long filler line is still not quick by accident */
if (quick('طيب تمام ماشي خلاص كده حلو جميل اوي كمان مرة')) { bad('a long filler line took the fast path'); } else { ok('the 14-character budget still holds'); }

console.log(failed ? ('FAILURES: ' + failed) : 'ALL PASS');
process.exit(failed ? 1 : 0);
