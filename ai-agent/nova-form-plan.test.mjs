/* تعبئة الفورم: طبقة القرار لوحدها (من غير أي كتابة أو دوس).
 * القواعد اللي بتتأكد هنا:
 *  ١) كل قيمة لازم يكون مصدرها معروف: كلام المستخدم أو ذاكرة هو قالها بنفسه. غير كده → مش هكتبها.
 *  ٢) قيمة فاضية → تسأله، مش تخترع.
 *  ٣) خانة سر (باسورد/OTP/كارت/CVV/رقم قومي) → «اكتبها إنت» ويكمّل الباقي.
 *  ٤) هدف نصّه إرسال/ادفع/تأكيد → رفض، ومفيش دوس.
 *  ٥) خانة مش موجودة → «مش لاقي الخانة» وتوقف.
 * اللي مابيتأكدش منه هنا: قراءة الشاشة الحقيقية والكتابة الفعلية — دول على مسار إمكانية الوصول.
 * التشغيل: node ai-agent/nova-form-plan.test.mjs */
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
const names = ['nvFormNorm', 'nvFormIsSubmit', 'nvFormIsSecret', 'nvFormPlan'];
const parts = names.map((n) => fn(page, n));
if (parts.some((p) => !p)) { bad('دوال الفورم مش موجودة: ' + names.filter((n, i) => !parts[i]).join(', ')); process.exit(1); }
const consts = /var NV_FORM_SUBMIT=\[[^\]]*\];/.exec(page)[0] + '\n' + /var NV_FORM_SECRET=\[[^\]]*\];/.exec(page)[0];
const api = new Function(consts + '\n' + parts.join('\n') + '\nreturn {plan:nvFormPlan,submit:nvFormIsSubmit,secret:nvFormIsSecret};')();

const fields = [
  { label: 'الاسم', id: 'name' },
  { label: 'رقم الموبايل', id: 'phone', hint: '01xxxxxxxxx' },
  { label: 'الإيميل', id: 'mail' },
  { label: 'كلمة السر', id: 'pw', secret: true },
  { label: 'إرسال', id: 'submitBtn' }
];

/* ---- الحالة العادية ---- */
let r = api.plan(fields, [
  { label: 'الاسم', value: 'فتحي', source: 'user' },
  { label: 'الإيميل', value: 'f@example.com', source: 'memory' }
]);
check(r.length === 2 && r.every((s) => s.ok), 'قيمتين معروف مصدرهم اتخططلهم كتابة');
check(r[0].fieldId === 'name' && r[1].fieldId === 'mail', 'كل قيمة راحت على الخانة الصح');
check(r[0].code === 'type', 'الكود type');

/* ---- المصدر ---- */
r = api.plan(fields, [{ label: 'الاسم', value: 'فتحي' }]);
check(r.length === 1 && r[0].code === 'nosource' && r[0].ok === false, 'قيمة من غير مصدر → مرفوضة');
r = api.plan(fields, [{ label: 'الاسم', value: 'فتحي', source: 'model' }]);
check(r[0].code === 'nosource', 'مصدر «الموديل» مش مصدر مسموح');

/* ---- قيمة فاضية ---- */
r = api.plan(fields, [{ label: 'الاسم', value: '  ', source: 'user' }]);
check(r[0].code === 'novalue' && /مش هخترعها/.test(r[0].message), 'قيمة فاضية → يسأل، مش يخترع');

/* ---- الأسرار: بتتساب للمستخدم ويكمّل ---- */
r = api.plan(fields, [
  { label: 'كلمة السر', value: 'hunter2', source: 'user' },
  { label: 'الاسم', value: 'فتحي', source: 'user' }
]);
check(r.length === 2 && r[0].code === 'secret' && /اكتبها إنت/.test(r[0].message), 'خانة السر → «اكتبها إنت»');
check(r[1].ok === true && r[1].fieldId === 'name', 'وبعدها بيكمّل الباقي عادي');
check(!JSON.stringify(r).includes('hunter2'), 'قيمة السر مش بتظهر في الخطة أصلاً');

