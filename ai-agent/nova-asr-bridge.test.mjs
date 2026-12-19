// The dictation row offered a 68 MB download on a build that has no bridge to start it. The row has
// to say the part is missing instead of handing over a button that cannot work.
//
// Run: node --test ai-agent/nova-asr-bridge.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fn(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i >= 0, name + ' is missing');
  const j = page.indexOf('\n}', i);
  return page.slice(i, j + 2);
}

test('there is one place that answers whether the dictation bridge exists', () => {
  const b = fn('nvAsrBridge');
  assert.ok(b.includes('NovaVoice.asrStatus'), 'the bridge check does not look at asrStatus');
});

test('the row says the part is missing instead of offering a download', () => {
  const b = fn('nvAsrRow');
  assert.ok(b.includes('if(!nvAsrBridge())'), 'the row never asks whether the bridge is there');
  const guard = b.indexOf('if(!nvAsrBridge())');
  const ready = b.indexOf('if(st.ready)');
  assert.ok(guard >= 0 && ready > guard, 'the check runs after the row has already offered the download');
  const branch = b.slice(guard, ready);
  assert.ok(branch.includes("b.style.display='none'"), 'the download button stays on screen');
  assert.ok(branch.includes('مش موجود في النسخة دي'), 'the row does not explain why');
});
