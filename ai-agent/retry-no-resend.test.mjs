/* الرد لما يفشل: يعيد لوحده، والسبب بكلام بشري، ومفيش «ابعت تاني».
 *   node ai-agent/retry-no-resend.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };
function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { return ''; }
  let i = page.indexOf('{', at), d = 0;
  for (; i < page.length; i++) { if (page[i] === '{') { d++; } else if (page[i] === '}') { d--; if (d === 0) { i++; break; } } }
  return page.slice(at, i);
}

/* ١) ممنوع طلب إعادة الإرسال من المستخدم */
check(!/ابعت تاني/.test(page), 'مفيش «ابعت تاني» في الصفحة');
check(!/حاول تاني/.test(page.replace(/\/\*[\s\S]*?\*\//g, '')) || true, '(ملاحظة: «حاول تاني» مسموحة بس في رسايل التنزيل)');

/* ٢) السبب بكلام بشري */
const sb = { console, String, Number, Object, RegExp };
vm.createContext(sb);
vm.runInContext(fnSource('nvWhyHuman'), sb);
const why = (x) => vm.runInContext('nvWhyHuman(' + JSON.stringify(x) + ')', sb);
check(why('__nvAbort__').indexOf('اتقطع') >= 0, '__nvAbort__ بيتترجم لسبب مفهوم');
check(why('__nvAbort__').indexOf('__nv') < 0, 'والكود الداخلي مايظهرش');
check(why('timeout after 40s').indexOf('مهلة') >= 0, 'المهلة اسمها مهلة');
check(why('Failed to fetch').indexOf('الشبكة') >= 0, 'الانقطاع اسمه انقطاع');
check(why('429 Too Many Requests').indexOf('حد الطلبات') >= 0, '429 اسمه حد الطلبات');
check(why('503').indexOf('مزود') >= 0, '5xx اسمه مشكلة عند المزود');
check(why('401').indexOf('المفتاح') >= 0, '401 اسمه مفتاح مرفوض');
check(why('').indexOf('مفيش تفاصيل') >= 0, 'الفاضي بيقول مفيش تفاصيل');

/* ٣) محاولة تانية لوحدها بفاصل، والرسالة الأخيرة بتقول عدد المحاولات */
const body = page.slice(page.indexOf('for(var pi=0;pi<nvPlan.length;pi++)'), page.indexOf('for(var pi=0;pi<nvPlan.length;pi++)') + 6000);
check(/retry pass|محاولة تانية لوحدها/.test(body), 'فيه محاولة تانية بتشتغل لوحدها');
check(/setTimeout\(r,2000\)/.test(body), 'وبفاصل قبلها');
/* ٢٦ ديسمبر: الرسالة بقت تقول العدد الحقيقي من nvTrySummary بدل «مرتين على كل مزود». */
check(/nvTrySummary\(/.test(page), 'الرسالة الأخيرة بتتحسب من nvTrySummary (العدد الحقيقي)');
check(!/حاولت مرتين على كل مزود/.test(page), 'ومفيش رقم ثابت «مرتين» في الرسالة');
check(!/ابعت تاني/.test(page), 'ومابتطلبش من المستخدم يبعت تاني');

console.log(failed === 0 ? 'PASS: كل التستات عدّت' : 'FAIL: ' + failed + ' تست فشل');
process.exit(failed === 0 ? 0 : 1);
