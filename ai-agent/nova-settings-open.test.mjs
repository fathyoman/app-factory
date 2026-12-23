// Opening Settings must not call the speech bridge four times. On 23 December it did: one open
// called Android.listArabicVoices() four times, each call waiting up to three seconds while the
// engine was queried on the UI thread, and the screen died until the app was force-closed.
//
// What is held here: one source for the device voice list, one call per open, and one retry that
// runs after the screen is drawn instead of inside the open.
//
// Run: node --test ai-agent/nova-settings-open.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

/* The block that owns the device voice list, lifted whole so the real code runs. */
function voiceBlock() {
  const at = page.indexOf('var NVDV=');
  const end = page.indexOf("localStorage.setItem('aiWake'", at);
  assert.ok(at >= 0, 'the device voice list has one source (nvDevVoiceList) in the page');
  assert.ok(end > at, 'the block ends where the next section starts');
  return page.slice(at, end);
}

function harness(opts = {}) {
  const answers = (opts.answers || ['[]']).slice();
  let calls = 0;
  let clock = 1000;
  const timers = [];
  const options = [];
  const select = {
    options: { get length() { return options.length; } },
    appendChild(o) { options.push(o); },
    value: '',
  };
  const store = {};
  const ctx = {
    document: {
      getElementById: (id) => (id === 'deviceVoice' ? select : null),
      createElement: () => ({ textContent: '', value: '', disabled: false }),
    },
    localStorage: {
      getItem: (k) => (k in store ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
    },
    Android: {
      listArabicVoices() {
        calls++;
        const a = answers.length > 1 ? answers.shift() : answers[0];
        return a;
      },
    },
    JSON,
    Date: { now: () => clock },
    setTimeout: (fn, ms) => { timers.push({ fn, ms }); return timers.length; },
    clearTimeout: () => {},
    console,
  };
  ctx.window = { Android: ctx.Android };
  vm.createContext(ctx);
  vm.runInContext(voiceBlock(), ctx);
  return {
    ctx,
    options,
    calls: () => calls,
    timers,
    advance: (ms) => { clock += ms; },
    runTimers() { const t = timers.splice(0); t.forEach((x) => x.fn()); },
  };
}

test('one settings open asks the bridge once, not four times', () => {
  const h = harness({ answers: ['[]'] });
  // the four places in the open that used to call the bridge directly
  h.ctx.nvDevVoiceList();
  h.ctx.nvDevVoiceList();
  h.ctx.nvDevVoiceList();
  h.ctx.nvDevVoiceList();
  assert.equal(h.calls(), 1, 'four reads in one open must be one bridge call');
});

test('a later open asks again once the throttle has passed', () => {
  const h = harness({ answers: ['[]'] });
  h.ctx.nvDevVoiceList();
  h.advance(400);
  h.ctx.nvDevVoiceList();
  assert.equal(h.calls(), 1, 'inside the same open nothing is asked twice');
  h.advance(2000);
  h.ctx.nvDevVoiceList();
  assert.equal(h.calls(), 2, 'the next open gets a fresh answer');
});

test('an empty answer schedules one retry and the retry fills the list', () => {
  const h = harness({ answers: ['[]', '["ar-eg","ar-sa"]'] });
  h.ctx.loadDeviceVoices();
  assert.equal(h.options.length, 0, 'nothing to show yet');
  assert.equal(h.timers.length, 1, 'exactly one retry is scheduled, off the open path');
  assert.equal(h.timers[0].ms, 1500, 'the retry waits for the engine to come up');
  h.runTimers();
  assert.deepEqual(h.options.map((o) => o.value), ['ar-eg', 'ar-sa'], 'the voices arrive without a second open');
});

test('a list that is already there needs no retry', () => {
  const h = harness({ answers: ['["ar-eg"]'] });
  h.ctx.loadDeviceVoices();
  assert.deepEqual(h.options.map((o) => o.value), ['ar-eg']);
  assert.equal(h.timers.length, 0, 'no retry when the answer was there');
  assert.equal(h.calls(), 1);
});

test('the retry gives up instead of looping for ever', () => {
  const h = harness({ answers: ['[]'] });
  h.ctx.loadDeviceVoices();
  for (let i = 0; i < 10; i++) { h.runTimers(); }
  assert.equal(h.timers.length, 0, 'no timer is left running after the tries are used up');
  assert.ok(h.calls() <= 5, 'the bridge is asked a bounded number of times, got ' + h.calls());
});

test('a filled select is never filled twice', () => {
  const h = harness({ answers: ['["ar-eg"]'] });
  h.ctx.loadDeviceVoices();
  h.ctx.loadDeviceVoices();
  assert.equal(h.options.length, 1, 'reopening the screen does not duplicate the voices');
});
