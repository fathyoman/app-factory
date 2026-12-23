/* الدور مابيعلّقش: مهلة قصوى، تحرير مضمون، وقفل بيبطّل نفسه.
 *
 * فتحي (229772450): «بعتلها رسالة الشاشة علقت… وبيقول لي بيفكر وما بيجيبش نتيجة».
 *
 *   node ai-agent/turn-watchdog.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failures++; console.log('FAIL: ' + m); } };

/* ---- ١) المهلة في المدى اللي فتحي طلبه ---- */
const m = page.match(/var NV_TURN_MAX_MS=(\d+);/);
check(!!m, 'فيه مهلة قصوى معرّفة');
const ms = m ? Number(m[1]) : 0;
check(ms >= 30000 && ms <= 45000, 'المهلة بين ٣٠ و٤٥ ثانية (' + ms / 1000 + ' ث)');

/* ---- ٢) التحرير المضمون والووتش دوج ---- */
check(/function nvTurnForceUnlock\(/.test(page), 'فيه تحرير مضمون للقفل');
const unlock = page.slice(page.indexOf('function nvTurnForceUnlock('), page.indexOf('function nvTurnForceUnlock(') + 500);
check(/clearTimeout\(window\.__nvTurnTimer\)/.test(unlock), 'التحرير بيلغي الووتش دوج');
check(/novaSetBusy\(false\)/.test(unlock), 'والتحرير بيفتح القفل');
check(/nvTurnForceUnlock\('turn finished'\)/.test(page), 'ونهاية الدور بتحرر القفل');
check(/window\.__nvTurnTimer=setTimeout/.test(page), 'وفيه ووتش دوج بيشتغل مع بداية الدور');
check(/الطلب ده خد وقت أطول من اللازم/.test(page), 'والمهلة بتطلع رسالة واحدة واضحة');
check(/جرب تاني/.test(page), 'والرسالة بتقول له يجرب تاني');

/* ---- ٣) القفل بيبطّل نفسه: دور قديم مايقفلش الشات ---- */
const gStart = page.indexOf('  if(busy){\n    var _age=');
const gEnd = page.indexOf('  window.__nvTurnAt=Date.now();', gStart) + '  window.__nvTurnAt=Date.now();'.length;
const guardSrc = page.slice(gStart, gEnd);
check(/_age<NV_TURN_MAX_MS/.test(guardSrc), 'الحارس بيقارن عمر الدور بالمهلة');
check(/nvTurnForceUnlock\('stale lock'\)/.test(guardSrc), 'وبيفتح القفل القديم بدل ما يرفض الرسالة');

/* ---- ٤) سلوك الحارس فعلًا: دور جديد يمنع، ودور ميت يعدي ---- */
function runGuard(ageMs) {
  const box = { console, Date, Number, window: {}, nvLog: () => {}, NV_TURN_MAX_MS: ms, released: 0 };
  box.nvTurnForceUnlock = () => { box.released++; };
  vm.createContext(box);
  vm.runInContext('var busy=true;', box);
  const body = guardSrc.replace(/^  /gm, '');
  vm.runInContext('function attempt(){' + body + ' return "passed"; }', box);
  vm.runInContext('window.__nvTurnAt=' + (Date.now() - ageMs) + ';', box);
  const r = vm.runInContext('attempt()', box);
  return { passed: r === 'passed', released: box.released };
}
const fresh = runGuard(1000);
check(!fresh.passed, 'دور شغال دلوقتي → الرسالة التانية بتتساب (مفيش دورين)');
const dead = runGuard(ms + 5000);
check(dead.passed && dead.released === 1, 'دور عدّى المهلة → القفل بيتحرر والرسالة بتعدي');

console.log(failures ? 'FAILURES: ' + failures : 'كل التستات نجحت');
process.exit(failures ? 1 : 0);
