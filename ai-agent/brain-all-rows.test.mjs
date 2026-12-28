/* صفوف الـ٥٧ موديل: نفس شكل صفوف التلاتة المثبتين، والمفتاح بيشغّل مش بيرمي رسالة.
 *   node ai-agent/brain-all-rows.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { return ''; }
  let i = page.indexOf('{', at), d = 0;
  for (; i < page.length; i++) { if (page[i] === '{') { d++; } else if (page[i] === '}') { d--; if (d === 0) { i++; break; } } }
  return page.slice(at, i);
}

const state = { installed: false, chosen: false };
const calls = [];
const sb = {
  console, JSON, String, Number, Object, RegExp, Date, window: {},
  catState: () => ({ ok: true, installed: state.installed, chosen: state.chosen }),
  catRaw: (id) => ({ id, name: 'M ' + id, vendor: 'V', download: {} }),
  catRun: (id) => calls.push('run:' + id),
  catDownload: (id) => calls.push('dl:' + id),
  catMsg: (id, m) => calls.push('msg:' + id + ':' + m.slice(0, 20)),
  setTimeout: (f) => { f(); },
  nvCatProve: (id) => calls.push('prove:' + id),
  /* ٢٧ ديسمبر: «المختار» بقى aiBrainTier (قيمة واحدة) مش catalogCheck.chosen من الجسر. */
  localStorage: { _v: {}, getItem(k) { return this._v[k] === undefined ? null : this._v[k]; }, setItem(k, v) { this._v[k] = String(v); }, removeItem(k) { delete this._v[k]; } },
};
vm.createContext(sb);
/* ٢٧ ديسمبر: «المختار» بقى من aiBrainTier (nvBrainCatOn)، فالهيلبرز لازم في الساندبوكس. */
for (const f of ['nvBrainSel', 'nvBrainCatOn', 'nvCatCacheGet', 'nvCatCacheWarm', 'nvCatCanAsk', 'brainAllRow', 'brainAllPick']) {
  const src = fnSource(f);
  check(src.length > 0, 'الدالة ' + f + ' موجودة');
  vm.runInContext(src, sb);
}

const row = (over) => Object.assign({
  id: 'gemma-3-270m', name: 'Gemma 3 270M', vendor: 'Google', sizeLabel: '241 ميجا',
  ramLabel: '1.1 جيجا', needDiskLabel: '290 ميجا', verdictKind: 'fits', verdictLabel: 'ينفع على جهازك دلوقتي',
  verdictWhy: 'الرام والمساحة كفاية دلوقتي.', installed: false, hasVision: false, mmproj: false,
}, over || {});