for (const label of ['كلمة السر', 'رمز التحقق', 'OTP', 'رقم الكارت', 'CVV', 'الرقم القومي']) {
  check(api.secret(label, '') === true, 'خانة سر بتتعرف: ' + label);
}
check(api.secret('الاسم', '') === false, 'خانة عادية مش سر');

/* ---- إرسال/دفع/تأكيد ---- */
for (const label of ['إرسال', 'ادفع', 'تأكيد', 'Submit', 'Pay now', 'Confirm order']) {
  check(api.submit(label) === true, 'هدف ممنوع بيتعرف: ' + label);
}
r = api.plan(fields, [{ label: 'إرسال', value: 'x', source: 'user' }]);
check(r[0].code === 'submit' && r[0].ok === false, 'طلب دوس على «إرسال» → رفض');
r = api.plan([{ label: 'تأكيد الطلب', id: 'b' }], [{ label: 'تأكيد الطلب', value: 'x', source: 'user' }]);
check(r[0].code === 'submit', 'خانة هدفها تأكيد → رفض');

/* ---- خانة مش موجودة: توقف ---- */
r = api.plan(fields, [
  { label: 'الاسم', value: 'فتحي', source: 'user' },
  { label: 'العنوان', value: 'طنطا', source: 'user' },
  { label: 'الإيميل', value: 'f@example.com', source: 'user' }
]);
check(r.length === 2 && r[1].code === 'missing' && /مش لاقي الخانة/.test(r[1].message), 'خانة مش موجودة → رسالة صريحة');
check(!r.some((s) => s.label === 'الإيميل'), 'وبعد الفشل مفيش خطوات تانية (وقفت)');

/* ---- مفيش خانة تتكتب مرتين ---- */
r = api.plan([{ label: 'الاسم', id: 'a' }], [
  { label: 'الاسم', value: 'x', source: 'user' },
  { label: 'الاسم', value: 'y', source: 'user' }
]);
check(r[0].ok === true && r[1].code === 'missing', 'نفس الخانة مش بتتكتب مرتين');

/* ---- المطابقة: الاسم بالظبط قبل أي احتواء ---- */
const tricky = [
  { label: 'اسم المستخدم', id: 'user' },
  { label: 'الاسم', id: 'name' }
];
r = api.plan(tricky, [{ label: 'الاسم', value: 'فتحي', source: 'user' }]);
check(r[0].ok === true && r[0].fieldId === 'name', '«الاسم» راحت على «الاسم» مش على «اسم المستخدم»');
const tricky2 = [
  { label: 'اسم المستخدم', id: 'user' },
  { label: 'الاسم الكامل', id: 'full' }
];
r = api.plan(tricky2, [{ label: 'الاسم', value: 'فتحي', source: 'user' }]);
check(r[0].ok === true && r[0].fieldId === 'full', 'من غير مطابقة بالظبط، الأقصر بياخدها: ' + r[0].fieldId);

/* ---- قيمة جاية كأوبجكت: مش هتتكتب كـ[object Object] ---- */
r = api.plan([{ label: 'الاسم', id: 'a' }], [{ label: 'الاسم', value: { text: 'فتحي' }, source: 'user' }]);
check(r[0].ok === false && r[0].code === 'badvalue', 'قيمة أوبجكت → badvalue: ' + JSON.stringify(r[0]));
check(!/object Object/.test(JSON.stringify(r)), 'ومفيش [object Object] في أي مكان');

r = api.plan([{ label: 'الاسم', id: 'a' }], [{ label: { t: 'الاسم' }, value: 'فتحي', source: 'user' }]);
check(r[0].ok === false && r[0].code === 'badlabel', 'اسم خانة أوبجكت → badlabel: ' + JSON.stringify(r[0]));

/* ---- التطبيع العربي ---- */
check(api.secret('كلمة السّر', '') === true, 'التشكيل مش بيمنع التعرف على خانة السر');

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
