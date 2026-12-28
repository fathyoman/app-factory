import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const activity = readFileSync('app/src/main/java/com/builder/htmlapp/MainActivity.java', 'utf8');
const brain = readFileSync('app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt', 'utf8');
const page = readFileSync('ai-agent/index.html', 'utf8');

test('the startup splash waits for the real page-ready signal, not a forced 1500 ms floor', () => {
  assert.match(activity, /startupChatReady\(\)/);
  assert.match(page, /Android\.startupChatReady\(\)/);
  assert.match(activity, /logStartup\("chat_ready"\)/);
  assert.doesNotMatch(activity, /long wait = elapsed >= 1500/);
});

test('outbox database recovery no longer runs synchronously in onPageFinished', () => {
  const start = activity.indexOf('private void recoverOutboxOnce()');
  const end = activity.indexOf('private com.builder.htmlapp.outbox.Outbox outbox()', start);
  assert.ok(start >= 0 && end > start);
  const body = activity.slice(start, end);
  assert.match(body, /new Thread/);
  assert.match(body, /outbox\(\)\.recover\(\)/);
});

test('WebView status bridge returns a cached snapshot; expensive probes are isolated', () => {
  const start = brain.indexOf('fun statusJson(): String');
  const end = brain.indexOf('private fun buildStatusJson(): String', start);
  assert.ok(start >= 0 && end > start);
  const bridgeBody = brain.slice(start, end);
  assert.match(bridgeBody, /statusSnapshot\.get\(\)/);
  assert.doesNotMatch(bridgeBody, /GgufBrain\.|AndroidProbes\./);
  assert.match(brain, /private val statusSnapshot = AsyncSnapshotCache/);
});

test('model selection invalidates the status snapshot without waiting for model unload', () => {
  const start = brain.indexOf('fun setTier(tier: String)');
  const end = brain.indexOf('fun unload()', start);
  assert.ok(start >= 0 && end > start);
  const body = brain.slice(start, end);
  assert.ok(body.indexOf('GgufBrain.setTierOverride') < body.indexOf('statusSnapshot.invalidate()'));
  assert.match(body, /Thread\(\{ GgufBrain\.unload\(\) \}/);
});
