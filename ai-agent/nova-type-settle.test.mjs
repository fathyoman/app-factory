// Typing into a field on a screen that is still loading puts the text nowhere. Typing now waits for
// the screen the same way a press does.
//
// Run: node --test ai-agent/nova-type-settle.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const here = new URL('.', import.meta.url);
const service = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/NovaAccessibilityService.java', here), 'utf8');

function method(sig) {
  const i = service.indexOf(sig);
  assert.ok(i >= 0, sig + ' is missing');
  const j = service.indexOf('\n    }', i);
  return service.slice(i, j + 6);
}

test('typing waits for the screen before it looks for the field', () => {
  const b = method('public boolean type(String text)');
  const wait = b.indexOf('awaitSettle(Settle.MAX_WAIT_MS)');
  const field = b.indexOf('findFocus');
  assert.ok(wait >= 0, 'typing does not wait at all');
  assert.ok(field > wait, 'the field is looked up before the screen is quiet');
});

test('a screen that never goes quiet is logged, and the typing still happens', () => {
  const b = method('public boolean type(String text)');
  assert.ok(/if \(!awaitSettle\(/.test(b), 'the wait result is not looked at');
  assert.ok(b.includes('Log.i(TAG, "type: the screen did not go quiet'), 'nothing records the unsettled screen');
  assert.ok(b.includes('ACTION_SET_TEXT'), 'the typing itself went missing');
});

test('a password field is still refused', () => {
  assert.ok(method('public boolean type(String text)').includes('f.isPassword()'), 'the password refusal is gone');
});
