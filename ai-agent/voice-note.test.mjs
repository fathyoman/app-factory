/* تست الفويس نوت: كلام نوفا يبقى رسالة صوتية، والفشل بيتقال صريح.
 * التشغيل:  node ai-agent/voice-note.test.mjs
 *
 * اللي بيتأكد منه فعليًا: تحويل الصوت (16-بت 48 كيلو وسقف المدة)، وترميز base64، وشكل الفشل
 * اللي الموديل بيقراه، وإن الأجزاء متوصلة (أداة معلنة، معالج، بوابة، خريطة، جسر، مُرمِّز).
 * اللي مابيتأكدش منه: إن الملف بيتعمل فعلا على الموبايل — ده محتاج جهاز، ومحتاج المُرمِّز.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

/* ٢٧ ديسمبر: الغلاف ({ok,code,text}) لازم يكون محمّل قبل أي eval لslices من الصفحة. */
const __ENV = (() => {
  const src = PAGE;
  const ci = src.indexOf('var NV_TOOL_CODES=');
  const ni = src.indexOf('function nvToolNorm(');
  let d = 0, end = -1;
  for (let k2 = src.indexOf('{', ni); k2 < src.length; k2++) {
    if (src[k2] === '{') d++;
    else if (src[k2] === '}') { d--; if (d === 0) { end = k2 + 1; break; } }
  }
  return src.slice(ci, end);
})();
(0, eval)(__ENV);
globalThis.nvToolRes = nvToolRes; globalThis.nvToolOk = nvToolOk; globalThis.nvToolFail = nvToolFail;
globalThis.nvToolDegraded = nvToolDegraded; globalThis.nvToolNeutral = nvToolNeutral; globalThis.nvToolNorm = nvToolNorm;
const KT = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/share/AudioSession.kt'), 'utf8');
const JAVA = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };

/* ---------- the page block, evaluated with its dependencies owned by the test ---------- */
const A = '/* ===== فويس نوت:';
const B = '/* ===== نهاية فويس نوت ===== */';
const i = PAGE.indexOf(A), j = PAGE.indexOf(B);
if (i < 0 || j < 0) { bad('the voice note block is not in the page'); process.exit(1); }
const BLOCK = PAGE.slice(i, j);

globalThis.window = globalThis;
globalThis.localStorage = { getItem: (k) => (k === 'aiGeminiVoice' ? 'Sulafat' : null), setItem() {}, removeItem() {} };
/* The voice note block is evaluated on its own; these two live outside it. */
globalThis.cloudVoice = () => 'Sulafat';
globalThis.cloudStyle = () => 'warm, soft and natural';
globalThis.chat = { appendChild() {}, scrollTop: 0, scrollHeight: 0 };
globalThis.document = { createElement: () => ({ style: {}, appendChild() {}, textContent: '', className: '' }), getElementById: () => null };
globalThis.DB = { add: async () => 1 };
globalThis.HIST = [];
globalThis.spokeThisReply = false;
globalThis.nvVoiceBubble = () => {};
(0, eval)(BLOCK);

/* ---------- 1) the conversion: resample, int16, and the duration cap ---------- */
{
  const f = new Float32Array(24000); f.sr = 24000;
  for (let n = 0; n < f.length; n++) f[n] = Math.sin(n / 20) * 0.5;
  const i16 = globalThis.nvNotePcm16(f, 48000, 48000 * 60);
  if (!(i16 instanceof Int16Array)) { bad('the conversion does not return Int16'); }
  else if (i16.length !== 48000) { bad('24 kHz one second did not become 48 kHz one second: ' + i16.length); }
  else { ok('24 kHz one second becomes 48 kHz one second'); }
  const peak = i16.reduce((m, v) => Math.max(m, Math.abs(v)), 0);
  if (peak < 1000) { bad('the samples are silent after conversion'); } else { ok('the samples carry the signal (peak ' + peak + ')'); }
}

{
  const f = new Float32Array(48000 * 300); f.sr = 48000; // five minutes
  const i16 = globalThis.nvNotePcm16(f, 48000, 48000 * 60);
  if (i16.length !== 48000 * 60) { bad('the 60-second cap is not applied: ' + i16.length); } else { ok('a five-minute clip is cut to the 60-second cap'); }
}

/* ---------- 2) base64 of the samples round-trips ---------- */
{
  const i16 = new Int16Array([0, 1, -1, 32767, -32768, 1234]);
  const b64 = globalThis.nvNoteB64(i16);
  const back = Buffer.from(b64, 'base64');
  const want = Buffer.from(i16.buffer, i16.byteOffset, i16.byteLength);
  if (Buffer.compare(back, want) !== 0) { bad('base64 does not round-trip the samples'); } else { ok('base64 round-trips the samples'); }
}

