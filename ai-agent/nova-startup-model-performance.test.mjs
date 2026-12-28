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

test('native model status returns immediately and refreshes expensive probes on a worker', () => {
  const start = brain.indexOf('fun statusJson(): String');
  const end = brain.indexOf('private fun buildStatusJson(): String', start);
  assert.ok(start >= 0 && end > start);
  const bridge = brain.slice(start, end);
  assert.match(bridge, /statusRefreshQueued\.compareAndSet/);
  assert.match(bridge, /Thread\(/);
  assert.match(bridge, /statusCheckingJson/);
  assert.doesNotMatch(bridge, /buildStatusJson\(\)\s*$/);
  assert.match(brain, /GgufBrain\.setTierOverride\(app, selected\)\s*invalidateStatusCache\(\)/);
});

test('ready checks reuse the asynchronous snapshot instead of scanning model files on WebView', () => {
  const start = brain.indexOf('fun ready(): Boolean');
  const end = brain.indexOf('/**', start);
  const body = brain.slice(start, end);
  assert.match(body, /JSONObject\(statusJson\(\)\)/);
  assert.doesNotMatch(body, /GgufBrainInstall|BrainModelInstall|EngineReady/);
});

test('offline tier rejection is returned to the picker and shown to the user', () => {
  assert.match(brain, /fun setTier\(tier: String\): Boolean/);
  assert.match(brain, /tier selection refused/);
  assert.match(pinSource, /accepted === false/);
  assert.match(pinSource, /تعذر تغيير الموديل/);
  assert.match(pinSource, /تعذر قراءة حالة الموديل/);
  assert.match(pinSource, /storedError/);
  assert.match(pinSource, /j\.state !== 'ABSENT' && j\.reason/);
  assert.match(pinSource, /فشل: /);
});


test('unexpected offline model load exceptions become visible engine errors', () => {
  assert.match(brain, /loadTest failed: /);
  assert.match(brain, /loadTestError/);
  assert.match(brain, /if \(loadTestError\.isNotBlank\(\) && !mgr\.isReady\) "ERROR"/);
  assert.match(brain, /mgr\.lastError \?: loadTestError/);
});

test('native GGUF loading happens before READY and native-init exceptions are surfaced', () => {
  const gguf = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/GgufEngine.kt', import.meta.url), 'utf8');
  const jni = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/engine/JniLlamaEngine.kt', import.meta.url), 'utf8');
  assert.match(gguf, /e\.preload\(\)/);
  assert.match(jni, /native\.init\(modelFile\.absolutePath, nCtx, threads\)/);
  assert.match(jni, /catch \(t: Throwable\)[\s\S]*HeavyModelSlot\.process\.release\(slotOwner\)/);
  assert.match(gguf, /gguf_meta_read_ms=/);
  assert.match(gguf, /native_preload_ms=/);
  assert.match(gguf, /model_load_total_ms=/);
});

test('model status reports file verification and catalog scan timings', () => {
  assert.match(brain, /statusProbeMs/);
  assert.match(brain, /modelChoiceMs/);
  assert.match(brain, /modelFileCheckMs/);
  assert.match(brain, /modelCatalogCheckMs/);
  assert.match(brain, /status_probe_ms=/);
});

test('the page keeps its JavaScript boot clock for webview-side timing', () => {
  assert.match(page, /window\.__nvT0\s*=/);
  assert.match(page, /window\.__nvBootMs\s*=/);
});
