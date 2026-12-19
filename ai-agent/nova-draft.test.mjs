// A long message must survive leaving the app.
//
// Run: node --test ai-agent/nova-draft.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function moduleSrc() {
  const i = page.indexOf('/* ===== مسودة الرسالة =====');
  assert.ok(i > 0, 'the draft module is gone');
  const start = page.lastIndexOf('<script>', i);
  const end = page.indexOf('</script>', i);
  return page.slice(page.indexOf('>', start) + 1, end);
}

function boot(store, initial) {
  const input = {
    value: initial || '',
    addEventListener(ev, fn) { if (ev === 'input') this._onInput = fn; },
  };
  const timers = [];
  const ctx = {
    localStorage: {
      _d: { ...store },
      getItem(k) { return Object.prototype.hasOwnProperty.call(this._d, k) ? this._d[k] : null; },
      setItem(k, v) { this._d[k] = String(v); },
      removeItem(k) { delete this._d[k]; },
    },
    document: { getElementById: (id) => (id === 'input' ? input : null) },
    setTimeout: (fn, ms) => { timers.push([fn, ms]); return timers.length; },
    clearTimeout: () => {},
    console: { log() {} },
    send: function () { this.sent = true; },
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(moduleSrc(), ctx);
  timers.forEach(([fn]) => fn());
  return { ctx, input, store: ctx.localStorage._d, timers };
}

test('a saved draft comes back into the box', () => {
  const { input } = boot({ aiDraft: 'رسالة طويلة' });
  assert.equal(input.value, 'رسالة طويلة');
});

test('an empty box is not overwritten by an old draft', () => {
  const { input } = boot({ aiDraft: 'قديمة' }, 'جديدة');
  assert.equal(input.value, 'جديدة');
});

test('typing saves the draft after the pause', () => {
  const { input, store, timers } = boot({});
  input.value = 'نص طويل';
  input._onInput();
  timers.forEach(([fn]) => fn());
  assert.equal(store.aiDraft, 'نص طويل');
});

test('sending clears the saved draft', () => {
  const { ctx, store } = boot({ aiDraft: 'مسودة' });
  ctx.send();
  assert.equal('aiDraft' in store, false);
});

test('the send wrapper is applied once', () => {
  const src = moduleSrc();
  assert.ok(src.includes("if(typeof window.send==='function'&&!window.send.__nvDraft)"), 'send can be wrapped twice');
});
