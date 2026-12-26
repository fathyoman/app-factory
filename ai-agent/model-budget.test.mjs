/* ميزانية الطلب: قطع عند حد معلن، مش قطع في النص.
 * التشغيل:  node ai-agent/model-budget.test.mjs
 *
 * اللي بيتأكد منه فعليًا: دوال الميزانية نفسها (بتتنفذ هنا)، وإن سطور التبديل خرجت من الشات، وإن
 * الموديل الوحش بيتقفل دقايق مش نص ساعة. اللي مابيتأكدش منه: الشبكة الحقيقية ووقت الرد الفعلي.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));
const eq = (a, b, m) => (a === b ? ok(m) : bad(m + ' (expected ' + JSON.stringify(b) + ', got ' + JSON.stringify(a) + ')'));

/* the budget helpers, run for real */
const A = 'var NV_REQ_BUDGET_MS=';
const B = 'async function chatGeminiInner(';
const i = PAGE.indexOf(A), j = PAGE.indexOf(B);
if (i < 0 || j < 0) { bad('the budget block is not in the page'); process.exit(1); }
globalThis.window = globalThis;
(0, eval)(PAGE.slice(i, j));

check(typeof globalThis.nvBudgetInit === 'function', 'the budget helpers exist');
globalThis.nvBudgetInit();
eq(globalThis.NV_REQ_BUDGET_MS, 60000, 'the whole request has one declared budget');
/* ٢٦ ديسمبر: الميزانية دي كانت ٢٠ ثانية لوحدها، وأول محاولة كانت بتاخد ٤.٥ ثانية — فالدور كان
   بيقطع كل المزودين قبل ما أي واحد يرجّع أول توكن على نت الموبايل. الميزانية بقت مهلة الدور
   نفسها (٤٠ = رقم فتحي)، ونافذة المحاولة بتتشتق منها في nvTryWindowMs. */
eq(globalThis.NV_MODEL_WAIT_MS, globalThis.NV_TURN_MAX_MS, 'the model budget is the turn deadline, not a smaller cap');
check(globalThis.nvBudgetCanTry(0), 'the first model is always tried while the request has time');
check(globalThis.nvBudgetCanTry(1), 'and a second one too while the model budget is untouched');
globalThis.nvBudgetSpend(globalThis.NV_MODEL_WAIT_MS - 1000);
check(!globalThis.nvBudgetCanTry(1), 'once the model budget is spent, no more models are tried');
check(globalThis.nvBudgetCanTry(0), 'but the first attempt is still allowed inside the request budget');
check(globalThis.nvBudgetLeftModel() < 1500, 'the remaining model time is what the next attempt gets');
globalThis.nvBudgetInit();
eq(globalThis.nvBudgetLeftModel(), globalThis.NV_TURN_MAX_MS, 'a new request starts with the full model budget');

/* the old mid-round cut is gone */
check(PAGE.indexOf("if(mi>0&&Date.now()-__t0>8000)") < 0, 'the 8-second mid-round cut is gone');
check(PAGE.indexOf('if(!nvBudgetCanTry(mi)){break;}') > 0, 'the loop stops on the budget instead of failing the round');

/* rotation is diagnostics, not chat */
const rot1 = PAGE.slice(PAGE.indexOf('if(fe&&fe.name===\'AbortError\''), PAGE.indexOf('if(fe&&fe.name===\'AbortError\'') + 600);
check(rot1.indexOf('nvLog(\'rot\'') > 0, 'a timeout rotation is logged for diagnostics');
check(rot1.indexOf('addStep(') < 0, 'and no longer written into the chat');
/* التدوير نفسه بيفضل ساكت في الشات، لكن كتلة إعادة المحاولة بعد 429 بتقول إنها بتحاول تاني — دي
   مش كلام التدوير، فالمقطع بيقف عند أولها. */
const rot2From = "if(/^(404|429|500|502|503|504)$/.test(String(r.status))";
const rot2a = PAGE.indexOf(rot2From);
const rot2Stop = [PAGE.indexOf('if(r&&r.status===429', rot2a), PAGE.indexOf("if(!r){return", rot2a), rot2a + 700].filter(function (x) { return x > rot2a; });
const rot2 = PAGE.slice(rot2a, Math.min.apply(null, rot2Stop));
check(rot2.indexOf('nvLog(\'rot\'') > 0, 'a status rotation is logged for diagnostics');
check(rot2.indexOf('addStep(') < 0, 'and no longer written into the chat');

/* the rotation count is diagnostics only: فتحي طلب إن السطر الداخلي ما يظهرش في الشات (٢٣ ديسمبر) */
check(PAGE.indexOf("if(__rot>0&&Date.now()-t0>15000){addStep(") < 0, 'the internal rotation line never reaches the chat');
check(PAGE.indexOf("if(__rot>0&&Date.now()-t0>15000){try{nvLog('t','rotated '") > 0, 'and it is written to the diagnostics log instead');

/* a bad model comes back in minutes, and a working one clears its mark */
check(PAGE.indexOf('var NV_BAD_TTL_MS=180000;') > 0, 'a failed model is skipped for three minutes, not thirty');
check(PAGE.indexOf('gbadClear(GMODELS[gmIdx]);') > 0, 'a model that answers is unmarked at once');

/* no failure message while models are untried: the loop breaks, and the failure names the budget */
check(PAGE.indexOf('خلص وقت المحاولة') > 0, 'the failure, when it comes, names the budget that ran out');
check(PAGE.indexOf("if(!r){return {ok:false,err:'خلص وقت المحاولة") > 0, 'and it is raised after the loop, not inside it');

process.exit(failed ? 1 : 0);
