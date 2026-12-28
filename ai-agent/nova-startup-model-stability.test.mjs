import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const html = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const brain = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt', import.meta.url), 'utf8');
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
  assert.ok(manager.includes('model file check in ${checkMs} ms'));
  assert.ok(manager.includes('engine open in ${engineOpenMs} ms'));
});

test('startup records chat-ready before running the optional reminder database query', () => {
  const ready = html.indexOf('window.__nvBooted=1;');
  const bootMs = html.indexOf('window.__nvBootMs=', ready);
  const deferredReminder = html.indexOf('setTimeout(function(){var _pd0=', ready);
  assert.ok(ready >= 0 && bootMs > ready && deferredReminder > bootMs);
  assert.ok(html.includes('window.__nvPromiseDueMs='));
  assert.ok(html.includes("فحص المواعيد بعد الفتح '+window.__nvPromiseDueMs+' مللي"));
});

test('page boot timer starts in the head and ends at the chat-ready marker', () => {
  const head = html.slice(0, html.indexOf('</head>'));
  assert.match(head, /window\.__nvT0\s*=/);
  assert.match(html, /window\.__nvBooted=1/);
  assert.match(html, /window\.__nvBootMs=/);
});
