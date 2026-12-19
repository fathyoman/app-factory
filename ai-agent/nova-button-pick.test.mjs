// «دوس على إرسال» should not cost a model call: the phone has the labels already.
//
// Run: node --test ai-agent/nova-button-pick.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const here = new URL('.', import.meta.url);
const pick = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/engine/ButtonPick.kt', here), 'utf8');

test('the thresholds are the ones the research named', () => {
  assert.ok(pick.includes('const val HIT_SCORE = 0.45'), 'the hit threshold moved');
  assert.ok(pick.includes('const val MARGIN = 0.15'), 'the margin moved');
  assert.ok(pick.includes('const val MAX_CANDIDATES = 40'), 'the window moved');
});

test('the permission and installer screens are excluded by package', () => {
  assert.ok(pick.includes('com.android.permissioncontroller'), 'the permission controller can be picked');
  assert.ok(pick.includes('com.google.android.packageinstaller'), 'the installer can be picked');
});

test('an unclear match is handed back, not pressed', () => {
  assert.ok(pick.includes('data class Ambiguous'), 'there is no way to say "more than one"');
  assert.ok(pick.includes('Pick.Ambiguous(scored.take(3)'), 'the best three are not offered');
});
