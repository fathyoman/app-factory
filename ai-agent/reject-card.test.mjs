/* كارت الرفض: كارت حقيقي في المسار فوق مربع التحديث، أربع أزرار، وتقرير كامل بينسخ.
 * والتنزيل بالحجم مش بالشبكة: الصغير بينزل على الداتا، والكبير بس بيتوقف أو بيسأل.
 * والفحص الدوري خفيف وبيتخطى والشاشة مقفولة.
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

/* ٤) التنزيل بالحجم مش بالشبكة: التحديث الصغير بينزل على الداتا، والكبير بس هو اللي بيتوقف.
      (٢٤ ديسمبر: القاعدة القديمة كانت بتمنع أي تحديث على الداتا، فتحديث ٥٦٨ كيلو اترفض.) */
check(/nvOnMobile\(\)/.test(page) && /navigator\.connection/.test(page), 'مفيش قراءة لنوع الشبكة');
check(/info\.size>NV_DL_BIG&&nvOnMobile\(\)/.test(page), 'شرط التحديث مش مربوط بالحجم');
check(!/مش هنزّل على الداتا/.test(page), 'لسه بيقول للمستخدم إنه مش بينزّل على الداتا');
check(/var NV_DL_BIG=100\*1024\*1024/.test(page), 'مفيش رقم واحد واضح للحد (١٠٠ ميجا)');

/* ٥) الفحص الدوري خفيف وبيتخطى والشاشة مقفولة. */
check(/setInterval\(/.test(page) && /12\*60\*1000/.test(page), 'مفيش فحص دوري كل ١٢ دقيقة');
check(/if\(document\.hidden\)return;/.test(page), 'الفحص الدوري بيشتغل والشاشة مقفولة');
check(!/wakeLock/.test(page), 'فيه wake lock في الفحص');

/* ٦) النسخة معروفة من مكان واحد، والأقدم بتتجاهل بهدوء (٢٤ ديسمبر: VC صفر كان بيتخطى الشرط،
      فحزمة أقدم من النسخة اتفحصت واترفضت كأنها مكسورة، وكل محاولة كانت تضيف كارت). */
check(/function nvVc\(\)\{/.test(page), 'مفيش دالة واحدة للنسخة');
check(/Android\.appVersion/.test(page) && /NOVA-BUILD vc=/.test(page), 'nvVc مش بتجرّب الجسر والختم');
check(/var meta=JSON\.parse\(m\[1\]\),VC=nvVc\(\);/.test(page), 'مسار التنزيل مش بيستخدم nvVc');
check(!/throw new Error\('التحديث مش مناسب/.test(page), 'لسه بيرمي استثناء على حزمة أقدم بدل ما يتجاهلها');
/* ٢٤ ديسمبر: القرار اتصلّح — الأقدم من التطبيق بتشتغل، والأحدث بس اللي بتتجاهل بصمت. */
check(/if\(!nvOtaBaseOk\(meta\.base,meta\.minNative,VC\)\)\{[\s\S]{0,600}?return;\s*\}/.test(page), 'قرار التوافق مش من دالة nvOtaBaseOk، أو الفرع مش بيقف');
check(/var VC=nvVc\(\);\s*\n\s*if\(!VC\)\{return;\}/.test(page), 'الفحص التلقائي مش بيتأكد إن النسخة معروفة');

/* ٧) كارت واحد لكل نسخة، بعدد المحاولات. */
check(/var old=document\.getElementById\('rejectCard'\);/.test(page), 'الكارت القديم مش بيتشال');
check(/المحاولة رقم/.test(page), 'عدد المحاولات مش مكتوب');

/* ٨) انتهاء الوقت مش «مكسورة» — التفاصيل تحت. */
/* ٢٦ ديسمبر: الميزانية بقت ٦٠ ثانية + إعادة ١٢٠، والمسار بقى عبر nvFullGate (حالة timeout)
   بدل شرط inline كان معتمد على علم بيضيع. */
check(/probeMs:60000/.test(page) && /probeRetryMs:120000/.test(page), 'ميزانية الفحص مش ٦٠ + إعادة ١٢٠');
check(/timeout:true/.test(page), 'انتهاء الوقت مش معلَّم كحالة لوحده');
check(/function nvFullGate\(rep\)/.test(page) && /if\(nvFullGate\(_full\)==='timeout'\)\{/.test(page), 'مسار انتهاء الوقت مش منفصل عن مسار العيب');
check(/rep\.timeout=true/.test(page), 'العلم timeout مش بينتقل لنتيجة الفحص');
check(!/النسخة ما خلصتش فحص التشغيل في/.test(page), 'لسه بيقول «ما خلصتش» بصيغة العيب');

/* ٩) خانة الست ساعات في التخزين، وسطر «لقيت نسخة جديدة» مرة لكل نسخة، والمسار اليدوي بيستخدم nvVc. */
check(/function nvAutoOtaAt\(\)/.test(page) && /localStorage\.getItem\('nvAutoAt'\)/.test(page), 'وقت آخر فحص لسه في الذاكرة');
check(!/NV_AUTOOTA_AT/.test(page), 'لسه فيه متغيّر ذاكرة للخانة');
check(/nvAutoSaid/.test(page), 'سطر «لقيت نسخة جديدة» مش مقيّد بنسخة');
check(/var VC=nvVc\(\),info=null/.test(page), 'المسار اليدوي (nvOtaShow) لسه بيقرا __nvVC مباشرة');

/* ١٠) زرار العين: مفيش تنقّل من غير كلام، والحالة بتبان قبل الدوس. */
const seeAt = page.indexOf('function seeTog(){');
const seeEnd = page.indexOf('try{seeSync();}catch(e){}', seeAt);
const seeBlock = seeAt > 0 && seeEnd > seeAt ? page.slice(seeAt, seeEnd) : '';
check(seeBlock.length > 0, 'بلوك seeTog مش موجود');
check(/nvSeeA11y\(\)/.test(seeBlock), 'seeTog مش بتقرا حالة الخدمة قبل ما تدوس');
check(seeBlock.indexOf('محتاجة تفعيل خدمة نوفا') > 0 && seeBlock.indexOf('محتاجة تفعيل خدمة نوفا') < seeBlock.indexOf('seeWithMeOpenSettings'),
  'الكلام مش قبل فتح صفحة الإعدادات');
check(!/location\.|location\.href|open\(/.test(seeBlock), 'فيه تنقّل من الصفحة نفسها');
check(/a11y===false/.test(page) && /SEE\.a11y/.test(page), 'حالة الخدمة مش بتترسم على الزرار');
check(/s\.a11y/.test(page), 'الصفحة مش بتقرا a11y من الجسر');
check(/if\(SEE\.pending\)/.test(page), 'مفيش متابعة بعد الرجوع من الإعدادات');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
