// The day's context is built from today's events only, bounded, and empty when the day is empty.
//
// Run: node --test ai-agent/nova-day.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const src = fs.readFileSync(new URL('./nova-day.js', import.meta.url), 'utf8');
const ctx = vm.createContext({});
vm.runInContext(src + '\n;globalThis.__d=NovaDay;', ctx);
const D = ctx.__d;

const NOW = new Date(2026, 11, 19, 12, 0, 0).getTime();   // noon, local
const at = (h, m) => new Date(2026, 11, 19, h, m, 0).getTime();

test('an empty day produces nothing at all', () => {
  assert.equal(D.digest([], { now: NOW }), '');
  assert.equal(D.digest(null, { now: NOW }), '');
});

test('only today is included, oldest first, with who said it', () => {
  const events = [
    { ts: at(9, 0), who: 'user', text: 'احجزلي منبه الساعة ٧' },
    { ts: at(9, 5), who: 'model', text: 'تمام، عملت منبه ٧ الصبح' },
    { ts: new Date(2026, 11, 18, 23, 0).getTime(), who: 'user', text: 'كلام امبارح' },
  ];
  const out = D.digest(events, { now: NOW });
  assert.ok(out.indexOf('منبه الساعة ٧') > 0);
  assert.ok(out.indexOf('كلام امبارح') < 0, 'yesterday leaked into today');
  assert.ok(out.indexOf('فتحي:') > 0 && out.indexOf('أنا:') > 0);
  assert.ok(out.indexOf('احجزلي') < out.indexOf('عملت منبه'), 'the order is not oldest first');
});

test('a long day keeps the newest lines and says how many it kept', () => {
  const events = [];
  for (let i = 0; i < 20; i++) { events.push({ ts: at(8, i), who: 'user', text: 'رسالة ' + i }); }
  const out = D.digest(events, { now: NOW, max: 5 });
  assert.ok(out.includes('آخر 5 من 20'));
  assert.ok(out.includes('رسالة 19'));
  assert.ok(!out.includes('رسالة 14'), 'an older line survived the cap');
});

test('one very long message is cut, not dropped', () => {
  const out = D.digest([{ ts: at(10, 0), who: 'user', text: 'ط'.repeat(400) }], { now: NOW });
  assert.ok(out.includes('…'));
  assert.ok(out.length < 300);
});

test('a new day starts empty and never carries yesterday', () => {
  const yesterday = [{ ts: new Date(2026, 11, 18, 22, 0).getTime(), who: 'user', text: 'امبارح' }];
  const out = D.remember(yesterday, { ts: NOW, who: 'user', text: 'النهاردة' }, { now: NOW });
  assert.equal(out.length, 1);
  assert.equal(out[0].text, 'النهاردة');
});

test('the list stays bounded and keeps the newest', () => {
  let list = [];
  for (let i = 0; i < 60; i++) { list = D.remember(list, { ts: at(9, 0) + i * 1000, who: 'user', text: 'x' + i }, { now: NOW, max: 10 }); }
  assert.equal(list.length, 10);
  assert.equal(list[list.length - 1].text, 'x59');
});

test('an empty event adds nothing', () => {
  const out = D.remember([], { ts: NOW, who: 'user', text: '   ' }, { now: NOW });
  assert.equal(out.length, 0);
});

// The page records what he said and what Nova answered, and nothing else: the bot bubble is also used
// for notices, which would read as something Nova said.
test('the page records his messages and the reply, not the notices', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  assert.ok(page.includes('<script src="nova-day.js"></script>'), 'the module is not loaded');
  const i = page.indexOf('function addMsg(cls,text,opts){');
  const bubble = page.slice(i, i + 400);
  assert.ok(bubble.includes("if(cls==='me'){nvDayRemember('user',text);}"), 'the bubble hook records more than his messages');
  assert.ok(page.includes("if(reply){nvDayRemember('model',reply);}"), 'the reply is not recorded');
  assert.ok(page.includes('NovaDay.digest(nvDayList())'), 'the digest is never built');
});

// Nova can be asked what happened today without the model needing the whole block in the prompt.
test('a day_digest tool exists, is read-only, and answers from the same list', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  assert.ok(page.includes("{name:'day_digest'"), 'the tool is not declared');
  assert.ok(/var NV_RO=\{capabilities:1,day_digest:1,/.test(page), 'the tool is not marked read-only');
  assert.ok(/var DRYREAD=\{self_check:1,day_digest:1\};/.test(page), 'the tool is not allowed in dry mode');
  assert.ok(page.includes("day_digest:'read'"), 'the tool has no gate kind');
  assert.ok(page.includes("if(name==='day_digest'){"), 'the tool has no handler');
  assert.ok(page.includes('nvDayDigest()'), 'the handler does not use the day list');
  assert.ok(page.includes('مفيش حاجة اتقالت أو اتعملت النهاردة'), 'an empty day has no honest answer');
});
