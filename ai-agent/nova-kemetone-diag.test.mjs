/* شاشة «صوت KemeTone»: تقرير حالة، وتنزيل، وزرار «جرّب». عرض وتشخيص بس — مفيش تغيير سلوك.
 *
 * القاعدة اللي الملف ده موجود عشانها: شاشة تشخيص بتقول «تمام» والملفات ناقصة أسوأ من مفيش شاشة.
 * فالتست بيدي دالة السطور حالة ملفات ناقصة ويتأكد إن أول سطر بيقول ناقص، وبيديها حالة جاهزة
 * ويتأكد إن كل سطر بيقول اللي حصل فعلًا (ONNX، ArzPhon، الاختبار الذاتي، العينة، AudioTrack).
 * وكمان بيتأكد إن الصفحة مالمستش ترتيب المحركات ولا ضافت مفتاح يقدّم حد: فتحي قال الصوت الحالي
 * عاجبه، فالشاشة دي مابتغيّرش اللي بيتكلم.
 *
 *   node ai-agent/nova-kemetone-diag.test.mjs
 */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const page = readFileSync(join(here, 'index.html'), 'utf8');
const java = readFileSync(join(repo, 'native-tts/KemetoneTts.java'), 'utf8');
const qaEngine = readFileSync(join(repo, 'qa/kemetone-engine/run.sh'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function fn(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  let depth = 0;
  const i = src.indexOf('{', start);
  for (let k = i; k < src.length; k++) {
    if (src[k] === '{') depth++;
    else if (src[k] === '}') { depth--; if (depth === 0) { return src.slice(start, k + 1); } }
  }
  return null;
}
function load(name, deps, helpers) {
  const src = fn(page, name);
  if (!src) return null;
  const pre = (helpers || []).map((h) => fn(page, h) || '').join('\n');
  const args = Object.keys(deps || {});
  const vals = args.map((a) => deps[a]);
  try { return new Function(...args, pre + '\n' + src + '\nreturn ' + name + ';')(...vals); } catch (e) { return null; }
}

/* ---------- ١) مفيش تغيير سلوك: الترتيب زي ما هو، ومفيش مفتاح بيقدّم حد ---------- */
const speak = fn(page, 'speakReply');
check(!!speak, 'speakReply موجودة');
check(!/kemetoneFirst/.test(page), 'مفيش مفتاح «KemeTone الأول» في الصفحة');
check(!/aiKemetoneFirst/.test(page), 'ولا مفتاح محفوظ بيقدّم KemeTone');
const arzAt = (speak || '').indexOf('NativeArz');
const ktAt = (speak || '').indexOf('NativeKemetone');
check(arzAt > 0 && ktAt > arzAt, 'ترتيب المحركات زي ما هو: tiny-voca قبل KemeTone');
check(/kemetoneOn\(\)/.test(speak || ''), 'والمفتاح العام للصوت المصري لسه هو الباب');
check(/NativeKemetone\.isReady\(\)/.test(speak || ''), 'ومايتكلمش غير لما يكون جاهز فعلًا');

/* ---------- ٢) شاشة الحالة: ناقص يبقى ناقص ---------- */
const lines = load('ktDiagLines', {}, ['ktMb']);
check(!!lines, 'ktDiagLines موجودة');
const missing = lines({
  ready: false, stage: 'failed', error: 'HTTP 404 for encoder_qdq.onnx', dir: '/data/tts/kemetone',
  downloaded: 0, totalBytes: 125390542,
  files: [
    { name: 'encoder_qdq.onnx', expected: 61873845, present: 0, ok: false },
    { name: 'dec_head_q.onnx', expected: 33774356, present: 0, ok: false },
    { name: 'dec_gen_q.onnx', expected: 29169973, present: 0, ok: false },
    { name: 'voice.npy', expected: 522368, present: 0, ok: false },
  ],
  onnx: false, arzPhon: { available: false, why: 'libarzphon not loaded' },
  selfTest: { ok: false, samples: -1 }, sampleGenerated: false,
  audioTrack: { written: -1, played: -1, ok: false, error: '' },
});
const missingText = missing.join('\n');
check(/^الحالة: ناقص/.test(missing[0]), 'أول سطر بيقول «ناقص» مش «جاهز»');
check(!/^الحالة: جاهز/.test(missing[0]), 'ومابيقولش جاهز والملفات مش موجودة');
check((missingText.match(/✗ /g) || []).length === 4, 'كل ملف ناقص بسطر ✗');
check(/encoder_qdq\.onnx: ناقص/.test(missingText), 'والملف بالاسم وبحجمه المتوقع');
check(/ناقص 4 ملف/.test(missingText), 'وبيقول عدد الناقص');
check(/ملفات ONNX: لسه ما اتفتحتش/.test(missingText), 'والـONNX مفتحش');
check(/ArzPhon\): مش متاح/.test(missingText), 'والنطق المصري مش متاح بسبب مكتوب');
check(/الاختبار الذاتي: ما نجحش/.test(missingText), 'والاختبار الذاتي ما نجحش');
check(/عينة صوت: ما اتولدتش/.test(missingText), 'ومفيش عينة اتولدت');
check(/AudioTrack: لسه ما اشتغلش/.test(missingText), 'والصوت لسه ما اشتغلش');
check(/آخر خطأ: HTTP 404/.test(missingText), 'والخطأ بالحرف');

const ready = lines({
  ready: true, stage: 'ready', error: '', dir: '/data/tts/kemetone',
  downloaded: 125390542, totalBytes: 125390542,
  files: [
    { name: 'encoder_qdq.onnx', expected: 61873845, present: 61873845, ok: true },
    { name: 'dec_head_q.onnx', expected: 33774356, present: 33774356, ok: true },
    { name: 'dec_gen_q.onnx', expected: 29169973, present: 29169973, ok: true },
    { name: 'voice.npy', expected: 522368, present: 522368, ok: true },
  ],
  onnx: true, arzPhon: { available: true, why: '' },
  selfTest: { ok: true, samples: 48000 }, sampleGenerated: true,
  audioTrack: { written: 48000, played: 48000, ok: true, error: '' },
});
const readyText = ready.join('\n');
check(/^الحالة: جاهز/.test(ready[0]), 'ولما يبقى جاهز بيقول جاهز');
check((readyText.match(/✓ /g) || []).length === 4, 'والملفات الأربعة موجودة');
check(/ملفات ONNX: اتفتحت/.test(readyText), 'والـONNX اتفتح');
check(/الاختبار الذاتي: نجح/.test(readyText), 'والاختبار الذاتي نجح');
check(/عينة صوت: اتولدت/.test(readyText), 'والعينة اتولدت');
check(/AudioTrack: شغّل للآخر/.test(readyText), 'والصوت شغّل للآخر');
check(!/ناقص/.test(readyText), 'ومفيش سطر بيقول ناقص وهو جاهز');

const half = lines({ ready: false, stage: 'download', files: [{ name: 'voice.npy', expected: 522368, present: 261184, ok: false }], downloaded: 261184, totalBytes: 125390542 });
check(/✗ voice\.npy: ناقص — 0\.3 ميجا من 0\.5 ميجا/.test(half.join('\n')), 'ونص الملف بيتعرض بحجمه الحالي والمتوقع');
check(/\(\d+%\)/.test(half.join('\n')), 'والنسبة المئوية بتظهر');

/* ---------- ٣) الأزرار والحالة ---------- */
for (const id of ['ktDlBtn', 'ktTestBtn', 'ktDiagBtn']) {
  check(page.indexOf('id="' + id + '"') > 0, 'في زرار ' + id + ' في الإعدادات');
}
check(/<label>صوت KemeTone<\/label>/.test(page), 'والقسم اسمه «صوت KemeTone»');
check(/ktDownload\(\)/.test(page) && /NativeKemetone\.prepare\(\)/.test(fn(page, 'ktDownload') || ''),
  'زرار التنزيل بيمشي على مسار prepare نفسه');
check(/setTimeout\(tick,1000\)/.test(fn(page, 'ktDownload') || ''), 'وبيقرا التقدم من status كل ثانية');
const sayTest = fn(page, 'ktSayTest') || '';
check(/NativeKemetone\.sayTest\(\)/.test(sayTest), 'وزرار «جرّب» بينده sayTest على الجسر');
check(/NativeKemetone\.prepare\(\)/.test(sayTest), 'وزرار «جرّب» بيجهّز ONNX قبل الاختبار لو المحرك idle');
check(/NativeKemetone\.isReady\(\)/.test(sayTest), 'وبيستنى الجاهزية الحقيقية قبل تشغيل العينة');
check(/st\.stage==='failed'/.test(sayTest), 'وبيظهر سبب فشل التجهيز بدل رسالة idle المضللة');
check(/Date\.now\(\)-started>=180000/.test(sayTest), 'وفيه مهلة محددة للتجهيز مع رسالة واضحة');
check(/window\.__onKemetoneTest=function/.test(page), 'وفي رد بيرجع من الجسر بالنتيجة');
const handler = page.slice(page.indexOf('window.__onKemetoneTest'), page.indexOf('window.__onKemetoneTest') + 700);
check(/if\(o\.ok\)/.test(handler) && /o\.error\|\|o\.line/.test(handler), 'والفشل بيتعرض بالخطأ بالحرف');
check(/setGuard\('صوت KemeTone',ktDiagInit\)/.test(page), 'والشاشة بتتقرا عند فتح الإعدادات');
const init = fn(page, 'ktDiagInit');
check(/__ktAutoLoadStarted/.test(init || '') && /fs.length!==4/.test(init || '') && /f.ok===true/.test(init || ''), 'فتح شاشة التشخيص يعيد تحميل ONNX تلقائيا عند وجود الملفات الأربعة');
check(/Date.now\(\)-started>=180000/.test(init || ''), 'التحميل التلقائي له مهلة ٣ دقائق');
check(/stage = \\\"starting\\\"/.test(java), 'prepare يعلن مرحلة starting قبل تشغيل خيط التحميل');

/* ---------- ٤) الجسر: الحقول اللي الشاشة بتقراها موجودة في الجافا ---------- */
for (const key of ['files', 'onnx', 'arzPhon', 'selfTest', 'sampleGenerated', 'audioTrack', 'downloaded', 'totalBytes', 'dir']) {
  check(new RegExp('o\\.put\\("' + key + '"').test(java), 'status() بيرجّع ' + key);
}
check(/@JavascriptInterface public void sayTest\(\)/.test(java), 'وفي sayTest على الجسر');
check(/SHORT_TEST_SENTENCE/.test(java), 'وبينطق جملة قصيرة مش الجملة الطويلة');
check(/window\.__onKemetoneTest/.test(java), 'والنتيجة بترجع للصفحة');
check(/playOk = framesPlayed >= framesWritten/.test(java), 'وAudioTrack بيتقاس: مكتوب مقابل متشغّل');
check(/selfTestSamples = probe\.length/.test(java), 'والاختبار الذاتي بيتسجل بعدد العيّنات');
check(!/setEnabled|requestPermissions|uses-permission/.test(java), 'ومفيش أي صلاحية جديدة في الجسر');

/* ---------- ٥) مصدر الملفات: المسار اللي في الكود هو اللي بيشتغل ---------- */
check(/ramy-ai-voice-7k3q\/kemetone-onnx/.test(java), 'مسار Hugging Face في الكود هو ramy-ai-voice-7k3q');
check(/ramy-ai-voice-7k3q\/kemetone-onnx/.test(qaEngine), 'ونفس المسار في فحص الـengine — يعني مش تخمين');
const sizes = [...java.matchAll(/new KemetoneDownload\.Item\("([\w.]+)",\s*(\d+)L/g)].map((m) => [m[1], Number(m[2])]);
check(sizes.length === 4, 'وأربع ملفات مثبتة بالحجم');
const sum = sizes.reduce((a, s) => a + s[1], 0);
check(sum > 120000000 && sum < 130000000, 'ومجموعهم حوالي ١٢٥ ميجا (' + sum + ' بايت)');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
