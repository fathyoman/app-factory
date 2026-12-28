import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const native = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt', import.meta.url), 'utf8');
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function body(src, signature) {
  const at = src.indexOf(signature);
  assert.notEqual(at, -1, 'missing ' + signature);
  const open = src.indexOf('{', at);
  let depth = 0;
  for (let i = open; i < src.length; i++) {
    if (src[i] === '{') depth++;
    if (src[i] === '}') { depth--; if (depth === 0) return src.slice(open, i + 1); }
  }
  throw new Error('unterminated ' + signature);
}

test('engine switch never unloads a native model on the synchronous JavaScript bridge call', () => {
  const fn = body(native, 'fun setEngineKind(id: String)');
  assert.match(fn, /engineSwitchExecutor\.execute/);
  const executeAt = fn.indexOf('engineSwitchExecutor.execute');
  const unloadAt = fn.indexOf('GgufBrain.unload()');
  assert.ok(executeAt >= 0 && unloadAt > executeAt, 'native unload must happen only inside the background executor');
  assert.doesNotMatch(fn.slice(0, executeAt), /unload\(/, 'native unload is still before the background executor');
  assert.match(native, /fun engineSwitchStatus\(\): String/);
  assert.match(native, /engineSwitchState = if \(ok\) "ready" else "error"/);
});

test('the page waits for switch completion and displays the actual failure reason', () => {
  const fn = body(page, 'function nvEngineSet(id)');
  assert.match(fn, /engineSwitchStatus/);
  assert.match(fn, /setTimeout\(poll,250\)/);
  assert.match(fn, /if\(s\.state==='error'\)/);
  assert.match(fn, /brainHuman\(s\.error/);
});
