import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const brain = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt', import.meta.url), 'utf8');
const activity = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');
const picker = readFileSync(new URL('./nova-pin.js', import.meta.url), 'utf8');

test('model status bridge returns cached data and refreshes off the WebView bridge thread', () => {
  const start = brain.indexOf('fun statusJson(): String');
  const end = brain.indexOf('private fun buildStatusJson(): String', start);
  assert.ok(start >= 0 && end > start, 'status bridge wrapper and worker builder must exist');
  const wrapper = brain.slice(start, end);
  assert.match(wrapper, /cachedStatusJson/);
  assert.match(wrapper, /Thread\(/);
  assert.match(wrapper, /statusRefreshQueued\.compareAndSet/);
  assert.doesNotMatch(wrapper, /GgufBrain\.chosen|GgufBrain\.pick|GgufCheck\.structure/);
});

test('tier selection reports rejected choices and the picker surfaces the reason', () => {
  assert.match(brain, /fun setTier\(tier: String\): Boolean/);
  assert.match(brain, /tier selection refused/);
  assert.match(picker, /accepted === false/);
  assert.match(picker, /تعذر تغيير الموديل/);
});

test('ready check uses the non-blocking status snapshot', () => {
  const start = brain.indexOf('fun ready(): Boolean');
  const end = brain.indexOf('@JavascriptInterface', start);
  const body = brain.slice(start, end);
  assert.match(body, /JSONObject\(statusJson\(\)\)/);
  assert.doesNotMatch(body, /GgufBrain\.chosen|BrainModelInstall/);
});

test('splash is hidden as soon as the page finishes instead of enforcing a 1.5 second wait', () => {
  assert.match(activity, /splash_minimum_delay_removed=true/);
  assert.match(activity, /view\.post\(new Runnable\(\) \{ public void run\(\) \{ hideSplash\(\); \} \}\);/);
  assert.doesNotMatch(activity, /elapsed >= 1500 \? 0 : 1500 - elapsed/);
});
