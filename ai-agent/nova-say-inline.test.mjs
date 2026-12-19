// Settings talk belongs in settings.
//
// Run: node --test ai-agent/nova-say-inline.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

test('there is one place that decides where a settings message goes', () => {
  assert.ok(page.includes('function nvSay(msg,near){'), 'no inline reporter');
  assert.ok(page.includes("if(!window.setOpen){addMsg('bot',msg);return;}"), 'it does not fall back to the chat');
  assert.ok(page.includes("n.className='s nv-say'"), 'the note has no class to find again');
});

test('the tools-contract export reports next to its own button', () => {
  assert.ok(page.includes("var _b=document.getElementById('ctrExpBtn');"), 'the button is not passed');
  assert.ok(page.includes("nvSay('مفيش سجل أصدّره.',_b)"), 'the empty case still goes to the chat');
  assert.ok(page.includes("nvSay('اتحفظ تصدير سجل الأدوات في التنزيلات "), 'the success line still goes to the chat');
});

test('a network failure in that path is still translated', () => {
  assert.ok(page.includes("nvSay('التصدير فشل: '+netWhy(e),_b)"), 'the raw error is back');
});

test('turning the tools contract on or off also answers in place', () => {
  assert.ok(page.includes("var _b=document.getElementById('ctrBtn');"), 'the toggle does not pass its button');
  assert.ok(page.includes("nvSay((wasOn?'قفلت':'شغّلت')+' عقد نتيجة الأدوات."), 'the toggle result still goes to the chat');
  assert.ok(page.includes("nvSay('مقدرتش أغيّر الإعداد: '+netWhy(e),_b)"), 'the toggle failure still prints raw text');
});
