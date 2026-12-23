/* شكل الرد: تنفيذ مش سؤال، رقمين من مصدر واحد، مفيش %undefined، ومفيش اسم أداة بيتسرّب.
 *
 * من سكرين شوتس فتحي على 1323: «تحب أفتحلك تطبيق الإعدادات؟» بدل ما تفتحه، «٣٩ قدرة» وبعدها
 * «قائمة الـ٧٩ أداة» كأنهم بدائل، «يضبط الصوت %undefined»، و«.phone_task» في أول رسالة.
 *
 *   node ai-agent/answer-shape.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failures++; console.log('FAIL: ' + m); } };

function sliceFn(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { throw new Error('no function ' + name); }
  let i = page.indexOf('{', at);
  let depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

/* ---- ١) معاينة مستوى الصوت: النسبة متطبّعة، ومفيش undefined ---- */
const volSrc = page.match(/set_volume:function\(a\)\{[^\n]*\},/);
check(!!volSrc, 'معاينة set_volume موجودة');
const volBox = {};
vm.createContext(volBox);
vm.runInContext('var preview=' + volSrc[0].replace(/^set_volume:function/, 'function').replace(/,$/, '') + ';', volBox);
const pv = (arg) => vm.runInContext('preview(' + JSON.stringify(arg) + ')', volBox);
check(/50%/.test(pv({ percent: 50 })), 'النسبة تظهر: 50%');
check(!/undefined/.test(pv({})), 'من غير نسبة مفيش %undefined');
check(!/undefined/.test(pv({ percent: 'abc' })), 'ونسبة مش رقم مفيش %undefined');
check(/100%/.test(pv({ percent: 250 })), 'والنسبة بتتحدد بـ100');

/* ---- ٢) اسم الأداة بيتشال من أول الرد ---- */
const names = ['open_app', 'phone_task', 'take_photo', 'screenshot'];
const stripCode = ['var NV_CAP_IDS=' + JSON.stringify(['open_app', 'screenshot']) + ';',
  'var TOOLS=[{function_declarations:[{name:"phone_task"},{name:"take_photo"}]}];',
  sliceFn('nvKnownNames'), sliceFn('nvStripToolPrefix')].join('\n');
const box2 = { console };
vm.createContext(box2);
vm.runInContext(stripCode, box2);
const strip = (t) => vm.runInContext('nvStripToolPrefix(' + JSON.stringify(t) + ')', box2);
check(strip('.phone_task ابدأ من الشاشة') === 'ابدأ من الشاشة', '«.phone_task ابدأ…» بيبقى «ابدأ…»');
check(strip('phone_task: ابدأ') === 'ابدأ', '«phone_task: ابدأ» بيبقى «ابدأ»');
check(strip('تمام، فتحت الإعدادات') === 'تمام، فتحت الإعدادات', 'الكلام العادي مابيتلمسش');
check(strip('سجلت ٣ مهام') === 'سجلت ٣ مهام', 'ومابيتشالش كلمة عادية قصيرة');
names.forEach((n) => check(strip('.' + n + ' حاجة').startsWith('حاجة'), 'بادئة ' + n + ' بتتشال'));

/* ---- ٣) القواعد في البرومبت نفسه ---- */
const lead = sliceFn('personaLead');
check(/قاعدة التنفيذ/.test(lead), 'قاعدة: نفّذ بدل ما تسأل موجودة في البرومبت');
check(/ماتسألش «تحب أفتحلك/.test(lead), 'وبتمنع السؤال اللي فتحي شافه بالحرف');
check(/السؤال بس قبل حاجة مش بترجع أو فيها فلوس/.test(lead), 'وبتحدد إمتى تسأل');
check(/الأرقام من مصدرها/.test(lead), 'والأرقام بتتقال من مصدر واحد');
check(/سجل القدرات فيه/.test(lead) && /قايمة الأدوات فيها/.test(lead), 'والرقمين متسمّيين ومتفرّقين');
check(/ماتكتبش اسم أداة أو قدرة في ردك/.test(lead), 'وممنوع اسم أداة يتسرّب في الرد');

console.log(failures ? 'FAILURES: ' + failures : 'كل التستات نجحت');
process.exit(failures ? 1 : 0);
