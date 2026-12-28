import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const activity = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');
const bridge = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt', import.meta.url), 'utf8');

function fn(source, name) {
  const at = source.indexOf('function ' + name + '(');
  assert.ok(at >= 0, name + ' is missing');
  let depth = 0, i = source.indexOf('{', at);
  for (; i < source.length; i++) {
    if (source[i] === '{') depth++;
    else if (source[i] === '}' && --depth === 0) return source.slice(at, i + 1);
  }
  throw new Error('unterminated function ' + name);
}

test('startup does not hold the splash for an artificial 1.5 seconds', () => {
  assert.match(activity, /long wait = 0L/);
  assert.doesNotMatch(activity, /elapsed >= 1500 \? 0 : 1500 - elapsed/);
});

test('startup timing starts at Activity creation and records the actual chat page ready point', () => {
  assert.match(activity, /appStartAt = android\.os\.SystemClock\.elapsedRealtime\(\)/);
  assert.match(activity, /chat_page_start_ms=/);
  assert.match(activity, /chat_page_ready_ms=/);
  assert.match(activity, /splash_visible_ms=/);
});

test('model tier tap updates only the two switches before one authoritative status refresh', () => {
  const pick = fn(page, 'brainPick');
  assert.match(pick, /nvBrainMark\(t\)/);
  assert.doesNotMatch(pick, /nvBrainTapPaint\(t\)/);
  assert.match(pick, /setTimeout\(function\(\)\s*\{\s*try\{brainRefresh\(\)/);
});

test('catalog select and run do not force a full 57-row repaint on the tap frame', () => {
  for (const name of ['catDownload', 'catRun']) {
    const body = fn(page, name);
    assert.match(body, /nvBrainMark\('cat:'\+id\)/, name + ' must update the visible selection immediately');
    assert.doesNotMatch(body, /nvBrainTapPaint\('cat:'\+id\)/, name + ' must not trigger a second full list render');
  }
});

test('selecting an installed offline model starts background preloading and reports READY or ERROR', () => {
  const warm = fn(page, 'nvWarmSelectedModel');
  assert.match(warm, /b\\.loadTest\\(\\)/);
  assert.match(warm, /state==='READY'/);
  assert.match(warm, /state==='ERROR'/);
  assert.match(warm, /فشل تحميل الموديل/);
});

test('native model loading stays off the WebView bridge call thread', () => {
  const loadTest = bridge.slice(bridge.indexOf('fun loadTest()'), bridge.indexOf('fun setGen('));
  assert.match(loadTest, /bridge\.execute\s*\{/);
  const setTier = bridge.slice(bridge.indexOf('fun setTier('), bridge.indexOf('fun unload('));
  assert.match(setTier, /Thread\(/);
  assert.match(setTier, /GgufBrain\.unload\(\)/);
});

test('model download and first local generation expose explicit result paths', () => {
  assert.match(bridge, /fun jobStart\(/);
  assert.match(bridge, /fun jobPoll\(/);
  assert.match(bridge, /fun download\(\)/);
  assert.match(bridge, /ModelDownloadService\.start\(app, userTap = true\)/);
  assert.match(bridge, /out\.put\("lastError", mgr\.lastError \?: ""\)/);
});
