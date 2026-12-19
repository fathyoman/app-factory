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

/* ---- the bridge calls the JNI-backed shim, not a Python path ---- */
check(/NativeKemetone\.speak\(/.test(speak || ''), 'النداء على الجسر الأصلي');
check(!/kemetone.*fetch\(/i.test(speak || ''), 'ومفيش أي نداء شبكة في مسار الكلام');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
