/* ١ يناير: السؤال الحالي كان بيتبعت مرتين في المدخل (system + text). «الإصلاح» اللي قبله قصّر
 * نسخة الـsystem لـ٢٠٠ حرف بدل ما يشيلها، والتست كان بيعدّي كدبة: بيدوّر على السؤال الكامل
 * (٢٥٠٠ حرف) في الـsystem، والنسخة المقطوعة مش هتلاقيها، فالبحث بيرجع صفر والشرط بيعدّي.
 * التست ده بيقيس الحقيقة اللي بتهم: مفيش أي جزء من السؤال في الـsystem — مش النص الكامل بس.
 *   node ai-agent/prompt-budget.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');
let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function blockOf(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) return '';
  let depth = 0;
  for (let i = page.indexOf('{', at); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(at, i + 1); }
  }
  return '';
}

const parts = [
  'var NV_ASK_SLOW=1200;',
  blockOf('nvModelText'),
  blockOf('nvAskNote'),
  blockOf('nvLocalShortLead'),
  blockOf('nvLocalShortTools'),
  blockOf('nvLocalShortSys'),
  blockOf('nvLocalSys'),
];
check(parts.every((p) => p && p.length > 0), 'كل الدوال المطلوبة موجودة');
const box = { HIST: [], window: {} };
vm.createContext(box);
vm.runInContext(parts.join('\n') + '\nthis.f=nvLocalShortSys;this.g=nvLocalSys;', box);

/* المقارنة بعد تسوية المسافات: البرومبت بيلزق السطور في مسافة واحدة، فنسخة مقطوعة من سؤال فيه
   سطر جديد مش هتتلاقى ببحث حرفي، وهتعدّي غلط — وده نفس شكل العيب اللي التست القديم فوّته. */
const norm = (t) => String(t == null ? '' : t).replace(/\s+/g, ' ').trim();
function longestSharedRun(q, sys) {
  const a = norm(q), b = norm(sys);
  const has = (n) => {
    for (let i = 0; i + n <= a.length; i++) { if (b.indexOf(a.substr(i, n)) >= 0) return true; }
    return false;
  };
  let lo = 0, hi = Math.min(a.length, b.length);
  while (lo < hi) {
    const mid = Math.ceil((lo + hi) / 2);
    if (has(mid)) lo = mid; else hi = mid - 1;
  }
  return lo;
}
const sysFor = (q, names) => {
  box.HIST = [{ role: 'user', text: q, ts: 1 }];
  return String(box.f(q, names || []));
};
/* ٤٠ حرف متصل مش نسخة من سؤال: كلمة زي «نوفا» أو «فتحي» موجودة في الشخصية أصلًا، ومش تكرار. */
const RUN = 40;
function noQuestionCopy(label, q, names) {
  const sys = sysFor(q, names);
  const run = longestSharedRun(q, sys);
  check(run < RUN, label + ': مفيش ' + RUN + ' حرف متصلين من السؤال في الـsystem (أطول مقطع مشترك ' + run + ')');
  check(sys.indexOf('فتحي:') < 0, label + ': مفيش دور «فتحي:» في الـsystem');
  check(sys.indexOf('آخر الكلام') < 0, label + ': مفيش بلوك «آخر الكلام» في الـsystem');
  return sys;
}

/* الحالات الحقيقية اللي السؤال بيمشي فيها: طويل، طويل جدًا، قصير، فيه سطر جديد، وفيه كلمة
   موجودة في الـsystem أصلًا (نوفا) — الحالة الأخيرة دي كانت بتخلي البحث القديم يعدّي أو يفشل
   بشكل عشوائي حسب النص. */
