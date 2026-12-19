// Old settings must not survive as values the new build cannot use.
//
// Run: node --test ai-agent/nova-state-clean.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function moduleSrc() {
  const i = page.indexOf('/* ===== تنضيف حالة قديمة =====');
  assert.ok(i > 0, 'the cleanup module is gone');
  const start = page.lastIndexOf('<script>', i);
  const end = page.indexOf('</script>', i);
  return page.slice(page.indexOf('>', start) + 1, end);
}

function runWith(store) {
  const logs = [];
  const ctx = {
    console: { log() {} },
    nvLog: (k, m) => logs.push([k, m]),
    setTimeout: () => {},
    localStorage: {
      _d: { ...store },
      getItem(k) { return Object.prototype.hasOwnProperty.call(this._d, k) ? this._d[k] : null; },
      setItem(k, v) { this._d[k] = String(v); },
      removeItem(k) { delete this._d[k]; },
    },
    window: {},
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(moduleSrc(), ctx);
  const fixed = ctx.nvStateClean();
  return { fixed, store: ctx.localStorage._d, logs };
}

test('a provider this build does not know goes back to Gemini', () => {
  const r = runWith({ aiProvider: 'openai-legacy' });
  assert.equal(r.store.aiProvider, 'gemini');
  assert.equal(r.fixed.length, 1);
  assert.match(r.logs[0][1], /openai-legacy/);
});

test('a known provider is left exactly as it is', () => {
  for (const p of ['gemini', 'groq', 'openrouter', 'pollinations', 'custom']) {
    const r = runWith({ aiProvider: p });
    assert.equal(r.store.aiProvider, p, p + ' was changed');
    assert.equal(r.fixed.length, 0);
  }
});

test('a model mode this build does not know is dropped, so the default applies', () => {
  const r = runWith({ aiModelMode: 'parallel' });
  assert.equal('aiModelMode' in r.store, false);
  assert.equal(r.fixed.length, 1);
});

test('the three real modes are kept', () => {
  for (const m of ['single', 'auto', 'group']) {
    const r = runWith({ aiModelMode: m });
    assert.equal(r.store.aiModelMode, m);
    assert.equal(r.fixed.length, 0);
  }
});

test('nothing is written when there is nothing to fix', () => {
  const r = runWith({});
  assert.equal(r.fixed.length, 0);
  assert.equal(r.logs.length, 0);
});

test('it runs by itself at boot, not only when called', () => {
  const src = moduleSrc();
  assert.ok(/setTimeout\(function\(\)\{try\{run\(\);/.test(src), 'nothing runs at boot');
  assert.ok(src.includes('window.nvStateClean=run'), 'the fix cannot be called on demand');
});

test('a brain size this build does not have goes back to automatic', () => {
  const r = runWith({ aiBrainTier: '9b' });
  assert.equal('aiBrainTier' in r.store, false);
  assert.equal(r.fixed.length, 1);
});

test('the four real brain choices are kept', () => {
  for (const t of ['auto', '0.6b', '1.7b', '4b']) {
    const r = runWith({ aiBrainTier: t });
    assert.equal(r.store.aiBrainTier, t, t + ' was changed');
    assert.equal(r.fixed.length, 0);
  }
});

test('three bad keys at once are all fixed and reported together', () => {
  const r = runWith({ aiProvider: 'gone', aiModelMode: 'parallel', aiBrainTier: '9b' });
  assert.equal(r.store.aiProvider, 'gemini');
  assert.equal('aiModelMode' in r.store, false);
  assert.equal('aiBrainTier' in r.store, false);
  assert.equal(r.fixed.length, 3);
  assert.equal(r.logs.length, 1);
});
