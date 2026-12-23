/* بوابة الفحص قبل التطبيق: حزمة مكسورة لازم تترفض وما تتطبقش.
 * الدليل المطلوب: حزمة معمولة عمدًا بخطأ صياغة + حزمة ناقصة دالة أساسية.
 *
 *   node ai-agent/ota-gate.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

/* الدوال الحقيقية من الصفحة، مشغّلة فعليًا */
const start = page.indexOf('var NV_REQUIRED_SYMBOLS=[');
const end = page.lastIndexOf('async function nvOtaDownload(info){');
const src = page.slice(start, end);
const ctx = vm.createContext({ console, JSON, String, RegExp, Function });
vm.runInContext(src, ctx);
const nvBundleCheck = ctx.nvBundleCheck;

/* ١) الحزمة الشغالة نفسها لازم تعدّي */
const good = nvBundleCheck(page, page);
check(good.ok === true, 'الحزمة الشغالة بتعدّي الفحص' + (good.ok ? '' : ' — ' + good.why.join(' | ')));

/* ٢) حزمة بخطأ صياغة في سكربت التطبيق */
const brokenSyntax = page.replace('async function send(source){', 'async function send(source){ var __x = ;');
const r2 = nvBundleCheck(brokenSyntax, page);
check(r2.ok === false, 'حزمة بخطأ صياغة بتترفض');
check(r2.why.some(w => w.includes('خطأ صياغة')), 'والسبب بيقول خطأ صياغة');

/* ٣) حزمة ناقصة دالة أساسية */
const missingFn = page.split('async function send(source){').join('async function sendX(source){');
const r3 = nvBundleCheck(missingFn, page);
check(r3.ok === false, 'حزمة ناقصة send بتترفض');
check(r3.why.some(w => w.includes('ناقص')), 'والسبب بيقول إيه الناقص');

/* ٤) انحدار: دالة موجودة في الشغالة ومش موجودة في الجديدة */
const regressed = page.split('function capStatus(){').join('function capStatusX(){');
const r4 = nvBundleCheck(regressed, page);
check(r4.ok === false, 'انحدار (دالة اتشالت) بيترفض');
check(r4.why.some(w => w.includes('انحدار')), 'والسبب بيقول انحدار');

/* ٥) ملف فاضي أو صغير */
check(nvBundleCheck('<html></html>', page).ok === false, 'ملف صغير بيترفض');

/* ٦) البوابة بتمنع التطبيق فعلًا: النداء قبل التخزين */
const gateAt = page.indexOf('var _gate=nvBundleCheck(html,_curHtml);');
const putAt = page.indexOf('nvIdbPut(html,async function(ok){');
check(gateAt > 0 && putAt > gateAt, 'الفحص بيتنفذ قبل تخزين الحزمة');
check(/if\(!_gate\.ok\)\{[\s\S]{0,1600}?return;/.test(page.slice(gateAt, gateAt + 2000)), 'ولو فشل بيرجع قبل أي تخزين أو تطبيق');
check(/الحزمة دي هتبوظ التطبيق: /.test(page), 'وفتحي بيشوف رسالة عربية بالسبب');
check(/nvRejectChoice\('الحزمة مرفوضة'/.test(page), 'ومعاها شاشة رفض بتلات أزرار');
check(/ثبّت على كل حال/.test(page), 'والزرار التالت «ثبّت على كل حال» موجود');
check(!/confirmCard\('تحديث جاهز'/.test(page), 'لسه فيه دوسة مطلوبة بعد فحص ناجح');

/* ٧) النتيجة تتكتب في سجل التشخيص */
check(/nvLog\('ota','gate v'/.test(page), 'النتيجة والسبب بيتسجلوا في التشخيص');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
