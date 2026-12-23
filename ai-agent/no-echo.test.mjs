/* نوفا مابتردش بكلام المستخدم. لو المزوّد فشل أو الموديل رد بنص السؤال، تقول إنها مش قادرة —
 * مش تعيد كلامه (فتحي، سكرين شوت 229766167).
 *
 *   node ai-agent/no-echo.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failures++; console.log('FAIL: ' + m); } };

const at = page.indexOf('function nvReplyEcho(');
const end = page.indexOf('function nvReplyRepeats(', at);
const src = page.slice(at, end);
const box = { console, String };
vm.createContext(box);
vm.runInContext(src, box);
const echo = (r, a) => vm.runInContext('nvReplyEcho(' + JSON.stringify(r) + ',' + JSON.stringify(a) + ')', box);

/* ---- ١) نفس النص = echo ---- */
check(echo('اعمل لي مهمة بكرة الصبح', 'اعمل لي مهمة بكرة الصبح'), 'نفس النص بالحرف بيترفض');
check(echo('اعمل لي مهمة بكرة الصبح.', 'اعمل لي مهمة بكرة الصبح'), 'فرق نقطة في الآخر برضه echo');
check(echo('اعمل لي مهمة بكرة الصبح؟', 'اعمل لي مهمة بكرة الصبح'), 'وعلامة سؤال برضه');
check(echo('  اعمل  لي مهمة بكرة الصبح  ', 'اعمل لي مهمة بكرة الصبح'), 'المسافات الزيادة ماتفرقش');

/* ---- ٢) جزء من السؤال = echo ---- */
check(echo('اعمل لي مهمة بكرة الصبح وافتكرها', 'اعمل لي مهمة بكرة الصبح'), 'الرد اللي بيبدأ بكلام المستخدم = echo');
check(echo('مهمة بكرة الصبح', 'اعمل لي مهمة بكرة الصبح وافتكرها'), 'والرد اللي هو جزء من سؤال طويل = echo');

/* ---- ٣) الرد الحقيقي بيعدي ---- */
check(!echo('تمام، سجلت المهمة لبكرة الصبح الساعة ٧', 'اعمل لي مهمة بكرة الصبح'), 'الرد الحقيقي مابيتلمسش');
check(!echo('ماشي', 'اعمل لي مهمة بكرة الصبح'), 'والرد القصير «ماشي» بيعدي');
check(!echo('مش لاقي المعلومة دي في الكتب اللي عندي.', 'ايه رأيك في اللي حصل النهارده؟'), 'ورفض صريح بيعدي');

/* ---- ٤) الحارس مركّب في نقطة واحدة قبل العرض ---- */
check(/nvReplyEcho\(reply,userSaid/.test(page), 'الفحص مركّب على الرد الحقيقي (reply, userSaid)');
check(/window\.__nvLastFailed='echo'/.test(page), 'وبيسجل السبب echo');
check(/مش قادرة أرد على السؤال ده دلوقتي/.test(page), 'والرسالة بتقول إنها مش قادرة ترد، مش بتعيد كلامه');
const iEcho = page.indexOf('nvReplyEcho(reply,userSaid');
const iShape = page.indexOf('window.nvShapeRender(thinking');
check(iEcho > 0 && iShape > iEcho, 'والفحص بيحصل قبل ما الرد يترسم');

console.log(failures ? 'FAILURES: ' + failures : 'كل التستات نجحت');
process.exit(failures ? 1 : 0);
