// Speaking first: one line, at a moment that means something, never twice, never at night.
//
// Run: node --test ai-agent/nova-speakup.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const src = fs.readFileSync(new URL('./nova-speakup.js', import.meta.url), 'utf8');
const ctx = vm.createContext({});
vm.runInContext(src + '\n;globalThis.__p=NovaSpeakUp;', ctx);
const P = ctx.__p;

const NOON = new Date(2026, 11, 19, 12, 0, 0).getTime();
const min = (n) => NOON + n * 60000;

test('nothing is said when nothing is due soon', () => {
  assert.equal(P.pick([{ id: 'a', text: 'حاجة بعد بكرة', dueAt: min(60 * 24) }], {}, NOON), null);
  assert.equal(P.pick([], {}, NOON), null);
});

test('a thing due within the half hour gets one line, and it says how long', () => {
  const r = P.pick([{ id: 'a', text: 'مكالمة مع محمد', dueAt: min(12) }], {}, NOON);
  assert.ok(r);
  assert.equal(r.id, 'a');
  assert.ok(r.line.includes('12 دقيقة'));
  assert.ok(r.line.includes('مكالمة مع محمد'));
});

test('something overdue comes before something merely due', () => {
  const r = P.pick([
    { id: 'soon', text: 'قريب', dueAt: min(10) },
    { id: 'late', text: 'فات', dueAt: min(-90) },
  ], {}, NOON);
  assert.equal(r.id, 'late');
  assert.equal(r.why, 'overdue');
  assert.ok(r.line.startsWith('فات معاد'));
});

test('the same thing is never said twice', () => {
  const items = [{ id: 'a', text: 'مكالمة', dueAt: min(5) }];
  const st = P.mark({}, items[0], NOON);
  assert.equal(P.pick(items, st, NOON + 30 * 60000), null);
});

test('a cooldown keeps two lines apart', () => {
  const st = P.mark({}, { id: 'a' }, NOON);
  const items = [{ id: 'b', text: 'حاجة تانية', dueAt: min(10) }];
  assert.equal(P.pick(items, st, NOON + 5 * 60000), null);
  assert.ok(P.pick(items, st, NOON + 25 * 60000));
});

test('nothing is said at night', () => {
  const night = new Date(2026, 11, 19, 23, 30, 0).getTime();
  assert.equal(P.quiet(night), true);
  assert.equal(P.pick([{ id: 'a', text: 'x', dueAt: night + 60000 }], {}, night), null);
  const early = new Date(2026, 11, 19, 6, 30, 0).getTime();
  assert.equal(P.quiet(early), true);
  assert.equal(P.quiet(NOON), false);
});

test('an item without an id or without text is not announced', () => {
  assert.equal(P.pick([{ text: 'بلا معرف', dueAt: min(5) }], {}, NOON), null);
  assert.equal(P.pick([{ id: 'a', text: '   ', dueAt: min(5) }], {}, NOON), null);
});

test('the said-list stays bounded', () => {
  let st = {};
  for (let i = 0; i < 60; i++) { st = P.mark(st, { id: 'i' + i }, NOON + i * 1000); }
  assert.ok(Object.keys(st.said).length <= 40);
});

// The page has to hand the decision real candidates and say the line once.
test('the page ticks the decision against the reminders and speaks the line once', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  assert.ok(page.includes('<script src="nova-speakup.js"></script>'), 'the module is not loaded');
  assert.ok(page.includes('function nvSpeakUpCandidates(){'), 'the candidates are not gathered');
  assert.ok(page.includes('rmUpcoming()'), 'the reminders are not the source');
  assert.ok(page.includes('NovaSpeakUp.pick(nvSpeakUpCandidates(),st,Date.now())'), 'the page does not ask the decision');
  assert.ok(page.includes("localStorage.setItem('nvSpeakUp'"), 'what was said is not remembered');
  assert.ok(page.includes("addMsg('bot',r.line)"), 'the line never reaches the chat');
  assert.ok(/setInterval\(function\(\)\{try\{if\(!document\.hidden\)\{window\.nvSpeakUpTick\(\);\}/.test(page), 'nothing ticks it, or it ticks while hidden');
});
