/* The last word has to be heard, not just started.
 *
 * Fathy: «الصوت بيشتغل بس ما تكملش الجملة للآخر». The audio clock says when a buffer was handed to the
 * output, not when it reached the speaker, and a WebView usually reports no output latency at all. The
 * finish therefore landed on the clock's end while the last 100-200ms were still in the speaker, the
 * app took the mic back and stopped playback over the last word.
 *
 * This runs the real voice layer against a fake audio context whose clock the test moves, and checks:
 *   1) the last part carries a tail of true silence (>= 100ms) inside its buffer;
 *   2) the finish does not fire before the clock's end plus a floor of 150ms;
 *   3) the last part fades out too, into the silence: the abrupt cut at full amplitude was the «وش»
 *      at the end of the reply (26 Dec). The fade is 8 ms of the audio; the tail silence follows it.
 *
 *   node ai-agent/nova-voice-tail.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
/* the file under test is the repo's own; a published page's copy is passed in as the first argument */
const srcPath = process.argv[2] || join(here, 'voice-layer.js');
const src = readFileSync(srcPath, 'utf8');
console.log('الصفحة اللي بتتفحص: ' + srcPath);

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function world(timing) {
  const made = [];
  const timers = [];
  const instances = [];
  class FakeCtx {
    constructor() {
      instances.push(this);
      this.state = 'running';
      this._t = 0;
      this.destination = { connect() {} };
      this.outputLatency = 0;      /* what a WebView reports */
      this.baseLatency = 0;
    }
    get currentTime() { return this._t; }
    resume() { this.state = 'running'; return Promise.resolve(); }
    createGain() { return { gain: { value: 1 }, connect() {} }; }
    createBuffer(ch, len, rate) {
      const data = new Float32Array(len);
      return { numberOfChannels: ch, length: len, sampleRate: rate, duration: len / rate, getChannelData: () => data, _data: data };
    }
    createBufferSource() {
      const s = { buffer: null, onended: null, startAt: 0, stopped: false, connect() {}, start(t) { this.startAt = t; }, stop() { this.stopped = true; } };
      made.push(s);
      return s;
    }
  }
  const box = {
    console, Math, Number, String, Promise, Date, JSON,
    setTimeout: (f, ms) => { timers.push({ f, ms }); return timers.length; },
    clearTimeout: () => {},
    AudioContext: FakeCtx,
  };
  if (timing) { box.NV_VOICE_TIMING = timing; }   /* the layer reads it while it loads */
  box.window = box;
  vm.createContext(box);
  vm.runInContext(src, box);
  const drain = () => { for (let n = 0; n < 500 && timers.length; n++) { timers.shift().f(); } };
  return { box, made, drain, instances };
}

/* 1 + 3) the last part's buffer */
{
  const w = world();
  const rate = 24000;
  const pcm = new Float32Array(rate);
  for (let i = 0; i < pcm.length; i++) { pcm[i] = 0.5; }
  w.box.Voice.begin('test');
  w.box.Voice.schedule(pcm, rate, true);
  const src = w.made[0];
  check(!!src && !!src.buffer, 'الصوت اتجدول في بافر');
  const pad = src.buffer.length - pcm.length;
  check(pad >= Math.round(0.1 * rate), 'آخر مقطع وراه صمت ١٠٠ مللي على الأقل (الموجود ' + Math.round(pad / rate * 1000) + ' مللي)');
  const data = src.buffer._data;
  check(data[data.length - 1] === 0, 'والصمت ده فعلًا ساكت');
  /* ٢٦ ديسمبر: آخر مقطع بقى بيتلاشى كمان. القطع المفاجئ على عيّنة كاملة الارتفاع هو اللي كان
     بيتسمع «وش» في آخر الرد. التلاشي ٨ مللي بس، والكلام قبله زي ما هو. */
  check(data[pcm.length - 1] < 0.05, 'وآخر عيّنة كلام بتتلاشى (مفيش قطع مفاجئ)');
  check(data[pcm.length - 200] > 0.3, 'والكلام اللي قبل التلاشي زي ما هو (مفيش كلمة اتقطعت)');
  const mid = w.made.length;
  w.box.Voice.begin('test2');
  w.box.Voice.schedule(pcm, rate, false);
  const src2 = w.made[mid];
  check(src2.buffer.length === pcm.length, 'المقطع اللي في النص من غير صمت زيادة');
  check(src2.buffer._data[pcm.length - 1] < 0.2, 'وبيتلاشى في آخره عشان مايبقاش فيه قطع');
}

