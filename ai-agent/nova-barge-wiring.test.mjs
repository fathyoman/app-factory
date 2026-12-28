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
const stopVoiceFn = fn(page, 'nvBargeStopVoice') || '';
check(/stopSpeech/.test(stopVoiceFn), 'وقف الصوت بينده stopSpeech');
check(!/if\(window\.Android&&Android\.stopSpeaking\)\{stopSpeech/.test(stopVoiceFn),
  'ومابيربطش الوقف بوجود Android.stopSpeaking (كان بيمنع وقف صوت Voice من غير الجسر)');
/* النسخة المختصرة كانت بتستبدل الدالة الكاملة وتمنع وقف Voice/الصوت المحلي */
check(!/window\.stopSpeech=function\(\)\{sqReset\(\);if\(window\.Android&&Android\.stopSpeaking\)\{Android\.stopSpeaking\(\);\}\};/.test(page),
  'مفيش نسخة مختصرة من stopSpeech بتستبدل الكاملة');
const fullStop = fn(page, 'stopSpeech') || '';
check(/Voice\.stop\('user'\)/.test(fullStop), 'stopSpeech الكاملة بتوقف طبقة Voice');
check(/NB\.srcs/.test(fullStop), 'وبتوقف بافر الصوت المحلي');
check(/Android\.stopSpeaking/.test(fullStop), 'وبتوقف صوت الموبايل');
check(/Voice\.release\('stop'\)/.test(fullStop), 'وبتفك قفل الصوت (engHold) عشان الحالة ترجع مش «بتتكلم»');
check(/clearTimeout\(speakWatch\)/.test(fullStop), 'وبتلغي مؤقت انتظار الصوت');
/* وقف الصوت مابيرميش لو طبقة مش جاهزة (NB قبل ما يتحمّل) */
{
  const calls = [];
  const run = new Function('window', 'Android', 'Voice', 'NB', fullStop + '\nreturn stopSpeech;');
  const android = { stopSpeaking: () => calls.push('android') };
  const voice = { stop: () => calls.push('voice'), release: (r) => calls.push('release:' + r) };
  const f = run({ sqReset: () => calls.push('sq'), Android: android, Voice: voice }, android, voice, undefined);
  let threw = null;
  try { f(); } catch (e) { threw = e; }
  check(threw === null, 'stopSpeech مابيرميش لو NB مش جاهز: ' + (threw && threw.message));
  check(calls.includes('android') && calls.includes('voice'), 'وبيسكت باقي الطبقات برضه: ' + JSON.stringify(calls));
  check(calls.includes('release:stop'), 'وبيفك القفل في نفس النداء: ' + JSON.stringify(calls));
}
check(!/endLive\(/.test(handle || ''), 'مفيش قفل للشات في مسار المقاطعة');
check(!/liveSend\(/.test(handle || ''), 'كلمة المقاطعة مابتتبعتش كرسالة');
check(/nvBargeSpeaking\(\)/.test(handle || ''), 'بتحكم الأول إنها بتتكلم فعلًا');
check(/if\(!String\(text\|\|''\)\.trim\(\)\)\{return false;\}/.test(handle || ''), 'ونص فاضي مابيتحسبش مقاطعة');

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
check(/eff\.stopTask/.test(handle || '') && /agStop\(\)/.test(handle || ''),
  '«غيّر» بتوقف المهمة الشغالة كمان، مش الصوت بس');
check((handle || '').indexOf('eff.stopTask') < (handle || '').indexOf('eff.say'),
  'وقف المهمة قبل أي كلام');

/* ---- النافذة: قصيرة، أثناء الكلام بس، وبتقفل أول ما يخلص ---- */
const win = fn(page, 'nvBargeWindowStart');
check(!!win, 'nvBargeWindowStart موجودة');
check(/__nvBargeTries>=40/.test(win || ''), 'في سقف صلب للنوافذ عشان مفيش مايك مالوش نهاية');
check(/__nvBargeStart/.test(win || '') && /45000/.test(win || ''), 'وفيه ميزانية زمنية (٤٥ ثانية) للإجابة الطويلة');
check(/window\.__nvBargeStart=Date\.now\(\)/.test(page), 'الميزانية بتبدأ أول ما الكلام يبدأ');
const winSrc = fn(page, 'nvBargeWindowStart') || '';
check(/__nvBargeMicFails/.test(winSrc) && /setTimeout\(nvBargeWindowStart,600\)/.test(winSrc),
  'لو المايك مفتحش بيجرّب ٣ مرات قبل ما يقف');
check(/DG\.add\('barge','mic-fail'\)/.test(winSrc), 'ولما يقف بيسجّل السبب في التشخيص');
check(/setCaption\(/.test(winSrc) && /مش راضي يفتح/.test(winSrc), 'وبيقول للمستخدم ليه المقاطعة مش شغالة');
check(/__nvBargeMicFails=0/.test(page) && /__nvBargeMicLogged=0/.test(page),
  'وكل إجابة جديدة بتصفّر عدّاد الفشل');

/* سلوكيًا: فشل المايك ٣ مرات بيوقف المحاولات وبيسجّل مرة واحدة */
{
  let opens = 0, dg = [], timers = 0;
  const sandbox = {
    window: { Mic: { isOpen: () => false, close: () => {} } }, liveOn: true, liveMuted: false, Date: Date,
    DG: { add: (k, v) => dg.push(k + ':' + v) },
    nvBargeOn: () => true,
    nvBargeSpeaking: () => true,
    micOpen: () => { opens++; return false; },
    setTimeout: () => { timers++; },
    Mic: { isOpen: () => false, close: () => {} },
  };
  const body = fn(page, 'nvBargeWindowStart');
  const caps = [];
  const run = new Function('window', 'DG', 'nvBargeOn', 'nvBargeSpeaking', 'micOpen', 'setTimeout', 'Mic', 'liveOn', 'liveMuted', 'setCaption',
    body + '\nreturn nvBargeWindowStart;');
  const start = run(sandbox.window, sandbox.DG, sandbox.nvBargeOn, sandbox.nvBargeSpeaking, sandbox.micOpen, sandbox.setTimeout, sandbox.Mic, true, false, (t) => caps.push(t));
  sandbox.caps = caps;
  for (let i = 0; i < 10; i++) { start(); }
  check(opens === 4, 'بيحاول ٤ مرات (أول مرة + ٣ إعادات) وبعدها يقف: ' + opens);
  check(timers === 3, 'والإعادات بتتجدول ٣ مرات بس: ' + timers);
  check(dg.length === 1 && /mic-fail/.test(dg[0]), 'وفي السجل سطر واحد بس: ' + JSON.stringify(dg));
  check(caps.length === 1 && /مش راضي يفتح/.test(caps[0]), 'والمستخدم بيشوف سبب واحد بس: ' + JSON.stringify(caps));
}
check(/nvBargeSpeaking\(\)\)\{nvBargeWindowStop/.test(winSrc || ''), 'لو الكلام خلص النافذة بتقفل');
check(/2500/.test(winSrc || ''), 'النافذة قصيرة (٢.٥ ثانية)');
check(!/45000|__nvBargeTries\\s*>=\\s*40/.test(winSrc || ''), 'نافذة المقاطعة تفضل شغالة طول ما نوفا بتتكلم، حتى بعد ٦٠ ثانية');
check(/!liveOn\|\|liveMuted/.test(winSrc || ''), 'مابتفتحش بره المحادثة ولا والمايك مكتوم');
const stopFn = fn(page, 'nvBargeWindowStop');
check(/Mic\.close\('barge-end'\)/.test(stopFn || ''), 'النافذة بتقفل المايك');
check(/liveState=s;dbg\(\);[\s\S]{0,200}?s==='speaking'[\s\S]{0,220}?nvBargeWindowStart/.test(page),
  'النافذة بتفتح لما يبدأ يتكلم');
check(/\}else\{nvBargeWindowStop\(\);window\.__nvBargeStart=0;\}/.test(page), 'وبتتقفل لما يخرج من الكلام');
check(/function endLive\(\)\{[\s\S]{0,120}?nvBargeWindowStop\(\)/.test(page), 'قفل المحادثة بيقفل النافذة');

/* ---- المفتاح: مقفول = مفيش أي أثر ---- */
const onFn = fn(page, 'nvBargeOn');
check(/aiBargeIn/.test(onFn || ''), 'المفتاح متخزن في aiBargeIn');
check(/!==\s*'0'/.test(onFn || ''), 'شغال افتراضيًا');
check(handle.indexOf('nvBargeOn()') >= 0 && handle.indexOf('nvBargeOn()') < handle.indexOf('nvBargeSpeaking()'),
  'المفتاح بيتفحص قبل أي منطق تاني');
check(/function nvBargeWindowStart\(\)\{[\s\S]{0,200}?if\(!nvBargeOn\(\)\)\{return;\}/.test(page),
  'المفتاح المقفول بيمنع فتح النافذة');
check(/window\.__nvBargeWin && !!\(window\.Voice/.test(page), 'المايك بيتفتح في نافذة المقاطعة بس');

/* ---- مفيش رسالة بتتبعت من صوت اتسمع أثناء الكلام ---- */
const bargeBlock = page.slice(page.indexOf('function nvBargeOn('), page.indexOf('function liveOrbTap('));
check(bargeBlock.length > 0 && !/liveSend\(|send\(\)/.test(bargeBlock), 'مفيش إرسال في مسار المقاطعة');

/* ---- المفتاح في الإعدادات، وشرحه بالسوري ---- */
check(/b\.id='nvBargeBtn'/.test(page), 'زرار المفتاح موجود');
check(/id='nvBargeRow'|id="nvBargeRow"/.test(page), 'صف المفتاح في الإعدادات');
check(/اقفل المفتاح ده/.test(page), 'الشرح بيقول له يقفل المفتاح لو حصلت مشكلة');
check(/«استنى»/.test(page), 'الشرح بيوري الكلمات اللي بتشتغل');
check(/'مقاطعة الكلام: شغالة'/.test(page) && /'مقاطعة الكلام: مقفولة'/.test(page), 'الزرار بيوري حالته');

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
