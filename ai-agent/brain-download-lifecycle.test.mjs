import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
function fn(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at >= 0, name + ' missing');
  let depth = 0, start = page.indexOf('{', at);
  for (let i = start; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}' && --depth === 0) return page.slice(at, i + 1);
  }
  assert.fail(name + ' has no closing brace');
}

test('model download button is restored after refusal and completion', () => {
  const start = fn('brainDl');
  const done = page.slice(page.indexOf('window.__onBrainDone=function'), page.indexOf('};', page.indexOf('window.__onBrainDone=function')) + 2);
  assert.match(start, /disabled=true/);
  assert.match(start, /disabled=false/);
  assert.match(start, /original/);
  assert.match(done, /disabled=false/);
  assert.match(done, /textContent/);
});

test('failed catalog download clears progress and writes the reason on that model row', () => {
  const done = page.slice(page.indexOf('window.__onBrainDone=function'), page.indexOf('};', page.indexOf('window.__onBrainDone=function')) + 2);
  assert.match(done, /catProg-/);
  assert.match(done, /catMsg\(/);
  assert.match(done, /note/);
});

test('load test keeps polling while the engine is still loading', () => {
  const at = page.indexOf('left=10');
  assert.equal(at, -1, 'fixed ten-second poll budget remains');
  assert.match(page, /setInterval\([\s\S]*?statusJson\([\s\S]*?engine==='READY'/);
  assert.match(page, /engine==='ERROR'/);
});
