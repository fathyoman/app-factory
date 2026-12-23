/* دور معلّق: الحارس بيتفك لوحده بعد المهلة، والرسالة اللي بعده بتعدي.
 * ده الدليل اللي فتحي طلبه: دور صناعي معلّق، وبعده رسالة جديدة لازم تعدي.
 *
 *   node ai-agent/turn-watchdog.test.mjs
 */
import { readFileSync } from 'node:fs';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };
const sleep = (ms) => new Promise(r => setTimeout(r, ms));

const src = page.slice(page.indexOf('function nvTurnGuard(ms){'), page.indexOf('var NV_TURN_GUARD=nvTurnGuard('));
const makeGuard = new Function(src + '\nreturn nvTurnGuard;')();

/* نفس شكل الحارس في send: enter في الأول، finally في الآخر */
function turn(guard, body) {
  return (async function () {
    if (!guard.enter()) { return 'dropped'; }
    try { return await body(); }
    finally { guard.leave(); }
  })();
}

const guard = makeGuard(60);

/* ١) دور معلّق فعليًا: الوعد ما بيخلصش أبدًا */
let ran = 0;
turn(guard, () => { ran++; return new Promise(() => {}); });
check(ran === 1, 'الدور المعلّق بدأ فعلًا');
check(guard.busy() === true, 'وبقى مشغول (الوعد لسه معلّق)');

const during = await turn(guard, async () => 'second');
check(during === 'dropped', 'رسالة جديدة والدور معلّق: بتترفض');

/* ٢) المؤقت بيفكّه لوحده من غير أي تدخّل */
await sleep(120);
check(guard.busy() === false, 'بعد المهلة الحارس اتفك لوحده رغم إن الدور لسه معلّق');

/* ٣) والرسالة اللي بعده بتعدي */
const after = await turn(guard, async () => 'passed');
check(after === 'passed', 'والرسالة اللي بعد المهلة عدّت');

/* ٤) المؤقت مابيشتغلش على دور خلص بدري: leave بيلغيه */
const g2 = makeGuard(80);
const quick = await turn(g2, async () => 'quick');
check(quick === 'quick', 'الدور السريع بيرجع ردّه');
check(g2.busy() === false, 'وبيتفك بالـfinally');
await sleep(120);
const again = await turn(g2, async () => 'again');
check(again === 'again', 'والمؤقت الملغي مابيفكّش دور تاني بالغلط');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
