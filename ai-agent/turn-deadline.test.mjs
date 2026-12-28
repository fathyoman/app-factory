/* المهلة بتقفل الدور كله: بعد الـabort مفيش repair، مفيش محلي، مفيش أي نداء تاني — رسالة واحدة.
 * المراجعة لقت إن الدور كان بيكمل دقيقة كمان بعد المهلة (repairAsk ٢٠ ثانية + localAnswer ٧٥).
 *
 *   node ai-agent/turn-deadline.test.mjs
 */
import { readFileSync } from 'node:fs';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

/* ١) المهلة نفسها */
check(/var NV_TURN_MAX_MS=40000;/.test(page), 'المهلة ٤٠ ثانية');
check(/var NV_TURN_GUARD=nvTurnGuard\(330000\);/.test(page), 'الحارس الخارجي أطول من سقف الخمس دقائق بهامش ٣٠ ثانية');
check(/function nvTurnAborted\(\)\{return !!window\.__nvTurnAborted;\}/.test(page), 'فيه فحص للمهلة');

/* ٢) المؤقت بيحط العلم قبل ما يلغي */
/* ٢٤ ديسمبر: المهلة بقت على السكون، فبين المؤقت والقطع فيه فحص __nvLastByteAt وإعادة تسليح. */
/* ٢٦ ديسمبر: الإغلاق نفسه بقى دالة nvTurnClose بيناديها المراقب (nvTurnWatchdog) — مش مستني
   الوعد بتاع المزوّد يفتح، عشان مزوّد مابيحترمش الإلغاء مايسيبش «بيفكر» مفتوح للأبد. */
const wdStart = page.indexOf('var nvTurnClose=function(reason,kept){');
check(wdStart > 0, 'دالة إغلاق الدور مش موجودة');
const wd = page.slice(wdStart, page.indexOf('window.__nvStream=', wdStart));
check(/window\.__nvTurnAborted=1;/.test(wd), 'المؤقت بيحط علم الإلغاء');
check(/__nvCtl\.abort\(\)/.test(wd), 'وبيلغي الطلب فعلًا');
check(/thinking\.classList\.remove\('think'\)/.test(wd), 'وبيقفل «بيفكر» بنفسه');
check(/nvTurnFailText\(reason/.test(wd), 'وبيكتب رسالة الفشل بالسبب');
check(/await nvKeepPartialReply\('watchdog'\)/.test(wd), 'بيستنى حفظ الرد الجزئي قبل إغلاق الدور');
check(/novaSetBusy\(false\)/.test(wd), 'وبيفك الانشغال');

/* ٣) بعد النداء: رسالة واحدة والدور بيقفل */
/* ٢٤ ديسمبر (فتحي): «بدل ما أدوس، خليه هو يحاول لوحده». المهلة مابقاش ليها رسالة واحدة
   بتستنى ضغطة: محاولة تانية تلقائية، وبعدها رسالة بتقول إنها كانت محاولتين وبتقول السبب. */
check(/if\(nvTurnAborted\(\)&&reply===null\)\{/.test(page), 'فيه مسار لانتهاء الدور');
/* ٢٦ ديسمبر: الرسالة بقت «حاولت مرتين على كل مزود» بدل «الرد ما وصلش بعد محاولتين»، ومفيش طلب إعادة. */
/* ٢٦ ديسمبر: العدد بقى حقيقي (nvTrySummary) مش «مرتين» مكتوبة. */
check(/nvTrySummary\(/.test(page), 'رسالة الفشل النهائي مش بتحسب عدد المحاولات الحقيقي');
check(!/حاولت مرتين على كل مزود/.test(page), 'لسه فيه رقم ثابت «مرتين» في الرسالة');
check(!/ابعت تاني/.test(page), 'رسالة الفشل مابتطلبش من المستخدم يبعت تاني');
check(/function nvTurnWatchdog\(o\)\{/.test(page) && /onRetry:function\(\)\{/.test(page), 'فيه إعادة محاولة تلقائية (المراقب)');
/* v159 (فتحي): السقف بقى ٥ دقايق بالرقم، لأن الأدوار اللي فيها أدوات مسموح تطول. */
check(/var NV_TURN_HARD_MS=300000;/.test(page), 'وفيه سقف مطلق للدور كله (٥ دقايق)');
check(!/الرد اتأخر — ابعت تاني\./.test(page), 'لسه رسالة المهلة القديمة');

/* ٤) مفيش نداء تاني بعد المهلة */
const repairAt = page.indexOf("lastErr!=='__nvConsent'&&lastErr!=='__nvDeadline'&&!nvTurnAborted()&&!OFF.on&&!window.__nvRepairTried");
check(repairAt > 0, 'repairAsk مقفول بعد المهلة');
const localAt = page.indexOf("lastErr!=='__nvConsent'&&lastErr!=='__nvDeadline'&&!nvTurnAborted()&&!OFF.on&&window.NovaBrain");
check(localAt > 0, 'والموديل المحلي مقفول بعد المهلة');

/* ٥) العلم بيتصفّر مع كل دور */
check(/window\.__nvTurnDone=0;\s*\n\s*window\.__nvTurnAborted=0;/.test(page), 'العلم بيتصفّر مع بداية الدور');

/* ٦) الدوسة اللي بتتبلع بتتسجل */
check(/press dropped: second tap inside 500ms/.test(page), 'الدوسة المبلوعة بتتسجل في التشخيص');
/* الرسالة القديمة اتشالت مع التسليم (٢٤ ديسمبر): بقى فيه سطر «turn refused after handoff» لما
   التسليم نفسه ما ينجحش، وهو الحالة اللي لسه بتترفض فعلًا. */
check(/turn refused after handoff/.test(page), 'والدور المرفوض كمان');

/* ٧) تنفيذ: الحارس بيمنع دورين، وبيفك لوحده */
const gsrc = page.slice(page.indexOf('function nvTurnGuard(ms){'), page.indexOf('var NV_TURN_GUARD=nvTurnGuard('));
const g = new Function(gsrc + '\nreturn nvTurnGuard;')()(60);
check(g.enter() === true && g.enter() === false, 'دور واحد بس في نفس الوقت');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
