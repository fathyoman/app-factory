/* توصيل تعبئة الفورم في الصفحة: كل كتابة نداء لوحده، ومفيش دوس على إرسال/دفع/تأكيد.
 * اللي مابيتأكدش منه: إن الشجرة على تليفون حقيقي بترجّع الحقول دي — ده محتاج جهاز.
 * التشغيل: node ai-agent/nova-form-fill.test.mjs */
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
const names = ['nvFormNorm', 'nvFormIsSubmit', 'nvFormIsSecret', 'nvFormPlan', 'nvFormFieldsRead', 'nvFillForm', 'nvFillFormText'];
const parts = names.map((n) => fn(page, n));
if (parts.some((p) => !p)) { bad('دوال التوصيل مش موجودة'); process.exit(1); }
const consts = /var NV_FORM_SUBMIT=\[[^\]]*\];/.exec(page)[0] + '\n' + /var NV_FORM_SECRET=\[[^\]]*\];/.exec(page)[0];

const dgLines = [];
function build(android) {
  const sandbox = { window: { Android: android }, Android: android, Promise: Promise, JSON: JSON, DG: { add: (k, v) => dgLines.push(k + ':' + v) } };
  return new Function('window', 'Android', 'Promise', 'JSON', 'DG', consts + '\n' + fn(page, 'nvFormDiag') + '\n' + parts.join('\n') +
    '\nreturn {fill:nvFillForm,text:nvFillFormText,plan:nvFormPlan};')(sandbox.window, android, Promise, JSON, sandbox.DG);
}

const fields = [{ label: 'الاسم', id: 'name' }, { label: 'الإيميل', id: 'mail' }, { label: 'كلمة السر', id: 'pw', secret: true }];

/* ---- المسار الناجح: كل خانة نداء لوحده ---- */
let calls = [];
let api = build({
  formFields: () => JSON.stringify(fields),
  formType: (id, v) => { calls.push([id, v]); return JSON.stringify({ ok: true, code: 'ok' }); }
});
let r = await api.fill([{ label: 'الاسم', value: 'فتحي', source: 'user' }, { label: 'الإيميل', value: 'f@x.com', source: 'memory' }]);
check(r.ok === true && calls.length === 2, 'كتابتين = نداءين منفصلين: ' + calls.length);
check(calls[0][0] === 'name' && calls[1][0] === 'mail', 'كل نداء على الخانة الصح');
check(/راجع الخانات/.test(api.text(r)) && /مش بدوس/.test(api.text(r)), 'الملخص بيقول راجع قبل الإرسال ومش بدوس');
check(/اتكتب في 2 خانة/.test(api.text(r)), 'والملخص بيقول كام خانة اتكتبت: ' + JSON.stringify(api.text(r).split('\n')));

/* ---- السر: بيتساب ويكمّل ---- */
calls = [];
api = build({
  formFields: () => JSON.stringify(fields),
  formType: (id, v) => { calls.push([id, v]); return JSON.stringify({ ok: true, code: 'ok' }); }
});
r = await api.fill([
  { label: 'كلمة السر', value: 'secret1', source: 'user' },
  { label: 'الاسم', value: 'فتحي', source: 'user' }
]);
check(r.ok === true && calls.length === 1 && calls[0][0] === 'name', 'خانة السر ماتكتبتش والاسم اتكتب');
check(!JSON.stringify(r).includes('secret1'), 'قيمة السر مش في النتيجة');
check(/اكتبها إنت/.test(api.text(r)), 'الملخص بيقول له يكتبها بنفسه');

/* ---- موافقة مطلوبة: يقف ---- */
calls = [];
api = build({
  formFields: () => JSON.stringify(fields),
  formType: (id, v) => { calls.push(id); return JSON.stringify({ ok: false, code: 'ask', why: 'محتاج موافقتك على الكتابة' }); }
});
r = await api.fill([{ label: 'الاسم', value: 'فتحي', source: 'user' }, { label: 'الإيميل', value: 'f@x.com', source: 'user' }]);
check(r.ok === false && r.code === 'ask' && calls.length === 1, 'لما البوابة تسأل بيقف ومبيكملش');
check(/موافقتك/.test(api.text(r)), 'والملخص بيقول إنه محتاج موافقة');

/* ---- قيمة من غير مصدر: مفيش أي نداء ---- */
calls = [];
api = build({ formFields: () => JSON.stringify(fields), formType: (id) => { calls.push(id); return '{"ok":true}'; } });
r = await api.fill([{ label: 'الاسم', value: 'فتحي' }]);
check(r.ok === false && calls.length === 0, 'قيمة من غير مصدر → مفيش كتابة خالص');