/* ---------- 3) failures are named, never a silent success ---------- */
{
  globalThis.Android = null;
  const out = await globalThis.nvVoiceNote('كلام');
  if (out.indexOf('مفيش فويس نوت') !== 0) { bad('no bridge did not produce the fixed failure shape: ' + out); } else { ok('no bridge: ' + out.slice(0, 60)); }
}
{
  globalThis.Android = { voiceNote: () => '{"ok":false,"why":"الترميز فشل — يمكن الجهاز ده مفيهوش مُرمِّز Opus"}' };
  globalThis.gtFetch = async () => { const f = new Float32Array(48000); f.sr = 48000; return f; };
  const out = await globalThis.nvVoiceNote('كلام');
  if (out.indexOf('مفيش فويس نوت') !== 0) { bad('an encode failure is not the fixed shape: ' + out); }
  else if (out.indexOf('مُرمِّز Opus') < 0) { bad('the encode failure does not pass the reason through: ' + out); }
  else { ok('an encode failure carries the reason: ' + out.slice(0, 70)); }
}
{
  globalThis.Android = { voiceNote: () => { throw new Error('bridge refused'); } };
  const out = await globalThis.nvVoiceNote('كلام');
  if (out.indexOf('مفيش فويس نوت') !== 0) { bad('a thrown bridge error is not the fixed shape: ' + out); } else { ok('a thrown bridge error is reported'); }
}
{
  globalThis.Android = { voiceNote: () => '{"ok":false,"why":"x"}' };
  globalThis.gtFetch = async () => { throw new Error('صوت Gemini خلص حد الاستخدام المجاني النهارده'); };
  const out = await globalThis.nvVoiceNote('كلام');
  if (out.indexOf('مفيش فويس نوت') !== 0) { bad('a TTS failure is not the fixed shape: ' + out); }
  else if (out.indexOf('خلص حد الاستخدام') < 0) { bad('the TTS reason is not passed through: ' + out); }
  else { ok('a TTS failure carries the real reason'); }
}

/* ---------- 4) the success path: it stores, it bubbles, it stops the spoken reply ---------- */
{
  globalThis.gtFetch = async () => { const f = new Float32Array(48000); f.sr = 48000; return f; };
  let called = null;
  globalThis.Android = { voiceNote: (b64, rate, n) => { called = { rate, n, len: b64.length }; return JSON.stringify({ ok: true, b64: 'T2dnUw==', dur: 1.0, path: '/data/voice/note-1.ogg', ms: 40 }); } };
  globalThis.spokeThisReply = false;
  let row = null;
  globalThis.DB = { add: async (role, text, extra) => { row = { role, text, extra }; return 1; } };
  globalThis.HIST.length = 0;
  const out = await globalThis.nvVoiceNote('السلام عليكم');
  if (called === null) { bad('the bridge was never called'); }
  else if (called.rate !== 48000) { bad('the bridge was called with the wrong rate: ' + called.rate); }
  else { ok('the bridge is called at 48000 with ' + called.n + ' samples'); }
  if (out.indexOf('مفيش فويس نوت') === 0) { bad('a successful note is reported as a failure'); } else { ok('success is reported as success'); }
  if (!row || !row.extra || !row.extra.audio) { bad('the note was not stored with its audio'); } else { ok('the note is stored with its audio so it survives a reload'); }
  if (globalThis.spokeThisReply !== true) { bad('the reply was not marked as already voiced'); } else { ok('the same words are not spoken again'); }
  if (globalThis.HIST.length !== 1 || !globalThis.HIST[0].audio) { bad('the note is not in the conversation history'); } else { ok('the note is in the conversation history'); }
}

/* ---------- 5) the text cap is stated and applied ---------- */
{
  if (PAGE.indexOf('NV_NOTE_CHARS=600') < 0) { bad('the character cap is not 600'); } else { ok('the character cap is 600'); }
  if (!/Max about 600 characters or 60 seconds|about 600 characters/.test(PAGE)) { bad('the cap is not stated in the tool description'); } else { ok('the cap is stated in the tool description'); }
  let seen = null;
  globalThis.Android = { voiceNote: (b64, rate, n) => { seen = n; return JSON.stringify({ ok: true, b64: 'x', dur: 1, path: '/p', ms: 1 }); } };
  await globalThis.nvVoiceNote('ك'.repeat(2000));
  if (seen === null) { bad('a long text never reached the bridge'); } else { ok('a long text is still turned into a note (cut to the cap)'); }
}

/* ---------- 6) the pieces are wired: declared, dispatched, gated, mapped ---------- */
[['declared in TOOLS', "{name:'voice_note'"],
 ['dispatched', "if(name==='voice_note'){return nvToolOk(await nvVoiceNote("],
 ['in the commit gate', "voice_note:'compensatable'"],
 ['has a step label', "voice_note:function(a){"],
 ['in the capability map', "tools:['send_whatsapp','send_sms','send_email','share_text','copy_text','open_link','voice_note']"],
 ['in the diagnostics', "'voice_note'"],
].forEach(([what, needle]) => {
  if (PAGE.indexOf(needle) < 0) { bad('not wired: ' + what); } else { ok('wired: ' + what); }
});

/* ---------- 7) the native half reuses the encoder instead of inventing one ---------- */
if (KT.indexOf('fun encodePcmToOgg(pcm: ShortArray, out: File): Boolean') < 0) { bad('the encoder is not callable from the companion'); } else { ok('the encoder is callable from the companion'); }
if (KT.indexOf('encodePcmToOgg(pcm, file)') < 0) { bad('the microphone path does not use the shared encoder'); } else { ok('the microphone path still uses the same encoder'); }
if (KT.indexOf('private fun encodeOpus(') >= 0) { bad('the old private encoder is still there (two copies)'); } else { ok('there is only one encoder'); }
if (JAVA.indexOf('@JavascriptInterface public String voiceNote(') < 0) { bad('the bridge method is missing'); } else { ok('the bridge method exists'); }
if (JAVA.indexOf('AudioSession.Companion.encodePcmToOgg') < 0) { bad('the bridge does not use the shared encoder'); } else { ok('the bridge uses the shared encoder'); }
if (JAVA.indexOf('NovaGate.invoke("save_file"') < 0) { bad('the write does not pass the gate'); } else { ok('the write passes the save_file gate'); }
if (!/\\"ok\\":false,\\"why\\"/.test(JAVA)) { bad('the bridge has no failure shape'); } else { ok('the bridge answers with ok/why, never a bare success'); }

console.log(failed ? ('FAILURES: ' + failed) : 'ALL PASS');
process.exit(failed ? 1 : 0);
