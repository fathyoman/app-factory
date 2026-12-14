import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const source = readFileSync(new URL('./nova-lifecycle.js', import.meta.url), 'utf8');
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const context = vm.createContext({ Date });
vm.runInContext(source, context);

test('Nova lifecycle resolves stopped, presence, ready and active from explicit signals', () => {
  const resolve = context.NovaLifecycle.resolve;
  assert.equal(resolve({ visible: false, backgroundPresence: false }), 'stopped');
  assert.equal(resolve({ visible: false, backgroundPresence: true }), 'presence');
  assert.equal(resolve({ visible: true, ready: false }), 'presence');
  assert.equal(resolve({ visible: true, ready: true, active: false }), 'ready');
  assert.equal(resolve({ visible: true, ready: true, active: true }), 'active');
});

test('chat marks every active turn complete, including early exits', () => {
  const send = page.slice(page.indexOf('async function send(source)'), page.indexOf('\n(function(){var _as=window.addStep'));
  assert.match(send, /novaSetBusy\(true\)/);
  assert.match(send, /novaSetBusy\(false\)/);
  assert.doesNotMatch(send, /busy\s*=\s*(?:true|false)/);
});

test('visible lifecycle badge explains its signal source and update freshness', () => {
  assert.match(page, /nova-lifecycle\.js/);
  assert.match(page, /nova-lifecycle-status/);
  assert.match(page, /آخر تحديث/);
  assert.match(page, /novaAliveEnabled/);
});

function win() {
  return { Date, document: { visibilityState: 'visible', getElementById: () => null, querySelector: () => null,
    addEventListener() {}, removeEventListener() {} } };
}

test('lifecycle snapshots include local source and a timestamp', () => {
  const callbacks = [];
  const ctx = vm.createContext({ window: win(), Date });
  vm.runInContext(source, ctx);
  const lifecycle = ctx.window.NovaLifecycle.create({ backgroundPresence: () => true, onChange: (s) => callbacks.push(s) });
  lifecycle.ready();
  lifecycle.active(true);
  const state = lifecycle.snapshot();
  assert.equal(state.phase, 'active');
  assert.match(state.source, /الشاشة/);
  assert.match(state.source, /تجهيز التطبيق/);
  assert.match(state.source, /خدمة نوفا على الهاتف شغالة/);
  assert.ok(state.updatedAt > 0);
  assert.equal(callbacks.at(-1).label, 'نوفا نشطة');
});

test('the source names only the signals that answered, and missing is not the same as off', () => {
  const ctx = vm.createContext({ window: win(), Date });
  vm.runInContext(source, ctx);
  const lifecycle = ctx.window.NovaLifecycle.create({ backgroundPresence: () => ({ on: false, known: false }) });
  const state = lifecycle.snapshot();
  assert.equal(state.presence.known, false);
  assert.match(state.source, /خدمة نوفا مش متاحة في النسخة دي/);
  assert.doesNotMatch(state.source, /مقفولة/);
  const second = vm.createContext({ window: win(), Date });
  vm.runInContext(source, second);
  const off = second.window.NovaLifecycle.create({ backgroundPresence: () => ({ on: false, known: true }) }).snapshot();
  assert.match(off.source, /خدمة نوفا على الهاتف مقفولة/);
});

test('the phase from before the app closed is kept, and the live state stays its own fact', () => {
  const store = new Map();
  const storage = { getItem: (k) => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, String(v)) };
  const ctx = vm.createContext({ window: win(), Date });
  vm.runInContext(source, ctx);
  const first = ctx.window.NovaLifecycle.create({ backgroundPresence: () => ({ on: true, known: true }), storage });
  first.ready();
  first.active(true);
  assert.equal(first.snapshot().phase, 'active');
  // the app closes and opens again: the new session is rebuilt from the screen and the service, and
  // the phase it came from is reported as history instead of being mistaken for the current one.
  const second = ctx.window.NovaLifecycle.create({ backgroundPresence: () => ({ on: false, known: true }), storage });
  const state = second.snapshot();
  assert.equal(state.phase, 'presence');
  assert.equal(state.lastPhase, 'active');
  assert.equal(state.lastLabel, 'نوفا نشطة');
  assert.ok(state.lastSeenAt > 0);
});
