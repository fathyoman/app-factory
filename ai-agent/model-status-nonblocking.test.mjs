import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const brain = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt', import.meta.url), 'utf8');
const gguf = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/GgufBrain.kt', import.meta.url), 'utf8');
const local = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/AndroidProbes.kt', import.meta.url), 'utf8');

const start = brain.indexOf('fun statusJson(): String');
const end = brain.indexOf('fun download()', start);
const status = brain.slice(start, end);

test('model status never creates or unloads a native engine on the WebView bridge thread', () => {
  assert.ok(start >= 0 && end > start, 'statusJson boundary missing');
  assert.doesNotMatch(status, /engineManager\(\)/, 'statusJson still creates/switches an engine');
  assert.match(status, /GgufBrain\.peekManager\(running\.tier\)/);
  assert.match(status, /LocalBrain\.peekManager\(\)/);
  assert.match(status, /BrainState\.NOT_LOADED/, 'missing safe state when no current manager exists');
});

test('manager peek operations do not wait for teardown or construct a new model', () => {
  assert.match(gguf, /fun peekManager\(tier: String\): LocalBrainManager\?/);
  const g = gguf.slice(gguf.indexOf('fun peekManager(tier:'), gguf.indexOf('fun manager(ctx:', gguf.indexOf('fun peekManager(tier:')));
  assert.doesNotMatch(g, /unload\(|synchronized\(/);
  assert.match(local, /fun peekManager\(\): LocalBrainManager\? = mgr/);
});
