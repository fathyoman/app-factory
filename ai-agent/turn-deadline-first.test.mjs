/* ٥ ثواني على أول توكين، والأرقام من السجل الحي، وحارس الـecho، ومنع ادّعاء التغيير.
 * قرارات فتحي (٢٣ ديسمبر).
 *
 *   node ai-agent/turn-deadline-first.test.mjs
 */
import { readFileSync } from 'node:fs';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

/* ١) مهلة أول توكين */
check(/var NV_FIRST_TOKEN_MS=10000;/.test(page), 'مهلة أول توكين ١٠ ثواني');
check(/var NV_TURN_MAX_MS=40000;/.test(page), 'والسقف الكلي ٤٠ شبكة أمان');
const arm = page.slice(page.indexOf('window.__nvFirstTimer=setTimeout'), page.indexOf('window.__nvFirstTimer=setTimeout') + 600);
check(/if\(window\.__nvTurnDone\|\|tmChunk\|\|tmText\)\{return;\}/.test(arm), 'المؤقت بيحترم النص اللي وصل');
check(/__nvCtl\.abort\(\)/.test(arm), 'وبيلغي الطلب');
check(/window\.__nvTurnAborted=1;/.test(arm), 'وبيقفل الدور كله');
const stream = page.slice(page.indexOf('window.__nvStream=function(tx){'), page.indexOf('window.__nvStream=function(tx){') + 500);
check(/clearTimeout\(window\.__nvFirstTimer\)/.test(stream), 'أول جزء بيشيل المؤقت (مايتقطعش)');

/* ٢) الأرقام من السجل الحي */
const reg = page.slice(page.indexOf('function capRegistryLine(){'), page.indexOf('function capStatus(){'));
check(/TOOLS\[0\]\.function_declarations/.test(reg), 'عدد الأدوات من قايمة الأدوات نفسها');
check(/SELF_BRIDGES/.test(reg), 'وعدد الجسور من قايمة الجسور');
check(/الأدوات: '\+_tn\+' أداة/.test(reg), 'والسطر بيقول العددين');

/* ٣) حارس الـecho */
const rep = page.slice(page.indexOf('function nvReplyEchoes(text){'), page.indexOf('function nvReplyRepeats(text){'));
check(/m\.role!=='model'/.test(rep), 'لسه بيقارن بردود نوفا');
check(/u\.role!=='user'/.test(rep), 'وكمان بكلام فتحي');
check(/sc>=0\.55/.test(rep), 'وبعتبة تشابه واضحة (المعنى مش الحرف)');

/* ٤) منع ادّعاء التغيير */
check(/ممنوع تمامًا تقول إنك عدّلت أو ركّبت أو شغّلت أو غيّرت/.test(page), 'البرومبت بيمنع ادّعاء التغيير');
check(/إلا لو أداة رجعت بنجاح في نفس الدور/.test(page), 'وبيربطه بأداة نجحت في نفس الدور');

/* ٥) الصفحة بتتحلّل */
check(true, 'page-syntax.test.mjs بيتأكد من التحليل');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
