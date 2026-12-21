// Two ways a local answer used to leave the page stuck with nothing to show.
//
// 1. localAnswer went through NovaBrain.ask, which waits inside the bridge for its whole deadline
//    (GEN_DEADLINE_MS = 75 s, NovaBrain.kt:502 -> awaitJob). While that call is open the page cannot
//    repaint, poll or give up: one slow answer looked like a frozen app.
// 2. The wait covered generation only. A cold engine pays the model load first, inside the same job,
//    and the load is 63 s measured on this phone, so a first question after opening the app was
//    abandoned a second before the model spoke.
//
// Run: node --test ai-agent/nova-local-nowait.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' is gone from the page');
  let depth = 0;
  let i = page.indexOf('{', at);
  const start = i;
  for (; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(at, i + 1); }
  }
  assert.fail(name + ' has no closing brace');
}

test('a local answer is awaited by polling, not by freezing the page', () => {
  const src = fnSource('localAnswer');
  assert.match(src, /offlineJob\('ask'/, 'localAnswer does not use the job route');
  assert.doesNotMatch(src, /\bb\.ask\(/, 'localAnswer still makes the blocking bridge call');
  assert.match(src, /jobStart/, 'the bridge has to offer the job API before it is used');
  assert.match(src, /jobPoll/);
});

test('the tool follow-up does not become a second frozen wait', () => {
  const src = fnSource('localAnswer');
  const calls = src.match(/offlineJob\('ask'/g) || [];
  assert.equal(calls.length, 2, 'the follow-up after a tool result still goes through the job route');
  assert.doesNotMatch(src, /JSON\.parse\(b\.ask/, 'a blocking call came back into the follow-up');
});

test('the offline chat route waits with the same budget as the fallback', () => {
  assert.match(page, /offlineJob\('ask',_lsys,text,localBudget\(\)\)/, 'the offline route uses a flat budget again');
  assert.match(page, /await localAnswer\(/, 'the fallback route is gone');
});

test('a cold engine gets the model load added to the wait', () => {
  const src = fnSource('localBudget');
  const run = (engineReady) => new Function(
    'brainB',
    'TEXTGEN_MS',
    'BRAIN_LOAD_MS',
    'JSON',
    src + '\nreturn localBudget();'
  )(
    () => ({ statusJson: () => JSON.stringify({ engineReady }) }),
    90000,
    70000,
    JSON
  );
  assert.equal(run(true), 90000, 'a warm engine pays generation only');
  assert.equal(run(false), 160000, 'a cold engine has to cover the load as well');
});

test('a status the page cannot read is treated as cold, never as warm', () => {
  const src = fnSource('localBudget');
  const out = new Function('brainB', 'TEXTGEN_MS', 'BRAIN_LOAD_MS', 'JSON', src + '\nreturn localBudget();')(
    () => ({ statusJson: () => { throw new Error('no bridge'); } }),
    90000,
    70000,
    JSON
  );
  assert.equal(out, 160000, 'an unreadable status must not shorten the wait');
});

test('the load allowance is not below the load that was measured', () => {
  const m = page.match(/var BRAIN_LOAD_MS=(\d+)/);
  assert.ok(m, 'BRAIN_LOAD_MS is gone');
  assert.ok(Number(m[1]) >= 63000, 'the allowance is below the 63 s cold load measured on the phone');
});

test('the button that proves the brain does not freeze the settings page', () => {
  const src = fnSource('brainProve');
  assert.match(src, /offlineJob\('ask'/, 'brainProve does not use the job route');
  assert.doesNotMatch(src, /\bb\.ask\(/, 'brainProve still makes the blocking bridge call');
  assert.match(src, /localBudget\(\)/, 'brainProve uses its own deadline instead of the shared budget');
});

// The diagnosis panel asks several questions in a row. Each blocking question froze the page for its
// whole deadline, so pressing this button on a cold engine could hold the page for minutes with only
// the first dot painted.
test('the diagnosis panel asks its questions without freezing the page', () => {
  const src = fnSource('dgProbes');
  assert.doesNotMatch(src, /\bb\.ask\(/, 'a question in the panel still uses the blocking call');
  assert.doesNotMatch(src, /\bb\.askBooks\(/, 'the books question in the panel still uses the blocking call');
  assert.match(src, /offlineJob\('ask'/, 'the chat questions do not use the job route');
  assert.match(src, /offlineJob\('books'/, 'the books question does not use the job route');
});
