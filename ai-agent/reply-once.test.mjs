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
const sendHead = page.slice(sendAt, sendAt + 260);
check(sendHead.indexOf('if(!NV_TURN_GUARD.enter()){') > 0, 'send بيبدأ بالحارس');
check(page.indexOf('}finally{NV_TURN_GUARD.leave();}') > 0, 'والتفكيك في finally');
check(page.indexOf('var NV_TURN_GUARD=nvTurnGuard(90000);') > 0, 'والحارس ٩٠ ثانية (أطول من أقصى دور)');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
