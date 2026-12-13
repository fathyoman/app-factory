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

test('lifecycle snapshots include local source and a timestamp', () => {
  const callbacks = [];
  const win = { Date, document: { visibilityState: 'visible', getElementById: () => null, querySelector: () => null,
    addEventListener() {}, removeEventListener() {} } };
  const ctx = vm.createContext({ window: win, Date });
  vm.runInContext(source, ctx);
  const lifecycle = ctx.window.NovaLifecycle.create({ backgroundPresence: () => true, onChange: (s) => callbacks.push(s) });
  lifecycle.ready();
  lifecycle.active(true);
  const state = lifecycle.snapshot();
  assert.equal(state.phase, 'active');
  assert.match(state.source, /إعداد خدمة نوفا/);
  assert.ok(state.updatedAt > 0);
  assert.equal(callbacks.at(-1).label, 'نوفا نشطة');
});
