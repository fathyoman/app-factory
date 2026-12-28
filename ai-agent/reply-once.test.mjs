/* حارس الدور: دور واحد بس في نفس الوقت، والتفكيك مضمون.
 * فتحي (٢٣ ديسمبر): قفل على الدور من غير تفكيك مضمون علّق الشات قبل كده.
 *
 *   node ai-agent/reply-once.test.mjs
 */
import { readFileSync } from 'node:fs';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

/* الحارس نفسه، مأخوذ من الصفحة بالحرف ومشغّل فعليًا */
const src = page.slice(page.indexOf('function nvTurnGuard(ms){'), page.indexOf('var NV_TURN_GUARD=nvTurnGuard('));
const makeGuard = new Function(src + '\nreturn nvTurnGuard;')();
const g = makeGuard(80);

check(g.busy() === false, 'الحارس بيبدأ فاضي');
check(g.enter() === true, 'أول دور بيدخل');
check(g.busy() === true, 'وبيبقى مشغول');
check(g.enter() === false, 'ودور تاني في نفس الوقت بيترفض');
g.leave();
check(g.busy() === false, 'leave بيفكّه فورًا');
check(g.enter() === true, 'والدور اللي بعده بيدخل');
g.leave();

/* مربوط في الصفحة بالحرف: أول سطر في send، وfinally في آخرها */
const sendAt = page.indexOf('async function send(source){');
const sendHead = page.slice(sendAt, sendAt + 1400); /* ٢٤ ديسمبر: التسليم زوّد الكتلة */
/* ٢٤ ديسمبر (فتحي): الدور المرفوض بقى بيتسلّم بدل ما يترفض — الرد اللي وصل بيتحفظ والدور الجديد
   يبني عليه. الحارس نفسه زي ما هو (بيمنع دورين في نفس الوقت)؛ اللي اتغيّر رد send عليه. */
check(sendHead.indexOf('if(!NV_TURN_GUARD.enter()){') > 0, 'send بيبدأ بالحارس');
check(sendHead.indexOf('nvKeepPartialReply(') > 0, 'الرد اللي وصل بيتحفظ قبل التسليم');
check(sendHead.indexOf('NV_TURN_GUARD.leave()') > 0, 'التسليم بيفك الحارس');
/* ٢٦ ديسمبر: بعد leave بقى فيه nvFlushPend (إرسال المؤجل). التفكيك نفسه لسه في finally. */
/* ٢٦ ديسمبر: finally بقى بيصفّر __nvSentFromPend الأول (الإرسال المؤجل) قبل leave.
   التفكيك نفسه لسه جوّه finally، وnvFlushPend بعده. */
check(/\}finally\{[\s\S]{0,900}?NV_TURN_GUARD\.leave\(\);try\{nvFlushPend\(\)/.test(page), 'والتفكيك في finally');
check(page.indexOf('var NV_TURN_GUARD=nvTurnGuard(330000);') > 0, 'والحارس الخارجي أطول من سقف الخمس دقائق');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