const LONG_Q = 'فتحي بيسأل: عايز أعرف إيه الفرق بين الموديل المحلي والموديل السحابي في نوفا، '
  + 'وإمتى المحلي بيبقى أحسن وإمتى السحابي بيبقى أحسن، وإيه اللي بيحصل في الـprefill لما السؤال '
  + 'يبقى طويل، وليه أول كلمة بتتأخر كل ده، وإزاي أعرف من الشاشة إن المحرك شغال مش واقف، وإيه '
  + 'الحل لو الموبايل سخن؟ وكمان عايز أعرف الكتب بتتقرا إزاي، والذاكرة بتتخزن فين، والأدوات '
  + 'بتتنفذ إمتى، والصوت بيرد امتى، والتحميل بياخد قد إيه على النت الضعيف، والتحديث بينزل إزاي. '
  + 'وعايز كمان أعرف إيه اللي بيحصل لو النت قطع في نص الرد، وإيه اللي بيحصل لو الموديل مش محمّل. '
  + 'عايز جواب مختصر ومفيد على كل نقطة، ومش عايز كلام عام ولا مقدمة.';
const HUGE_Q = LONG_Q + ' وكمان زوّد: '
  + 'الكتب والذاكرة والأدوات والصوت والشاشة والتحميل والتحديث والرد المحلي والسحابي. '.repeat(26);
const SHORT_Q = 'إيه الأخبار؟';
const NEWLINE_Q = 'عندي سؤالين:\nالأول عن الموديل المحلي.\nالتاني عن الكتب: فيه كتاب عن السيرة؟';
const NOVA_Q = 'نوفا، قولي إيه أكتر حاجة ناقصة فيكي دلوقتي، وإزاي نصلحها من غير ما نكسر حاجة شغالة؟';

check(LONG_Q.length >= 500, 'سؤال الحالة الطويلة ٥٠٠ حرف أو أكتر (' + LONG_Q.length + ')');
check(HUGE_Q.length >= 2500, 'سؤال الحالة الطويلة جدًا ٢٥٠٠ حرف أو أكتر (' + HUGE_Q.length + ')');

const sysLong = noQuestionCopy('سؤال ٥٠٠+ حرف', LONG_Q);
const sysHuge = noQuestionCopy('سؤال ٢٥٠٠+ حرف', HUGE_Q);
const sysShort = noQuestionCopy('سؤال قصير', SHORT_Q);
const sysNewline = noQuestionCopy('سؤال فيه سطر جديد', NEWLINE_Q);
noQuestionCopy('سؤال فيه كلمة من الـsystem («نوفا»)', NOVA_Q);

/* الحالة اللي كانت بتعدّي غلط: السؤال الطويل. قبل الإصلاح كان أول ٢٠٠ حرف منه في الـsystem
   (نفس النسخة اللي بتقطعها nvModelText)، والتست القديم ماكانش بيشوفها لأنها مش السؤال الكامل. */
check(!norm(sysHuge).includes(norm(HUGE_Q).slice(0, 200).trim()),
  'نسخة الـ٢٠٠ حرف القديمة من السؤال مش في الـsystem (المقطع المشترك كله ' + longestSharedRun(HUGE_Q, sysHuge) + ' حرف)');

/* البرومبت مابيعتمدش على السؤال خالص: نفس البرومبت لكل الأسئلة. لو رجع أي نسخة من السؤال،
   الأطوال دي هتختلف. */
check(sysLong === sysHuge && sysLong === sysShort && sysLong === sysNewline,
  'الـsystem واحد لكل الأسئلة (مابيتغيرش بحجم السؤال ولا بمحتواه)');
check(sysHuge.length < 600, 'البرومبت المختصر صغير: ' + sysHuge.length + ' حرف');

const total = sysHuge.length + HUGE_Q.length;
console.log('   system = ' + sysHuge.length + ' حرف · السؤال لوحده = ' + HUGE_Q.length + ' · المدخل كله = ' + total + ' حرف');
check(total <= 3500, 'المدخل لسؤال ٢٥٠٠ حرف ما بيعديش ٣٥٠٠ حرف (السؤال مش محسوب مرتين)');
check(total === HUGE_Q.length + sysHuge.length && total < HUGE_Q.length + 600,
  'المدخل = السؤال مرة واحدة + برومبت ثابت: ' + HUGE_Q.length + ' + ' + sysHuge.length);

