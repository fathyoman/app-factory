import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

/* Gemini returns a spoken answer as several audio parts, and they do not always arrive at the
   same sample rate. The page used to take the first part's rate and glue the rest on unchanged,
   so a part recorded at 24k inside a 48k answer played at double speed and ended on a clipped
   high note. These tests count samples, which is what "wrong speed" looks like in numbers. */

const html = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const start = html.indexOf('function gtPcmOne(b64){');
const end = html.indexOf('function gtPcm(b64)', start);
assert.ok(start >= 0 && end > start, 'the PCM helpers exist in the page');
const source = 'var GT={err:"",ms:0,model:"",ok:0,parts:0,sr:0};\n' + html.slice(start, end) +
  '\nthis.gtPcmAll=gtPcmAll;this.GT=GT;';

function load() {
  const ctx = vm.createContext({ atob, Float32Array, DataView, Uint8Array, Math });
  vm.runInContext(source, ctx);
  return ctx;
}

/* A real RIFF/WAVE header, because gtPcmOne reads the rate from byte 24 and the samples from the
   data chunk. 44-byte header, 16-bit mono, `seconds` of a steady tone. */
function wav(rate, seconds) {
  const n = Math.round(rate * seconds);
  const b = Buffer.alloc(44 + n * 2);
  b.write('RIFF', 0); b.writeUInt32LE(36 + n * 2, 4); b.write('WAVE', 8);
  b.write('fmt ', 12); b.writeUInt32LE(16, 16); b.writeUInt16LE(1, 20); b.writeUInt16LE(1, 22);
  b.writeUInt32LE(rate, 24); b.writeUInt32LE(rate * 2, 28); b.writeUInt16LE(2, 32); b.writeUInt16LE(16, 34);
  b.write('data', 36); b.writeUInt32LE(n * 2, 40);
  for (let i = 0; i < n; i++) { b.writeInt16LE(Math.round(Math.sin(i / 10) * 12000), 44 + i * 2); }
  return b.toString('base64');
}

test('parts that share a rate are joined exactly as they arrived', () => {
  const ctx = load();
  const g = ctx.gtPcmAll([wav(24000, 1), wav(24000, 1)]);
  assert.equal(g.sr, 24000);
  assert.equal(g.length, 48000, 'two seconds at 24k is 48000 samples');
  assert.equal(ctx.GT.parts, 2);
  assert.equal(ctx.GT.sr, 24000);
  assert.ok(!/rates=/.test(ctx.GT.fmt), 'one rate means nothing to report: ' + ctx.GT.fmt);
});

test('a later part at another rate is converted to the answer rate, not played at its own speed', () => {
  const ctx = load();
  const g = ctx.gtPcmAll([wav(24000, 1), wav(48000, 1)]);
  assert.equal(g.sr, 24000, 'the answer keeps the first part rate');
  assert.equal(g.length, 48000, 'the 48k second must come down to one second at 24k, not two');
  assert.equal(ctx.GT.parts, 2);
  assert.match(ctx.GT.fmt, /rates=24000,48000/, 'the report says the parts disagreed: ' + ctx.GT.fmt);
});

test('a first part at 48k and a second at 24k keeps the second at its real length', () => {
  const ctx = load();
  const g = ctx.gtPcmAll([wav(48000, 1), wav(24000, 1)]);
  assert.equal(g.sr, 48000);
  assert.equal(g.length, 96000, 'one second at 48k plus one second at 24k upsampled is two seconds');
});

test('a single part is untouched', () => {
  const ctx = load();
  const g = ctx.gtPcmAll([wav(24000, 2)]);
  assert.equal(g.sr, 24000);
  assert.equal(g.length, 48000);
  assert.equal(ctx.GT.parts, 1);
});

test('no audio in the answer is null, not a silent answer', () => {
  const ctx = load();
  assert.equal(ctx.gtPcmAll([]), null);
  assert.equal(ctx.gtPcmAll(['']), null);
});
