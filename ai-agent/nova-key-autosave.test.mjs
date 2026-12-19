// A key typed and then abandoned must not be lost.
//
// Run: node --test ai-agent/nova-key-autosave.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

test('the save routine can run without posting in the chat', () => {
  assert.ok(page.includes('function saveSettings(quiet){'), 'saveSettings has no quiet mode');
  assert.ok(page.includes("if(_t){_t.textContent='اتحفظ. المزود: '+_prov;"), 'the confirmation is not on screen');
  assert.ok(page.includes("if(!quiet){"), 'the quiet mode is gone');
});

test('leaving a key field saves it', () => {
  assert.ok(page.includes("var IDS=['key','groqKey','orKey','customUrl','customModel','customKey','ghPat','skills','upTok']"), 'the fields are not listed');
  assert.ok(page.includes("el.addEventListener('blur',function(){"), 'nothing happens when the field is left');
  assert.ok(page.includes('saveSettings(true)'), 'the blur does not save quietly');
});

test('the update token is left to its own button', () => {
  assert.ok(page.includes("if(id==='upTok'){return;}"), 'the update token is autosaved and wiped');
});

test('fields are wired once', () => {
  assert.ok(page.includes("if(!el||el.__nvKeySaveWired){return;}"), 'fields can be wired twice');
});

test('pressing «حفظ» shows one confirmation, not two', () => {
  assert.ok(page.includes('function saveSettingsUI(){saveSettings();}'), 'the footer still paints its own toast');
});