/* ١ يناير (توافق OTA): الحزمة المنشورة v161 لسه بتنادي nvLocalSys(base,names). لازم تفضل موجودة،
   وتاخد نفس البرومبت المختصر — من غير تاريخ ومن غير نسخة من السؤال. */
check(typeof box.g === 'function', 'nvLocalSys موجودة (الحزم القديمة بتناديها)');
const sysViaLong = (q) => {
  box.HIST = [{ role: 'user', text: q, ts: 1 }, { role: 'model', text: 'الموبايل أخد وقت أطول من اللي أنا مستنيه. اسألني تاني.', ts: 2 }];
  return String(box.g('شخصية قديمة', []));
};
const longSysHuge = sysViaLong(HUGE_Q), longSysShort = sysViaLong(SHORT_Q);
check(longSysHuge === longSysShort, 'nvLocalSys: نفس البرومبت لكل الأسئلة');
check(longSysHuge === sysHuge, 'nvLocalSys: نفس برومبت nvLocalShortSys بالحرف');
check(longestSharedRun(HUGE_Q, longSysHuge) < RUN,
  'nvLocalSys: مفيش ' + RUN + ' حرف متصلين من السؤال (أطول مقطع ' + longestSharedRun(HUGE_Q, longSysHuge) + ')');
check(longSysHuge.indexOf('آخر الكلام') < 0 && longSysHuge.indexOf('فتحي:') < 0,
  'nvLocalSys: مفيش «آخر الكلام» ولا دور «فتحي:»');
check(!norm(longSysHuge).includes('فوقفت أستنى'), 'nvLocalSys: نص واجهة من HIST ماوصلش للـsystem');
check(!/HIST\s*\[/.test(blockOf('nvLocalSys')), 'nvLocalSys مابيقراش HIST خالص');

/* السؤال لازم يفضل يوصل للمحرك كامل في رسالة الـuser: الشيل من الـsystem مش قص. */
check(page.includes("offlineJob('ask',_lsys,text,localBudget())"), 'السؤال الكامل (text) هو رسالة الـuser للمحرك');
check(!/HIST\s*\[/.test(blockOf('nvLocalShortSys')), 'البرومبت المختصر مابيقراش HIST خالص');
check(page.includes("nvLocalShortSys(text,null)") && page.includes("nvLocalShortSys(text,_nvLr.names)"),
  'المسار المحلي بيبني البرومبت المختصر في الحالتين');

/* ١ يناير: مفيش قص على النص اللي بيتبعت للمحرك — `inp.value.trim()` بتروح لـjobStart زي ما هي،
   واللي بيتقص عند ٢٥٠٠ هو نسخة التاريخ جوه برومبت المسار الطويل بس. فالرد ما يقولش «جاوبت على
   أوله» ولا «قسمه على سؤالين»؛ دي كانت ادّعاء بقص مش بيحصل. */
check(!page.includes('جاوبت على أوله'), 'الصفحة ما بتقولش «جاوبت على أوله» (مفيش قص)');
check(!page.includes('قسمه على سؤالين'), 'الصفحة ما بتقولش «قسمه على سؤالين» (مفيش قص)');
{
  const box2 = { window: {} };
  vm.createContext(box2);
  vm.runInContext(parts.slice(0, 3).join('\n') + '\nthis.nvAskNote=nvAskNote;', box2);
  check(box2.nvAskNote(3000) === 'slow', 'سؤال فوق السقف حالته «slow» — تحذير وقت، مش ادّعاء قص');
  check(box2.nvAskNote(100) === '', 'سؤال قصير من غير أي تحذير');
}

console.log(failed === 0 ? '\nتمام: كله عدّى' : '\nفشل: ' + failed);
process.exit(failed === 0 ? 0 : 1);