/* ---- مفيش جسر ---- */
api = build({});
r = await api.fill([{ label: 'الاسم', value: 'فتحي', source: 'user' }]);
check(r.code === 'nobridge' && /مش متاحة/.test(api.text(r)), 'من غير جسر بيقول إنها مش متاحة');

/* ---- الحقول بتتقرا تاني قبل كل خانة ---- */
let reads = 0;
let typed = [];
api = build({
  formFields: () => { reads++; return JSON.stringify(reads === 1 ? fields : fields.slice(1)); },
  formType: (id, v) => { typed.push([id, v]); return JSON.stringify({ ok: true, code: 'ok' }); }
});
r = await api.fill([{ label: 'الاسم', value: 'فتحي', source: 'user' }, { label: 'الإيميل', value: 'f@x.com', source: 'user' }]);
check(reads >= 2, 'الشاشة اتقرت تاني قبل الخانة التانية: ' + reads);
check(typed.length === 2, 'الاتنين اتكتبوا رغم إن الشجرة اتغيّرت');
check(typed[1][0] === 'mail', 'التانية راحت على الخانة الصح بعد إعادة القراءة');

/* ---- أداة fill_form مسجّلة ---- */
check(/name:'fill_form'/.test(page), 'الأداة معرّفة للموديل');
check(/fill_form:'reversible'/.test(page), 'وليها تصنيف في GATEKIND');
check(/fill_form/.test(page.slice(page.indexOf('var CAP_GROUPS='), page.indexOf('var CAP_GROUPS=') + 4000)), 'وموجودة في قايمة القدرات');
const tool = page.slice(page.indexOf("name:'fill_form'"), page.indexOf("name:'fill_form'") + 700);
check(/source/.test(tool) && /Never presses send/.test(tool), 'وصف الأداة بيقول المصدر وممنوع الدوس');
check(/If no fields come back/.test(tool), 'وبيقول للموديل: مفيش حقول = التطبيق مش مفتوح، اسأله يفتحه');
check(/at most 10 fields/.test(tool), 'وبيقول للموديل أقصى ١٠ خانات في النداء الواحد');

/* ---- سجل التشخيص: كل خطة بتسيب سطر بعدد اللي اتكتب ---- */
dgLines.length = 0;
api = build({
  formFields: () => JSON.stringify(fields),
  formType: () => JSON.stringify({ ok: true })
});
await api.fill([{ label: 'الاسم', value: 'فتحي', source: 'user' }, { label: 'الإيميل', value: 'f@x.com', source: 'memory' }]);
check(dgLines.some((l) => /^form:fill done 2\/2$/.test(l)), 'خطة ناجحة = سطر form:fill done 2/2: ' + JSON.stringify(dgLines));

dgLines.length = 0;
api = build({ formFields: () => JSON.stringify(fields), formType: () => JSON.stringify({ ok: false, code: 'denied', why: 'مرفوضة' }) });
await api.fill([{ label: 'الاسم', value: 'فتحي', source: 'user' }]);
check(dgLines.some((l) => /^form:fill denied 0\/1$/.test(l)), 'خطة فاشلة = سطر بالكود وعدد 0: ' + JSON.stringify(dgLines));

dgLines.length = 0;
api = build({ formFields: () => JSON.stringify([]), formType: () => JSON.stringify({ ok: true }) });
await api.fill([{ label: 'الاسم', value: 'فتحي', source: 'user' }]);
check(dgLines.some((l) => /^form:fill nofields 0\/1$/.test(l)), 'مفيش حقول = سطر nofields: ' + JSON.stringify(dgLines));

dgLines.length = 0;
api = build({ formFields: () => JSON.stringify(fields), formType: () => JSON.stringify({ ok: true }) });
await api.fill(Array.from({ length: 11 }, () => ({ label: 'الاسم', value: 'x', source: 'user' })));
check(dgLines.some((l) => /^form:fill toomany 0\/11$/.test(l)), 'خطة كبيرة = سطر toomany: ' + JSON.stringify(dgLines));

dgLines.length = 0;
api = build({ formFields: () => JSON.stringify(fields), formType: () => JSON.stringify({ ok: true }) });
await api.fill([{ label: 'رقم الموبايل', value: '0100', source: 'user' }]);
check(dgLines.some((l) => /^form:fill missing 0\/1$/.test(l)), 'وقفة «مش لاقي» كمان ليها سطر: ' + JSON.stringify(dgLines));