/* 2) the finish waits for the floor after the clock's end */
{
  const w = world();
  const rate = 24000;
  const pcm = new Float32Array(rate / 2);
  w.box.Voice.begin('test3');
  const end = w.box.Voice.schedule(pcm, rate, true);
  let settled = null;
  w.box.Voice.end().then((r) => { settled = r; });
  const flush = () => new Promise((r) => setTimeout(r, 0));
  const ctx = w.instances[0];
  ctx._t = end;
  w.drain(); await flush();
  check(settled === null, 'الساعة وصلت آخر الصوت ولسه ماخلصش (الصمت بيتحسب)');
  ctx._t = end + 0.10;
  w.drain(); await flush();
  check(settled === null, 'وبعد ١٠٠ مللي لسه ماخلصش (الأرضية ١٥٠)');
  ctx._t = end + 0.20;
  w.drain(); await flush();
  check(settled === 'clock', 'وبعد ٢٠٠ مللي خلص، والسبب «clock»');
}

/* 4) a new utterance must not stop audio that has already played out (the intermittent cut:
      the next segment starts on time and kills the last word of the one before) */
{
  const w = world();
  const rate = 24000;
  const pcm = new Float32Array(rate / 2);
  w.box.Voice.begin('first');
  const end = w.box.Voice.schedule(pcm, rate, true);
  const src = w.made[0];
  const ctx = w.instances[0];
  ctx._t = end + 0.2;                       /* its audio has played to the end */
  w.box.Voice.begin('second');              /* the next segment starts */
  check(src.stopped === false, 'مقطع خلص صوتيًا مابيتوقفش لما يبدأ اللي بعده (القطع المتقطع)');

  const w2 = world();
  w2.box.Voice.begin('first');
  const end2 = w2.box.Voice.schedule(pcm, rate, true);
  const src2 = w2.made[0];
  const ctx2 = w2.instances[0];
  ctx2._t = end2 - 0.6;                     /* still has real speech left (outside the 200ms grace) */
  w2.box.Voice.begin('interrupt');          /* a real interrupt */
  check(src2.stopped === true, 'لكن لو لسه بينطق، المقاطعة بتوقفه فعلًا');
}

/* 5) the timings can be set from the page (window.NV_VOICE_TIMING), without changing the logic:
      a small update can tune them, a bad value falls back to the default */
{
  const w = world({ tail: 80, settlePad: 120 });   /* milliseconds, as the page writes them */
  const rate = 24000;
  const pcm = new Float32Array(rate / 2);
  w.box.Voice.begin('timing');
  const end = w.box.Voice.schedule(pcm, rate, true);
  const pad = w.made[0].buffer.length - pcm.length;
  check(Math.round(pad / rate * 1000) === 80, 'الصفحة تقدر تظبّط الذيل (٨٠ مللي بدل ١٢٠)');
  const ctx = w.instances[0];
  let settled = null;
  w.box.Voice.end().then((r) => { settled = r; });
  const flush = () => new Promise((r) => setTimeout(r, 0));
  ctx._t = end + 0.13;
  w.drain(); await flush();
  check(settled === 'clock', 'وحدّ الإنهاء بيتبع نفس الرقم (١٢٠ مللي)');
}
{
  const w = world({ tail: -5, settlePad: 'x' });     /* nonsense must not reach the audio */
  const rate = 24000;
  const pcm = new Float32Array(rate / 2);
  w.box.Voice.begin('bad');
  w.box.Voice.schedule(pcm, rate, true);
  const pad = w.made[0].buffer.length - pcm.length;
  check(Math.round(pad / rate * 1000) === 120, 'قيمة غريبة بتتجاهل ويرجع للافتراضي (١٢٠)');
}

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
