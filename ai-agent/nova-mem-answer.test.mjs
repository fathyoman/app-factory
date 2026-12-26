/* إجابة من الذاكرة المحلية من غير موديل (الطبقة ١+٢).
 * اللي بيتأكد منه: السؤال القديم بيتجاوب من نص محفوظ زي ما هو، والمطابقة الضعيفة بتقول «مالقيتش»
 * من غير أي نداء لموديل، والكلام العادي بيمشي على الموديل زي الأول.
 * اللي مابيتأكدش منه هنا: إن فهرس FTS5 على الموبايل بيرجّع النتايج دي فعلاً — ده بيتأكد من
 * SqliteMemoryStoreTest على الجهاز/الـJVM، ومن التشخيص في التطبيق.
 * التشغيل: node ai-agent/nova-mem-answer.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (cond, m) => (cond ? ok(m) : bad(m));

function fn(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  const end = src.indexOf('\n}', start);
  return end < 0 ? null : src.slice(start, end + 2);
}

const names = ['nvDayOf', 'nvDayCap', 'nvMemNorm', 'nvMemTerms', 'nvMemIntent', 'nvMemPick', 'nvMemWhen', 'nvMemCompose', 'nvMemMiss', 'nvMemAnswer'];
const parts = names.map((n) => fn(page, n));
if (parts.some((p) => !p)) {
  bad('دوال مسار الذاكرة مش موجودة: ' + names.filter((n, i) => !parts[i]).join(', '));
  process.exit(1);
}
const stop = /var NV_MEM_STOP=\{[^}]*\};/.exec(page);
if (!stop) { bad('NV_MEM_STOP مش موجودة'); process.exit(1); }

const api = new Function(
  stop[0] + '\n' + parts.join('\n') + '\nreturn {norm:nvMemNorm,terms:nvMemTerms,intent:nvMemIntent,answer:nvMemAnswer};'
)();

/* ---- التطبيع ---- */
check(api.norm('إزَّاي حَالكـ') === 'ازاي حالك', 'التشكيل والتطويل بيتشالوا والألف بتتوحد: ' + api.norm('إزَّاي حَالكـ'));
check(api.norm('مصطفى') === 'مصطفي', 'الياء الأخيرة بتتوحد: ' + api.norm('مصطفى'));
/* «ة/ه» متعمّد إنها متتوحّدش: التصميم بيقول تتقاس الأول، فمابنغيّرش النص المحفوظ. */
check(api.norm('القاهرة!') === 'القاهرة', 'الترقيم بيتشال والتاء المربوطة بتفضل زي ما هي: ' + api.norm('القاهرة!'));

/* ---- نوع السؤال ---- */
['فاكر لما كلمتك عن العربية؟', 'قلتلي إيه عن الشغل؟', 'آخر مرة اتكلمنا عن الفلوس امتى؟',
 'إيه اللي قلتلي عليه قبل كده عن السفر؟', 'فكرني بالحاجة اللي قلتلي عليها امبارح']
  .forEach((q) => check(api.intent(q) === true, 'سؤال عن الماضي بيتعرف عليه: ' + q));
['ازاي أعمل شاي؟', 'اكتبلي كود بايثون', 'إيه أفضل مطعم في طنطا؟', 'عرفني على نفسك']
  .forEach((q) => check(api.intent(q) === false, 'كلام عادي مش بيتخطف: ' + q));

/* ---- إجابة من نص محفوظ ---- */
const now = Date.parse('2026-12-18T19:00:00Z');
const hits = [
  { r: 'user', t: 'أنا بحب العربية الزرقا ومحتاج أصلحها قبل الشتا', ts: now },
  { r: 'model', t: 'تمام، هنصلح العربية', ts: now + 1000 }
];
const searchOf = (h) => (q, n) => { searchOf.calls.push([q, n]); return h; };
searchOf.calls = [];

