import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const source = readFileSync(new URL('../../app/src/main/assets/nova-bridge-session.js', import.meta.url), 'utf8');
function install(url, top = true, available = true, complete = false) {
  const cap = 'test-only';
  const calls = [];
  const leaf = { send(proof, text) { assert.equal(this, leaf); calls.push([proof, text]); return 'unchanged'; } };
  const android = { ttsInfo(proof) { return proof; }, toast(text) { assert.equal(this, android); return text; } };
  const window = available ? { __NovaTgNative: leaf, Android: android } : {};
  if (complete) {
    for (const [, name, signatures] of source.matchAll(/expose\('([^']+)', '([^']+)'\)/g)) {
      const existing = window['__' + name + 'Native'] || {};
      for (const method of signatures.split(' ')) {
        if (!(method in existing)) existing[method] = function () {};
      }
      window['__' + name + 'Native'] = existing;
    }
    Object.assign(android, { blockedRemoteCount() {}, nativeLibInfo() {}, allowRemoteContent() {} });
  }
  window.top = top ? window : {};
  vm.runInNewContext(source.replace('__NOVA_SESSION_CAPABILITY__', cap), { window, location: new URL(url) });
  return { window, calls, cap, android };
}

test('the bundled top document keeps the old JavaScript call shape', () => {
  const { window, calls, cap } = install('file:///android_asset/www/app.html?vc=1189');
  assert.equal(window.NovaTg.send('test text'), 'unchanged');
  assert.deepEqual(calls, [[cap, 'test text']]);
  assert.equal(window.Android.ttsInfo(), cap); // Native stub echoes its argument for this test only.
  assert.equal(window.Android.toast('plain call'), 'plain call');
  assert.equal(Object.values(window).includes(cap), false);
});

test('other pages and child frames get no facade', () => {
  for (const [url, top] of [
    ['https://test.invalid/android_asset/www/index.html', true],
    ['file:///sdcard/index.html', true],
    ['file:///android_asset/www/unrelated.html', true],
    ['file:///android_asset/www/index.html', false],
  ]) {
    const { window, android } = install(url, top);
    assert.equal(window.NovaTg, undefined);
    assert.equal(window.Android, android);
  }
});

test('no interface produces no facade', () => {
  const { window } = install('file:///android_asset/www/index.html', true, false);
  assert.equal(window.NovaTg, undefined);
  assert.equal(window.Android, undefined);
});


test('startup readiness requires every protected wrapper on a bundled top page', () => {
  const url = 'file:///android_asset/www/index.html';
  assert.equal(install(url, true, true, true).window.__novaProtectedBridgesReady, true);
  assert.equal(install(url).window.__novaProtectedBridgesReady, undefined);
  assert.equal(install(url, false, true, true).window.__novaProtectedBridgesReady, undefined);
  assert.equal(install('about:blank', true, true, true).window.__novaProtectedBridgesReady, undefined);
});
