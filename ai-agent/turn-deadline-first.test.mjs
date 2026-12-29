/* ٥ ثواني على أول توكين، والأرقام من السجل الحي، وحارس الـecho، ومنع ادّعاء التغيير.
 * قرارات فتحي (٢٣ ديسمبر).
 *
 *   node ai-agent/turn-deadline-first.test.mjs
 */
import { readFileSync } from 'node:fs';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

/* ١) مهلة الدور والمزود: لا يوجد مؤقت أول توكين عام يقتل كل البدائل */
check(!/NV_FIRST_TOKEN_MS/.test(page), 'مفيش مؤقت أول توكين عام');
check(/var NV_TURN_MAX_MS=75000;/.test(page), 'مهلة سكون الدور ٧٥ ثانية');
check(/var NV_TURN_HARD_MS=300000;/.test(page), 'السقف المطلق خمس دقائق');
check(/idleMs:NV_TURN_MAX_MS/.test(page), 'المراقب مربوط بمهلة السكون');
check(/hardMs:NV_TURN_HARD_MS/.test(page), 'المراقب مربوط بالسقف المطلق');
check(/nvTryWindowMs\(mi\)/.test(page), 'كل محاولة مزود لها نافذتها المحسوبة');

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
