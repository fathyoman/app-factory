/* رد واحد لكل سؤال، و429 بيتعامل معاه مرة واحدة برسالة واضحة.
 *
 * من سكرين شوت فتحي (229638334): نفس الرد مرتين حرفيًا، و«يحاول تاني بعد ٢ ثانية» متكررة.
 *
 *   node ai-agent/reply-once.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failures++; console.log('FAIL: ' + m); } };

/* ---- ١) الانتظار متزايد وبحد أقصى ---- */
const waitSrc = page.match(/var NV_429_WAITS=\[[^\]]*\];\nfunction nv429Wait\(tries\)\{[^\n]*\n/);
check(!!waitSrc, 'دالة الانتظار موجودة');
const box = { console, Number };
vm.createContext(box);
vm.runInContext(waitSrc[0], box);
const waits = [0, 1, 2, 3].map((t) => vm.runInContext('nv429Wait(' + t + ')', box));
check(waits[0] < waits[1] && waits[1] < waits[2], 'الانتظار متزايد: ' + waits.slice(0, 3).join(' → '));
check(waits[3] === 0, 'وبعد ٣ محاولات بيقف');
check(waits[0] !== waits[1], 'مش ثانيتين ثابتة');

/* ---- ٢) رسالة واحدة للمستخدم ---- */
check(!/بحاول تاني بعد '\+Math\.round\(w429\/1000\)\+' ثانية/.test(page), 'مفيش سطر «بحاول تاني بعد X ثانية» متكرر');
check(/المزوّد مشغول دلوقتي/.test(page), 'فيه سطر واحد بيقول إنه بيحاول');
check(/if\(!tries429\)/.test(page), 'والسطر بيظهر في أول محاولة بس');

/* ---- ٣) حارس التكرار ---- */
const at = page.indexOf('function addMsg(cls,text,opts){');
const body = page.slice(at, at + 1200);
check(/__nvLastBot/.test(body), 'حارس التكرار جوه addMsg');
check(/<5000/.test(body), 'وبنافذة ٥ ثواني');
check(/return;/.test(body), 'وبيمنع الإضافة التانية');

/* ---- ٤) الحارس بيشتغل فعلًا (منطق الشرط نفسه، منسوخ من الشرط اللي في الصفحة) ---- */
const guardSrc = page.match(/var _t=String\(text==null\?''\:text\)[^\n]*\n\s*var _now=Date\.now\(\);[^\n]*\n\s*if\(_t&&window\.__nvLastBot[^\n]*\n\s*window\.__nvLastBot=\{t:_t,at:_now\};/);
check(!!guardSrc, 'شرط الحارس مقروء من الصفحة');
const box3 = { console, Date, String, window: {} };
vm.createContext(box3);
vm.runInContext('var added=[];function push(text){' + guardSrc[0] + ' added.push(text); }', box3);
vm.runInContext('push("تقصد أكمل مهمة كاملة؟")', box3);
vm.runInContext('push("تقصد أكمل مهمة كاملة؟")', box3);
check(vm.runInContext('added.length', box3) === 1, 'نفس الرد مرتين ورا بعض بيتضاف مرة واحدة');
vm.runInContext('push("رد تاني مختلف")', box3);
check(vm.runInContext('added.length', box3) === 2, 'ورد مختلف بيتضاف عادي');

console.log(failures ? 'FAILURES: ' + failures : 'كل التستات نجحت');
process.exit(failures ? 1 : 0);
