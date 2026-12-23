/* المهلة بتلغي الطلب فعلًا، والسطر الداخلي مابيظهرش للمستخدم.
 *
 * فتحي (سكرين شوت 230070699): الرد وصل بعد ٧٣ ثانية، وفيه «بذلت 2 موديل قبل ما أرد».
 *
 *   node ai-agent/turn-deadline.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failures++; console.log('FAIL: ' + m); } };

/* ---- ١) المهلة معرّفة وبالرقم المطلوب ---- */
const m = page.match(/var NV_TURN_MAX_MS=(\d+);/);
check(!!m, 'المهلة معرّفة (كانت undefined بعد الرجوع)');
check(m && Number(m[1]) >= 30000 && Number(m[1]) <= 45000, 'وبين ٣٠ و٤٥ ثانية (' + (m ? m[1] / 1000 : '?') + ')');

/* ---- ٢) المهلة بتلغي الطلب نفسه ---- */
check(/new AbortController\(\)/.test(page), 'فيه AbortController للدور');
check(/if\(__nvCtl\)\{try\{__nvCtl\.abort\(\);\}catch\(e\)\{\}\}/.test(page), 'وفيه نقطة إلغاء واحدة على الكونترولر');
check(/__nvCtl\.abort\(\)/.test(page), 'والإلغاء بينادي abort() على الطلب');
check(/nvAskProvider\(nvPlan\[pi\],__nvCtl\)/.test(page), 'والإشارة بتتبعت مع الطلب نفسه (مش بس رسالة)');
const wd = page.slice(page.indexOf('window.__nvTurnTimer=setTimeout'), page.indexOf('window.__nvTurnTimer=setTimeout') + 600);
check(/__nvCtl\.abort\(\)/.test(wd), 'والمؤقت بينادي الإلغاء لما الوقت يخلص');
check(/window\.__nvTurnDone=1;/.test(wd), 'وبيقفل نفسه عشان ما يتنفذش بعد ما الرد يوصل');
check(/window\.__nvTurnDone=0;/.test(page), 'والعلم بيتصفّر مع كل دور');

/* ---- ٣) السطر الداخلي اتشال من العرض ---- */
check(!/addStep\('بدّلت '/.test(page), '«بدّلت N موديل» مابقاش يتقال للمستخدم');
check(/rotated '\+__rot\+' models/.test(page), 'وبقى في لوج التشخيص');

console.log(failures ? 'FAILURES: ' + failures : 'كل التستات نجحت');
process.exit(failures ? 1 : 0);
