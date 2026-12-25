/* أمر «نزّل المكتبة» من الشات.
 *
 *   node ai-agent/nv-lib-command.test.mjs
 *
 * اللي بيتحرس هنا:
 *  ١. الأمر بيتعرف بكل صيغه، ومش بيتعرف من كلمة «المكتبة» وسط كلام طويل.
 *  ٢. البلوك بتاعه **قبل** بنك الردود الجاهزة في الصفحة (فتحي نبّه على دي بالنص).
 *  ٣. الحالة بتتقال بصدق في التلات حالات: شغال خلاص، وقف بسبب، وبدأ فعلًا.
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

const sb = { console, JSON, String, Number, Object, RegExp, Promise, setTimeout, clearInterval, setInterval };
vm.createContext(sb);
for (const f of ['nvLibNorm', 'nvLibMb', 'nvLibIntent', 'nvLibState', 'nvLibCmd']) {
  const src = fnSource(f);
  check(src.length > 0, 'الدالة ' + f + ' موجودة في الصفحة');
  vm.runInContext(src, sb);
}

const intent = (t) => vm.runInContext('nvLibIntent(' + JSON.stringify(t) + ')', sb);

/* ١) الصيغ اللي فتحي بيكتبها */
for (const t of ['نزّل المكتبة', 'نزل المكتبة', 'نزّل المكتبة الكبيرة', 'نزل لي المكتبة', 'حمّل المكتبة',
  'حمل المكتبة الكبيرة', 'نزّلي المكتبة', 'يا نوفا نزّل المكتبة', 'من فضلك نزّل المكتبة', 'نزل المكتبه',
  'ابدأ تنزيل المكتبة', 'نزل تنزيل المكتبة']) {
  const r = intent(t);
  check(r && r.kind === 'download', '«' + t + '» = أمر تنزيل');
}

/* ٢) مش أمر: الموديل، وكلمة المكتبة وسط كلام طويل */
check(intent('نزّل الموديل') === null, '«نزّل الموديل» مش أمر مكتبة');
check(intent('نزّل الكتالوج') === null, '«نزّل الكتالوج» مش أمر مكتبة');
check(intent('المكتبة الكبيرة فيها كتب كتير وأنا قريت منها حاجة النهاردة الصبح وكانت جميلة') === null,
  'كلمة المكتبة في جملة طويلة مش أمر');
check(intent('') === null && intent(null) === null, 'الفاضي مش أمر');

/* ٣) سؤال الحالة */
const st = intent('وصلت فين المكتبة');
check(st && st.kind === 'status', '«وصلت فين المكتبة» = سؤال حالة');

/* ٤) الترتيب: البلوك قبل بنك الردود */
const callAt = page.indexOf('nvLibCmd(_t)');
const cannedAt = page.indexOf('NovaKnowledgePage.answer(_t');
check(callAt > 0, 'البلوك بينادي nvLibCmd');
check(cannedAt > 0, 'بنك الردود موجود');
check(callAt < cannedAt, 'أمر المكتبة بيتعرف قبل بنك الردود');

/* ٥) الحالة بتتقال بصدق — بجسر مزيّف، مفيش تنزيل حقيقي */
function fakeK(parts, started) {
  return {
    status: () => JSON.stringify({ parts }),
    downloadParts: () => { started.push(Date.now()); return true; },
  };
}
const run = (t, K) => vm.runInContext('nvLibCmd(' + JSON.stringify(t) + ', __K)', Object.assign(sb, { __K: K }));

/* شغال خلاص: بتقول وصلت فين، ومش بتبدأ تاني */
const started = [];
let r = run('نزّل المكتبة', fakeK({ known: true, running: true, total: 88, done: 40, bytes: 1e9, allBytes: 2202041936 }, started));
check(r.action === 'running', 'شغال خلاص = مش بيبدأ تاني');
check(r.reply.includes('40 من 88'), 'وبتقول وصلت فين بالجزء');
check(started.length === 0, 'ومش بينادي التنزيل خالص');

/* منزّلة خلاص */
r = run('نزّل المكتبة', fakeK({ known: true, running: false, installed: true, total: 88, allBytes: 2202041936 }, started));
check(r.action === 'installed' && started.length === 0, 'منزّلة خلاص = مفيش تنزيل تاني');

/* رفض متزامن: الجسر مابدأش */
r = run('نزّل المكتبة', {
  status: () => JSON.stringify({ parts: { known: true, running: false, why: 'واقف: مستني واي فاي' } }),
  downloadParts: () => false,
});
check(r.action === 'refused', 'رفض = مش «تمام»');
check(r.reply.includes('واي فاي'), 'والسبب الحقيقي بيتبقى في الرد');

/* بدأ فعلًا: الرسالة الأولى بدأت، والفحص بعد ثانيتين بيأكد */
const okStarted = [];
const K = fakeK({ known: true, running: false, total: 88, allBytes: 2202041936 }, okStarted);
r = run('نزّل المكتبة', K);
check(r.action === 'started', 'بدأ فعلًا = action=started');
check(r.reply.includes('88 جزء'), 'وبتقول كام جزء');
check(r.reply.includes('2.2 جيجا'), 'وبتقول الحجم بالجيجا');
check(typeof r.check === 'function', 'وفيه فحص بعد البدء');

/* لو وقف بعد البدء (واي فاي قطع) الرد النهائي بيقول السبب مش «بدأت» */
let calls = 0;
const K2 = {
  status: () => (calls++ === 0
    ? JSON.stringify({ parts: { known: true, running: false, total: 88, allBytes: 2202041936 } })
    : JSON.stringify({ parts: { known: true, running: false, why: 'واقف: مستني واي فاي — تقدر تكمّل على بيانات الموبايل' } })),
  downloadParts: () => true,
};
const r2 = run('نزّل المكتبة', K2);
const finalReply = await r2.check();
check(finalReply.includes('مبدأتش') && finalReply.includes('واي فاي'), 'اللي وقف بعد البدء بيقول السبب بدل «بدأت»');

console.log(failed === 0 ? 'PASS: كل التستات عدّت' : 'FAIL: ' + failed + ' تست فشل');
process.exit(failed === 0 ? 0 : 1);
