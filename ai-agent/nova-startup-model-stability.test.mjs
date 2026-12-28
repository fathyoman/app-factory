import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const html = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const brain = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt', import.meta.url), 'utf8');
const activity = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');
const manager = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/LocalBrainManager.kt', import.meta.url), 'utf8');

test('model selection refresh reads status without rebuilding both large model lists', () => {
  assert.match(html, /function brainRefresh\(skipModelPaint\)/);
  assert.match(html, /if\(!skipModelPaint\)\{try\{nvBrainPaint\(_sel\);\}/);
  assert.match(html, /setTimeout\(function\(\)\{\s*\/\* Read back the native choice without rebuilding both 57-row model lists a second time\. \*\/\s*try\{brainRefresh\(true\);\}/);
});

test('unexpected asynchronous model load failures are retained and exposed to the screen', () => {
  assert.match(brain, /private var loadWorkerError: String = ""/);
  assert.match(brain, /if \(result is LoadResult\.Failed\) loadWorkerError = result\.reason/);
  assert.match(brain, /Log\.e\("NovaBrain", loadWorkerError, t\)/);
  assert.match(brain, /out\.put\("loadWorkerError", loadWorkerError\)/);
  assert.match(html, /if\(j\.loadWorkerError\)\{L\.push\('فشل تحميل المحرك: '\+brainHuman\(j\.loadWorkerError\)\);\}/);
});

test('model load reports file-check time separately from native engine-open time', () => {
  assert.match(manager, /model file check in \${checkMs} ms/);
  assert.match(manager, /engine open in \${engineOpenMs} ms/);
});

test('native activity startup is timed until the page reports its chat-ready marker', () => {
  assert.match(activity, /NOVA_STARTUP/);
  assert.match(activity, /activity_to_ready_ms=/);
  assert.match(activity, /window\.__nvBooted===1/);
  assert.match(html, /window\.__nvBootMs=/);
});
