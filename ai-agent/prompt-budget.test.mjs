/* ٣١ ديسمبر: السؤال الحالي كان بيتبعت مرتين في المدخل (system + text) بعد تعديل «السؤال الطويل»،
 * وكمان الصفحة كانت بتقول «جاوبت على أوله» لسؤال قصير بسبب تلوّث العلم. التست بيقيس الاتنين.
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
  page.slice(page.indexOf('var NV_ASK_CHARS='), page.indexOf('function nvStripThink(')),
  blockOf('nvLocalShortLead'),
  blockOf('nvLocalShortTools'),
  blockOf('nvIsUiText'),
  blockOf('nvLocalShortSys'),
];
check(parts.every((p) => p && p.length > 0), 'كل الدوال المطلوبة موجودة');
const box = { HIST: [], window: {} };
vm.createContext(box);
vm.runInContext(parts.join('\n') + '\nthis.f=nvLocalShortSys;', box);

const Q = 'س'.repeat(2500);
box.HIST = [{ role: 'user', text: Q }];
const system = String(box.f(Q, []));
const total = system.length + Q.length;
const twice = (system.split(Q).length - 1) + 1;
console.log('   system = ' + system.length + ' حرف · السؤال لوحده = ' + Q.length +
  ' · المدخل كله = ' + total + ' حرف · السؤال ظاهر ' + twice + ' مرة');
check(total <= 3500, 'المدخل لسؤال ٢٥٠٠ حرف ما بيعديش ٣٥٠٠ حرف (السؤال مش محسوب مرتين)');
check(twice <= 1, 'السؤال مش مكرر في المدخل (system + user)');

/* السؤال القصير ما اتغيرش */
const Q2 = 'س'.repeat(200);
box.HIST = [{ role: 'user', text: Q2 }];
check(String(box.f(Q2, [])).length + Q2.length === 710, 'سؤال ٢٠٠ حرف مدخله لسه ٧١٠ حرف');

/* ١ يناير: مفيش قص على النص اللي بيتبعت للمحرك — `inp.value.trim()` بتروح لـjobStart زي ما هي،
   واللي بيتقص عند ٢٥٠٠ هو نسخة التاريخ جوه البرومبت بس. فالرد ما يقولش «جاوبت على أوله» ولا
   «قسمه على سؤالين»؛ دي كانت ادّعاء بقص مش بيحصل. */
check(!page.includes('جاوبت على أوله'), 'الصفحة ما بتقولش «جاوبت على أوله» (مفيش قص)');
check(!page.includes('قسمه على سؤالين'), 'الصفحة ما بتقولش «قسمه على سؤالين» (مفيش قص)');
{
  const box2 = { window: {} };
  vm.createContext(box2);
  vm.runInContext(parts[0] + '\nthis.nvAskNote=nvAskNote;', box2);
  check(box2.nvAskNote(3000) === 'slow', 'سؤال فوق السقف حالته «slow» — تحذير وقت، مش ادّعاء قص');
  check(box2.nvAskNote(100) === '', 'سؤال قصير من غير أي تحذير');
}

console.log(failed === 0 ? '\nتمام: كله عدّى' : '\nفشل: ' + failed);
process.exit(failed === 0 ? 0 : 1);
