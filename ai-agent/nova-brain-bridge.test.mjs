// Two buttons in the brain section returned quietly when the build had no bridge for them: a tap
// that does nothing and says nothing. They say why instead.
//
// Run: node --test ai-agent/nova-brain-bridge.test.mjs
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

test('a download with no bridge says so instead of doing nothing', () => {
  const b = fn('brainDl');
  assert.ok(b.includes('nvSay('), 'the download stays silent');
  assert.ok(!/if\(!b\|\|!b\.download\)\{return;\}/.test(b), 'the silent return is still there');
  assert.ok(b.includes("document.getElementById('brainDlBtn')"), 'the line has no anchor');
});

test('deleting the model with no bridge says so too', () => {
  const b = fn('brainDel');
  assert.ok(b.includes('nvSay('), 'the delete stays silent');
  assert.ok(b.includes("getElementById('brainDelBtn')"), 'the line has no anchor');
  assert.ok(b.includes('b.deleteModel()'), 'the delete itself went missing');
});

test('both lines say the part is missing, not a raw error', () => {
  assert.ok(page.includes('التنزيل ده مش موجود في النسخة دي'), 'the download line is missing');
  assert.ok(page.includes('مسح الموديل مش موجود في النسخة دي'), 'the delete line is missing');
});
