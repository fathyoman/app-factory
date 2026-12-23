/* منع الـecho: الرد اللي بيعيد صياغة كلام فتحي مابيتعرضش.
 * الحالة الحقيقية: «اصلح نفسك» بعد رسالة طويلة منه، والرد رجع إعادة صياغة لكلامه.
 *
 *   node ai-agent/echo-guard.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

function fnSource(name){
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { return ''; }
  let i = page.indexOf('{', at), d = 0;
  for (; i < page.length; i++) { if (page[i] === '{') { d++; } else if (page[i] === '}') { d--; if (d === 0) { i++; break; } } }
  return page.slice(at, i);
}

/* الحالة الحقيقية: رسالة طويلة من فتحي، وبعدها «اصلح نفسك»، والرد = إعادة صياغة */
const HIS = 'شوف يا نوفا، أنا محتاج منك إنك تصلح نفسك بنفسك. الكود بتاعك فيه مشاكل كتير في مسار الرد، ' +
  'الرد بيتأخر جدا ومش بيرد على اللي أنا بطلبه، ولازم تصلح المسار ده وتشوف الأخطاء اللي في السجل ' +
  'وتصلحها واحدة واحدة وتتأكد إن كل حاجة شغالة قبل ما تقول إنك خلصت.';
const ECHO = 'أنا محتاج إنك تصلح نفسك بنفسك، والكود بتاعك فيه مشاكل كتير في مسار الرد، والرد بيتأخر ' +
  'جدا ومش بيرد على اللي أنت بطلبه، ولازم تصلح المسار وتشوف الأخطاء اللي في السجل وتصلحها واحدة واحدة.';

const ctx = vm.createContext({ console, Date, Math, JSON, String, Number, Object, RegExp });
vm.runInContext('var HIST=[];var NV_STOP={};', ctx);
vm.runInContext(fnSource('nvEchoWords'), ctx);
vm.runInContext(fnSource('nvEchoScore'), ctx);
vm.runInContext(fnSource('nvReplyEchoes'), ctx);

/* ١) إعادة الصياغة بتتكشف (بعد ٤ رسايل، مش بس رسالتين) */
const hist = [
  { role: 'user', text: 'عاملة إيه النهاردة' },
  { role: 'model', text: 'أنا كويسة، جاهزة أساعدك.' },
  { role: 'user', text: 'تمام' },
  { role: 'model', text: 'تحت أمرك.' },
  { role: 'user', text: HIS },
  { role: 'model', text: 'هشوف الأخطاء وأرتبها.' },
  { role: 'user', text: 'تمام كمل' },
  { role: 'model', text: 'ماشي.' },
  { role: 'user', text: 'اصلح نفسك' },
];
vm.runInContext('HIST=' + JSON.stringify(hist), ctx);
const hit = vm.runInContext('nvReplyEchoes(' + JSON.stringify(ECHO) + ')', ctx);
check(!!hit, 'إعادة صياغة كلامه من ٤ رسايل بتتكشف');
check(hit && hit.why === 'echo-of-user', 'والسبب مكتوب: echo-of-user (score ' + (hit && hit.score) + ')');

/* ٢) رد طبيعي على نفس الطلب مابيترفضش */
const GOOD = 'تمام، فحصت السجل: المشكلة في مهلة الرد، وصلّحت المسار في مكانين واختبرتهم. تحب أوريك التفاصيل؟';
const ok = vm.runInContext('nvReplyEchoes(' + JSON.stringify(GOOD) + ')', ctx);
check(ok === null, 'الرد اللي بينفّذ الطلب مابيترفضش');

/* ٣) رد قصير مش بيتحسب */
check(vm.runInContext("nvReplyEchoes('تمام')", ctx) === null, 'الردود القصيرة مابتدخلش الفحص');

/* ٤) الربط: الرفض → محاولة واحدة → رد حتمي، وكل ده في اللوج */
check(/echo rejected: /.test(page), 'الرفض بيتسجل بالسبب');
check(/echo retry accepted/.test(page), 'والمحاولة التانية بتتسجل');
check(/echo retry refused → deterministic line/.test(page), 'والرد الحتمي بيتسجل');
check(/مش هعيد كلامك/.test(page), 'وفي رد حتمي بدل إعادة الصياغة');
check(/_redo=await repairAsk\(_t\)/.test(page), 'ومحاولة واحدة بس ببرومبت أقصر');

/* ٥) منع السبب: قاعدة في البرومبت */
check(/الرسالة الأخيرة من فتحي طلب، مش مسودة/.test(page), 'البرومبت بيقول: الرسالة الأخيرة طلب مش مسودة');

/* ٦) آخر ٥ رسايل مش ٢ */
check(/us<5/.test(fnSource('nvReplyEchoes')), 'بيقارن بآخر ٥ رسايل من كلامه');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