/* نفس شكل صف التلاتة: .row + .rt + .sw */
let html = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(/class="row"/.test(html), 'الصف بنفس كلاس صف التلاتة (.row)');
check(/<div class="rt">/.test(html), 'ونفس الحاوية (.rt)');
check(/<span class="sw/.test(html), 'وفيه مفتاح (.sw) زي التلاتة');
check(/onclick="brainAllPick\('gemma-3-270m'\)"/.test(html), 'والمفتاح بيشغّل الموديل ده');
check(/241 ميجا/.test(html) && /1\.1 جيجا/.test(html) && /290 ميجا/.test(html), 'وفيه الحجم والرام والمساحة');

/* «شغال دلوقتي» على الشغال بس */
state.installed = true; state.chosen = true;
sb.localStorage._v.aiBrainTier = 'cat:gemma-3-270m';
html = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(/شغال دلوقتي/.test(html), 'المختار الشغال مكتوب عليه «شغال دلوقتي»');
check(/sw on/.test(html), 'والمفتاح مولّع');
/* الجسر لسه بيقول chosen — الشاشة مش بتصدّقه، والمفتاح بيقفل مع إن الاختيار اتشال. */
state.chosen = false;
sb.localStorage._v.aiBrainTier = '4b';
html = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(!/شغال دلوقتي/.test(html), 'وغير الشغال مافيهوش «شغال دلوقتي»');

/* السلوك: متزل → تنزيل، متزل → تشغيل، صور → سبب */
state.installed = false; state.chosen = false; calls.length = 0;
vm.runInContext('brainAllPick("x1")', sb);
check(calls[0] === 'dl:x1', 'متزل: المفتاح بينزّل');
check(vm.runInContext('window.__nvRunAfterDl', sb) === 'x1', 'وبيسجّل إنه يشغّله بعد التنزيل');

state.installed = true; calls.length = 0;
vm.runInContext('brainAllPick("x2")', sb);
check(calls[0] === 'run:x2', 'متزل: المفتاح بيشغّل على طول');
/* ٢٧ ديسمبر ١١:٤٣ — الدوسة مابقتش تشغّل استدلال تلقائي (كان بينادي offlineJob بعد ٤٠٠ مللي
   وده اللي خلّى التبديل تقيل على التليفون). التجربة بقت زرار «جرّب» صريح. */
check(calls.indexOf('prove:x2') < 0, 'الدوسة لسه بتجرّب الموديل لوحدها (استدلال تلقائي)');

calls.length = 0;
/* منزّلش: الدوسة على موديل صور لازم تنزّل، مش تشغّل. */
state.installed = false; state.chosen = false;
sb.catRaw = (id) => ({ id, name: 'M', vendor: 'V', download: { mmproj: { bytes: 1 } } });
vm.runInContext(fnSource('brainAllPick'), sb);
vm.runInContext('brainAllPick("vis")', sb);
/* ٢٩ ديسمبر: موديل الصور بينزل ملفه النصي (المحرك بيشغّله)، وملف الصور مش مدعوم — الرسالة تقول الحد. */
check(/^msg:vis:/.test(calls[0] || ''), 'موديل الصور: بيقول إن الصور مش هتشتغل');
check(/الملف النصي/.test(calls[0] || ''), 'والرسالة بتقول إن اللي بينزل هو الملف النصي');
check(calls.indexOf('dl:vis') >= 0, 'ومع كده بينزّل الملف النصي بدل ما يرفض');

/* صف مقفول (موديل صور): بيقول السبب، والدوسة بتوصل للسبب مش بتسكت */
const lockedHtml = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row({ mmproj: { bytes: 1 }, hasVision: true }) }));
check(/ملف الصور/.test(lockedHtml), 'صف موديل الصور بيقول السبب على السطر');
check(/onclick="brainAllPick/.test(lockedHtml), 'والصف المقفول لسه بينادي brainAllPick عشان يقول السبب');

/* حالة التنزيل الحقيقية: «بينزّل» من الجسر بس، والفشل بيقول سببه */
/* ٢٦ ديسمبر: النسبة لوحدها مابقاش بيتعرض — الأرقام من haveBytes/expectedBytes.
   اللي بيبعت percent بس (جسر قديم) بياخد «بيتنزّل» من غير نسبة وهمية. */
sb.brainB = () => ({ statusJson: () => JSON.stringify({ state: 'DOWNLOADING', percent: 42 }) });
state.installed = false; state.chosen = true;
sb.localStorage._v.aiBrainTier = 'cat:gemma-3-270m'; /* المختار من التخزين مش من الجسر */
let liveHtml = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(/بينزّل/.test(liveHtml), 'الصف بيقول إنه بينزّل');
check(!/42٪/.test(liveHtml), 'ومابيعرضش نسبة من غير أرقام بايت');
sb.brainB = () => ({ statusJson: () => JSON.stringify({ state: 'FAILED', reason: 'الحجم مش مطابق' }) });
liveHtml = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(/فشل: الحجم مش مطابق/.test(liveHtml), 'ولما يفشل بيقول السبب');
sb.brainB = () => ({ statusJson: () => JSON.stringify({ state: 'ABSENT' }) });
liveHtml = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(!/بينزّل/.test(liveHtml), 'ومفيش «بينزّل» من غير تنزيل شغال');

/* اللون من اللياقة على الجهاز، والحكم المكتوب بيفضل */
const cGreen = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(/border-right:4px solid #059669/.test(cGreen), 'اللي ينفع = أخضر');
const cOrange = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row({ verdictKind: 'needs-ram' }) }));
check(/#b45309/.test(cOrange), 'اللي على الحد = برتقالي');
const cRed = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row({ verdictKind: 'never' }) }));
check(/#b91c1c/.test(cRed), 'اللي مش هيشتغل = أحمر');
const cBlue = vm.runInContext('brainAllRow(__r,true)', Object.assign(sb, { __r: row() }));
check(/#2563eb/.test(cBlue), 'الأضعف = أزرق');

/* الأزرق: مجموعة، مش صف واحد — والسبب مكتوب بالكلام */
check(/ينفع بس أضعف من اللي جهازك يقدر عليه/.test(cBlue), 'الصف الأزرق بيقول سببه بالكلام');
const notWeak = vm.runInContext('brainAllRow(__r,false)', Object.assign(sb, { __r: row() }));
check(!/أضعف من اللي جهازك/.test(notWeak), 'والصف العادي مافيهوش السطر ده');
check(/_fitMax/.test(page.slice(page.indexOf('function brainAllRender'), page.indexOf('function brainAllRender') + 1700)),
  'الأزرق بيتحسب من أعلى موديل ينفع، مش من ترتيب الصفوف');

/* بعد التنزيل الناجح بيكمّل ويشغّل */
const _doneAt=page.indexOf('window.__onBrainDone');
const _doneEnd=page.indexOf('};',_doneAt);
check(/__nvRunAfterDl/.test(page.slice(_doneAt,_doneEnd)), 'نهاية التنزيل بتشغّل الموديل اللي كان مستني');

console.log(failed === 0 ? 'PASS: كل التستات عدّت' : 'FAIL: ' + failed + ' تست فشل');
process.exit(failed === 0 ? 0 : 1);

/* ---- ٢٦ ديسمبر: مكان الرسالة + شريط التقدّم بأرقام حقيقية ---- */
state.installed = false; state.chosen = false;
let h = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(/data-catmsg="gemma-3-270m"/.test(h), 'الصف فيه [data-catmsg] — الرفض بيبان مش بيتبلع');
check(/id="catMsg-gemma-3-270m"/.test(h), 'والصف فيه #catMsg-<id>');

state.chosen = true;
sb.brainB = () => ({ statusJson: () => JSON.stringify({ state: 'DOWNLOADING', haveBytes: 320 * 1048576, expectedBytes: 1100 * 1048576, percent: 12 }) });
sb.nvMb = (b) => { const n = Number(b) || 0; return n >= 1073741824 ? (n / 1073741824).toFixed(1) + ' جيجا' : Math.round(n / 1048576) + ' ميجا'; };
h = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(/بينزّل 320 ميجا من 1\.1 جيجا/.test(h), 'الشريط بيقول نزّل كام من كام بوحدة واحدة');
check(!/جيجا ميجا/.test(h), 'فيه وحدة مكررة في النص');
check(/فاضل 780 ميجا/.test(h), 'والشريط بيقول فاضل كام');
check(/width:29%/.test(h), 'وعرض الشريط محسوب من الأرقام (٢٩٪)');
/* نسخة ١٣٥٤ مش بتبعت البايتات: نسبة الجسر نفسه، ومفيش رقم بايتات مخترع */
sb.brainB = () => ({ statusJson: () => JSON.stringify({ state: 'DOWNLOADING', percent: 29, expectedBytes: 1153433600 }) });
h = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(/29٪ من 1\.1 جيجا/.test(h), 'من غير بايتات: بيعرض نسبة الجسر مع الحجم المتوقع');
check(/النسبة من الجسر/.test(h), 'وبيقول إن النسبة من الجسر مش مقاسة بايتات');
check(!/فاضل/.test(h), 'ومابيدّعيش إنه عارف فاضل كام');

/* الرسالة بتفضل بعد إعادة الرسم: بتترسم من الحالة مش من الـDOM */
sb.__catMsgStore = { 'gemma-3-270m': 'شغال: تمام يا فتحي' };
h = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(/شغال: تمام يا فتحي/.test(h), 'نتيجة الاختبار بتترسم من الحالة بعد catRefresh');

sb.brainB = () => ({ statusJson: () => JSON.stringify({ state: 'DOWNLOADING', haveBytes: 5 * 1048576, expectedBytes: 0 }) });
h = vm.runInContext('brainAllRow(__r)', Object.assign(sb, { __r: row() }));
check(/حجمه المتوقع مش معروف/.test(h), 'من غير حجم متوقع: بيقول كده صريح');
check(!/width:\d+%/.test(h), 'ومن غير حجم متوقع مفيش نسبة وهمية');

if (failed) { console.log('FAILURES: ' + failed); process.exit(1); }
console.log('كل التستات نجحت');
