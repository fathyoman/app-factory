/* Regression tests for save_note's real persistence boundary.
 * Run: node --test ai-agent/save-note-contract.test.mjs
 * These structural checks prevent raw text from being promoted to success and require read-back. */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const start = page.indexOf("    if(name==='save_note'){");
const end = page.indexOf("\n    if(name==='fact_add'){", start);
assert.ok(start >= 0 && end > start, 'save_note branch exists in runToolInner');
const branch = page.slice(start, end);
const classifierStart = page.indexOf('var NV_RAW_OK=');
const classifierEnd = page.indexOf('var NV_RAW_ARGS=', classifierStart);
assert.ok(classifierStart >= 0 && classifierEnd > classifierStart, 'raw result classifier exists');
const rawOk = page.slice(classifierStart, classifierEnd);

test('save_note cannot turn arbitrary raw text into a successful result', () => {
  assert.doesNotMatch(rawOk, /save_note\s*:/);
});
test('save_note rejects an empty note before writing', () => {
  assert.match(branch, /if\(!noteText\)\{return nvToolFail\('bad_args'/);
});
test('save_note preserves malformed existing data instead of overwriting it', () => {
  assert.match(branch, /!Array\.isArray\(oldNotes\)/);
  assert.match(branch, /ما غيرتش أي بيانات/);
});
test('save_note writes then reads back the exact serialized value', () => {
  assert.match(branch, /localStorage\.setItem\('aiNotes',encodedNotes\)/);
  assert.match(branch, /var checkRaw=localStorage\.getItem\('aiNotes'\)/);
  assert.match(branch, /if\(checkRaw!==encodedNotes\)/);
  assert.match(branch, /n\.ts===note\.ts&&n\.text===note\.text/);
});
test('save_note only reports success after a verified read-back', () => {
  const success = branch.indexOf('return nvToolOk(');
  const verified = branch.indexOf('if(!verified)');
  assert.ok(verified >= 0 && success > verified, 'success follows verification');
  assert.match(branch, /catch\(noteError\)\{\s*return nvToolFail\('tool_error'/);
});

// CI guard: keep this regression in the normal Node test sweep.