let r = api.answer('فاكر العربية اللي قلتلك عليها؟', searchOf(hits));
check(r && r.text, 'سؤال عن العربية اتجاوب من غير موديل');
check(r && r.text.includes('أنا بحب العربية الزرقا'), 'الجواب فيه النص الأصلي زي ما هو');
check(r && r.text.includes('2026-12-18'), 'الجواب فيه تاريخ الكلام: ' + (r && r.text.split('\n')[1]));
check(r && r.text.includes('منقول'), 'الجواب بيقول إنه منقول مش استنتاج');
check(r && r.miss === false && r.found >= 1, 'النتيجة معلّمة إنها لقيت حاجة');

/* ---- مفيش مطابقة كفاية → «مالقيتش» من غير موديل ---- */
searchOf.calls = [];
r = api.answer('فاكر العربية اللي قلتلك عليها؟', searchOf([{ r: 'user', t: 'الجو حلو النهاردة', ts: now }]));
check(r && r.miss === true, 'مطابقة ضعيفة بترجع «مالقيتش»');
check(r && r.text.includes('مالقيتش'), 'النص بيقول «مالقيتش» صريح');
/* ٢٦ ديسمبر: الجملة اللي كانت بتقول إن مفيش موديل اشتغل اتشالت — الموديل بيشتغل بعدها
   فعلًا، وكانت بتتحط في سياقه فيقراها كأنها معلومة. */
check(r && !r.text.includes('مفيش موديل'), 'النص مابقاش بيدّعي إن مفيش موديل اشتغل');
check(r && !r.text.includes('الجو حلو'), 'مفيش نص مالوش علاقة اتنسخ في الرد');

/* كلمة واحدة من سؤال فيه كلمتين مش كفاية */
r = api.answer('فاكر العربية الزرقا اللي قلتلك عليها؟', searchOf([{ r: 'user', t: 'العربية بتاعة عمي', ts: now }]));
check(r && r.miss === true, 'كلمة واحدة من كلمتين معنى مش مطابقة كفاية');

/* ---- مفيش جسر بحث: المسار بيسيب الموديل، مش بيدّعي إن الذاكرة فاضية ---- */
r = api.answer('فاكر العربية اللي قلتلك عليها؟', () => null);
check(r === null, 'لو مفيش جسر بحث السؤال بيروح للموديل');
r = api.answer('فاكر العربية اللي قلتلك عليها؟', () => undefined);
check(r === null, 'نفس الحاجة لو الجسر رجّع undefined');

/* ---- سؤال مش عن الماضي: مفيش أي تدخل ---- */
searchOf.calls = [];
r = api.answer('اكتبلي كود بايثون بيقرا ملف', searchOf(hits));
check(r === null, 'السؤال العادي مش بيتدخل فيه');
check(searchOf.calls.length === 0, 'ومفيش بحث اتحصل أصلاً');

/* ---- سؤال كله كلمات حشو: مفيش تدخل ---- */
r = api.answer('فاكر لما قلتلي؟', searchOf(hits));
check(r === null, 'سؤال كله حشو (فاكر لما قلتلي) بيسيب الموديل');

/* ---- الصفحة بتربط المسار في send() قبل الموديل ---- */
check(/typeof nvMemAnswer==='function'/.test(page), 'send() بتشوف مسار الذاكرة');
const sendIdx = page.indexOf('async function send(source)');
const hookIdx = page.indexOf('nvMemAnswer(_t,nvMemSearch)', sendIdx);
const providerIdx = page.indexOf('nvWithRecall', sendIdx);
check(hookIdx > sendIdx && hookIdx < providerIdx, 'المسار بيتجرب قبل أي نداء للموديل');
/* ٢٦ ديسمبر (فتحي): «لازم الموديل هو اللي يفكر». الذاكرة مابقاش بترد بنص جاهز — اللي فيها
   بيتحط في السياق، والموديل هو اللي يصيغ الرد. */
check(/if\(_ma&&_ma\.text&&!_ma\.miss\)\{NV_FACTS\.push\(/.test(page), 'الذاكرة بتحقن حقائق (بس لما تلاقي حاجة) بدل ما ترد بنص جاهز');
check(!/addMsg\('bot',_ma\.text\)/.test(page), 'لسه فيه رد جاهز من الذاكرة');

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
