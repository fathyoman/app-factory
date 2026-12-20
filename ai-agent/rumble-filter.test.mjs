// The rumble filter Fathy asked for: everything below 20 Hz out of the audio this app plays, as a
// setting in the audio panel, on by default. The page's audio graph is built here with a fake
// WebAudio so the test reads the real nodes the real code creates.
//
// Run: node --test ai-agent/rumble-filter.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function slice(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' is missing');
  let d = 0, i = page.indexOf('{', at);
  for (; i < page.length; i++) { if (page[i] === '{') d++; else if (page[i] === '}') { d--; if (!d) break; } }
  return page.slice(at, i + 1);
}

function harness(prefs = {}) {
  const nodes = [];
  const store = { ...prefs, getItem(k) { return k in this ? this[k] : null; }, setItem(k, v) { this[k] = String(v); } };
  const ctx = {
    console, JSON, String, Number,
    localStorage: store,
    document: { getElementById: () => null },
    NB: {},
    AudioContext: function () {
      this.destination = { name: 'dest' };
      this.state = 'running';
      this.currentTime = 0;
      this.createGain = () => { const n = { kind: 'gain', gain: { value: 0 }, to: [], connect(t) { this.to.push(t); } }; nodes.push(n); return n; };
      this.createBiquadFilter = () => { const n = { kind: 'biquad', type: '', Q: { value: 0 }, frequency: { value: 0 }, to: [], connect(t) { this.to.push(t); } }; nodes.push(n); return n; };
      this.resume = async () => {};
    }
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  const hz = (page.match(/var RUMBLE_HZ=(\d+);/) || [])[1];
  assert.ok(hz, 'RUMBLE_HZ is missing from the page');
  vm.runInContext(['var RUMBLE_HZ=' + hz + ';', slice('rumbleOn'), slice('rumbleSet'), slice('nbEnsure')].join('\n'), ctx);
  return { ctx, nodes, store };
}

test('the audio graph has a high-pass at 20 Hz between the gain and the speaker', () => {
  const h = harness();
  h.ctx.nbEnsure();
  const hp = h.nodes.find((n) => n.kind === 'biquad');
  assert.ok(hp, 'no filter node was created');
  assert.equal(hp.type, 'highpass', 'the filter is not a high-pass');
  assert.equal(hp.frequency.value, 20, 'the cutoff is not 20 Hz');
  const gain = h.nodes.find((n) => n.kind === 'gain');
  assert.deepEqual(gain.to.map((n) => n.kind), ['biquad'], 'the gain does not feed the filter');
  assert.deepEqual(hp.to.map((n) => n.name), ['dest'], 'the filter does not feed the speaker');
});

test('it is on by default, and off only when the owner says so', () => {
  assert.equal(harness().ctx.rumbleOn(), true, 'the filter is off by default');
  const off = harness({ aiRumble: '0' });
  assert.equal(off.ctx.rumbleOn(), false, 'the saved off is ignored');
  off.ctx.nbEnsure();
  assert.equal(off.nodes.find((n) => n.kind === 'biquad').frequency.value, 0, 'off does not open the filter');
});

test('turning it off then on again moves the cutoff, not the graph', () => {
  const h = harness();
  h.ctx.nbEnsure();
  h.ctx.rumbleSet(false);
  assert.equal(h.nodes.find((n) => n.kind === 'biquad').frequency.value, 0, 'off did not open the filter');
  assert.equal(h.store.aiRumble, '0', 'off was not saved');
  h.ctx.rumbleSet(true);
  assert.equal(h.nodes.find((n) => n.kind === 'biquad').frequency.value, 20, 'on did not close it again');
  assert.equal(h.store.aiRumble, '1', 'on was not saved');
});

test('the panel says the Android engine voice is not covered', () => {
  assert.ok(page.includes('id="rumbleBtn"'), 'there is no setting in the panel');
  assert.ok(/فلتر الهدير \(تحت 20 هرتز\)/.test(page), 'the row does not say what it is');
  assert.ok(/صوت محرك أندرويد.*مابيعديش من هنا/.test(page), 'the screen does not say what is outside the filter');
});
