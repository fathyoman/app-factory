// The Egyptian voice's speed, as a setting Fathy can change: the default is slower than the 1.0 that
// was hard-coded, the choice reaches the bridge, and the screen says what slower costs.
//
// Run: node --test ai-agent/arz-speed.test.mjs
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

function run({ bridge = null, saved = null } = {}) {
  const said = [], els = {};
  const store = {
    arzSpeed: saved,
    getItem(k) { return this[k] ?? null; },
    setItem(k, v) { this[k] = String(v); }
  };
  const ctx = {
    console, JSON, String, Number, isFinite,
    localStorage: store,
    window: { NativeArz: bridge },
    nvSay: (m) => said.push(String(m)),
    document: { getElementById: (id) => (els[id] = els[id] || { textContent: '' }) }
  };
  ctx.window.window = ctx.window;
  /* In the page window IS the global, so a bare NativeArz resolves; the sandbox needs both. */
  ctx.NativeArz = bridge;
  vm.createContext(ctx);
  const speeds = (page.match(/var ARZ_SPEEDS=(\[[^\]]*\])/) || [])[1];
  assert.ok(speeds, 'ARZ_SPEEDS is missing');
  vm.runInContext(['var ARZ_SPEEDS=' + speeds + ';', slice('arzSpeedCur'), slice('arzSpeedPaint'), slice('arzSpeedTap')].join('\n'), ctx);
  return { ctx, said, els, store };
}

/* الافتراضي بقى 0.8 بعد ما فتحي قال «عايزه أبطأ شوية» — خطوة واحدة أبطأ من 0.9. */
test('the default speed is 0.8, one step slower than 0.9', () => {
  const h = run();
  assert.equal(h.ctx.arzSpeedCur(), 0.8, 'the default is not 0.8');
  assert.ok(!/const val SPEED = 1\.0f/.test(fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/engine/tts/TinyVocaEngine.kt', import.meta.url), 'utf8')),
    'the engine still has the fixed 1.0');
});

test('a tap moves to the next slower step and saves it', () => {
  const h = run();
  assert.equal(h.ctx.arzSpeedTap(), 0.7, 'the first tap did not slow it down');
  assert.equal(h.store.arzSpeed, '0.7', 'the choice was not saved');
  assert.equal(h.ctx.arzSpeedTap(), 1.0, 'the second tap did not move on in the cycle');
});

test('the saved speed is the one shown, and it reaches the bridge', () => {
  const calls = [];
  const h = run({ saved: '0.7', bridge: { speed: () => 0.7, setSpeed: (v) => calls.push(v) } });
  h.ctx.arzSpeedPaint();
  assert.equal(h.els.arzSpeedBtn.textContent, 'سرعة الصوت المصري: 0.7 (الطبيعي 1.0)');
  h.ctx.arzSpeedTap();
  assert.deepEqual(calls, [1.0], 'the bridge was not told about the new speed');
});

test('without the bridge it says the choice cannot be applied', () => {
  const h = run();
  h.ctx.arzSpeedTap();
  assert.ok(h.said.some((m) => /جسر الصوت المصري مش موجود/.test(m)), 'nothing was said about a missing bridge');
});

test('the screen says slower means longer, not lighter', () => {
  assert.match(page, /بتطوّل الصوت/, 'the row does not say slower is longer');
  assert.match(page, /مش أقل حمل/, 'the row does not say it is not less load');
  assert.ok(page.includes('id="arzSpeedBtn"'), 'there is no row for it');
});
