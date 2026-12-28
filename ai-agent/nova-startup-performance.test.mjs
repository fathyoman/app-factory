import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const main = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');

test('startup splash is removed as soon as the main chat page finishes', () => {
  assert.match(main, /activity_to_chat_ready_ms=/, 'missing activity-to-chat-ready measurement');
  assert.match(main, /web_page_ms=/, 'missing WebView page timing');
  assert.match(main, /web_boot=/, 'missing JavaScript boot timing');
  assert.match(main, /window\.__nvBootMs/, 'page boot metric is not read');
  assert.match(main, /view\.post\(new Runnable\(\) \{ public void run\(\) \{\s*hideSplash\(\)/, 'splash is not hidden on the next UI turn');
  assert.doesNotMatch(main, /1500\s*-\s*elapsed/, 'the artificial 1.5 second minimum splash delay returned');
});

test('startup readiness is only recorded for the real app page', () => {
  assert.match(main, /url\.contains\("index\.html"\) \|\| url\.contains\("app\.html"\)/);
  assert.match(main, /NOVA_STARTUP/);
});
