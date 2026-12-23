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

/* ---- ٣) مفيش قفل على مسار الإرسال (فتحي: «الدنيا كانت ماشية قبل كده») ---- */
check(!/if\(busy\)\{\s*var _age/.test(page), 'مفيش حارس قفل بيوقف الإرسال');
check(!/send dropped: a turn is already running/.test(page), 'ومفيش رفض صامت للرسالة');
check(/onclick="send\('typed'\)"/.test(page), 'الزرار بيرسل على طول');
check(!/nvSendDebounced/.test(page), 'ومفيش debounce على مسار الإرسال');

console.log(failures ? 'FAILURES: ' + failures : 'كل التستات نجحت');
process.exit(failures ? 1 : 0);
