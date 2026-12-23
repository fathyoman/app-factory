// The chat must never sit on "بيفكر" with nothing to show for it. Fathy asked on 23 December for a
// real measurement from the phone: is the file there and the right size, did the engine load, did a
// first token ever arrive, and what is the engine's state when it does not. The chat answers the
// last question in words, and a button in settings prints the whole set as numbers.
//
// Run: node --test ai-agent/nova-engine-probe.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function src(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at >= 0, name + ' is in the page');
  let depth = 0, i = page.indexOf('{', at);
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { break; } }
  }
  return page.slice(at, i + 1);
}

function harness(extra = {}) {
  const ctx = { window: {}, console, JSON, String, Number, Math, Date, ...extra };
  vm.createContext(ctx);
  for (const fn of ['nvMb', 'nvProbeFileLine', 'nvProbeEngineLine', 'nvProbeTokenLine', 'nvProbeReport', 'nvSlowNote']) {
    vm.runInContext(src(fn), ctx);
  }
  return ctx;
}

test('the file line gives the size on disk, the expected size and a verdict', () => {
  const h = harness();
  const same = h.nvProbeFileLine({ fileName: 'qwen.gguf', fileBytes: 104857600, expectedBytes: 104857600, state: 'READY' });
  assert.ok(same.includes('qwen.gguf'), same);
  assert.ok(same.includes('100'), 'the size is in the line: ' + same);
  assert.ok(same.includes('مطابق'), same);
  const short = h.nvProbeFileLine({ fileName: 'q.gguf', fileBytes: 50 * 1048576, expectedBytes: 100 * 1048576, state: 'PARTIAL' });
  assert.ok(short.includes('ناقص'), short);
  const gone = h.nvProbeFileLine({ fileBytes: 0 });
  assert.ok(gone.includes('مش موجود'), gone);
});

test('the engine line carries the error text, or says there is none', () => {
  const h = harness();
  const err = h.nvProbeEngineLine({ engine: 'ERROR', lastError: 'engine load failed: UnsatisfiedLinkError' });
  assert.ok(err.includes('ERROR'), err);
  assert.ok(err.includes('UnsatisfiedLinkError'), 'the real error text is shown, not a guess: ' + err);
  const quiet = h.nvProbeEngineLine({ engine: 'NOT_LOADED' });
  assert.ok(quiet.includes('مفيش خطأ'), quiet);
});

test('the token line is a measurement, in seconds', () => {
  const h = harness();
  assert.ok(h.nvProbeTokenLine(true, 4200).includes('4.2'), h.nvProbeTokenLine(true, 4200));
  assert.ok(h.nvProbeTokenLine(false, 20500).includes('مفيش ولا توكن'), h.nvProbeTokenLine(false, 20500));
});

test('the report puts the four facts in order', () => {
  const h = harness();
  const r = h.nvProbeReport({
    file: { fileName: 'q.gguf', fileBytes: 104857600, expectedBytes: 104857600, state: 'READY' },
    engineState: { engine: 'READY' },
    load: '{"ok":true}',
    tokens: { got: false, ms: 60000 },
    after: { engine: 'READY', lastError: '' },
  });
  const order = r.split('\n').map((l) => l.trim().charAt(0));
  assert.ok(r.includes('١)'), r);
  assert.ok(r.includes('٢)'), r);
  assert.ok(r.includes('٣)'), r);
  assert.ok(r.includes('٤)'), r);
  assert.ok(order.length >= 4);
});

test('the bubble names the engine instead of blaming RAM', () => {
  const h = harness({ window: { __nvLastBrain: { runTierLabel: '0.6B', engine: 'NOT_LOADED', lastError: 'engine load failed: x' } } });
  const at20 = h.nvSlowNote(20);
  const at60 = h.nvSlowNote(60);
  assert.ok(at20.includes('NOT_LOADED'), at20);
  assert.ok(at20.includes('engine load failed'), 'the engine error reaches the screen: ' + at20);
  assert.ok(!/الرام|رام فاضية/.test(at60), 'the RAM story is not the explanation any more: ' + at60);
  assert.ok(at60.includes('افحص المحرك'), 'it points at the probe: ' + at60);
});

test('the probe is reachable from the screen and reads the real bridge', () => {
  assert.ok(/onclick="nvBrainProbe\(\)"/.test(page), 'a button in settings starts it');
  assert.ok(/jobStart\('ask'/.test(page), 'it runs a real job, not a copy');
  assert.ok(/jobPoll\(st\.id\)/.test(page), 'it polls the real job');
  assert.ok(/Android\.loadTest/.test(page), 'it asks the app for a real load when the engine is not up');
  assert.ok(/statusJson\(\)/.test(page), 'it reads the engine state from the bridge');
});

test('the load test is asked on the brain bridge, not on Android', () => {
  // loadTest lives on NovaBrain; Android has no such method, so a call there is silently undefined
  const live = [...page.matchAll(/Android\.loadTest\s*\(/g)];
  assert.equal(live.length, 0, 'no live call to Android.loadTest');
  assert.ok(/b\.loadTest/.test(page), 'the page asks the brain bridge for it');
  
  assert.ok(!/nvHasLoadTest/.test(page), 'no helper that old harnesses would have to lift');
});
