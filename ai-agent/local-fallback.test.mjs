// The phone's own model is the last resort, not a decoration. Before this, it was asked only for a
// message that named the books or when the phone was offline, so a working local model sat unused
// while every cloud provider was failing.
//
// Run: node --test ai-agent/local-fallback.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const at = page.indexOf("if(reply===null&&lastErr!=='__nvConsent'&&lastErr!=='__nvDeadline'&&!nvTurnAborted()&&!OFF.on&&window.NovaBrain){");
const block = at < 0 ? '' : page.slice(at, at + 900);

test('a failed turn asks the phone before it gives up', () => {
  assert.ok(at > 0, 'the local fallback is gone from the turn');
  assert.match(block, /NovaBrain\.ready&&NovaBrain\.ready\(\)/, 'the fallback does not check that the model is ready');
  assert.match(block, /await localAnswer\(/, 'the fallback never asks the local model');
  assert.match(block, /srcTag='\u0645\u0646 \u0627\u0644\u0645\u0648\u0628\u0627\u064a\u0644'/, 'the answer does not say it came from the phone');
});

test('the fallback stays out of the way of the consent refusal and of offline', () => {
  assert.match(block, /lastErr!=='__nvConsent'/, 'a refused cloud send must keep its own sentence');
  assert.match(block, /!OFF\.on/, 'offline has its own route and its own words');
});

test('the refusal sentence still comes first', () => {
  const consent = page.indexOf("if(reply===null&&lastErr==='__nvConsent'){");
  assert.ok(consent > 0 && consent < at, 'the consent branch has to run before the local fallback');
});
