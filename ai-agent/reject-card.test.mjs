/* كارت الرفض: كارت حقيقي في المسار فوق مربع التحديث، أربع أزرار، وتقرير كامل بينسخ.
 * وعيب تاني: مفيش تنزيل على داتا الموبايل، والفحص الدوري خفيف وبيتخطى والشاشة مقفولة.
 *
 *   node ai-agent/reject-card.test.mjs
 */
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

/* ١) كارت مش سطر: كلاس card، ومتحط قبل مربع التحديث. */
check(/card\.className='card'/.test(page), 'كارت الرفض مش كارت حقيقي');
check(/insertBefore\(card,host\)/.test(page), 'الكارت مش فوق مربع التحديث');
check(!/d\.innerHTML='<div class="box">/.test(page.slice(page.indexOf('function nvRejectChoice'), page.indexOf('function nvRejectChoice') + 400)), 'لسه بيبني أوفرلاي قديم');

/* ٢) أربع أزرار بالاسم. */
['احذف', 'سيبها', 'ثبّت على كل حال', 'تقرير'].forEach(t =>
  check(page.includes("mk('" + t + "'"), 'زرار «' + t + '» مش موجود في الكارت'));

/* ٣) التقرير فيه كل اللي طلبه، ومفيش قص بـ«…» في قايمة الدوال الناقصة. */
const rep = page.slice(page.indexOf('function nvRejectReport'), page.indexOf('function nvRejectChoice'));
['ver:', 'seq:', 'base:', 'minNative:', 'size:', 'sha256:', 'path:', 'سبب الرفض', 'الدوال الناقصة كاملة', 'الطريقة:', 'versionCode'].forEach(k =>
  check(rep.includes(k), 'التقرير ناقص: ' + k));
check(!/الدوال الناقصة كاملة[^\n]*…/.test(rep), 'قايمة الدوال الناقصة بتتقص بـ«…»');
check(/Android\.copyText/.test(page), 'التقرير مش بيتنسخ للـclipboard');
check(/اتنسخ التقرير/.test(page), 'مفيش تأكيد «اتنسخ»');

/* ٤) مفيش تنزيل على داتا الموبايل. */
check(/navigator\.connection/.test(page), 'مفيش قراءة لنوع الشبكة');
check(/مش هنزّل على الداتا/.test(page), 'مفيش رسالة تشرح إنه مش بينزّل على الداتا');

/* ٥) الفحص الدوري خفيف وبيتخطى والشاشة مقفولة. */
check(/setInterval\(/.test(page) && /12\*60\*1000/.test(page), 'مفيش فحص دوري كل ١٢ دقيقة');
check(/if\(document\.hidden\)return;/.test(page), 'الفحص الدوري بيشتغل والشاشة مقفولة');
check(!/wakeLock/.test(page), 'فيه wake lock في الفحص');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
