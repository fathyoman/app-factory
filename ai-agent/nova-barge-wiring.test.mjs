/* توصيل المقاطعة الصوتية في الصفحة (barge-in).
 * الموديول نفسه (nova-barge.js) متستَّر لوحده؛ اللي بيتأكد هنا إن الصفحة فعلًا بتستخدمه:
 * كلمة مقاطعة وهي بتتكلم بتنفّذ، وأي جملة كاملة بتترمي، ووقف الصوت مش وقف الشات.
 * اللي مابيتأكدش منه: إن المايك على تليفون حقيقي بيسيب إشارة توصل للصفحة وهي بتتكلم — ده محتاج جهاز.
 * التشغيل: node ai-agent/nova-barge-wiring.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (cond, m) => (cond ? ok(m) : bad(m));

/* ---- الموديول محمّل في الصفحة، وقواعده زي ما هي ---- */
check(/<script src="nova-barge\.js"><\/script>/.test(page), 'nova-barge.js محمّل في الصفحة');
const ctx = vm.createContext({});
vm.runInContext(readFileSync(join(here, 'nova-barge.js'), 'utf8') + '\n;globalThis.__b=NovaBarge;', ctx);
const B = ctx.__b;
check(B.classify('استنى').act === 'stop', 'الموديول بيعرف «استنى»');
check(B.classify('استنى شوية على فكرة عايز أسألك حاجة تانية خالص').act === null,
  'الجملة الكاملة مش مقاطعة (صوت نوفا نفسه مايوقفش نفسه)');
check(B.effect('stop').keepChat === true, 'وقف الصوت مش وقف الشات');

/* ---- الدالة في الصفحة ---- */
function fn(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  const end = src.indexOf('\n}', start);
  return end < 0 ? null : src.slice(start, end + 2);
}
const handle = fn(page, 'nvBargeHandle');
check(!!handle, 'nvBargeHandle موجودة');
check(/NovaBarge\.classify\(/.test(handle || ''), 'بتستخدم المصنّف نفسه مش نسخة تانية');
check(/NovaBarge\.effect\(/.test(handle || ''), 'بتستخدم أثر الكلمة من الموديول');
check(/nvBargeStopVoice\(\)/.test(handle || ''), 'بتوقف الصوت');
check(/stopSpeech/.test(fn(page, 'nvBargeStopVoice') || ''), 'وقف الصوت بينده stopSpeech');
check(!/endLive\(/.test(handle || ''), 'مفيش قفل للشات في مسار المقاطعة');
check(!/liveSend\(/.test(handle || ''), 'كلمة المقاطعة مابتتبعتش كرسالة');
check(/nvBargeSpeaking\(\)/.test(handle || ''), 'بتحكم الأول إنها بتتكلم فعلًا');

/* ---- الوصل في مساري المايك ---- */
const voiceIdx = page.indexOf('window.__onVoice=function(text,conf){');
const voiceHead = page.slice(voiceIdx, voiceIdx + 400);
check(voiceIdx > 0 && /nvBargeHandle\(text\)/.test(voiceHead),
  '__onVoice (مسار أندرويد) بيعدي على المقاطعة قبل أي حاجة');
check(voiceHead.indexOf('nvBargeHandle') < voiceHead.indexOf("liveState!=='listening'"),
  'المقاطعة بتتحسب قبل بوابة وضع الاستماع');

const micIdx = page.indexOf("Mic.on('transcript'");
const micHead = page.slice(micIdx, micIdx + 500);
check(micIdx > 0 && /nvBargeHandle\(e\.text\)/.test(micHead), 'مسار Mic.on(transcript) كمان بيعدي عليها');
check(micHead.indexOf('nvBargeHandle') < micHead.indexOf('send()'),
  'المقاطعة بترجع قبل ما الرسالة تتبعت');

/* ---- بعد ما توقف، بيرجع يسمع ---- */
check(/setTimeout\(function\(\)\{try\{liveListen\(\)/.test(handle || ''), 'بعد المقاطعة بيرجع يسمع');

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
