/* Wiring for the Egyptian voice (KemeTone) in the page: it is a second engine that is only used
 * when the model is actually loaded, and the Jordanian voice stays the fallback.
 *
 * The rule this file exists for: the Egyptian branch must never swallow a reply when the model is
 * missing or the call throws — a silent branch here means Nova stops talking, which is worse than
 * talking in the wrong accent.
 *
 *   node ai-agent/nova-kemetone-voice.test.mjs
 */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function fn(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  const end = src.indexOf('\n}', start);
  return end < 0 ? null : src.slice(start, end + 2);
}

const speak = fn(page, 'speakReply');
check(!!speak, 'speakReply موجودة');

/* ---- the Egyptian branch exists, and it is gated ---- */
check(/NativeKemetone/.test(speak || ''), 'speakReply بتحاول الصوت المصري');
check(/kemetoneOn\(\)/.test(speak || ''), 'والباب بيتفتح بالمفتاح مش بالصدفة');
check(/NativeKemetone\.isReady\(\)/.test(speak || ''), 'ومابتستخدمهوش غير لما يكون جاهز فعلًا');
const kWait = fn(page, 'nvKemetoneLoadThenSpeak');
check(/NativeKemetone\.status\(\)/.test(kWait || '') && /الصوت المصري مش جاهز/.test(kWait || '') && /addStep/.test(kWait || '') && /nvKemetoneLoadThenSpeak/.test(speak || ''), 'عدم جاهزية KemeTone بيعرض stage/error للمستخدم قبل الـfallback');

/* ---- order: Egyptian first, Jordanian right after as the fallback ---- */
const kem = (speak || '').indexOf('NativeKemetone');
const jordan = (speak || '').indexOf('NativeTts');
check(kem > 0 && jordan > kem, 'المصري قبل الأردني، والأردني لسه موجود بعده');
check(/catch\(e\)\{addStep\('الصوت المصري فشل/.test(speak || ''),
  'ولو الصوت المصري رمى، بيقول كده ويكمّل للأردني مش بيسكت');

/* ---- the completion callback releases the speaking hold ---- */
const done = page.slice(page.indexOf('window.__onKemetoneDone='), page.indexOf('window.__onKemetoneDone=') + 600);
check(/Voice\.release\('engine'\)/.test(done), 'نهاية الصوت بتفك قفل المحرك');
check(/clearTimeout\(speakWatch\)/.test(done), 'وبتلغي مؤقت الانتظار');
check(/liveListen\(\)/.test(done), 'وبترجع تسمع في المحادثة المباشرة');

/* ---- the Egyptian voice is the offline default now: the switch is on unless it was turned off ---- */
const toggle = fn(page, 'kemetoneOn');
check(!!toggle && /v===null\?true:v==='1'/.test(toggle),
  'المفتاح شغال افتراضيًا، ومقفول لو المستخدم قفله');
check(/function kemetoneTone\(/.test(page) && /function kemetonePushTone\(/.test(page),
  'نبرة الصوت المصري بتتبعت للجافا من الصفحة');
check(/NativeKemetone\.setSettings/.test(page), 'الصفحة بتستخدم setSettings على الجسر');

/* ---- the tone is editable from the panel, with the engine's own bounds ---- */
for (const id of ['ktSpeed', 'ktShelf', 'ktHighPass', 'ktPeak']) {
  check(page.indexOf('id="' + id + '"') > 0, 'في خانة ' + id + ' في الإعدادات');
}
check(/var KT_TONE=\{speed:\{min:0\.6,max:1\.2/.test(page), 'حدود السرعة 0.6-1.2 زي المحرك');
check(/shelfDb:\{min:-12,max:0/.test(page) && /highPassHz:\{min:20,max:200/.test(page)
  && /targetPeak:\{min:0\.3,max:0\.99/.test(page), 'وحدود التلاتة التانية زي المحرك');
const clean = fn(page, 'ktClean');
check(/!isFinite\(n\)/.test(clean) && /n<b\.min\|\|n>b\.max/.test(clean),
  'القيم الغلط (NaN أو نص أو برّه المدى) بترفض مش بتتحفظ');
check(/delete t\[key\]/.test(fn(page, 'ktSave')), 'والقيمة المرفوضة بتتشال فيرجع الافتراضي');
check(/localStorage\.removeItem\('aiKemetoneTone'\)/.test(fn(page, 'kemetoneToneReset')),
  'وفي زر يرجّع الافتراضي');
/* ---- the phone's own proof: writes, reads back, checks the header, shows measured numbers ---- */
check(/function kemetoneProve\(/.test(page) && /NativeKemetone\.proveVoice/.test(page),
  'في زر بيسجّل إثبات الصوت من الجسر');
check(/window\.__onKemetoneProof=function/.test(page), 'وفي رد بيرجع من الجسر بالأرقام');
const proofHandler = page.slice(page.indexOf('window.__onKemetoneProof'), page.indexOf('window.__onKemetoneProof') + 700);
check(/o\.numbers/.test(proofHandler) && /n\.clipped/.test(proofHandler) && /n\.maxJump/.test(proofHandler),
  'الأرقام المعروضة هي اللي جاية من الملف (dc/peak/clipping/jump)');
check(/if\(!o\.ok\)/.test(proofHandler), 'والفشل بيتقال صريح مش بيتعرض كنجاح');
check(/function kemetoneProofsDelete\(/.test(page) && /deleteProofs/.test(page), 'وفي زر مسح للتسجيلات');
check(!/upload/i.test(proofHandler), 'مفيش رفع تلقائي في مسار الإثبات');

check(page.indexOf('kemetoneToneRender();kemetonePushTone();') > 0,
  'وبتتبعت للمحرك عند فتح الإعدادات');
check(page.indexOf('ktPitch') < 0 && page.indexOf('kemetonePitch') < 0 && !/pitch/i.test(fn(page, 'kemetoneToneRender')),
  'مفيش إعداد طبقة صوت وهمي — المحرك مش بيدعمه');

/* ---- the bridge calls the JNI-backed shim, not a Python path ---- */
check(/NativeKemetone\.speak\(/.test(speak || ''), 'النداء على الجسر الأصلي');
check(/nvKemetoneLoadThenSpeak/.test(speak || '') && /NativeKemetone\.prepare\(\)/.test(fn(page, 'nvKemetoneLoadThenSpeak') || ''), 'أول نطق يجهّز KemeTone وينتظر تحميله قبل اختيار fallback');
const stop = fn(page, 'stopSpeech');
check(/NativeArz\.stop\(\)/.test(stop || '') && /NativeKemetone\.stop\(\)/.test(stop || ''), 'إيقاف الكلام بيوقف محركي الصوت المصري كمان');
check(!/kemetone.*fetch\(/i.test(speak || ''), 'ومفيش أي نداء شبكة في مسار الكلام');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
