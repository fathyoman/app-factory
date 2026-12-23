/* نوفا تعرف إنها بتفحص الحزمة قبل تطبيقها — من الكود الحي، مش من ملف.
 * فتحي: «عرّفها علشان هي مش عارفة».
 *
 *   node ai-agent/gate-awareness.test.mjs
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
const ctx = vm.createContext({ console, Date, Math, JSON, String, Number, Object, RegExp });
for (const f of ['nvBundleCheck', 'nvScriptBlocks', 'nvPageCaps', 'nvBundleGateLine', 'nvGateAsk', 'nvGateReply']) {
  vm.runInContext(fnSource(f), ctx);
}
vm.runInContext('var NV_REQUIRED_SYMBOLS=[];', ctx);

/* ١) القدرة موجودة في الوعي الذاتي */
const caps = vm.runInContext('nvPageCaps()', ctx);
check(caps.length === 1 && caps[0].id === 'bundle_gate', 'قدرة فحص الحزمة مسجلة');
check(/قبل تطبيقها/.test(caps[0].title), 'وباسمها الصريح');
check(/بلوك سكربت/.test(caps[0].detail) && /الدوال الأساسية/.test(caps[0].detail) &&
      /الانحدار/.test(caps[0].detail) && /البصمة والحجم/.test(caps[0].detail) &&
      /تطبيق أو حذف/.test(caps[0].detail), 'وبتشرح إيه اللي بتفحصه');

/* ٢) السؤال بيرجّع رد فعلي */
check(vm.runInContext("nvGateAsk('بتفحصي الحزمة قبل التطبيق؟')", ctx) === true, 'السؤال بيتعرّف عليه');
check(vm.runInContext("nvGateAsk('عاملة إيه النهاردة')", ctx) === false, 'والكلام العادي مش سؤال فحص');
const reply = vm.runInContext('nvGateReply()', ctx);
check(/بتتفحص قبل ما تتطبق/.test(reply), 'الرد بيقول إنها بتفحص قبل التطبيق');
check(/بلوك سكربت/.test(reply) && /الانحدار/.test(reply), 'وبيشرح اللي بتفحصه');
check(/طبّق/.test(reply) && /احذف/.test(reply), 'وبيقول إن القرار بإيد فتحي');

/* ٣) السطر داخل سطر القدرات اللي بيروح للبرومبت */
check(/nvBundleGateLine\(\)/.test(fnSource('capRegistryLine')), 'سطر القدرات بيستدعي قدرات الصفحة');
check(/nvGateAsk\(_t\)/.test(page), 'والمسار الحتمي مربوط في send');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
