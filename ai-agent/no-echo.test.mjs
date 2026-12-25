/* دوسة مزدوجة = دور واحد. القفل على الزرار (٥٠٠ مللي)، ومستحيل يعلّق الشات
 * لأنه بيعدي لوحده مع الوقت ومش مربوط بحالة الدور.
 *
 *   node ai-agent/no-echo.test.mjs
 */
import { readFileSync } from 'node:fs';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

const src = page.slice(page.indexOf('function nvPressGate(ms){'), page.indexOf('/* ٥٠٠ مللي على الزرار'));
const makeGate = new Function(src + '\nreturn nvPressGate;')();
const gate = makeGate(500);

check(gate(1000) === true, 'أول دوسة بتعدي');
check(gate(1100) === false, 'دوسة تانية بعد ١٠٠ مللي بتترفض (الدوسة المزدوجة)');
check(gate(1200) === false, 'وتالتة بعد ٢٠٠ مللي كمان');
check(gate(1501) === true, 'وبعد ٥٠٠ مللي بتعدي عادي — يعني القفل مابيعلّقش الشات');
check(gate(1600) === false, 'وبعدها القفل بيرجع يشتغل');

/* مربوط بالزرار وEnter، مش بدالة تانية */
check(page.indexOf('onclick="nvPress(\'typed\')"') > 0, 'زرار الإرسال بيمر على البوابة');
check(page.indexOf("onkeydown=\"if(event.key==='Enter'&&!event.shiftKey)") > 0, 'وEnter كمان (وShift+Enter سطر جديد)');
check(page.indexOf('function nvPress(source){') > 0, 'والبوابة بتنادي send نفسها');

/* ومع الحارس: دوسة مزدوجة عدّت البوابة مرة واحدة => دور واحد بس */
const guardSrc = page.slice(page.indexOf('function nvTurnGuard(ms){'), page.indexOf('var NV_TURN_GUARD=nvTurnGuard('));
const guard = new Function(guardSrc + '\nreturn nvTurnGuard;')()(45000);
let turns = 0;
function pressLikePage(t) {
  if (!gate(t)) { return; }
  if (!guard.enter()) { return; }
  turns++;
  guard.leave();
}
pressLikePage(2000); pressLikePage(2100); pressLikePage(2200);
check(turns === 1, 'تلات دوسات في ٢٠٠ مللي = دور واحد');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
