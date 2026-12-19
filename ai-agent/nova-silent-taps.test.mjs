// Two taps in settings that did nothing and said nothing: saving an empty skill, and the offline
// voice button while it is still preparing.
//
// Run: node --test ai-agent/nova-silent-taps.test.mjs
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

test('saving an empty skill says what is missing', () => {
  const b = fn('cskAdd');
  assert.ok(!b.includes("if(!ta.value.trim()){return;}"), 'the empty save is still silent');
  assert.ok(b.includes('nvSay('), 'the empty save does not say anything');
  assert.ok(b.includes('اكتب المهارة الأول'), 'the line does not say what to do');
});

test('the voice button says it is still preparing instead of ignoring the tap', () => {
  const b = fn('nbClick');
  assert.ok(!/if\(NB\.busy\)\{return;\}/.test(b), 'a busy tap is still ignored silently');
  assert.ok(b.includes('nbStat('), 'nothing is shown while it is busy');
  assert.ok(b.includes('لسه بيجهّز'), 'the line does not say it is still preparing');
});

test('the real work of both is still there', () => {
  assert.ok(fn('cskAdd').includes("localStorage.setItem('aiCustomSkills'"), 'saving a skill broke');
  assert.ok(fn('nbClick').includes('nbDownload()'), 'the voice download path broke');
});
