/* «بيفكر» ما تظهرش والمحرك مش محمّل ومفيش موديل — الحالة اللي شافها فتحي على ١٤٤٨.
 *   node ai-agent/brain-no-model-honest.test.mjs
 */
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

const guardAt = page.indexOf('مفيش موديل محمّل على الموبايل');
const bubbleAt = page.indexOf("addMsg('bot','بيفكر')");
check(guardAt > 0, 'في نص صريح لما مفيش موديل محمّل');
check(guardAt < bubbleAt, 'النص بييجي قبل فقاعة «بيفكر» مش بعدها');
const guard = page.slice(Math.max(0, guardAt - 300), guardAt + 600);
check(guard.includes('offlineTextTurn()'), 'الحارس مربوط بالوضع بدون نت');
check(guard.includes('fileBytes'), 'الحارس بيسأل عن ملف الموديل نفسه');
check(guard.includes('openSettings()'), 'وفيه طريق للقايمة (شاشة الإعدادات)');
check(page.includes('مفيش موديل محمّل على الموبايل — اختار موديل من قايمة الموديلات'), 'النص بيقول للمستخدم يعمل إيه');

/* ١) تحميل المحرك لوحده أول ما التطبيق يفتح. */
const autoAt = page.indexOf('function nvAutoLoadBrain(');
check(autoAt > 0, 'في دالة تحميل تلقائي للمحرك');
const auto = page.slice(autoAt, autoAt + 1600);
check(auto.includes('loadTest()'), 'بتنادي تحميل المحرك فعلًا');
check(auto.includes("indexOf('LOADING')"), 'بتستنى لو المحرك بيحمّل بدل ما تكرر');
check(auto.includes('attempt<1'), 'محاولة تانية واحدة بس عند الفشل');
check(auto.includes('الموديل مش قادر يفتح'), 'وبعدها بتقول السبب الحقيقي على الشاشة');
check(auto.includes('tickN>90'), 'العدّاد بيقف بعد حد أقصى بدل ما يلف للأبد');
check(/DOMContentLoaded/.test(page.slice(autoAt - 400, autoAt + 2200)), 'بتشتغل مع فتح التطبيق');

if (failed) { console.log('\n' + failed + ' فحص فشل'); process.exit(1); }
console.log('\nكل الفحوص نجحت');
