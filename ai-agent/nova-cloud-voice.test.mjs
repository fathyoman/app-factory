/* One cloud voice, one tone, every cloud path.
 *
 * Fathy heard Sulafat with a calm, warm tone and said that is the voice Nova should use. The risk
 * this file guards against is drift: the tone living in one path (it used to be a hardcoded English
 * string in the interactions call only) while the voice note and the live call kept something else,
 * so Nova sounds like one person in a reply and someone else in a voice note.
 *
 *   node ai-agent/nova-cloud-voice.test.mjs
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

function fn(name) {
  const start = page.indexOf('function ' + name + '(');
  if (start < 0) { return ''; }
  const end = page.indexOf('\n}', start);
  return end < 0 ? '' : page.slice(start, end + 2);
}

/* ---- the pinned defaults ---- */
check(/var NOVA_VOICE='Sulafat'/.test(page), 'الصوت الافتراضي Sulafat');
check(/var NOVA_STYLE='[^']*warm[^']*'/.test(page), 'النبرة الافتراضية ناعمة دافية مكتوبة');

/* ---- one reader for both, so nothing can drift ---- */
const cv = fn('cloudVoice');
const cs = fn('cloudStyle');
check(/localStorage\.getItem\('aiGeminiVoice'\)\|\|'Sulafat'/.test(cv), 'cloudVoice() بيقرا الإعداد ويرجع لـSulafat');
check(/localStorage\.getItem\('aiGeminiStyle'\)\|\|'warm/.test(cs), 'cloudStyle() بيقرا الإعداد ويرجع للنبرة الافتراضية');

/* ---- no path may keep its own voice default ---- */
check(page.indexOf("localStorage.getItem('aiGeminiVoice')||'Achernar'") < 0,
  'مفيش مسار لسه بيرجع لـAchernar من نفسه');
check(page.indexOf("||'Aoede'") < 0, 'المكالمة المباشرة مبقتش تاخد Aoede');

/* ---- every cloud path goes through them ---- */
const paths = {
  'gSpeak': fn('gSpeak'),
  'nvVoiceNote (الفويس نوت)': fn('nvVoiceNote'),
};
/* gtFetch takes the voice as an argument, so the check is on its callers: every one has to pass the
   same reader, or one path keeps a voice of its own. */
const calls = [...page.matchAll(/gtFetch\(([^;]{0,200})/g)].map((m) => m[1]).filter((a) => !a.startsWith('text,voice)'));
/* gSpeak passes its own local, which it took from cloudVoice() at the top: same reader, one hop. */
const missing = calls.filter((a) => a.indexOf('cloudVoice()') < 0 && !/^parts\[/.test(a));
check(calls.length > 0 && missing.length === 0,
  'كل نداءات gtFetch بتبعت cloudVoice() (' + calls.length + ' نداء)');
for (const [name, src] of Object.entries(paths)) {
  check(/cloudVoice\(\)/.test(src), name + ' بياخد الصوت من cloudVoice()');
}
check(/style:cloudStyle\(\)/.test(page), 'الرد العادي بيبعت النبرة من cloudStyle()');
check(/cloudStyle\(\)\+': '\+text/.test(page), 'مسار 2.5 الاحتياطي بياخد النبرة كمان');
/* The live call is transcription-only: it carries no Gemini voice and no Gemini tone (spec 3/5). */
check(!/var vn=cloudVoice\(\)/.test(page), 'المكالمة المباشرة مش بتاخد صوت جيميني');
check(!/اتكلمي بصوت هادي ناعم دافي/.test(page), 'المكالمة المباشرة مش فيها تعليمات نبرة جيميني');

/* ---- the settings can change both, and the old default is replaced once ---- */
check(/id="geminiStyle"/.test(page), 'في خانة نبرة في الإعدادات');
check(/localStorage\.setItem\('aiGeminiStyle'/.test(page), 'الخانة بتحفظ');
check(/aiVoiceSeedSulafat/.test(page), 'الصوت الجديد بيتثبّت مرة واحدة على الأجهزة القديمة');

/* ---- offline stays exactly as it was ---- */
/* KemeTone is gone from the app: the three tiny-voca voices replaced it, so the old KemeTone
   toggle is a stub that never turns on, and the on-device voice is the only offline path. */
check(/function kemetoneOn\(\)\{return false;\}/.test(page),
  'KemeTone اتشال — الدالة بقت stub بترجع false');
check(/window\.NativeTts/.test(fn('speakReply')), 'الصوت الأردني لسه fallback في speakReply');
check(/Android\.speak\(/.test(fn('speakReply')), 'صوت الموبايل لسه آخر ملاذ');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