/* ---- شجرة مقطوعة عند ٤٠: «مش لاقي» ≠ «مش موجودة» ---- */
const many = Array.from({ length: 40 }, (_, i) => ({ label: 'خانة ' + i, id: 'f' + i }));
api = build({ formFields: () => JSON.stringify(many), formType: () => JSON.stringify({ ok: true }) });
r = await api.fill([{ label: 'رقم الموبايل', value: '0100', source: 'user' }]);
check(r.code === 'cut' && /٤٠/.test(r.message), 'قايمة كاملة ٤٠ + خانة مش موجودة → cut مش missing: ' + r.code);

api = build({ formFields: () => JSON.stringify(fields), formType: () => JSON.stringify({ ok: true }) });
r = await api.fill([{ label: 'رقم الموبايل', value: '0100', source: 'user' }]);
check(r.code === 'missing', 'قايمة قصيرة → missing زي ما هي');

/* ---- القاعدة الصلبة: مسار التعبئة ماينادي أي جسر غير قراءة الحقول والكتابة فيها ---- */
{
  const fillSrc = ['nvFillForm', 'nvFormPlan', 'nvFillFormText', 'nvFormFieldsRead']
    .map((n) => fn(page, n) || '').join('\n');
  const bridges = [...fillSrc.matchAll(/Android\.(\w+)/g)].map((m) => m[1]);
  const allowed = new Set(['formFields', 'formType']);
  const bad = bridges.filter((b) => !allowed.has(b));
  check(bad.length === 0, 'مفيش أي جسر تاني في مسار التعبئة (دوس/إرسال/دفع): ' + JSON.stringify(bad));
  check(!/\bclick\b|\bpay\b|tap\b/i.test(fillSrc), 'ومفيش أي دوس أو دفع في الكود نفسه');
  /* 'submit' بتظهر بس كقيمة كود للرفض (code:'submit')، مش كنداء */
  check(!/Android\.\w*[Cc]lick|Android\.\w*[Ss]ubmit|Android\.\w*[Pp]ay/.test(fillSrc),
    'ومفيش أي جسر دوس/إرسال/دفع');
}

/* ---- الموافقة: الخانة مستنية موافقة، مش «ماتكتبتش» ---- */
calls = [];
api = build({
  formFields: () => JSON.stringify(fields),
  formType: () => JSON.stringify({ ok: false, code: 'ask', why: 'محتاج موافقتك على الكتابة' })
});
r = await api.fill([
  { label: 'الاسم', value: 'فتحي', source: 'user' },
  { label: 'الإيميل', value: 'f@x.com', source: 'memory' }
]);
const txt = api.text(r);
check(r.ok === false && r.code === 'ask', 'الموافقة بتوقف الخطة');
check(/مستنية موافقتك/.test(txt) && !/ماتكتبش[^\n]*الاسم/.test(txt), 'الخانة اللي مستنية موافقة مابتتحسبش «ماتكتبش»');
check(/كمّل/.test(txt), 'والملخص بيقول له يقول «كمّل» بعد الموافقة');
check((r.pending || []).includes('الإيميل') && !(r.pending || []).includes('الاسم'), 'واللي فاضل بعدها هو الباقي بس');

/* ---- الجسر بيرد بحاجة مش JSON: رسالة مختلفة عن «مفيش حقول» ---- */
api = build({ formFields: () => '<html>oops</html>', formType: () => JSON.stringify({ ok: true }) });
r = await api.fill([{ label: 'الاسم', value: 'فتحي', source: 'user' }]);
check(r.ok === false && r.code === 'badfields', 'رد مش مفهوم → badfields مش nofields');
check(/مش مفهوم/.test(api.text(r)) && !/مفيش حقول/.test(api.text(r)), 'والرسالة بتفرّق بين الحالتين');

/* ---- مسافات زيادة في القيمة: بتتشال قبل الكتابة ---- */
calls = [];
api = build({
  formFields: () => JSON.stringify(fields),
  formType: (id, v) => { calls.push([id, v]); return JSON.stringify({ ok: true }); }
});
r = await api.fill([{ label: 'الاسم', value: '  فتحي  ', source: 'user' }]);
check(calls.length === 1 && calls[0][1] === 'فتحي', 'المسافات الزيادة اتشالت: ' + JSON.stringify(calls));

/* ---- أسرار ناقصة من القايمة: الرقم السري وتاريخ انتهاء الكارت ---- */
for (const [label, why] of [['الرقم السري', 'الرقم السري'], ['تاريخ انتهاء الكارت', 'تاريخ انتهاء'], ['رمز سري', 'رمز سري']]) {
  calls = [];
  api = build({
    formFields: () => JSON.stringify([{ label, id: 'x' }]),
    formType: (id, v) => { calls.push([id, v]); return JSON.stringify({ ok: true }); }
  });
  r = await api.fill([{ label, value: '1234', source: 'user' }]);
  check(calls.length === 0 && /اكتبها إنت/.test(api.text(r)), '«' + why + '» بتتساب للمستخدم مش بتتكتب');
}

