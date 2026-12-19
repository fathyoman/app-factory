// Settings is more than 8000 px tall; a search box that hides what does not match.
//
// Run: node --test ai-agent/nova-settings-search.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

test('the box is at the top of settings and typed into it filters', () => {
  assert.ok(page.includes("inp.id='nvSearchBox'"), 'no search box');
  assert.ok(page.includes("l.textContent='دوّر في الإعدادات'"), 'the box has no label');
  assert.ok(page.includes('b.insertBefore(card,b.firstChild)'), 'the box is not at the top');
  assert.ok(page.includes('inp.oninput=function(){filter(inp.value);}'), 'typing does not filter');
});

test('a card that does not match is hidden, and its section title with it', () => {
  assert.ok(page.includes("el.classList.contains('sech')"), 'section titles are not handled');
  assert.ok(page.includes("el.style.display=hit?'':'none'"), 'non-matching cards stay visible');
  assert.ok(page.includes("if(hit){hits++;if(lastSech){lastSech.style.display='';}}"), 'a matching card keeps a hidden section title');
});

test('clearing the box brings everything back', () => {
  assert.ok(page.includes("if(!q){el.style.display='';continue;}"), 'clearing does not restore cards');
  assert.ok(page.includes("el.style.display=q?'none':''"), 'clearing does not restore section titles');
});

test('an empty result says so instead of a blank screen', () => {
  assert.ok(page.includes("none.textContent='مفيش إعداد بالاسم ده."), 'no empty-state line');
  assert.ok(page.includes('emptyNote(!!q&&hits===0)'), 'the empty state is never shown');
});

test('the wrapper is applied once and the search is not stored', () => {
  assert.ok(page.includes('window.openSettings.__nvSearch=1'), 'the wrapper can be applied twice');
  assert.ok(!/localStorage\.setItem\('nvSearch/.test(page), 'the search text is being persisted');
});

test('the box never hides itself, so the text can always be cleared', () => {
  assert.ok(page.includes("if(el.id==='nvSearchCard'){el.style.display='';continue;}"), 'the search card can be filtered away');
});

test('reopening settings clears an old search instead of hiding sections silently', () => {
  assert.ok(page.includes("if(old.value){old.value='';filter('');}"), 'an old filter survives a reopen');
});

test('opening settings starts at the top, not where you left it', () => {
  assert.ok(page.includes('try{b.scrollTop=0;}catch(e){}'), 'settings reopens mid-list');
});
