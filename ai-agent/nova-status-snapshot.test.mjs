import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const brain = readFileSync('app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt', 'utf8');
const cache = readFileSync('app/src/main/java/com/builder/htmlapp/localbrain/AsyncSnapshotCache.kt', 'utf8');
const activity = readFileSync('app/src/main/java/com/builder/htmlapp/MainActivity.java', 'utf8');

test('WebView status bridge returns a snapshot without probing models on the caller thread', () => {
  const start = brain.indexOf('fun statusJson(): String');
  // Scope this assertion to statusJson itself. Other snapshot helpers may legitimately probe
  // model files, but they must not run from the WebView status callback.
  const end = brain.indexOf('\n    }', start);
  assert.ok(start >= 0 && end > start);
  const body = brain.slice(start, end);
  assert.match(body, /statusSnapshot\.get\(\)/);
  assert.doesNotMatch(body, /GgufBrain\.|AndroidProbes\./);
  assert.match(brain, /private val statusSnapshot = AsyncSnapshotCache/);
  assert.match(cache, /executor\.execute/);
});

test('catalog rows reject same-size files with a bad GGUF header and expose the reason', () => {
  const start = brain.indexOf('fun catalogCheck(json: String): String');
  const end = brain.indexOf('fun catalogRam(json: String): String', start);
  assert.ok(start >= 0 && end > start);
  const body = brain.slice(start, end);
  assert.match(body, /GgufCheck\.check\(f, r\.pin\)/);
  assert.match(body, /out\.put\("installed", fileCheck\.ok\)/);
  assert.match(body, /out\.put\("why", if \(f\.isFile && !fileCheck\.ok\)/);
});

test('outbox recovery never runs SQLite recovery on the WebView UI callback', () => {
  const start = activity.indexOf('private void recoverOutboxOnce()');
  const end = activity.indexOf('private com.builder.htmlapp.outbox.Outbox outbox()', start);
  assert.ok(start >= 0 && end > start);
  const body = activity.slice(start, end);
  assert.match(body, /new Thread/);
  assert.match(body, /outbox\(\)\.recover\(\)/);
});

test('first local reply publishes model-load and request-to-first-token timings separately', () => {
  const metrics = readFileSync('app/src/main/java/com/builder/htmlapp/localbrain/BrainMetrics.kt', 'utf8');
  assert.match(metrics, /val loadMs: Long = 0L/);
  assert.ok(metrics.includes('out["firstResponseMs"]'));
  assert.ok(metrics.includes("m.loadMs + m.firstChunkMs"));
  assert.match(brain, /lastModelLoadMs/);
  assert.match(brain, /lastModelLoadMs.*\?: -1L/);
  const page = readFileSync('ai-agent/index.html', 'utf8');
  assert.match(page, /آخر تحميل للموديل —/);
  assert.match(page, /أول توكن شامل التحميل —/);
});

test('model download service start, network-watch and preflight failures are persisted with a reason', () => {
  const service = readFileSync('app/src/main/java/com/builder/htmlapp/localbrain/ModelDownloadService.kt', 'utf8');
  assert.ok(service.includes('recordFailure(ctx, failureMessage("بدء خدمة تنزيل الموديل", t))'));
  assert.ok(service.includes('failureMessage("إلغاء تنزيل الموديل", t)'));
  assert.ok(service.includes("recordWarning(ctx, message)"));
  assert.ok(service.includes('recordWarning(this, failureMessage("مراقبة رجوع الشبكة تلقائيًا", t))'));
  assert.ok(service.includes('failureMessage("فحص ملف الموديل قبل التنزيل", t)'));
  assert.ok(service.includes('putString("error", message)'));
});

test('deferred book-pack work reports its duration and persists unexpected failures', () => {
  const sufi = readFileSync('app/src/main/java/com/builder/htmlapp/sufi/SufiPack.kt', 'utf8');
  assert.ok(sufi.includes('sufi_pack_done_ms='));
  assert.ok(sufi.includes('sufi_pack_failed_ms='));
  assert.ok(sufi.includes('fail(app, why)'));
});

test('catalog shows a concrete reason when a present model file fails GGUF validation', () => {
  assert.ok(brain.includes('if (f.isFile && !fileCheck.ok) fileCheck.reason'));
  const page = readFileSync('ai-agent/index.html', 'utf8');
  assert.ok(page.includes("var fileIssue=(_st&&_st.why)?String(_st.why):''"));
  assert.ok(page.includes('فحص الملف: '));
  assert.ok(page.includes("var fileIssue=st&&st.why?String(st.why):''"));
});
