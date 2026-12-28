import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const pinSource = fs.readFileSync(new URL('./nova-pin.js', import.meta.url), 'utf8');
const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const main = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');
const brain = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt', import.meta.url), 'utf8');

function makePinHarness() {
  let now = 1000;
  let calls = 0;
  const values = new Map();
  const ctx = {
    Date: { now: () => now },
    setTimeout: () => 1,
    clearTimeout: () => {},
    console,
    localStorage: {
      getItem: k => values.has(k) ? values.get(k) : null,
      setItem: (k, v) => values.set(k, String(v)),
      removeItem: k => values.delete(k)
    },
    document: {
      getElementById: () => null,
      querySelector: () => null,
      createElement: () => ({ style: {}, appendChild() {}, setAttribute() {} }),
      body: { appendChild() {} }
    },
    NovaModes: { parsePin: () => null, pinKey: p => p ? p.provider : '' },
    NovaBrain: {
      statusJson() {
        calls++;
        return JSON.stringify({
          ready: true, fileBytes: 396705472, state: 'READY', tier: '0.6b',
          tiers: [{ tier: '4b', installed: true }, { tier: '1.7b', installed: true }, { tier: '0.6b', installed: true }]
        });
      }
    },
    usable: () => false,
    nvLog: () => {}
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(pinSource, ctx);
  return { ctx, calls: () => calls, advance: ms => { now += ms; } };
}

test('model picker reads the native brain status once per render snapshot', () => {
  const h = makePinHarness();
  h.ctx.NovaPin.entries();
  h.ctx.NovaPin.localReady();
  h.ctx.NovaPin.localLabel('0.6b');
  assert.equal(h.calls(), 1, 'entries, readiness and labels share one native status read');
});

test('model picker refreshes its native snapshot after the short cache expires', () => {
  const h = makePinHarness();
  h.ctx.NovaPin.entries();
  h.advance(501);
  h.ctx.NovaPin.localReady();
  assert.equal(h.calls(), 2, 'a later UI refresh reads fresh native state');
});

test('startup does not hold the splash for an artificial 1500 ms minimum', () => {
  assert.match(main, /chat_ready activity_to_page_ms=/);
  assert.match(main, /webview_page_ms=/);
  assert.doesNotMatch(main, /elapsed >= 1500 \? 0 : 1500 - elapsed/);
  assert.match(main, /view\.post\(new Runnable\(\) \{ public void run\(\) \{ hideSplash\(\); \} \}\)/);
});

test('native model status is briefly cached and invalidated after selection', () => {
  assert.match(brain, /statusCacheJson/);
  assert.match(brain, /secondNow - statusCacheAt < 500L/);
  assert.match(brain, /GgufBrain\.setTierOverride\(app, selected\)\s*invalidateStatusCache\(\)/);
});


test('unexpected offline model load exceptions become visible engine errors', () => {
  assert.match(brain, /loadTest failed: /);
  assert.match(brain, /loadTestError/);
  assert.match(brain, /if \(loadTestError\.isNotBlank\(\) && !mgr\.isReady\) "ERROR"/);
  assert.match(brain, /mgr\.lastError \?: loadTestError/);
});

test('the page keeps its JavaScript boot clock for webview-side timing', () => {
  assert.match(page, /window\.__nvT0\s*=/);
  assert.match(page, /window\.__nvBootMs\s*=/);
});
