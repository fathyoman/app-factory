// The reminder error belongs next to the fields, not in the chat behind the panel.
//
// Run: node --test ai-agent/nova-reminder-note.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

test('the note element is created once, next to the list', () => {
  assert.ok(page.includes("n.id='rmNote'"), 'there is no place for the message');
  assert.ok(page.includes("list.parentNode.insertBefore(n,list.nextSibling)"), 'the note is not next to the reminder list');
});

test('a bad reminder is reported in the panel while settings is open', () => {
  assert.ok(page.includes("if(n&&window.setOpen){n.textContent=msg;n.style.display='block';return;}"), 'the message still goes to the chat');
});

test('with settings closed it still speaks in the chat', () => {
  assert.ok(page.includes("addMsg('bot',msg);"), 'there is no fallback');
});

test('a good reminder clears the old note', () => {
  assert.ok(page.includes("var n2=document.getElementById('rmNote');if(n2){n2.style.display='none';}"), 'the old error stays on screen');
});