/* ---- اسمين بيوصّلوا لنفس الخانة: مفيش كتابة فوق بعض ---- */
calls = [];
api = build({
  formFields: () => JSON.stringify(fields),
  formType: (id, v) => { calls.push([id, v]); return JSON.stringify({ ok: true }); }
});
r = await api.fill([
  { label: 'الاسم', value: 'فتحي', source: 'user' },
  { label: 'اسم', value: 'حاجة تانية', source: 'user' }
]);
check(calls.length === 1 && calls[0][0] === 'name', 'الخانة نفسها اتكتبت مرة واحدة بس: ' + JSON.stringify(calls));
check((r.steps || []).some((x) => x.code === 'samefield'), 'وبيقول إن الخانة اتكتبت خلاص');
check(/مكررتش/.test(api.text(r)), 'والملخص بيقول إنه مكررش الكتابة');

/* ---- الشاشة اختفت بعد آخر خانة: بتقول للمستخدم ---- */
let readsGone = 0;
api = build({
  formFields: () => { readsGone++; return readsGone <= 1 ? JSON.stringify(fields) : '[]'; },
  formType: () => JSON.stringify({ ok: true })
});
r = await api.fill([{ label: 'الاسم', value: 'فتحي', source: 'user' }]);
check(r.ok === true && r.screenGone === true, 'الشاشة اللي اختفت بعد الكتابة بتتسجّل');
check(/اتغيّرت/.test(api.text(r)), 'والملخص بيقول إن الشاشة اتغيّرت بعد آخر خانة');

api = build({
  formFields: () => JSON.stringify(fields),
  formType: () => JSON.stringify({ ok: true })
});
r = await api.fill([{ label: 'الاسم', value: 'فتحي', source: 'user' }]);
check(r.ok === true && r.screenGone === false && !/اتغيّرت/.test(api.text(r)), 'ولو الفورم لسه ظاهر مفيش كلام زيادة');

/* ---- خانة مكرّرة في الخطة: بتتكتب مرة واحدة ---- */
calls = [];
api = build({
  formFields: () => JSON.stringify(fields),
  formType: (id, v) => { calls.push([id, v]); return JSON.stringify({ ok: true }); }
});
r = await api.fill([
  { label: 'الاسم', value: 'فتحي', source: 'user' },
  { label: 'الإيميل', value: 'f@x.com', source: 'memory' },
  { label: 'الاسم', value: 'فتحي', source: 'user' }
]);
check(calls.length === 2 && calls.filter((c) => c[0] === 'name').length === 1, 'الخانة المكرّرة اتكتبت مرة واحدة: ' + calls.length);
check(/مكرّرة/.test(api.text(r)), 'والملخص بيقول إنها كانت مكرّرة');

/* ---- وقفة في النص: المستخدم لازم يعرف إيه اللي فاضل ---- */
calls = [];
api = build({
  formFields: () => JSON.stringify(fields),
  formType: (id, v) => { calls.push([id, v]); return JSON.stringify({ ok: false, code: 'denied', why: 'الكتابة مرفوضة' }); }
});
r = await api.fill([
  { label: 'الاسم', value: 'فتحي', source: 'user' },
  { label: 'الإيميل', value: 'f@x.com', source: 'memory' }
]);
check(r.ok === false, 'الكتابة المرفوضة بتوقف الخطة');
check(Array.isArray(r.pending) && r.pending.includes('الإيميل'), 'وبتقول إن الإيميل لسه ماتكتبش: ' + JSON.stringify(r.pending));
check(/اللي ماتكتبش/.test(api.text(r)) && /الإيميل/.test(api.text(r)), 'والملخص بيسمّي اللي فاضل');

/* ---- سقف الخطة: أكتر من ١٠ خانات بيترفض قبل أي كتابة ---- */
calls = [];
api = build({
  formFields: () => JSON.stringify(fields),
  formType: (id, v) => { calls.push([id, v]); return JSON.stringify({ ok: true }); }
});
r = await api.fill(Array.from({ length: 11 }, () => ({ label: 'الاسم', value: 'فتحي', source: 'user' })));
check(r.ok === false && r.code === 'toomany' && calls.length === 0, 'خطة أكبر من ١٠ بتترفض من غير أي كتابة');
check(/١٠/.test(r.message), 'والرسالة بتقول الحد ١٠');
check(api.text(r).length > 0 && api.text(r) === r.message, 'والمستخدم بيشوف الرسالة نفسها مش نص فاضي');

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
