// Test: when a TTS chunk never arrives, the rest of the reply is handed to the phone's own voice.
// While that voice is speaking, the utterance must still count as open, because the mic layer asks
// Voice.isSpeaking() before it opens the mic (Mic.setSpeakCheck, index.html line ~2689). If the
// utterance is closed when the tail starts, the mic reopens over the last words and the phone's
// voice stops mid-sentence, which is the "end of the sentence gets eaten" complaint.
//
// Run: node ai-agent/tts-tail-hold.test.mjs [path/to/index.html]
import fs from 'node:fs';
import vm from 'node:vm';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const HTML = process.argv[2] || process.env.HTML_PATH || path.join(HERE, 'index.html');
const html = fs.readFileSync(HTML, 'utf8');
const voiceLayer = fs.readFileSync(path.join(HERE, 'voice-layer.js'), 'utf8');

function extract(name) {
  const re = new RegExp('(?:^|\\n)(?:async )?function ' + name + '\\s*\\(', 'g');
  const m = re.exec(html);
  if (!m) { throw new Error('not found in index.html: ' + name); }
  let i = html.indexOf('{', m.index + m[0].length - 1);
  let depth = 0;
  const start = i;
  for (; i < html.length; i++) {
    const c = html[i];
    if (c === '{') { depth++; } else if (c === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return html.slice(m.index + 1, i);
}

const FNS = ['nbClean', 'nbSplit', 'gtChunks', 'gtHd', 'gtB64All', 'gtPcmOne', 'gtPcmAll', 'gtPcm',
  'gtPost', 'gtFetch', 'gSpeak', 'nbPlay', 'nbEnsure', 'nbReady', 'gkey', 'cleanKey', 'gtFriendly', 'engHold',
  'cloudVoice', 'cloudStyle'];

// window.__onSpeakDone is an assignment, not a declaration; slice it out by brace matching.
function extractAssign(name) {
  const head = 'window.' + name + '=function';
  /* التعيين الحقيقي بيبدأ في أول السطر. فيه نسخة تانية جوه vppHook (قياس مسارات الصوت) مزيّحة
     بمسافتين، وindexOf كان بيمسكها الأول فيرجّع الغلاف بدل الهاندلر الحقيقي. */
  const at = html.indexOf('\n' + head);
  if (at < 0) { throw new Error('not found in index.html: ' + head); }
  const start = at + 1;
  let i = html.indexOf('{', start);
  let depth = 0;
  for (; i < html.length; i++) {
    const c = html[i];
    if (c === '{') { depth++; } else if (c === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return head + html.slice(start + head.length, i);
}

const rec = { requests: [], scheduled: [], ctxTime: 0, steps: [] };
const RATE = 24000;
const SEC_PER_CHAR = 0.075;

function wav(seconds) {
  const n = Math.round(RATE * seconds);
  const buf = Buffer.alloc(44 + n * 2);
  buf.write('RIFF', 0); buf.writeUInt32LE(36 + n * 2, 4); buf.write('WAVE', 8);
  buf.write('fmt ', 12); buf.writeUInt32LE(16, 16); buf.writeUInt16LE(1, 20); buf.writeUInt16LE(1, 22);
  buf.writeUInt32LE(RATE, 24); buf.writeUInt32LE(RATE * 2, 28); buf.writeUInt16LE(2, 32); buf.writeUInt16LE(16, 34);
  buf.write('data', 36); buf.writeUInt32LE(n * 2, 40);
  for (let i = 0; i < n; i++) { buf.writeInt16LE(Math.round(8000 * Math.sin(i / 7)), 44 + i * 2); }
  return buf;
}

const realFetch = async (url, opts) => {
  const body = JSON.parse(opts.body);
  let text = '';
  if (body.input && body.input[0] && body.input[0].content) {
    text = body.input[0].content.filter(c => c.type === 'text').map(c => c.text).join('');
  } else if (body.contents) {
    text = body.contents[0].parts.map(p => p.text).join('');
  }
  rec.requests.push({ url, chars: text.length, text });
  const b64 = wav(SEC_PER_CHAR * text.length).toString('base64');
  const j = { candidates: [{ content: { parts: [{ inlineData: { mimeType: 'audio/L16;rate=' + RATE, data: b64 } }] } }] };
  return { ok: true, status: 200, json: async () => j, text: async () => JSON.stringify(j) };
};

class FakeCtx {
  constructor() { this.state = 'running'; this.destination = {}; this.sampleRate = 48000; this.baseLatency = 0.01; this.outputLatency = 0.01; }
  get currentTime() { return rec.ctxTime; }
  resume() { return Promise.resolve(); }
  createGain() { return { gain: { value: 1 }, connect() { } }; }
  createBuffer(ch, len, sr) {
    const d = new Float32Array(len);
    return { _len: len, _sr: sr, numberOfChannels: ch, duration: len / sr, getChannelData: () => d };
  }
  createBufferSource() {
    const src = {
      buffer: null, onended: null, connect() { }, stopped: false,
      start(t) { rec.scheduled.push({ len: src.buffer._len, sr: src.buffer._sr, dur: src.buffer.duration, at: t, src }); },
      stop() { src.stopped = true; }
    };
    return src;
  }
}

const store = { geminiKey: 'k'.repeat(30), aiGeminiVoice: 'Achernar' };
const sandbox = {
  console, setTimeout, clearTimeout, setInterval, clearInterval, Promise, JSON, Math, Date, String, Number,
  Uint8Array, Float32Array, DataView, Int16Array, ArrayBuffer, atob, btoa, Buffer,
  fetch: realFetch, AbortController, AudioContext: FakeCtx,
  navigator: { onLine: true },
  localStorage: { getItem: k => (k in store ? store[k] : null), setItem: (k, v) => { store[k] = String(v); }, removeItem: k => { delete store[k]; } },
  document: { getElementById: () => null },
  addStep: t => { rec.steps.push(String(t)); }, dbg: () => { }, DG: { add: () => { } },
};
sandbox.Android = { speak: () => { }, speakNatural: () => { }, stopSpeaking: () => { } };
sandbox.window = sandbox;
sandbox.globalThis = sandbox;
sandbox.NB = { ready: false, busy: false, sess: null, voice: null, ctx: null, gen: 0, srcs: [], endT: 0, t0: 0, total: 0 };
sandbox.GT = { err: '', ms: 0, model: '', ok: 0 };
sandbox.speakWatch = null;
sandbox.nbSkip = false;
// page state the real __onSpeakDone reads; all falsy here, so only its release path runs
sandbox.ttsOn = false; sandbox.sqActive = false; sandbox.liveOn = false; sandbox.wakeOn = false;
sandbox.__onSpeakDone = () => { rec.done = (rec.done || 0) + 1; };
sandbox.__onSpeakStart = () => { rec.started = (rec.started || 0) + 1; };

const ctx = vm.createContext(sandbox);
vm.runInContext(FNS.map(extract).join('\n'), ctx, { filename: 'extracted.js' });
vm.runInContext(voiceLayer, ctx, { filename: 'voice-layer.js' });
// The bridge reports completion through the page's own handler, which is what releases the hold.
vm.runInContext(extractAssign('__onSpeakDone'), ctx, { filename: 'onspeakdone.js' });
const S = sandbox;
S.NB.ctx = new FakeCtx();
{
  const realDone = S.__onSpeakDone;
  S.__onSpeakDone = function () { rec.done = (rec.done || 0) + 1; return realDone.apply(this, arguments); };
}

const REPLY = 'أهلا يا فتحي، بص، الحكاية بسيطة خالص: الصوت بيتقسم أجزاء، أول جزء مية وعشرة حرف، والباقي بيتطلب بعده. عايزك تسمع آخر كلمة كاملة';
const TAIL = 'عايزك تسمع آخر كلمة كاملة';

// ---- one spoken reply where every chunk after the first fails ----
rec.requests.length = 0; rec.scheduled.length = 0; rec.steps.length = 0; rec.done = 0;
const spoke = { text: '', at: undefined, lastEnd: 0, speakingAtStart: null, speakingAfter100ms: null, doneAtStart: null };

S.Android.speak = t => {
  spoke.text = String(t);
  spoke.at = rec.ctxTime;
  spoke.lastEnd = rec.scheduled.reduce((a, x) => Math.max(a, x.at + x.dur), 0);
  // The question this test exists for, asked at the exact moment the phone voice starts.
  spoke.speakingAtStart = S.Voice.isSpeaking();
  spoke.doneAtStart = rec.done || 0;
};

let call = 0;
S.fetch = async (url, opts) => {
  const n = call++;
  const text = JSON.parse(opts.body).input[0].content[0].text;
  if (n >= 1) { rec.requests.push({ chars: text.length, text, failed: true }); throw new Error('http 503 overloaded'); }
  return realFetch(url, opts);
};

S.NB.gen = 0; S.NB.t0 = 0; S.NB.total = 0; S.NB.endT = 0; rec.ctxTime = 0;
const clock = setInterval(() => { rec.ctxTime += 0.05; }, 5);
try { await S.gSpeak(REPLY); } catch (e) { /* first-chunk failure is a different path */ }
const t0 = Date.now();
const need = rec.scheduled.reduce((a, x) => Math.max(a, x.at + x.dur), 0) + 0.6;
while (rec.ctxTime < need && Date.now() - t0 < 6000) { await new Promise(r => setTimeout(r, 20)); }
while (spoke.at === undefined && Date.now() - t0 < 6000) { await new Promise(r => setTimeout(r, 20)); }
if (spoke.at !== undefined) {
  await new Promise(r => setTimeout(r, 60));
  spoke.speakingAfter100ms = S.Voice.isSpeaking();
}
// The bridge reports completion through __onSpeakDone (MainActivity speakDone), which releases.
if (spoke.at !== undefined) { S.__onSpeakDone(); }
await new Promise(r => setTimeout(r, 50));
clearInterval(clock);
const speakingAfterDone = S.Voice.isSpeaking();

let bad = 0;
function check(name, cond, detail) {
  if (cond) { console.log('PASS ' + name + ': ' + detail); }
  else { bad++; console.log('FAIL ' + name + ': ' + detail); }
}

check('the tail is handed to the phone voice',
  spoke.text.indexOf(TAIL) >= 0,
  JSON.stringify(spoke.text.slice(-50)));

check('the phone voice starts after the queued audio has drained',
  spoke.at !== undefined && spoke.at >= spoke.lastEnd - 0.05,
  'tail at t=' + (spoke.at === undefined ? 'n/a' : spoke.at.toFixed(2)) + 's, queued audio ends at ' + spoke.lastEnd.toFixed(2) + 's');

check('the utterance is still open when the phone voice starts the tail',
  spoke.speakingAtStart === true,
  'Voice.isSpeaking() at the moment Android.speak was called = ' + spoke.speakingAtStart + ' (true expected, so the mic layer cannot open the mic over the tail)');

check('the utterance is still open while the tail is being spoken',
  spoke.speakingAfter100ms === true,
  'Voice.isSpeaking() 60ms into the tail = ' + spoke.speakingAfter100ms);

check('the turn is not declared finished while the tail is being spoken',
  spoke.doneAtStart === 0,
  '__onSpeakDone calls at the moment the tail started = ' + spoke.doneAtStart);

check('the finish fires exactly once, when the phone voice reports done',
  (rec.done || 0) === 1 && speakingAfterDone === false,
  '__onSpeakDone total = ' + (rec.done || 0) + ', isSpeaking after release = ' + speakingAfterDone);

console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
