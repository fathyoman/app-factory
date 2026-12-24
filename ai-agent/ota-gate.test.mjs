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

/* ٨) حزمة أقدم من الصفحة الشغالة: مش «مكسورة» — stale وبتتجاهل بهدوء */
{
  const newerPage = page.replace('function nvAutoOta(', 'function nvAutoOta(');
  // الشغالة فيها دالة جديدة مش في الحزمة القديمة
  const withExtra = newerPage.replace('async function nvOtaDownload(info){',
    'function nvBrandNewThing(){return 1;}\nasync function nvOtaDownload(info){');
  const oldBundle = page; /* الحزمة القديمة: مفيهاش nvBrandNewThing */
  const r = nvBundleCheck(oldBundle, withExtra);
  check(r.ok === false, 'الانحدار لازم يتلاحظ');
  check(r.stale === true, 'الحزمة الأقدم لازم تتعلّم stale مش مكسورة: ' + JSON.stringify(r.why));
  /* لو فيه مشكلة تانية غير الانحدار: مش stale */
  /* كسر حقيقي + انحدار: لازم يترفض، ومش يتعلّم stale */
  const broken = oldBundle.replace('function nvOtaDownload(info)', 'function nvOtaDownloa_d(info)');
  const r2 = nvBundleCheck(broken, withExtra);
  check(r2.ok === false, 'الحزمة المكسورة لازم تترفض');
  check(r2.stale !== true, 'حزمة فيها كسر حقيقي (رمز أساسي ناقص) اتعلّمت stale: ' + JSON.stringify(r2.why));
  /* والمسار الذاتي بيتجاهلها من غير شاشة */
  check(/if\(_gate&&_gate\.stale\)/.test(page), 'مسار التنزيل مش بيتعامل مع stale');
  const i = page.indexOf('if(_gate&&_gate.stale)');
  const seg = page.slice(i, i + 400);
  check(/return;/.test(seg), 'الـstale لازم يرجع من غير ما يطلع شاشة');
  check(!/nvRejectChoice|confirmCard/.test(seg), 'الـstale بيفتح شاشة أزرار');
}

/* عطل حصل فعلًا (٢٤ ديسمبر): حزمة v65 اترفضت على جهاز فيه 1325 لأن إعادة تصميم نية التطبيقات
   شالت الدالة nvAppsAsk من الصفحة، والبوابة بتقارن بالصفحة الشغالة. الدالة رجعت غلاف،
   والتست ده بيمنع رجوعها تختفي تاني. */
{
  check(/function nvAppsAsk\s*\(/.test(page), 'nvAppsAsk لازم تفضل موجودة: بوابة التحديث بترفض حزمة بتشيلها');
  check(/function nvAppsAsk\(txt\)\{ return nvAppsIntent\(txt\)==='list'; \}/.test(page), 'nvAppsAsk لازم تفضل غلاف على nvAppsIntent مش نسخة تانية من المنطق');
}

/* عطل تاني (٢٤ ديسمبر): الإصدار كان بيظهر «1325.50» (رقم الصفحة + seq). المطلوب «نسخة 65». */
{
  check(/function nvVerLabel\(info\)/.test(page), 'لازم يكون فيه nvVerLabel للإصدار');
  check(/لقيت نسخة جديدة '\+nvVerLabel\(info\)/.test(page), 'رسالة «لقيت نسخة جديدة» لازم تستخدم nvVerLabel مش fmtVer(VC,seq)');
  check(!/fmtVer\(VC,info\.seq/.test(page), 'مفيش مكان لسه بيطبع base.seq كإصدار');
}

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
